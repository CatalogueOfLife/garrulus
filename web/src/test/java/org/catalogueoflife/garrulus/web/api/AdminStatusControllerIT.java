package org.catalogueoflife.garrulus.web.api;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import org.catalogueoflife.garrulus.web.AbstractPostgresIT;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

class AdminStatusControllerIT extends AbstractPostgresIT {

  @LocalServerPort int port;
  @Autowired JdbcTemplate jdbc;

  @BeforeEach
  void clean() {
    jdbc.update("DELETE FROM task");
    jdbc.update("DELETE FROM work");
    jdbc.update("DELETE FROM source");
    jdbc.update("DELETE FROM api_usage");
    jdbc.update("DELETE FROM harvest_run");
  }

  HttpResponse<String> get(String token) throws Exception {
    return get(token, "/api/admin/status?fresh=true"); // the counts are kept for a minute
  }

  HttpResponse<String> get(String token, String path) throws Exception {
    HttpRequest.Builder b = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path));
    if (token != null) {
      b.header("X-Admin-Token", token);
    }
    return HttpClient.newHttpClient().send(b.build(), HttpResponse.BodyHandlers.ofString());
  }

  @Test
  void reportsCounts() throws Exception {
    jdbc.update("INSERT INTO source (openalex_id, title, origin, tier) VALUES "
        + "('S1','a','MANUAL','FOLLOWED'), ('S2','b','MANUAL','FOLLOWED'), ('S3','c','MANUAL','FOLLOWED')");
    jdbc.update("INSERT INTO work (doi, origin, state, text_level) VALUES "
        + "('10.1/a','LIVE','CONTENT_RESOLVED','FULLTEXT'), ('10.1/b','LIVE','CONTENT_RESOLVED','FULLTEXT'), "
        + "('10.1/c','LIVE','CONTENT_RESOLVED','ABSTRACT_ONLY'), ('10.1/d','LIVE','DISCOVERED', NULL)");
    jdbc.update("INSERT INTO task (type, priority, dedup_key) VALUES ('RESOLVE_CONTENT', 0, 'a'), "
        + "('RESOLVE_CONTENT', 0, 'b'), ('HARVEST_CROSSREF', 0, 'c')");
    jdbc.update("INSERT INTO api_usage (service, day, calls, usd, remaining_usd) VALUES "
        + "('openalex', (now() AT TIME ZONE 'UTC')::date, 12, 0.0012, 0.0988), "
        + "('openalex', (now() AT TIME ZONE 'UTC')::date - 1, 99, 0.0099, NULL)");
    for (int i = 0; i < 25; i++) {
      jdbc.update("INSERT INTO harvest_run (adapter, started) VALUES ('OPENALEX_LIVE', now() - make_interval(mins => ?))", i);
    }

    HttpResponse<String> r = get("test-token");
    assertThat(r.statusCode()).isEqualTo(200);
    JsonNode s = new ObjectMapper().readTree(r.body());

    assertThat(s.at("/tasks/RESOLVE_CONTENT/QUEUED").asLong()).isEqualTo(2);
    assertThat(s.at("/tasks/HARVEST_CROSSREF/QUEUED").asLong()).isEqualTo(1);
    assertThat(s.at("/works/CONTENT_RESOLVED/FULLTEXT").asLong()).isEqualTo(2);
    assertThat(s.at("/works/CONTENT_RESOLVED/ABSTRACT_ONLY").asLong()).isEqualTo(1);
    assertThat(s.at("/works/DISCOVERED/NONE").asLong()).isEqualTo(1);
    assertThat(s.at("/sources/FOLLOWED").asLong()).isEqualTo(3);
    assertThat(s.path("apiUsage").size()).isEqualTo(1); // today only
    assertThat(s.at("/apiUsage/0/service").asString()).isEqualTo("openalex");
    assertThat(s.at("/apiUsage/0/calls").asLong()).isEqualTo(12);
    assertThat(s.at("/apiUsage/0/remainingUsd").asDouble()).isEqualTo(0.0988);
    assertThat(s.path("harvestRuns").size()).isEqualTo(20);
    assertThat(s.at("/harvestRuns/0/adapter").asString()).isEqualTo("OPENALEX_LIVE");
  }

  @Test
  void keepsTheCountsForAMinuteAndSaysWhenTheyWereTaken() throws Exception {
    jdbc.update("INSERT INTO task (type, priority) VALUES ('RESOLVE_CONTENT', 0)");
    ObjectMapper json = new ObjectMapper();
    JsonNode first = json.readTree(get("test-token").body());
    java.time.Instant asOf = java.time.Instant.parse(first.path("asOf").asString());
    assertThat(asOf).isCloseTo(java.time.Instant.now(),
        org.assertj.core.api.Assertions.within(1, java.time.temporal.ChronoUnit.MINUTES));

    jdbc.update("INSERT INTO task (type, priority) VALUES ('RESOLVE_CONTENT', 0)");
    jdbc.update("INSERT INTO api_usage (service, day, calls, usd) VALUES ('PDF', (now() AT TIME ZONE 'UTC')::date, 12, 0)");
    JsonNode kept = json.readTree(get("test-token", "/api/admin/status").body());
    assertThat(kept.path("asOf")).isEqualTo(first.path("asOf"));
    assertThat(kept.at("/tasks/RESOLVE_CONTENT/QUEUED").asLong()).isEqualTo(1);
    assertThat(kept.at("/taskFlow/RESOLVE_CONTENT/due/LIVE").asLong()).isEqualTo(1);
    assertThat(kept.at("/pdf/usageToday/PDF").asLong()).isEqualTo(12); // what costs nothing is always current

    JsonNode fresh = json.readTree(get("test-token").body());
    assertThat(java.time.Instant.parse(fresh.path("asOf").asString())).isAfter(asOf);
    assertThat(fresh.at("/tasks/RESOLVE_CONTENT/QUEUED").asLong()).isEqualTo(2);
    assertThat(fresh.path("counting").asBoolean()).isFalse();
    assertThat(fresh.path("countMillis").propertyNames())
        .containsExactlyInAnyOrder("tasks", "works", "queued", "done", "pdfStores", "pdfBytes", "pdfHosts");
  }

  @Test
  void reportsTheFlowOfEachTaskType() throws Exception {
    jdbc.update("INSERT INTO task (type, priority, run_after) VALUES "
        + "('RESOLVE_CONTENT', 0, now() - interval '5 minutes'), ('RESOLVE_CONTENT', 2, now() - interval '1 minute'), "
        + "('RESOLVE_CONTENT', 3, now()), ('RESOLVE_CONTENT', 0, now() + interval '7 days')");
    jdbc.update("INSERT INTO task (type, priority, state, started, finished) VALUES "
        + "('RESOLVE_CONTENT', 0, 'DONE', now() - interval '10 minutes', now() - interval '9 minutes'), "
        + "('RESOLVE_CONTENT', 0, 'DONE', now() - interval '20 minutes', now() - interval '17 minutes'), "
        + "('RESOLVE_CONTENT', 0, 'DONE', now() - interval '3 hours', now() - interval '3 hours'), "
        + "('RESOLVE_CONTENT', 0, 'DONE', now() - interval '3 days', now() - interval '3 days'), "
        + "('FIND_NAMES', 0, 'DONE', now() - interval '2 hours', now() - interval '2 hours')");

    JsonNode s = new ObjectMapper().readTree(get("test-token").body());
    JsonNode rc = s.at("/taskFlow/RESOLVE_CONTENT");

    assertThat(rc.at("/due/LIVE").asLong()).isEqualTo(1);
    assertThat(rc.at("/due/BACKGROUND").asLong()).isEqualTo(1);
    assertThat(rc.at("/due/BACKFILL").asLong()).isEqualTo(1);
    assertThat(rc.path("waiting").asLong()).isEqualTo(1); // the re-check a week ahead
    assertThat(rc.path("doneLastHour").asLong()).isEqualTo(2);
    assertThat(rc.path("doneLastDay").asLong()).isEqualTo(3);
    assertThat(rc.path("medianSeconds").asDouble()).isEqualTo(120.0); // 60 s and 180 s
    assertThat(rc.path("p90Seconds").asDouble()).isEqualTo(168.0);
    assertThat(rc.path("oldestDue").isNull()).isFalse();
    JsonNode fn = s.at("/taskFlow/FIND_NAMES");
    assertThat(fn.path("doneLastHour").asLong()).isZero();
    assertThat(fn.path("doneLastDay").asLong()).isEqualTo(1);
    assertThat(fn.path("medianSeconds").isNull()).isTrue();
  }

  @Test
  void sumsTheIndexersHttpSummaries() throws Exception {
    jdbc.update("DELETE FROM http_stats");
    jdbc.update("INSERT INTO http_stats (period_start, period_end, kind, key, calls, hits, wait_ms, max_wait_ms, time_ms, "
        + "retries, ok, client_errors, server_errors, io_errors, fail_fast) VALUES "
        + "(now() - interval '20 minutes', now() - interval '10 minutes', 'HOST', 'www.ebi.ac.uk', 10, 0, 500, 200, 3000, 1, 9, 0, 1, 0, 4), "
        + "(now() - interval '10 minutes', now(), 'HOST', 'www.ebi.ac.uk', 5, 0, 100, 400, 1000, 0, 5, 0, 0, 0, 3), "
        + "(now() - interval '10 minutes', now(), 'HOST', '*.pensoft.net', 2, 0, 50, 50, 20000, 0, 2, 0, 0, 0, 0), "
        + "(now() - interval '10 minutes', now(), 'STEP', 'route EUROPEPMC', 15, 3, 0, 0, 4500, 0, 0, 0, 0, 0, 0), "
        + "(now() - interval '3 days', now() - interval '3 days', 'HOST', 'old.example.org', 1, 0, 0, 0, 1, 0, 1, 0, 0, 0, 0)");

    HttpResponse<String> r = get("test-token", "/api/admin/http");
    assertThat(r.statusCode()).isEqualTo(200);
    JsonNode h = new ObjectMapper().readTree(r.body());

    assertThat(h.path("hours").asInt()).isEqualTo(24);
    assertThat(h.path("periods").asLong()).isEqualTo(2);
    assertThat(h.path("hosts").size()).isEqualTo(2);
    assertThat(h.at("/hosts/0/key").asString()).isEqualTo("*.pensoft.net"); // most time first
    JsonNode ebi = h.at("/hosts/1");
    assertThat(ebi.path("calls").asLong()).isEqualTo(15);
    assertThat(ebi.path("waitMs").asLong()).isEqualTo(600);
    assertThat(ebi.path("maxWaitMs").asLong()).isEqualTo(400);
    assertThat(ebi.path("serverErrors").asLong()).isEqualTo(1);
    assertThat(ebi.path("failFast").asLong()).isEqualTo(7);
    assertThat(h.at("/hosts/0/failFast").asLong()).isZero();
    assertThat(h.at("/steps/0/key").asString()).isEqualTo("route EUROPEPMC");
    assertThat(h.at("/steps/0/hits").asLong()).isEqualTo(3);

    assertThat(get("test-token", "/api/admin/http?hours=0").statusCode()).isEqualTo(400);
    assertThat(get(null, "/api/admin/http").statusCode()).isEqualTo(401);
  }

  @Test
  void reportsXrBackfillAndRollouts() throws Exception {
    jdbc.update("DELETE FROM backfill_run");
    jdbc.update("DELETE FROM finder_rollout");
    jdbc.update("INSERT INTO xr_release (key, alias, current, state, switch_started, switched_at, keys_total, keys_lost, note) "
        + "VALUES (910001, 'XR old', false, 'RETIRED', NULL, NULL, NULL, NULL, NULL), "
        + "(910002, 'XR new', true, 'SWITCHING', '2026-11-10T10:00:00Z', '2026-11-10T11:00:00Z', 1000, 12, "
        + "'{\"refusedBy\":\"secret\"}')");
    long run = jdbc.queryForObject("INSERT INTO backfill_run (from_year, to_year, snapshot_date, files_total, state) "
        + "VALUES (2020, 2022, '2026-10-01', 3, 'RUNNING') RETURNING id", Long.class);
    jdbc.update("INSERT INTO backfill_file (run_id, idx, url, records_read, records_kept, works_created, done_at) VALUES "
        + "(?, 0, 'u0', 100, 40, 30, now()), (?, 1, 'u1', 50, 10, 5, now()), (?, 2, 'u2', NULL, NULL, 7, NULL)",
        run, run, run);
    jdbc.update("INSERT INTO finder_rollout (config_hash, started, enqueued_at, baseline) VALUES "
        + "('h1', '2026-11-01T00:00:00Z', NULL, true), ('h2', '2026-11-12T00:00:00Z', '2026-11-12T05:00:00Z', false)");

    HttpResponse<String> r = get("test-token");
    assertThat(r.statusCode()).isEqualTo(200);
    JsonNode s = new ObjectMapper().readTree(r.body());

    JsonNode xr = null;
    JsonNode old = null;
    for (JsonNode n : s.path("xrReleases")) {
      if (n.path("key").asInt() == 910002) {
        xr = n;
      } else if (n.path("key").asInt() == 910001) {
        old = n;
      }
    }
    assertThat(xr).isNotNull();
    assertThat(xr.path("alias").asString()).isEqualTo("XR new");
    assertThat(xr.path("state").asString()).isEqualTo("SWITCHING");
    assertThat(xr.path("current").asBoolean()).isTrue();
    assertThat(xr.path("keysTotal").asInt()).isEqualTo(1000);
    assertThat(xr.path("keysLost").asInt()).isEqualTo(12);
    assertThat(xr.path("switchStarted").asString()).startsWith("2026-11-10T10:00");
    assertThat(xr.path("switchedAt").asString()).startsWith("2026-11-10T11:00");
    assertThat(xr.has("note")).isFalse();
    assertThat(r.body()).doesNotContain("secret");
    assertThat(old).isNotNull();
    assertThat(old.path("current").asBoolean()).isFalse();
    assertThat(old.path("keysTotal").isNull()).isTrue();

    assertThat(s.path("backfillRuns").size()).isEqualTo(1);
    JsonNode b = s.path("backfillRuns").get(0);
    assertThat(b.path("id").asLong()).isEqualTo(run);
    assertThat(b.path("fromYear").asInt()).isEqualTo(2020);
    assertThat(b.path("toYear").asInt()).isEqualTo(2022);
    assertThat(b.path("snapshotDate").asString()).isEqualTo("2026-10-01");
    assertThat(b.path("state").asString()).isEqualTo("RUNNING");
    assertThat(b.path("filesDone").asInt()).isEqualTo(2);
    assertThat(b.path("filesTotal").asInt()).isEqualTo(3);
    assertThat(b.path("recordsRead").asLong()).isEqualTo(150);
    assertThat(b.path("recordsKept").asLong()).isEqualTo(50);
    assertThat(b.path("worksCreated").asLong()).isEqualTo(42);

    assertThat(s.path("finderRollouts").size()).isEqualTo(2);
    assertThat(s.at("/finderRollouts/0/configHash").asString()).isEqualTo("h2");
    assertThat(s.at("/finderRollouts/0/enqueuedAt").asString()).startsWith("2026-11-12T05:00");
    assertThat(s.at("/finderRollouts/0/baseline").asBoolean()).isFalse();
    assertThat(s.at("/finderRollouts/1/configHash").asString()).isEqualTo("h1");
    assertThat(s.at("/finderRollouts/1/enqueuedAt").isNull()).isTrue();
    assertThat(s.at("/finderRollouts/1/baseline").asBoolean()).isTrue();

    jdbc.update("DELETE FROM backfill_run");
    jdbc.update("DELETE FROM finder_rollout");
    jdbc.update("DELETE FROM xr_release WHERE key IN (910001, 910002)");
  }

  @Test
  void withoutToken401() throws Exception {
    assertThat(get(null).statusCode()).isEqualTo(401);
    assertThat(get("wrong").statusCode()).isEqualTo(401);
  }

  @Test
  void statusListsLayersAndRoutes() throws Exception {
    jdbc.update("DELETE FROM layer_health");
    jdbc.update("DELETE FROM source_route");
    long cn = jdbc.queryForObject("INSERT INTO source (openalex_id, title, origin, tier, country) "
        + "VALUES ('SC','c','MANUAL','FOLLOWED','CN') RETURNING id", Long.class);
    jdbc.update("INSERT INTO source_route (source_id, layer, config, status, origin) VALUES "
        + "(?, 'MAGTECH', '{\"a\":1}', 'ACTIVE', 'SEED'), (?, 'MAGTECH', '{\"a\":2}', 'BROKEN', 'SEED'), "
        + "(?, 'OAI', '{}', 'ACTIVE', 'SEED')", cn, cn, cn);
    jdbc.update("INSERT INTO layer_health (layer, day, state, failed_runs, yield, median, miss_share) VALUES "
        + "('OPENALEX', (now() AT TIME ZONE 'UTC')::date - 1, 'FAILING', 1, 10, 70, 0.4), "
        + "('OPENALEX', (now() AT TIME ZONE 'UTC')::date - 30, 'OK', 0, 10, 70, 0)");
    jdbc.update("DELETE FROM layer_contribution");
    jdbc.update("INSERT INTO layer_contribution (day, layer, country, first_found, only_found) VALUES "
        + "('2026-01-01', 'MAGTECH', 'CN', 99, 99), "
        + "('2026-01-02', 'MAGTECH', 'CN', 2, 1), ('2026-01-02', 'MAGTECH', '', 1, 0), ('2026-01-02', 'OPENALEX', 'CN', 0, 0)");

    JsonNode s = new ObjectMapper().readTree(get("test-token").body());

    assertThat(s.path("layers").size()).isEqualTo(1); // the last 7 days only
    assertThat(s.at("/layers/0/layer").asString()).isEqualTo("OPENALEX");
    assertThat(s.at("/layers/0/state").asString()).isEqualTo("FAILING");
    assertThat(s.at("/routes/MAGTECH/ACTIVE").asLong()).isEqualTo(1);
    assertThat(s.at("/routes/MAGTECH/BROKEN").asLong()).isEqualTo(1);
    assertThat(s.at("/routes/OAI/ACTIVE").asLong()).isEqualTo(1);
    assertThat(s.at("/contribution/MAGTECH/first").asLong()).isEqualTo(3);
    assertThat(s.at("/contribution/MAGTECH/only").asLong()).isEqualTo(1);
    assertThat(s.at("/contribution/OPENALEX/first").asLong()).isEqualTo(0);
    assertThat(s.at("/contributionByCountry/CN/MAGTECH/first").asLong()).isEqualTo(2);
    assertThat(s.at("/contributionByCountry/CN/MAGTECH/only").asLong()).isEqualTo(1);
  }

  @Test
  void statusCarriesFeedLead() throws Exception {
    jdbc.update("DELETE FROM feed_lead");
    JsonNode none = new ObjectMapper().readTree(get("test-token").body());
    assertThat(none.has("feedLead")).isTrue();
    assertThat(none.path("feedLead").isNull()).isTrue();

    jdbc.update("INSERT INTO feed_lead (day, works, median_hours, p90_hours, only_feed) VALUES "
        + "('2026-12-01', 3, 1.0, 2.0, 0), ('2026-12-02', 12, 5.5, 20.25, 4)");
    JsonNode s = new ObjectMapper().readTree(get("test-token").body());
    assertThat(s.at("/feedLead/day").asString()).isEqualTo("2026-12-02");
    assertThat(s.at("/feedLead/works").asInt()).isEqualTo(12);
    assertThat(s.at("/feedLead/medianHours").asDouble()).isEqualTo(5.5);
    assertThat(s.at("/feedLead/p90Hours").asDouble()).isEqualTo(20.25);
    assertThat(s.at("/feedLead/onlyFeed").asInt()).isEqualTo(4);
  }

  @Test
  void statusReportsPdfStore() throws Exception {
    jdbc.update("DELETE FROM work_pdf_link");
    jdbc.update("DELETE FROM work_pdf");
    jdbc.update("DELETE FROM api_usage");
    long w = jdbc.queryForObject("INSERT INTO work (doi, origin, state) VALUES ('10.1/pdf', 'LIVE', 'CONTENT_RESOLVED')"
        + " RETURNING id", Long.class);
    jdbc.update("INSERT INTO work_pdf (work_id, sha256, url, bytes, store, fetched_at) VALUES "
        + "(?, 'aa', 'https://h1.example/a.pdf', 1000, 'OPEN', now()), "
        + "(?, 'bb', 'https://h1.example/b.pdf', 500, 'CLOSED', now()), "
        + "(?, 'cc', 'https://h1.example/c.pdf', 7000, 'CLOSED', now() - interval '40 days')", w, w, w);
    jdbc.update("INSERT INTO work_pdf_link (work_id, url, origin, last_try, outcome) VALUES "
        + "(?, 'https://h1.example/a.pdf', 'OAI', now(), 'OK'), (?, 'https://h1.example/x.pdf', 'OAI', now(), 'NOT_PDF'), "
        + "(?, 'https://h2.example/y.pdf', 'FEED', now(), 'ROBOTS'), (?, 'https://h2.example/z.pdf', 'FEED', NULL, NULL),"
        + "(?, 'https://h2.example/r.pdf', 'FEED', now(), 'TDM_RESERVED')", w, w, w, w, w);
    jdbc.update("INSERT INTO api_usage (service, day, calls, usd) VALUES "
        + "('PDF', (now() AT TIME ZONE 'UTC')::date, 12, 0), ('PDF_LANDING', (now() AT TIME ZONE 'UTC')::date, 3, 0),"
        + "('PDF_BACKFILL', (now() AT TIME ZONE 'UTC')::date, 40, 0)");

    JsonNode s = new ObjectMapper().readTree(get("test-token").body());

    assertThat(s.at("/pdf/stores").size()).isEqualTo(2);
    assertThat(s.at("/pdf/stores/0/store").asString()).isEqualTo("CLOSED");
    assertThat(s.at("/pdf/stores/0/files").asLong()).isEqualTo(2);
    assertThat(s.at("/pdf/stores/0/bytes").asLong()).isEqualTo(7500);
    assertThat(s.at("/pdf/stores/1/store").asString()).isEqualTo("OPEN");
    assertThat(s.at("/pdf/stores/1/files").asLong()).isEqualTo(1);
    assertThat(s.at("/pdf/bytesLast30Days").asLong()).isEqualTo(1500);
    assertThat(s.at("/pdf/usageToday/PDF").asLong()).isEqualTo(12);
    assertThat(s.at("/pdf/usageToday/PDF_LANDING").asLong()).isEqualTo(3);
    assertThat(s.at("/pdf/usageToday/PDF_BACKFILL").asLong()).isEqualTo(40);
    assertThat(s.at("/pdf/hosts").size()).isEqualTo(2);
    assertThat(s.at("/pdf/hosts/0/host").asString()).isEqualTo("h1.example");
    assertThat(s.at("/pdf/hosts/0/tried").asLong()).isEqualTo(2);
    assertThat(s.at("/pdf/hosts/0/ok").asLong()).isEqualTo(1);
    assertThat(s.at("/pdf/hosts/0/down").asLong()).isEqualTo(0);
    assertThat(s.at("/pdf/hosts/0/forbidden").asLong()).isEqualTo(0);
    assertThat(s.at("/pdf/hosts/1/host").asString()).isEqualTo("h2.example");
    assertThat(s.at("/pdf/hosts/1/tried").asLong()).isEqualTo(0);
    assertThat(s.at("/pdf/hosts/1/forbidden").asLong()).isEqualTo(2);
    assertThat(s.at("/pdf/hosts/1/skipped").asLong()).isEqualTo(0);
    jdbc.update("DELETE FROM work_pdf_link");
    jdbc.update("DELETE FROM work_pdf");
  }

  @Test
  void institutionalCounts() throws Exception {
    jdbc.update("DELETE FROM institutional_fetch");
    jdbc.update("INSERT INTO institutional_fetch (doi, publisher, api, status, bytes, outcome, fetched_at) VALUES "
        + "('10.1016/a', 'ELSEVIER', 'ELSEVIER_TDM', 200, 10, 'OK', now()), "
        + "('10.1016/b', 'ELSEVIER', 'ELSEVIER_TDM', 404, 0, 'NOT_FOUND', now() - interval '10 days'), "
        + "('10.1016/c', 'ELSEVIER', 'ELSEVIER_TDM', 200, 10, 'OK', now() - interval '40 days'), "
        + "('10.1111/d', 'WILEY', 'WILEY_TDM', 200, 10, 'OK', now() - interval '2 days')");

    JsonNode s = new ObjectMapper().readTree(get("test-token").body());

    assertThat(s.at("/institutional/ELSEVIER/today").asLong()).isEqualTo(1);
    assertThat(s.at("/institutional/ELSEVIER/last30Days").asLong()).isEqualTo(2);
    assertThat(s.at("/institutional/WILEY/today").asLong()).isEqualTo(0);
    assertThat(s.at("/institutional/WILEY/last30Days").asLong()).isEqualTo(1);
    jdbc.update("DELETE FROM institutional_fetch");
  }

  @Test
  void listsUnmappedLicencesMostSeenFirst() throws Exception {
    jdbc.update("DELETE FROM licence_unmapped");
    jdbc.update("INSERT INTO licence_unmapped (origin, value, seen, example) VALUES "
        + "('CROSSREF', 'https://www.elsevier.com/tdm/userlicense/1.0/', 120, '10.1/a'), "
        + "('OAI', 'Free to read', 7, 'oai:x:1'), ('JATS', 'license-type=open-access', 30, 'work:9')");
    JsonNode s = new ObjectMapper().readTree(get("test-token").body());
    assertThat(s.path("unmappedLicences").valueStream().map(n -> n.path("origin").asString()).toList())
        .containsExactly("CROSSREF", "JATS", "OAI");
    assertThat(s.at("/unmappedLicences/0/seen").asLong()).isEqualTo(120);
    assertThat(s.at("/unmappedLicences/0/example").asString()).isEqualTo("10.1/a");

    HttpRequest.Builder b = HttpRequest.newBuilder(URI.create("http://localhost:" + port
        + "/api/admin/licences?origin=OAI")).header("X-Admin-Token", "test-token");
    JsonNode oai = new ObjectMapper().readTree(HttpClient.newHttpClient().send(b.build(),
        HttpResponse.BodyHandlers.ofString()).body());
    assertThat(oai).hasSize(1);
    assertThat(oai.get(0).path("value").asString()).isEqualTo("Free to read");
    HttpRequest.Builder bad = HttpRequest.newBuilder(URI.create("http://localhost:" + port
        + "/api/admin/licences?limit=0")).header("X-Admin-Token", "test-token");
    assertThat(HttpClient.newHttpClient().send(bad.build(), HttpResponse.BodyHandlers.ofString()).statusCode())
        .isEqualTo(400);
    jdbc.update("DELETE FROM licence_unmapped");
  }

  HttpResponse<String> patchLicence(String body) throws Exception {
    return HttpClient.newHttpClient().send(HttpRequest.newBuilder(URI.create("http://localhost:" + port
        + "/api/admin/licences")).header("X-Admin-Token", "test-token").header("Content-Type", "application/json")
        .method("PATCH", HttpRequest.BodyPublishers.ofString(body)).build(), HttpResponse.BodyHandlers.ofString());
  }

  @Test
  void anIgnoredLicenceIsListedOnlyAsIgnored() throws Exception {
    jdbc.update("DELETE FROM licence_unmapped");
    jdbc.update("INSERT INTO licence_unmapped (origin, value, seen, example) VALUES "
        + "('CROSSREF', 'http://www.springer.com/tdm', 120, '10.1/a'), ('OAI', 'Free to read', 7, 'oai:x:1')");
    HttpResponse<String> r = patchLicence("{\"origin\":\"CROSSREF\",\"value\":\"http://www.springer.com/tdm\","
        + "\"ignored\":true}");
    assertThat(r.statusCode()).isEqualTo(200);
    assertThat(new ObjectMapper().readTree(r.body()).path("ignoredAt").isNull()).isFalse();

    JsonNode s = new ObjectMapper().readTree(get("test-token").body());
    assertThat(s.path("unmappedLicences").valueStream().map(n -> n.path("value").asString()).toList())
        .containsExactly("Free to read");
    HttpRequest.Builder b = HttpRequest.newBuilder(URI.create("http://localhost:" + port
        + "/api/admin/licences?ignored=true")).header("X-Admin-Token", "test-token");
    JsonNode ignored = new ObjectMapper().readTree(HttpClient.newHttpClient().send(b.build(),
        HttpResponse.BodyHandlers.ofString()).body());
    assertThat(ignored.valueStream().map(n -> n.path("value").asString()).toList())
        .containsExactly("http://www.springer.com/tdm");

    assertThat(patchLicence("{\"origin\":\"CROSSREF\",\"value\":\"http://www.springer.com/tdm\",\"ignored\":false}")
        .statusCode()).isEqualTo(200);
    assertThat(new ObjectMapper().readTree(get("test-token").body()).path("unmappedLicences")).hasSize(2);
    assertThat(patchLicence("{\"origin\":\"OAI\",\"value\":\"unknown\",\"ignored\":true}").statusCode())
        .isEqualTo(404);
    assertThat(patchLicence("{\"origin\":\"OAI\",\"value\":\"Free to read\"}").statusCode()).isEqualTo(400);
    jdbc.update("DELETE FROM licence_unmapped");
  }
}

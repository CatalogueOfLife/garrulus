package org.catalogueoflife.garrulus.web.api;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.ArrayList;
import java.util.List;
import org.catalogueoflife.garrulus.web.AbstractPostgresIT;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

@org.springframework.context.annotation.Import(AdminSourceControllerIT.Resolver.class)
class AdminSourceControllerIT extends AbstractPostgresIT {

  /** No DNS in the tests: the homepages' names resolve through the fake resolver. */
  @org.springframework.boot.test.context.TestConfiguration
  static class Resolver {
    @org.springframework.context.annotation.Bean
    org.catalogueoflife.garrulus.store.net.PublicHost.Resolver hostResolver() {
      return RouteConfigCheckTest.FAKE;
    }
  }

  static final ObjectMapper JSON = new ObjectMapper();

  @LocalServerPort int port;
  @Autowired JdbcTemplate jdbc;
  @Autowired org.catalogueoflife.garrulus.store.source.SourceDistinctMapper distinct;

  @BeforeEach
  void clean() {
    jdbc.update("DELETE FROM task");
    jdbc.update("DELETE FROM subscription WHERE label IN ('Old Journal', 'Other')");
    jdbc.update("DELETE FROM app_user WHERE email = 'ceased@example.org' OR email LIKE 't12%@example.org'");
    jdbc.update("DELETE FROM work");
    jdbc.update("DELETE FROM source_redirect");
    jdbc.update("DELETE FROM source");
  }

  long source(String openalexId, String title, String tier, boolean active, boolean onboarded) {
    return jdbc.queryForObject(
        "INSERT INTO source (openalex_id, title, tier, origin, active, works_per_year, onboarded_at) "
            + "VALUES (?, ?, ?, 'MANUAL', ?, 120, CASE WHEN ? THEN now() END) RETURNING id",
        Long.class, openalexId, title, tier, active, onboarded);
  }

  HttpResponse<String> call(String method, String path, String body, String token) throws Exception {
    HttpRequest.Builder b = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
        .header("Content-Type", "application/json")
        .method(method, body == null ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofString(body));
    if (token != null) {
      b.header("X-Admin-Token", token);
    }
    return HttpClient.newHttpClient().send(b.build(), HttpResponse.BodyHandlers.ofString());
  }

  long onboardTasks(long id) {
    return jdbc.queryForObject(
        "SELECT count(*) FROM task WHERE type = 'ONBOARD_SOURCE' AND dedup_key = ?", Long.class, "onboard:" + id);
  }

  @Test
  void patchTierFollowed() throws Exception {
    long id = source("S1", "Zootaxa", "CANDIDATE", true, false);
    HttpResponse<String> r = call("PATCH", "/api/admin/sources/" + id, "{\"tier\":\"FOLLOWED\"}", "test-token");
    assertThat(r.statusCode()).isEqualTo(200);
    assertThat(JSON.readTree(r.body()).path("tier").asString()).isEqualTo("FOLLOWED");
    assertThat(jdbc.queryForMap("SELECT tier, tier_set_by FROM source WHERE id = ?", id))
        .containsEntry("tier", "FOLLOWED").containsEntry("tier_set_by", "ADMIN");
    assertThat(onboardTasks(id)).isEqualTo(1);
    var task = jdbc.queryForMap("SELECT payload::text AS p, priority FROM task WHERE dedup_key = ?", "onboard:" + id);
    assertThat(JSON.readTree((String) task.get("p")).path("sourceId").asLong()).isEqualTo(id);
    assertThat(((Number) task.get("priority")).intValue()).isEqualTo(2); // BACKFILL

    // promoting again while the task is still live does not add a second one
    assertThat(call("PATCH", "/api/admin/sources/" + id, "{\"tier\":\"FOLLOWED\"}", "test-token").statusCode())
        .isEqualTo(200);
    assertThat(onboardTasks(id)).isEqualTo(1);
  }

  @Test
  void noOnboardingWhenAlreadyOnboardedInactiveOrNotPromoted() throws Exception {
    long done = source("S2", "A", "CANDIDATE", true, true);
    long inactive = source("S3", "B", "CANDIDATE", false, false);
    long demoted = source("S4", "C", "CANDIDATE", true, false);
    call("PATCH", "/api/admin/sources/" + done, "{\"tier\":\"FOLLOWED\"}", "test-token");
    call("PATCH", "/api/admin/sources/" + inactive, "{\"tier\":\"FOLLOWED\"}", "test-token");
    call("PATCH", "/api/admin/sources/" + demoted, "{\"tier\":\"EXCLUDED\",\"active\":false}", "test-token");
    // (the promotion of `done` queues its feed discovery: promotionEnqueuesAutoDiscovery)
    assertThat(jdbc.queryForObject("SELECT count(*) FROM task WHERE type <> 'DISCOVER_FEEDS'", Long.class)).isZero();
    assertThat(jdbc.queryForObject("SELECT active FROM source WHERE id = ?", Boolean.class, demoted)).isFalse();
    // activating a promoted, not onboarded source makes it eligible
    call("PATCH", "/api/admin/sources/" + inactive, "{\"active\":true}", "test-token");
    assertThat(onboardTasks(inactive)).isEqualTo(1);
  }

  @Test
  void promotionVerifiesPendingRoutesOnly() throws Exception {
    long id = source("S77", "Registered", "CANDIDATE", true, false);
    long pending = jdbc.queryForObject("INSERT INTO source_route (source_id, layer, config, status, origin) VALUES "
        + "(?, 'OAI', '{\"base\":\"https://j.example.org/oai\"}'::jsonb, 'PENDING', 'REGISTERED') RETURNING id",
        Long.class, id);
    jdbc.update("INSERT INTO source_route (source_id, layer, config, status, origin) VALUES "
        + "(?, 'MAGTECH', '{\"site\":\"https://j.example.org\"}'::jsonb, 'BROKEN', 'DISCOVERED')", id);
    call("PATCH", "/api/admin/sources/" + id, "{\"tier\":\"EXCLUDED\"}", "test-token");
    assertThat(jdbc.queryForList("SELECT dedup_key FROM task WHERE type = 'VERIFY_ROUTE'", String.class)).isEmpty();
    call("PATCH", "/api/admin/sources/" + id, "{\"tier\":\"FOLLOWED\"}", "test-token");
    call("PATCH", "/api/admin/sources/" + id, "{\"tier\":\"FOLLOWED\"}", "test-token");
    assertThat(jdbc.queryForList("SELECT dedup_key FROM task WHERE type = 'VERIFY_ROUTE'", String.class))
        .containsExactly("verify-route:" + pending);
  }

  List<String> discoverFeeds() {
    return jdbc.queryForList("SELECT dedup_key || ' ' || (payload->>'auto') || ' ' || priority FROM task "
        + "WHERE type = 'DISCOVER_FEEDS' ORDER BY id", String.class);
  }

  @Test
  void promotionEnqueuesAutoDiscovery() throws Exception {
    long id = source("S81", "Promoted", "CANDIDATE", true, false);
    assertThat(call("PATCH", "/api/admin/sources/" + id, "{\"tier\":\"FOLLOWED\"}", "test-token").statusCode())
        .isEqualTo(200);
    // auto: the indexer runs it only with garrulus.discovery.feeds.enabled, which web cannot read
    assertThat(discoverFeeds()).containsExactly("discover-feeds:" + id + " true 2");
    // already followed: no new trigger (and the queued one is not doubled)
    call("PATCH", "/api/admin/sources/" + id, "{\"tier\":\"FOLLOWED\"}", "test-token");
    call("PATCH", "/api/admin/sources/" + id, "{\"title\":\"Promoted again\"}", "test-token");
    assertThat(discoverFeeds()).hasSize(1);

    long excluded = source("S82", "Excluded", "CANDIDATE", true, false);
    long inactive = source("S83", "Inactive", "CANDIDATE", false, false);
    call("PATCH", "/api/admin/sources/" + excluded, "{\"tier\":\"EXCLUDED\"}", "test-token");
    call("PATCH", "/api/admin/sources/" + inactive, "{\"tier\":\"FOLLOWED\"}", "test-token");
    assertThat(discoverFeeds()).hasSize(1);
    // activating the inactive followed journal makes it followed: that is a promotion too
    call("PATCH", "/api/admin/sources/" + inactive, "{\"active\":true}", "test-token");
    assertThat(discoverFeeds()).containsExactly("discover-feeds:" + id + " true 2",
        "discover-feeds:" + inactive + " true 2");
  }

  @Test
  void discoverNowEnqueues() throws Exception {
    long id = source("S84", "Now", "FOLLOWED", true, true);
    HttpResponse<String> r = call("POST", "/api/admin/sources/" + id + "/discover-feeds", null, "test-token");
    assertThat(r.statusCode()).isEqualTo(202);
    long task = JSON.readTree(r.body()).path("id").asLong();
    assertThat(jdbc.queryForObject("SELECT id FROM task WHERE type = 'DISCOVER_FEEDS'", Long.class)).isEqualTo(task);
    // manual, at LIVE; its own key, so that neither a queued automatic task (which waits for the switch) nor the
    // sweep's task at BACKFILL swallows it
    assertThat(discoverFeeds()).containsExactly("discover-feeds:" + id + ":now false 0");
    // a double click gives the same task
    assertThat(JSON.readTree(call("POST", "/api/admin/sources/" + id + "/discover-feeds", null, "test-token").body())
        .path("id").asLong()).isEqualTo(task);
    assertThat(call("POST", "/api/admin/sources/999999/discover-feeds", null, "test-token").statusCode())
        .isEqualTo(404);
    assertThat(call("POST", "/api/admin/sources/" + id + "/discover-feeds", null, "wrong").statusCode()).isEqualTo(401);
    // without the header a session write, which needs XSRF first
    assertThat(call("POST", "/api/admin/sources/" + id + "/discover-feeds", null, null).statusCode()).isEqualTo(403);
    assertThat(discoverFeeds()).hasSize(1);
  }

  @Test
  void detailShowsFeedDiscovery() throws Exception {
    long id = source("S85", "Discovered", "FOLLOWED", true, true);
    long none = source("S86", "Never", "FOLLOWED", true, true);
    jdbc.update("INSERT INTO source_feed_discovery (source_id, run_at, outcome, candidates) VALUES "
        + "(?, '2026-12-20T03:00:00Z', 'UNCONFIRMED', ?::jsonb)", id,
        "[{\"url\":\"https://j.example.org/feed\",\"origin\":\"page\",\"format\":\"RSS 2.0\",\"items\":4,"
            + "\"belongs\":{\"" + id + "\":\"NO_EVIDENCE\"},\"recommended\":true}]");
    JsonNode d = JSON.readTree(call("GET", "/api/admin/sources/" + id, null, "test-token").body());
    JsonNode f = d.path("feedDiscovery");
    assertThat(f.path("outcome").asString()).isEqualTo("UNCONFIRMED");
    assertThat(f.path("runAt").asString()).startsWith("2026-12-20T03:00");
    assertThat(f.path("candidates").isArray()).isTrue();
    assertThat(f.path("candidates").get(0).path("url").asString()).isEqualTo("https://j.example.org/feed");
    assertThat(f.path("candidates").get(0).path("belongs").path(String.valueOf(id)).asString())
        .isEqualTo("NO_EVIDENCE");
    JsonNode n = JSON.readTree(call("GET", "/api/admin/sources/" + none, null, "test-token").body());
    assertThat(n.path("feedDiscovery").isMissingNode() || n.path("feedDiscovery").isNull()).isTrue();
  }

  @Test
  void unknownSource404() throws Exception {
    assertThat(call("PATCH", "/api/admin/sources/999999", "{\"tier\":\"FOLLOWED\"}", "test-token").statusCode())
        .isEqualTo(404);
  }

  @Test
  void oldTierValuesAre400() throws Exception {
    long id = source("S4", "Old tiers", "CANDIDATE", true, false);
    assertThat(call("PATCH", "/api/admin/sources/" + id, "{\"tier\":\"CORE\"}", "test-token").statusCode())
        .isEqualTo(400);
    assertThat(call("PATCH", "/api/admin/sources/" + id, "{\"tier\":\"BROAD\"}", "test-token").statusCode())
        .isEqualTo(400);
    assertThat(call("POST", "/api/admin/sources/bulk-tier", "{\"filter\":{},\"tier\":\"BROAD\",\"expected\":1}",
        "test-token").statusCode()).isEqualTo(400);
    assertThat(call("POST", "/api/admin/sources", "{\"openalexId\":\"S1\",\"tier\":\"CORE\"}", "test-token")
        .statusCode()).isEqualTo(400);
    assertThat(call("GET", "/api/admin/sources?tier=CORE", null, "test-token").statusCode()).isEqualTo(400);
    assertThat(call("GET", "/api/admin/sources?proposal=PROMOTE", null, "test-token").statusCode()).isEqualTo(400);
    assertThat(jdbc.queryForObject("SELECT tier FROM source WHERE id = ?", String.class, id)).isEqualTo("CANDIDATE");
  }

  @Test
  void badTier400() throws Exception {
    long id = source("S5", "D", "CANDIDATE", true, false);
    assertThat(call("PATCH", "/api/admin/sources/" + id, "{\"tier\":\"GOLD\"}", "test-token").statusCode())
        .isEqualTo(400);
    assertThat(call("PATCH", "/api/admin/sources/" + id, "{}", "test-token").statusCode()).isEqualTo(400);
    assertThat(call("POST", "/api/admin/sources", "{\"openalexId\":\"S1\",\"tier\":\"GOLD\"}", "test-token")
        .statusCode()).isEqualTo(400);
    assertThat(call("POST", "/api/admin/sources", "{\"tier\":\"FOLLOWED\"}", "test-token").statusCode()).isEqualTo(400);
    assertThat(call("GET", "/api/admin/sources?tier=GOLD", null, "test-token").statusCode()).isEqualTo(400);
    assertThat(call("GET", "/api/admin/sources?limit=501", null, "test-token").statusCode()).isEqualTo(400);
    assertThat(jdbc.queryForObject("SELECT tier FROM source WHERE id = ?", String.class, id)).isEqualTo("CANDIDATE");
  }

  @Test
  void withoutToken401() throws Exception {
    long id = source("S6", "E", "CANDIDATE", true, false);
    assertThat(call("GET", "/api/admin/sources", null, null).statusCode()).isEqualTo(401);
    assertThat(call("GET", "/api/admin/sources", null, "wrong").statusCode()).isEqualTo(401);
    // without the header a write is a session write, which needs XSRF first (ADR-0006, amendment M6b)
    assertThat(call("PATCH", "/api/admin/sources/" + id, "{\"tier\":\"FOLLOWED\"}", null).statusCode()).isEqualTo(403);
    assertThat(call("POST", "/api/admin/sources", "{\"openalexId\":\"S7\"}", "wrong").statusCode()).isEqualTo(401);
    assertThat(jdbc.queryForObject("SELECT tier FROM source WHERE id = ?", String.class, id)).isEqualTo("CANDIDATE");
    assertThat(jdbc.queryForObject("SELECT count(*) FROM task", Long.class)).isZero();
  }

  @Test
  void adminListFiltersByCollection() throws Exception {
    jdbc.update("DELETE FROM collection WHERE slug IN ('listcol', 'emptycol')");
    long a = source("S20", "Inside A", "FOLLOWED", true, true);
    long b = source("S21", "Inside B", "CANDIDATE", false, false);
    source("S22", "Outside", "FOLLOWED", true, true);
    long c = jdbc.queryForObject("INSERT INTO collection (slug, title) VALUES ('listcol', 'List') RETURNING id", Long.class);
    jdbc.update("INSERT INTO collection (slug, title) VALUES ('emptycol', 'Empty')");
    jdbc.update("INSERT INTO collection_source (collection_id, source_id, origin) VALUES (?, ?, 'ADMIN'), (?, ?, 'RULE')",
        c, a, c, b);
    // every member, public or not
    JsonNode page = JSON.readTree(call("GET", "/api/admin/sources?collection=listcol", null, "test-token").body());
    assertThat(page.path("total").asInt()).isEqualTo(2);
    assertThat(page.path("items")).extracting(n -> n.path("id").asLong()).containsExactly(a, b);
    // with the other filters (AND)
    page = JSON.readTree(call("GET", "/api/admin/sources?collection=listcol&tier=FOLLOWED", null, "test-token").body());
    assertThat(page.path("total").asInt()).isEqualTo(1);
    assertThat(JSON.readTree(call("GET", "/api/admin/sources?collection=emptycol", null, "test-token").body())
        .path("total").asInt()).isZero();
    // an unknown slug is a 400, as on the public list
    assertThat(call("GET", "/api/admin/sources?collection=nope", null, "test-token").statusCode()).isEqualTo(400);
    jdbc.update("DELETE FROM collection WHERE slug IN ('listcol', 'emptycol')");
  }

  @Test
  void listFiltersAndPages() throws Exception {
    source("S10", "Zootaxa", "FOLLOWED", true, true);
    source("S11", "ZooKeys", "FOLLOWED", true, false);
    source("S12", "Other", "FOLLOWED", false, false);
    JsonNode page = JSON.readTree(call("GET", "/api/admin/sources", null, "test-token").body());
    assertThat(page.path("total").asInt()).isEqualTo(3);
    JsonNode all = page.path("items");
    assertThat(all.size()).isEqualTo(3);
    JsonNode first = all.get(0);
    assertThat(first.propertyNames()).contains("id", "openalexId", "title", "tier", "active",
        "onboardedAt", "lastHarvested", "worksPerYear");
    assertThat(first.path("openalexId").asString()).isEqualTo("S10");
    assertThat(first.path("worksPerYear").asInt()).isEqualTo(120);
    assertThat(JSON.readTree(call("GET", "/api/admin/sources?tier=FOLLOWED&active=true&q=zookeys", null, "test-token")
        .body()).path("items").size()).isEqualTo(1);
    JsonNode paged = JSON.readTree(call("GET", "/api/admin/sources?limit=2&offset=2", null, "test-token").body());
    assertThat(paged.path("items").size()).isEqualTo(1);
    assertThat(paged.path("total").asInt()).isEqualTo(3);
  }

  @Test
  void addSourceEnqueuesAddSourceAndAnswers202() throws Exception {
    HttpResponse<String> r = call("POST", "/api/admin/sources", "{\"openalexId\":\"S4210\",\"tier\":\"FOLLOWED\"}",
        "test-token");
    assertThat(r.statusCode()).isEqualTo(202);
    var task = jdbc.queryForMap("SELECT payload::text AS p, dedup_key FROM task WHERE type = 'ADD_SOURCE'");
    JsonNode p = JSON.readTree((String) task.get("p"));
    assertThat(p.path("openalexId").asString()).isEqualTo("S4210");
    assertThat(p.path("tier").asString()).isEqualTo("FOLLOWED");
    assertThat(task.get("dedup_key")).isEqualTo("add-source:S4210");
  }

  @Test
  void addByIssnAndTitleEnqueuesAddSource() throws Exception {
    HttpResponse<String> r = call("POST", "/api/admin/sources",
        "{\"issn\":\"0253116x\",\"title\":\"  Linzer biologische   Beiträge \",\"tier\":\"FOLLOWED\"}", "test-token");
    assertThat(r.statusCode()).isEqualTo(202);
    assertThat(JSON.readTree(r.body()).path("id").asLong()).isPositive();
    var task = jdbc.queryForMap("SELECT payload::text AS p, dedup_key FROM task WHERE type = 'ADD_SOURCE'");
    JsonNode p = JSON.readTree((String) task.get("p"));
    assertThat(p.path("issn").asString()).isEqualTo("0253-116X");
    assertThat(p.path("title").asString()).isEqualTo("Linzer biologische Beiträge");
    assertThat(p.path("tier").asString()).isEqualTo("FOLLOWED");
    assertThat(p.has("openalexId")).isFalse();
    assertThat(task.get("dedup_key")).isEqualTo("add-source:issn:0253-116X");
  }

  @Test
  void addByIssnOfAKnownJournalIs409WithIt() throws Exception {
    long id = source(null, "Linzer biologische Beiträge", "CANDIDATE", true, false);
    jdbc.update("UPDATE source SET issns = '{0253-116X}' WHERE id = ?", id);
    HttpResponse<String> r = call("POST", "/api/admin/sources",
        "{\"issn\":\"0253-116X\",\"title\":\"LBB\",\"tier\":\"FOLLOWED\"}", "test-token");
    assertThat(r.statusCode()).isEqualTo(409);
    JsonNode b = JSON.readTree(r.body());
    assertThat(b.path("sourceId").asLong()).isEqualTo(id);
    assertThat(b.path("title").asString()).isEqualTo("Linzer biologische Beiträge");
    assertThat(jdbc.queryForObject("SELECT count(*) FROM task", Long.class)).isZero();
  }

  @Test
  void addNeedsOneWayInAndAValidIssnAndTitle() throws Exception {
    String[] bad = {
      "{\"issn\":\"0253-1160\",\"title\":\"Bad check digit\",\"tier\":\"FOLLOWED\"}",
      "{\"issn\":\"0253-116X\",\"tier\":\"FOLLOWED\"}",
      "{\"issn\":\"0253-116X\",\"title\":\"   \",\"tier\":\"FOLLOWED\"}",
      "{\"issn\":\"0253-116X\",\"title\":\"" + "x".repeat(501) + "\",\"tier\":\"FOLLOWED\"}",
      "{\"issn\":\"0253-116X\",\"title\":\"Both\",\"openalexId\":\"S1\",\"tier\":\"FOLLOWED\"}",
      "{\"issn\":\"0253-116X\",\"title\":\"Excluded\",\"tier\":\"EXCLUDED\"}",
    };
    for (String body : bad) {
      assertThat(call("POST", "/api/admin/sources", body, "test-token").statusCode()).as(body).isEqualTo(400);
    }
    assertThat(jdbc.queryForObject("SELECT count(*) FROM task", Long.class)).isZero();
  }

  private static String sha12(String s) throws Exception {
    byte[] d = java.security.MessageDigest.getInstance("SHA-1").digest(s.getBytes(java.nio.charset.StandardCharsets.UTF_8));
    return java.util.HexFormat.of().formatHex(d).substring(0, 12);
  }

  @Test
  void addWithoutIssnQueuesAddSource() throws Exception {
    HttpResponse<String> r = call("POST", "/api/admin/sources",
        "{\"title\":\"  Zoo   Taxa \",\"homepage\":\" https://www.mapress.com/zt/ \",\"tier\":\"FOLLOWED\","
            + "\"route\":{\"layer\":\"OAI\",\"config\":{\"base\":\"https://www.mapress.com/oai\"}}}",
        "test-token");
    assertThat(r.statusCode()).isEqualTo(202);
    assertThat(JSON.readTree(r.body()).path("id").asLong()).isPositive();
    var task = jdbc.queryForMap("SELECT payload::text AS p, dedup_key FROM task WHERE type = 'ADD_SOURCE'");
    JsonNode p = JSON.readTree((String) task.get("p"));
    assertThat(p.path("title").asString()).isEqualTo("Zoo Taxa");
    assertThat(p.path("homepage").asString()).isEqualTo("https://www.mapress.com/zt/");
    assertThat(p.path("tier").asString()).isEqualTo("FOLLOWED");
    assertThat(p.path("route").path("layer").asString()).isEqualTo("OAI");
    assertThat(p.path("route").path("config").path("base").asString()).isEqualTo("https://www.mapress.com/oai");
    assertThat(p.has("issn")).isFalse();
    assertThat(task.get("dedup_key")).isEqualTo("add-source:site:mapress.com:" + sha12("zoo taxa"));
  }

  @Test
  void addWithoutIssnRouteIsOptional() throws Exception {
    assertThat(call("POST", "/api/admin/sources",
        "{\"title\":\"Zoores\",\"homepage\":\"https://www.zoores.ac.cn/\",\"tier\":\"CANDIDATE\"}", "test-token")
        .statusCode()).isEqualTo(202);
    JsonNode p = JSON.readTree(jdbc.queryForObject("SELECT payload::text FROM task WHERE type = 'ADD_SOURCE'",
        String.class));
    assertThat(p.path("route").isNull() || p.path("route").isMissingNode()).isTrue();
  }

  @Test
  void addWithoutIssnNeedsHomepage() throws Exception {
    String[] bad = {
      "{\"title\":\"No homepage\",\"tier\":\"FOLLOWED\"}",
      "{\"title\":\"Blank homepage\",\"homepage\":\"  \",\"tier\":\"FOLLOWED\"}",
      "{\"title\":\"Private\",\"homepage\":\"http://intranet.example.org/\",\"tier\":\"FOLLOWED\"}",
      "{\"title\":\"Not a URL\",\"homepage\":\"not a url\",\"tier\":\"FOLLOWED\"}",
      "{\"title\":\"  \",\"homepage\":\"https://www.mapress.com/\",\"tier\":\"FOLLOWED\"}",
      "{\"title\":\"Excluded\",\"homepage\":\"https://www.mapress.com/\",\"tier\":\"EXCLUDED\"}",
      "{\"title\":\"Bad layer\",\"homepage\":\"https://www.mapress.com/\",\"tier\":\"FOLLOWED\","
          + "\"route\":{\"layer\":\"NOPE\",\"config\":{}}}",
      "{\"title\":\"Private route\",\"homepage\":\"https://www.mapress.com/\",\"tier\":\"FOLLOWED\","
          + "\"route\":{\"layer\":\"OAI\",\"config\":{\"base\":\"http://intranet.example.org/oai\"}}}",
      "{\"title\":\"Route without config\",\"homepage\":\"https://www.mapress.com/\",\"tier\":\"FOLLOWED\","
          + "\"route\":{\"layer\":\"OAI\"}}",
    };
    for (String body : bad) {
      assertThat(call("POST", "/api/admin/sources", body, "test-token").statusCode()).as(body).isEqualTo(400);
    }
    assertThat(jdbc.queryForObject("SELECT count(*) FROM task", Long.class)).isZero();
  }

  @Test
  void addWithoutIssnDuplicateIs409() throws Exception {
    long id = source(null, "Zoo Taxa", "CANDIDATE", true, false);
    jdbc.update("UPDATE source SET homepage = 'http://mapress.com/zt' WHERE id = ?", id);
    // same title key (case, punctuation) and the same host apart from www
    HttpResponse<String> r = call("POST", "/api/admin/sources",
        "{\"title\":\"ZOO-TAXA.\",\"homepage\":\"https://www.mapress.com/other\",\"tier\":\"FOLLOWED\"}", "test-token");
    assertThat(r.statusCode()).isEqualTo(409);
    JsonNode b = JSON.readTree(r.body());
    assertThat(b.path("sourceId").asLong()).isEqualTo(id);
    assertThat(b.path("title").asString()).isEqualTo("Zoo Taxa");
    assertThat(jdbc.queryForObject("SELECT count(*) FROM task", Long.class)).isZero();
    // another title on that host, or the title on another host, is a new journal
    assertThat(call("POST", "/api/admin/sources",
        "{\"title\":\"Other Journal\",\"homepage\":\"https://www.mapress.com/other\",\"tier\":\"FOLLOWED\"}",
        "test-token").statusCode()).isEqualTo(202);
    assertThat(call("POST", "/api/admin/sources",
        "{\"title\":\"Zoo Taxa\",\"homepage\":\"https://www.zoores.ac.cn/\",\"tier\":\"FOLLOWED\"}",
        "test-token").statusCode()).isEqualTo(202);
  }

  @Test
  void patchTitleIsTheAdminsAndSurvivesSeeding() throws Exception {
    long id = source("S20", "0253-116X", "FOLLOWED", true, false);
    HttpResponse<String> r = call("PATCH", "/api/admin/sources/" + id,
        "{\"title\":\" Linzer biologische Beiträge \"}", "test-token");
    assertThat(r.statusCode()).isEqualTo(200);
    assertThat(JSON.readTree(r.body()).path("title").asString()).isEqualTo("Linzer biologische Beiträge");
    assertThat(jdbc.queryForMap("SELECT title, title_set_by, tier FROM source WHERE id = ?", id))
        .containsEntry("title", "Linzer biologische Beiträge").containsEntry("title_set_by", "ADMIN")
        .containsEntry("tier", "FOLLOWED");
    // the monthly seeding (upsertSeed) refreshes the metadata but keeps the admin's title
    jdbc.update("INSERT INTO source (openalex_id, title, origin) VALUES ('S20', 'OpenAlex title', 'SEED_TOPIC') "
        + "ON CONFLICT (openalex_id) DO UPDATE SET title = CASE WHEN source.title_set_by = 'ADMIN' THEN source.title "
        + "ELSE EXCLUDED.title END");
    assertThat(jdbc.queryForObject("SELECT title FROM source WHERE id = ?", String.class, id))
        .isEqualTo("Linzer biologische Beiträge");
    assertThat(call("PATCH", "/api/admin/sources/" + id, "{\"title\":\"  \"}", "test-token").statusCode())
        .isEqualTo(400);
  }

  @Test
  void listSearchesTitleIssnAndOpenAlexId() throws Exception {
    long lbb = source(null, "Linzer biologische Beiträge", "FOLLOWED", true, false);
    jdbc.update("UPDATE source SET issns = '{0253-116X}' WHERE id = ?", lbb);
    long stapfia = source("S4393913985", "Stapfia", "CANDIDATE", true, false);
    jdbc.update("UPDATE source SET issn_l = '0252-192X', issns = '{0252-192X,2960-4087}' WHERE id = ?", stapfia);
    source("S9", "Zootaxa", "FOLLOWED", true, false);
    for (String[] c : new String[][] {
        {"linzer", String.valueOf(lbb)}, {"0253116x", String.valueOf(lbb)}, {"0253-116X", String.valueOf(lbb)},
        {"2960-4087", String.valueOf(stapfia)}, {"0252192X", String.valueOf(stapfia)},
        {"s4393913985", String.valueOf(stapfia)}, {"https://openalex.org/S4393913985", String.valueOf(stapfia)}}) {
      JsonNode items = JSON.readTree(call("GET", "/api/admin/sources?q=" + java.net.URLEncoder.encode(c[0],
          java.nio.charset.StandardCharsets.UTF_8), null, "test-token").body()).path("items");
      assertThat(items.size()).as(c[0]).isEqualTo(1);
      assertThat(items.get(0).path("id").asString()).as(c[0]).isEqualTo(c[1]);
    }
  }

  @Test
  void listSearchesHomepageAndRouteUrl() throws Exception {
    long j1 = source("S31", "Journal One", "FOLLOWED", true, false);
    long j2 = source("S32", "Journal Two", "FOLLOWED", true, false);
    jdbc.update("UPDATE source SET homepage = 'https://www.ex.org/j1' WHERE id = ?", j1);
    jdbc.update("UPDATE source SET homepage = 'https://ex.org/j2' WHERE id = ?", j2);
    route(j1, "FEED", "ACTIVE", "{\"url\":\"https://feeds.ex.org/j1.rss\"}");
    for (String[] c : new String[][] {
        {"ex.org", j1 + "," + j2}, {"https://ex.org/j1/issue/5", String.valueOf(j1)},
        {"feeds.ex.org/j1.rss", String.valueOf(j1)}, {"Journal Two", String.valueOf(j2)}}) {
      JsonNode items = JSON.readTree(call("GET", "/api/admin/sources?sort=id&q=" + java.net.URLEncoder.encode(c[0],
          java.nio.charset.StandardCharsets.UTF_8), null, "test-token").body()).path("items");
      List<String> ids = new ArrayList<>();
      items.forEach(i -> ids.add(i.path("id").asString()));
      assertThat(String.join(",", ids)).as(c[0]).isEqualTo(c[1]);
    }
  }

  @Test
  void listKeepsJournalsMissingAWorkingRouteOrAHomepage() throws Exception {
    long feed = source("S41", "Gap Feed", "FOLLOWED", true, false);
    long broken = source("S42", "Gap Broken", "FOLLOWED", true, false);
    long none = source("S43", "Gap None", "FOLLOWED", true, false);
    jdbc.update("UPDATE source SET homepage = 'https://gap.ex/feed' WHERE id = ?", feed);
    route(feed, "FEED", "ACTIVE", "{\"url\":\"https://gap.ex/feed.rss\"}");
    route(broken, "FEED", "BROKEN", "{\"url\":\"https://gap.ex/broken.rss\"}");
    for (String[] c : new String[][] {
        {"missingRoute=FEED", broken + "," + none}, {"homepage=false", broken + "," + none},
        {"homepage=true", String.valueOf(feed)}, {"missingRoute=OAI&homepage=true", String.valueOf(feed)}}) {
      JsonNode page = JSON.readTree(call("GET", "/api/admin/sources?sort=id&" + c[0], null, "test-token").body());
      List<String> ids = new ArrayList<>();
      page.path("items").forEach(i -> ids.add(i.path("id").asString()));
      assertThat(String.join(",", ids)).as(c[0]).isEqualTo(c[1]);
      assertThat(page.path("total").asInt()).as(c[0]).isEqualTo(ids.size());
    }
    assertThat(call("GET", "/api/admin/sources?missingRoute=RSS", null, "test-token").statusCode()).isEqualTo(400);
  }

  long route(long sourceId, String layer, String status, String config) {
    return jdbc.queryForObject("INSERT INTO source_route (source_id, layer, config, status, origin) VALUES "
        + "(?, ?, ?::jsonb, ?, 'SEED') RETURNING id", Long.class, sourceId, layer, config, status);
  }

  String routeStatus(long id) {
    return jdbc.queryForObject("SELECT status || '/' || coalesce(last_error, '') FROM source_route WHERE id = ?",
        String.class, id);
  }

  @Test
  void ceasingPausesRoutesAndNotesFollows() throws Exception {
    long successor = source("S10", "New Journal", "FOLLOWED", true, true);
    long id = source("S11", "Old Journal", "FOLLOWED", true, true);
    long active = route(id, "OAI", "ACTIVE", "{\"base\":\"https://a.example.org/oai\"}");
    long verified = route(id, "OAI", "VERIFIED", "{\"base\":\"https://b.example.org/oai\"}");
    long pending = route(id, "MAGTECH", "PENDING", "{\"site\":\"https://c.example.org\"}");
    long broken = route(id, "EUROPEPMC", "BROKEN", "{\"issns\":[\"1234-5679\"]}");
    long user = jdbc.queryForObject("INSERT INTO app_user (email) VALUES ('ceased@example.org') RETURNING id", Long.class);
    jdbc.update("INSERT INTO subscription (user_id, type, target, label) VALUES (?, 'SOURCE', ?, 'Old Journal')", user,
        String.valueOf(id));
    jdbc.update("INSERT INTO subscription (user_id, type, target, label) VALUES (?, 'SOURCE', ?, 'Other')", user,
        String.valueOf(successor));

    HttpResponse<String> r = call("PATCH", "/api/admin/sources/" + id, "{\"publicationStatus\":\"CEASED\","
        + "\"ceasedReason\":\"TITLE_CHANGE\",\"lastIssueYear\":2019,\"continuedBy\":" + successor + "}", "test-token");
    assertThat(r.statusCode()).isEqualTo(200);
    JsonNode v = JSON.readTree(r.body());
    assertThat(v.path("publicationStatus").asString()).isEqualTo("CEASED");
    assertThat(v.path("lastIssueYear").asInt()).isEqualTo(2019);
    assertThat(jdbc.queryForMap("SELECT publication_status, ceased_reason, status_set_by, continued_by, "
        + "status_changed IS NOT NULL AS changed FROM source WHERE id = ?", id))
        .containsEntry("ceased_reason", "TITLE_CHANGE").containsEntry("status_set_by", "ADMIN")
        .containsEntry("continued_by", successor).containsEntry("changed", true);
    assertThat(routeStatus(active)).isEqualTo("PAUSED/journal ceased");
    assertThat(routeStatus(verified)).isEqualTo("PAUSED/journal ceased");
    assertThat(routeStatus(pending)).isEqualTo("PAUSED/journal ceased");
    assertThat(routeStatus(broken)).isEqualTo("BROKEN/");
    assertThat(jdbc.queryForObject("SELECT xr_note FROM subscription WHERE target = ?", String.class, String.valueOf(id)))
        .isEqualTo("Ceased publication · last issue 2019. Continued as New Journal.");
    assertThat(jdbc.queryForObject("SELECT xr_note FROM subscription WHERE target = ?", String.class,
        String.valueOf(successor))).isNull();
    // no onboarding or verification is queued for a ceased journal
    assertThat(jdbc.queryForObject("SELECT count(*) FROM task", Long.class)).isZero();
  }

  @Test
  void ceasedNeedsReason() throws Exception {
    long id = source("S12", "J", "FOLLOWED", true, true);
    assertThat(call("PATCH", "/api/admin/sources/" + id, "{\"publicationStatus\":\"CEASED\"}", "test-token")
        .statusCode()).isEqualTo(400);
    assertThat(call("PATCH", "/api/admin/sources/" + id,
        "{\"publicationStatus\":\"CEASED\",\"ceasedReason\":\"BORED\"}", "test-token").statusCode()).isEqualTo(400);
    assertThat(call("PATCH", "/api/admin/sources/" + id,
        "{\"publicationStatus\":\"CEASED\",\"ceasedReason\":\"STOPPED\",\"lastIssueYear\":1700}", "test-token")
        .statusCode()).isEqualTo(400);
    assertThat(call("PATCH", "/api/admin/sources/" + id,
        "{\"publicationStatus\":\"CEASED\",\"ceasedReason\":\"STOPPED\",\"lastIssueYear\":2999}", "test-token")
        .statusCode()).isEqualTo(400);
    assertThat(call("PATCH", "/api/admin/sources/" + id, "{\"publicationStatus\":\"GONE\"}", "test-token")
        .statusCode()).isEqualTo(400);
    assertThat(jdbc.queryForObject("SELECT publication_status FROM source WHERE id = ?", String.class, id))
        .isEqualTo("ACTIVE");
  }

  @Test
  void continuedByMustExistAndDiffer() throws Exception {
    long id = source("S13", "J", "FOLLOWED", true, true);
    String ceased = "{\"publicationStatus\":\"CEASED\",\"ceasedReason\":\"MERGED\",\"continuedBy\":";
    assertThat(call("PATCH", "/api/admin/sources/" + id, ceased + id + "}", "test-token").statusCode()).isEqualTo(400);
    assertThat(call("PATCH", "/api/admin/sources/" + id, ceased + "999999}", "test-token").statusCode()).isEqualTo(400);
    assertThat(jdbc.queryForObject("SELECT publication_status FROM source WHERE id = ?", String.class, id))
        .isEqualTo("ACTIVE");
  }

  @Test
  void reactivationPutsRoutesBackToPendingAndVerifies() throws Exception {
    long id = source("S14", "J", "FOLLOWED", true, true);
    long active = route(id, "OAI", "ACTIVE", "{\"base\":\"https://a.example.org/oai\"}");
    long manual = route(id, "MAGTECH", "PAUSED", "{\"site\":\"https://c.example.org\"}"); // paused by an admin
    call("PATCH", "/api/admin/sources/" + id, "{\"publicationStatus\":\"CEASED\",\"ceasedReason\":\"STOPPED\"}",
        "test-token");
    assertThat(routeStatus(active)).isEqualTo("PAUSED/journal ceased");
    jdbc.update("DELETE FROM task");

    HttpResponse<String> r = call("PATCH", "/api/admin/sources/" + id, "{\"publicationStatus\":\"ACTIVE\"}",
        "test-token");
    assertThat(r.statusCode()).isEqualTo(200);
    assertThat(JSON.readTree(r.body()).path("publicationStatus").asString()).isEqualTo("ACTIVE");
    assertThat(jdbc.queryForMap("SELECT ceased_reason, last_issue_year, continued_by FROM source WHERE id = ?", id))
        .containsEntry("ceased_reason", null).containsEntry("last_issue_year", null);
    assertThat(routeStatus(active)).isEqualTo("PENDING/");
    assertThat(routeStatus(manual)).isEqualTo("PAUSED/");
    assertThat(jdbc.queryForList("SELECT dedup_key FROM task WHERE type = 'VERIFY_ROUTE'", String.class))
        .containsExactly("verify-route:" + active);
    // no follow note on reactivation beyond the one of the ceasing
  }

  @Test
  void statusOnlyAndDismissOnlyPatchesAreValid() throws Exception {
    long id = source("S15", "J", "FOLLOWED", true, true);
    jdbc.update("UPDATE source SET dormant_since = current_date, dormant_evidence = '{}'::jsonb WHERE id = ?", id);
    assertThat(call("PATCH", "/api/admin/sources/" + id, "{\"dismissDormant\":true}", "test-token").statusCode())
        .isEqualTo(200);
    assertThat(jdbc.queryForMap("SELECT dormant_since, dormant_dismissed_at IS NOT NULL AS dismissed FROM source "
        + "WHERE id = ?", id)).containsEntry("dormant_since", null).containsEntry("dismissed", true);
    assertThat(call("PATCH", "/api/admin/sources/" + id, "{\"dismissDormant\":false}", "test-token").statusCode())
        .isEqualTo(400);
  }

  @Test
  void patchToTheCurrentStatusChangesNothing() throws Exception {
    long id = source("S16", "J", "FOLLOWED", true, true);
    call("PATCH", "/api/admin/sources/" + id, "{\"publicationStatus\":\"ACTIVE\"}", "test-token");
    assertThat(jdbc.queryForMap("SELECT status_changed, status_set_by FROM source WHERE id = ?", id))
        .containsEntry("status_changed", null).containsEntry("status_set_by", null);
    String ceased = "{\"publicationStatus\":\"CEASED\",\"ceasedReason\":\"STOPPED\",\"lastIssueYear\":2019}";
    call("PATCH", "/api/admin/sources/" + id, ceased, "test-token");
    Object first = jdbc.queryForObject("SELECT status_changed FROM source WHERE id = ?", Object.class, id);
    assertThat(first).isNotNull();
    call("PATCH", "/api/admin/sources/" + id, ceased.replace("2019", "2020"), "test-token");
    assertThat(jdbc.queryForObject("SELECT status_changed FROM source WHERE id = ?", Object.class, id)).isEqualTo(first);
    assertThat(jdbc.queryForObject("SELECT last_issue_year FROM source WHERE id = ?", Integer.class, id)).isEqualTo(2020);
  }

  // ---- M6b Task 12: candidates, proposals, detail, disciplines, sampling

  JsonNode items(String query) throws Exception {
    HttpResponse<String> r = call("GET", "/api/admin/sources" + query, null, "test-token");
    assertThat(r.statusCode()).isEqualTo(200);
    return JSON.readTree(r.body()).path("items");
  }

  long candidate(String title, Float score, String origin, String country) {
    return jdbc.queryForObject("INSERT INTO source (title, tier, origin, country, candidate_score, issn_l, issns) "
        + "VALUES (?, 'CANDIDATE', ?, ?, ?, NULL, '{}') RETURNING id", Long.class, title, origin, country, score);
  }

  @Test
  void candidatesSortByScoreWithSignalsAndSample() throws Exception {
    long low = candidate("Low", 0.2f, "DOAJ", "DE");
    long high = candidate("High", 0.9f, "PKP_BEACON", "BR");
    long none = candidate("Unscored", null, "DOAJ", "DE");
    jdbc.update("INSERT INTO source_signal (source_id, origin, signal_key, detail) VALUES (?, 'PKP_BEACON', '', '{}'), "
        + "(?, 'DOAJ', '', '{}')", high, high);
    jdbc.update("INSERT INTO source_sample (source_id, sampled_at, route, articles, with_abstract, names_per_article, "
        + "act_share, taxgroups) VALUES (?, now() - interval '2 days', 'OAI', 5, 5, 1, 0, '{}'), "
        + "(?, now(), 'OAI', 20, 18, 7.5, 0.25, '{\"Insects\":0.8}')", high, high);
    jdbc.update("INSERT INTO source_route (source_id, layer, config, status, origin) VALUES "
        + "(?, 'OAI', '{\"base\":\"https://a.example.org/oai\"}'::jsonb, 'PENDING', 'DISCOVERED')", high);

    JsonNode page = JSON.readTree(call("GET", "/api/admin/sources?tier=CANDIDATE", null, "test-token").body());
    assertThat(page.path("total").asInt()).isEqualTo(3);
    JsonNode rows = page.path("items");
    assertThat(rows.get(0).path("id").asLong()).isEqualTo(high);
    assertThat(rows.get(1).path("id").asLong()).isEqualTo(low);
    assertThat(rows.get(2).path("id").asLong()).isEqualTo(none);
    JsonNode h = rows.get(0);
    assertThat(h.path("candidateScore").asDouble()).isCloseTo(0.9, org.assertj.core.data.Offset.offset(0.001));
    assertThat(h.path("origin").asString()).isEqualTo("PKP_BEACON");
    assertThat(h.path("country").asString()).isEqualTo("BR");
    assertThat(h.path("signalOrigins")).extracting(JsonNode::asString).containsExactlyInAnyOrder("PKP_BEACON", "DOAJ");
    assertThat(h.path("sample").path("articles").asInt()).isEqualTo(20); // the newest sample
    assertThat(h.path("sample").path("namesPerArticle").asDouble()).isEqualTo(7.5);
    assertThat(h.path("sample").path("taxgroups").path("Insects").asDouble()).isCloseTo(0.8, org.assertj.core.data.Offset.offset(0.001));
    assertThat(h.path("routes").path("PENDING").asLong()).isEqualTo(1);
    assertThat(rows.get(1).path("sample").isNull()).isTrue();
    assertThat(h.path("publicationStatus").asString()).isEqualTo("ACTIVE");
    // by title
    assertThat(items("?tier=CANDIDATE&sort=title").get(0).path("title").asString()).isEqualTo("High");
    assertThat(call("GET", "/api/admin/sources?sort=banana", null, "test-token").statusCode()).isEqualTo(400);
  }

  @Test
  void sortsByWorksHeldAndByActShare() throws Exception {
    long few = candidate("Few", 0.5f, "DOAJ", "DE");
    long many = candidate("Many", 0.1f, "DOAJ", "DE");
    long none = candidate("None", 0.9f, "DOAJ", "DE");
    for (int i = 0; i < 3; i++) {
      jdbc.update("INSERT INTO work (doi, title, year, state, origin, source_id) VALUES (?, 'w', 2024, 'INDEXED', 'LIVE', ?)",
          "10.9/many" + i, i == 0 ? few : many);
    }
    jdbc.update("INSERT INTO work (doi, title, year, state, origin, source_id) VALUES ('10.9/many3', 'w', 2024, 'INDEXED', 'LIVE', ?)", many);
    jdbc.update("UPDATE source SET act_share = 0.4 WHERE id = ?", few);
    jdbc.update("UPDATE source SET act_share = 0.05 WHERE id = ?", many);

    JsonNode byWorks = items("?tier=CANDIDATE&sort=works");
    assertThat(byWorks).extracting(n -> n.path("id").asLong()).containsExactly(many, few, none);
    assertThat(byWorks).extracting(n -> n.path("works").asLong()).containsExactly(3L, 1L, 0L);
    // the act share, highest first; a journal never measured last
    assertThat(items("?tier=CANDIDATE&sort=acts")).extracting(n -> n.path("id").asLong()).containsExactly(few, many, none);
  }

  @Test
  void filtersByOriginCountryAndRegistered() throws Exception {
    long de = candidate("De", 0.5f, "DOAJ", "DE");
    long br = candidate("Br", 0.4f, "PKP_BEACON", "BR");
    long reg = candidate("Reg", 0.1f, "REGISTERED", null);
    long viaRegistration = candidate("Via", 0.1f, "DOAJ", "DE");
    long user = jdbc.queryForObject("INSERT INTO app_user (email) VALUES ('t12a@example.org') RETURNING id", Long.class);
    jdbc.update("INSERT INTO source_registration (user_id, kind, input, state, source_id) VALUES "
        + "(?, 'ISSN', '1234-5679', 'IDENTIFIED', ?), (?, 'ISSN', '1234-5670', 'WITHDRAWN', ?)", user, viaRegistration,
        user, de);
    assertThat(items("?origin=PKP_BEACON")).extracting(n -> n.path("id").asLong()).containsExactly(br);
    assertThat(items("?country=de")).extracting(n -> n.path("id").asLong()).containsExactlyInAnyOrder(de, viaRegistration);
    assertThat(items("?registered=true")).extracting(n -> n.path("id").asLong())
        .containsExactlyInAnyOrder(reg, viaRegistration);
    assertThat(items("?registered=false")).extracting(n -> n.path("id").asLong()).containsExactlyInAnyOrder(de, br);
    assertThat(items("?registered=true").get(0).path("registrations").asInt()).isGreaterThanOrEqualTo(0);
    assertThat(items("?registered=true&sort=title").size()).isEqualTo(2);
    jdbc.update("DELETE FROM source_registration");
    jdbc.update("DELETE FROM app_user WHERE email = 't12a@example.org'");
  }

  private void setLevel(long id, String level) {
    jdbc.update("UPDATE source SET level = ?, level_set_by = 'MEASURED', level_basis = 'INDEX', level_works = 40, "
        + "level_measured_at = now(), species_per_work = 1.4, names_per_work = 1.9, act_share = 0.02 WHERE id = ?", level, id);
  }

  @Test
  void proposalsFollowTheLevel() throws Exception {
    long followedNone = harvested("S101", "Unfollow me", "FOLLOWED", null, null);
    long followedSpecies = harvested("S102", "Fine", "FOLLOWED", null, null);
    long unmeasured = harvested("S103", "Unmeasured", "FOLLOWED", null, null);
    long candSpecies = candidate("Cand species", 0.3f, "DOAJ", "DE");
    long candNone = candidate("Cand none", 0.2f, "DOAJ", "DE");
    long candNull = candidate("Cand null", 0.1f, "DOAJ", "DE");
    setLevel(followedNone, "NONE");
    setLevel(followedSpecies, "SPECIES");
    setLevel(candSpecies, "SPECIES");
    setLevel(candNone, "NONE");
    JsonNode all = items("");
    assertThat(proposal(all, followedNone)).isEqualTo("UNFOLLOW");
    assertThat(proposal(all, followedSpecies)).isNull();
    assertThat(proposal(all, unmeasured)).isNull();
    assertThat(proposal(all, candSpecies)).isEqualTo("FOLLOW");
    assertThat(proposal(all, candNone)).isEqualTo("EXCLUDE");
    assertThat(proposal(all, candNull)).isNull();
    for (JsonNode n : all) {
      if (n.path("id").asLong() == candSpecies) {
        // the evidence of the proposal
        assertThat(n.path("level").asString()).isEqualTo("SPECIES");
        assertThat(n.path("levelSetBy").asString()).isEqualTo("MEASURED");
        assertThat(n.path("levelBasis").asString()).isEqualTo("INDEX");
        assertThat(n.path("levelWorks").asInt()).isEqualTo(40);
        assertThat(n.path("speciesPerWork").asDouble()).isCloseTo(1.4, org.assertj.core.data.Offset.offset(1e-6));
        assertThat(n.path("namesPerWork").asDouble()).isCloseTo(1.9, org.assertj.core.data.Offset.offset(1e-6));
        assertThat(n.path("actShare").asDouble()).isCloseTo(0.02, org.assertj.core.data.Offset.offset(1e-6));
        assertThat(n.path("levelMeasuredAt").isNull()).isFalse();
        assertThat(n.has("nameDensity")).isFalse();
        assertThat(n.has("actRate")).isFalse();
      }
    }
    assertThat(items("?proposal=UNFOLLOW")).extracting(n -> n.path("id").asLong()).containsExactly(followedNone);
    assertThat(items("?proposal=follow")).extracting(n -> n.path("id").asLong()).containsExactly(candSpecies);
    assertThat(items("?proposal=EXCLUDE")).extracting(n -> n.path("id").asLong()).containsExactly(candNone);
    assertThat(items("?proposal=true")).extracting(n -> n.path("id").asLong())
        .containsExactlyInAnyOrder(followedNone, candSpecies, candNone);
    assertThat(call("GET", "/api/admin/sources?proposal=MAYBE", null, "test-token").statusCode()).isEqualTo(400);
    // CEASE (ZOBODAT_SERIES): an ACTIVE journal whose ZOBODAT series all end before the first year
    jdbc.update("INSERT INTO zobodat_series (series_id, title, source_id, cease_proposed) VALUES (990001, 'Old', ?, true)",
        followedSpecies);
    assertThat(proposal(items(""), followedSpecies)).isEqualTo("CEASE");
    assertThat(items("?proposal=cease")).extracting(n -> n.path("id").asLong()).containsExactly(followedSpecies);
    jdbc.update("INSERT INTO zobodat_series (series_id, title, source_id, cease_proposed) VALUES (990002, 'Current', ?, false)",
        followedSpecies);
    assertThat(proposal(items(""), followedSpecies)).isNull(); // one series is current: no proposal
    jdbc.update("DELETE FROM zobodat_series WHERE series_id IN (990001, 990002)");
    // shown, never applied
    assertThat(jdbc.queryForObject("SELECT tier FROM source WHERE id = ?", String.class, followedNone))
        .isEqualTo("FOLLOWED");
  }

  @Test
  void minScoreFilter() throws Exception {
    long low = candidate("Ms low", 0.69f, "DOAJ", "DE");
    long exact = candidate("Ms exact", 0.7f, "DOAJ", "DE");
    long high = candidate("Ms high", 0.9f, "DOAJ", "DE");
    long zero = candidate("Ms zero", 0f, "DOAJ", "DE");
    candidate("Ms unscored", null, "DOAJ", "DE");
    // a journal with exactly the minimum stays, though 0.7 is stored as a little less
    assertThat(items("?tier=CANDIDATE&minScore=0.7")).extracting(n -> n.path("id").asLong()).containsExactly(high, exact);
    // with 0 every journal that has a score
    assertThat(items("?tier=CANDIDATE&minScore=0")).extracting(n -> n.path("id").asLong())
        .containsExactly(high, exact, low, zero);
    assertThat(items("?tier=CANDIDATE&minScore=")).hasSize(5);
    for (String bad : List.of("1.1", "-0.1", "NaN", "high")) {
      assertThat(call("GET", "/api/admin/sources?minScore=" + bad, null, "test-token").statusCode()).as(bad).isEqualTo(400);
      assertThat(call("POST", "/api/admin/sources/bulk-tier",
          "{\"filter\":{\"minScore\":\"" + bad + "\"},\"tier\":\"EXCLUDED\",\"expected\":0}", "test-token").statusCode())
          .as(bad).isEqualTo(400);
    }
    // "all journals of this filter" changes these only
    HttpResponse<String> r = call("POST", "/api/admin/sources/bulk-tier",
        "{\"filter\":{\"tier\":\"CANDIDATE\",\"minScore\":\"0.7\"},\"tier\":\"EXCLUDED\",\"expected\":2}", "test-token");
    assertThat(r.statusCode()).isEqualTo(200);
    assertThat(jdbc.queryForList("SELECT id FROM source WHERE tier = 'EXCLUDED'", Long.class))
        .containsExactlyInAnyOrder(exact, high);
  }

  @Test
  void levelFilter() throws Exception {
    long species = harvested("S141", "Lf species", "FOLLOWED", null, null);
    long none = harvested("S142", "Lf none", "FOLLOWED", null, null);
    long unmeasured = harvested("S143", "Lf unmeasured", "FOLLOWED", null, null);
    setLevel(species, "SPECIES");
    setLevel(none, "NONE");
    assertThat(items("?level=SPECIES")).extracting(n -> n.path("id").asLong()).containsExactly(species);
    assertThat(items("?level=species")).extracting(n -> n.path("id").asLong()).containsExactly(species);
    assertThat(items("?level=NONE")).extracting(n -> n.path("id").asLong()).containsExactly(none);
    assertThat(items("?level=UNMEASURED")).extracting(n -> n.path("id").asLong()).containsExactly(unmeasured);
    assertThat(items("?level=")).hasSize(3);
    assertThat(call("GET", "/api/admin/sources?level=GOLD", null, "test-token").statusCode()).isEqualTo(400);
  }

  @Test
  void pinAndReleaseLevel() throws Exception {
    long id = harvested("S151", "Pin me", "FOLLOWED", null, null);
    setLevel(id, "NONE");
    HttpResponse<String> r = call("PATCH", "/api/admin/sources/" + id, "{\"level\":\"species\"}", "test-token");
    assertThat(r.statusCode()).isEqualTo(200);
    JsonNode detail = JSON.readTree(call("GET", "/api/admin/sources/" + id, null, "test-token").body()).path("source");
    assertThat(detail.path("level").asString()).isEqualTo("SPECIES");
    assertThat(detail.path("levelSetBy").asString()).isEqualTo("ADMIN");
    r = call("PATCH", "/api/admin/sources/" + id, "{\"releaseLevel\":true}", "test-token");
    assertThat(r.statusCode()).isEqualTo(200);
    detail = JSON.readTree(call("GET", "/api/admin/sources/" + id, null, "test-token").body()).path("source");
    assertThat(detail.path("level").asString()).isEqualTo("SPECIES");
    assertThat(detail.path("levelSetBy").asString()).isEqualTo("MEASURED");
    assertThat(call("PATCH", "/api/admin/sources/" + id, "{\"level\":\"GOLD\"}", "test-token").statusCode())
        .isEqualTo(400);
  }

  @Test
  void pinAndReleaseTogetherIs400() throws Exception {
    long id = harvested("S152", "Pin both", "FOLLOWED", null, null);
    assertThat(call("PATCH", "/api/admin/sources/" + id, "{\"level\":\"SPECIES\",\"releaseLevel\":true}",
        "test-token").statusCode()).isEqualTo(400);
    assertThat(jdbc.queryForObject("SELECT level_set_by FROM source WHERE id = ?", String.class, id))
        .isEqualTo("MEASURED");
  }

  @Test
  void candidateTitlesAndSamples() throws Exception {
    long strong = candidate("Strong", 0.5f, "DOAJ", "DE");
    jdbc.update("INSERT INTO source_sample (source_id, route, articles, with_abstract, names_per_article, "
        + "species_per_article, act_share, titles) VALUES (?, 'CROSSREF', 20, 20, 6, 4.5, 0.3, "
        + "'[{\"title\":\"A new <i>Aus</i>\",\"names\":3,\"act\":true}]')", strong);
    JsonNode all = items("?tier=CANDIDATE");
    JsonNode sample = all.get(0).path("sample");
    assertThat(all.get(0).path("id").asLong()).isEqualTo(strong);
    assertThat(sample.path("speciesPerArticle").asDouble()).isEqualTo(4.5);
    assertThat(sample.path("titles").get(0).path("title").asString()).isEqualTo("A new <i>Aus</i>");
    assertThat(sample.path("titles").get(0).path("act").asBoolean()).isTrue();
  }

  @Test
  void sampleStatsByLevel() throws Exception {
    long a = harvested("S161", "Stats a", "FOLLOWED", null, null);
    long b = harvested("S162", "Stats b", "FOLLOWED", null, null);
    long c = harvested("S163", "Stats c", "FOLLOWED", null, null);
    long cand = candidate("Stats cand", 0.3f, "DOAJ", "DE");
    long candNone = candidate("Stats cand none", 0.3f, "DOAJ", "DE");
    setLevel(a, "TAXONOMIC");
    setLevel(b, "SPECIES");
    setLevel(cand, "BROAD");
    setLevel(candNone, "NONE");
    jdbc.update("INSERT INTO source_sample (source_id, route, articles, with_abstract, names_per_article, "
        + "species_per_article, act_share) VALUES (?, 'CROSSREF', 12, 12, 5, 3, 0.25), (?, 'CROSSREF', 12, 12, 2, 1, 0),"
        + " (?, 'CROSSREF', 10, 10, 1, 0.5, 0), (?, 'CROSSREF', 3, 3, 9, 9, 0.5)", a, b, cand, c);
    HttpResponse<String> r = call("GET", "/api/admin/sources/sample-stats", null, "test-token");
    assertThat(r.statusCode()).isEqualTo(200);
    JsonNode stats = JSON.readTree(r.body());
    assertThat(stats.has("thresholds")).isFalse();
    JsonNode tiers = stats.path("tiers");
    assertThat(tiers).hasSize(2);
    JsonNode followed = tiers.get(0);
    assertThat(followed.path("tier").asString()).isEqualTo("FOLLOWED");
    assertThat(followed.path("journals").asLong()).isEqualTo(3);
    assertThat(followed.path("sampled").asLong()).isEqualTo(2); // c's newest sample has too few articles
    assertThat(followed.path("p50").asDouble()).isEqualTo(2.0);
    assertThat(followed.path("withActs").asLong()).isEqualTo(1);
    assertThat(followed.path("levels").path("TAXONOMIC").asLong()).isEqualTo(1);
    assertThat(followed.path("levels").path("SPECIES").asLong()).isEqualTo(1);
    assertThat(followed.path("levels").path("BROAD").asLong()).isZero();
    assertThat(followed.path("levels").path("NONE").asLong()).isZero();
    assertThat(followed.path("levels").path("UNMEASURED").asLong()).isEqualTo(1);
    JsonNode candidates = tiers.get(1);
    assertThat(candidates.path("tier").asString()).isEqualTo("CANDIDATE");
    assertThat(candidates.path("journals").asLong()).isEqualTo(2);
    assertThat(candidates.path("sampled").asLong()).isEqualTo(1);
    assertThat(candidates.path("p50").asDouble()).isEqualTo(0.5);
    assertThat(candidates.path("levels").path("BROAD").asLong()).isEqualTo(1);
    assertThat(candidates.path("levels").path("NONE").asLong()).isEqualTo(1);
    assertThat(stats.path("proposals").path("FOLLOW").asLong()).isEqualTo(1);
    assertThat(stats.path("proposals").path("EXCLUDE").asLong()).isEqualTo(1);
    assertThat(call("GET", "/api/admin/sources/sample-stats", null, null).statusCode()).isNotEqualTo(200);
  }

  @Test
  void bulkTierByLevelFilter() throws Exception {
    long none1 = harvested("S171", "Bulk level none 1", "FOLLOWED", null, null);
    long none2 = harvested("S172", "Bulk level none 2", "FOLLOWED", null, null);
    long fine = harvested("S173", "Bulk level fine", "FOLLOWED", null, null);
    setLevel(none1, "NONE");
    setLevel(none2, "NONE");
    setLevel(fine, "SPECIES");
    HttpResponse<String> r = call("POST", "/api/admin/sources/bulk-tier",
        "{\"filter\":{\"level\":\"NONE\",\"tier\":\"FOLLOWED\"},\"tier\":\"CANDIDATE\",\"expected\":2}", "test-token");
    assertThat(r.statusCode()).isEqualTo(200);
    assertThat(JSON.readTree(r.body()).path("changed").asInt()).isEqualTo(2);
    assertThat(jdbc.queryForObject("SELECT tier FROM source WHERE id = ?", String.class, none1)).isEqualTo("CANDIDATE");
    assertThat(jdbc.queryForObject("SELECT tier FROM source WHERE id = ?", String.class, none2)).isEqualTo("CANDIDATE");
    assertThat(jdbc.queryForObject("SELECT tier FROM source WHERE id = ?", String.class, fine)).isEqualTo("FOLLOWED");
    assertThat(call("POST", "/api/admin/sources/bulk-tier",
        "{\"filter\":{\"level\":\"GOLD\"},\"tier\":\"CANDIDATE\",\"expected\":0}", "test-token").statusCode())
        .isEqualTo(400);
  }

  @Test
  void bulkTierChangesEveryJournalOfTheFilter() throws Exception {
    List<Long> broad = new java.util.ArrayList<>();
    for (int i = 0; i < 3; i++) broad.add(candidate("Bulk broad " + i, 0.3f, "DOAJ", "DE"));
    long already = harvested("S131", "Bulk already broad", "FOLLOWED", null, null);
    long other = candidate("Bulk other", 0.3f, "DOAJ", "DE");
    for (long id : broad) setLevel(id, "SPECIES");
    String filter = "{\"tier\":\"CANDIDATE\",\"proposal\":\"FOLLOW\",\"q\":\"Bulk\"}";
    // the total the admin saw no longer holds: nothing is changed
    HttpResponse<String> stale = call("POST", "/api/admin/sources/bulk-tier",
        "{\"filter\":" + filter + ",\"tier\":\"FOLLOWED\",\"expected\":2}", "test-token");
    assertThat(stale.statusCode()).isEqualTo(409);
    assertThat(JSON.readTree(stale.body()).path("total").asLong()).isEqualTo(3);
    assertThat(jdbc.queryForObject("SELECT count(*) FROM source WHERE tier = 'FOLLOWED' AND title LIKE 'Bulk broad%'",
        Long.class)).isZero();

    HttpResponse<String> r = call("POST", "/api/admin/sources/bulk-tier",
        "{\"filter\":" + filter + ",\"tier\":\"FOLLOWED\",\"expected\":3}", "test-token");
    assertThat(r.statusCode()).isEqualTo(200);
    JsonNode body = JSON.readTree(r.body());
    assertThat(body.path("changed").asInt()).isEqualTo(3);
    assertThat(body.path("failed").size()).isZero();
    for (long id : broad) {
      assertThat(jdbc.queryForMap("SELECT tier, tier_set_by FROM source WHERE id = ?", id))
          .containsEntry("tier", "FOLLOWED").containsEntry("tier_set_by", "ADMIN");
      // promoted as a single PATCH does it: onboarding queued
      assertThat(jdbc.queryForObject("SELECT count(*) FROM task WHERE dedup_key = ?", Long.class, "onboard:" + id))
          .isEqualTo(1);
    }
    assertThat(jdbc.queryForObject("SELECT tier FROM source WHERE id = ?", String.class, other)).isEqualTo("CANDIDATE");

    // a journal already at the tier is left alone
    HttpResponse<String> same = call("POST", "/api/admin/sources/bulk-tier",
        "{\"filter\":{\"q\":\"Bulk already\"},\"tier\":\"FOLLOWED\",\"expected\":1}", "test-token");
    assertThat(JSON.readTree(same.body()).path("unchanged").asInt()).isEqualTo(1);
    assertThat(jdbc.queryForObject("SELECT tier_set_by FROM source WHERE id = ?", String.class, already))
        .isNotEqualTo("ADMIN");

    assertThat(call("POST", "/api/admin/sources/bulk-tier", "{\"filter\":{\"sort\":\"id\"},\"tier\":\"FOLLOWED\","
        + "\"expected\":1}", "test-token").statusCode()).isEqualTo(400);
    assertThat(call("POST", "/api/admin/sources/bulk-tier", "{\"filter\":{},\"tier\":\"GOLD\",\"expected\":1}",
        "test-token").statusCode()).isEqualTo(400);
    assertThat(call("POST", "/api/admin/sources/bulk-tier", "{\"filter\":{},\"tier\":\"FOLLOWED\"}", "test-token")
        .statusCode()).isEqualTo(400);
    assertThat(call("POST", "/api/admin/sources/bulk-tier", "{\"filter\":{},\"tier\":\"FOLLOWED\",\"expected\":1}",
        null).statusCode()).isNotEqualTo(200);
  }

  long harvested(String oa, String title, String tier, Float actRate, Float nameDensity) {
    return jdbc.queryForObject("INSERT INTO source (openalex_id, title, tier, origin, active, onboarded_at, act_share, "
        + "species_per_work) VALUES (?, ?, ?, 'MANUAL', true, now(), ?, ?) RETURNING id", Long.class, oa, title, tier,
        actRate, nameDensity);
  }

  static String proposal(JsonNode rows, long id) {
    for (JsonNode n : rows) {
      if (n.path("id").asLong() == id) return n.path("proposal").isNull() ? null : n.path("proposal").asString();
    }
    throw new AssertionError("source " + id + " not listed");
  }

  @Test
  void dormantAndRevivalProposalsShown() throws Exception {
    long dormant = harvested("S111", "Dormant", "FOLLOWED", 0.1f, 5f);
    jdbc.update("UPDATE source SET dormant_since = current_date, dormant_evidence = '{\"lastPublished\":\"2024-01-01\"}'"
        + "::jsonb WHERE id = ?", dormant);
    long ceased = harvested("S112", "Ceased", "FOLLOWED", 0.1f, 5f);
    jdbc.update("UPDATE source SET publication_status = 'CEASED', ceased_reason = 'STOPPED', status_set_by = 'ADMIN', "
        + "status_changed = now() - interval '30 days' WHERE id = ?", ceased);
    // a re-offer bumps last_seen but is no evidence; dated evidence newer than the status change is
    jdbc.update("INSERT INTO source_signal (source_id, origin, signal_key, first_seen, last_seen, detail) VALUES "
        + "(?, 'DOAJ', '', now() - interval '400 days', now(), '{}')", ceased);
    long stale = harvested("S113", "StaleCeased", "FOLLOWED", 0.1f, 5f);
    jdbc.update("UPDATE source SET publication_status = 'CEASED', ceased_reason = 'STOPPED', status_changed = now() "
        + "- interval '30 days' WHERE id = ?", stale);
    jdbc.update("INSERT INTO source_signal (source_id, origin, signal_key, detail) VALUES "
        + "(?, 'BLR', '', ('{\"lastSeen\":\"' || (current_date - 90) || '\"}')::jsonb)", stale);
    long revived = harvested("S114", "Revived", "FOLLOWED", 0.1f, 5f);
    jdbc.update("UPDATE source SET publication_status = 'CEASED', ceased_reason = 'STOPPED', status_changed = now() "
        + "- interval '30 days' WHERE id = ?", revived);
    jdbc.update("INSERT INTO source_signal (source_id, origin, signal_key, detail) VALUES "
        + "(?, 'BLR', '', ('{\"lastSeen\":\"' || (current_date - 3) || '\"}')::jsonb)", revived);

    // a PKP signal alone is no dated evidence
    long pkp = harvested("S115", "PkpOnly", "FOLLOWED", 0.1f, 5f);
    jdbc.update("UPDATE source SET publication_status = 'CEASED', ceased_reason = 'STOPPED', status_changed = now() "
        + "- interval '30 days' WHERE id = ?", pkp);
    jdbc.update("INSERT INTO source_signal (source_id, origin, signal_key, detail) VALUES "
        + "(?, 'PKP_BEACON', '', '{\"records2025\":40}'::jsonb)", pkp);
    // malformed dates must not break the list
    long bad = harvested("S116", "BadDate", "FOLLOWED", 0.1f, 5f);
    jdbc.update("UPDATE source SET publication_status = 'CEASED', ceased_reason = 'STOPPED', status_changed = now() "
        + "- interval '30 days' WHERE id = ?", bad);
    jdbc.update("INSERT INTO source_signal (source_id, origin, signal_key, detail) VALUES "
        + "(?, 'BLR', '', '{\"lastSeen\":\"garbage\"}'::jsonb), (?, 'BLR', 'b', '{\"lastSeen\":\"2026-02-31\"}'::jsonb),"
        + " (?, 'BLR', 'c', '{\"lastSeen\":7}'::jsonb)", bad, bad, bad);
    // a leap day is a real day
    long leap = harvested("S120", "LeapDay", "FOLLOWED", 0.1f, 5f);
    jdbc.update("UPDATE source SET publication_status = 'CEASED', ceased_reason = 'STOPPED', status_changed = "
        + "'2023-06-01' WHERE id = ?", leap);
    jdbc.update("INSERT INTO source_signal (source_id, origin, signal_key, detail) VALUES "
        + "(?, 'BLR', '', '{\"lastSeen\":\"2024-02-29T10:00:00Z\"}'::jsonb)", leap);
    // an excluded journal: only a recent registration (a user asking again) proposes a revival, a BLR sighting does not
    long exReg = harvested("S117", "ExcludedAsked", "EXCLUDED", null, null);
    jdbc.update("INSERT INTO source_signal (source_id, origin, signal_key, detail) VALUES (?, 'REGISTERED', '1', '{}'::jsonb)",
        exReg);
    long exBlr = harvested("S118", "ExcludedBlr", "EXCLUDED", null, null);
    jdbc.update("INSERT INTO source_signal (source_id, origin, signal_key, detail) VALUES "
        + "(?, 'BLR', '', ('{\"lastSeen\":\"' || (current_date - 3) || '\"}')::jsonb)", exBlr);
    long exOld = harvested("S119", "ExcludedOld", "EXCLUDED", null, null);
    jdbc.update("INSERT INTO source_signal (source_id, origin, signal_key, first_seen, detail) VALUES "
        + "(?, 'REGISTERED', '2', now() - interval '200 days', '{}'::jsonb)", exOld);

    JsonNode all = items("");
    assertThat(flag(all, pkp, "revival")).isFalse();
    assertThat(flag(all, bad, "revival")).isFalse();
    assertThat(flag(all, leap, "revival")).isTrue();
    assertThat(flag(all, exReg, "revival")).isTrue();
    assertThat(flag(all, exBlr, "revival")).isFalse();
    assertThat(flag(all, exOld, "revival")).isFalse();
    assertThat(flag(all, dormant, "dormant")).isTrue();
    assertThat(flag(all, ceased, "revival")).isFalse();
    assertThat(flag(all, stale, "revival")).isFalse();
    assertThat(flag(all, revived, "revival")).isTrue();
    assertThat(flag(all, revived, "dormant")).isFalse();
    assertThat(items("?dormant=true")).extracting(n -> n.path("id").asLong()).containsExactly(dormant);
    assertThat(items("?revival=true")).extracting(n -> n.path("id").asLong())
        .containsExactlyInAnyOrder(revived, exReg, leap);
    // never applied
    assertThat(jdbc.queryForObject("SELECT publication_status FROM source WHERE id = ?", String.class, revived))
        .isEqualTo("CEASED");
    JsonNode detail = JSON.readTree(call("GET", "/api/admin/sources/" + dormant, null, "test-token").body());
    assertThat(detail.path("dormantSince").asString()).isNotEmpty();
    assertThat(detail.path("dormantEvidence").path("lastPublished").asString()).isEqualTo("2024-01-01");
  }

  static boolean flag(JsonNode rows, long id, String name) {
    for (JsonNode n : rows) if (n.path("id").asLong() == id) return n.path(name).asBoolean();
    throw new AssertionError("source " + id + " not listed");
  }

  @Test
  void detailShowsRegistrationNoteAndRoutes() throws Exception {
    long id = candidate("Registered Journal", 0.3f, "REGISTERED", "NL");
    long user = jdbc.queryForObject("INSERT INTO app_user (email, display_name) VALUES ('t12b@example.org', 'Ada Reg') "
        + "RETURNING id", Long.class);
    long reg = jdbc.queryForObject("INSERT INTO source_registration (user_id, kind, input, note, state, outcome, "
        + "source_id, tier_at_identification) VALUES (?, 'ISSN', '1234-5679', 'please add, it is full of beetles', "
        + "'IDENTIFIED', 'NEW_CANDIDATE', ?, 'CANDIDATE') RETURNING id", Long.class, user, id);
    jdbc.update("INSERT INTO source_signal (source_id, origin, signal_key, detail) VALUES (?, 'REGISTERED', ?, "
        + "'{\"input\":\"1234-5679\"}'::jsonb), (?, 'DOAJ', '', '{\"title\":\"x\"}'::jsonb)", id,
        String.valueOf(reg), id);
    jdbc.update("INSERT INTO source_route (source_id, layer, config, status, origin) VALUES "
        + "(?, 'OAI', '{\"base\":\"https://a.example.org/oai\"}'::jsonb, 'PENDING', 'REGISTERED')", id);
    jdbc.update("INSERT INTO source_classification_raw (source_id, scheme, code, label, share, rank) VALUES "
        + "(?, 'OPENALEX_SUBFIELD', '1109', 'Insect Science', 0.6, 0)", id);
    jdbc.update("UPDATE source SET subfields = '{1109}', primary_subfield = '1109', discipline_source = 'OPENALEX' "
        + "WHERE id = ?", id);

    HttpResponse<String> r = call("GET", "/api/admin/sources/" + id, null, "test-token");
    assertThat(r.statusCode()).isEqualTo(200);
    JsonNode d = JSON.readTree(r.body());
    assertThat(d.at("/source/id").asLong()).isEqualTo(id);
    assertThat(d.at("/source/registrations").asInt()).isEqualTo(1);
    JsonNode registered = null;
    for (JsonNode s : d.path("signals")) if (s.path("origin").asString().equals("REGISTERED")) registered = s;
    assertThat(registered).isNotNull();
    assertThat(registered.at("/detail/note").asString()).isEqualTo("please add, it is full of beetles");
    assertThat(registered.at("/detail/userDisplayName").asString()).isEqualTo("Ada Reg");
    assertThat(registered.at("/detail/input").asString()).isEqualTo("1234-5679");
    assertThat(d.path("signals").size()).isEqualTo(2);
    assertThat(d.at("/routes/0/layer").asString()).isEqualTo("OAI");
    assertThat(d.at("/routes/0/config/base").asString()).isEqualTo("https://a.example.org/oai");
    assertThat(d.at("/registrations/0/note").asString()).isEqualTo("please add, it is full of beetles");
    assertThat(d.at("/registrations/0/userDisplayName").asString()).isEqualTo("Ada Reg");
    assertThat(d.path("disciplines")).extracting(JsonNode::asString).containsExactly("1109");
    assertThat(d.path("disciplineSetBy").asString()).isEqualTo("DERIVED");
    assertThat(d.path("disciplineSource").asString()).isEqualTo("OPENALEX");
    assertThat(d.at("/classifications/0/code").asString()).isEqualTo("1109");
    assertThat(call("GET", "/api/admin/sources/999999", null, "test-token").statusCode()).isEqualTo(404);
    jdbc.update("DELETE FROM app_user WHERE email = 't12b@example.org'");
  }

  @Test
  void adminDisciplinesOverride() throws Exception {
    long id = candidate("D", null, "DOAJ", null);
    HttpResponse<String> r = call("PATCH", "/api/admin/sources/" + id, "{\"disciplines\":[\"1109\",\"1110\"]}",
        "test-token");
    assertThat(r.statusCode()).isEqualTo(200);
    assertThat(jdbc.queryForMap("SELECT subfields::text AS s, primary_subfield, discipline_set_by, discipline_source "
        + "FROM source WHERE id = ?", id)).containsEntry("s", "{1109,1110}").containsEntry("primary_subfield", "1109")
        .containsEntry("discipline_set_by", "ADMIN").containsEntry("discipline_source", "ADMIN");
    // the nightly derivation leaves it alone (updateDisciplines skips ADMIN rows)
    JsonNode d = JSON.readTree(call("GET", "/api/admin/sources/" + id, null, "test-token").body());
    assertThat(d.path("disciplineSetBy").asString()).isEqualTo("ADMIN");
    assertThat(call("PATCH", "/api/admin/sources/" + id, "{\"releaseDisciplines\":true}", "test-token").statusCode())
        .isEqualTo(200);
    assertThat(jdbc.queryForObject("SELECT discipline_set_by FROM source WHERE id = ?", String.class, id))
        .isEqualTo("DERIVED");
    // an empty list is a valid override: the journal has none
    assertThat(call("PATCH", "/api/admin/sources/" + id, "{\"disciplines\":[]}", "test-token").statusCode())
        .isEqualTo(200);
    assertThat(jdbc.queryForMap("SELECT subfields::text AS s, primary_subfield, discipline_set_by FROM source "
        + "WHERE id = ?", id)).containsEntry("s", "{}").containsEntry("primary_subfield", null)
        .containsEntry("discipline_set_by", "ADMIN");
  }

  @Test
  void retiredDisciplineRejected() throws Exception {
    long id = candidate("D2", null, "DOAJ", null);
    jdbc.update("INSERT INTO discipline (code, label, replaced_by, sort_order) VALUES ('9998', 'Retired', '1103', 99) "
        + "ON CONFLICT DO NOTHING");
    try {
      assertThat(call("PATCH", "/api/admin/sources/" + id, "{\"disciplines\":[\"9998\"]}", "test-token").statusCode())
          .isEqualTo(400);
      assertThat(call("PATCH", "/api/admin/sources/" + id, "{\"disciplines\":[\"1109\",\"0000\"]}", "test-token")
          .statusCode()).isEqualTo(400);
      assertThat(jdbc.queryForObject("SELECT discipline_set_by FROM source WHERE id = ?", String.class, id))
          .isEqualTo("DERIVED");
    } finally {
      jdbc.update("DELETE FROM discipline WHERE code = '9998'");
    }
  }

  @Test
  void acceptRegisteredJournalStartsOnboarding() throws Exception {
    long id = jdbc.queryForObject("INSERT INTO source (title, tier, origin, issn_l, issns) VALUES ('Crossref only', "
        + "'CANDIDATE', 'REGISTERED', '1234-5679', '{1234-5679}') RETURNING id", Long.class);
    assertThat(call("PATCH", "/api/admin/sources/" + id, "{\"tier\":\"FOLLOWED\"}", "test-token").statusCode())
        .isEqualTo(200);
    assertThat(onboardTasks(id)).isEqualTo(1);
    // the registration view shows the source's current tier
    assertThat(jdbc.queryForObject("SELECT tier FROM source WHERE id = ?", String.class, id)).isEqualTo("FOLLOWED");
  }

  @Test
  void sampleTriggerQueuesTask() throws Exception {
    long id = candidate("S", null, "DOAJ", null);
    HttpResponse<String> r = call("POST", "/api/admin/sources/" + id + "/sample", null, "test-token");
    assertThat(r.statusCode()).isEqualTo(202);
    var task = jdbc.queryForMap("SELECT type, payload::text AS p, priority, dedup_key FROM task WHERE type = 'SAMPLE_SOURCE'");
    JsonNode p = JSON.readTree((String) task.get("p"));
    assertThat(p.path("sourceId").asLong()).isEqualTo(id);
    assertThat(p.path("force").asBoolean()).isTrue();
    assertThat(((Number) task.get("priority")).intValue()).isZero(); // LIVE
    assertThat((String) task.get("dedup_key")).isEqualTo("sample:" + id + ":manual:"
        + java.time.LocalDate.now(java.time.ZoneOffset.UTC));
    assertThat(call("POST", "/api/admin/sources/999999/sample", null, "test-token").statusCode()).isEqualTo(404);
    assertThat(call("POST", "/api/admin/sources/" + id + "/sample", null, null).statusCode()).isEqualTo(403);
  }

  @Test
  void adminReadsAreNotCached() throws Exception {
    assertThat(call("GET", "/api/admin/sources", null, "test-token").headers().firstValue("Cache-Control"))
        .contains("no-store");
  }

  // --- homepage and ISSNs added later -------------------------------------------------------------------------------

  @Test
  void patchHomepage() throws Exception {
    long id = source("S50", "Zootaxa", "FOLLOWED", true, true);
    HttpResponse<String> r = call("PATCH", "/api/admin/sources/" + id,
        "{\"homepage\":\" https://www.mapress.com/zootaxa/ \"}", "test-token");
    assertThat(r.statusCode()).isEqualTo(200);
    assertThat(JSON.readTree(r.body()).path("homepage").asString()).isEqualTo("https://www.mapress.com/zootaxa/");
    assertThat(jdbc.queryForMap("SELECT homepage, homepage_set_by FROM source WHERE id = ?", id))
        .containsEntry("homepage", "https://www.mapress.com/zootaxa/").containsEntry("homepage_set_by", "ADMIN");
    // JSON null and an empty string clear it; it stays the admin's
    for (String clear : new String[] {"null", "\"\""}) {
      call("PATCH", "/api/admin/sources/" + id, "{\"homepage\":\"https://www.mapress.com/zootaxa/\"}", "test-token");
      HttpResponse<String> c = call("PATCH", "/api/admin/sources/" + id, "{\"homepage\":" + clear + "}", "test-token");
      assertThat(c.statusCode()).as(clear).isEqualTo(200);
      assertThat(jdbc.queryForMap("SELECT homepage, homepage_set_by FROM source WHERE id = ?", id))
          .as(clear).containsEntry("homepage", null).containsEntry("homepage_set_by", "ADMIN");
    }
    // a patch of another field does not touch it
    call("PATCH", "/api/admin/sources/" + id, "{\"homepage\":\"https://www.mapress.com/zootaxa/\"}", "test-token");
    call("PATCH", "/api/admin/sources/" + id, "{\"tier\":\"FOLLOWED\"}", "test-token");
    assertThat(jdbc.queryForObject("SELECT homepage FROM source WHERE id = ?", String.class, id))
        .isEqualTo("https://www.mapress.com/zootaxa/");
  }

  @Test
  void patchHomepageRejectsPrivateHost() throws Exception {
    long id = source("S51", "Zootaxa", "FOLLOWED", true, true);
    for (String url : new String[] {"http://intranet.example.org/j", "http://rebind.example.org/j",
        "http://unknown.invalid/j", "ftp://www.mapress.com/j", "not a url", "http://127.0.0.1/"}) {
      HttpResponse<String> r = call("PATCH", "/api/admin/sources/" + id, "{\"homepage\":\"" + url + "\"}", "test-token");
      assertThat(r.statusCode()).as(url).isEqualTo(400);
    }
    assertThat(jdbc.queryForMap("SELECT homepage, homepage_set_by FROM source WHERE id = ?", id))
        .containsEntry("homepage", null).containsEntry("homepage_set_by", null);
  }

  @Test
  void addIssnsQueuesIdentify() throws Exception {
    long id = source("S52", "Zootaxa", "FOLLOWED", true, true);
    jdbc.update("UPDATE source SET issn_l = '1175-5326', issns = '{1175-5326}' WHERE id = ?", id);
    HttpResponse<String> r = call("PATCH", "/api/admin/sources/" + id,
        "{\"addIssns\":[\"1175-5326\",\"eISSN 1175 5334\"]}", "test-token");
    assertThat(r.statusCode()).isEqualTo(200);
    assertThat(JSON.readTree(r.body()).path("issns").valueStream().map(JsonNode::asString).toList())
        .containsExactlyInAnyOrder("1175-5326", "1175-5334");
    var task = jdbc.queryForMap("SELECT payload::text AS p, priority, dedup_key FROM task WHERE type = 'IDENTIFY_SOURCE'");
    assertThat(task.get("dedup_key")).isEqualTo("identify:s" + id);
    assertThat(JSON.readTree((String) task.get("p")).path("sourceId").asLong()).isEqualTo(id);
    assertThat(((Number) task.get("priority")).intValue()).isEqualTo(0); // LIVE
    // the admin's addition is recorded, so seeding and identification keep it
    assertThat(jdbc.queryForObject("SELECT issns_added_by_admin::text FROM source WHERE id = ?", String.class, id))
        .isEqualTo("{1175-5326,1175-5334}");

    // an ISSN the journal already holds: nothing new, no task, no 409
    jdbc.update("DELETE FROM task");
    assertThat(call("PATCH", "/api/admin/sources/" + id, "{\"addIssns\":[\"1175-5334\"]}", "test-token").statusCode())
        .isEqualTo(200);
    assertThat(jdbc.queryForObject("SELECT count(*) FROM task", Long.class)).isZero();

    // an invalid ISSN is a 400 and nothing of the request is written
    assertThat(call("PATCH", "/api/admin/sources/" + id, "{\"addIssns\":[\"0253-116X\",\"0253-1160\"]}",
        "test-token").statusCode()).isEqualTo(400);
    assertThat(jdbc.queryForObject("SELECT count(*) FROM source WHERE id = ? AND issns @> '{0253-116X}'", Long.class, id))
        .isZero();
  }

  @Test
  void addIssnHeldElsewhereIs409() throws Exception {
    long id = source("S53", "Mine", "FOLLOWED", true, true);
    long other = source("S54", "Linzer biologische Beiträge", "CANDIDATE", true, false);
    jdbc.update("UPDATE source SET issns = '{0253-116X}' WHERE id = ?", other);
    HttpResponse<String> r = call("PATCH", "/api/admin/sources/" + id,
        "{\"addIssns\":[\"1175-5326\",\"0253-116X\"],\"title\":\"Changed\"}", "test-token");
    assertThat(r.statusCode()).isEqualTo(409);
    JsonNode b = JSON.readTree(r.body());
    assertThat(b.path("sourceId").asLong()).isEqualTo(other);
    assertThat(b.path("title").asString()).isEqualTo("Linzer biologische Beiträge");
    assertThat(jdbc.queryForObject("SELECT count(*) FROM task", Long.class)).isZero();
    assertThat(jdbc.queryForMap("SELECT issns::text AS i, title FROM source WHERE id = ?", id))
        .containsEntry("i", "{}").containsEntry("title", "Mine");
  }

  @Test
  void removeIssns() throws Exception {
    long id = source("S55", "Zootaxa", "FOLLOWED", true, true);
    jdbc.update("UPDATE source SET issn_l = '1175-5326', issns = '{1175-5326,1175-5334}' WHERE id = ?", id);
    HttpResponse<String> r = call("PATCH", "/api/admin/sources/" + id, "{\"removeIssns\":[\"1175-5334\"]}", "test-token");
    assertThat(r.statusCode()).isEqualTo(200);
    assertThat(JSON.readTree(r.body()).path("issns").valueStream().map(JsonNode::asString).toList())
        .containsExactly("1175-5326");
    assertThat(jdbc.queryForObject("SELECT issn_l FROM source WHERE id = ?", String.class, id)).isEqualTo("1175-5326");
    // the ISSN-L goes with it; the admin decides, nothing is queued
    r = call("PATCH", "/api/admin/sources/" + id, "{\"removeIssns\":[\"1175-5326\"]}", "test-token");
    assertThat(r.statusCode()).isEqualTo(200);
    assertThat(jdbc.queryForMap("SELECT issn_l, issns::text AS i FROM source WHERE id = ?", id))
        .containsEntry("issn_l", null).containsEntry("i", "{}");
    // the removal is recorded, so seeding and identification do not bring them back
    assertThat(jdbc.queryForObject("SELECT issns_removed_by_admin::text FROM source WHERE id = ?", String.class, id))
        .isEqualTo("{1175-5326,1175-5334}");
    assertThat(jdbc.queryForObject("SELECT count(*) FROM task", Long.class)).isZero();
    // an ISSN stored with a wrong check digit (as a service had it) can be removed too
    jdbc.update("UPDATE source SET issns = '{1175-5320}' WHERE id = ?", id);
    assertThat(call("PATCH", "/api/admin/sources/" + id, "{\"removeIssns\":[\"1175-5320\"]}", "test-token")
        .statusCode()).isEqualTo(200);
    assertThat(jdbc.queryForObject("SELECT issns::text FROM source WHERE id = ?", String.class, id)).isEqualTo("{}");
  }

  // ---- merging journals and the possible duplicates (journal merge, Task 4)

  long titled(String title, String openalexId, String issns) {
    return jdbc.queryForObject("INSERT INTO source (title, tier, origin, active, openalex_id, issns, homepage) "
        + "VALUES (?, 'FOLLOWED', 'MANUAL', true, ?, ?::text[], 'https://dup.example/' || ?) RETURNING id", Long.class,
        title, openalexId, issns, title.hashCode());
  }

  @Test
  void mergeQueuesTask() throws Exception {
    long from = titled("Merge From", null, "{}");
    long into = titled("Merge Into", "S900", "{}");
    HttpResponse<String> r = call("POST", "/api/admin/sources/" + from + "/merge", "{\"into\":" + into + "}",
        "test-token");
    assertThat(r.statusCode()).isEqualTo(202);
    var t = jdbc.queryForMap("SELECT id, type, payload::text AS p, priority, dedup_key FROM task WHERE type = 'MERGE_SOURCE'");
    assertThat(JSON.readTree(r.body()).path("id").asLong()).isEqualTo(((Number) t.get("id")).longValue());
    assertThat(t.get("dedup_key")).isEqualTo("merge-source:" + from);
    assertThat(((Number) t.get("priority")).intValue()).isEqualTo(0); // LIVE
    JsonNode p = JSON.readTree((String) t.get("p"));
    assertThat(p.path("from").asLong()).isEqualTo(from);
    assertThat(p.path("into").asLong()).isEqualTo(into);
    // the web app only queues the task: nothing is merged yet
    assertThat(jdbc.queryForObject("SELECT count(*) FROM source", Long.class)).isEqualTo(2);
  }

  @Test
  void mergeNeedsATokenAndAValidBody() throws Exception {
    long a = titled("Merge A", null, "{}");
    long b = titled("Merge B", null, "{}");
    assertThat(call("POST", "/api/admin/sources/" + a + "/merge", "{\"into\":" + b + "}", "wrong").statusCode())
        .isEqualTo(401);
    assertThat(call("POST", "/api/admin/sources/" + a + "/merge", "{}", "test-token").statusCode()).isEqualTo(400);
    assertThat(call("POST", "/api/admin/sources/" + a + "/merge", "{\"into\":null}", "test-token").statusCode())
        .isEqualTo(400);
    assertThat(jdbc.queryForObject("SELECT count(*) FROM task WHERE type = 'MERGE_SOURCE'", Long.class)).isZero();
  }

  @Test
  void mergeIntoSelfIs400() throws Exception {
    long a = titled("Merge Self", null, "{}");
    assertThat(call("POST", "/api/admin/sources/" + a + "/merge", "{\"into\":" + a + "}", "test-token").statusCode())
        .isEqualTo(400);
    assertThat(jdbc.queryForObject("SELECT count(*) FROM task WHERE type = 'MERGE_SOURCE'", Long.class)).isZero();
  }

  @Test
  void mergeOfTwoOpenalexJournalsIsAccepted() throws Exception {
    long a = titled("Merge OA1", "S1001", "{}");
    long b = titled("Merge OA2", "S1002", "{}");
    HttpResponse<String> r = call("POST", "/api/admin/sources/" + a + "/merge", "{\"into\":" + b + "}", "test-token");
    assertThat(r.statusCode()).isEqualTo(202);
    var t = jdbc.queryForMap("SELECT payload::text AS p, dedup_key FROM task WHERE type = 'MERGE_SOURCE'");
    assertThat(t.get("dedup_key")).isEqualTo("merge-source:" + a);
    JsonNode p = JSON.readTree((String) t.get("p"));
    assertThat(p.path("from").asLong()).isEqualTo(a);
    assertThat(p.path("into").asLong()).isEqualTo(b);
  }

  @Test
  void detailListsAliases() throws Exception {
    long a = titled("Alias Holder", "S2001", "{}");
    long other = titled("Alias Other", "S2003", "{}");
    jdbc.update("INSERT INTO source_openalex_alias (openalex_id, source_id) VALUES ('S2009', ?), ('S2002', ?), ('S2004', ?)",
        a, a, other);
    JsonNode d = JSON.readTree(call("GET", "/api/admin/sources/" + a, null, "test-token").body());
    assertThat(d.path("aliases")).extracting(JsonNode::asString).containsExactly("S2002", "S2009");
    JsonNode none = JSON.readTree(call("GET", "/api/admin/sources/" + titled("No Alias", null, "{}"), null,
        "test-token").body());
    assertThat(none.path("aliases").isArray()).isTrue();
    assertThat(none.path("aliases").size()).isZero();
  }

  @Test
  void detailListsTheCollectionsWithTheOriginOfTheMembership() throws Exception {
    long a = titled("Collected", "S2101", "{}");
    jdbc.update("DELETE FROM collection");
    long c1 = jdbc.queryForObject("INSERT INTO collection (slug, kind, title) VALUES ('a-pubs', 'CURATED', 'Zeta pubs') RETURNING id", Long.class);
    long c2 = jdbc.queryForObject("INSERT INTO collection (slug, kind, domain, title) VALUES ('x-com', 'DOMAIN', 'x.com', 'Alpha site') RETURNING id", Long.class);
    jdbc.update("INSERT INTO collection_source (collection_id, source_id, origin) VALUES (?, ?, 'RULE'), (?, ?, 'DOMAIN')", c1, a, c2, a);
    JsonNode d = JSON.readTree(call("GET", "/api/admin/sources/" + a, null, "test-token").body());
    assertThat(d.path("collections")).hasSize(2);
    assertThat(d.path("collections").get(0).path("slug").asString()).isEqualTo("x-com");
    assertThat(d.path("collections").get(0).path("kind").asString()).isEqualTo("DOMAIN");
    assertThat(d.path("collections").get(0).path("origin").asString()).isEqualTo("DOMAIN");
    assertThat(d.path("collections").get(1).path("slug").asString()).isEqualTo("a-pubs");
    assertThat(d.path("collections").get(1).path("title").asString()).isEqualTo("Zeta pubs");
    assertThat(d.path("collections").get(1).path("origin").asString()).isEqualTo("RULE");
    JsonNode none = JSON.readTree(call("GET", "/api/admin/sources/" + titled("Alone", null, "{}"), null, "test-token").body());
    assertThat(none.path("collections").isArray()).isTrue();
    assertThat(none.path("collections").size()).isZero();
    jdbc.update("DELETE FROM collection");
  }

  private List<Long> groupOf(String path, long member) throws Exception {
    JsonNode groups = JSON.readTree(call("GET", path, null, "test-token").body());
    for (JsonNode g : groups) {
      for (JsonNode s : g.path("sources")) {
        if (s.path("id").asLong() == member) {
          List<Long> ids = new ArrayList<>();
          g.path("sources").forEach(x -> ids.add(x.path("id").asLong()));
          return ids;
        }
      }
    }
    return null;
  }

  private HttpResponse<String> dismiss(String verb, Long... ids) throws Exception {
    return call("POST", "/api/admin/sources/duplicates/" + verb, "{\"ids\":" + List.of(ids) + "}", "test-token");
  }

  @Test
  void dismissHidesGroup() throws Exception {
    long a = titled("Hidden Quarterly", null, "{}");
    long b = titled("The hidden quarterly", null, "{}");
    assertThat(groupOf("/api/admin/sources/duplicates", a)).containsExactlyInAnyOrder(a, b);
    assertThat(dismiss("dismiss", a, b).statusCode()).isEqualTo(204);
    assertThat(groupOf("/api/admin/sources/duplicates", a)).isNull();
    // a repeat is harmless
    assertThat(dismiss("dismiss", b, a).statusCode()).isEqualTo(204);
    assertThat(jdbc.queryForObject("SELECT count(*) FROM source_distinct", Long.class)).isEqualTo(1);
    // the add form's lookup by title ignores marks
    JsonNode byTitle = JSON.readTree(call("GET", "/api/admin/sources/duplicates?title=Hidden%20Quarterly", null,
        "test-token").body());
    assertThat(byTitle.size()).isEqualTo(1);
    assertThat(byTitle.get(0).path("sources").size()).isEqualTo(2);
    assertThat(call("POST", "/api/admin/sources/duplicates/dismiss", "{\"ids\":[" + a + "," + b + "]}", "wrong")
        .statusCode()).isEqualTo(401);
  }

  @Test
  void dismissedListedOnRequest() throws Exception {
    long a = titled("Listed Quarterly", null, "{}");
    long b = titled("The listed quarterly", null, "{}");
    long c = titled("Open Annals", null, "{}");
    long d = titled("The open annals", null, "{}");
    assertThat(dismiss("dismiss", a, b).statusCode()).isEqualTo(204);
    assertThat(groupOf("/api/admin/sources/duplicates?dismissed=true", a)).containsExactlyInAnyOrder(a, b);
    assertThat(groupOf("/api/admin/sources/duplicates?dismissed=true", c)).isNull();
    assertThat(groupOf("/api/admin/sources/duplicates?dismissed=false", c)).containsExactlyInAnyOrder(c, d);
    assertThat(groupOf("/api/admin/sources/duplicates", c)).containsExactlyInAnyOrder(c, d);
    JsonNode g = JSON.readTree(call("GET", "/api/admin/sources/duplicates?dismissed=true", null, "test-token").body())
        .get(0);
    assertThat(g.path("titleKey").asString()).isNotBlank();
    assertThat(g.path("sources").get(0).path("title").asString()).isNotBlank();
  }

  @Test
  void undismissBringsGroupBack() throws Exception {
    long a = titled("Back Quarterly", null, "{}");
    long b = titled("The back quarterly", null, "{}");
    dismiss("dismiss", a, b);
    assertThat(groupOf("/api/admin/sources/duplicates", a)).isNull();
    assertThat(dismiss("undismiss", a, b).statusCode()).isEqualTo(204);
    assertThat(groupOf("/api/admin/sources/duplicates", a)).containsExactlyInAnyOrder(a, b);
    assertThat(groupOf("/api/admin/sources/duplicates?dismissed=true", a)).isNull();
    assertThat(jdbc.queryForObject("SELECT count(*) FROM source_distinct", Long.class)).isZero();
  }

  @Test
  void newMemberBringsGroupBack() throws Exception {
    long a = titled("Growing Quarterly", null, "{}");
    long b = titled("The growing quarterly", null, "{}");
    dismiss("dismiss", a, b);
    long c = titled("Growing Quarterly.", null, "{}");
    assertThat(groupOf("/api/admin/sources/duplicates", a)).containsExactlyInAnyOrder(a, b, c);
    assertThat(groupOf("/api/admin/sources/duplicates?dismissed=true", a)).isNull();
  }

  @Test
  void mergeKeepsDismissal() throws Exception {
    long a = titled("Kept Quarterly", null, "{}");
    long b = titled("The kept quarterly", null, "{}");
    long c = titled("Kept Quarterly.", null, "{}");
    assertThat(dismiss("dismiss", a, b, c).statusCode()).isEqualTo(204);
    assertThat(jdbc.queryForObject("SELECT count(*) FROM source_distinct", Long.class)).isEqualTo(3);
    assertThat(groupOf("/api/admin/sources/duplicates", a)).isNull();
    // what the merge task does to the rows: the pairs of the removed journal move, then the journal is deleted
    distinct.moveAll(a, b);
    jdbc.update("DELETE FROM source WHERE id = ?", a);
    assertThat(groupOf("/api/admin/sources/duplicates", b)).isNull();
    assertThat(groupOf("/api/admin/sources/duplicates?dismissed=true", b)).containsExactlyInAnyOrder(b, c);
  }

  @Test
  void dismissNeedsTwoToTwentyIds() throws Exception {
    long a = titled("Count Quarterly", null, "{}");
    long b = titled("The count quarterly", null, "{}");
    assertThat(call("POST", "/api/admin/sources/duplicates/dismiss", "{}", "test-token").statusCode()).isEqualTo(400);
    assertThat(call("POST", "/api/admin/sources/duplicates/dismiss", "{\"ids\":null}", "test-token").statusCode())
        .isEqualTo(400);
    assertThat(call("POST", "/api/admin/sources/duplicates/dismiss", "{\"ids\":[" + a + ",null]}", "test-token")
        .statusCode()).isEqualTo(400);
    assertThat(call("POST", "/api/admin/sources/duplicates/undismiss", "{\"ids\":[" + a + "," + b + ",null]}",
        "test-token").statusCode()).isEqualTo(400);
    assertThat(dismiss("dismiss").statusCode()).isEqualTo(400);
    assertThat(dismiss("dismiss", a).statusCode()).isEqualTo(400);
    assertThat(dismiss("dismiss", a, a).statusCode()).isEqualTo(400);
    assertThat(dismiss("undismiss", a).statusCode()).isEqualTo(400);
    assertThat(dismiss("dismiss", a, b, 987654321L).statusCode()).isEqualTo(404);
    assertThat(dismiss("undismiss", a, 987654321L).statusCode()).isEqualTo(404);
    Long[] many = new Long[21];
    for (int i = 0; i < many.length; i++) many[i] = (long) (i + 1);
    assertThat(dismiss("dismiss", many).statusCode()).isEqualTo(400);
    assertThat(jdbc.queryForObject("SELECT count(*) FROM source_distinct", Long.class)).isZero();
    // exactly 20 existing journals are fine
    List<Long> twenty = new ArrayList<>();
    for (int i = 0; i < 20; i++) twenty.add(titled("Twenty Journal " + (char) ('a' + i), null, "{}"));
    assertThat(dismiss("dismiss", twenty.toArray(new Long[0])).statusCode()).isEqualTo(204);
    assertThat(jdbc.queryForObject("SELECT count(*) FROM source_distinct", Long.class)).isEqualTo(190);
  }

  @Test
  void addByIssnNamesSimilarJournals() throws Exception {
    long a = titled("Similar Quarterly", "S3001", "{9999-9999}");
    long b = titled("The similar quarterly.", null, "{}");
    jdbc.update("UPDATE source SET tier = 'EXCLUDED', publication_status = 'CEASED' WHERE id = ?", b);
    titled("Something Else Entirely", null, "{}");
    HttpResponse<String> r = call("POST", "/api/admin/sources",
        "{\"issn\":\"0253116x\",\"title\":\"Similar Quarterly\",\"tier\":\"FOLLOWED\"}", "test-token");
    assertThat(r.statusCode()).isEqualTo(202);
    JsonNode j = JSON.readTree(r.body());
    assertThat(j.path("id").asLong()).isPositive();
    assertThat(j.path("similar")).extracting(n -> n.path("id").asLong()).containsExactlyInAnyOrder(a, b);
    for (JsonNode n : j.path("similar")) {
      if (n.path("id").asLong() == b) {
        assertThat(n.path("title").asString()).isEqualTo("The similar quarterly.");
        assertThat(n.path("tier").asString()).isEqualTo("EXCLUDED");
      }
    }
    JsonNode none = JSON.readTree(call("POST", "/api/admin/sources",
        "{\"issn\":\"1234-5679\",\"title\":\"Nobody Has This Title\",\"tier\":\"FOLLOWED\"}", "test-token").body());
    assertThat(none.path("similar").isArray()).isTrue();
    assertThat(none.path("similar").size()).isZero();
  }

  /** The indexer may add the journal as soon as the task is queued: it must not list itself as a similar one. */
  @Test
  void similarJournalsAreListedBeforeTheAddIsQueued() throws Exception {
    jdbc.execute("CREATE FUNCTION test_add_source_race() RETURNS trigger AS $$ BEGIN IF NEW.type = 'ADD_SOURCE' THEN "
        + "INSERT INTO source (title, tier, origin, active) VALUES ('Raced Quarterly', 'FOLLOWED', 'MANUAL', true); "
        + "END IF; RETURN NEW; END $$ LANGUAGE plpgsql");
    jdbc.execute("CREATE TRIGGER test_add_source_race AFTER INSERT ON task FOR EACH ROW "
        + "EXECUTE FUNCTION test_add_source_race()");
    try {
      HttpResponse<String> r = call("POST", "/api/admin/sources",
          "{\"issn\":\"0253116x\",\"title\":\"Raced Quarterly\",\"tier\":\"FOLLOWED\"}", "test-token");
      assertThat(r.statusCode()).isEqualTo(202);
      assertThat(jdbc.queryForObject("SELECT count(*) FROM source WHERE title = 'Raced Quarterly'", Long.class))
          .isEqualTo(1); // the race happened
      assertThat(JSON.readTree(r.body()).path("similar").size()).isZero();
    } finally {
      jdbc.execute("DROP TRIGGER test_add_source_race ON task");
      jdbc.execute("DROP FUNCTION test_add_source_race()");
    }
  }

  @Test
  void mergeOfUnknownOrMergedJournalsIs404() throws Exception {
    long a = titled("Merge Live A", null, "{}");
    long b = titled("Merge Live B", null, "{}");
    long gone = 910_000_111L;
    jdbc.update("INSERT INTO source_redirect (from_id, to_id) VALUES (?, ?)", gone, b);
    assertThat(call("POST", "/api/admin/sources/987654321/merge", "{\"into\":" + b + "}", "test-token").statusCode())
        .isEqualTo(404);
    assertThat(call("POST", "/api/admin/sources/" + a + "/merge", "{\"into\":987654321}", "test-token").statusCode())
        .isEqualTo(404);
    HttpResponse<String> intoMerged = call("POST", "/api/admin/sources/" + a + "/merge", "{\"into\":" + gone + "}",
        "test-token");
    assertThat(intoMerged.statusCode()).isEqualTo(404);
    assertThat(JSON.readTree(intoMerged.body()).path("mergedInto").asLong()).isEqualTo(b);
    HttpResponse<String> fromMerged = call("POST", "/api/admin/sources/" + gone + "/merge", "{\"into\":" + a + "}",
        "test-token");
    assertThat(fromMerged.statusCode()).isEqualTo(404);
    assertThat(JSON.readTree(fromMerged.body()).path("mergedInto").asLong()).isEqualTo(b);
    assertThat(jdbc.queryForObject("SELECT count(*) FROM task WHERE type = 'MERGE_SOURCE'", Long.class)).isZero();
  }

  @Test
  void detailOfAMergedIdIs404WithTheSurvivor() throws Exception {
    long b = titled("Detail Survivor", null, "{}");
    jdbc.update("INSERT INTO source_redirect (from_id, to_id) VALUES (910000222, ?)", b);
    HttpResponse<String> r = call("GET", "/api/admin/sources/910000222", null, "test-token");
    assertThat(r.statusCode()).isEqualTo(404);
    assertThat(JSON.readTree(r.body()).path("mergedInto").asLong()).isEqualTo(b);
    assertThat(call("GET", "/api/admin/sources/910000223", null, "test-token").statusCode()).isEqualTo(404);
    assertThat(call("GET", "/api/admin/sources/" + b, null, "test-token").statusCode()).isEqualTo(200);
  }

  @Test
  void duplicatesGroupsByTitleKey() throws Exception {
    long a = titled("Zoo Taxa Journal", "S11", "{1111-1111}");
    long b = titled("The zoo-taxa journal", null, "{}");
    long c = titled("ZOO TAXA JOURNAL.", null, "{}");
    long other = titled("Quite Another Journal", null, "{}");
    long lonely = titled("Lonely Journal", null, "{}");
    jdbc.update("UPDATE source SET publication_status = 'CEASED', tier = 'EXCLUDED' WHERE id = ?", c);
    for (int i = 0; i < 3; i++) {
      jdbc.update("INSERT INTO work (doi, title, year, state, origin, source_id) VALUES (?, 'w', 2024, 'INDEXED', 'LIVE', ?)",
          "10.9/dup" + i, a);
    }
    HttpResponse<String> r = call("GET", "/api/admin/sources/duplicates", null, "test-token");
    assertThat(r.statusCode()).isEqualTo(200);
    JsonNode groups = JSON.readTree(r.body());
    assertThat(groups.isArray()).isTrue();
    JsonNode g = null;
    for (JsonNode x : groups) {
      for (JsonNode s : x.path("sources")) if (s.path("id").asLong() == a) g = x;
      assertThat(x.path("sources").size()).isGreaterThanOrEqualTo(2);
      for (JsonNode s : x.path("sources")) {
        assertThat(s.path("id").asLong()).isNotIn(lonely, other);
      }
    }
    assertThat(g).isNotNull();
    assertThat(g.path("titleKey").asString()).isNotBlank();
    assertThat(g.path("sources")).extracting(n -> n.path("id").asLong()).containsExactlyInAnyOrder(a, b, c);
    JsonNode first = null;
    for (JsonNode s : g.path("sources")) if (s.path("id").asLong() == a) first = s;
    assertThat(first.path("title").asString()).isEqualTo("Zoo Taxa Journal");
    assertThat(first.path("tier").asString()).isEqualTo("FOLLOWED");
    assertThat(first.path("openalexId").asString()).isEqualTo("S11");
    assertThat(first.path("issns").get(0).asString()).isEqualTo("1111-1111");
    assertThat(first.path("homepage").asString()).startsWith("https://dup.example/");
    assertThat(first.path("works").asLong()).isEqualTo(3);
    for (JsonNode s : g.path("sources")) {
      if (s.path("id").asLong() == c) assertThat(s.path("works").asLong()).isZero();
    }
    assertThat(call("GET", "/api/admin/sources/duplicates", null, "wrong").statusCode()).isEqualTo(401);
  }

  @Test
  void duplicatesByTitle() throws Exception {
    long a = titled("Basteria Quarterly", null, "{}");
    long b = titled("The Basteria quarterly.", null, "{}");
    titled("Another Quarterly", null, "{}");
    JsonNode r = JSON.readTree(call("GET", "/api/admin/sources/duplicates?title=basteria%20QUARTERLY", null,
        "test-token").body());
    assertThat(r.size()).isEqualTo(1);
    assertThat(r.get(0).path("sources")).extracting(n -> n.path("id").asLong()).containsExactlyInAnyOrder(a, b);
    // one journal alone is shown too (the add form warns about any journal with that title)
    JsonNode one = JSON.readTree(call("GET", "/api/admin/sources/duplicates?title=Another%20Quarterly", null,
        "test-token").body());
    assertThat(one.size()).isEqualTo(1);
    assertThat(one.get(0).path("sources").size()).isEqualTo(1);
    assertThat(JSON.readTree(call("GET", "/api/admin/sources/duplicates?title=Nothing%20Like%20It", null,
        "test-token").body()).size()).isZero();
    assertThat(call("GET", "/api/admin/sources/duplicates?title=123", null, "test-token").statusCode()).isEqualTo(400);
  }

  @Test
  void queuedMergeIsNotRetargeted() throws Exception {
    long a = titled("Retarget A", null, "{}");
    long b = titled("Retarget B", null, "{}");
    long c = titled("Retarget C", null, "{}");
    HttpResponse<String> first = call("POST", "/api/admin/sources/" + a + "/merge", "{\"into\":" + b + "}", "test-token");
    assertThat(first.statusCode()).isEqualTo(202);
    long taskId = JSON.readTree(first.body()).path("id").asLong();
    // the same request again: the same task
    HttpResponse<String> again = call("POST", "/api/admin/sources/" + a + "/merge", "{\"into\":" + b + "}", "test-token");
    assertThat(again.statusCode()).isEqualTo(202);
    assertThat(JSON.readTree(again.body()).path("id").asLong()).isEqualTo(taskId);
    // another target: refused, naming the queued one
    HttpResponse<String> other = call("POST", "/api/admin/sources/" + a + "/merge", "{\"into\":" + c + "}", "test-token");
    assertThat(other.statusCode()).isEqualTo(409);
    JsonNode j = JSON.readTree(other.body());
    assertThat(j.path("error").asString()).isEqualTo("a merge of this journal is already queued");
    assertThat(j.path("into").asLong()).isEqualTo(b);
    assertThat(j.path("taskId").asLong()).isEqualTo(taskId);
    assertThat(jdbc.queryForObject("SELECT count(*) FROM task WHERE type = 'MERGE_SOURCE'", Long.class)).isEqualTo(1);
  }

  @Test
  void mergeIntoAJournalQueuedToBeMergedAwayIs409() throws Exception {
    long a = titled("Chain A", null, "{}");
    long b = titled("Chain B", null, "{}");
    long c = titled("Chain C", null, "{}");
    HttpResponse<String> bc = call("POST", "/api/admin/sources/" + b + "/merge", "{\"into\":" + c + "}", "test-token");
    assertThat(bc.statusCode()).isEqualTo(202);
    long taskId = JSON.readTree(bc.body()).path("id").asLong();
    HttpResponse<String> ab = call("POST", "/api/admin/sources/" + a + "/merge", "{\"into\":" + b + "}", "test-token");
    assertThat(ab.statusCode()).isEqualTo(409);
    JsonNode j = JSON.readTree(ab.body());
    assertThat(j.path("into").asLong()).isEqualTo(c);
    assertThat(j.path("taskId").asLong()).isEqualTo(taskId);
    assertThat(jdbc.queryForObject("SELECT count(*) FROM task WHERE type = 'MERGE_SOURCE'", Long.class)).isEqualTo(1);
    // a finished merge no longer holds the key
    jdbc.update("UPDATE task SET state = 'DONE'");
    assertThat(call("POST", "/api/admin/sources/" + a + "/merge", "{\"into\":" + b + "}", "test-token").statusCode())
        .isEqualTo(202);
  }

  // ---- ZOBODAT series mapping (docs/journal-admin.md, "ZOBODAT series")

  private static final String ZOBODAT_ROUTE = "{\"adapter\":\"zobodat\",\"series\":990101}";

  /** Series 990101 mapped to {@code holder}, with its route, its ZOBODAT membership and an unrelated OAI route. */
  private long zobodatSeriesOf(long holder) {
    jdbc.update("DELETE FROM collection");
    jdbc.update("DELETE FROM zobodat_series");
    long c = jdbc.queryForObject("INSERT INTO collection (slug, title) VALUES ('zobodat', 'ZOBODAT') RETURNING id", Long.class);
    jdbc.update("INSERT INTO zobodat_series (series_id, title, source_id, outcome, newest_year, oldest_year, volumes) "
        + "VALUES (990101, 'Carinthia II', ?, 'ISSN', 2021, 2018, ?::jsonb)", holder,
        "[{\"id\":3,\"label\":\"211\",\"year\":2021,\"title\":\"c\"},{\"id\":2,\"label\":\"210\",\"year\":2020,\"title\":\"b\"},"
            + "{\"id\":1,\"label\":\"209/1\",\"year\":2018,\"title\":\"a\"},{\"id\":4,\"label\":\"209/2\",\"year\":2018,\"title\":\"a\"}]");
    jdbc.update("INSERT INTO source_route (source_id, layer, config, status, origin) VALUES "
        + "(?, 'HTML', ?::jsonb, 'ACTIVE', 'SEED'), (?, 'OAI', '{\"base\":\"https://j.example.org/oai\"}'::jsonb, 'ACTIVE', 'DISCOVERED')",
        holder, ZOBODAT_ROUTE, holder);
    jdbc.update("INSERT INTO collection_source (collection_id, source_id, origin) VALUES (?, ?, 'ZOBODAT')", c, holder);
    return c;
  }

  private String put(long id, String body) throws Exception {
    return call("PUT", "/api/admin/sources/" + id + "/zobodat-series", body, "test-token").body();
  }

  @Test
  void detailListsTheZobodatSeries() throws Exception {
    long a = titled("Carinthia", null, "{}");
    zobodatSeriesOf(a);
    JsonNode s = JSON.readTree(call("GET", "/api/admin/sources/" + a, null, "test-token").body()).path("zobodatSeries");
    assertThat(s).hasSize(1);
    assertThat(s.get(0).path("seriesId").asInt()).isEqualTo(990101);
    assertThat(s.get(0).path("title").asString()).isEqualTo("Carinthia II");
    assertThat(s.get(0).path("url").asString()).isEqualTo("https://www.zobodat.at/publikation_series.php?id=990101");
    assertThat(s.get(0).path("outcome").asString()).isEqualTo("ISSN");
    assertThat(s.get(0).path("volumes").asInt()).isEqualTo(4);
    assertThat(s.get(0).path("years")).extracting(JsonNode::asInt).containsExactly(2021, 2020, 2018);
    assertThat(s.get(0).path("newestYear").asInt()).isEqualTo(2021);
    // a journal without a series has an empty list
    assertThat(JSON.readTree(call("GET", "/api/admin/sources/" + titled("Other", null, "{}"), null, "test-token").body())
        .path("zobodatSeries")).isEmpty();
    jdbc.update("DELETE FROM zobodat_series");
    jdbc.update("DELETE FROM collection");
  }

  @Test
  void moveZobodatSeries() throws Exception {
    long a = titled("Carinthia", null, "{}");
    long b = titled("Carinthia II", null, "{}");
    long c = zobodatSeriesOf(a);
    // the target had been removed from the collection by an admin: the move lifts that
    jdbc.update("INSERT INTO collection_exclusion (collection_id, source_id) VALUES (?, ?)", c, b);

    HttpResponse<String> r = call("PUT", "/api/admin/sources/" + a + "/zobodat-series",
        "{\"seriesId\":990101,\"action\":\"MOVE\",\"targetId\":" + b + "}", "test-token");
    assertThat(r.statusCode()).isEqualTo(200);
    JsonNode out = JSON.readTree(r.body());
    assertThat(out.path("seriesId").asInt()).isEqualTo(990101);
    assertThat(out.path("sourceId").asLong()).isEqualTo(b);

    assertThat(jdbc.queryForObject("SELECT source_id FROM zobodat_series WHERE series_id = 990101", Long.class)).isEqualTo(b);
    // the decision is a pin: the weekly job never maps the series again
    assertThat(jdbc.queryForObject("SELECT admin_set FROM zobodat_series WHERE series_id = 990101", Boolean.class)).isTrue();
    assertThat(out.path("adminSet").asBoolean()).isTrue();
    assertThat(jdbc.queryForObject("SELECT outcome FROM zobodat_series WHERE series_id = 990101", String.class)).isEqualTo("SERIES");
    // the series' route moved, the journal's other routes did not
    assertThat(jdbc.queryForList("SELECT layer FROM source_route WHERE source_id = ?", String.class, b)).containsExactly("HTML");
    assertThat(jdbc.queryForList("SELECT layer FROM source_route WHERE source_id = ?", String.class, a)).containsExactly("OAI");
    // the membership moved: no exclusion for the journal the series left, none left for the target
    assertThat(jdbc.queryForList("SELECT source_id FROM collection_source WHERE collection_id = ?", Long.class, c)).containsExactly(b);
    assertThat(jdbc.queryForObject("SELECT origin FROM collection_source WHERE source_id = ?", String.class, b)).isEqualTo("ZOBODAT");
    assertThat(jdbc.queryForObject("SELECT count(*) FROM collection_exclusion", Long.class)).isZero();
    // nothing is deleted and no task queued
    assertThat(jdbc.queryForObject("SELECT count(*) FROM source", Long.class)).isEqualTo(2);
    assertThat(jdbc.queryForObject("SELECT count(*) FROM task", Long.class)).isZero();

    // the journal the series left is not the holder any more
    assertThat(call("PUT", "/api/admin/sources/" + a + "/zobodat-series",
        "{\"seriesId\":990101,\"action\":\"DETACH\"}", "test-token").statusCode()).isEqualTo(409);
    jdbc.update("DELETE FROM zobodat_series");
    jdbc.update("DELETE FROM collection");
  }

  @Test
  void moveKeepsWhatAnotherSeriesOfTheJournalStillNeeds() throws Exception {
    long a = titled("Two series", null, "{}");
    long b = titled("Target", null, "{}");
    long c = zobodatSeriesOf(a);
    jdbc.update("INSERT INTO zobodat_series (series_id, title, source_id) VALUES (990102, 'Second', ?)", a);
    jdbc.update("INSERT INTO source_route (source_id, layer, config, status, origin) VALUES (?, 'HTML', "
        + "'{\"adapter\":\"zobodat\",\"series\":990102}'::jsonb, 'ACTIVE', 'SEED')", a);
    // the target has this series' route already (a second route with the same config is not possible)
    jdbc.update("INSERT INTO source_route (source_id, layer, config, status, origin) VALUES (?, 'HTML', ?::jsonb, 'PENDING', 'SEED')",
        b, ZOBODAT_ROUTE);
    assertThat(call("PUT", "/api/admin/sources/" + a + "/zobodat-series",
        "{\"seriesId\":990101,\"action\":\"MOVE\",\"targetId\":" + b + "}", "test-token").statusCode()).isEqualTo(200);
    // a still holds series 990102: it stays a member and keeps that route; the duplicate route is gone, b's stays
    assertThat(jdbc.queryForList("SELECT source_id FROM collection_source WHERE collection_id = ? ORDER BY source_id", Long.class, c))
        .containsExactly(a, b);
    assertThat(jdbc.queryForList("SELECT config->>'series' FROM source_route WHERE source_id = ? AND layer = 'HTML'", String.class, a))
        .containsExactly("990102");
    assertThat(jdbc.queryForList("SELECT status FROM source_route WHERE source_id = ? AND layer = 'HTML'", String.class, b))
        .containsExactly("PENDING");
    jdbc.update("DELETE FROM zobodat_series");
    jdbc.update("DELETE FROM collection");
  }

  @Test
  void detachZobodatSeries() throws Exception {
    long a = titled("Carinthia", null, "{}");
    long c = zobodatSeriesOf(a);
    long work = jdbc.queryForObject("INSERT INTO work (doi, title, year, state, origin, source_id) VALUES ('10.9/zob', 'A paper', 2021, 'INDEXED', 'LIVE', ?) RETURNING id", Long.class, a);
    HttpResponse<String> r = call("PUT", "/api/admin/sources/" + a + "/zobodat-series",
        "{\"seriesId\":990101,\"action\":\"DETACH\"}", "test-token");
    assertThat(r.statusCode()).isEqualTo(200);
    assertThat(JSON.readTree(r.body()).path("sourceId").isNull()).isTrue();
    assertThat(jdbc.queryForObject("SELECT source_id FROM zobodat_series WHERE series_id = 990101", Long.class)).isNull();
    assertThat(jdbc.queryForObject("SELECT admin_set FROM zobodat_series WHERE series_id = 990101", Boolean.class)).isTrue();
    // the series' route no longer harvests: paused (an admin sets it ACTIVE again), the journal's other route is untouched
    assertThat(jdbc.queryForObject("SELECT status FROM source_route WHERE source_id = ? AND layer = 'HTML'", String.class, a))
        .isEqualTo("PAUSED");
    assertThat(jdbc.queryForObject("SELECT last_error FROM source_route WHERE source_id = ? AND layer = 'HTML'", String.class, a))
        .isEqualTo("the series was detached by an admin");
    assertThat(jdbc.queryForObject("SELECT status FROM source_route WHERE source_id = ? AND layer = 'OAI'", String.class, a))
        .isEqualTo("ACTIVE");
    // the membership goes, with an exclusion (as an admin removal records it); journal, works and routes stay
    assertThat(jdbc.queryForObject("SELECT count(*) FROM collection_source", Long.class)).isZero();
    assertThat(jdbc.queryForList("SELECT source_id FROM collection_exclusion WHERE collection_id = ?", Long.class, c)).containsExactly(a);
    assertThat(jdbc.queryForObject("SELECT count(*) FROM source WHERE id = ?", Long.class, a)).isEqualTo(1);
    assertThat(jdbc.queryForObject("SELECT count(*) FROM work WHERE id = ?", Long.class, work)).isEqualTo(1);
    jdbc.update("DELETE FROM work WHERE id = ?", work);
    jdbc.update("DELETE FROM zobodat_series");
    jdbc.update("DELETE FROM collection");
  }

  @Test
  void resetZobodatSeriesClearsThePinOnly() throws Exception {
    long a = titled("Carinthia", null, "{}");
    zobodatSeriesOf(a);
    String path = "/api/admin/sources/" + a + "/zobodat-series";
    assertThat(call("PUT", path, "{\"seriesId\":990101,\"action\":\"DETACH\"}", "test-token").statusCode()).isEqualTo(200);
    // a detached series is addressed from any journal
    long other = titled("Other", null, "{}");
    HttpResponse<String> r = call("PUT", "/api/admin/sources/" + other + "/zobodat-series",
        "{\"seriesId\":990101,\"action\":\"RESET\"}", "test-token");
    assertThat(r.statusCode()).isEqualTo(200);
    assertThat(JSON.readTree(r.body()).path("adminSet").asBoolean()).isFalse();
    assertThat(jdbc.queryForObject("SELECT admin_set FROM zobodat_series WHERE series_id = 990101", Boolean.class)).isFalse();
    assertThat(jdbc.queryForObject("SELECT source_id FROM zobodat_series WHERE series_id = 990101", Long.class)).isNull();
    assertThat(jdbc.queryForObject("SELECT status FROM source_route WHERE source_id = ? AND layer = 'HTML'", String.class, a))
        .isEqualTo("PAUSED"); // an admin sets the route ACTIVE again
    // a series mapped to another journal is not reset from here
    jdbc.update("UPDATE zobodat_series SET source_id = ?, admin_set = true WHERE series_id = 990101", a);
    assertThat(call("PUT", "/api/admin/sources/" + other + "/zobodat-series",
        "{\"seriesId\":990101,\"action\":\"RESET\"}", "test-token").statusCode()).isEqualTo(409);
    assertThat(call("PUT", path, "{\"seriesId\":990101,\"action\":\"RESET\"}", "test-token").statusCode()).isEqualTo(200);
    assertThat(jdbc.queryForObject("SELECT source_id FROM zobodat_series WHERE series_id = 990101", Long.class)).isEqualTo(a);
    jdbc.update("DELETE FROM zobodat_series");
    jdbc.update("DELETE FROM collection");
  }

  @Test
  void zobodatSeriesMappingIsCheckedAndAdminOnly() throws Exception {
    long a = titled("Carinthia", null, "{}");
    long b = titled("Target", null, "{}");
    zobodatSeriesOf(a);
    String path = "/api/admin/sources/" + a + "/zobodat-series";
    assertThat(call("PUT", path, "{\"seriesId\":990101,\"action\":\"DETACH\"}", null).statusCode()).isEqualTo(403);
    assertThat(call("PUT", path, "{\"seriesId\":990101,\"action\":\"DETACH\"}", "wrong").statusCode()).isEqualTo(401);
    for (String bad : List.of("{}", "{\"seriesId\":990101}", "{\"seriesId\":990101,\"action\":\"SPLIT\"}",
        "{\"seriesId\":990101,\"action\":\"MOVE\"}",
        "{\"seriesId\":990101,\"action\":\"MOVE\",\"targetId\":" + a + "}",
        "{\"seriesId\":990101,\"action\":\"MOVE\",\"targetId\":" + (b + 1000) + "}",
        "{\"action\":\"DETACH\"}")) {
      assertThat(call("PUT", path, bad, "test-token").statusCode()).as(bad).isEqualTo(400);
    }
    assertThat(call("PUT", path, "{\"seriesId\":1,\"action\":\"DETACH\"}", "test-token").statusCode()).isEqualTo(404);
    assertThat(call("PUT", "/api/admin/sources/" + (a + 1000) + "/zobodat-series",
        "{\"seriesId\":990101,\"action\":\"DETACH\"}", "test-token").statusCode()).isEqualTo(404);
    assertThat(call("PUT", "/api/admin/sources/" + b + "/zobodat-series",
        "{\"seriesId\":990101,\"action\":\"DETACH\"}", "test-token").statusCode()).isEqualTo(409);
    // nothing changed
    assertThat(jdbc.queryForObject("SELECT source_id FROM zobodat_series WHERE series_id = 990101", Long.class)).isEqualTo(a);
    jdbc.update("DELETE FROM zobodat_series");
    jdbc.update("DELETE FROM collection");
  }
}

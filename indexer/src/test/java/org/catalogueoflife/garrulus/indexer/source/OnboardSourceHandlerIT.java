package org.catalogueoflife.garrulus.indexer.source;

import static com.github.tomakehurst.wiremock.client.WireMock.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.github.tomakehurst.wiremock.junit5.WireMockRuntimeInfo;
import com.github.tomakehurst.wiremock.junit5.WireMockTest;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import org.catalogueoflife.garrulus.finder.api.FinderJson;
import org.catalogueoflife.garrulus.indexer.AbstractPostgresIT;
import org.catalogueoflife.garrulus.indexer.crossref.CrossrefClient;
import org.catalogueoflife.garrulus.indexer.harvest.HarvestOutage;
import org.catalogueoflife.garrulus.indexer.harvest.WorksPager;
import org.catalogueoflife.garrulus.indexer.layer.LayerWriter;
import org.catalogueoflife.garrulus.indexer.layer.crossref.CrossrefHistoryLayer;
import org.catalogueoflife.garrulus.indexer.layer.crossref.HarvestCrossrefHistoryHandler;
import org.catalogueoflife.garrulus.indexer.layer.europepmc.EuropePmcSearchClientTest;
import org.catalogueoflife.garrulus.indexer.route.RouteLifecycle;
import org.catalogueoflife.garrulus.store.harvest.HarvestRunMapper;
import org.catalogueoflife.garrulus.store.route.SourceRouteMapper;
import org.catalogueoflife.garrulus.store.source.SourceAliasMapper;
import org.catalogueoflife.garrulus.store.source.SourceMapper;
import org.catalogueoflife.garrulus.store.task.Task;
import org.catalogueoflife.garrulus.store.task.TaskPriority;
import org.catalogueoflife.garrulus.store.task.TaskQueue;
import org.catalogueoflife.garrulus.store.task.TaskState;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.AdditionalAnswers;
import org.mockito.Mockito;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.mock.env.MockEnvironment;
import tools.jackson.databind.JsonNode;

@WireMockTest(httpPort = 18996)
class OnboardSourceHandlerIT extends AbstractPostgresIT {

  @DynamicPropertySource
  static void props(DynamicPropertyRegistry r) {
    r.add("garrulus.openalex.base-url", () -> "http://localhost:18996");
    r.add("garrulus.openalex.api-key", () -> "k");
    r.add("garrulus.http.min-interval.localhost", () -> "0s");
  }

  @Autowired OnboardSourceHandler handler;
  @Autowired SourceAliasMapper aliases;
  @Autowired WorksPager pager;
  @Autowired TransactionTemplate tx;
  @Autowired org.catalogueoflife.garrulus.indexer.registry.MergeSourceHandler merge;
  @Autowired LayerWriter writer;
  @Autowired TaskQueue queue;
  @Autowired HarvestRunMapper runs;
  @Autowired SourceRouteMapper routes;
  @Autowired SourceMapper sources;
  @Autowired HarvestOutage outage;
  @Autowired Clock clock;
  @Autowired RouteLifecycle lifecycle;
  @Autowired JdbcTemplate jdbc;

  @BeforeEach
  void clean() {
    jdbc.update("DELETE FROM task");
    jdbc.update("DELETE FROM hit");
    jdbc.update("DELETE FROM harvest_run");
    jdbc.update("DELETE FROM work");
    jdbc.update("DELETE FROM source_route");
    jdbc.update("DELETE FROM source_openalex_alias");
    jdbc.update("DELETE FROM source");
  }

  private long crossrefOnly(String issns) {
    return jdbc.queryForObject("INSERT INTO source (title, tier, origin, active, issn_l, issns) VALUES "
        + "('Crossref only', 'FOLLOWED', 'REGISTERED', true, '1313-2989', ?::text[]) RETURNING id", Long.class, issns);
  }

  private void onboard(long sourceId) {
    handler.handle(new Task(0, OnboardSourceHandler.TYPE, "{\"sourceId\":" + sourceId + "}", TaskPriority.BACKFILL,
        TaskState.RUNNING, 1, null, null, null, null, null, null));
  }

  private long count(String sql, Object... args) {
    return jdbc.queryForObject(sql, Long.class, args);
  }

  private static LocalDate today() {
    return LocalDate.now(ZoneOffset.UTC);
  }

  private HarvestCrossrefHistoryHandler crossrefHandler(WireMockRuntimeInfo w) {
    var layer = new CrossrefHistoryLayer(new CrossrefClient(EuropePmcSearchClientTest.http(), null, w.getHttpBaseUrl()),
        sources, runs, clock);
    var env = new MockEnvironment().withProperty("garrulus.harvest.enabled", "true")
        .withProperty("garrulus.http.min-interval.localhost", "0s");
    return new HarvestCrossrefHistoryHandler(writer, queue, runs, routes, sources, outage, clock, env, layer, lifecycle);
  }

  private static String crossrefItem(String doi, String title, LocalDate d) {
    return "{\"DOI\":\"" + doi + "\",\"type\":\"journal-article\",\"title\":[\"" + title + "\"],"
        + "\"ISSN\":[\"1313-2989\"],\"author\":[{\"given\":\"A.\",\"family\":\"Author\"}],"
        + "\"published\":{\"date-parts\":[[" + d.getYear() + "," + d.getMonthValue() + "," + d.getDayOfMonth() + "]]}}";
  }

  @Test
  void crossrefOnlyJournalOnboardsThroughCrossrefHistory(WireMockRuntimeInfo w) throws Exception {
    long id = crossrefOnly("{1313-2989,1313-2970}");
    onboard(id);

    var task = jdbc.queryForMap("SELECT type, payload::text AS payload, priority FROM task WHERE dedup_key = ?",
        "onboard-crossref:" + id);
    assertThat(task.get("type")).isEqualTo("HARVEST_CROSSREF_HISTORY");
    assertThat(((Number) task.get("priority")).intValue()).isEqualTo(TaskPriority.REPROCESS.code());
    JsonNode p = FinderJson.mapper().readTree((String) task.get("payload"));
    assertThat(p.path("mode").asString()).isEqualTo("ONBOARDING");
    assertThat(p.path("sourceIds").get(0).asLong()).isEqualTo(id);
    assertThat(p.hasNonNull("routeId")).isFalse();
    assertThat(p.path("from").asString()).isEqualTo(today().minusDays(120).toString());
    assertThat(p.path("until").asString()).isEqualTo(today().toString());
    assertThat(sources.get(id).onboardedAt()).isNull(); // not before the pass has run

    // delivered again while queued: still one task
    onboard(id);
    assertThat(count("SELECT count(*) FROM task WHERE dedup_key = ?", "onboard-crossref:" + id)).isEqualTo(1);

    stubFor(get(urlPathEqualTo("/works")).willReturn(aResponse().withBody("{\"status\":\"ok\",\"message\":{\"items\":["
        + crossrefItem("10.3897/new.1", "Carabus in a new paper", today().minusDays(10)) + "],\"next-cursor\":\"x\"}}")));
    var h = crossrefHandler(w);
    for (List<Task> t = queue.claim(Set.of(HarvestCrossrefHistoryHandler.TYPE), "test", 1); !t.isEmpty();
        t = queue.claim(Set.of(HarvestCrossrefHistoryHandler.TYPE), "test", 1)) {
      Task first = t.getFirst();
      String mode = FinderJson.mapper().readTree(first.payload()).path("mode").asString();
      if (mode.equals("BACKFILL")) { // the history to 2000 queued by the pass: not part of this test
        queue.complete(first.id(), first.attempts());
        continue;
      }
      h.handle(first);
      queue.complete(first.id(), first.attempts());
    }

    assertThat(sources.get(id).onboardedAt()).isNotNull();
    assertThat(count("SELECT count(*) FROM work WHERE source_id = ?", id)).isEqualTo(1);
    assertThat(count("SELECT count(*) FROM work WHERE origin <> 'ONBOARDING'")).isZero();
    assertThat(count("SELECT count(*) FROM hit")).isZero();
    assertThat(count("SELECT count(*) FROM harvest_run WHERE adapter = 'CROSSREF_ONBOARDING' AND state = 'DONE'"))
        .isEqualTo(1);
    // the Europe PMC probe and the history to 2000, as a route's onboarding queues them
    assertThat(count("SELECT count(*) FROM task WHERE dedup_key = ?", "probe-europepmc:" + id)).isEqualTo(1);
    var backfill = jdbc.queryForMap("SELECT type, payload::text AS payload, priority FROM task WHERE dedup_key = ?",
        "route-backfill:crossref:" + id);
    assertThat(backfill.get("type")).isEqualTo("HARVEST_CROSSREF_HISTORY");
    JsonNode bp = FinderJson.mapper().readTree((String) backfill.get("payload"));
    assertThat(bp.path("mode").asString()).isEqualTo("BACKFILL");
    assertThat(bp.path("from").asString()).isEqualTo("2000-01-01");
    assertThat(((Number) backfill.get("priority")).intValue()).isEqualTo(TaskPriority.BACKFILL.code());
    // onboarded: a late ONBOARD_SOURCE changes nothing
    jdbc.update("DELETE FROM task");
    onboard(id);
    assertThat(count("SELECT count(*) FROM task")).isZero();
  }

  @Test
  void journalWithRouteWaitsForItsRoute() {
    long pending = crossrefOnly("{1313-2989}");
    jdbc.update("INSERT INTO source_route (source_id, layer, config, status, origin) VALUES "
        + "(?, 'OAI', '{\"base\":\"https://a.example.org/oai\"}'::jsonb, 'PENDING', 'REGISTERED')", pending);
    onboard(pending);
    assertThat(count("SELECT count(*) FROM task")).isZero();
    assertThat(sources.get(pending).onboardedAt()).isNull();

    for (String status : List.of("VERIFIED", "ACTIVE")) {
      jdbc.update("UPDATE source_route SET status = ? WHERE source_id = ?", status, pending);
      onboard(pending);
      assertThat(count("SELECT count(*) FROM task")).as(status).isZero();
    }

    // a route that does not work does not hold the journal back
    jdbc.update("UPDATE source_route SET status = 'BROKEN' WHERE source_id = ?", pending);
    onboard(pending);
    assertThat(count("SELECT count(*) FROM task WHERE dedup_key = ?", "onboard-crossref:" + pending)).isEqualTo(1);
  }

  @Test
  void journalWithoutIssnOrOpenAlexIdIsNotOnboarded() {
    long id = jdbc.queryForObject("INSERT INTO source (title, tier, origin, active) VALUES ('No ISSN', 'FOLLOWED', "
        + "'MANUAL', true) RETURNING id", Long.class);
    onboard(id);
    assertThat(count("SELECT count(*) FROM task")).isZero();
  }

  @Test
  void onboardSourceEndsDoneForAMergedJournal() {
    long survivor = crossrefOnly("{1313-2989}");
    long gone = MergedSourceFixture.mergedInto(jdbc, survivor);
    onboard(gone); // no exception: the task ends DONE
    assertThat(count("SELECT count(*) FROM task")).isZero();
    assertThat(sources.get(survivor).onboardedAt()).isNull();
  }

  private long openalexJournal(String openalexId, boolean onboarded) {
    return jdbc.queryForObject("INSERT INTO source (openalex_id, title, tier, origin, active, onboarded_at) VALUES "
        + "(?, 'Journal ' || ?, 'FOLLOWED', 'MANUAL', true, " + (onboarded ? "'2026-01-01 12:00+00'" : "NULL")
        + ") RETURNING id", Long.class, openalexId, openalexId);
  }

  private static String works(String... pairs) { // alternating work id, OpenAlex source id
    StringBuilder sb = new StringBuilder("{\"meta\":{\"next_cursor\":null},\"results\":[");
    for (int i = 0; i < pairs.length; i += 2) {
      if (i > 0) sb.append(',');
      sb.append("{\"id\":\"https://openalex.org/").append(pairs[i]).append("\",\"doi\":\"https://doi.org/10.1/")
          .append(pairs[i].toLowerCase()).append("\",\"title\":\"Work ").append(pairs[i])
          .append("\",\"publication_date\":\"2026-10-13\",\"primary_location\":{\"source\":{\"id\":"
              + "\"https://openalex.org/").append(pairs[i + 1]).append("\"}}}");
    }
    return sb.append("]}").toString();
  }

  private void onboardAlias(long sourceId, String alias) {
    handler.handle(new Task(0, OnboardSourceHandler.TYPE, "{\"sourceId\":" + sourceId + ",\"alias\":\"" + alias
        + "\"}", TaskPriority.BACKFILL, TaskState.RUNNING, 1, null, null, null, null, null, null));
  }

  @Test
  void aliasPassFiltersTheAliasAndLeavesOnboardingAlone() {
    long kept = openalexJournal("S2", true);
    aliases.add("S1", kept);
    stubFor(get(urlPathEqualTo("/works")).willReturn(okJson(works("W1", "S1", "W2", "S1"))));

    onboardAlias(kept, "S1");

    verify(1, getRequestedFor(urlPathEqualTo("/works"))
        .withQueryParam("filter", containing("primary_location.source.id:S1,"))
        .withQueryParam("filter", containing("from_publication_date:" + today().minusDays(120)))
        .withQueryParam("filter", containing("type:article|review")));
    assertThat(count("SELECT count(*) FROM work WHERE source_id = ? AND origin = 'ONBOARDING'", kept)).isEqualTo(2);
    assertThat(count("SELECT count(*) FROM source WHERE id = ? AND onboarded_at = '2026-01-01 12:00+00' "
        + "AND last_harvested IS NULL", kept)).isEqualTo(1);
    assertThat(count("SELECT count(*) FROM task WHERE type = 'PROBE_EUROPEPMC'")).isZero();
    assertThat(count("SELECT count(*) FROM task WHERE type = 'ONBOARD_SOURCE'")).isZero(); // single page: no continuation
  }

  @Test
  void aliasPassContinuesWithItsAlias() {
    long kept = openalexJournal("S2", true);
    aliases.add("S1", kept);
    stubFor(get(urlPathEqualTo("/works")).withQueryParam("cursor", equalTo("*"))
        .willReturn(okJson(works("W1", "S1").replace("\"next_cursor\":null", "\"next_cursor\":\"c2\""))));

    onboardAlias(kept, "S1");

    var next = jdbc.queryForMap("SELECT payload::text AS payload, dedup_key FROM task WHERE type = 'ONBOARD_SOURCE'");
    assertThat((String) next.get("payload")).contains("\"alias\": \"S1\"").contains("\"cursor\": \"c2\"");
    assertThat((String) next.get("dedup_key")).startsWith("onboard-alias:S1:");
  }

  @Test
  void aliasNoLongerPointingAtTheSourceEndsDone() {
    long kept = openalexJournal("S2", true);
    long other = openalexJournal("S3", true);
    aliases.add("S1", other);

    onboardAlias(kept, "S1");
    onboardAlias(kept, "S404"); // not an alias at all

    verify(0, getRequestedFor(urlPathEqualTo("/works")));
    assertThat(count("SELECT count(*) FROM task")).isZero();
  }

  @Test
  void onboardingOfANewJournalReadsItsAliases() {
    long kept = openalexJournal("S2", false);
    aliases.add("S1", kept);
    stubFor(get(urlPathEqualTo("/works")).willReturn(okJson(works("W1", "S1", "W2", "S2"))));

    onboard(kept);

    verify(1, getRequestedFor(urlPathEqualTo("/works"))
        .withQueryParam("filter", containing("primary_location.source.id:S2|S1,")));
    assertThat(count("SELECT count(*) FROM work WHERE source_id = ?", kept)).isEqualTo(2);
    assertThat(sources.get(kept).onboardedAt()).isNotNull();
    assertThat(count("SELECT count(*) FROM task WHERE type = 'PROBE_EUROPEPMC'")).isEqualTo(1);
  }

  @Test
  void aMergedUnonboardedJournalIsOnboardedForItsOwnIdAndTheRemovedOne(WireMockRuntimeInfo w) {
    long from = openalexJournal("S1", true); // onboarded for S1 before the merge
    long kept = openalexJournal("S2", false);
    stubFor(get(urlPathEqualTo("/works")).willReturn(okJson(works("W1", "S1", "W2", "S2"))));
    merge.handle(new Task(0, "MERGE_SOURCE", "{\"from\":" + from + ",\"into\":" + kept + "}", TaskPriority.LIVE,
        TaskState.RUNNING, 1, null, null, null, null, null, null));
    assertThat(sources.get(kept).onboardedAt()).isNull();
    assertThat(count("SELECT count(*) FROM task WHERE type = 'ONBOARD_SOURCE'")).isEqualTo(1);

    List<Task> queued = queue.claim(Set.of(OnboardSourceHandler.TYPE), "test", 1);
    assertThat(queued).hasSize(1);
    handler.handle(queued.getFirst());

    verify(1, getRequestedFor(urlPathEqualTo("/works"))
        .withQueryParam("filter", containing("primary_location.source.id:S2|S1,")));
    assertThat(count("SELECT count(*) FROM work WHERE source_id = ?", kept)).isEqualTo(2);
    assertThat(sources.get(kept).onboardedAt()).isNotNull();
  }

  @Test
  void onboardingFreezesItsIdsInTheContinuation() {
    long kept = openalexJournal("S2", false);
    aliases.add("S1", kept);
    stubFor(get(urlPathEqualTo("/works")).withQueryParam("cursor", equalTo("*"))
        .willReturn(okJson(works("W1", "S1").replace("\"next_cursor\":null", "\"next_cursor\":\"c2\""))));

    onboard(kept);

    var next = jdbc.queryForMap("SELECT payload::text AS payload FROM task WHERE type = 'ONBOARD_SOURCE'");
    assertThat(FinderJson.mapper().readTree((String) next.get("payload")).path("ids").toString())
        .isEqualTo("[\"S2\",\"S1\"]");
  }

  @Test
  void aContinuationReadsItsFrozenIdsEvenWhenAnAliasCameMeanwhile() {
    long kept = openalexJournal("S2", false);
    stubFor(get(urlPathEqualTo("/works")).willReturn(okJson(works("W2", "S2"))));
    aliases.add("S1", kept); // a merge landed after the first page (which read S2 alone)

    handler.handle(new Task(0, OnboardSourceHandler.TYPE, "{\"sourceId\":" + kept + ",\"ids\":[\"S2\"],"
        + "\"from\":\"" + today().minusDays(120) + "\",\"cursor\":\"c2\",\"page\":2}", TaskPriority.REPROCESS,
        TaskState.RUNNING, 1, null, null, null, null, null, null));

    verify(1, getRequestedFor(urlPathEqualTo("/works"))
        .withQueryParam("filter", containing("primary_location.source.id:S2,")));
    verify(0, getRequestedFor(urlPathEqualTo("/works"))
        .withQueryParam("filter", containing("S1")));
    // the last page marks the journal onboarded, so the alias that came meanwhile gets a pass of its own
    assertThat(sources.get(kept).onboardedAt()).isNotNull();
    var queued = jdbc.queryForMap("SELECT payload::text AS payload, dedup_key FROM task WHERE type = 'ONBOARD_SOURCE'");
    assertThat((String) queued.get("dedup_key")).isEqualTo("onboard-alias:S1");
    assertThat((String) queued.get("payload")).contains("\"alias\": \"S1\"");
  }

  @Test
  void theLastPageMarksTheJournalOnboardedBeforeItReadsTheAliases() {
    long kept = openalexJournal("S2", false);
    stubFor(get(urlPathEqualTo("/works")).willReturn(okJson(works("W2", "S2"))));
    // a merge that commits an alias while the pages were read: the alias read of the last page sees it, and by then
    // the journal is onboarded, so a merge that came later queues the alias pass itself (it reads the row after us)
    SourceAliasMapper watching = Mockito.mock(SourceAliasMapper.class, AdditionalAnswers.delegatesTo(aliases));
    List<Boolean> onboardedWhenRead = new ArrayList<>();
    Mockito.doAnswer(inv -> {
      onboardedWhenRead.add(sources.get(kept).onboardedAt() != null);
      aliases.add("S1", kept);
      return aliases.forSource(kept);
    }).when(watching).forSource(kept);
    OnboardSourceHandler h = new OnboardSourceHandler(pager, sources, routes, queue, clock, outage, watching, tx);

    h.handle(new Task(0, OnboardSourceHandler.TYPE, "{\"sourceId\":" + kept + ",\"ids\":[\"S2\"],\"from\":\""
        + today().minusDays(120) + "\",\"cursor\":\"c2\",\"page\":2}", TaskPriority.REPROCESS, TaskState.RUNNING, 1,
        null, null, null, null, null, null));

    assertThat(onboardedWhenRead).isNotEmpty().containsOnly(true);
    assertThat(sources.get(kept).onboardedAt()).isNotNull();
    assertThat(jdbc.queryForList("SELECT dedup_key FROM task WHERE type = 'ONBOARD_SOURCE'", String.class))
        .containsExactly("onboard-alias:S1");
  }

  @Test
  void aFailureAfterTheMarkRollsTheMarkBackSoTheRetryChecksTheAliasesAgain() {
    long kept = openalexJournal("S2", false);
    stubFor(get(urlPathEqualTo("/works")).willReturn(okJson(works("W2", "S2"))));
    SourceAliasMapper failing = Mockito.mock(SourceAliasMapper.class, AdditionalAnswers.delegatesTo(aliases));
    Mockito.doThrow(new IllegalStateException("alias read failed")).doAnswer(inv -> aliases.forSource(kept))
        .when(failing).forSource(kept);
    OnboardSourceHandler h = new OnboardSourceHandler(pager, sources, routes, queue, clock, outage, failing, tx);
    Task last = new Task(0, OnboardSourceHandler.TYPE, "{\"sourceId\":" + kept + ",\"ids\":[\"S2\"],\"from\":\""
        + today().minusDays(120) + "\",\"cursor\":\"c2\",\"page\":2}", TaskPriority.REPROCESS, TaskState.RUNNING, 1,
        null, null, null, null, null, null);

    assertThatThrownBy(() -> h.handle(last)).hasMessageContaining("alias read failed");
    assertThat(sources.get(kept).onboardedAt()).isNull(); // not marked: the retry runs the last page again

    aliases.add("S1", kept); // a merge that landed meanwhile
    h.handle(last);
    assertThat(sources.get(kept).onboardedAt()).isNotNull();
    assertThat(jdbc.queryForList("SELECT dedup_key FROM task WHERE type = 'ONBOARD_SOURCE'", String.class))
        .containsExactly("onboard-alias:S1");
  }
}

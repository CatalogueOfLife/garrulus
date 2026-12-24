package org.catalogueoflife.garrulus.indexer.harvest;

import static com.github.tomakehurst.wiremock.client.WireMock.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.github.tomakehurst.wiremock.junit5.WireMockTest;
import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.catalogueoflife.garrulus.indexer.AbstractPostgresIT;
import org.catalogueoflife.garrulus.indexer.http.HttpProblem;
import org.catalogueoflife.garrulus.indexer.source.OnboardSourceHandler;
import org.catalogueoflife.garrulus.indexer.task.TaskHandler;
import org.catalogueoflife.garrulus.store.harvest.HarvestRun;
import org.catalogueoflife.garrulus.store.ident.IdScheme;
import org.catalogueoflife.garrulus.store.harvest.HarvestRunMapper;
import org.catalogueoflife.garrulus.store.task.Task;
import org.catalogueoflife.garrulus.store.task.TaskPriority;
import org.catalogueoflife.garrulus.store.task.TaskQueue;
import org.catalogueoflife.garrulus.store.usage.ApiUsageMapper;
import org.catalogueoflife.garrulus.store.work.Layer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/** The tasks are driven by hand (the dispatcher is off in ITs), one claimed task at a time. */
@WireMockTest(httpPort = 18995)
class OpenAlexHarvestHandlerIT extends AbstractPostgresIT {

  @DynamicPropertySource
  static void props(DynamicPropertyRegistry r) {
    r.add("garrulus.openalex.base-url", () -> "http://localhost:18995");
    r.add("garrulus.openalex.api-key", () -> "k");
    r.add("garrulus.http.min-interval.localhost", () -> "0s");
  }

  @MockitoSpyBean TaskQueue queue;
  @Autowired OpenAlexHarvestHandler harvest;
  @Autowired OnboardSourceHandler onboard;
  @Autowired HarvestRunMapper runs;
  @Autowired ApiUsageMapper usage;
  @Autowired JdbcTemplate jdbc;
  @Autowired WorksPager pager;

  @BeforeEach
  void clean() {
    Mockito.reset(queue);
    jdbc.update("DELETE FROM task");
    jdbc.update("DELETE FROM api_usage");
    jdbc.update("DELETE FROM harvest_run");
    jdbc.update("DELETE FROM work");
    jdbc.update("DELETE FROM source");
  }

  private long source(String openalexId, boolean onboarded) {
    return jdbc.queryForObject("INSERT INTO source (openalex_id, title, tier, origin, onboarded_at) "
        + "VALUES (?, ?, 'FOLLOWED', 'MANUAL', " + (onboarded ? "now()" : "NULL") + ") RETURNING id", Long.class,
        openalexId, "Journal " + openalexId);
  }

  private static String works(String next, String source, String... ids) {
    StringBuilder sb = new StringBuilder("{\"meta\":{\"next_cursor\":" + (next == null ? "null" : "\"" + next + "\"")
        + "},\"results\":[");
    for (int i = 0; i < ids.length; i++) {
      if (i > 0) sb.append(',');
      sb.append("{\"id\":\"https://openalex.org/").append(ids[i]).append("\",\"doi\":\"https://doi.org/10.1/")
          .append(ids[i].toLowerCase()).append("\",\"title\":\"Work ").append(ids[i])
          .append("\",\"publication_date\":\"2026-10-13\",\"primary_location\":{\"source\":{\"id\":"
              + "\"https://openalex.org/").append(source).append("\"}}}");
    }
    return sb.append("]}").toString();
  }

  /** Two pages for one source: W1, W2 then W3. */
  private static void stubTwoPages(String source) {
    stubFor(get(urlPathEqualTo("/works")).withQueryParam("filter", containing(source))
        .withQueryParam("cursor", equalTo("*")).willReturn(okJson(works("c2", source, "W1" + source, "W2" + source))));
    stubFor(get(urlPathEqualTo("/works")).withQueryParam("filter", containing(source))
        .withQueryParam("cursor", equalTo("c2")).willReturn(okJson(works(null, source, "W3" + source))));
  }

  private TaskHandler handlerFor(String type) {
    return type.equals("HARVEST_OPENALEX") ? harvest : onboard;
  }

  /** Claims and runs one harvest or onboarding task; false when none is due. */
  private boolean step() throws Exception {
    List<Task> t = queue.claim(Set.of("HARVEST_OPENALEX", "ONBOARD_SOURCE"), "test", 1);
    if (t.isEmpty()) return false;
    handlerFor(t.getFirst().type()).handle(t.getFirst());
    queue.complete(t.getFirst().id(), t.getFirst().attempts());
    return true;
  }

  private int drain() throws Exception {
    int n = 0;
    while (step()) n++;
    return n;
  }

  private long count(String sql) {
    return jdbc.queryForObject(sql, Long.class);
  }

  @Test
  void harvestTwiceCreatesNoDuplicates() throws Exception {
    source("S801", true);
    stubTwoPages("S801");

    queue.enqueue("HARVEST_OPENALEX", "{\"window\":\"LIVE\"}", TaskPriority.LIVE, null);
    assertThat(drain()).isEqualTo(2);
    assertThat(count("SELECT count(*) FROM work")).isEqualTo(3);
    assertThat(count("SELECT count(*) FROM task WHERE type = 'RESOLVE_CONTENT'")).isEqualTo(3);
    assertThat(count("SELECT count(*) FROM work WHERE origin = 'LIVE'")).isEqualTo(3);
    assertThat(count("SELECT count(*) FROM task WHERE type = 'RESOLVE_CONTENT' AND priority = "
        + TaskPriority.LIVE.code())).isEqualTo(3);
    assertThat(count("SELECT count(*) FROM source WHERE last_harvested IS NOT NULL")).isEqualTo(1);
    LocalDate from = LocalDate.now(ZoneOffset.UTC).minusDays(120);
    verify(2, getRequestedFor(urlPathEqualTo("/works"))
        .withQueryParam("filter", containing("from_publication_date:" + from))
        .withQueryParam("filter", containing("primary_location.source.id:S801"))
        .withQueryParam("filter", containing("type:article|review")));
    HarvestRun run = runs.recent(5).getFirst();
    assertThat(run.state()).isEqualTo("DONE");
    assertThat(run.calls()).isEqualTo(2);
    assertThat(run.worksSeen()).isEqualTo(3);
    assertThat(run.worksNew()).isEqualTo(3);
    assertThat(run.finished()).isNotNull();

    // the same window again: nothing new
    queue.enqueue("HARVEST_OPENALEX", "{\"window\":\"LIVE\"}", TaskPriority.LIVE, null);
    assertThat(drain()).isEqualTo(2);
    assertThat(count("SELECT count(*) FROM work")).isEqualTo(3);
    assertThat(count("SELECT count(*) FROM task WHERE type = 'RESOLVE_CONTENT'")).isEqualTo(3);
    assertThat(count("SELECT count(*) FROM harvest_run WHERE works_new = 0 AND works_seen = 3")).isEqualTo(1);
  }

  @Test
  void harvestResumesFromSavedCursorAfterDeferral() throws Exception {
    source("S801", true);
    stubTwoPages("S801");

    queue.enqueue("HARVEST_OPENALEX", "{\"window\":\"SWEEP\"}", TaskPriority.LIVE, null);
    assertThat(step()).isTrue(); // page 1
    assertThat(count("SELECT count(*) FROM work")).isEqualTo(2);

    // the budget of the day is spent before page 2
    usage.add("openalex", LocalDate.now(ZoneOffset.UTC), 1, new BigDecimal("1.00"), null);
    assertThat(step()).isTrue(); // page 2 defers, and does not throw
    assertThat(step()).isFalse(); // nothing is due now
    assertThat(count("SELECT count(*) FROM work")).isEqualTo(2);
    String deferredPayload = jdbc.queryForObject(
        "SELECT payload::text FROM task WHERE state = 'QUEUED' AND type = 'HARVEST_OPENALEX'", String.class);
    assertThat(deferredPayload.replace(" ", "")).contains("\"cursor\":\"c2\"", "\"window\":\"SWEEP\"");
    Instant runAfter = jdbc.queryForObject("SELECT run_after FROM task WHERE state = 'QUEUED' AND type = 'HARVEST_OPENALEX'",
        Timestamp.class).toInstant();
    Instant now = Instant.now();
    Instant expected = LocalDate.now(ZoneOffset.UTC).atTime(0, 5).toInstant(ZoneOffset.UTC);
    if (!expected.isAfter(now)) expected = expected.plus(java.time.Duration.ofDays(1));
    assertThat(runAfter).isEqualTo(expected); // the next 00:05 UTC (a midnight rollover mid-test is not handled)
    assertThat(runs.recent(1).getFirst().state()).isEqualTo("DEFERRED");
    LocalDate from = LocalDate.now(ZoneOffset.UTC).minusDays(400);
    verify(1, getRequestedFor(urlPathEqualTo("/works"))
        .withQueryParam("filter", containing("from_publication_date:" + from)).withQueryParam("cursor", equalTo("*")));

    // a new day: the continuation is due, with the budget back
    jdbc.update("DELETE FROM api_usage");
    jdbc.update("UPDATE task SET run_after = now() WHERE state = 'QUEUED' AND type = 'HARVEST_OPENALEX'");
    assertThat(drain()).isEqualTo(1);
    assertThat(count("SELECT count(*) FROM work")).isEqualTo(3);
    assertThat(count("SELECT count(*) FROM work WHERE origin = 'SWEEP'")).isEqualTo(3);
    assertThat(count("SELECT count(*) FROM harvest_run")).isEqualTo(1);
    HarvestRun run = runs.recent(1).getFirst();
    assertThat(run.state()).isEqualTo("DONE");
    assertThat(run.calls()).isEqualTo(2);
    assertThat(run.worksNew()).isEqualTo(3);
  }

  /** The queued task of the type: payload, run_after and dedup key. */
  private Map<String, Object> queued(String type) {
    return jdbc.queryForMap("SELECT payload::text AS payload, run_after, dedup_key FROM task "
        + "WHERE state = 'QUEUED' AND type = ?", type);
  }

  private static void assertDueInHalfAnHour(Map<String, Object> task, Instant before) {
    Instant runAfter = ((Timestamp) task.get("run_after")).toInstant();
    assertThat(runAfter).isBetween(before.plus(Duration.ofMinutes(30)).minusSeconds(1),
        Instant.now().plus(Duration.ofMinutes(30)).plusSeconds(1));
  }

  @Test
  void outageDefersThePageForHalfAnHourAndKeepsItsPosition() throws Exception {
    source("S805", true);
    stubFor(get(urlPathEqualTo("/works")).withQueryParam("cursor", equalTo("*"))
        .willReturn(okJson(works("c2", "S805", "W1S805"))));
    stubFor(get(urlPathEqualTo("/works")).withQueryParam("cursor", equalTo("c2"))
        .willReturn(aResponse().withStatus(503).withHeader("Retry-After", "0")));

    queue.enqueue("HARVEST_OPENALEX", "{\"window\":\"LIVE\"}", TaskPriority.LIVE, null);
    assertThat(step()).isTrue(); // page 1
    Instant before = Instant.now();
    assertThat(step()).isTrue(); // page 2: 503 after PoliteHttp's retries; deferred, nothing thrown
    assertThat(step()).isFalse(); // nothing is due now

    Map<String, Object> next = queued("HARVEST_OPENALEX");
    long runId = runs.recent(1).getFirst().id();
    assertThat(((String) next.get("payload")).replace(" ", ""))
        .contains("\"cursor\":\"c2\"", "\"window\":\"LIVE\"", "\"batch\":0", "\"runId\":" + runId);
    assertDueInHalfAnHour(next, before);
    assertThat((String) next.get("dedup_key"))
        .matches("harvest:openalex:LIVE:" + LocalDate.now(ZoneOffset.UTC).minusDays(120) + ":0:c[0-9a-f]{12}:r\\d+");
    assertThat(runs.get(runId).state()).isEqualTo("DEFERRED");
    assertThat(count("SELECT count(*) FROM task WHERE state = 'DEAD'")).isZero();

    // the service is back: the continuation picks up page 2 of the same run
    stubFor(get(urlPathEqualTo("/works")).withQueryParam("cursor", equalTo("c2"))
        .willReturn(okJson(works(null, "S805", "W2S805"))));
    jdbc.update("UPDATE task SET run_after = now() WHERE state = 'QUEUED'");
    assertThat(drain()).isEqualTo(1);
    assertThat(count("SELECT count(*) FROM work")).isEqualTo(2);
    assertThat(count("SELECT count(*) FROM harvest_run")).isEqualTo(1);
    assertThat(runs.get(runId).state()).isEqualTo("DONE");
  }

  private void outageStartedAgo(Duration ago) {
    // another key than the retry of the same minute would get
    jdbc.update("UPDATE task SET run_after = now(), dedup_key = dedup_key || '-earlier', payload = "
        + "jsonb_set(payload, '{outageSince}', to_jsonb(?::text)) WHERE state = 'QUEUED'",
        Instant.now().minus(ago).toString());
  }

  /** While its run is alive no other LIVE harvest starts: one page that always fails would stop them all. */
  @Test
  void aBatchWithAnEndlessOutageIsGivenUpForTheNext() throws Exception {
    for (int i = 0; i < 50; i++) source("S9" + (100 + i), true);
    source("S9999", true); // alone in the second batch
    stubFor(get(urlPathEqualTo("/works")).withQueryParam("filter", containing("S9100"))
        .willReturn(aResponse().withStatus(500)));
    stubFor(get(urlPathEqualTo("/works")).withQueryParam("filter", containing("S9999"))
        .willReturn(okJson(works(null, "S9999", "W1S9999"))));

    queue.enqueue("HARVEST_OPENALEX", "{\"window\":\"LIVE\"}", TaskPriority.LIVE, null);
    assertThat(step()).isTrue();
    outageStartedAgo(Duration.ofDays(2));
    assertThat(step()).isTrue(); // still within the limit: deferred again
    assertThat(step()).isFalse();
    assertThat(((String) queued("HARVEST_OPENALEX").get("payload"))).contains("outageSince");

    outageStartedAgo(Duration.ofDays(4));
    assertThat(drain()).isEqualTo(2); // the batch is given up, then the second one is read
    assertThat(jdbc.queryForList("SELECT openalex_id FROM work", String.class)).containsExactly("W1S9999");
    HarvestRun run = runs.recent(1).getFirst();
    assertThat(run.state()).isEqualTo("DONE");
    assertThat(run.error()).contains("batch 0 given up", "HTTP 500");
    assertThat(count("SELECT count(*) FROM source WHERE last_harvested IS NOT NULL")).isEqualTo(1);
  }

  @Test
  void nonRetryableProblemFailsTheRun() throws Exception {
    source("S806", true);
    stubFor(get(urlPathEqualTo("/works")).willReturn(aResponse().withStatus(400)));

    queue.enqueue("HARVEST_OPENALEX", "{\"window\":\"LIVE\"}", TaskPriority.LIVE, null);
    Task t = queue.claim(Set.of("HARVEST_OPENALEX"), "test", 1).getFirst();
    assertThatThrownBy(() -> harvest.handle(t)).isInstanceOf(HttpProblem.class);
    HarvestRun run = runs.recent(1).getFirst();
    assertThat(run.state()).isEqualTo("FAILED");
    assertThat(run.error()).contains("HTTP 400");
    assertThat(run.finished()).isNotNull();
    assertThat(count("SELECT count(*) FROM task WHERE state = 'QUEUED'")).isZero(); // the dispatcher retries it
  }

  @Test
  void onboardingOutageDefersThePage() throws Exception {
    long id = source("S807", false);
    stubFor(get(urlPathEqualTo("/works")).willReturn(aResponse().withStatus(503).withHeader("Retry-After", "0")));

    queue.enqueue("ONBOARD_SOURCE", "{\"sourceId\":" + id + "}", TaskPriority.BACKGROUND, "onboard:" + id);
    Instant before = Instant.now();
    assertThat(step()).isTrue();
    assertThat(step()).isFalse();
    Map<String, Object> next = queued("ONBOARD_SOURCE");
    assertThat(((String) next.get("payload")).replace(" ", ""))
        .contains("\"sourceId\":" + id, "\"page\":1", "\"from\":\"" + LocalDate.now(ZoneOffset.UTC).minusDays(120));
    assertDueInHalfAnHour(next, before);
    assertThat((String) next.get("dedup_key")).matches("onboard:" + id + ":p1:r\\d+");
    assertThat(count("SELECT count(*) FROM source WHERE onboarded_at IS NOT NULL")).isZero();
  }

  @Test
  void crashBetweenUpsertAndEnqueueLosesNoResolveContent() throws Exception {
    source("S804", true);
    stubFor(get(urlPathEqualTo("/works")).willReturn(okJson(works(null, "S804", "W1S804"))));
    Mockito.doThrow(new IllegalStateException("crash")).doCallRealMethod().when(queue)
        .enqueue(Mockito.eq("RESOLVE_CONTENT"), Mockito.anyString(), Mockito.any(), Mockito.anyString());

    queue.enqueue("HARVEST_OPENALEX", "{\"window\":\"LIVE\"}", TaskPriority.LIVE, null);
    Task t = queue.claim(Set.of("HARVEST_OPENALEX"), "test", 1).getFirst();
    assertThatThrownBy(() -> harvest.handle(t)).hasMessageContaining("crash");
    assertThat(count("SELECT count(*) FROM work")).isZero(); // rolled back with the failed enqueue

    harvest.handle(t); // the retry
    assertThat(count("SELECT count(*) FROM work")).isEqualTo(1);
    assertThat(count("SELECT count(*) FROM task WHERE type = 'RESOLVE_CONTENT'")).isEqualTo(1);
  }

  @Test
  void liveHarvestSkipsSourcesNotYetOnboarded() throws Exception {
    long id = source("S802", false);
    stubTwoPages("S802");

    queue.enqueue("HARVEST_OPENALEX", "{\"window\":\"LIVE\"}", TaskPriority.LIVE, null);
    drain();
    verify(0, getRequestedFor(urlPathEqualTo("/works")));
    assertThat(count("SELECT count(*) FROM work")).isZero();
    assertThat(runs.recent(1).getFirst().state()).isEqualTo("DONE");

    queue.enqueue("ONBOARD_SOURCE", "{\"sourceId\":" + id + "}", TaskPriority.BACKGROUND, "onboard:" + id);
    assertThat(drain()).isEqualTo(2);
    assertThat(count("SELECT count(*) FROM work WHERE origin = 'ONBOARDING' AND source_id = " + id)).isEqualTo(3);
    assertThat(count("SELECT count(*) FROM source WHERE id = " + id + " AND onboarded_at IS NOT NULL")).isEqualTo(1);
    verify(2, getRequestedFor(urlPathEqualTo("/works")));

    // from now on LIVE lists the source; its works keep their origin
    queue.enqueue("HARVEST_OPENALEX", "{\"window\":\"LIVE\"}", TaskPriority.LIVE, null);
    drain();
    verify(4, getRequestedFor(urlPathEqualTo("/works")));
    assertThat(count("SELECT count(*) FROM work WHERE origin = 'ONBOARDING'")).isEqualTo(3);
    assertThat(count("SELECT count(*) FROM work")).isEqualTo(3);

    // an onboarded source is not imported again
    queue.enqueue("ONBOARD_SOURCE", "{\"sourceId\":" + id + "}", TaskPriority.BACKGROUND, "onboard:" + id);
    drain();
    verify(4, getRequestedFor(urlPathEqualTo("/works")));
  }

  @Test
  void onboardingWorksGetBackgroundPriority() throws Exception {
    long id = source("S803", false);
    stubTwoPages("S803");

    queue.enqueue("ONBOARD_SOURCE", "{\"sourceId\":" + id + "}", TaskPriority.BACKGROUND, "onboard:" + id);
    drain();
    assertThat(count("SELECT count(*) FROM task WHERE type = 'RESOLVE_CONTENT'")).isEqualTo(3);
    assertThat(count("SELECT count(*) FROM task WHERE type = 'RESOLVE_CONTENT' AND priority = "
        + TaskPriority.BACKGROUND.code())).isEqualTo(3);
    assertThat(count("SELECT count(*) FROM task WHERE type = 'ONBOARD_SOURCE' AND priority = "
        + TaskPriority.BACKGROUND.code())).isEqualTo(1);
    assertThat(count("SELECT count(*) FROM task WHERE type = 'ONBOARD_SOURCE' AND priority = "
        + TaskPriority.REPROCESS.code())).isEqualTo(1);
    // once onboarded, the journal is looked up in Europe PMC for a route
    assertThat(count("SELECT count(*) FROM task WHERE type = 'PROBE_EUROPEPMC' AND dedup_key = 'probe-europepmc:"
        + id + "'")).isEqualTo(1);
  }

  @Test
  void continuationCarriesItsIds() throws Exception {
    source("S810", true);
    source("S811", true);
    stubFor(get(urlPathEqualTo("/works")).withQueryParam("cursor", equalTo("*"))
        .willReturn(okJson(works("c2", "S810", "W1S810"))));
    queue.enqueue("HARVEST_OPENALEX", "{\"window\":\"LIVE\"}", TaskPriority.LIVE, null);
    assertThat(step()).isTrue();
    String payload = ((String) queued("HARVEST_OPENALEX").get("payload")).replace(" ", "");
    assertThat(payload).contains("\"ids\":[\"S810\",\"S811\"]", "\"cursor\":\"c2\"");
  }

  @Test
  void resumedBatchIgnoresNewSources() throws Exception {
    source("S820", true);
    stubFor(get(urlPathEqualTo("/works")).willReturn(okJson(works(null, "S820", "W1S820"))));
    queue.enqueue("HARVEST_OPENALEX", "{\"window\":\"LIVE\",\"batch\":0,\"cursor\":\"c2\",\"ids\":[\"S820\"]}",
        TaskPriority.LIVE, null);
    source("S821", true); // added while the batch was running
    assertThat(drain()).isEqualTo(2); // the pinned batch, then the new source as the next batch
    verify(1, getRequestedFor(urlPathEqualTo("/works"))
        .withQueryParam("filter", containing("primary_location.source.id:S820,")));
    verify(1, getRequestedFor(urlPathEqualTo("/works"))
        .withQueryParam("filter", containing("primary_location.source.id:S821,")));
  }

  @Test
  void oldPayloadWithoutIdsStillSlicesTheSourceList() throws Exception {
    source("S830", true);
    stubFor(get(urlPathEqualTo("/works")).willReturn(okJson(works(null, "S830", "W1S830"))));
    queue.enqueue("HARVEST_OPENALEX", "{\"window\":\"LIVE\",\"batch\":0,\"cursor\":\"c2\"}", TaskPriority.LIVE,
        null);
    assertThat(drain()).isEqualTo(1);
    verify(1, getRequestedFor(urlPathEqualTo("/works")).withQueryParam("filter", containing("S830")));
  }

  @Test
  void continuationsKeepLivePriority() throws Exception {
    source("S840", true);
    stubTwoPages("S840");
    queue.enqueue("HARVEST_OPENALEX", "{\"window\":\"LIVE\"}", TaskPriority.LIVE, null);
    assertThat(step()).isTrue();
    assertThat(count("SELECT count(*) FROM task WHERE state = 'QUEUED' AND type = 'HARVEST_OPENALEX' AND priority = "
        + TaskPriority.LIVE.code())).isEqualTo(1);
    drain();

    // onboarding: the continuation is REPROCESS, above the BACKFILL works it creates
    long id = source("S841", false);
    stubTwoPages("S841");
    queue.enqueue("ONBOARD_SOURCE", "{\"sourceId\":" + id + "}", TaskPriority.BACKGROUND, "onboard:" + id);
    assertThat(step()).isTrue();
    assertThat(count("SELECT count(*) FROM task WHERE state = 'QUEUED' AND type = 'ONBOARD_SOURCE' AND priority = "
        + TaskPriority.REPROCESS.code())).isEqualTo(1);
  }

  @Test
  void sourceRemovedMidRunNeitherSkipsNorRepeatsInTheNextBatch() throws Exception {
    long third = 0;
    for (int i = 1; i <= 51; i++) {
      long id = source(String.format("S9%03d", i), true);
      if (i == 3) third = id;
    }
    stubFor(get(urlPathEqualTo("/works")).willReturn(okJson(works(null, "S9001", "W1S9001"))));
    queue.enqueue("HARVEST_OPENALEX", "{\"window\":\"LIVE\"}", TaskPriority.LIVE, null);
    assertThat(step()).isTrue(); // the first 50 sources
    // a source of the first batch is deactivated and a new one added, then the next batch runs
    jdbc.update("UPDATE source SET active = false WHERE id = ?", third);
    source("S9052", true);
    assertThat(step()).isTrue();
    assertThat(step()).isFalse();
    verify(2, getRequestedFor(urlPathEqualTo("/works")));
    verify(1, getRequestedFor(urlPathEqualTo("/works"))
        .withQueryParam("filter", containing("primary_location.source.id:S9051|S9052,")));
    verify(1, getRequestedFor(urlPathEqualTo("/works")).withQueryParam("filter", containing("S9050")));
    assertThat(runs.recent(1).getFirst().state()).isEqualTo("DONE");
  }

  private void alias(String openalexId, long sourceId) {
    jdbc.update("INSERT INTO source_openalex_alias (openalex_id, source_id) VALUES (?, ?)", openalexId, sourceId);
  }

  @Test
  void batchCountsIdsNotJournals() throws Exception {
    for (int i = 1; i <= 49; i++) source(String.format("S9%03d", i), true);
    long last = source("S9050", true);
    alias("S7001", last);
    alias("S7002", last);
    stubFor(get(urlPathEqualTo("/works")).willReturn(okJson(works(null, "S9001", "W1S9001"))));

    queue.enqueue("HARVEST_OPENALEX", "{\"window\":\"LIVE\"}", TaskPriority.LIVE, null);
    assertThat(step()).isTrue(); // 49 journals: the 50th brings its two aliases, 52 ids, and waits for the next batch
    String first = ((String) queued("HARVEST_OPENALEX").get("payload")).replace(" ", "");
    assertThat(first).contains("\"batch\":1").doesNotContain("S9050");
    assertThat(step()).isTrue();
    assertThat(step()).isFalse();

    verify(2, getRequestedFor(urlPathEqualTo("/works")));
    verify(1, getRequestedFor(urlPathEqualTo("/works"))
        .withQueryParam("filter", containing("primary_location.source.id:S9001|S9002|"))
        .withQueryParam("filter", containing("S9049,")).withQueryParam("filter", notContaining("S9050")));
    verify(1, getRequestedFor(urlPathEqualTo("/works"))
        .withQueryParam("filter", containing("primary_location.source.id:S9050|S7001|S7002,")));
    assertThat(runs.recent(1).getFirst().state()).isEqualTo("DONE");
    assertThat(count("SELECT count(*) FROM source WHERE last_harvested IS NOT NULL")).isEqualTo(50);
  }

  @Test
  void resumedBatchMapsAnAliasToItsJournal() throws Exception {
    long kept = source("S820", true);
    alias("S821", kept); // a journal merged into the kept one while the batch ran: its id is in the stored batch
    stubFor(get(urlPathEqualTo("/works")).willReturn(okJson(works(null, "S821", "W1S821"))));
    queue.enqueue("HARVEST_OPENALEX", "{\"window\":\"LIVE\",\"batch\":0,\"cursor\":\"c2\",\"ids\":[\"S821\"]}",
        TaskPriority.LIVE, null);

    assertThat(drain()).isEqualTo(1);

    // the stored id set is unchanged (the alias maps to a journal): the cursor is kept, and the work is the kept one's
    verify(1, getRequestedFor(urlPathEqualTo("/works")).withQueryParam("cursor", equalTo("c2"))
        .withQueryParam("filter", containing("primary_location.source.id:S821,")));
    assertThat(count("SELECT count(*) FROM work WHERE source_id = " + kept)).isEqualTo(1);
    assertThat(count("SELECT count(*) FROM source WHERE id = " + kept + " AND last_harvested IS NOT NULL")).isEqualTo(1);
  }

  @Test
  void liveHarvestFilesAnAliasWorkUnderTheKeptJournal() throws Exception {
    long kept = source("S830", true);
    alias("S831", kept);
    stubFor(get(urlPathEqualTo("/works")).willReturn(okJson(works(null, "S831", "W1S831"))));
    queue.enqueue("HARVEST_OPENALEX", "{\"window\":\"LIVE\"}", TaskPriority.LIVE, null);

    assertThat(drain()).isEqualTo(1);

    verify(1, getRequestedFor(urlPathEqualTo("/works"))
        .withQueryParam("filter", containing("primary_location.source.id:S830|S831,")));
    assertThat(count("SELECT count(*) FROM work WHERE source_id = " + kept)).isEqualTo(1);
  }

  @Test
  void openalexHarvestWritesIdentifiersAndSighting() throws Exception {
    long src = source("S802", true);
    stubFor(get(urlPathEqualTo("/works")).withQueryParam("filter", containing("S802"))
        .willReturn(okJson(works(null, "S802", "W111111").replace("10.1/", "10.1234/"))));
    queue.enqueue("HARVEST_OPENALEX", "{\"window\":\"LIVE\"}", TaskPriority.LIVE, null);
    drain();

    long id = jdbc.queryForObject("SELECT id FROM work WHERE openalex_id = 'W111111'", Long.class);
    assertThat(jdbc.queryForList("SELECT scheme || ':' || value FROM work_identifier WHERE work_id = ? ORDER BY 1",
        String.class, id)).containsExactly("DOI:10.1234/w111111", "OPENALEX:W111111");
    assertThat(jdbc.queryForList("SELECT layer FROM work_sighting WHERE work_id = ?", String.class, id))
        .containsExactly("OPENALEX");
    assertThat(jdbc.queryForObject("SELECT source_id FROM work_sighting WHERE work_id = ?", Long.class, id))
        .isEqualTo(src);
  }

  @Test
  void harvestWritesCandidates() throws Exception {
    source("S803", true);
    stubFor(get(urlPathEqualTo("/works")).withQueryParam("filter", containing("S803"))
        .willReturn(okJson(works(null, "S803", "W222222").replace("\"publication_date\"",
            "\"locations\":[{\"pdf_url\":\"https://pub.example/a.pdf\",\"license\":\"cc-by\",\"source\":{\"type\":\"journal\"}},{\"pdf_url\":\"https://repo.example/a.pdf?utm_source=x\",\"license\":null,\"source\":{\"type\":\"repository\"}},{\"pdf_url\":null,\"landing_page_url\":\"https://pub.example/a\"}],\"publication_date\""))));
    queue.enqueue("HARVEST_OPENALEX", "{\"window\":\"LIVE\"}", TaskPriority.LIVE, null);
    drain();
    long id = jdbc.queryForObject("SELECT id FROM work WHERE openalex_id = 'W222222'", Long.class);
    String sql = "SELECT url || ' ' || origin || ' ' || coalesce(licence, '-') || ' ' || repository "
        + "FROM work_pdf_link WHERE work_id = ? ORDER BY url";
    assertThat(jdbc.queryForList(sql, String.class, id)).containsExactly(
        "https://pub.example/a.pdf OPENALEX cc-by false", "https://repo.example/a.pdf OPENALEX - true");

    // the same window again: no second copy
    queue.enqueue("HARVEST_OPENALEX", "{\"window\":\"LIVE\"}", TaskPriority.LIVE, null);
    drain();
    assertThat(jdbc.queryForList(sql, String.class, id)).hasSize(2);
  }

  @Test
  void recordHoldingTwoWorksIdentifiersQueuesMergeWorks() {
    var a = rec(null, "10.1234/m1");
    var b = rec("W222222", null);
    var both = rec("W222222", "10.1234/m1");
    assertThat(pager.store(a, Layer.CROSSREF, List.of(IdScheme.id(IdScheme.DOI, "10.1234/m1")), TaskPriority.LIVE))
        .isTrue();
    assertThat(pager.store(b, Layer.OPENALEX, List.of(IdScheme.id(IdScheme.OPENALEX, "W222222")), TaskPriority.LIVE))
        .isTrue();
    long idA = jdbc.queryForObject("SELECT id FROM work WHERE doi = '10.1234/m1'", Long.class);
    long idB = jdbc.queryForObject("SELECT id FROM work WHERE openalex_id = 'W222222'", Long.class);

    pager.store(both, Layer.OPENALEX, List.of(IdScheme.id(IdScheme.DOI, "10.1234/m1"),
        IdScheme.id(IdScheme.OPENALEX, "W222222")), TaskPriority.LIVE);

    long lo = Math.min(idA, idB);
    long hi = Math.max(idA, idB);
    assertThat(jdbc.queryForObject("SELECT payload::text FROM task WHERE type = 'MERGE_WORKS' AND dedup_key = ?",
        String.class, "merge:" + lo + ":" + hi).replace(" ", ""))
        .isEqualTo("{\"other\":" + hi + ",\"survivor\":" + lo + "}");
  }

  private static org.catalogueoflife.garrulus.store.work.Work rec(String openalexId, String doi) {
    return new org.catalogueoflife.garrulus.store.work.Work(null, openalexId, doi, null, null, null, null, null,
        null, null, null, null, null, null, null, null, null, null, "LIVE", null, null, null, null, null, null, null,
        null, null, null, null, null, null, null);
  }

  @Test
  void onboardingContinuationKeepsAHigherPriority() throws Exception {
    long id = source("S850", false);
    stubTwoPages("S850");
    queue.enqueue("ONBOARD_SOURCE", "{\"sourceId\":" + id + "}", TaskPriority.LIVE, "onboard:" + id);
    assertThat(step()).isTrue();
    assertThat(count("SELECT count(*) FROM task WHERE state = 'QUEUED' AND type = 'ONBOARD_SOURCE' AND priority = "
        + TaskPriority.LIVE.code())).isEqualTo(1);
  }

  @Test
  void lateJatsAbstractReResolves() {
    org.catalogueoflife.garrulus.store.work.Work plain = new org.catalogueoflife.garrulus.store.work.Work(null,
        null, "10.1/late", null, "T", null, null, null, null, null, null, null, null, null, null, null, null, null,
        "LIVE", null, null, null, null, null, null, null, null, null, null, null, null, null, null);
    org.catalogueoflife.garrulus.store.work.Work withJats = new org.catalogueoflife.garrulus.store.work.Work(null,
        null, "10.1/late", null, null, null, null, null, null, null, null, null, null, null, null, null, null, null,
        null, null, null, null, null, null, null, null, "<abstract>x</abstract>", null, null, null, null, null, null);
    assertThat(pager.store(plain, Layer.CROSSREF, List.of(), TaskPriority.LIVE)).isTrue();
    long id = jdbc.queryForObject("SELECT id FROM work WHERE doi = '10.1/late'", Long.class);
    jdbc.update("UPDATE work SET state = 'CONTENT_RESOLVED'");
    jdbc.update("UPDATE task SET state = 'DONE', finished = now()");

    assertThat(pager.store(withJats, Layer.CROSSREF, List.of(), TaskPriority.LIVE)).isFalse();
    assertThat(count("SELECT count(*) FROM task WHERE type = 'RESOLVE_CONTENT' AND state = 'QUEUED' AND dedup_key LIKE 'content:"
        + id + ":abs:%'")).isEqualTo(1);

    assertThat(pager.store(withJats, Layer.CROSSREF, List.of(), TaskPriority.LIVE)).isFalse();
    assertThat(count("SELECT count(*) FROM task WHERE dedup_key LIKE 'content:" + id + ":abs:%'")).isEqualTo(1);
  }

  @Test
  void ceasedJournalIsNeitherHarvestedNorOnboarded() throws Exception {
    long live = source("S801", true);
    long ceased = source("S802", true);
    long notYet = source("S803", false);
    jdbc.update("UPDATE source SET publication_status = 'CEASED', ceased_reason = 'STOPPED' WHERE id IN (?, ?)",
        ceased, notYet);
    stubTwoPages("S801");
    queue.enqueue("HARVEST_OPENALEX", "{\"window\":\"LIVE\"}", TaskPriority.LIVE, null);
    queue.enqueue("ONBOARD_SOURCE", "{\"sourceId\":" + notYet + "}", TaskPriority.BACKGROUND, "onboard:" + notYet);
    drain();

    verify(0, getRequestedFor(urlPathEqualTo("/works")).withQueryParam("filter", containing("S802")));
    verify(0, getRequestedFor(urlPathEqualTo("/works")).withQueryParam("filter", containing("S803")));
    assertThat(count("SELECT count(*) FROM work")).isEqualTo(3); // the live journal alone
    assertThat(count("SELECT count(*) FROM source WHERE onboarded_at IS NOT NULL AND id = " + notYet)).isZero();
    assertThat(live).isNotEqualTo(ceased);
  }

  @Test
  void continuationAfterAJournalCeasedRestartsTheBatch() throws Exception {
    source("S811", true);
    long gone = source("S812", true);
    jdbc.update("UPDATE source SET publication_status = 'CEASED', ceased_reason = 'STOPPED' WHERE id = ?", gone);
    stubFor(get(urlPathEqualTo("/works")).atPriority(1).withQueryParam("cursor", equalTo("c2"))
        .willReturn(aResponse().withStatus(400)));
    stubFor(get(urlPathEqualTo("/works")).atPriority(5).withQueryParam("cursor", equalTo("*"))
        .willReturn(okJson(works(null, "S811", "W1S811"))));
    String from = LocalDate.now(ZoneOffset.UTC).minusDays(120).toString();
    queue.enqueue("HARVEST_OPENALEX", "{\"window\":\"LIVE\",\"from\":\"" + from + "\",\"batch\":0,"
        + "\"cursor\":\"c2\",\"page\":2,\"ids\":[\"S811\",\"S812\"]}", TaskPriority.LIVE, "open-batch");
    drain();
    verify(0, getRequestedFor(urlPathEqualTo("/works")).withQueryParam("cursor", equalTo("c2")));
    verify(1, getRequestedFor(urlPathEqualTo("/works")).withQueryParam("cursor", equalTo("*"))
        .withQueryParam("filter", notContaining("S812")));
    assertThat(count("SELECT count(*) FROM task WHERE state = 'DEAD'")).isZero();
    assertThat(count("SELECT count(*) FROM work")).isEqualTo(1);
  }
}

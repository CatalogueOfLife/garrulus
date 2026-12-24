package org.catalogueoflife.garrulus.indexer.layer;

import static java.util.concurrent.TimeUnit.SECONDS;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;

import java.lang.reflect.Method;
import java.net.URI;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.catalogueoflife.garrulus.indexer.AbstractPostgresIT;
import org.catalogueoflife.garrulus.indexer.harvest.HarvestOutage;
import org.catalogueoflife.garrulus.indexer.http.HttpProblem;
import org.catalogueoflife.garrulus.indexer.task.TaskDispatcher;
import org.catalogueoflife.garrulus.store.harvest.HarvestRun;
import org.catalogueoflife.garrulus.store.harvest.HarvestRunMapper;
import org.catalogueoflife.garrulus.store.route.SourceRouteMapper;
import org.catalogueoflife.garrulus.store.task.Task;
import org.catalogueoflife.garrulus.store.task.TaskPriority;
import org.catalogueoflife.garrulus.store.task.TaskQueue;
import org.catalogueoflife.garrulus.store.work.Layer;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.env.MockEnvironment;

class LayerHarvestHandlerIT extends AbstractPostgresIT {

  private static final String SECOND = "tok-2";

  @Autowired LayerWriter writer;
  @Autowired TaskQueue queue;
  @Autowired HarvestRunMapper runs;
  @Autowired SourceRouteMapper routes;
  @Autowired org.catalogueoflife.garrulus.store.source.SourceMapper sources;
  @Autowired HarvestOutage outage;
  @Autowired Clock clock;
  @Autowired JdbcTemplate jdbc;

  long sourceId;
  long routeId;

  /** Two pages: two works (one skipped by the layer itself), then one recent work and one from 1998. */
  static final class FakeLayer implements HarvestLayer {
    final List<String> positions = new ArrayList<>();
    final List<List<Long>> jobSourceIds = new ArrayList<>();
    @Nullable String failOn;
    int status = 503;
    @Nullable String afterSecond; // the position the second page gives
    long sourceId;

    @Override
    public Layer layer() {
      return Layer.OAI;
    }

    @Override
    public LayerPage page(LayerJob job, @Nullable String position) {
      positions.add(position);
      jobSourceIds.add(job.sourceIds());
      if (failOn != null && failOn.equals(position == null ? "start" : position)) {
        throw new HttpProblem(URI.create("https://journal.example.org/oai"), status, status >= 500, "HTTP " + status, null);
      }
      LocalDate recent = LocalDate.now(ZoneOffset.UTC).minusDays(5);
      if (position == null) {
        return new LayerPage(List.of(hw("10.5555/p1a", recent), hw("10.5555/p1b", recent)), SECOND, 1, 1);
      }
      return new LayerPage(List.of(hw("10.5555/p2a", recent), hw("10.5555/p2old", LocalDate.of(1998, 3, 1))),
          afterSecond, 1, 0);
    }

    private HarvestedWork hw(String doi, LocalDate published) {
      return LayerWriterIT.harvested(doi, published);
    }
  }

  static final class FakeHandler extends LayerHarvestHandler {
    final FakeLayer fake;

    FakeHandler(FakeLayer fake, LayerWriter writer, TaskQueue queue, HarvestRunMapper runs,
        SourceRouteMapper routes, org.catalogueoflife.garrulus.store.source.SourceMapper sources, HarvestOutage outage,
        Clock clock, MockEnvironment env) {
      super(writer, queue, runs, routes, sources, outage, clock, env);
      this.fake = fake;
    }

    @Override
    protected HarvestLayer layer() {
      return fake;
    }
  }

  FakeLayer fake;
  FakeHandler handler;

  @BeforeEach
  void clean() {
    jdbc.update("DELETE FROM task");
    jdbc.update("DELETE FROM harvest_run");
    jdbc.update("DELETE FROM work");
    jdbc.update("DELETE FROM source");
    sourceId = jdbc.queryForObject("INSERT INTO source (issn_l, title, tier, origin, onboarded_at) "
        + "VALUES ('1234-5679', 'Fake Journal', 'FOLLOWED', 'MANUAL', now()) RETURNING id", Long.class);
    routeId = jdbc.queryForObject("INSERT INTO source_route (source_id, layer, config, status, origin) "
        + "VALUES (?, 'OAI', '{\"baseUrl\":\"https://journal.example.org/oai\"}', 'ACTIVE', 'SEED') RETURNING id",
        Long.class, sourceId);
    fake = new FakeLayer();
    handler = handler(new MockEnvironment());
  }

  private FakeHandler handler(MockEnvironment env) {
    return new FakeHandler(fake, writer, queue, runs, routes, sources, outage, clock, env);
  }

  private LocalDate from() {
    return LocalDate.now(ZoneOffset.UTC).minusDays(3);
  }

  private void enqueueFirst(LayerMode mode, TaskPriority priority) {
    queue.enqueue(handler.type(), LayerHarvestHandler.firstPayload("r" + routeId, routeId, List.of(sourceId), from(),
        null, mode), priority, LayerHarvestHandler.key(Layer.OAI, "r" + routeId, mode, from(), null));
  }

  private @Nullable Task claim() {
    List<Task> t = queue.claim(Set.of(handler.type()), "test", 1);
    return t.isEmpty() ? null : t.getFirst();
  }

  private int drain() throws Exception {
    int n = 0;
    for (Task t = claim(); t != null; t = claim()) {
      handler.handle(t);
      queue.complete(t.id(), t.attempts());
      n++;
    }
    return n;
  }

  private long count(String sql, Object... args) {
    return jdbc.queryForObject(sql, Long.class, args);
  }

  @Test
  void walksPagesAndFinishesRunDone() throws Exception {
    assertThat(handler.type()).isEqualTo("HARVEST_OAI");
    enqueueFirst(LayerMode.LIVE, TaskPriority.LIVE);
    assertThat(drain()).isEqualTo(2);

    assertThat(fake.positions).containsExactly(null, SECOND);
    assertThat(jdbc.queryForList("SELECT doi FROM work ORDER BY doi", String.class))
        .containsExactly("10.5555/p1a", "10.5555/p1b", "10.5555/p2a");
    HarvestRun run = runs.recent(1).getFirst();
    assertThat(run.adapter()).isEqualTo("OAI");
    assertThat(run.state()).isEqualTo("DONE");
    assertThat(run.calls()).isEqualTo(2);
    assertThat(run.worksSeen()).isEqualTo(3);
    assertThat(run.worksNew()).isEqualTo(3);
    assertThat(run.windowFrom()).isEqualTo(from());
    assertThat(count("SELECT count(*) FROM task WHERE type = 'RESOLVE_CONTENT' AND priority = 0")).isEqualTo(3);
    // the last page marks the route as working
    assertThat(routes.get(routeId).lastOk()).isNotNull();
    // the continuation carried the run and the position
    assertThat(jdbc.queryForList("SELECT dedup_key FROM task WHERE type = 'HARVEST_OAI' ORDER BY id", String.class))
        .containsExactly(LayerHarvestHandler.key(Layer.OAI, "r" + routeId, LayerMode.LIVE, from(), null),
            LayerHarvestHandler.key(Layer.OAI, "r" + routeId, LayerMode.LIVE, from(), SECOND));
    assertThat(LayerHarvestHandler.key(Layer.OAI, "r" + routeId, LayerMode.LIVE, from(), SECOND))
        .matches("harvest:oai:r" + routeId + ":LIVE:" + from() + ":[0-9a-f]{12}");
    assertThat(LayerHarvestHandler.key(Layer.OAI, "r" + routeId, LayerMode.LIVE, from(), null))
        .isEqualTo("harvest:oai:r" + routeId + ":LIVE:" + from() + ":start");
  }

  /** The continuation would have the key of the page that runs: nothing was queued and the run stayed RUNNING for ever. */
  @Test
  void aPageThatNamesItselfAsTheNextEndsTheJob() throws Exception {
    fake.afterSecond = SECOND;
    enqueueFirst(LayerMode.LIVE, TaskPriority.LIVE);
    assertThat(drain()).isEqualTo(2);
    HarvestRun run = runs.recent(1).getFirst();
    assertThat(run.state()).isEqualTo("DONE");
    assertThat(run.error()).contains("the next page is the page just read");
    assertThat(run.worksSeen()).isEqualTo(3);
    assertThat(routes.get(routeId).lastOk()).isNotNull();
  }

  @Test
  void onboardingAndBackfillRunsHaveTheirOwnAdapter() throws Exception {
    enqueueFirst(LayerMode.ONBOARDING, TaskPriority.REPROCESS);
    drain();
    assertThat(runs.recent(1).getFirst().adapter()).isEqualTo("OAI_ONBOARDING");
    assertThat(jdbc.queryForList("SELECT DISTINCT origin FROM work", String.class)).containsExactly("ONBOARDING");
    assertThat(count("SELECT count(*) FROM task WHERE type = 'RESOLVE_CONTENT' AND priority = 1")).isEqualTo(3);

    jdbc.update("DELETE FROM work");
    fake.positions.clear();
    enqueueFirst(LayerMode.BACKFILL, TaskPriority.BACKFILL);
    drain();
    assertThat(runs.recent(1).getFirst().adapter()).isEqualTo("OAI_BACKFILL");
    assertThat(jdbc.queryForList("SELECT DISTINCT origin FROM work", String.class)).containsExactly("BACKFILL");
  }

  @Test
  void outageDefersSamePageWithoutAttempt() throws Exception {
    fake.failOn = SECOND;
    enqueueFirst(LayerMode.LIVE, TaskPriority.LIVE);
    Instant before = Instant.now();
    assertThat(drain()).isEqualTo(2); // the first page, then the second one, which defers itself and completes

    HarvestRun run = runs.recent(1).getFirst();
    assertThat(run.state()).isEqualTo("DEFERRED");
    Map<String, Object> next = jdbc.queryForMap("SELECT payload::text AS payload, run_after, dedup_key, attempts "
        + "FROM task WHERE state = 'QUEUED' AND type = 'HARVEST_OAI'");
    String payload = ((String) next.get("payload")).replace(" ", "");
    assertThat(payload).contains("\"position\":\"tok-2\"", "\"runId\":" + run.id(), "\"mode\":\"LIVE\"");
    Instant runAfter = ((java.sql.Timestamp) next.get("run_after")).toInstant();
    assertThat(runAfter).isBetween(before.plus(Duration.ofMinutes(30)).minusSeconds(1),
        Instant.now().plus(Duration.ofMinutes(30)).plusSeconds(1));
    assertThat((String) next.get("dedup_key")).isEqualTo(HarvestOutage.key(
        LayerHarvestHandler.key(Layer.OAI, "r" + routeId, LayerMode.LIVE, from(), SECOND), runAfter));
    assertThat(((Number) next.get("attempts")).intValue()).isZero();
    assertThat(count("SELECT count(*) FROM task WHERE state = 'DEAD'")).isZero();
    assertThat(routes.get(routeId).lastOk()).isNull();

    // once the service is back, the deferred page finishes the same run
    fake.failOn = null;
    jdbc.update("UPDATE task SET run_after = now() WHERE type = 'HARVEST_OAI' AND state = 'QUEUED'");
    assertThat(drain()).isEqualTo(1);
    assertThat(runs.get(run.id()).state()).isEqualTo("DONE");
    assertThat(fake.positions).containsExactly(null, SECOND, SECOND);
  }

  /** The {@code outageSince} of the queued page of this test's job, or null. */
  private @Nullable Instant queuedOutageSince() {
    String since = jdbc.queryForObject("SELECT payload->>'outageSince' FROM task WHERE state = 'QUEUED' "
        + "AND type = 'HARVEST_OAI'", String.class);
    return since == null ? null : Instant.parse(since);
  }

  /**
   * Makes the queued page due, as if its retry delay had passed. Its dedup key holds the minute of its retry: it gets
   * another one, or the page deferred again within the same minute would collide with it while it runs.
   */
  private void retryIsDue() {
    jdbc.update("UPDATE task SET run_after = now(), dedup_key = dedup_key || '-earlier' "
        + "WHERE type = 'HARVEST_OAI' AND state = 'QUEUED'");
  }

  /** Makes the queued page due and dates its outage back by the given time. */
  private void outageStartedAgo(Duration ago) {
    retryIsDue();
    jdbc.update("UPDATE task SET payload = jsonb_set(payload, '{outageSince}', to_jsonb(?::text)) "
        + "WHERE type = 'HARVEST_OAI' AND state = 'QUEUED'", Instant.now().minus(ago).toString());
  }

  @Test
  void aDeferredPageKeepsTheStartOfItsOutage() throws Exception {
    fake.failOn = SECOND;
    enqueueFirst(LayerMode.LIVE, TaskPriority.LIVE);
    Instant before = Instant.now();
    drain();
    Instant since = queuedOutageSince();
    assertThat(since).isBetween(before.minusSeconds(1), Instant.now().plusSeconds(1));

    // the page meets the outage again: its outage still started then
    retryIsDue();
    assertThat(drain()).isEqualTo(1);
    assertThat(queuedOutageSince()).isEqualTo(since);
    assertThat(routes.get(routeId).status()).isEqualTo("ACTIVE");
  }

  @Test
  void aRouteOutageBeyondTheLimitMarksTheRouteBroken() throws Exception {
    fake.failOn = "start";
    enqueueFirst(LayerMode.LIVE, TaskPriority.LIVE);
    drain();
    outageStartedAgo(Duration.ofDays(4));

    // three days of outage on the same page: the route's site is down for good (Arnaldoa: HTTP 500 for 11 days)
    assertThat(drain()).isEqualTo(1);
    assertThat(count("SELECT count(*) FROM task WHERE type = 'HARVEST_OAI' AND state = 'QUEUED'")).isZero();
    assertThat(count("SELECT count(*) FROM task WHERE state = 'DEAD'")).isZero();
    assertThat(routes.get(routeId).status()).isEqualTo("BROKEN");
    assertThat(routes.get(routeId).lastError()).contains("HTTP 503", "failing since");
    HarvestRun run = runs.recent(1).getFirst();
    assertThat(run.state()).isEqualTo("FAILED");
    assertThat(run.error()).contains("HTTP 503");
  }

  /** One hour of 403 from Wiley used up the attempts of 115 feeds and stopped them for good. */
  @Test
  void aRouteThatWorkedBeforeWaitsOutBeingTurnedAway() throws Exception {
    routes.markOk(routeId, Instant.now().minus(Duration.ofDays(1)));
    fake.failOn = "start";
    fake.status = 403;
    enqueueFirst(LayerMode.LIVE, TaskPriority.LIVE);
    Instant before = Instant.now();
    drain();
    assertThat(routes.get(routeId).status()).isEqualTo("ACTIVE");
    assertThat(runs.recent(1).getFirst().state()).isEqualTo("DEFERRED");
    Instant runAfter = jdbc.queryForObject("SELECT run_after FROM task WHERE type = 'HARVEST_OAI' AND state = 'QUEUED'",
        java.sql.Timestamp.class).toInstant();
    assertThat(runAfter).isBetween(before.plus(Duration.ofHours(3)).minusSeconds(1), Instant.now().plus(Duration.ofHours(3)));

    // still turned away after three days: the route is BROKEN
    outageStartedAgo(Duration.ofDays(4));
    assertThat(drain()).isEqualTo(1);
    assertThat(count("SELECT count(*) FROM task WHERE type = 'HARVEST_OAI' AND state = 'QUEUED'")).isZero();
    assertThat(routes.get(routeId).status()).isEqualTo("BROKEN");
    assertThat(routes.get(routeId).lastError()).contains("HTTP 403", "failing since");
  }

  @Test
  void aRouteThatNeverWorkedFailsWhenTurnedAway() {
    fake.failOn = "start";
    fake.status = 404;
    enqueueFirst(LayerMode.LIVE, TaskPriority.LIVE);
    Task t = claim();
    org.assertj.core.api.Assertions.assertThatThrownBy(() -> handler.handle(t)).isInstanceOf(HttpProblem.class);
    assertThat(runs.recent(1).getFirst().state()).isEqualTo("FAILED");
    assertThat(count("SELECT count(*) FROM task WHERE type = 'HARVEST_OAI' AND state = 'QUEUED'")).isZero();
  }

  @Test
  void aBackfillOutageBeyondTheLimitEndsTheJobAndLeavesTheRouteActive() throws Exception {
    fake.failOn = "start";
    enqueueFirst(LayerMode.BACKFILL, TaskPriority.BACKFILL);
    drain();
    outageStartedAgo(Duration.ofDays(4));

    // the history gives up, the daily harvest goes on: the route stays ACTIVE and says why
    assertThat(drain()).isEqualTo(1);
    assertThat(count("SELECT count(*) FROM task WHERE type = 'HARVEST_OAI' AND state = 'QUEUED'")).isZero();
    assertThat(routes.get(routeId).status()).isEqualTo("ACTIVE");
    assertThat(routes.get(routeId).lastError()).contains("HTTP 503");
    assertThat(runs.recent(1).getFirst().state()).isEqualTo("FAILED");
  }

  @Test
  void aJobWithoutARouteWaitsOutAnyOutage() throws Exception {
    fake.failOn = "start";
    queue.enqueue(handler.type(), LayerHarvestHandler.firstPayload("s" + sourceId, null, List.of(sourceId), from(),
        null, LayerMode.LIVE), TaskPriority.LIVE,
        LayerHarvestHandler.key(Layer.OAI, "s" + sourceId, LayerMode.LIVE, from(), null));
    drain();
    outageStartedAgo(Duration.ofDays(4));

    // a fixed API (OpenAlex, Crossref) comes back: its job is never given up
    assertThat(drain()).isEqualTo(1);
    assertThat(count("SELECT count(*) FROM task WHERE type = 'HARVEST_OAI' AND state = 'QUEUED'")).isEqualTo(1);
    assertThat(runs.recent(1).getFirst().state()).isEqualTo("DEFERRED");
  }

  @Test
  void otherFailureMarksRunFailedAndThrows() {
    HarvestLayer broken = new HarvestLayer() {
      @Override public Layer layer() {
        return Layer.OAI;
      }

      @Override public LayerPage page(LayerJob job, @Nullable String position) {
        throw new HttpProblem(URI.create("https://journal.example.org/oai"), 400, false, "HTTP 400", null);
      }
    };
    LayerHarvestHandler h = new LayerHarvestHandler(writer, queue, runs, routes, sources, outage, clock,
        new MockEnvironment()) {
      @Override protected HarvestLayer layer() {
        return broken;
      }
    };
    enqueueFirst(LayerMode.LIVE, TaskPriority.LIVE);
    Task t = claim();
    assertThatThrownBy(() -> h.handle(t)).isInstanceOf(HttpProblem.class);
    HarvestRun run = runs.recent(1).getFirst();
    assertThat(run.state()).isEqualTo("FAILED");
    assertThat(run.error()).contains("HTTP 400");
    // the route shows why; one failed attempt is no reason to give it up
    assertThat(routes.get(routeId).lastError()).contains("HTTP 400");
    assertThat(routes.get(routeId).status()).isEqualTo("ACTIVE");

    // the attempt that makes the task DEAD marks the route BROKEN: no nightly re-read of a dead route
    Task last = new Task(t.id(), t.type(), t.payload(), t.priority(), t.state(), 5, t.runAfter(), null, null, null,
        t.dedupKey(), t.created());
    assertThatThrownBy(() -> h.handle(last)).isInstanceOf(HttpProblem.class);
    assertThat(routes.get(routeId).status()).isEqualTo("BROKEN");
    assertThat(routes.get(routeId).lastError()).contains("HTTP 400");
  }

  @Test
  void aDeadBackfillLeavesTheRouteActive() {
    HarvestLayer broken = new HarvestLayer() {
      @Override public Layer layer() {
        return Layer.OAI;
      }

      @Override public LayerPage page(LayerJob job, @Nullable String position) {
        throw new HttpProblem(URI.create("https://journal.example.org/oai"), 400, false, "HTTP 400", null);
      }
    };
    LayerHarvestHandler h = new LayerHarvestHandler(writer, queue, runs, routes, sources, outage, clock,
        new MockEnvironment()) {
      @Override protected HarvestLayer layer() {
        return broken;
      }
    };
    enqueueFirst(LayerMode.BACKFILL, TaskPriority.BACKFILL);
    Task t = claim();
    Task last = new Task(t.id(), t.type(), t.payload(), t.priority(), t.state(), 5, t.runAfter(), null, null, null,
        t.dedupKey(), t.created());
    // the history failed, the daily harvest still works: the route stays ACTIVE and says why
    assertThatThrownBy(() -> h.handle(last)).isInstanceOf(HttpProblem.class);
    assertThat(routes.get(routeId).status()).isEqualTo("ACTIVE");
    assertThat(routes.get(routeId).lastError()).contains("HTTP 400");
  }

  @Test
  void redeliveredPageCreatesNoDuplicates() throws Exception {
    enqueueFirst(LayerMode.LIVE, TaskPriority.LIVE);
    Task first = claim();
    handler.handle(first);
    handler.handle(first); // delivered again after a crash before completion
    queue.complete(first.id(), first.attempts());

    assertThat(count("SELECT count(*) FROM work")).isEqualTo(2);
    assertThat(count("SELECT count(*) FROM task WHERE type = 'RESOLVE_CONTENT'")).isEqualTo(2);
    assertThat(count("SELECT count(*) FROM task WHERE type = 'HARVEST_OAI' AND state = 'QUEUED'")).isEqualTo(1);

    Task second = claim();
    handler.handle(second);
    handler.handle(second);
    queue.complete(second.id(), second.attempts());
    assertThat(count("SELECT count(*) FROM work")).isEqualTo(3);
    assertThat(count("SELECT count(*) FROM task WHERE type = 'RESOLVE_CONTENT'")).isEqualTo(3);
    assertThat(count("SELECT count(*) FROM task WHERE type = 'HARVEST_OAI' AND state = 'QUEUED'")).isZero();
  }

  @Test
  void disabledLayerLeavesTasksQueued() throws Exception {
    FakeHandler off = handler(new MockEnvironment().withProperty("garrulus.layers.oai.enabled", "false"));
    assertThat(off.enabled()).isFalse();
    assertThat(handler.enabled()).isTrue();
    enqueueFirst(LayerMode.LIVE, TaskPriority.LIVE);

    TaskDispatcher dispatcher = new TaskDispatcher(queue, List.of(off), 1, 5, Duration.ofMinutes(1),
        Duration.ofHours(1), clock);
    try {
      dispatcher.onStartup();
      poll(dispatcher);
      Thread.sleep(300);
      assertThat(jdbc.queryForObject("SELECT state FROM task WHERE type = 'HARVEST_OAI'", String.class))
          .isEqualTo("QUEUED");
    } finally {
      dispatcher.destroy();
    }

    // the same task is taken as soon as the layer is on
    TaskDispatcher on = new TaskDispatcher(queue, List.of(handler), 1, 5, Duration.ofMinutes(1),
        Duration.ofHours(1), clock);
    try {
      on.onStartup();
      poll(on);
      await().atMost(10, SECONDS).until(() -> !fake.positions.isEmpty());
    } finally {
      on.destroy();
    }
  }

  /** The scheduled poll of a dispatcher that is not a Spring bean, called by hand. */
  private static void poll(TaskDispatcher d) throws Exception {
    Method m = TaskDispatcher.class.getDeclaredMethod("poll");
    m.setAccessible(true);
    m.invoke(d);
  }

  @Test
  void ceasedSourceJobMakesNoCall() throws Exception {
    jdbc.update("UPDATE source SET publication_status = 'CEASED', ceased_reason = 'STOPPED' WHERE id = ?", sourceId);
    enqueueFirst(LayerMode.LIVE, TaskPriority.LIVE);
    assertThat(drain()).isEqualTo(1);
    assertThat(fake.positions).isEmpty();
    assertThat(count("SELECT count(*) FROM harvest_run")).isZero();
    assertThat(count("SELECT count(*) FROM work")).isZero();
    assertThat(count("SELECT count(*) FROM task WHERE state = 'DEAD'")).isZero();
    assertThat(count("SELECT count(*) FROM task WHERE type = 'HARVEST_OAI' AND state = 'QUEUED'")).isZero();
  }

  @Test
  void ceasedSourceOfARouteOnlyJobMakesNoCall() throws Exception {
    jdbc.update("UPDATE source SET publication_status = 'CEASED', ceased_reason = 'STOPPED' WHERE id = ?", sourceId);
    queue.enqueue(handler.type(), LayerHarvestHandler.firstPayload("r" + routeId, routeId, List.of(), from(), null,
        LayerMode.BACKFILL), TaskPriority.BACKFILL, "route-only");
    assertThat(drain()).isEqualTo(1);
    assertThat(fake.positions).isEmpty();
    assertThat(count("SELECT count(*) FROM harvest_run")).isZero();
  }

  @Test
  void ceasedIdsAreTakenOutOfAJobOfSeveralSources() throws Exception {
    long other = jdbc.queryForObject("INSERT INTO source (issn_l, title, tier, origin, onboarded_at, "
        + "publication_status, ceased_reason) VALUES ('2345-6789', 'Gone', 'FOLLOWED', 'MANUAL', now(), 'CEASED', 'STOPPED') "
        + "RETURNING id", Long.class);
    queue.enqueue(handler.type(), LayerHarvestHandler.firstPayload("blr", null, List.of(other, sourceId), from(), null,
        LayerMode.LIVE), TaskPriority.LIVE, "several");
    assertThat(drain()).isEqualTo(2);
    assertThat(fake.positions).hasSize(2); // the job ran for the journal that has not ceased
    assertThat(fake.jobSourceIds).containsOnly(List.of(sourceId));
  }

  @Test
  void layerHarvestHandlerEndsDoneForAMergedJournal() throws Exception {
    long gone = org.catalogueoflife.garrulus.indexer.source.MergedSourceFixture.mergedInto(jdbc, sourceId);
    queue.enqueue(handler.type(), LayerHarvestHandler.firstPayload("s" + gone, null, List.of(gone), from(), null,
        LayerMode.BACKFILL), TaskPriority.BACKFILL, "merged-only");
    assertThat(drain()).isEqualTo(1);
    assertThat(fake.positions).isEmpty();
    assertThat(count("SELECT count(*) FROM harvest_run")).isZero();
    assertThat(count("SELECT count(*) FROM task WHERE state = 'DEAD'")).isZero();
    assertThat(count("SELECT count(*) FROM task WHERE type = 'HARVEST_OAI' AND state = 'QUEUED'")).isZero();
  }

  @Test
  void layerHarvestHandlerDropsAMergedJournalAndRunsTheRoute() throws Exception {
    long gone = org.catalogueoflife.garrulus.indexer.source.MergedSourceFixture.mergedInto(jdbc, sourceId);
    queue.enqueue(handler.type(), LayerHarvestHandler.firstPayload("r" + routeId, routeId, List.of(gone), from(), null,
        LayerMode.LIVE), TaskPriority.LIVE, "merged-route");
    assertThat(drain()).isEqualTo(2); // the route's two pages
    assertThat(fake.positions).hasSize(2);
    assertThat(fake.jobSourceIds).containsOnly(List.of());
    assertThat(count("SELECT count(*) FROM harvest_run WHERE state = 'DONE'")).isEqualTo(1);
  }

  @Test
  void layerHarvestHandlerDropsAMergedJournalFromAJobOfSeveral() throws Exception {
    long gone = org.catalogueoflife.garrulus.indexer.source.MergedSourceFixture.mergedInto(jdbc, sourceId);
    queue.enqueue(handler.type(), LayerHarvestHandler.firstPayload("blr", null, List.of(gone, sourceId), from(), null,
        LayerMode.LIVE), TaskPriority.LIVE, "merged-several");
    assertThat(drain()).isEqualTo(2);
    assertThat(fake.jobSourceIds).containsOnly(List.of(sourceId));
  }

  @Test
  void layerHarvestHandlerEndsDoneForARouteTheMergeDropped() throws Exception {
    long gone = org.catalogueoflife.garrulus.indexer.source.MergedSourceFixture.mergedInto(jdbc, sourceId);
    jdbc.update("DELETE FROM source_route WHERE id = ?", routeId); // a duplicate route of the survivor is not moved
    queue.enqueue(handler.type(), LayerHarvestHandler.firstPayload("r" + routeId, routeId, List.of(gone), from(), null,
        LayerMode.LIVE), TaskPriority.LIVE, "merged-route-gone");
    assertThat(drain()).isEqualTo(1);
    assertThat(fake.positions).isEmpty();
    assertThat(count("SELECT count(*) FROM harvest_run")).isZero();
    assertThat(count("SELECT count(*) FROM task WHERE state = 'DEAD'")).isZero();
  }

  /** A continuation page (its payload carries the run) of a job whose journal, route or status changed closes the run. */
  private long continuation(@Nullable Long route, List<Long> ids) {
    long runId = runs.start("OAI", from(), LocalDate.now(ZoneOffset.UTC));
    LayerJob job = new LayerJob(Layer.OAI, route == null ? "s" + ids.getFirst() : "r" + route, route, ids, from(), null,
        LayerMode.LIVE, runId);
    queue.enqueue(handler.type(), LayerHarvestHandler.payload(job, "page-2"), TaskPriority.LIVE, "cont-" + runId);
    return runId;
  }

  private String runState(long runId) {
    return jdbc.queryForObject("SELECT state FROM harvest_run WHERE id = ?", String.class, runId);
  }

  @Test
  void aContinuationOfAMergedJournalClosesItsRun() throws Exception {
    long gone = org.catalogueoflife.garrulus.indexer.source.MergedSourceFixture.mergedInto(jdbc, sourceId);
    long run = continuation(null, List.of(gone));
    assertThat(drain()).isEqualTo(1);
    assertThat(fake.positions).isEmpty();
    assertThat(runState(run)).isEqualTo("DONE");
  }

  @Test
  void aContinuationOfARouteTheMergeDroppedClosesItsRun() throws Exception {
    long run = continuation(routeId, List.of(sourceId));
    jdbc.update("DELETE FROM source_route WHERE id = ?", routeId);
    assertThat(drain()).isEqualTo(1);
    assertThat(fake.positions).isEmpty();
    assertThat(runState(run)).isEqualTo("DONE");
  }

  @Test
  void aContinuationOfACeasedJournalClosesItsRun() throws Exception {
    long run = continuation(routeId, List.of(sourceId));
    jdbc.update("UPDATE source SET publication_status = 'CEASED', ceased_reason = 'STOPPED' WHERE id = ?", sourceId);
    assertThat(drain()).isEqualTo(1);
    assertThat(fake.positions).isEmpty();
    assertThat(runState(run)).isEqualTo("DONE");
  }
}

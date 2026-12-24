package org.catalogueoflife.garrulus.indexer.search;

import static java.util.concurrent.TimeUnit.SECONDS;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import co.elastic.clients.elasticsearch.ElasticsearchClient;
import co.elastic.clients.elasticsearch.core.search.Hit;
import co.elastic.clients.json.JsonData;
import java.io.IOException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Semaphore;
import java.util.function.Predicate;
import org.catalogueoflife.garrulus.finder.api.FinderJson;
import org.catalogueoflife.garrulus.indexer.AbstractPostgresIT;
import org.catalogueoflife.garrulus.indexer.task.ClearTasksAtStartup;
import org.catalogueoflife.garrulus.indexer.task.TaskHandler;
import org.catalogueoflife.garrulus.search.SearchProperties;
import org.catalogueoflife.garrulus.search.SearchSchema;
import org.catalogueoflife.garrulus.search.admin.NodeDisk;
import org.catalogueoflife.garrulus.search.admin.SearchIndices;
import org.catalogueoflife.garrulus.search.test.EsTestContainer;
import org.catalogueoflife.garrulus.search.test.SearchFixtures;
import org.catalogueoflife.garrulus.store.search.SearchDocMapper;
import org.catalogueoflife.garrulus.store.search.SearchFailureRow;
import org.catalogueoflife.garrulus.store.search.SearchIndexRow;
import org.catalogueoflife.garrulus.store.search.SearchStateMapper;
import org.catalogueoflife.garrulus.store.task.Task;
import org.catalogueoflife.garrulus.store.task.TaskPriority;
import org.catalogueoflife.garrulus.store.task.TaskQueue;
import org.catalogueoflife.garrulus.store.task.TaskState;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.TestPropertySource;
import tools.jackson.databind.JsonNode;

/**
 * {@code SEARCH_REBUILD} with running workers, a real Elasticsearch (one node, so an index with a replica is yellow)
 * and Postgres. The context's bootstrap queues a build at start (no index of this prefix exists then); every test first
 * waits until no build task is left and then starts from no index and no row of this prefix.
 *
 * <p>Two seams, both test beans: {@link Gate} wraps the handler the dispatcher runs and holds a chosen continuation
 * before it starts, so a test can act between two steps of a build; {@link TestIndices} gives the disk check the
 * figures a test wants (a roomy node unless a test makes it full) instead of the test machine's.
 */
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@Import({ClearTasksAtStartup.class, SearchRebuildIT.TestBeans.class})
@TestPropertySource(properties = {"garrulus.search.sync-enabled=true", "garrulus.search.sync-interval=1h",
    "garrulus.search.shards=2", "garrulus.indexer.workers=2", "garrulus.search.sync-batch=2"})
class SearchRebuildIT extends AbstractPostgresIT {

  static final String PREFIX = "garrulus-test-" + UUID.randomUUID().toString().substring(0, 8);
  static final String TYPE = "SEARCH_REBUILD";

  @DynamicPropertySource
  static void search(DynamicPropertyRegistry registry) {
    registry.add("garrulus.search.es-urls", EsTestContainer::url);
    registry.add("garrulus.search.index", () -> PREFIX);
  }

  /** Holds the first task whose payload matches until {@link #release}; tasks that come later and match wait too. */
  static final class Gate {
    private volatile Predicate<JsonNode> hold;
    private volatile CountDownLatch open = new CountDownLatch(0);
    private final Semaphore reached = new Semaphore(0);

    void arm(Predicate<JsonNode> which) {
      reached.drainPermits();
      open = new CountDownLatch(1);
      hold = which;
    }

    void release() {
      hold = null;
      open.countDown();
    }

    /** Waits until a held task waits at the gate. */
    void awaitReached() throws InterruptedException {
      assertThat(reached.tryAcquire(60, SECONDS)).as("a task reached the gate").isTrue();
    }

    void pass(Task task) throws Exception {
      Predicate<JsonNode> which = hold;
      if (which != null && which.test(FinderJson.mapper().readTree(task.payload()))) {
        reached.release();
        assertThat(open.await(120, SECONDS)).as("the gate opened").isTrue();
      }
    }
  }

  static final Gate GATE = new Gate();

  /** The dispatcher's view of the handler: the gate first. */
  record GatedHandler(TaskHandler delegate) implements TaskHandler {
    @Override
    public String type() {
      return delegate.type();
    }

    @Override
    public boolean enabled() {
      return delegate.enabled();
    }

    @Override
    public void handle(Task task) throws Exception {
      GATE.pass(task);
      delegate.handle(task);
    }
  }

  /**
   * Disk figures for the build's check: the real ones unless a test sets its own. Also three hooks: every drop of an
   * index to 0 replicas notes whether a BUILDING row of the prefix existed then; {@link #failCreate} makes creating an
   * index fail; {@link #goneAtListing} deletes an index for real at the n-th listing after it was set.
   */
  static final class TestIndices extends SearchIndices {
    volatile List<NodeDisk> disks;
    volatile String watermark;
    volatile SearchStateMapper state;
    volatile String prefix;
    final List<Boolean> dropsWithABuildingRow = new java.util.concurrent.CopyOnWriteArrayList<>();
    volatile boolean failCreate;
    private volatile String goneIndex;
    private final java.util.concurrent.atomic.AtomicInteger goneCountdown = new java.util.concurrent.atomic.AtomicInteger();
    private final ElasticsearchClient raw;

    TestIndices(ElasticsearchClient client, String prefix) {
      super(client, prefix);
      this.raw = client;
      this.prefix = prefix;
    }

    void reset() {
      dropsWithABuildingRow.clear();
      failCreate = false;
      goneIndex = null;
    }

    /** The index is deleted at the {@code n}-th listing from now, before that listing reads. */
    void goneAtListing(String index, int n) {
      goneCountdown.set(n);
      goneIndex = index;
    }

    @Override
    public List<String> list() {
      String gone = goneIndex;
      if (gone != null && goneCountdown.decrementAndGet() == 0) {
        goneIndex = null;
        try {
          raw.indices().delete(d -> d.index(gone).ignoreUnavailable(true));
        } catch (IOException e) {
          throw new java.io.UncheckedIOException(e);
        }
      }
      return super.list();
    }

    @Override
    public void setReplicas(String name, int replicas) {
      if (replicas == 0 && state != null) {
        dropsWithABuildingRow.add(state.byState("BUILDING").stream().anyMatch(r -> r.name().startsWith(prefix + "-")));
      }
      super.setReplicas(name, replicas);
    }

    @Override
    public void create(String name, int shards, Map<String, Object> settingsOverride) {
      if (failCreate) throw new IllegalStateException("creating " + name + " failed (test)");
      super.create(name, shards, settingsOverride);
    }

    void roomy() {
      long tb = 1024L * 1024 * 1024 * 1024;
      disks = List.of(new NodeDisk("test-node", tb, 0, tb, 1));
      watermark = "85%";
    }

    void full() {
      long gb = 1024L * 1024 * 1024;
      disks = List.of(new NodeDisk("test-node", 100 * gb, 99 * gb, gb, 1));
      watermark = "85%";
    }

    @Override
    public List<NodeDisk> nodeDisks() {
      List<NodeDisk> d = disks;
      return d != null ? d : super.nodeDisks();
    }

    @Override
    public String lowWatermark() {
      String w = watermark;
      return w != null ? w : super.lowWatermark();
    }
  }

  @TestConfiguration
  static class TestBeans {
    @Bean
    static BeanPostProcessor gateSearchRebuild() {
      return new BeanPostProcessor() {
        @Override
        public Object postProcessAfterInitialization(Object bean, String name) {
          return bean instanceof SearchRebuildHandler h ? new GatedHandler(h) : bean;
        }
      };
    }

    @Bean
    @Primary
    TestIndices testIndices(@Qualifier("bulkClient") ElasticsearchClient client, SearchProperties props) {
      return new TestIndices(client, props.index());
    }
  }

  @Autowired ApplicationContext ctx;
  @Autowired JdbcTemplate jdbc;
  @Autowired SearchStateMapper state;
  @Autowired SearchDocMapper docs;
  @Autowired TaskQueue queue;
  @Autowired SearchBootstrap bootstrap;
  @Autowired TestIndices indices;
  @Autowired SearchBuildLock buildLock;
  @Autowired @Qualifier("bulkClient") ElasticsearchClient client;

  private final String alias = SearchSchema.alias(PREFIX);
  private final List<Long> works = new ArrayList<>();
  private final List<String> otherIndices = new ArrayList<>();

  @BeforeEach
  void reset() {
    GATE.release();
    awaitIdle();
    clearState();
    indices.roomy();
    indices.reset();
    indices.state = state;
  }

  @AfterEach
  void cleanUp() throws IOException {
    indices.reset();
    GATE.release();
    awaitIdle();
    clearState();
    for (Long w : works) {
      jdbc.update("DELETE FROM work WHERE id = ?", w);
    }
    works.clear();
    for (String name : otherIndices) {
      client.indices().delete(d -> d.index(name).ignoreUnavailable(true));
    }
    otherIndices.clear();
  }

  private void clearState() {
    SearchFixtures.reset(ctx);
    jdbc.update("DELETE FROM search_failure WHERE index_name LIKE ?", PREFIX + "-%");
    jdbc.update("DELETE FROM search_index WHERE name LIKE ?", PREFIX + "-%");
    jdbc.update("DELETE FROM task WHERE type = ?", TYPE);
    jdbc.update("DELETE FROM search_reader");
    jdbc.update("DELETE FROM admin_notice WHERE kind = 'SEARCH_DISK_LOW'");
  }

  /** Until no build task is queued or running (a held gate never gets there). */
  private void awaitIdle() {
    await().atMost(120, SECONDS).pollInterval(java.time.Duration.ofMillis(200)).until(() -> jdbc.queryForObject(
        "SELECT count(*) FROM task WHERE type = ? AND state IN ('QUEUED', 'RUNNING')", Integer.class, TYPE) == 0);
  }

  /** Waits until the build tasks are done and none of them died. */
  private void awaitBuilt() {
    awaitIdle();
    List<String> dead = jdbc.queryForList("SELECT coalesce(last_error, '') FROM task WHERE type = ? AND state = 'DEAD'",
        String.class, TYPE);
    assertThat(dead).as("dead build tasks").isEmpty();
  }

  private long work(String title, String workState) {
    long id = jdbc.queryForObject("INSERT INTO work (doi, title, state, origin, publication_date, year, "
        + "first_seen_at) VALUES (?, ?, ?, 'LIVE', '2031-03-04', 2031, '2026-12-01 10:00:00+00') RETURNING id",
        Long.class, "10.9/rebuild" + UUID.randomUUID(), title, workState);
    works.add(id);
    return id;
  }

  private long listed(String title) {
    return work(title, "INDEXED");
  }

  private void rebuild(String payload, String key) {
    queue.enqueue(TYPE, payload, TaskPriority.LIVE, key);
  }

  private Task task(String payload) {
    Instant now = Instant.now();
    return new Task(0, TYPE, payload, TaskPriority.LIVE, TaskState.RUNNING, 1, now, "test", now, null, null, now);
  }

  private TaskHandler handler() {
    return ctx.getBean("searchRebuildHandler", TaskHandler.class);
  }

  /** A handler like the app's, with this queue. */
  private SearchRebuildHandler handlerWith(TaskQueue q) {
    return new SearchRebuildHandler(state, docs, ctx.getBean(org.catalogueoflife.garrulus.search.doc.WorkDocLoader.class),
        ctx.getBean(org.catalogueoflife.garrulus.search.doc.WorkDocWriter.class), client, indices,
        ctx.getBean(SearchProperties.class), ctx.getBean(SearchSync.class), ctx.getBean(SearchWriteLock.class),
        buildLock, q, ctx.getBean(org.catalogueoflife.garrulus.store.notice.AdminNoticeMapper.class),
        ctx.getBean(org.springframework.transaction.support.TransactionTemplate.class), java.time.Clock.systemUTC());
  }

  /** A BUILDING row of this version for an index that exists, with a task key no task holds. */
  private String fakeBuild(String stamp) throws IOException {
    String name = PREFIX + "-v" + SearchSchema.VERSION + "-" + stamp;
    SearchFixtures.createIndex(client, name, null);
    state.insertIndex(name, SearchSchema.VERSION, state.safePosition(), "search-build:" + name + ":0");
    return name;
  }

  /** Every listed work id in Postgres. */
  private Set<Long> listedIds() {
    Set<Long> ids = new HashSet<>();
    long after = 0;
    while (true) {
      List<Long> page = docs.listedIdsAfter(after, 1000);
      if (page.isEmpty()) return ids;
      ids.addAll(page);
      after = page.getLast();
    }
  }

  /** The document ids of an index or alias. */
  private Set<Long> indexedIds(String target) throws IOException {
    client.indices().refresh(r -> r.index(target));
    Set<Long> ids = new HashSet<>();
    for (Hit<JsonData> hit : client.search(s -> s.index(target).size(10000).source(src -> src.fetch(false)),
        JsonData.class).hits().hits()) {
      ids.add(Long.valueOf(hit.id()));
    }
    return ids;
  }

  private long found(String target, String word) throws IOException {
    client.indices().refresh(r -> r.index(target));
    return client.count(c -> c.index(target).query(q -> q.match(m -> m.field("text").query(word)))).count();
  }

  private boolean exists(String index) throws IOException {
    return client.indices().exists(e -> e.index(index)).value();
  }

  private String replicas(String index) throws IOException {
    return client.indices().getSettings(s -> s.index(index)).get(index).settings().index().numberOfReplicas();
  }

  private String refresh(String index) throws IOException {
    return client.indices().getSettings(s -> s.index(index)).get(index).settings().index().refreshInterval().time();
  }

  private String aliasTarget(String name) throws IOException {
    if (!client.indices().existsAlias(a -> a.name(name)).value()) return null;
    Map<String, ?> targets = client.indices().getAlias(g -> g.name(name)).aliases();
    assertThat(targets).hasSize(1);
    return targets.keySet().iterator().next();
  }

  private SearchIndexRow liveRow() {
    List<SearchIndexRow> live = state.byState("LIVE").stream()
        .filter(r -> r.name().startsWith(PREFIX + "-") && r.schemaVersion() == SearchSchema.VERSION).toList();
    assertThat(live).hasSize(1);
    return live.getFirst();
  }

  private List<SearchIndexRow> rows() {
    return state.byState("BUILDING").stream().filter(r -> r.name().startsWith(PREFIX + "-")).toList();
  }

  private static boolean after(SearchIndexRow r) {
    return r.cursor().xid() > r.start().xid()
        || (r.cursor().xid() == r.start().xid() && r.cursor().seq() >= r.start().seq());
  }

  /** A live index of this version as an earlier build leaves it: alias, LIVE row, one replica, refresh 1 s. */
  private String liveIndexOf(int version, String stamp) throws IOException {
    String name = PREFIX + "-v" + version + "-" + stamp;
    SearchFixtures.createIndex(client, name, PREFIX + "-v" + version);
    client.indices().putSettings(s -> s.index(name).settings(i -> i.numberOfReplicas("1")));
    state.insertIndex(name, version, state.safePosition(), null);
    state.setState(name, "LIVE", null);
    return name;
  }

  @Test
  void bootstrapBuildsAndSwaps() throws IOException {
    listed("Bootword one");
    listed("Bootword two");
    work("Bootword unlisted", "DISCOVERED");
    assertThat(aliasTarget(alias)).isNull();

    bootstrap.onReady();
    assertThat(jdbc.queryForObject("SELECT count(*) FROM task WHERE dedup_key = ?", Integer.class,
        "search-rebuild:v" + SearchSchema.VERSION)).isEqualTo(1);
    awaitBuilt();

    SearchIndexRow live = liveRow();
    assertThat(aliasTarget(alias)).isEqualTo(live.name());
    assertThat(live.swappedAt()).isNotNull();
    assertThat(after(live)).as("cursor at or after the start").isTrue();
    assertThat(rows()).isEmpty();
    assertThat(indexedIds(alias)).isEqualTo(listedIds());
    assertThat(found(alias, "bootword")).isEqualTo(2);
    assertThat(replicas(live.name())).isEqualTo("1");
    assertThat(refresh(live.name())).isEqualTo("1s");
    assertThat(client.indices().getSettings(s -> s.index(live.name())).get(live.name()).settings().index()
        .numberOfShards()).isEqualTo("2");

    // with the alias there, a start queues nothing
    jdbc.update("DELETE FROM task WHERE type = ?", TYPE);
    bootstrap.onReady();
    assertThat(jdbc.queryForObject("SELECT count(*) FROM task WHERE type = ?", Integer.class, TYPE)).isZero();
  }

  @Test
  void bootstrapQueuesWhenTheAliasIsGone() throws IOException {
    rebuild("{}", "search-rebuild:first");
    awaitBuilt();
    String live = liveRow().name();
    client.indices().deleteAlias(d -> d.index(live).name(alias));
    jdbc.update("DELETE FROM task WHERE type = ?", TYPE);

    bootstrap.onReady();
    awaitBuilt();
    assertThat(jdbc.queryForObject("SELECT count(*) FROM task WHERE dedup_key = ?", Integer.class,
        "search-rebuild:v" + SearchSchema.VERSION)).isEqualTo(1);
    assertThat(aliasTarget(alias)).isEqualTo(liveRow().name()).isNotEqualTo(live);
  }

  /**
   * After a dump and restore the cluster counts its transactions from the start again: the stored cursor is far ahead,
   * and the sync finds nothing to do for ever while every work changes.
   */
  @Test
  void bootstrapRebuildsAfterARestoreIntoANewCluster() throws IOException {
    listed("Restoreword one");
    rebuild("{}", "search-rebuild:first");
    awaitBuilt();
    String old = liveRow().name();
    jdbc.update("DELETE FROM task WHERE type = ?", TYPE);
    bootstrap.onReady();
    assertThat(jdbc.queryForObject("SELECT count(*) FROM task WHERE type = ?", Integer.class, TYPE)).isZero();

    long ahead = state.nextXid() + 1_000_000_000L;
    jdbc.update("UPDATE search_index SET cursor_xid = ? WHERE name = ?", ahead, old);
    String restoredBuild = fakeBuild("20310101-000000"); // one that ran when the dump was taken
    jdbc.update("UPDATE search_index SET cursor_xid = ? WHERE name = ?", ahead, restoredBuild);
    jdbc.update("INSERT INTO search_outbox (work_id, xid) VALUES (1, ?::text::xid8)", ahead + 5);
    long changed = listed("Restoreword two");
    ctx.getBean(SearchSync.class).tick();
    assertThat(indexedIds(alias)).as("the sync passes over the change").doesNotContain(changed);

    bootstrap.onReady();
    awaitBuilt();
    SearchIndexRow live = liveRow();
    assertThat(live.name()).isNotEqualTo(old).isNotEqualTo(restoredBuild);
    assertThat(aliasTarget(alias)).isEqualTo(live.name());
    assertThat(indexedIds(alias)).isEqualTo(listedIds()).contains(changed);
    assertThat(live.cursor().xid()).isLessThanOrEqualTo(state.nextXid());
    assertThat(state.byName(restoredBuild).state()).isEqualTo("FAILED");
    assertThat(jdbc.queryForObject("SELECT count(*) FROM search_outbox WHERE xid = ?::text::xid8", Integer.class,
        ahead + 5)).isZero();

    // and from here the sync carries on
    jdbc.update("UPDATE work SET title = 'Restoreword three' WHERE id = ?", changed);
    ctx.getBean(SearchSync.class).tick();
    assertThat(found(alias, "three")).isEqualTo(1);
    jdbc.update("DELETE FROM task WHERE type = ?", TYPE);
    bootstrap.onReady();
    assertThat(jdbc.queryForObject("SELECT count(*) FROM task WHERE type = ?", Integer.class, TYPE)).isZero();
  }

  @Test
  void worksChangedDuringTheBuildEndUpCurrent() throws Exception {
    long changed = listed("Alphaword");
    long listedLater = work("Deltaword", "DISCOVERED");
    long unlisted = listed("Betaword");
    listed("Zetaword");
    // hold the first step that starts after the batch holding the last of these works
    GATE.arm(p -> p.path("finish").asBoolean(false) || p.path("afterId").asLong(0) >= unlisted);
    rebuild("{\"batch\":2}", "search-rebuild:changes");
    GATE.awaitReached();

    String building = rows().getFirst().name();
    assertThat(indexedIds(building)).contains(changed, unlisted).doesNotContain(listedLater);
    jdbc.update("UPDATE work SET title = 'Gammaword' WHERE id = ?", changed);
    jdbc.update("UPDATE work SET state = 'DISCOVERED' WHERE id = ?", unlisted);
    jdbc.update("UPDATE work SET state = 'INDEXED' WHERE id = ?", listedLater);
    long added = listed("Nuword");
    GATE.release();
    awaitBuilt();

    assertThat(aliasTarget(alias)).isEqualTo(building);
    Set<Long> indexed = indexedIds(alias);
    assertThat(indexed).isEqualTo(listedIds());
    assertThat(indexed).contains(changed, listedLater, added).doesNotContain(unlisted);
    assertThat(found(alias, "gammaword")).isEqualTo(1);
    assertThat(found(alias, "alphaword")).isZero();
    assertThat(found(alias, "betaword")).isZero();
    assertThat(found(alias, "deltaword")).isEqualTo(1);
    assertThat(found(alias, "nuword")).isEqualTo(1);
  }

  @Test
  void rebuildWithinAVersionReplacesTheLiveIndex() throws Exception {
    listed("Rebuildword");
    rebuild("{}", "search-rebuild:first");
    awaitBuilt();
    String old = liveRow().name();
    assertThat(replicas(old)).isEqualTo("1");
    state.recordFailure(works.getFirst(), old, "refused by the old index");

    GATE.arm(p -> p.has("afterId"));
    rebuild("{}", "search-rebuild:second");
    GATE.awaitReached();
    // the build has started: the live index is down to one copy, the new one has none, the alias has not moved
    String building = rows().getFirst().name();
    assertThat(building).isNotEqualTo(old);
    assertThat(replicas(old)).isEqualTo("0");
    assertThat(replicas(building)).isEqualTo("0");
    assertThat(refresh(building)).isEqualTo("-1");
    assertThat(aliasTarget(alias)).isEqualTo(old);
    assertThat(liveRow().name()).isEqualTo(old);
    GATE.release();
    awaitBuilt();

    assertThat(aliasTarget(alias)).isEqualTo(building);
    assertThat(liveRow().name()).isEqualTo(building);
    assertThat(exists(old)).isFalse();
    assertThat(state.byName(old).state()).isEqualTo("RETIRED");
    assertThat(state.failures(1000)).noneMatch(f -> f.indexName().equals(old));
    assertThat(replicas(building)).isEqualTo("1");
    assertThat(refresh(building)).isEqualTo("1s");
    assertThat(indexedIds(alias)).isEqualTo(listedIds());
  }

  @Test
  void secondRebuildDuringABuildIsANoOp() throws Exception {
    listed("Onceword");
    GATE.arm(p -> p.has("afterId"));
    rebuild("{}", "search-rebuild:first");
    GATE.awaitReached();
    List<SearchIndexRow> before = rows();
    assertThat(before).hasSize(1);
    List<String> indicesBefore = indices.list();

    handler().handle(task("{}"));
    assertThat(rows()).isEqualTo(before);
    assertThat(indices.list()).isEqualTo(indicesBefore);
    assertThat(state.byName(before.getFirst().name()).state()).isEqualTo("BUILDING");

    GATE.release();
    awaitBuilt();
    assertThat(liveRow().name()).isEqualTo(before.getFirst().name());
  }

  @Test
  void deadBuildIsFailedAndCleanedUp() throws IOException {
    listed("Deadword");
    String dead = PREFIX + "-v" + SearchSchema.VERSION + "-20200101-000000";
    SearchFixtures.createIndex(client, dead, null);
    state.insertIndex(dead, SearchSchema.VERSION, state.safePosition(),
        "search-build:" + dead + ":0"); // no task holds that key
    state.recordFailure(works.getFirst(), dead, "refused by the dead build");
    String stray = PREFIX + "-v" + SearchSchema.VERSION + "-20190101-000000";
    SearchFixtures.createIndex(client, stray, null);
    String failed = PREFIX + "-v0-20180101-000000";
    SearchFixtures.createIndex(client, failed, null);
    state.insertIndex(failed, 0, state.safePosition(), null);
    state.setState(failed, "FAILED", "an old failure");
    // not ours: the prefix followed by something other than "-"
    String foreign = PREFIX + "x-v" + SearchSchema.VERSION + "-20200101-000000";
    otherIndices.add(foreign);
    SearchFixtures.createIndex(client, foreign, null);
    // not ours either: another installation whose prefix starts with ours and a "-"
    String nested = PREFIX + "-dev-v" + SearchSchema.VERSION + "-20200101-000000";
    otherIndices.add(nested);
    SearchFixtures.createIndex(client, nested, PREFIX + "-dev-v" + SearchSchema.VERSION);

    rebuild("{}", "search-rebuild:after-death");
    awaitBuilt();

    SearchIndexRow deadRow = state.byName(dead);
    assertThat(deadRow.state()).isEqualTo("FAILED");
    assertThat(deadRow.lastError()).isNotBlank();
    assertThat(exists(dead)).isFalse();
    assertThat(exists(stray)).isFalse();
    assertThat(exists(failed)).isFalse();
    assertThat(exists(foreign)).isTrue();
    assertThat(exists(nested)).isTrue();
    assertThat(state.failures(1000)).extracting(SearchFailureRow::indexName).doesNotContain(dead);
    String live = liveRow().name();
    assertThat(indices.list()).containsExactly(live);
    assertThat(aliasTarget(alias)).isEqualTo(live);
  }

  @Test
  void diskLowRefusesTheBuild() throws IOException {
    String live = liveIndexOf(SearchSchema.VERSION, "20200101-000000");
    indices.full();
    long id = queue.enqueue(TYPE, "{}", TaskPriority.LIVE, "search-rebuild:disk");

    await().atMost(60, SECONDS).until(() -> "DEAD".equals(
        jdbc.queryForObject("SELECT state FROM task WHERE id = ?", String.class, id)));
    Map<String, Object> t = jdbc.queryForMap("SELECT attempts, last_error FROM task WHERE id = ?", id);
    assertThat((Integer) t.get("attempts")).isEqualTo(1);
    assertThat((String) t.get("last_error")).contains("disk");
    String day = LocalDate.now(ZoneOffset.UTC).toString();
    assertThat(jdbc.queryForObject("SELECT count(*) FROM admin_notice WHERE kind = 'SEARCH_DISK_LOW' AND dedup_key = ?",
        Integer.class, "search-disk-low:" + day)).isEqualTo(1);
    // no index made, nothing changed on the live one
    assertThat(indices.list()).containsExactly(live);
    assertThat(rows()).isEmpty();
    assertThat(replicas(live)).isEqualTo("1");
    assertThat(liveRow().name()).isEqualTo(live);
  }

  @Test
  void noRebuildWithinAVersionWhileAnOlderVersionIsLive() throws IOException {
    listed("Threecopiesword");
    // between the two steps of a schema change: both versions live (one replica each here, so a change shows)
    String v0 = liveIndexOf(0, "20200101-000000");
    String v1 = liveIndexOf(SearchSchema.VERSION, "20210101-000000");
    String stray = PREFIX + "-v" + SearchSchema.VERSION + "-20190101-000000";
    SearchFixtures.createIndex(client, stray, null);
    List<String> before = indices.list();

    long id = queue.enqueue(TYPE, "{}", TaskPriority.LIVE, "search-rebuild:three");
    await().atMost(60, SECONDS).until(() -> "DEAD".equals(
        jdbc.queryForObject("SELECT state FROM task WHERE id = ?", String.class, id)));
    Map<String, Object> t = jdbc.queryForMap("SELECT attempts, last_error FROM task WHERE id = ?", id);
    assertThat((Integer) t.get("attempts")).isEqualTo(1);
    assertThat((String) t.get("last_error")).contains("retire schema version 0 first")
        .contains("web of version " + SearchSchema.VERSION);

    // refused before anything changed: no index made or deleted, no replica dropped, no build row, aliases kept
    assertThat(indices.list()).isEqualTo(before);
    assertThat(rows()).isEmpty();
    assertThat(replicas(v0)).isEqualTo("1");
    assertThat(replicas(v1)).isEqualTo("1");
    assertThat(aliasTarget(PREFIX + "-v0")).isEqualTo(v0);
    assertThat(aliasTarget(alias)).isEqualTo(v1);
    assertThat(liveRow().name()).isEqualTo(v1);
    assertThat(jdbc.queryForObject("SELECT count(*) FROM admin_notice WHERE kind = 'SEARCH_DISK_LOW'",
        Integer.class)).isZero();
  }

  @Test
  void newVersionBuildsBesideTheOldAlias() throws IOException {
    listed("Versionword");
    String v0 = liveIndexOf(0, "20200101-000000");

    rebuild("{}", "search-rebuild:v-next");
    awaitBuilt();

    String v1 = liveRow().name();
    assertThat(v1).isNotEqualTo(v0);
    assertThat(aliasTarget(alias)).isEqualTo(v1);
    // the old version stays for its web, down to one copy; the new one waits at one copy for the retirement
    assertThat(aliasTarget(PREFIX + "-v0")).isEqualTo(v0);
    assertThat(state.byName(v0).state()).isEqualTo("LIVE");
    assertThat(replicas(v0)).isEqualTo("0");
    assertThat(replicas(v1)).isEqualTo("0");
    assertThat(refresh(v1)).isEqualTo("1s");
  }

  @Test
  void startTakesItsRowBeforeItDropsAReplica() throws Exception {
    listed("Orderword");
    rebuild("{}", "search-rebuild:first");
    awaitBuilt();
    indices.dropsWithABuildingRow.clear();

    rebuild("{}", "search-rebuild:second");
    awaitBuilt();
    // the live index went to 0 replicas only once the new build's BUILDING row was there for afterSwap and the
    // retirement to see
    assertThat(indices.dropsWithABuildingRow).isNotEmpty().containsOnly(true);
  }

  @Test
  void aFailedCreateFailsTheRow() throws Exception {
    listed("Createword");
    indices.failCreate = true;
    org.assertj.core.api.Assertions.assertThatThrownBy(() -> handler().handle(task("{}")))
        .hasMessageContaining("failed (test)");
    List<SearchIndexRow> failed = state.byState("FAILED").stream().filter(r -> r.name().startsWith(PREFIX + "-"))
        .toList();
    assertThat(failed).hasSize(1);
    assertThat(failed.getFirst().lastError()).contains("failed (test)");
    assertThat(rows()).isEmpty();
    assertThat(indices.list()).isEmpty();

    // the next start goes ahead
    indices.failCreate = false;
    rebuild("{}", "search-rebuild:after-create");
    awaitBuilt();
    assertThat(indexedIds(alias)).isEqualTo(listedIds());
  }

  @Test
  void aBuildThatMovesOnWhileTheStartLooksIsLeftAlone() throws Exception {
    // the start reads the row with key K1; before it asks the queue, the build's batch queues K2, records it and ends
    String building = fakeBuild("20200101-000000");
    String k1 = "search-build:" + building + ":0";
    String k2 = "search-build:" + building + ":7";
    TaskQueue racing = new TaskQueue(ctx.getBean(org.catalogueoflife.garrulus.store.task.TaskMapper.class)) {
      @Override
      public Task live(String dedupKey) {
        if (dedupKey.equals(k1)) {
          jdbc.update("UPDATE search_index SET task_key = ?, built_until_id = 7 WHERE name = ?", k2, building);
          return null; // K1's task has ended
        }
        return super.live(dedupKey);
      }
    };
    List<String> before = indices.list();

    handlerWith(racing).handle(task("{}"));

    // the build is not failed, its index not deleted, no second build started
    assertThat(state.byName(building).state()).isEqualTo("BUILDING");
    assertThat(state.byName(building).taskKey()).isEqualTo(k2);
    assertThat(exists(building)).isTrue();
    assertThat(indices.list()).isEqualTo(before);
    assertThat(rows()).extracting(SearchIndexRow::name).containsExactly(building);
    assertThat(jdbc.queryForObject("SELECT count(*) FROM task WHERE type = ? AND state = 'QUEUED'", Integer.class,
        TYPE)).isZero();
  }

  @Test
  void afterTheSwapNoReplicaIsRaisedBesideABuildThatStarted() throws Exception {
    listed("Swapword");
    rebuild("{}", "search-rebuild:first");
    awaitBuilt();
    String old = liveRow().name();

    GATE.arm(p -> p.path("finish").asBoolean(false));
    rebuild("{}", "search-rebuild:second");
    GATE.awaitReached();
    String building = rows().getFirst().name();
    String next;
    try (SearchBuildLock.Hold hold = buildLock.hold()) {
      GATE.release();
      // the finish swaps and then waits for the lock before it checks for builds and raises the replica
      await().atMost(60, SECONDS).until(buildLock::hasQueuedThreads);
      assertThat(aliasTarget(alias)).isEqualTo(building);
      // a start got the lock first: its BUILDING row is there, the live index dropped
      next = fakeBuild("20990101-000000");
    }
    await().atMost(60, SECONDS).until(() -> !exists(old));
    awaitIdle();
    // two copies: the new live index alone and the build beside it
    assertThat(replicas(building)).isEqualTo("0");
    assertThat(state.byName(next).state()).isEqualTo("BUILDING");
  }

  @Test
  void theFinishStopsWhenItsIndexGoesDuringTheCatchUp() throws Exception {
    long a = listed("Catchword one");
    long b = listed("Catchword two");
    long c = listed("Catchword three");
    GATE.arm(p -> p.path("finish").asBoolean(false));
    rebuild("{}", "search-rebuild:catch-up");
    GATE.awaitReached();
    String building = rows().getFirst().name();
    // three outbox rows after the build's start: two catch-up batches of two (garrulus.search.sync-batch)
    for (long w : List.of(a, b, c)) jdbc.update("UPDATE work SET title = title || ' changed' WHERE id = ?", w);
    state.recordFailure(a, building, "refused by the build");
    indices.goneAtListing(building, 2); // gone before the second catch-up batch

    GATE.release();
    await().atMost(60, SECONDS).until(() -> jdbc.queryForObject(
        "SELECT count(*) FROM task WHERE type = ? AND state = 'DEAD' AND dedup_key = ?", Integer.class, TYPE,
        "search-build:" + building + ":finish") == 1);

    SearchIndexRow row = state.byName(building);
    assertThat(row.state()).isEqualTo("FAILED");
    assertThat(row.lastError()).contains("gone");
    // nothing wrote to it again: Elasticsearch would have made an index of that name without the mapping
    assertThat(exists(building)).isFalse();
    assertThat(aliasTarget(alias)).isNull();
    assertThat(state.failures(1000)).extracting(SearchFailureRow::indexName).doesNotContain(building);
  }

  @Test
  void aBatchWhoseIndexIsGoneFailsAndDropsItsFailures() throws Exception {
    long w = listed("Goneword");
    String name = PREFIX + "-v" + SearchSchema.VERSION + "-20200101-000000";
    state.insertIndex(name, SearchSchema.VERSION, state.safePosition(), "search-build:" + name + ":0");
    state.recordFailure(w, name, "refused by the build");

    handler().handle(task("{\"index\":\"" + name + "\",\"afterId\":0,\"batch\":10}"));

    assertThat(state.byName(name).state()).isEqualTo("FAILED");
    assertThat(state.byName(name).lastError()).contains("gone");
    assertThat(exists(name)).isFalse();
    assertThat(state.failures(1000)).extracting(SearchFailureRow::indexName).doesNotContain(name);
  }
}

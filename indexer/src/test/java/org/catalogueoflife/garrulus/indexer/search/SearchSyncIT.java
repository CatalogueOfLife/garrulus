package org.catalogueoflife.garrulus.indexer.search;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.stubFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathMatching;
import static org.assertj.core.api.Assertions.assertThat;

import co.elastic.clients.elasticsearch.ElasticsearchClient;
import co.elastic.clients.json.jackson.Jackson3JsonpMapper;
import co.elastic.clients.transport.rest5_client.Rest5ClientTransport;
import co.elastic.clients.transport.rest5_client.low_level.Rest5Client;
import com.github.tomakehurst.wiremock.junit5.WireMockRuntimeInfo;
import com.github.tomakehurst.wiremock.junit5.WireMockTest;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.URI;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.catalogueoflife.garrulus.indexer.AbstractPostgresIT;
import org.catalogueoflife.garrulus.indexer.service.Service;
import org.catalogueoflife.garrulus.indexer.service.ServiceListener;
import org.catalogueoflife.garrulus.indexer.service.ServiceRegister;
import org.catalogueoflife.garrulus.indexer.service.ServiceState;
import org.catalogueoflife.garrulus.search.SearchProperties;
import org.catalogueoflife.garrulus.search.SearchSchema;
import org.catalogueoflife.garrulus.search.doc.WorkDocLoader;
import org.catalogueoflife.garrulus.search.doc.WorkDocWriter;
import org.catalogueoflife.garrulus.search.test.EsTestContainer;
import org.catalogueoflife.garrulus.search.test.SearchFixtures;
import org.catalogueoflife.garrulus.store.search.OutboxPos;
import org.catalogueoflife.garrulus.store.search.SearchFailureRow;
import org.catalogueoflife.garrulus.store.search.SearchIndexRow;
import org.catalogueoflife.garrulus.store.search.SearchStateMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.ApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.TestPropertySource;

/**
 * The outbox reaches the live index: a real Elasticsearch and Postgres, the sync called directly. The scheduler of the
 * application context (interval 1h) ticks once at start, before any LIVE row exists, and never again. The bootstrap
 * of the context queues a {@code SEARCH_REBUILD} at start, which no worker takes here (workers 0); the clean-up
 * deletes it.
 */
@WireMockTest
@TestPropertySource(properties = {"garrulus.search.sync-enabled=true", "garrulus.search.sync-interval=1h",
    "garrulus.search.sync-batch=10"})
class SearchSyncIT extends AbstractPostgresIT {

  static final String PREFIX = "garrulus-test-" + java.util.UUID.randomUUID().toString().substring(0, 8);

  @DynamicPropertySource
  static void search(DynamicPropertyRegistry registry) {
    registry.add("garrulus.search.es-urls", EsTestContainer::url);
    registry.add("garrulus.search.index", () -> PREFIX);
  }

  @Autowired ApplicationContext ctx;
  @Autowired JdbcTemplate jdbc;
  @Autowired SearchSync sync;
  @Autowired SearchStateMapper state;
  @Autowired WorkDocLoader loader;
  @Autowired WorkDocWriter writer;
  @Autowired SearchProperties props;
  @Autowired SearchWriteLock lock;
  @Autowired ServiceRegister appRegister;
  @Autowired Clock clock;
  @Autowired @Qualifier("bulkClient") ElasticsearchClient client;

  private String alias;
  private String index;
  private final List<Long> works = new ArrayList<>();

  @BeforeEach
  void liveIndex() throws IOException {
    cleanUp();
    alias = SearchSchema.alias(PREFIX);
    index = SearchSchema.newIndexName(PREFIX, Instant.now());
    SearchFixtures.createIndex(client, index, alias);
    state.insertIndex(index, SearchSchema.VERSION, state.safePosition(), null);
    state.setState(index, "LIVE", null);
  }

  @AfterEach
  void cleanUp() {
    SearchFixtures.reset(ctx);
    jdbc.update("DELETE FROM search_index WHERE name LIKE ?", PREFIX + "-%");
    jdbc.update("DELETE FROM task WHERE type = 'SEARCH_REBUILD'");
    for (Long w : works) {
      jdbc.update("DELETE FROM search_failure WHERE work_id = ?", w);
      jdbc.update("DELETE FROM work_name WHERE work_id = ?", w);
      jdbc.update("DELETE FROM work WHERE id = ?", w);
    }
    works.clear();
  }

  private long work(String title) {
    long id = jdbc.queryForObject("INSERT INTO work (doi, title, state, origin, publication_date, year, "
        + "first_seen_at) VALUES (?, ?, 'INDEXED', 'LIVE', '2031-03-04', 2031, '2026-12-01 10:00:00+00') "
        + "RETURNING id", Long.class, "10.9/sync" + java.util.UUID.randomUUID(), title);
    works.add(id);
    return id;
  }

  private void name(long work) {
    long nameString = jdbc.queryForObject("INSERT INTO name_string (name, kind) VALUES (?, 'BINOMIAL') RETURNING id",
        Long.class, "Syncus " + java.util.UUID.randomUUID());
    jdbc.update("INSERT INTO work_name (work_id, name_string_id, mention_count, body_count, in_title, in_abstract, "
        + "in_heading, only_reference, act_types, best_snippet, placement_method, taxon_path, taxgroup, salience, "
        + "main_subject) VALUES (?, ?, 1, 1, true, false, false, false, '{}'::text[], 's', 'NONE', '{t1,t2}', "
        + "'Insecta', 0.5, true)", work, nameString);
  }

  private boolean indexed(long work) throws IOException {
    return client.exists(e -> e.index(alias).id(Long.toString(work))).value();
  }

  private long found(String word) throws IOException {
    client.indices().refresh(r -> r.index(alias));
    return client.count(c -> c.index(alias).query(q -> q.match(m -> m.field("text").query(word)))).count();
  }

  private OutboxPos lastOutbox() {
    return jdbc.queryForObject("SELECT xid::text::bigint, seq FROM search_outbox ORDER BY xid DESC, seq DESC LIMIT 1",
        (rs, i) -> new OutboxPos(rs.getLong(1), rs.getLong(2)));
  }

  private SearchIndexRow row() {
    return state.byName(index);
  }

  private int outboxAtOrBelow(OutboxPos p) {
    return jdbc.queryForObject("SELECT count(*) FROM search_outbox WHERE (xid, seq) <= (?::xid8, ?)", Integer.class,
        Long.toString(p.xid()), p.seq());
  }

  @Test
  void insertUpdateDeleteReachTheIndex() throws IOException {
    long w = work("Quasimodo beetles");
    OutboxPos last = lastOutbox();
    assertThat(sync.tick()).isEqualTo(1);
    assertThat(indexed(w)).isTrue();
    assertThat(found("quasimodo")).isEqualTo(1);
    assertThat(row().cursor()).isEqualTo(last);
    assertThat(row().syncedAt()).isNotNull();
    assertThat(outboxAtOrBelow(last)).isZero();
    // idle: nothing to do
    assertThat(sync.tick()).isZero();

    jdbc.update("UPDATE work SET title = 'Zanzibar beetles' WHERE id = ?", w);
    last = lastOutbox();
    assertThat(sync.tick()).isEqualTo(1);
    assertThat(found("zanzibar")).isEqualTo(1);
    assertThat(found("quasimodo")).isZero();
    assertThat(row().cursor()).isEqualTo(last);

    jdbc.update("UPDATE work SET state = 'DISCOVERED' WHERE id = ?", w); // unlisted
    last = lastOutbox();
    assertThat(sync.tick()).isEqualTo(1);
    assertThat(indexed(w)).isFalse();
    assertThat(row().cursor()).isEqualTo(last);
    assertThat(outboxAtOrBelow(last)).isZero();
    assertThat(lock.isHeldByCurrentThread()).isFalse();
    // the service register saw Elasticsearch answer
    ServiceState es = appRegister.state("ELASTICSEARCH");
    assertThat(es).isNotNull();
    assertThat(es.state()).isEqualTo("UP");
  }

  @Test
  void loopsWhileTheOutboxHoldsMoreThanOneBatch() throws IOException {
    assertThat(props.syncBatch()).isEqualTo(10);
    List<Long> ids = new ArrayList<>();
    for (int i = 0; i < 25; i++) ids.add(work("Batchwork " + i));
    OutboxPos last = lastOutbox();
    assertThat(sync.tick()).isEqualTo(25);
    assertThat(found("batchwork")).isEqualTo(25);
    assertThat(row().cursor()).isEqualTo(last);
    assertThat(outboxAtOrBelow(last)).isZero();
  }

  @Test
  void esDownLeavesTheCursor() {
    work("Unreached");
    SearchIndexRow before = row();
    ElasticsearchClient dead = new ElasticsearchClient(new Rest5ClientTransport(
        Rest5Client.builder(List.of(URI.create("http://127.0.0.1:9"))).build(), new Jackson3JsonpMapper()));
    URI base = URI.create("http://127.0.0.1:9");
    Service service = new Service("ELASTICSEARCH", "Elasticsearch", base, Set.of(Service.authority(base)),
        URI.create("http://127.0.0.1:9/_cluster/health"), Duration.ofSeconds(30), false);
    ServiceRegister register = new ServiceRegister(List.of(service), 1, true, clock, ServiceListener.NONE);
    SearchSync broken = new SearchSync(state, loader, writer, dead, props, new SearchWriteLock(), register, clock);

    assertThat(broken.tick()).isZero(); // nothing escapes
    assertThat(row().cursor()).isEqualTo(before.cursor());
    assertThat(row().lastError()).isNotBlank();
    assertThat(register.state("ELASTICSEARCH").state()).isEqualTo("DOWN");
    assertThat(jdbc.queryForObject("SELECT count(*) FROM search_outbox WHERE work_id = ?", Integer.class,
        works.getLast())).isEqualTo(1);
    // within the hold the register refuses the request: the same, and still nothing escapes
    assertThat(broken.tick()).isZero();
    assertThat(row().cursor()).isEqualTo(before.cursor());
    assertThat(row().lastError()).contains("down");

    // the next tick against the real index succeeds, clears the error and moves on
    assertThat(sync.tick()).isEqualTo(1);
    assertThat(row().lastError()).isNull();
    assertThat(row().cursor()).isNotEqualTo(before.cursor());
  }

  @Test
  void aRefusedPermitLoadsNothingFromPostgres() {
    work("Notloaded");
    AtomicInteger loads = new AtomicInteger();
    WorkDocLoader counting = new WorkDocLoader(ctx.getBean(org.catalogueoflife.garrulus.store.search.SearchDocMapper.class)) {
      @Override
      public java.util.Map<Long, org.catalogueoflife.garrulus.search.doc.WorkDoc> load(java.util.Collection<Long> ids) {
        loads.incrementAndGet();
        return super.load(ids);
      }
    };
    ElasticsearchClient dead = new ElasticsearchClient(new Rest5ClientTransport(
        Rest5Client.builder(List.of(URI.create("http://127.0.0.1:9"))).build(), new Jackson3JsonpMapper()));
    URI base = URI.create("http://127.0.0.1:9");
    Service service = new Service("ELASTICSEARCH", "Elasticsearch", base, Set.of(Service.authority(base)),
        URI.create("http://127.0.0.1:9/_cluster/health"), Duration.ofSeconds(30), false);
    ServiceRegister register = new ServiceRegister(List.of(service), 1, true, clock, ServiceListener.NONE);
    SearchSync broken = new SearchSync(state, counting, writer, dead, props, new SearchWriteLock(), register, clock);

    assertThat(broken.tick()).isZero();
    assertThat(register.state("ELASTICSEARCH").state()).isEqualTo("DOWN");
    assertThat(loads).hasValue(1);
    // held down: every tick is refused before it reads a document from Postgres
    assertThat(broken.tick()).isZero();
    assertThat(broken.tick()).isZero();
    assertThat(row().lastError()).contains("down");
    assertThat(loads).hasValue(1);
  }

  private static final String BULK_ERROR = "{\"error\":{\"root_cause\":[{\"type\":\"%1$s\",\"reason\":\"r\"}],"
      + "\"type\":\"%1$s\",\"reason\":\"r\"},\"status\":%2$d}";

  /**
   * Ticks once against a fake Elasticsearch that answers every bulk with the given status and body, with a register
   * that would hold the service down at the first failure; returns the state the register is left in, after checking
   * that the cursor stayed and the error was stored.
   */
  private String stateAfterBulkAnswer(WireMockRuntimeInfo w, int status, String body) {
    stubFor(post(urlPathMatching(".*_bulk")).willReturn(aResponse().withStatus(status)
        .withHeader("X-Elastic-Product", "Elasticsearch").withHeader("Content-Type", "application/json")
        .withBody(body)));
    work("Answered badly");
    SearchIndexRow before = row();
    ElasticsearchClient fake = new ElasticsearchClient(new Rest5ClientTransport(
        Rest5Client.builder(List.of(URI.create(w.getHttpBaseUrl()))).build(), new Jackson3JsonpMapper()));
    URI base = URI.create(w.getHttpBaseUrl());
    Service service = new Service("ELASTICSEARCH", "Elasticsearch", base, Set.of(Service.authority(base)),
        URI.create(w.getHttpBaseUrl() + "/_cluster/health"), Duration.ofSeconds(30), false);
    ServiceRegister register = new ServiceRegister(List.of(service), 1, true, clock, ServiceListener.NONE);
    SearchSync sync = new SearchSync(state, loader, writer, fake, props, new SearchWriteLock(), register, clock);
    assertThat(sync.tick()).isZero();
    assertThat(row().cursor()).isEqualTo(before.cursor());
    assertThat(row().lastError()).isNotBlank();
    return register.state("ELASTICSEARCH").state();
  }

  @Test
  void backPressureAndServerErrorsAreAnswersNotOutages(WireMockRuntimeInfo w) {
    assertThat(stateAfterBulkAnswer(w, 429, BULK_ERROR.formatted("es_rejected_execution_exception", 429)))
        .isEqualTo("UP");
    assertThat(stateAfterBulkAnswer(w, 500, BULK_ERROR.formatted("exception", 500))).isEqualTo("UP");
    // a bulk answered 200 whose item is refused with 429
    assertThat(stateAfterBulkAnswer(w, 200, "{\"took\":1,\"errors\":true,\"items\":[{\"index\":{\"_index\":\"x\","
        + "\"_id\":\"1\",\"status\":429,\"error\":{\"type\":\"es_rejected_execution_exception\",\"reason\":\"r\"}}}]}"))
        .isEqualTo("UP");
    // a request Elasticsearch refuses as a whole with a 4xx is rethrown, and is an answer too
    assertThat(stateAfterBulkAnswer(w, 400, BULK_ERROR.formatted("illegal_argument_exception", 400)))
        .isEqualTo("UP");
  }

  @Test
  void aGatewayOrUnavailableAnswerIsAnOutage(WireMockRuntimeInfo w) {
    assertThat(stateAfterBulkAnswer(w, 503, BULK_ERROR.formatted("unavailable_shards_exception", 503)))
        .isEqualTo("DOWN");
  }

  @Test
  void rejectedDocumentDoesNotStallTheSync() throws IOException {
    client.indices().putSettings(s -> s.index(index)
        .settings(i -> i.mapping(m -> m.nestedObjects(n -> n.limit(1L)))));
    long two = work("Twonames");
    name(two);
    name(two);
    long one = work("Onename");
    name(one);
    OutboxPos last = lastOutbox();

    assertThat(sync.tick()).isEqualTo(1); // only the second was written
    assertThat(row().cursor()).isEqualTo(last);
    assertThat(row().lastError()).isNull();
    assertThat(indexed(one)).isTrue();
    assertThat(indexed(two)).isFalse();
    List<SearchFailureRow> failures = state.failures(100).stream().filter(f -> f.workId() == two).toList();
    assertThat(failures).hasSize(1);
    assertThat(failures.getFirst().indexName()).isEqualTo(index);
    assertThat(failures.getFirst().error()).containsIgnoringCase("nested");
    assertThat(state.failures(100)).noneMatch(f -> f.workId() == one);

    // fixed: one name fewer, the work is written and its failure row goes
    jdbc.update("DELETE FROM work_name WHERE ctid = (SELECT ctid FROM work_name WHERE work_id = ? LIMIT 1)", two);
    assertThat(sync.tick()).isEqualTo(1);
    assertThat(indexed(two)).isTrue();
    assertThat(state.failures(100)).noneMatch(f -> f.workId() == two);
  }

  @Test
  void withoutALiveRowNothingTouchesElasticsearch() {
    jdbc.update("DELETE FROM search_index WHERE name = ?", index);
    work("Unlisted anywhere");
    ElasticsearchClient dead = new ElasticsearchClient(new Rest5ClientTransport(
        Rest5Client.builder(List.of(URI.create("http://127.0.0.1:9"))).build(), new Jackson3JsonpMapper()));
    SearchSync none = new SearchSync(state, loader, writer, dead, props, new SearchWriteLock(), ServiceRegister.NONE,
        clock);
    assertThat(none.tick()).isZero();
    assertThat(jdbc.queryForObject("SELECT count(*) FROM search_outbox WHERE work_id = ?", Integer.class,
        works.getLast())).isEqualTo(1); // not purged either
  }

  @Test
  void aBuildingIndexKeepsItsOutboxRows() throws IOException {
    String building = SearchSchema.newIndexName(PREFIX, Instant.now().plusSeconds(60));
    OutboxPos start = row().cursor();
    state.insertIndex(building, SearchSchema.VERSION, start, null);
    long w = work("Heldback");
    OutboxPos last = lastOutbox();
    assertThat(sync.tick()).isEqualTo(1);
    assertThat(row().cursor()).isEqualTo(last);
    // the building index has not read the row: it stays
    assertThat(outboxAtOrBelow(last)).isGreaterThanOrEqualTo(1);
    assertThat(jdbc.queryForObject("SELECT count(*) FROM search_outbox WHERE work_id = ?", Integer.class, w))
        .isEqualTo(1);
  }
  @Test
  void theTickReadsTheLiveIndexAgainBeforeEveryBatch() throws IOException {
    for (int i = 0; i < 25; i++) work("Swapwork " + i); // three batches of 10
    OutboxPos last = lastOutbox();
    String next = SearchSchema.newIndexName(PREFIX, Instant.now().plusSeconds(60));
    SearchFixtures.createIndex(client, next, null);
    AtomicInteger holds = new AtomicInteger();
    AtomicReference<OutboxPos> swappedAt = new AtomicReference<>();
    // the rebuild's swap, made while the lock is taken for the second time: between the first and the second batch
    SearchWriteLock swapping = new SearchWriteLock() {
      @Override
      public Hold hold() throws InterruptedException {
        Hold hold = super.hold();
        if (holds.incrementAndGet() == 2) {
          OutboxPos at = state.byName(index).cursor();
          swappedAt.set(at);
          state.insertIndex(next, SearchSchema.VERSION, at, null);
          state.setState(next, "LIVE", null);
          state.setState(index, "RETIRED", null);
          try {
            client.indices().updateAliases(u -> u
                .actions(a -> a.remove(r -> r.index(index).alias(alias)))
                .actions(a -> a.add(r -> r.index(next).alias(alias))));
          } catch (IOException e) {
            throw new UncheckedIOException(e);
          }
        }
        return hold;
      }
    };
    SearchSync swapped = new SearchSync(state, loader, writer, client, props, swapping, ServiceRegister.NONE, clock);

    assertThat(swapped.tick()).isEqualTo(25);
    // the lock is taken per batch (three) and for the purge, not once for the whole tick
    assertThat(holds.get()).isEqualTo(4);
    // the old index got the first batch only, the new one everything after it
    assertThat(state.byName(index).cursor()).isEqualTo(swappedAt.get());
    assertThat(state.byName(next).cursor()).isEqualTo(last);
    assertThat(found("swapwork")).isEqualTo(15);
    assertThat(swapping.isHeldByCurrentThread()).isFalse();
  }

  @Test
  void everyBuildingIndexKeepsItsOutboxRows() {
    OutboxPos start = row().cursor();
    String older = SearchSchema.newIndexName(PREFIX, Instant.now().plusSeconds(60));
    state.insertIndex(older, SearchSchema.VERSION, start, null);
    long first = work("Firstheld");
    String newer = SearchSchema.newIndexName(PREFIX, Instant.now().plusSeconds(120));
    state.insertIndex(newer, SearchSchema.VERSION, lastOutbox(), null);
    long second = work("Secondheld");

    assertThat(sync.tick()).isEqualTo(2);
    // the older build of this version has read neither row
    assertThat(outboxRows(first)).isEqualTo(1);
    assertThat(outboxRows(second)).isEqualTo(1);

    // a build of another version keeps its rows as well
    jdbc.update("DELETE FROM search_index WHERE name IN (?, ?)", older, newer);
    String otherVersion = PREFIX + "-v" + (SearchSchema.VERSION + 1) + "-20990101-000000";
    state.insertIndex(otherVersion, SearchSchema.VERSION + 1, start, null);
    assertThat(sync.tick()).isZero();
    assertThat(outboxRows(first)).isEqualTo(1);
    assertThat(outboxRows(second)).isEqualTo(1);

    // without any build, the rows the live index has passed go
    jdbc.update("DELETE FROM search_index WHERE name = ?", otherVersion);
    assertThat(sync.tick()).isZero();
    assertThat(outboxRows(first)).isZero();
    assertThat(outboxRows(second)).isZero();
  }

  @Test
  void aLiveIndexOfAnotherVersionKeepsItsOutboxRows() {
    // between the two steps of a schema change the older version's index is live and frozen: after a rollback to the
    // older indexer it resumes from its own cursor, so the rows after it must still be there
    String older = PREFIX + "-v" + (SearchSchema.VERSION - 1) + "-20200101-000000";
    state.insertIndex(older, SearchSchema.VERSION - 1, row().cursor(), null);
    state.setState(older, "LIVE", null);
    long w = work("Rollbackheld");
    assertThat(sync.tick()).isEqualTo(1);
    assertThat(outboxRows(w)).isEqualTo(1);
    assertThat(row().cursor()).isEqualTo(lastOutbox());

    // once it is retired, nothing holds the rows any more
    state.setState(older, "RETIRED", null);
    assertThat(sync.tick()).isZero();
    assertThat(outboxRows(w)).isZero();
  }

  private int outboxRows(long work) {
    return jdbc.queryForObject("SELECT count(*) FROM search_outbox WHERE work_id = ?", Integer.class, work);
  }

  @Test
  void aFailureRecordedForAnotherIndexStays() throws IOException {
    long w = work("Twoindexes");
    String building = SearchSchema.newIndexName(PREFIX, Instant.now().plusSeconds(60));
    state.recordFailure(w, building, "refused by the build");
    assertThat(sync.tick()).isEqualTo(1);
    assertThat(indexed(w)).isTrue();
    assertThat(state.failures(100)).filteredOn(f -> f.workId() == w).extracting(SearchFailureRow::indexName)
        .containsExactly(building);
  }
}

package org.catalogueoflife.garrulus.indexer.search;

import static org.assertj.core.api.Assertions.assertThat;

import co.elastic.clients.elasticsearch.ElasticsearchClient;
import java.io.IOException;
import java.util.UUID;
import org.catalogueoflife.garrulus.indexer.AbstractPostgresIT;
import org.catalogueoflife.garrulus.search.SearchSchema;
import org.catalogueoflife.garrulus.search.test.EsTestContainer;
import org.catalogueoflife.garrulus.search.test.SearchFixtures;
import org.catalogueoflife.garrulus.store.search.SearchStateMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.ApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.TestPropertySource;

/**
 * The index of an older schema version goes once the web of this version reads and no web of the old one has for ten
 * minutes. A real Elasticsearch and Postgres, {@link SearchRetirement#check} called directly (no workers; the bootstrap
 * of the context queues a build at start, which nothing takes here and the clean-up deletes).
 */
@TestPropertySource(properties = {"garrulus.search.sync-enabled=true", "garrulus.search.sync-interval=1h"})
class SearchRetirementIT extends AbstractPostgresIT {

  static final String PREFIX = "garrulus-test-" + UUID.randomUUID().toString().substring(0, 8);
  static final int OLD = SearchSchema.VERSION - 1;
  static final int NEW = SearchSchema.VERSION;

  @DynamicPropertySource
  static void search(DynamicPropertyRegistry registry) {
    registry.add("garrulus.search.es-urls", EsTestContainer::url);
    registry.add("garrulus.search.index", () -> PREFIX);
  }

  @Autowired ApplicationContext ctx;
  @Autowired JdbcTemplate jdbc;
  @Autowired SearchStateMapper state;
  @Autowired SearchRetirement retirement;
  @Autowired SearchBuildLock buildLock;
  @Autowired @Qualifier("bulkClient") ElasticsearchClient client;

  private String oldIndex;
  private String newIndex;
  private String building;

  @BeforeEach
  void twoVersionsLive() throws IOException {
    cleanUp();
    oldIndex = live(OLD, "20200101-000000", "1");
    newIndex = live(NEW, "20210101-000000", "0");
    state.recordFailure(Long.MAX_VALUE - 1, oldIndex, "refused by the old index");
    // a build of the old version (an older indexer's): the retirement never touches it
    building = PREFIX + "-v" + OLD + "-20220101-000000";
    SearchFixtures.createIndex(client, building, null);
    state.insertIndex(building, OLD, state.safePosition(), null);
  }

  @AfterEach
  void cleanUp() {
    SearchFixtures.reset(ctx);
    jdbc.update("DELETE FROM search_failure WHERE index_name LIKE ?", PREFIX + "-%");
    jdbc.update("DELETE FROM search_index WHERE name LIKE ?", PREFIX + "-%");
    jdbc.update("DELETE FROM search_reader");
    jdbc.update("DELETE FROM task WHERE type = 'SEARCH_REBUILD'");
  }

  private String live(int version, String stamp, String replicas) throws IOException {
    String name = PREFIX + "-v" + version + "-" + stamp;
    SearchFixtures.createIndex(client, name, PREFIX + "-v" + version);
    client.indices().putSettings(s -> s.index(name).settings(i -> i.numberOfReplicas(replicas)));
    state.insertIndex(name, version, state.safePosition(), null);
    state.setState(name, "LIVE", null);
    return name;
  }

  private void seen(int version, int minutesAgo) {
    jdbc.update("INSERT INTO search_reader (version, seen_at) VALUES (?, now() - make_interval(mins => ?)) "
        + "ON CONFLICT (version) DO UPDATE SET seen_at = excluded.seen_at", version, minutesAgo);
  }

  private boolean exists(String index) throws IOException {
    return client.indices().exists(e -> e.index(index)).value();
  }

  private String replicas(String index) throws IOException {
    return client.indices().getSettings(s -> s.index(index)).get(index).settings().index().numberOfReplicas();
  }

  private void nothingChanged() throws IOException {
    assertThat(exists(oldIndex)).isTrue();
    assertThat(state.byName(oldIndex).state()).isEqualTo("LIVE");
    assertThat(replicas(newIndex)).isEqualTo("0");
    assertThat(state.failures(1000)).anyMatch(f -> f.indexName().equals(oldIndex));
    assertThat(exists(building)).isTrue();
    assertThat(state.byName(building).state()).isEqualTo("BUILDING");
  }

  @Test
  void theOldVersionGoesWhenOnlyTheNewWebReads() throws IOException {
    seen(NEW, 0);
    seen(OLD, 11);
    retirement.check();

    assertThat(exists(oldIndex)).isFalse();
    assertThat(state.byName(oldIndex).state()).isEqualTo("RETIRED");
    assertThat(state.failures(1000)).noneMatch(f -> f.indexName().equals(oldIndex));
    assertThat(replicas(newIndex)).isEqualTo("1");
    assertThat(state.byName(newIndex).state()).isEqualTo("LIVE");
    // a build is never touched
    assertThat(exists(building)).isTrue();
    assertThat(state.byName(building).state()).isEqualTo("BUILDING");

    // again: nothing more to do
    retirement.check();
    assertThat(state.byName(newIndex).state()).isEqualTo("LIVE");
    assertThat(replicas(newIndex)).isEqualTo("1");
  }

  @Test
  void anOldWebSeenRecentlyKeepsItsIndex() throws IOException {
    seen(NEW, 0);
    seen(OLD, 5);
    retirement.check();
    nothingChanged();
  }

  @Test
  void withoutAWebOfThisVersionNothingGoes() throws IOException {
    seen(OLD, 30);
    retirement.check();
    nothingChanged();
  }

  @Test
  void aWebOfThisVersionNotSeenForTenMinutesRetiresNothing() throws IOException {
    seen(NEW, 11);
    retirement.check();
    nothingChanged();
  }

  @Test
  void noReplicaIsRaisedBesideABuildThatStarted() throws Exception {
    seen(NEW, 0);
    seen(OLD, 11);
    java.util.concurrent.ExecutorService pool = java.util.concurrent.Executors.newSingleThreadExecutor();
    try {
      java.util.concurrent.Future<?> check;
      try (SearchBuildLock.Hold hold = buildLock.hold()) {
        check = pool.submit(retirement::check);
        // the retirement waits for the lock before it checks for builds and raises the replica
        org.awaitility.Awaitility.await().atMost(60, java.util.concurrent.TimeUnit.SECONDS)
            .until(buildLock::hasQueuedThreads);
        // a start got the lock first: its BUILDING row of this version is there
        String started = PREFIX + "-v" + NEW + "-20990101-000000";
        SearchFixtures.createIndex(client, started, null);
        state.insertIndex(started, NEW, state.safePosition(), "search-build:" + started + ":0");
      }
      check.get(60, java.util.concurrent.TimeUnit.SECONDS);
    } finally {
      pool.shutdownNow();
    }
    assertThat(state.byName(oldIndex).state()).isEqualTo("RETIRED");
    // two copies: the live index alone and the build beside it
    assertThat(replicas(newIndex)).isEqualTo("0");
  }
}

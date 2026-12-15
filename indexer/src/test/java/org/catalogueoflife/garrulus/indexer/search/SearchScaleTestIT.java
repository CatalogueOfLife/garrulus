package org.catalogueoflife.garrulus.indexer.search;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import co.elastic.clients.elasticsearch.ElasticsearchClient;
import java.io.IOException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.regex.Pattern;
import org.catalogueoflife.garrulus.indexer.AbstractPostgresIT;
import org.catalogueoflife.garrulus.indexer.task.NonRetryableTaskException;
import org.catalogueoflife.garrulus.indexer.task.ServiceOutageException;
import org.catalogueoflife.garrulus.indexer.task.TaskHandler;
import org.catalogueoflife.garrulus.search.SearchProperties;
import org.catalogueoflife.garrulus.search.SearchSchema;
import org.catalogueoflife.garrulus.search.SearchUnavailableException;
import org.catalogueoflife.garrulus.search.admin.NodeDisk;
import org.catalogueoflife.garrulus.search.admin.SearchIndices;
import org.catalogueoflife.garrulus.search.test.EsTestContainer;
import org.catalogueoflife.garrulus.search.test.SearchFixtures;
import org.catalogueoflife.garrulus.store.search.SearchStateMapper;
import org.catalogueoflife.garrulus.store.task.Task;
import org.catalogueoflife.garrulus.store.task.TaskPriority;
import org.catalogueoflife.garrulus.store.task.TaskState;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/**
 * {@code SEARCH_SCALE_TEST} against a real Elasticsearch and Postgres, the handler called directly (the sync is off, no
 * worker runs). {@link TestIndices} gives the disk check the figures a test wants and can make the index creation fail
 * like an unavailable cluster.
 */
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@Import(SearchScaleTestIT.TestBeans.class)
class SearchScaleTestIT extends AbstractPostgresIT {

  static final String PREFIX = "garrulus-test-" + UUID.randomUUID().toString().substring(0, 8);
  static final String SCALE_PREFIX = PREFIX + "-scale-";
  static final int FIXTURE_WORKS = 20;

  @DynamicPropertySource
  static void search(DynamicPropertyRegistry registry) {
    registry.add("garrulus.search.es-urls", EsTestContainer::url);
    registry.add("garrulus.search.index", () -> PREFIX);
  }

  /** Disk figures for the check: a roomy node unless a test makes it full; creation fails on request. */
  static final class TestIndices extends SearchIndices {
    volatile List<NodeDisk> disks;
    volatile boolean failCreate;

    TestIndices(ElasticsearchClient client, String prefix) {
      super(client, prefix);
    }

    void roomy() {
      long tb = 1024L * 1024 * 1024 * 1024;
      disks = List.of(new NodeDisk("test-node", tb, 0, tb, 1));
    }

    void full() {
      long gb = 1024L * 1024 * 1024;
      disks = List.of(new NodeDisk("test-node", 100 * gb, 99 * gb, gb, 1));
    }

    @Override
    public List<NodeDisk> nodeDisks() {
      List<NodeDisk> d = disks;
      return d != null ? d : super.nodeDisks();
    }

    @Override
    public String lowWatermark() {
      return "85%";
    }

    @Override
    public void create(String name, int shards, java.util.Map<String, Object> settingsOverride) {
      if (failCreate) throw new SearchUnavailableException("creating " + name + " failed: test");
      super.create(name, shards, settingsOverride);
    }
  }

  @TestConfiguration
  static class TestBeans {
    @Bean
    @Primary
    TestIndices testIndices(@Qualifier("bulkClient") ElasticsearchClient client, SearchProperties props) {
      return new TestIndices(client, props.index());
    }
  }

  @Autowired ApplicationContext ctx;
  @Autowired JdbcTemplate jdbc;
  @Autowired SearchStateMapper state;
  @Autowired TestIndices indices;
  @Autowired @Qualifier("bulkClient") ElasticsearchClient client;

  private final List<Long> works = new ArrayList<>();

  @BeforeEach
  void fixtures() {
    clean();
    indices.roomy();
    indices.failCreate = false;
    for (int i = 0; i < FIXTURE_WORKS; i++) {
      works.add(jdbc.queryForObject("INSERT INTO work (doi, title, state, origin, publication_date, year, "
          + "first_seen_at) VALUES (?, ?, 'INDEXED', 'LIVE', '2031-03-04', 2031, '2026-12-01 10:00:00+00') RETURNING id",
          Long.class, "10.9/scale" + UUID.randomUUID(), "Scaleword " + i));
    }
  }

  @AfterEach
  void clean() {
    SearchFixtures.reset(ctx);
    for (Long w : works) jdbc.update("DELETE FROM work WHERE id = ?", w);
    works.clear();
    jdbc.update("DELETE FROM search_index WHERE name LIKE ?", PREFIX + "-%");
    jdbc.update("DELETE FROM admin_notice WHERE kind IN ('SEARCH_SCALE_TEST', 'SEARCH_DISK_LOW')");
  }

  private TaskHandler handler() {
    return ctx.getBean("searchScaleTestHandler", TaskHandler.class);
  }

  private void run(String payload) throws Exception {
    Instant now = Instant.now();
    handler().handle(new Task(0, "SEARCH_SCALE_TEST", payload, TaskPriority.LIVE, TaskState.RUNNING, 1, now, "test",
        now, null, null, now));
  }

  private List<String> scaleIndices() throws IOException {
    return client.indices().get(g -> g.index(SCALE_PREFIX + "*").ignoreUnavailable(true).allowNoIndices(true))
        .indices().keySet().stream().sorted().toList();
  }

  private long listedWorks() {
    return jdbc.queryForObject("SELECT count(*) FROM work WHERE state IN ('INDEXED', 'NOTIFIED')", Long.class);
  }

  private int notices(String kind) {
    return jdbc.queryForObject("SELECT count(*) FROM admin_notice WHERE kind = ?", Integer.class, kind);
  }

  @Test
  void writesTheNoticeAndDeletesTheScratchIndex() throws Exception {
    assertThat(listedWorks()).isGreaterThanOrEqualTo(FIXTURE_WORKS);
    run("{\"copies\":2,\"runs\":2}");

    assertThat(scaleIndices()).as("the scratch index is gone").isEmpty();
    var rows = jdbc.queryForList("SELECT dedup_key, subject, body FROM admin_notice WHERE kind = 'SEARCH_SCALE_TEST'");
    assertThat(rows).hasSize(1);
    String key = (String) rows.getFirst().get("dedup_key");
    assertThat(key).startsWith("search-scale-test:" + SCALE_PREFIX);
    String body = (String) rows.getFirst().get("body");
    assertThat(SearchScaleTestHandler.FILTER_NAMES).hasSize(9);
    for (String name : SearchScaleTestHandler.FILTER_NAMES) {
      assertThat(body).as(name).containsPattern(Pattern.compile("^" + Pattern.quote(name)
          + ": p50 \\d+\\.\\d ms, p95 \\d+\\.\\d ms, max \\d+\\.\\d ms$", Pattern.MULTILINE));
    }
    assertThat(body).contains("3 x " + listedWorks() + " works")
        .containsPattern("written at \\d+ works/s").containsPattern("primaries \\d+ bytes");
  }

  @Test
  void keepLeavesTheIndexWithEveryCopy() throws Exception {
    long listed = listedWorks();
    run("{\"copies\":2,\"runs\":1,\"keep\":true}");

    List<String> kept = scaleIndices();
    assertThat(kept).hasSize(1);
    assertThat(indices.count(kept.getFirst())).isEqualTo(3 * listed);
    assertThat(notices("SEARCH_SCALE_TEST")).isEqualTo(1);
    assertThat(client.indices().getSettings(s -> s.index(kept.getFirst())).get(kept.getFirst()).settings().index()
        .numberOfReplicas()).isEqualTo("0");
  }

  @Test
  void aTooFullDiskRefusesBeforeAnythingIsCreated() throws Exception {
    SearchFixtures.indexAll(ctx);
    indices.full();

    assertThatThrownBy(() -> run("{\"copies\":2,\"runs\":1}")).isInstanceOf(NonRetryableTaskException.class)
        .hasMessageContaining("disk");
    assertThat(scaleIndices()).isEmpty();
    assertThat(notices("SEARCH_DISK_LOW")).isEqualTo(1);
    assertThat(notices("SEARCH_SCALE_TEST")).isZero();
  }

  @Test
  void withoutALiveIndexTheDiskCheckIsSkipped() throws Exception {
    indices.full();
    run("{\"copies\":1,\"runs\":1}");
    assertThat(notices("SEARCH_SCALE_TEST")).isEqualTo(1);
    assertThat(notices("SEARCH_DISK_LOW")).isZero();
  }

  @Test
  void anUnavailableClusterDefersTheTask() {
    indices.failCreate = true;
    assertThatThrownBy(() -> run("{\"copies\":1,\"runs\":1}")).isInstanceOf(ServiceOutageException.class)
        .hasCauseInstanceOf(SearchUnavailableException.class);
    assertThat(notices("SEARCH_SCALE_TEST")).isZero();
  }

  @Test
  void aRunningBuildRefusesTheTest() throws Exception {
    state.insertIndex(PREFIX + "-v" + SearchSchema.VERSION + "-20990101-000000", SearchSchema.VERSION,
        state.safePosition(), "search-build:x:0");
    assertThatThrownBy(() -> run("{\"copies\":1,\"runs\":1}")).isInstanceOf(NonRetryableTaskException.class)
        .hasMessageContaining("build");
    assertThat(scaleIndices()).isEmpty();
  }

  @Test
  void badFiguresAreRefused() {
    assertThatThrownBy(() -> run("{\"copies\":-1}")).isInstanceOf(NonRetryableTaskException.class);
    assertThatThrownBy(() -> run("{\"runs\":0}")).isInstanceOf(NonRetryableTaskException.class);
  }

  @Test
  void runsOnlyWithTheSync() {
    // the sync is off in this context, so the dispatcher leaves the task queued
    assertThat(handler().enabled()).isFalse();
    assertThat(handler().type()).isEqualTo("SEARCH_SCALE_TEST");
  }
}

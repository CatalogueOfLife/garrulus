package org.catalogueoflife.garrulus.indexer.stats;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.AdditionalAnswers.delegatesTo;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.sql.Connection;
import java.sql.Statement;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import org.catalogueoflife.garrulus.finder.salience.SalienceProperties;
import org.catalogueoflife.garrulus.indexer.AbstractPostgresIT;
import org.catalogueoflife.garrulus.indexer.finder.Spool;
import org.catalogueoflife.garrulus.store.stats.StatsMapper;
import org.catalogueoflife.garrulus.store.task.Task;
import org.catalogueoflife.garrulus.store.task.TaskMapper;
import org.catalogueoflife.garrulus.store.task.TaskPriority;
import org.catalogueoflife.garrulus.store.task.TaskQueue;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;

class RebuildStatsIT extends AbstractPostgresIT {

  @Autowired StatsMapper stats;
  @Autowired JdbcTemplate jdbc;
  @Autowired RebuildStatsHandler handler;
  @Autowired StatsScheduler scheduler;
  @Autowired Clock clock;
  @Autowired TaskQueue queue;
  @Autowired TaskMapper tasks;
  @Autowired SalienceProperties props;
  @Autowired TransactionTemplate tx;

  private final int year = LocalDate.now(ZoneOffset.UTC).getYear();
  private long seq;

  @BeforeEach
  void clean() {
    jdbc.update("DELETE FROM taxon_stats");
    jdbc.update("DELETE FROM taxon_node");
    jdbc.update("DELETE FROM source_taxon_stats");
    jdbc.update("DELETE FROM taxon_language_stats");
    jdbc.update("DELETE FROM language_stats");
    jdbc.update("DELETE FROM name_ubiquity");
    jdbc.update("DELETE FROM work_name");
    jdbc.update("DELETE FROM work");
    jdbc.update("DELETE FROM name_match");
    jdbc.execute("TRUNCATE name_string CASCADE"); // also what other ITs left referring to it (shared database, run order differs by OS)
    jdbc.update("DELETE FROM task");
  }

  /** The tree test's release must not stay current for the ITs that share the database. */
  @org.junit.jupiter.api.AfterEach
  void dropTreeRelease() {
    jdbc.update("DELETE FROM name_match WHERE release_key = 999001");
    jdbc.update("DELETE FROM xr_release WHERE key = 999001");
  }

  private long work(int y, String state) {
    return jdbc.queryForObject("INSERT INTO work (doi, title, origin, state, year) VALUES ('10.9/' || ?, 't', 'LIVE', ?, ?) "
        + "RETURNING id", Long.class, "w" + (seq++), state, (short) y);
  }

  private long name(String n) {
    return jdbc.queryForObject("INSERT INTO name_string (name, kind) VALUES (?, 'SCIENTIFIC') ON CONFLICT (name) "
        + "DO UPDATE SET name = excluded.name RETURNING id", Long.class, n);
  }

  private void wn(long w, long n, boolean onlyRef, boolean main, String... path) {
    jdbc.update("INSERT INTO work_name (work_id, name_string_id, mention_count, body_count, in_title, in_abstract, "
        + "in_heading, only_reference, best_snippet, placement_method, taxon_path, salience, main_subject) "
        + "VALUES (?, ?, 1, 1, false, false, false, ?, 's', 'MATCH', ?::text[], 0.5, ?)",
        w, n, onlyRef, "{" + String.join(",", path) + "}", main);
  }

  @Test
  void ubiquityIsShareOfRecentIndexedWorks() {
    long ecoli = name("Escherichia coli");
    for (int i = 0; i < 10; i++) {
      long w = work(year, i % 2 == 0 ? "INDEXED" : "NOTIFIED");
      if (i < 4) wn(w, ecoli, false, false, "X");
    }
    work(year, "MATCHED"); // not indexed: not counted
    work(year - 10, "INDEXED"); // too old
    assertThat(stats.rebuildUbiquity(year - 4)).isEqualTo(1);
    Map<String, Object> r = jdbc.queryForMap("SELECT works, share FROM name_ubiquity WHERE name_string_id = ?", ecoli);
    assertThat(r.get("works")).isEqualTo(4);
    assertThat(((Number) r.get("share")).doubleValue()).isCloseTo(0.4, org.assertj.core.data.Offset.offset(1e-6));
  }

  @Test
  void noRecentWorksLeavesUbiquityEmpty() {
    long n = name("Old name");
    jdbc.update("INSERT INTO name_ubiquity (name_string_id, works, share) VALUES (?, 3, 0.3)", n);
    stats.rebuildUbiquity(year - 4);
    assertThat(jdbc.queryForObject("SELECT count(*) FROM name_ubiquity", Integer.class)).isZero();
  }

  @Test
  void staleUbiquityRowsGoAndFreshOnesStay() {
    long stale = name("Gone name");
    long kept = name("Kept name");
    jdbc.update("INSERT INTO name_ubiquity (name_string_id, works, share) VALUES (?, 3, 0.3), (?, 9, 0.9)", stale, kept);
    wn(work(year, "INDEXED"), kept, false, false, "X");
    stats.rebuildUbiquity(year - 4);
    assertThat(jdbc.queryForList("SELECT name_string_id FROM name_ubiquity", Long.class)).containsExactly(kept);
    assertThat(jdbc.queryForObject("SELECT works FROM name_ubiquity WHERE name_string_id = ?", Integer.class, kept))
        .isEqualTo(1);
  }

  @Test
  void referenceOnlyNamesDoNotCount() {
    long n = name("Apis mellifera");
    long a = work(year, "INDEXED");
    long b = work(year, "INDEXED");
    wn(a, n, true, true, "T1", "T2");
    wn(b, n, false, false, "T1");
    stats.rebuildUbiquity(year - 4);
    stats.rebuildTaxonStats();
    assertThat(jdbc.queryForObject("SELECT works FROM name_ubiquity WHERE name_string_id = ?", Integer.class, n))
        .isEqualTo(1);
    assertThat(jdbc.queryForList("SELECT taxon_id FROM taxon_stats ORDER BY 1", String.class)).containsExactly("T1");
  }

  @Test
  void taxonStatsCountsEachWorkOncePerAncestor() {
    long n1 = name("Carabus a");
    long n2 = name("Carabus b");
    long n3 = name("Bembidion c");
    long w1 = work(year, "INDEXED");
    long w2 = work(year, "NOTIFIED");
    long w3 = work(year - 1, "INDEXED");
    work(year, "MATCHED");
    long wNull = work(year, "INDEXED");
    jdbc.update("UPDATE work SET year = NULL WHERE id = ?", wNull);
    wn(w1, n1, false, true, "ROOT", "8KTL7");
    wn(w1, n2, false, false, "ROOT", "8KTL7");
    wn(w2, n3, false, false, "ROOT", "8KTL7");
    wn(w3, n1, false, false, "ROOT", "8KTL7");
    wn(wNull, n1, false, true, "ROOT", "8KTL7");
    assertThat(stats.rebuildTaxonStats()).isEqualTo(4);
    List<Map<String, Object>> rows = jdbc.queryForList(
        "SELECT taxon_id, year, works, main_subject_works FROM taxon_stats WHERE taxon_id = '8KTL7' ORDER BY year");
    assertThat(rows).hasSize(2);
    assertThat(((Number) rows.get(0).get("year")).intValue()).isEqualTo(year - 1);
    assertThat(rows.get(0).get("works")).isEqualTo(1);
    assertThat(rows.get(0).get("main_subject_works")).isEqualTo(0);
    assertThat(rows.get(1).get("works")).isEqualTo(2);
    assertThat(rows.get(1).get("main_subject_works")).isEqualTo(1);
  }

  @Test
  void rebuildIsAtomic() throws Exception {
    long n = name("Apis mellifera");
    long w = work(year, "INDEXED");
    wn(w, n, false, true, "T1");
    stats.rebuildTaxonStats();
    stats.rebuildUbiquity(year - 4);
    for (int i = 0; i < 30; i++) wn(work(year, "INDEXED"), n, false, false, "T" + i);
    AtomicBoolean stop = new AtomicBoolean();
    AtomicBoolean empty = new AtomicBoolean();
    Thread reader = new Thread(() -> {
      while (!stop.get()) {
        if (jdbc.queryForObject("SELECT count(*) FROM taxon_stats", Integer.class) == 0
            || jdbc.queryForObject("SELECT count(*) FROM name_ubiquity", Integer.class) == 0) empty.set(true);
      }
    });
    reader.start();
    for (int i = 0; i < 40; i++) {
      stats.rebuildTaxonStats();
      stats.rebuildUbiquity(year - 4);
    }
    stop.set(true);
    reader.join();
    assertThat(empty).isFalse();
  }

  @Test
  void spoolOlderThanTheMaxAgeIsPurged(@TempDir Path dir) throws Exception {
    Spool spool = new Spool(dir.toString(), clock);
    spool.put(1, "abcdef12", "{}".getBytes());
    spool.put(2, "abcdef34", "{}".getBytes());
    Files.setLastModifiedTime(dir.resolve("1-abcdef12.json.gz"),
        FileTime.from(Instant.now().minus(Duration.ofDays(15))));
    assertThat(spool.purgeOlderThan(Duration.ofDays(14))).isEqualTo(1);
    assertThat(spool.get(1, "abcdef12")).isEmpty();
    assertThat(spool.get(2, "abcdef34")).isPresent();
  }

  @Test
  void handlerRebuildsAndEnqueuesCategorise() throws Exception {
    long n = name("Apis mellifera");
    long w = work(year, "INDEXED");
    wn(w, n, false, true, "T1");
    long src = jdbc.queryForObject("INSERT INTO source (title, origin) VALUES ('J', 'MANUAL') RETURNING id", Long.class);
    jdbc.update("UPDATE work SET source_id = ? WHERE id = ?", src, w);
    jdbc.update("INSERT INTO xr_release (key, alias, current, state) VALUES (999001, 'tree', true, 'CURRENT') ON CONFLICT DO NOTHING");
    jdbc.update("INSERT INTO name_match (name_string_id, hint_key, release_key, match_type, usage_id, usage_name, usage_status, "
        + "classification) SELECT ?, '', key, 'exact', 'T1', 'Apis mellifera', 'accepted', "
        + "'[{\"id\":\"G1\",\"name\":\"Apis\",\"rank\":\"genus\"}]'::jsonb FROM xr_release WHERE current", n);
    Instant runAfter = Instant.now().minusSeconds(60).truncatedTo(java.time.temporal.ChronoUnit.MICROS);
    handler.handle(new Task(1, "REBUILD_STATS", "{}", TaskPriority.LIVE, null, 0, runAfter, null, null, null, null,
        null));
    assertThat(jdbc.queryForObject("SELECT count(*) FROM taxon_stats", Integer.class)).isEqualTo(1);
    assertThat(jdbc.queryForObject("SELECT count(*) FROM name_ubiquity", Integer.class)).isEqualTo(1);
    // the taxon tree's tables are rebuilt with the statistics
    assertThat(jdbc.queryForList("SELECT id FROM taxon_node ORDER BY id", String.class)).containsExactly("G1", "T1");
    assertThat(jdbc.queryForObject("SELECT works FROM source_taxon_stats WHERE source_id = ? AND taxon_id = 'T1'",
        Integer.class, src)).isEqualTo(1);
    String date = LocalDate.now(clock.withZone(ZoneOffset.UTC)).toString();
    var t = jdbc.queryForMap("SELECT priority, run_after FROM task WHERE type = 'CATEGORISE_SOURCES' AND dedup_key = ?",
        "categorise:" + date);
    // the follow-up inherits the priority and the queue position of its task
    assertThat(((Number) t.get("priority")).intValue()).isEqualTo(TaskPriority.LIVE.code());
    assertThat(((java.sql.Timestamp) t.get("run_after")).toInstant()).isEqualTo(runAfter);
    var c = jdbc.queryForMap("SELECT priority FROM task WHERE type = 'REBUILD_COLLECTIONS' AND dedup_key = ?",
        "collections:rebuild:" + date);
    assertThat(((Number) c.get("priority")).intValue()).isEqualTo(TaskPriority.BACKGROUND.code());
  }

  @Test
  void schedulerEnqueuesOncePerDayAtLivePriority() {
    scheduler.enqueue();
    scheduler.enqueue();
    assertThat(jdbc.queryForObject("SELECT count(*) FROM task WHERE type = 'REBUILD_STATS' AND dedup_key = ?",
        Integer.class, "stats:" + LocalDate.now(clock.withZone(ZoneOffset.UTC)))).isEqualTo(1);
    // LIVE, so the nightly rebuild is not stuck behind a REPROCESS backlog
    assertThat(jdbc.queryForObject("SELECT priority FROM task WHERE type = 'REBUILD_STATS'", Integer.class))
        .isEqualTo(TaskPriority.LIVE.code());
  }

  @Test
  void languageTablesRebuiltAndReplaced() {
    long n = name("Aus bus");
    long zh = work(year, "INDEXED");
    long en = work(year, "INDEXED");
    long cited = work(year, "INDEXED");
    work(year, "MATCHED"); // not listed
    jdbc.update("UPDATE work SET language = 'zh', taxgroups = '{Insects}', codes = '{ZOOLOGICAL}' WHERE id = ?", zh);
    jdbc.update("UPDATE work SET language = 'en' WHERE id = ?", en);
    wn(zh, n, false, true, "A", "B");
    wn(en, n, false, true, "A");
    wn(cited, n, true, false, "A"); // cited only: not under the taxon
    assertThat(stats.rebuildTaxonLanguageStats()).isEqualTo(3); // A/zh, A/en, B/zh
    assertThat(stats.taxonLanguages("A")).hasSize(2);
    assertThat(stats.taxonLanguages("B")).extracting("language").containsExactly("zh");
    // one dimension per row: 3 works in the whole set; the 'Insects' and 'ZOOLOGICAL' slices only hold the zh work
    stats.rebuildLanguageStats();
    assertThat(stats.languages("none", "", null, null).stream().mapToLong(l -> l.works()).sum()).isEqualTo(3);
    assertThat(stats.languages("taxgroup", "Insects", null, null)).extracting("language").containsExactly("zh");
    assertThat(stats.languages("code", "ZOOLOGICAL", null, null)).hasSize(1);
    assertThat(stats.languages("none", "", year + 1, null)).isEmpty();
    // a second run replaces: a work that is no longer listed disappears from every slice
    jdbc.update("UPDATE work SET state = 'MATCHED' WHERE id = ?", zh);
    stats.rebuildTaxonLanguageStats();
    stats.rebuildLanguageStats();
    assertThat(stats.taxonLanguages("B")).isEmpty();
    assertThat(stats.languages("taxgroup", "Insects", null, null)).isEmpty();
  }

  /** Nearly all rows are the same every night: a rebuild writes those that changed, not a new version of each. */
  @Test
  void unchangedRowsAreNotWrittenAgain() {
    long n = name("Aus bus");
    long a = work(year, "INDEXED");
    long b = work(year - 1, "INDEXED");
    wn(a, n, false, true, "ROOT", "A");
    wn(b, n, false, true, "ROOT", "A");
    assertThat(List.of(stats.rebuildTaxonStats(), stats.rebuildTaxonLanguageStats(), stats.rebuildLanguageStats()))
        .containsExactly(4, 4, 2);
    assertThat(List.of(stats.rebuildTaxonStats(), stats.rebuildTaxonLanguageStats(), stats.rebuildLanguageStats()))
        .containsExactly(0, 0, 0);
    wn(work(year, "INDEXED"), n, false, true, "ROOT"); // one more work this year, under ROOT only
    assertThat(List.of(stats.rebuildTaxonStats(), stats.rebuildTaxonLanguageStats(), stats.rebuildLanguageStats()))
        .containsExactly(1, 1, 1);
    assertThat(jdbc.queryForList("SELECT works FROM taxon_stats WHERE taxon_id = 'ROOT' ORDER BY year", Integer.class))
        .containsExactly(1, 2);
  }

  private static Task task() {
    return new Task(1, "REBUILD_STATS", "{}", TaskPriority.LIVE, null, 0, null, null, null, null, null, null);
  }

  /**
   * The search sync reads its outbox below the oldest open transaction id. While the last statistics are still being
   * computed (here they wait for a lock) the rebuild has none, and a reader sees the old rows.
   */
  @Test
  void theComputationHoldsNoTransactionId() throws Exception {
    jdbc.update("INSERT INTO source (title, origin) VALUES ('J', 'MANUAL')");
    wn(work(year, "INDEXED"), name("Aus bus"), false, true, "A");
    jdbc.update("INSERT INTO taxon_stats (taxon_id, year, works, main_subject_works) VALUES ('STALE', 2000, 1, 1)");
    CompletableFuture<Void> rebuild;
    try (Connection blocker = jdbc.getDataSource().getConnection()) {
      blocker.setAutoCommit(false);
      try (Statement s = blocker.createStatement()) {
        s.execute("LOCK TABLE source IN ACCESS EXCLUSIVE MODE"); // read by the language statistics only
        rebuild = CompletableFuture.runAsync(() -> {
          try {
            handler.handle(task());
          } catch (InterruptedException e) {
            throw new IllegalStateException(e);
          }
        });
        List<Map<String, Object>> waiting = List.of();
        for (int i = 0; i < 200 && waiting.isEmpty(); i++) {
          Thread.sleep(50);
          waiting = jdbc.queryForList("SELECT backend_xid::text AS xid FROM pg_stat_activity WHERE datname = "
              + "current_database() AND wait_event_type = 'Lock' AND query LIKE '%language_stats%'");
        }
        assertThat(waiting).hasSize(1);
        assertThat(waiting.get(0).get("xid")).isNull();
        assertThat(jdbc.queryForList("SELECT taxon_id FROM taxon_stats", String.class)).containsExactly("STALE");
      } finally {
        blocker.rollback();
      }
    }
    rebuild.get(30, TimeUnit.SECONDS);
    assertThat(jdbc.queryForList("SELECT taxon_id FROM taxon_stats", String.class)).containsExactly("A");
    assertThat(stats.stagedRows()).isZero();
  }

  /** A crash of Postgres empties unlogged tables: the public statistics must not be replaced by nothing. */
  @Test
  void anEmptiedStagingTableIsNotPublished() {
    wn(work(year, "INDEXED"), name("Aus bus"), false, true, "A");
    stats.rebuildTaxonStats();
    StatsMapper crashing = mock(StatsMapper.class, delegatesTo(stats));
    doAnswer(i -> {
      int n = stats.stageSourceTaxonStats();
      stats.clearStages();
      return n;
    }).when(crashing).stageSourceTaxonStats();
    RebuildStatsHandler h = new RebuildStatsHandler(crashing, queue, tasks, clock, props, tx);
    assertThatThrownBy(() -> h.handle(task())).hasMessageContaining("were computed");
    assertThat(jdbc.queryForList("SELECT taxon_id FROM taxon_stats", String.class)).containsExactly("A");
  }

  @Test
  void allRebuildsShareOneTransaction() throws Exception {
    jdbc.update("INSERT INTO taxon_stats (taxon_id, year, works, main_subject_works) VALUES ('STALE', 2000, 1, 1)");
    jdbc.update("ALTER TABLE language_stats RENAME TO language_stats_x"); // its publication fails
    try {
      org.junit.jupiter.api.Assertions.assertThrows(RuntimeException.class, () -> handler.handle(new Task(1, "REBUILD_STATS", "{}", TaskPriority.LIVE, null, 0, null, null, null, null, null, null)));
    } finally {
      jdbc.update("ALTER TABLE language_stats_x RENAME TO language_stats");
    }
    // the first rebuild would have deleted the stale row: it was rolled back with the failing one
    assertThat(jdbc.queryForObject("SELECT count(*) FROM taxon_stats WHERE taxon_id = 'STALE'", Integer.class)).isEqualTo(1);
  }
}

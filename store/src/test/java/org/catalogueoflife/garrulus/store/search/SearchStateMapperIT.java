package org.catalogueoflife.garrulus.store.search;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import org.catalogueoflife.garrulus.store.AbstractPostgresIT;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

class SearchStateMapperIT extends AbstractPostgresIT {

  private static final AtomicInteger SEQ = new AtomicInteger();

  @Autowired SearchStateMapper state;
  @Autowired JdbcTemplate jdbc;
  @Autowired org.apache.ibatis.session.SqlSessionFactory sessions;

  @BeforeEach
  void clean() {
    jdbc.execute("TRUNCATE search_index, search_reader, search_failure");
  }

  private void queue(int n) {
    for (int i = 0; i < n; i++) {
      jdbc.update("INSERT INTO search_outbox (work_id) VALUES (?)", 1000L + i);
    }
  }

  @Test
  void outbox() {
    OutboxPos before = state.safePosition();
    assertThat(state.oldestAfter(before)).isNull();
    assertThat(state.outboxCountAfter(before)).isZero();
    queue(5);
    assertThat(state.outboxCountAfter(before)).isEqualTo(5);
    assertThat(state.oldestAfter(before)).isNotNull();

    List<OutboxRow> page = state.outboxAfter(before, 3);
    assertThat(page).hasSize(3);
    assertThat(page).extracting(OutboxRow::workId).containsExactly(1000L, 1001L, 1002L);
    assertThat(page.get(0).xid()).isGreaterThanOrEqualTo(before.xid());
    assertThat(state.outboxAfter(page.get(2).pos(), 10)).extracting(OutboxRow::workId).containsExactly(1003L, 1004L);

    assertThat(state.purgeOutbox(page.get(2).pos())).isGreaterThanOrEqualTo(3);
    assertThat(state.outboxCountAfter(before)).isEqualTo(2);
    assertThat(state.outboxAfter(before, 10)).extracting(OutboxRow::workId).containsExactly(1003L, 1004L);
  }

  /** The read must walk search_outbox_xid_idx in order, not sort the rows after the cursor (a big backlog, each page). */
  @Test
  void outboxReadUsesItsIndex() {
    queue(300);
    jdbc.execute("ANALYZE search_outbox");
    var params = new java.util.HashMap<String, Object>();
    params.put("after", new OutboxPos(0, 0));
    params.put("limit", 100);
    var bound = sessions.getConfiguration()
        .getMappedStatement("org.catalogueoflife.garrulus.store.search.SearchStateMapper.outboxAfter")
        .getBoundSql(params);
    var meta = sessions.getConfiguration().newMetaObject(params);
    String sql = bound.getSql();
    for (var m : bound.getParameterMappings()) {
      sql = sql.replaceFirst("\\?", String.valueOf(meta.getValue(m.getProperty())));
    }
    String explain = "EXPLAIN " + sql;
    String plan = jdbc.execute((org.springframework.jdbc.core.ConnectionCallback<String>) con -> {
      boolean auto = con.getAutoCommit();
      con.setAutoCommit(false);
      try (var st = con.createStatement()) {
        st.execute("SET LOCAL enable_seqscan = off");
        StringBuilder out = new StringBuilder();
        try (var rs = st.executeQuery(explain)) {
          while (rs.next()) out.append(rs.getString(1)).append('\n');
        }
        return out.toString();
      } finally {
        con.rollback();
        con.setAutoCommit(auto);
      }
    });
    assertThat(plan).contains("search_outbox_xid_idx").doesNotContain("Sort");
  }

  private long listedWork(Connection c) throws SQLException {
    try (var st = c.prepareStatement(
        "INSERT INTO work (doi, title, state, origin) VALUES (?, 't', 'INDEXED', 'LIVE') RETURNING id")) {
      st.setString(1, "10.9/gap" + SEQ.incrementAndGet());
      try (var rs = st.executeQuery()) {
        rs.next();
        return rs.getLong(1);
      }
    }
  }

  private List<Long> workIds(List<OutboxRow> rows) {
    return rows.stream().map(OutboxRow::workId).toList();
  }

  /** A commits after B though it queued first: B's row must not be read while A is open, and A's must not be lost. */
  @Test
  void lateCommitIsNotSkipped() throws SQLException {
    OutboxPos pos = state.safePosition();
    try (Connection a = jdbc.getDataSource().getConnection(); Connection b = jdbc.getDataSource().getConnection()) {
      a.setAutoCommit(false);
      b.setAutoCommit(false);
      long wa = listedWork(a);
      long wb = listedWork(b);
      b.commit();
      assertThat(workIds(state.outboxAfter(pos, 100))).as("while A is open").isEmpty();

      a.commit();
      List<OutboxRow> rows = state.outboxAfter(pos, 100);
      assertThat(workIds(rows)).containsExactly(wa, wb);
      assertThat(state.outboxAfter(rows.get(rows.size() - 1).pos(), 100)).isEmpty();
    }
  }

  /** B has the lower xid but its row has the higher seq; A (higher xid, lower seq) stays open while B is read. */
  @Test
  void lateCommitWithLowerXidOrder() throws SQLException {
    OutboxPos pos = state.safePosition();
    try (Connection a = jdbc.getDataSource().getConnection(); Connection b = jdbc.getDataSource().getConnection()) {
      a.setAutoCommit(false);
      b.setAutoCommit(false);
      try (var st = b.createStatement()) {
        st.execute("SELECT pg_current_xact_id()"); // B takes its xid first
      }
      long wa = listedWork(a); // A queues first: the lower seq, the higher xid
      long wb = listedWork(b);
      b.commit();

      List<OutboxRow> rows = state.outboxAfter(pos, 100);
      assertThat(workIds(rows)).as("B only, while A is open").containsExactly(wb);
      OutboxPos cursor = rows.get(0).pos();

      a.commit();
      assertThat(workIds(state.outboxAfter(cursor, 100))).containsExactly(wa);
    }
  }

  @Test
  void indexLifecycle() {
    assertThat(state.live(3)).isNull();
    assertThat(state.building()).isNull();
    assertThat(state.byName("works-v3-a")).isNull();

    state.insertIndex("works-v3-a", 3, new OutboxPos(12L, 41L), "task-1");
    SearchIndexRow row = state.byName("works-v3-a");
    assertThat(row.name()).isEqualTo("works-v3-a");
    assertThat(row.schemaVersion()).isEqualTo(3);
    assertThat(row.state()).isEqualTo("BUILDING");
    assertThat(row.start()).isEqualTo(new OutboxPos(12L, 41L));
    assertThat(row.cursor()).isEqualTo(new OutboxPos(12L, 41L));
    assertThat(row.builtUntilId()).isZero();
    assertThat(row.docs()).isZero();
    assertThat(row.created()).isNotNull();
    assertThat(row.swappedAt()).isNull();
    assertThat(row.syncedAt()).isNull();
    assertThat(row.lastError()).isNull();
    assertThat(row.taskKey()).isEqualTo("task-1");
    assertThat(state.building().name()).isEqualTo("works-v3-a");
    assertThat(state.live(3)).isNull();

    state.setProgress("works-v3-a", 500L, 480L, "task-2");
    row = state.byName("works-v3-a");
    assertThat(row.builtUntilId()).isEqualTo(500L);
    assertThat(row.docs()).isEqualTo(480L);
    assertThat(row.taskKey()).isEqualTo("task-2");

    state.setCursor("works-v3-a", new OutboxPos(13L, 77L));
    assertThat(state.byName("works-v3-a").cursor()).isEqualTo(new OutboxPos(13L, 77L));
    assertThat(state.byName("works-v3-a").start()).isEqualTo(new OutboxPos(12L, 41L));
    assertThat(state.byName("works-v3-a").syncedAt()).isNotNull();

    state.setSyncError("works-v3-a", "boom");
    assertThat(state.byName("works-v3-a").lastError()).isEqualTo("boom");
    state.setSyncError("works-v3-a", null);
    assertThat(state.byName("works-v3-a").lastError()).isNull();

    state.setState("works-v3-a", "LIVE", null);
    state.markSwapped("works-v3-a");
    assertThat(state.building()).isNull();
    row = state.live(3);
    assertThat(row.name()).isEqualTo("works-v3-a");
    assertThat(row.swappedAt()).isNotNull();
    assertThat(state.live(4)).isNull();

    state.insertIndex("works-v3-b", 3, new OutboxPos(14L, 80L), "task-3");
    state.setState("works-v3-b", "FAILED", "no luck");
    assertThat(state.byName("works-v3-b").lastError()).isEqualTo("no luck");
    assertThat(state.byState("FAILED")).extracting(SearchIndexRow::name).containsExactly("works-v3-b");
    assertThat(state.byState("LIVE")).extracting(SearchIndexRow::name).containsExactly("works-v3-a");
    assertThat(state.byState("RETIRED")).isEmpty();
  }

  @Test
  void readers() {
    assertThat(state.readers()).isEmpty();
    state.seen(3);
    state.seen(4);
    state.seen(3);
    List<SearchReaderRow> readers = state.readers();
    assertThat(readers).extracting(SearchReaderRow::version).containsExactlyInAnyOrder(3, 4);
    assertThat(readers).allSatisfy(r -> assertThat(r.seenAt()).isNotNull());
  }

  @Test
  void failures() {
    state.recordFailure(7L, "works-v3-a", "bad mapping");
    state.recordFailure(8L, "works-v3-a", "other");
    state.recordFailure(7L, "works-v3-a", "again");
    List<SearchFailureRow> rows = state.failures(10);
    assertThat(rows).hasSize(2);
    SearchFailureRow seven = rows.stream().filter(r -> r.workId() == 7L).findFirst().orElseThrow();
    assertThat(seven.indexName()).isEqualTo("works-v3-a");
    assertThat(seven.error()).isEqualTo("again");
    assertThat(seven.at()).isNotNull();
    assertThat(state.failures(1)).hasSize(1);

    // only the rows of the index named
    state.recordFailure(7L, "works-v3-b", "refused by b too");
    state.clearFailures("works-v3-a", List.of(7L, 9L));
    assertThat(state.failures(10)).extracting(SearchFailureRow::workId, SearchFailureRow::indexName)
        .containsExactlyInAnyOrder(tuple(7L, "works-v3-b"), tuple(8L, "works-v3-a"));
    state.clearFailures("works-v3-b", List.of(7L, 9L));
    assertThat(state.failures(10)).extracting(SearchFailureRow::workId).containsExactly(8L);
    state.clearFailures("works-v3-a", List.of());
    assertThat(state.failures(10)).hasSize(1);

    // an index that goes takes all its rows with it
    state.recordFailure(9L, "works-v3-b", "kept");
    assertThat(state.deleteFailures("works-v3-a")).isEqualTo(1);
    assertThat(state.failures(10)).extracting(SearchFailureRow::workId).containsExactly(9L);
  }

  @Test
  void twoIndicesRefusingOneWorkKeepARowEach() {
    // the live index's sync and a build refuse the same work: neither overwrites the other's row
    state.recordFailure(7L, "works-v3-live", "refused by the live index");
    state.recordFailure(7L, "works-v3-build", "refused by the build");
    assertThat(state.failures(10)).extracting(SearchFailureRow::indexName, SearchFailureRow::error)
        .containsExactlyInAnyOrder(tuple("works-v3-live", "refused by the live index"),
            tuple("works-v3-build", "refused by the build"));

    // the swap deletes the old index's rows: the new index's refusal of the same work stays
    assertThat(state.deleteFailures("works-v3-live")).isEqualTo(1);
    assertThat(state.failures(10)).extracting(SearchFailureRow::indexName, SearchFailureRow::workId)
        .containsExactly(tuple("works-v3-build", 7L));
  }

  @Test
  void failBuildOnlyFailsTheBuildAsItWasRead() {
    state.insertIndex("works-v3-c", 3, new OutboxPos(1L, 1L), "key-1");
    // the batch moved on: a new key
    state.setProgress("works-v3-c", 10, 10, "key-2");
    assertThat(state.failBuild("works-v3-c", "key-1", "dead")).isZero();
    assertThat(state.byName("works-v3-c").state()).isEqualTo("BUILDING");
    assertThat(state.failBuild("works-v3-c", "key-2", "dead")).isEqualTo(1);
    assertThat(state.byName("works-v3-c").state()).isEqualTo("FAILED");
    assertThat(state.byName("works-v3-c").lastError()).isEqualTo("dead");
    // no longer BUILDING: nothing
    assertThat(state.failBuild("works-v3-c", "key-2", "again")).isZero();
    assertThat(state.byName("works-v3-c").lastError()).isEqualTo("dead");
    // a row without a key matches a null key only
    state.insertIndex("works-v3-d", 3, new OutboxPos(1L, 1L), null);
    assertThat(state.failBuild("works-v3-d", "key-1", "dead")).isZero();
    assertThat(state.failBuild("works-v3-d", null, "dead")).isEqualTo(1);
  }
}

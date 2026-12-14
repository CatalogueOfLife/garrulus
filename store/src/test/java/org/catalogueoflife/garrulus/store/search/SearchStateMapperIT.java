package org.catalogueoflife.garrulus.store.search;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.catalogueoflife.garrulus.store.AbstractPostgresIT;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

class SearchStateMapperIT extends AbstractPostgresIT {

  @Autowired SearchStateMapper state;
  @Autowired JdbcTemplate jdbc;

  @BeforeEach
  void clean() {
    jdbc.execute("TRUNCATE search_index, search_reader, search_failure");
  }

  private long queue(int n) {
    long last = 0;
    for (int i = 0; i < n; i++) {
      last = jdbc.queryForObject("INSERT INTO search_outbox (work_id) VALUES (?) RETURNING seq", Long.class, 1000L + i);
    }
    return last;
  }

  @Test
  void outbox() {
    long before = state.lastSeq();
    assertThat(state.oldestAfter(before)).isNull();
    assertThat(state.outboxCountAfter(before)).isZero();
    long last = queue(5);
    assertThat(state.lastSeq()).isEqualTo(last);
    assertThat(state.outboxCountAfter(before)).isEqualTo(5);
    assertThat(state.oldestAfter(before)).isNotNull();

    List<OutboxRow> page = state.outboxAfter(before, 3);
    assertThat(page).hasSize(3);
    assertThat(page).extracting(OutboxRow::workId).containsExactly(1000L, 1001L, 1002L);
    assertThat(page.get(0).seq()).isGreaterThan(before);
    assertThat(state.outboxAfter(page.get(2).seq(), 10)).extracting(OutboxRow::workId).containsExactly(1003L, 1004L);

    assertThat(state.purgeOutbox(page.get(2).seq())).isGreaterThanOrEqualTo(3);
    assertThat(state.outboxCountAfter(before)).isEqualTo(2);
    assertThat(state.outboxAfter(before, 10)).extracting(OutboxRow::workId).containsExactly(1003L, 1004L);
  }

  @Test
  void indexLifecycle() {
    assertThat(state.live(3)).isNull();
    assertThat(state.building()).isNull();
    assertThat(state.byName("works-v3-a")).isNull();

    state.insertIndex("works-v3-a", 3, 41L, "task-1");
    SearchIndexRow row = state.byName("works-v3-a");
    assertThat(row.name()).isEqualTo("works-v3-a");
    assertThat(row.schemaVersion()).isEqualTo(3);
    assertThat(row.state()).isEqualTo("BUILDING");
    assertThat(row.startSeq()).isEqualTo(41L);
    assertThat(row.cursorSeq()).isEqualTo(41L);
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

    state.setCursor("works-v3-a", 77L);
    assertThat(state.byName("works-v3-a").cursorSeq()).isEqualTo(77L);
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

    state.insertIndex("works-v3-b", 3, 80L, "task-3");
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
    state.recordFailure(7L, "works-v3-b", "again");
    List<SearchFailureRow> rows = state.failures(10);
    assertThat(rows).hasSize(2);
    SearchFailureRow seven = rows.stream().filter(r -> r.workId() == 7L).findFirst().orElseThrow();
    assertThat(seven.indexName()).isEqualTo("works-v3-b");
    assertThat(seven.error()).isEqualTo("again");
    assertThat(seven.at()).isNotNull();
    assertThat(state.failures(1)).hasSize(1);

    state.clearFailures(List.of(7L, 9L));
    assertThat(state.failures(10)).extracting(SearchFailureRow::workId).containsExactly(8L);
  }
}

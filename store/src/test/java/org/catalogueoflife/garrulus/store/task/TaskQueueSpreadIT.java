package org.catalogueoflife.garrulus.store.task;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.catalogueoflife.garrulus.store.AbstractPostgresIT;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

/** {@link TaskQueue#claimSpread}: publishers take turns, priority and the other types keep their order. */
class TaskQueueSpreadIT extends AbstractPostgresIT {

  private static final String RC = "RESOLVE_CONTENT";
  private static final Set<String> SPREAD = Set.of(RC);

  @Autowired TaskMapper mapper;
  @Autowired JdbcTemplate jdbc;
  TaskQueue queue;

  @BeforeEach
  void reset() {
    jdbc.update("DELETE FROM task");
    queue = new TaskQueue(mapper);
  }

  /** A work with a DOI of the prefix (null: no DOI) and the source (null: none). */
  private long work(String prefix, Long sourceId) {
    String doi = prefix == null ? null : prefix + "/" + UUID.randomUUID();
    return jdbc.queryForObject("INSERT INTO work (origin, title, doi, source_id) VALUES ('LIVE', 't', ?, ?) RETURNING id",
        Long.class, doi, sourceId);
  }

  private long content(long workId, TaskPriority p) {
    return queue.enqueue(RC, "{\"workId\":" + workId + "}", p, null);
  }

  private List<Long> claim(Set<String> types, int n) {
    return queue.claimSpread(types, SPREAD, "w1", n, 2000).stream().map(Task::id).toList();
  }

  @Test
  void publishersTakeTurns() {
    long a1 = content(work("10.3897", null), TaskPriority.BACKFILL);
    long a2 = content(work("10.3897", null), TaskPriority.BACKFILL);
    long a3 = content(work("10.3897", null), TaskPriority.BACKFILL);
    long b1 = content(work("10.11646", null), TaskPriority.BACKFILL);
    long c1 = content(work("10.1590", null), TaskPriority.BACKFILL);
    // queue order would be a1 a2 a3; by turns the first of each publisher comes first
    assertThat(claim(Set.of(RC), 3)).containsExactlyInAnyOrder(a1, b1, c1);
    // a1, b1 and c1 are RUNNING: a2 is publisher a's second turn, as is nothing else
    assertThat(claim(Set.of(RC), 1)).containsExactly(a2);
    assertThat(claim(Set.of(RC), 5)).containsExactly(a3);
  }

  @Test
  void runningTasksCountAsTurnsTaken() {
    long a1 = content(work("10.3897", null), TaskPriority.BACKFILL);
    assertThat(claim(Set.of(RC), 1)).containsExactly(a1); // publisher a now runs one task
    long a2 = content(work("10.3897", null), TaskPriority.BACKFILL);
    long b1 = content(work("10.5281", null), TaskPriority.BACKFILL);
    assertThat(claim(Set.of(RC), 1)).containsExactly(b1);
    assertThat(claim(Set.of(RC), 1)).containsExactly(a2);
  }

  @Test
  void onePublisherAloneGetsEverySlot() {
    long a1 = content(work("10.3897", null), TaskPriority.BACKFILL);
    long a2 = content(work("10.3897", null), TaskPriority.BACKFILL);
    long a3 = content(work("10.3897", null), TaskPriority.BACKFILL);
    assertThat(claim(Set.of(RC), 5)).containsExactlyInAnyOrder(a1, a2, a3);
  }

  @Test
  void priorityComesFirst() {
    long a1 = content(work("10.3897", null), TaskPriority.LIVE);
    long a2 = content(work("10.3897", null), TaskPriority.LIVE);
    long b1 = content(work("10.5281", null), TaskPriority.BACKFILL);
    assertThat(claim(Set.of(RC), 2)).containsExactlyInAnyOrder(a1, a2);
    assertThat(claim(Set.of(RC), 2)).containsExactly(b1);
  }

  @Test
  void worksWithoutDoiAreGroupedByJournal() {
    long src = jdbc.queryForObject("INSERT INTO source (openalex_id, title, tier, origin) VALUES (?, 'J', 'FOLLOWED', 'MANUAL') RETURNING id",
        Long.class, "S-spread-" + UUID.randomUUID());
    long s1 = content(work(null, src), TaskPriority.BACKFILL);
    long s2 = content(work(null, src), TaskPriority.BACKFILL);
    long b1 = content(work("10.5281", null), TaskPriority.BACKFILL);
    assertThat(claim(Set.of(RC), 2)).containsExactlyInAnyOrder(s1, b1);
    assertThat(claim(Set.of(RC), 2)).containsExactly(s2);
  }

  @Test
  void otherTypesKeepTheQueueOrder() {
    long a1 = content(work("10.3897", null), TaskPriority.BACKFILL);
    long a2 = content(work("10.3897", null), TaskPriority.BACKFILL);
    long p1 = queue.enqueue("PING", "{}", TaskPriority.BACKFILL, null);
    long p2 = queue.enqueue("PING", "{}", TaskPriority.BACKFILL, null);
    // a2 is publisher a's second turn: the pings, each a group of its own, come before it (a claim returns its tasks
    // in no particular order, so claim the first three, then the last)
    assertThat(claim(Set.of(RC, "PING"), 3)).containsExactlyInAnyOrder(a1, p1, p2);
    assertThat(claim(Set.of(RC, "PING"), 3)).containsExactly(a2);
  }

  @Test
  void withoutASpreadTypeItIsThePlainClaim() {
    long p1 = queue.enqueue("PING", "{}", TaskPriority.BACKFILL, null);
    long p2 = queue.enqueue("PING", "{}", TaskPriority.BACKFILL, null);
    assertThat(claim(Set.of("PING"), 5)).containsExactlyInAnyOrder(p1, p2);
    assertThat(queue.claimSpread(Set.of(), SPREAD, "w1", 5, 2000)).isEmpty();
  }

  @Test
  void aClaimedTaskIsRunningAndLocked() {
    content(work("10.3897", null), TaskPriority.LIVE);
    Task t = queue.claimSpread(Set.of(RC), SPREAD, "w9", 1, 2000).getFirst();
    assertThat(t.state()).isEqualTo(TaskState.RUNNING);
    assertThat(t.lockedBy()).isEqualTo("w9");
    assertThat(t.attempts()).isEqualTo(1);
    assertThat(queue.claimSpread(Set.of(RC), SPREAD, "w9", 1, 2000)).isEmpty();
  }
}

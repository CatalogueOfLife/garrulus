package org.catalogueoflife.garrulus.store.task;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.catalogueoflife.garrulus.store.AbstractPostgresIT;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

class TaskQueueIT extends AbstractPostgresIT {

  @Autowired TaskMapper mapper;
  @Autowired JdbcTemplate jdbc;
  TaskQueue queue;

  @BeforeEach
  void reset() {
    jdbc.update("DELETE FROM task");
    queue = new TaskQueue(mapper);
  }

  @Test
  void claimReturnsHighestPriorityFirst() {
    long backfill = queue.enqueue("PING", "{}", TaskPriority.BACKFILL, null);
    long live = queue.enqueue("PING", "{}", TaskPriority.LIVE, null);
    assertThat(queue.claim(Set.of("PING"), "w1", 1)).extracting(Task::id).containsExactly(live);
    assertThat(queue.claim(Set.of("PING"), "w1", 1)).extracting(Task::id).containsExactly(backfill);
  }

  @Test
  void claimSetsRunningLockAndAttempts() {
    queue.enqueue("PING", "{\"a\": 1}", TaskPriority.LIVE, null);
    Task t = queue.claim(Set.of("PING"), "w1", 5).getFirst();
    assertThat(t.state()).isEqualTo(TaskState.RUNNING);
    assertThat(t.lockedBy()).isEqualTo("w1");
    assertThat(t.lockedAt()).isNotNull();
    assertThat(t.attempts()).isEqualTo(1);
    assertThat(t.priority()).isEqualTo(TaskPriority.LIVE);
    assertThat(t.payload()).contains("\"a\"");
  }

  @Test
  void claimOnlyReturnsRequestedTypes() {
    queue.enqueue("OTHER", "{}", TaskPriority.LIVE, null);
    assertThat(queue.claim(Set.of("PING"), "w1", 5)).isEmpty();
    assertThat(queue.claim(Set.of(), "w1", 5)).isEmpty();
  }

  private long one(int subject, TaskPriority priority, Instant runAfter) {
    return queue.enqueue("LINK", "{\"workId\": " + subject + "}", priority, null, runAfter);
  }

  @Test
  void aRunningTaskTakesOverTheDueOnesLikeIt() {
    Instant past = Instant.now().minusSeconds(3600);
    one(1, TaskPriority.BACKGROUND, past);
    long second = one(2, TaskPriority.BACKGROUND, past.plusSeconds(1));
    long third = one(3, TaskPriority.BACKGROUND, past.plusSeconds(2));
    long beyondTheLimit = one(4, TaskPriority.BACKGROUND, past.plusSeconds(3));
    Task t = queue.claim(Set.of("LINK"), "w1", 1).getFirst();

    assertThat(queue.absorb(t, "workId", 2)).containsExactly(2L, 3L);

    assertThat(mapper.get(second).state()).isEqualTo(TaskState.DONE);
    assertThat(mapper.get(third).state()).isEqualTo(TaskState.DONE);
    assertThat(mapper.get(beyondTheLimit).state()).isEqualTo(TaskState.QUEUED);
    // a retry of the task still does all three
    assertThat(queue.fail(t.id(), t.attempts(), "x", 5, Duration.ZERO)).isTrue();
    assertThat(mapper.get(t.id()).payload().replace(" ", "")).isEqualTo("{\"ids\":[1,2,3]}");
  }

  @Test
  void onlyDueTasksOfTheSameTypeAndPriorityThatNameOneSubjectAreTakenOver() {
    Instant past = Instant.now().minusSeconds(3600);
    one(1, TaskPriority.BACKGROUND, past);
    Task t = queue.claim(Set.of("LINK"), "w1", 1).getFirst();
    one(2, TaskPriority.LIVE, past);
    one(3, TaskPriority.BACKGROUND, Instant.now().plusSeconds(3600));
    queue.enqueue("OTHER", "{\"workId\": 4}", TaskPriority.BACKGROUND, null, past);
    queue.enqueue("LINK", "{\"workId\": 5, \"schemes\": [\"X\"]}", TaskPriority.BACKGROUND, null, past);
    queue.enqueue("LINK", "{\"ids\": [6]}", TaskPriority.BACKGROUND, null, past);

    assertThat(queue.absorb(t, "workId", 10)).isEmpty();
    assertThat(jdbc.queryForObject("SELECT count(*) FROM task WHERE state = 'QUEUED'", Long.class)).isEqualTo(5);
    assertThat(mapper.get(t.id()).payload().replace(" ", "")).isEqualTo("{\"workId\":1}");
  }

  @Test
  void aTaskClaimedAgainMeanwhileTakesNothingOver() {
    Instant past = Instant.now().minusSeconds(3600);
    one(1, TaskPriority.BACKGROUND, past);
    Task stale = queue.claim(Set.of("LINK"), "w1", 1).getFirst();
    queue.requeueRunning(null, 5);
    queue.claim(Set.of("LINK"), "w2", 1);
    long other = one(2, TaskPriority.BACKGROUND, past);

    assertThat(queue.absorb(stale, "workId", 10)).isEmpty();
    assertThat(mapper.get(other).state()).isEqualTo(TaskState.QUEUED);
  }

  @Test
  void theHeadsOfSeveralTypesAreMergedInQueueOrder() {
    Instant past = Instant.now().minusSeconds(3600);
    long b1 = queue.enqueue("B", "{}", TaskPriority.BACKFILL, null, past);
    long a1 = queue.enqueue("A", "{}", TaskPriority.BACKFILL, null, past.plusSeconds(10));
    long b2 = queue.enqueue("B", "{}", TaskPriority.BACKFILL, null, past.plusSeconds(20));
    long a2 = queue.enqueue("A", "{}", TaskPriority.LIVE, null, past.plusSeconds(30));
    queue.enqueue("C", "{}", TaskPriority.LIVE, null, past);
    Set<String> types = Set.of("A", "B");
    for (long expected : new long[] {a2, b1, a1, b2}) {
      assertThat(queue.claim(types, "w1", 1)).extracting(Task::id).containsExactly(expected);
    }
    assertThat(queue.claim(types, "w1", 1)).isEmpty();
  }

  @Test
  void aClaimTakesNoMoreOfATypeThanItHasFreePlaces() {
    for (int i = 0; i < 5; i++) queue.enqueue("CAPPED", "{}", TaskPriority.LIVE, null);
    for (int i = 0; i < 5; i++) queue.enqueue("PING", "{}", TaskPriority.BACKFILL, null);
    assertThat(queue.claim(java.util.Map.of("CAPPED", 2, "PING", 10), "w1", 6)).extracting(Task::type)
        .containsExactlyInAnyOrder("CAPPED", "CAPPED", "PING", "PING", "PING", "PING");
    assertThat(queue.claimSpread(java.util.Map.of("CAPPED", 2, "PING", 10), Set.of("CAPPED"), "w1", 10, 100))
        .extracting(Task::type).containsExactlyInAnyOrder("CAPPED", "CAPPED", "PING");
  }

  @Test
  void aSpreadTypeThatFillsTheScanLeavesItsOtherPlacesToTheOtherTypes() {
    Instant past = Instant.now().minusSeconds(3600);
    for (int i = 0; i < 5; i++) queue.enqueue("CAPPED", "{}", TaskPriority.LIVE, null, past);
    for (int i = 0; i < 3; i++) queue.enqueue("PING", "{}", TaskPriority.BACKFILL, null);
    assertThat(queue.claimSpread(java.util.Map.of("CAPPED", 1, "PING", 4), Set.of("CAPPED"), "w1", 4, 3))
        .extracting(Task::type).containsExactlyInAnyOrder("CAPPED", "PING", "PING", "PING");
  }

  /** The backlog of a type that is at its cap must not be read by every claim (244,000 rows, 250 ms on garrulus.app). */
  @Test
  void aClaimDoesNotReadTheBacklogOfATypeLeftOut() {
    // as on garrulus.app: the capped type's backlog in front of a long backlog of the types that may run
    jdbc.update("""
        INSERT INTO task (type, priority, run_after)
        SELECT CASE WHEN g <= 20000 THEN 'CAPPED' ELSE 'PING' END, CASE WHEN g <= 20000 THEN 2 ELSE 3 END,
               now() - interval '1 day' + g * interval '1 second'
        FROM generate_series(1, 40000) g""");
    jdbc.execute("VACUUM ANALYZE task");
    Set<String> types = Set.of("PING", "SPREAD");
    assertThat(rowsRead(() -> assertThat(queue.claim(types, "w1", 1)).hasSize(1))).isLessThan(1000);
    assertThat(rowsRead(() -> assertThat(queue.claimSpread(types, Set.of("SPREAD"), "w1", 1, 200)).hasSize(1)))
        .isLessThan(1000);
  }

  /**
   * The rows of the task table the action reads, by index or sequentially. Counted before and after it on one connection:
   * the view also holds what the connection read in the last second (the DELETE of {@link #reset}).
   */
  private long rowsRead(Runnable action) {
    String read = "SELECT coalesce(sum(seq_tup_read + idx_tup_fetch), 0) FROM pg_stat_xact_user_tables "
        + "WHERE relname = 'task'";
    return new TransactionTemplate(new DataSourceTransactionManager(jdbc.getDataSource())).execute(status -> {
      long before = jdbc.queryForObject(read, Long.class);
      action.run();
      return jdbc.queryForObject(read, Long.class) - before;
    });
  }

  @Test
  void concurrentClaimsNeverReturnTheSameTask() throws Exception {
    for (int i = 0; i < 50; i++) {
      queue.enqueue("PING", "{}", TaskPriority.BACKFILL, null);
    }
    int threads = 5;
    ExecutorService pool = Executors.newFixedThreadPool(threads);
    CountDownLatch start = new CountDownLatch(1);
    List<Future<List<Long>>> futures = new ArrayList<>();
    for (int w = 0; w < threads; w++) {
      String worker = "w" + w;
      futures.add(pool.submit(() -> {
        start.await();
        List<Long> mine = new ArrayList<>();
        while (true) {
          List<Task> got = queue.claim(Set.of("PING"), worker, 5);
          if (got.isEmpty()) {
            return mine;
          }
          got.forEach(t -> mine.add(t.id()));
        }
      }));
    }
    start.countDown();
    List<Long> all = new ArrayList<>();
    for (Future<List<Long>> f : futures) {
      all.addAll(f.get());
    }
    pool.shutdown();
    assertThat(all).hasSize(50);
    assertThat(new HashSet<>(all)).hasSize(50);
  }

  @Test
  void enqueueWithSameDedupKeyReturnsExistingTask() {
    long a = queue.enqueue("ONBOARD", "{}", TaskPriority.LIVE, "onboard:S1");
    assertThat(queue.enqueue("ONBOARD", "{}", TaskPriority.LIVE, "onboard:S1")).isEqualTo(a);
    // still deduplicated while running
    queue.claim(Set.of("ONBOARD"), "w1", 1);
    assertThat(queue.enqueue("ONBOARD", "{}", TaskPriority.LIVE, "onboard:S1")).isEqualTo(a);
    // a finished task no longer blocks a new one
    queue.complete(a, 1);
    assertThat(queue.enqueue("ONBOARD", "{}", TaskPriority.LIVE, "onboard:S1")).isNotEqualTo(a);
  }

  @Test
  void enqueueAtLeastRaisesAQueuedTaskOfLowerPriority() {
    long a = queue.enqueue("VERIFY", "{}", TaskPriority.BACKGROUND, "verify:1");
    assertThat(queue.enqueueAtLeast("VERIFY", "{}", TaskPriority.LIVE, "verify:1")).isEqualTo(a);
    assertThat(mapper.get(a).priority()).isEqualTo(TaskPriority.LIVE);
    // never lowered
    assertThat(queue.enqueueAtLeast("VERIFY", "{}", TaskPriority.BACKFILL, "verify:1")).isEqualTo(a);
    assertThat(mapper.get(a).priority()).isEqualTo(TaskPriority.LIVE);
    // a running task is left as it is
    long b = queue.enqueue("VERIFY", "{}", TaskPriority.BACKGROUND, "verify:2");
    queue.claim(Set.of("VERIFY"), "w1", 5);
    assertThat(queue.enqueueAtLeast("VERIFY", "{}", TaskPriority.LIVE, "verify:2")).isEqualTo(b);
    assertThat(mapper.get(b).priority()).isEqualTo(TaskPriority.BACKGROUND);
  }

  @Test
  void taskWithFutureRunAfterIsNotClaimedBeforeThen() {
    long later = queue.enqueue("PING", "{}", TaskPriority.LIVE, "later", Instant.now().plus(Duration.ofHours(1)));
    assertThat(queue.claim(Set.of("PING"), "w1", 5)).isEmpty();
    jdbc.update("UPDATE task SET run_after = now() - interval '1 second' WHERE id = ?", later);
    assertThat(queue.claim(Set.of("PING"), "w1", 5)).extracting(Task::id).containsExactly(later);
    // the 4-argument form runs now
    long now = queue.enqueue("PING", "{}", TaskPriority.LIVE, null);
    assertThat(queue.claim(Set.of("PING"), "w1", 5)).extracting(Task::id).containsExactly(now);
  }

  @Test
  void tasksWithoutDedupKeyAreNeverDeduplicated() {
    long a = queue.enqueue("PING", "{}", TaskPriority.LIVE, null);
    assertThat(queue.enqueue("PING", "{}", TaskPriority.LIVE, null)).isNotEqualTo(a);
  }

  @Test
  void completeMarksDone() {
    long id = queue.enqueue("PING", "{}", TaskPriority.LIVE, null);
    queue.claim(Set.of("PING"), "w1", 1);
    queue.complete(id, 1);
    assertThat(queue.countByState()).containsEntry(TaskState.DONE, 1L);
    assertThat(queue.claim(Set.of("PING"), "w1", 1)).isEmpty();
  }

  @Test
  void failingTaskBecomesDeadAfterMaxAttempts() {
    long id = queue.enqueue("PING", "{}", TaskPriority.LIVE, null);
    for (int i = 1; i <= 3; i++) {
      List<Task> got = queue.claim(Set.of("PING"), "w1", 1);
      assertThat(got).extracting(Task::id).containsExactly(id);
      assertThat(got.getFirst().attempts()).isEqualTo(i);
      queue.fail(id, i, "boom " + i, 3, Duration.ZERO);
    }
    assertThat(queue.claim(Set.of("PING"), "w1", 1)).isEmpty();
    assertThat(queue.countByState()).containsEntry(TaskState.DEAD, 1L);
    assertThat(jdbc.queryForObject("SELECT last_error FROM task WHERE id=?", String.class, id)).isEqualTo("boom 3");
  }

  @Test
  void failBacksOffExponentially() {
    long id = queue.enqueue("PING", "{}", TaskPriority.LIVE, null);
    queue.claim(Set.of("PING"), "w1", 1);
    queue.fail(id, 1, "e1", 5, Duration.ofSeconds(100));
    // attempts=1 -> now + 100s
    Double secs = jdbc.queryForObject(
        "SELECT extract(epoch FROM run_after - now()) FROM task WHERE id=?", Double.class, id);
    assertThat(secs).isBetween(90.0, 101.0);
    assertThat(queue.countByState()).containsEntry(TaskState.QUEUED, 1L);
    assertThat(queue.claim(Set.of("PING"), "w1", 1)).isEmpty();
    // make it due, claim again (attempts=2) and fail: now + 200s
    jdbc.update("UPDATE task SET run_after = now() WHERE id=?", id);
    queue.claim(Set.of("PING"), "w1", 1);
    queue.fail(id, 2, "e2", 5, Duration.ofSeconds(100));
    secs = jdbc.queryForObject("SELECT extract(epoch FROM run_after - now()) FROM task WHERE id=?", Double.class, id);
    assertThat(secs).isBetween(190.0, 201.0);
    assertThat(jdbc.queryForObject("SELECT locked_by FROM task WHERE id=?", String.class, id)).isNull();
  }

  @Test
  void requeueRunningResetsLockedTasks() {
    long id = queue.enqueue("PING", "{}", TaskPriority.LIVE, null);
    queue.claim(Set.of("PING"), "w1", 1);
    assertThat(queue.requeueRunning(null, 5)).isEqualTo(1);
    assertThat(queue.claim(Set.of("PING"), "w2", 1)).extracting(Task::id).containsExactly(id);
  }

  @Test
  void requeueRunningHonoursLockAge() {
    long id = queue.enqueue("PING", "{}", TaskPriority.LIVE, null);
    queue.claim(Set.of("PING"), "w1", 1);
    assertThat(queue.requeueRunning(Duration.ofHours(1), 5)).isZero();
    jdbc.update("UPDATE task SET locked_at = now() - interval '2 hours' WHERE id=?", id);
    assertThat(queue.requeueRunning(Duration.ofHours(1), 5)).isEqualTo(1);
    assertThat(queue.claim(Set.of("PING"), "w1", 1)).extracting(Task::id).containsExactly(id);
  }

  @Test
  void completeAndFailIgnoreTasksThatAreNotRunning() {
    long id = queue.enqueue("PING", "{}", TaskPriority.LIVE, null);
    // QUEUED: a stale worker's late result must not touch it
    queue.complete(id, 1);
    queue.fail(id, 1, "late", 5, Duration.ofSeconds(100));
    assertThat(jdbc.queryForObject("SELECT state FROM task WHERE id=?", String.class, id)).isEqualTo("QUEUED");
    assertThat(jdbc.queryForObject("SELECT last_error FROM task WHERE id=?", String.class, id)).isNull();
    // DONE stays DONE
    queue.claim(Set.of("PING"), "w1", 1);
    queue.complete(id, 1);
    queue.fail(id, 1, "late", 5, Duration.ofSeconds(100));
    assertThat(jdbc.queryForObject("SELECT state FROM task WHERE id=?", String.class, id)).isEqualTo("DONE");
    assertThat(jdbc.queryForObject("SELECT last_error FROM task WHERE id=?", String.class, id)).isNull();
    // DEAD is left alone too
    long dead = queue.enqueue("PING", "{}", TaskPriority.LIVE, null);
    queue.claim(Set.of("PING"), "w1", 1);
    queue.fail(dead, 1, "x", 1, Duration.ZERO);
    queue.complete(dead, 1);
    assertThat(jdbc.queryForObject("SELECT state FROM task WHERE id=?", String.class, dead)).isEqualTo("DEAD");
  }

  @Test
  void lateCompleteAndFailWithOldAttemptAreNoOps() {
    long id = queue.enqueue("PING", "{}", TaskPriority.LIVE, null);
    queue.claim(Set.of("PING"), "w1", 1); // attempt 1
    queue.requeueRunning(null, 5);
    queue.claim(Set.of("PING"), "w1", 1); // attempt 2, RUNNING again
    assertThat(queue.complete(id, 1)).isFalse();
    assertThat(queue.fail(id, 1, "late", 5, Duration.ZERO)).isFalse();
    assertThat(jdbc.queryForObject("SELECT state FROM task WHERE id=?", String.class, id)).isEqualTo("RUNNING");
    assertThat(jdbc.queryForObject("SELECT last_error FROM task WHERE id=?", String.class, id)).isNull();
    assertThat(queue.complete(id, 2)).isTrue();
    assertThat(jdbc.queryForObject("SELECT state FROM task WHERE id=?", String.class, id)).isEqualTo("DONE");
  }

  @Test
  void deferGivesTheAttemptBackAndIsFenced() {
    long id = queue.enqueue("PING", "{}", TaskPriority.LIVE, null);
    queue.claim(Set.of("PING"), "w1", 1); // attempt 1
    queue.requeueRunning(null, 5); // the worker of attempt 1 lost its lease
    queue.claim(Set.of("PING"), "w2", 1); // attempt 2
    Instant later = Instant.now().plus(Duration.ofHours(2)).truncatedTo(java.time.temporal.ChronoUnit.SECONDS);
    assertThat(queue.defer(id, 1, later)).isFalse(); // the stale worker cannot defer
    assertThat(queue.defer(id, 2, later)).isTrue();
    Task t = mapper.get(id);
    assertThat(t.state()).isEqualTo(TaskState.QUEUED);
    assertThat(t.attempts()).isEqualTo(1);
    assertThat(t.runAfter()).isEqualTo(later);
    assertThat(t.lockedBy()).isNull();
    assertThat(queue.defer(id, 2, later)).isFalse(); // not RUNNING any more
    assertThat(queue.claim(Set.of("PING"), "w2", 1)).isEmpty(); // not before run_after
    jdbc.update("UPDATE task SET run_after = now() WHERE id=?", id);
    assertThat(queue.claim(Set.of("PING"), "w2", 1).getFirst().attempts()).isEqualTo(2);
    assertThat(queue.complete(id, 1)).isFalse(); // the worker of attempt 1 stays fenced off
    assertThat(queue.complete(id, 2)).isTrue();
  }

  @Test
  void releaseMakesTheTasksDueThatWaitForAService() {
    Instant later = Instant.now().plus(Duration.ofHours(6));
    for (String service : new String[] {"CLB", "CLB", "CROSSREF", null}) {
      long id = queue.enqueue("PING", "{}", TaskPriority.LIVE, null);
      assertThat(queue.claim(Set.of("PING"), "w1", 1)).extracting(Task::id).containsExactly(id);
      assertThat(service == null ? queue.defer(id, 1, later) : queue.defer(id, 1, later, service)).isTrue();
    }
    assertThat(queue.release(Set.of(), 10)).isZero();
    assertThat(queue.release(Set.of("EUROPEPMC"), 10)).isZero();
    assertThat(queue.release(Set.of("EUROPEPMC", "CROSSREF"), 10)).isEqualTo(1);
    assertThat(queue.claim(Set.of("PING"), "w1", 10)).as("Crossref's task").hasSize(1);
    assertThat(queue.release(Set.of("CLB"), 1)).as("the limit").isEqualTo(1);
    assertThat(queue.release(Set.of("CLB"), 10)).isEqualTo(1);
    assertThat(queue.release(Set.of("CLB"), 10)).as("the task that waits for something else stays").isZero();
    assertThat(queue.claim(Set.of("PING"), "w1", 10)).as("ChecklistBank's tasks").hasSize(2);
  }

  @Test
  void aClaimEndsTheWaitForAService() {
    long id = queue.enqueue("PING", "{}", TaskPriority.LIVE, null);
    for (boolean spread : new boolean[] {false, true}) {
      Task t = (spread ? queue.claimSpread(Map.of("PING", 1), Set.of("PING"), "w1", 1, 10)
          : queue.claim(Set.of("PING"), "w1", 1)).getFirst();
      assertThat(jdbc.queryForObject("SELECT waits_for FROM task WHERE id=?", String.class, id)).isNull();
      queue.defer(id, t.attempts(), Instant.now().minusSeconds(1), "CLB");
      assertThat(jdbc.queryForObject("SELECT waits_for FROM task WHERE id=?", String.class, id)).isEqualTo("CLB");
    }
  }

  @Test
  void startedIsSetAtClaimAndSurvivesHeartbeatAndComplete() {
    long id = queue.enqueue("PING", "{}", TaskPriority.LIVE, null);
    queue.claim(Set.of("PING"), "w1", 1);
    Instant started = jdbc.queryForObject("SELECT started FROM task WHERE id=?", java.sql.Timestamp.class, id).toInstant();
    assertThat(started).isNotNull();
    assertThat(queue.heartbeat(List.of(id))).isEqualTo(1);
    assertThat(jdbc.queryForObject("SELECT started FROM task WHERE id=?", java.sql.Timestamp.class, id).toInstant())
        .isEqualTo(started);
    assertThat(queue.complete(id, 1)).isTrue();
    assertThat(jdbc.queryForObject("SELECT started FROM task WHERE id=?", java.sql.Timestamp.class, id).toInstant())
        .isEqualTo(started);
    assertThat(jdbc.queryForObject("SELECT finished >= started FROM task WHERE id=?", Boolean.class, id)).isTrue();
  }

  @Test
  void heartbeatKeepsTaskFromBeingStale() {
    long id = queue.enqueue("PING", "{}", TaskPriority.LIVE, null);
    queue.claim(Set.of("PING"), "w1", 1);
    jdbc.update("UPDATE task SET locked_at = now() - interval '2 hours' WHERE id=?", id);
    assertThat(queue.heartbeat(List.of(id))).isEqualTo(1);
    assertThat(queue.requeueRunning(Duration.ofHours(1), 5)).isZero();
  }

  @Test
  void requeueRunningKillsTasksThatUsedAllAttempts() {
    long id = queue.enqueue("PING", "{}", TaskPriority.LIVE, null);
    jdbc.update("UPDATE task SET state='RUNNING', attempts=3, locked_by='w', locked_at=now() WHERE id=?", id);
    assertThat(queue.requeueRunning(null, 3)).isEqualTo(1);
    assertThat(jdbc.queryForObject("SELECT state FROM task WHERE id=?", String.class, id)).isEqualTo("DEAD");
    assertThat(jdbc.queryForObject("SELECT last_error FROM task WHERE id=?", String.class, id))
        .isEqualTo("worker died during attempt 3");
  }

  @Test
  void backoffExponentIsCapped() {
    long id = queue.enqueue("PING", "{}", TaskPriority.LIVE, null);
    jdbc.update("UPDATE task SET state='RUNNING', attempts=1000, locked_by='w', locked_at=now() WHERE id=?", id);
    assertThat(queue.fail(id, 1000, "e", 2000, Duration.ofSeconds(1))).isTrue();
    Double secs = jdbc.queryForObject(
        "SELECT extract(epoch FROM run_after - now()) FROM task WHERE id=?", Double.class, id);
    assertThat(secs).isBetween(65000.0, 65600.0); // 2^16 = 65536
  }

  @Test
  void countLiveMatchesTypeAndWindowOfLiveTasksOnly() {
    queue.enqueue("HARVEST_OPENALEX", "{\"window\":\"LIVE\",\"batch\":2}", TaskPriority.LIVE, "k1");
    long done = queue.enqueue("HARVEST_OPENALEX", "{\"window\":\"SWEEP\"}", TaskPriority.LIVE, "k2");
    queue.enqueue("HARVEST_CROSSREF", "{\"date\":\"2026-11-14\"}", TaskPriority.LIVE, "k3");
    jdbc.update("UPDATE task SET state = 'DONE' WHERE id = ?", done);
    assertThat(mapper.countLive("HARVEST_OPENALEX", "LIVE")).isEqualTo(1);
    assertThat(mapper.countLive("HARVEST_OPENALEX", "SWEEP")).isZero();
    assertThat(mapper.countLive("HARVEST_OPENALEX", null)).isEqualTo(1);
    assertThat(mapper.countLive("HARVEST_CROSSREF", null)).isEqualTo(1);
    assertThat(mapper.countLive("SEED_SOURCES", null)).isZero();
  }

  @Test
  void countByTypeAndState() {
    queue.enqueue("PING", "{}", TaskPriority.LIVE, null);
    queue.enqueue("PING", "{}", TaskPriority.LIVE, null);
    queue.enqueue("OTHER", "{}", TaskPriority.LIVE, null);
    queue.claim(Set.of("OTHER"), "w", 1);
    assertThat(mapper.countByTypeAndState()).anySatisfy(r -> {
      assertThat(r).containsEntry("type", "PING").containsEntry("state", "QUEUED");
      assertThat(((Number) r.get("n")).longValue()).isEqualTo(2);
    }).anySatisfy(r -> assertThat(r).containsEntry("type", "OTHER").containsEntry("state", "RUNNING"));
  }

  @Test
  void purgeDoneDeletesInBatchesUntilNoneIsLeft() {
    jdbc.update("INSERT INTO task (type, priority, state, finished) SELECT 'OLD', 0, 'DONE', now() - interval '15 days' "
        + "FROM generate_series(1, 5)");
    jdbc.update("INSERT INTO task (type, priority, state, finished) VALUES ('RECENT', 0, 'DONE', now())");

    assertThat(mapper.purgeDone(Duration.ofDays(14).toSeconds(), 2)).isEqualTo(2); // one statement, one batch
    assertThat(queue.purgeDone(Duration.ofDays(14), 2)).isEqualTo(3);
    assertThat(jdbc.queryForList("SELECT type FROM task", String.class)).containsExactly("RECENT");
  }

  /** The admin list of DONE tasks read and sorted all of them (8 s on garrulus.app). */
  @Test
  void theAdminListOfABigStateReadsLittleMoreThanItsPage() {
    jdbc.update("""
        INSERT INTO task (type, priority, state, run_after, finished)
        SELECT 'PING', 3, CASE WHEN g <= 20000 THEN 'DONE' ELSE 'QUEUED' END, now() - interval '1 day',
               CASE WHEN g <= 20000 THEN now() - g * interval '1 second' END
        FROM generate_series(1, 40000) g""");
    jdbc.execute("VACUUM ANALYZE task");

    assertThat(rowsRead(() -> assertThat(mapper.adminList(null, TaskState.DONE, null, false, null, 50, 0))
        .hasSize(50).isSortedAccordingTo(java.util.Comparator.comparing(TaskRow::finished).reversed()))).isLessThan(1000);
    assertThat(rowsRead(() -> assertThat(mapper.adminList(null, TaskState.QUEUED, null, false, null, 50, 0))
        .hasSize(50).isSortedAccordingTo(java.util.Comparator.comparing(TaskRow::id).reversed()))).isLessThan(1000);
    assertThat(rowsRead(() -> assertThat(mapper.errorGroups(null, TaskState.QUEUED, null, false, 30)).isEmpty()))
        .isLessThan(1000);
    assertThat(mapper.adminCount(null, TaskState.DONE, null, false, null, 101)).isEqualTo(101);
  }

  @Test
  void purgeDoneKeepsDeadAndRecent() {
    for (String t : new String[] {"OLD", "RECENT"}) {
      queue.enqueue(t, "{}", TaskPriority.LIVE, null);
    }
    queue.enqueue("DEADT", "{}", TaskPriority.LIVE, null);
    queue.enqueue("QUEUEDT", "{}", TaskPriority.LIVE, null);
    jdbc.update("UPDATE task SET state='DONE', finished = now() - interval '15 days' WHERE type='OLD'");
    jdbc.update("UPDATE task SET state='DONE', finished = now() - interval '13 days' WHERE type='RECENT'");
    jdbc.update("UPDATE task SET state='DEAD', finished = now() - interval '30 days' WHERE type='DEADT'");

    assertThat(queue.purgeDone(Duration.ofDays(14))).isEqualTo(1);
    assertThat(jdbc.queryForList("SELECT type FROM task ORDER BY type", String.class))
        .containsExactly("DEADT", "QUEUEDT", "RECENT");
  }
}

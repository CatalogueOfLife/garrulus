package org.catalogueoflife.garrulus.store.task;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.jspecify.annotations.Nullable;

@Mapper
public interface TaskMapper {

  /** Inserts unless a QUEUED/RUNNING task with the same dedup key exists (run_after null: now); returns the new id or null. */
  Long insert(@Param("type") String type, @Param("payload") String payload,
              @Param("priority") TaskPriority priority, @Param("dedupKey") String dedupKey,
              @Param("runAfter") Instant runAfter);

  Long findLiveIdByDedupKey(@Param("dedupKey") String dedupKey);

  /** Raises a QUEUED task to the priority given when it waits at a lower one; never lowers it. */
  int raisePriority(@Param("id") long id, @Param("priority") TaskPriority priority);

  Task get(@Param("id") long id);

  /** At most {@code limit} due tasks, of each type at most as many as {@code free} says. */
  List<Task> claim(@Param("free") Map<String, Integer> free, @Param("workerId") String workerId, @Param("limit") int limit);

  /** QUEUED tasks of a type and priority, due now or not, and the earliest run_after among them. */
  record QueuedFlow(String type, int priority, boolean due, long n, Instant oldest) {
  }

  /** DONE tasks of a type since the longer and the shorter time, and the run time percentiles of the latter. */
  record DoneFlow(String type, long recent, long total, @Nullable Double p50,
      @Nullable Double p90) {
  }

  /** QUEUED tasks by type, priority and whether they are due. */
  List<QueuedFlow> queuedFlow();

  /** DONE tasks by type finished since {@code since}, of which since {@code recent}, with run time percentiles. */
  List<DoneFlow> doneFlow(@Param("since") Instant since, @Param("recent") Instant recent);

  /** As {@link #claim}, the tasks of the {@code spread} types interleaved by group among the first {@code scan}. */
  List<Task> claimSpread(@Param("free") Map<String, Integer> free, @Param("spread") Set<String> spread,
      @Param("workerId") String workerId, @Param("limit") int limit, @Param("scan") int scan);

  /** Returns the number of rows changed: 0 when the task is not RUNNING with that attempt number any more. */
  int complete(@Param("id") long id, @Param("attempt") int attempt);

  /**
   * The RUNNING task takes over at most {@code limit} due tasks of its type and priority whose payload is {@code {key: n}};
   * returns their subjects.
   */
  List<Long> absorb(@Param("id") long id, @Param("attempt") int attempt, @Param("key") String key,
      @Param("limit") int limit);

  /** Returns the number of rows changed: 0 when the task is not RUNNING with that attempt number any more. */
  int fail(@Param("id") long id, @Param("attempt") int attempt, @Param("error") String error,
           @Param("maxAttempts") int maxAttempts, @Param("backoffSeconds") double backoffSeconds);

  /**
   * RUNNING to QUEUED at runAfter, with attempts back to what they were before the claim. Returns the number of rows
   * changed: 0 when the task is not RUNNING with that attempt number any more.
   */
  int defer(@Param("id") long id, @Param("attempt") int attempt, @Param("runAfter") Instant runAfter,
            @Param("waitsFor") @Nullable String waitsFor);

  /** Makes at most limit QUEUED tasks due now that wait for one of the services (at least one). */
  int release(@Param("services") Collection<String> services, @Param("limit") int limit);

  /** Refreshes locked_at of the given RUNNING tasks. */
  int heartbeat(@Param("ids") Collection<Long> ids);

  int requeueRunning(@Param("lockedLongerThanSeconds") Double lockedLongerThanSeconds,
                     @Param("maxAttempts") int maxAttempts);

  List<Map<String, Object>> countByState();

  /**
   * Number of QUEUED or RUNNING tasks of the type; a non-null window only counts those whose payload has that
   * {@code window}.
   */
  long countLive(@Param("type") String type, @Param("window") @Nullable String window);

  /** QUEUED tasks of the type that may run now; those waiting for a later {@code run_after} are not counted. */
  long countDue(@Param("type") String type);

  /**
   * QUEUED or RUNNING tasks of a layer job: type, payload {@code scope} and {@code mode} (first page and continuations
   * alike).
   */
  long countLiveJob(@Param("type") String type, @Param("scope") String scope, @Param("mode") String mode);

  /** Whether a QUEUED or RUNNING task of the type has a dedup key that starts with {@code keyPrefix}. */
  boolean hasLive(@Param("type") String type, @Param("keyPrefix") String keyPrefix);

  /** Rows type, state, n. */
  List<Map<String, Object>> countByTypeAndState();

  /**
   * Tasks of a state (and type and priority, null: all; {@code due}: only those whose run_after is past), newest first:
   * ended tasks by their end, live ones by when they were queued; {@code error} keeps those whose {@link #errorGroups} key
   * is that string (empty: no error).
   */
  List<TaskRow> adminList(@Param("type") @Nullable String type, @Param("state") TaskState state,
      @Param("priority") @Nullable TaskPriority priority, @Param("due") boolean due,
      @Param("error") @Nullable String error, @Param("limit") int limit, @Param("offset") int offset);

  /** One task as {@link #adminList} gives it, or null. */
  @Nullable TaskRow adminGet(@Param("id") long id);

  /** The number of tasks {@link #adminList} pages through, counted up to {@code cap}. */
  long adminCount(@Param("type") @Nullable String type, @Param("state") TaskState state,
      @Param("priority") @Nullable TaskPriority priority, @Param("due") boolean due,
      @Param("error") @Nullable String error, @Param("cap") int cap);

  /**
   * The last errors of the tasks of a state (and type, priority, due), grouped by their first 300 characters with every
   * run of digits written {@code #} (ids, counts, status codes and years vary within one kind of error): rows error, n,
   * most first. Tasks without an error are in no group.
   */
  List<Map<String, Object>> errorGroups(@Param("type") @Nullable String type, @Param("state") TaskState state,
      @Param("priority") @Nullable TaskPriority priority, @Param("due") boolean due, @Param("limit") int limit);

  /**
   * A DEAD task back to QUEUED, due now, with all its attempts again; the last error stays. 0 when it is not DEAD; a
   * {@code DuplicateKeyException} when a live task has its dedup key.
   */
  int requeueDead(@Param("id") long id);

  /**
   * Deletes the DEAD harvest tasks of routes that harvested since: a LIVE or ONBOARDING one when the route's
   * {@code last_ok} is later than its end, a BACKFILL one when {@code backfilled_at} is. Returns the number deleted.
   */
  int purgeRecovered();

  /** Deletes at most {@code limit} DONE tasks finished more than the given number of seconds ago; returns how many. */
  int purgeDone(@Param("olderThanSeconds") double olderThanSeconds, @Param("limit") int limit);
}

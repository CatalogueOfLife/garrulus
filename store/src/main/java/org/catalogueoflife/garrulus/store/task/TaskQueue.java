package org.catalogueoflife.garrulus.store.task;

import java.time.Duration;
import java.time.Instant;
import java.util.Collection;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.jspecify.annotations.Nullable;

/** Postgres-backed work queue: SKIP LOCKED claims, dedup keys, exponential backoff. */
public class TaskQueue {

  /** Rows one DELETE of {@link #purgeDone} takes. */
  static final int PURGE_BATCH = 10_000;

  private final TaskMapper mapper;

  public TaskQueue(TaskMapper mapper) {
    this.mapper = mapper;
  }

  /** Returns the id of the new task, or of the existing QUEUED/RUNNING task with the same dedup key. */
  public long enqueue(String type, String payloadJson, TaskPriority priority, @Nullable String dedupKey) {
    return enqueue(type, payloadJson, priority, dedupKey, null);
  }

  /** As above, but the task is not claimed before {@code runAfter} (null: now). */
  public long enqueue(String type, String payloadJson, TaskPriority priority, @Nullable String dedupKey,
      @Nullable Instant runAfter) {
    // The live task holding the key may finish between the failed insert and the lookup; then insert again.
    for (int i = 0; i < 5; i++) {
      Long id = mapper.insert(type, payloadJson, priority, dedupKey, runAfter);
      if (id != null) {
        return id;
      }
      Long existing = mapper.findLiveIdByDedupKey(dedupKey);
      if (existing != null) {
        return existing;
      }
    }
    throw new IllegalStateException("Could not enqueue task " + type + " with dedup key " + dedupKey);
  }

  /**
   * As {@link #enqueue(String, String, TaskPriority, String)}, but a QUEUED task holding the dedup key that waits at a
   * lower priority is raised to this one (never lowered; a RUNNING task is left as it is). For a request that must run
   * soon, such as an admin's "verify again", which would otherwise join a background task behind the backlog.
   */
  public long enqueueAtLeast(String type, String payloadJson, TaskPriority priority, @Nullable String dedupKey) {
    long id = enqueue(type, payloadJson, priority, dedupKey);
    if (dedupKey != null) mapper.raisePriority(id, priority);
    return id;
  }

  /** The QUEUED or RUNNING task holding the dedup key, or null. */
  public @Nullable Task live(String dedupKey) {
    Long id = mapper.findLiveIdByDedupKey(dedupKey);
    return id == null ? null : mapper.get(id);
  }

  public List<Task> claim(Set<String> types, String workerId, int limit) {
    return claim(free(types, limit), workerId, limit);
  }

  /** As above, but of each type at most as many tasks as {@code free} says: its free places below a cap. */
  public List<Task> claim(Map<String, Integer> free, String workerId, int limit) {
    if (free.isEmpty() || limit <= 0) {
      return List.of();
    }
    return mapper.claim(free, workerId, limit);
  }

  private static Map<String, Integer> free(Set<String> types, int limit) {
    Map<String, Integer> out = new java.util.HashMap<>();
    for (String t : types) out.put(t, limit);
    return out;
  }

  /**
   * As {@link #claim}, but fair across publishers for the {@code spread} types: among the first {@code scan} due tasks
   * of such a type (queue order), a task is grouped by its work's DOI prefix (else its journal), and within each
   * priority the groups take turns, a group's RUNNING tasks counting as turns taken. Other types keep the queue order.
   * Work-conserving: a group alone still gets every task asked for. Without a spread type among {@code types} this is
   * {@link #claim}.
   */
  public List<Task> claimSpread(Set<String> types, Set<String> spread, String workerId, int limit, int scan) {
    return claimSpread(free(types, limit), spread, workerId, limit, scan);
  }

  /** As above, but of each type at most as many tasks as {@code free} says: its free places below a cap. */
  public List<Task> claimSpread(Map<String, Integer> free, Set<String> spread, String workerId, int limit, int scan) {
    if (free.isEmpty() || limit <= 0) {
      return List.of();
    }
    Set<String> s = new java.util.HashSet<>(spread);
    s.retainAll(free.keySet());
    if (s.isEmpty() || scan <= 0) {
      return mapper.claim(free, workerId, limit);
    }
    return mapper.claimSpread(free, s, workerId, limit, Math.max(scan, limit));
  }

  /**
   * Marks the task DONE. The attempt number from the claim is a fencing token: if the task has been requeued and
   * claimed again in the meantime, nothing changes and false is returned.
   */
  public boolean complete(long id, int attempt) {
    return mapper.complete(id, attempt) > 0;
  }

  /**
   * For work that is cheaper in batches than one by one: the RUNNING task, whose payload is {@code {key: n}}, takes over
   * at most {@code limit} due tasks of its type and priority with such a payload. They are DONE, and the task's stored
   * payload becomes {@code {"ids": [n, …]}}, so a retry does them all. Returns the subjects taken over, for the caller to do
   * with its own; none when the task was requeued and claimed again meanwhile.
   */
  public List<Long> absorb(Task task, String key, int limit) {
    return limit <= 0 ? List.of() : mapper.absorb(task.id(), task.attempts(), key, limit);
  }

  /**
   * Back to QUEUED with run_after = now + baseBackoff * 2^(attempts-1) while attempts &lt; maxAttempts, else DEAD.
   * The exponent is capped at 16. Fenced by the attempt number like {@link #complete}; false when it did not apply.
   */
  public boolean fail(long id, int attempt, String error, int maxAttempts, Duration baseBackoff) {
    return mapper.fail(id, attempt, error, maxAttempts, baseBackoff.toMillis() / 1000.0) > 0;
  }

  /**
   * Puts the task back to QUEUED until {@code runAfter} without using up an attempt: for work that cannot run yet (a
   * spent budget), which is not a failure. Fenced by the attempt number like {@link #complete}. The next claim gets the
   * same attempt number again; that is safe, because the only holder of that number is the caller, which is done.
   */
  public boolean defer(long id, int attempt, Instant runAfter) {
    return mapper.defer(id, attempt, runAfter, null) > 0;
  }

  /**
   * As {@link #defer(long, int, Instant)} for a task that waits for a service held down: {@link #release} makes it due
   * as soon as the service is up again, {@code runAfter} is only the latest time it comes back by itself.
   */
  public boolean defer(long id, int attempt, Instant runAfter, String waitsFor) {
    return mapper.defer(id, attempt, runAfter, waitsFor) > 0;
  }

  /**
   * Makes at most {@code limit} tasks due that wait for one of the services ({@link #defer(long, int, Instant, String)}).
   * Returns how many.
   */
  public int release(Collection<String> services, int limit) {
    return services.isEmpty() ? 0 : mapper.release(services, limit);
  }

  /** Refreshes the lock time of tasks this process is still working on, so they are not seen as stale. */
  public int heartbeat(Collection<Long> ids) {
    return ids.isEmpty() ? 0 : mapper.heartbeat(ids);
  }

  /**
   * RUNNING to QUEUED: all of them when null, else those locked for longer than the given duration. A task that
   * already used maxAttempts attempts is set DEAD instead (it probably kills the worker).
   */
  public int requeueRunning(@Nullable Duration lockedLongerThan, int maxAttempts) {
    return mapper.requeueRunning(lockedLongerThan == null ? null : lockedLongerThan.toMillis() / 1000.0, maxAttempts);
  }

  /** Whether a QUEUED or RUNNING task of the type has a dedup key that starts with {@code keyPrefix}. */
  public boolean hasLive(String type, String keyPrefix) {
    return mapper.hasLive(type, keyPrefix);
  }

  /**
   * Deletes the DONE tasks finished longer ago than the given age, {@value #PURGE_BATCH} per statement (a day's tasks
   * are hundreds of thousands: one statement would hold its locks and keep vacuum off the table for all of them); DEAD,
   * QUEUED and RUNNING tasks stay.
   */
  public int purgeDone(Duration olderThan) {
    return purgeDone(olderThan, PURGE_BATCH);
  }

  int purgeDone(Duration olderThan, int batch) {
    int all = 0;
    int n;
    do {
      n = mapper.purgeDone(olderThan.toMillis() / 1000.0, batch);
      all += n;
    } while (n == batch);
    return all;
  }

  public Map<TaskState, Long> countByState() {
    Map<TaskState, Long> result = new EnumMap<>(TaskState.class);
    for (Map<String, Object> row : mapper.countByState()) {
      result.put(TaskState.valueOf((String) row.get("state")), ((Number) row.get("n")).longValue());
    }
    return result;
  }
}

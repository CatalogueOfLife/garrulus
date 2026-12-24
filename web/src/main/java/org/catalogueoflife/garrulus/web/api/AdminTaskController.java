package org.catalogueoflife.garrulus.web.api;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.catalogueoflife.garrulus.store.task.TaskMapper;
import org.catalogueoflife.garrulus.store.task.TaskPriority;
import org.catalogueoflife.garrulus.store.task.TaskQueue;
import org.catalogueoflife.garrulus.store.task.TaskRow;
import org.catalogueoflife.garrulus.store.task.TaskState;
import org.catalogueoflife.garrulus.web.auth.AdminOrcids;
import org.jspecify.annotations.Nullable;
import org.springframework.context.annotation.Conditional;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * Enqueues a task by hand, requeues a dead one and lists tasks with their last error (admin token or admin session,
 * {@link AdminAccess}); not mapped at all (404) without either way configured ({@link AdminAccessConfigured}).
 */
@RestController
@Conditional(AdminAccessConfigured.class)
public class AdminTaskController {

  static final int MAX_LIMIT = 500;
  /** The total of a list is counted up to this many tasks: counting millions took seconds. */
  static final int MAX_TOTAL = 10_000;
  /** The error groups a list carries. */
  static final int ERROR_GROUPS = 30;
  private static final ObjectMapper JSON = new ObjectMapper();

  public record EnqueueRequest(
      String type, @Nullable JsonNode payload, @Nullable TaskPriority priority, @Nullable String dedupKey) {}

  public record TaskView(long id, String type, JsonNode payload, TaskPriority priority, TaskState state, int attempts,
      Instant runAfter, @Nullable String lastError, @Nullable String dedupKey, Instant created,
      @Nullable Instant started, @Nullable Instant finished) {
    static TaskView of(TaskRow r) {
      return new TaskView(r.id(), r.type(), JSON.readTree(r.payload()), r.priority(), r.state(), r.attempts(),
          r.runAfter(), r.lastError(), r.dedupKey(), r.created(), r.started(), r.finished());
    }
  }

  /** A kind of error: the grouping key (digits written {@code #}) and how many of the listed tasks ended with it. */
  public record ErrorGroup(String error, long n) {}

  /**
   * The page of tasks; {@code total} is counted up to {@value #MAX_TOTAL}, {@code totalCapped} when there are more.
   * {@code errors}: the error groups of all tasks the other filters keep (the error filter aside), none for DONE.
   */
  public record TaskPage(long total, boolean totalCapped, List<ErrorGroup> errors, List<TaskView> items) {}

  private final TaskQueue queue;
  private final TaskMapper tasks;
  private final AdminAccess access;

  public AdminTaskController(TaskQueue queue, TaskMapper tasks, AdminAccess access) {
    this.queue = queue;
    this.tasks = tasks;
    this.access = access;
  }

  @PostMapping("/api/admin/tasks")
  @ResponseStatus(HttpStatus.ACCEPTED)
  public Map<String, Long> enqueue(
      @RequestHeader(name = AdminOrcids.TOKEN_HEADER, required = false) @Nullable String given,
      @RequestBody EnqueueRequest req) {
    // checked here, not in a path-matching filter: whatever path variant reached this handler is checked
    access.check(given);
    if (req.type() == null || req.type().isBlank()) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "type is required");
    }
    String payload = req.payload() == null || req.payload().isNull() ? "{}" : req.payload().toString();
    TaskPriority priority = req.priority() == null ? TaskPriority.LIVE : req.priority();
    return Map.of("id", queue.enqueue(req.type(), payload, priority, req.dedupKey()));
  }

  /**
   * A DEAD task back in the queue, due now and with all its attempts again; its last error stays until it fails again.
   * 409 when it is not DEAD, or when a queued or running task has its dedup key (that one does the same work).
   */
  @PostMapping("/api/admin/tasks/{id}/requeue")
  public TaskView requeue(@RequestHeader(name = AdminOrcids.TOKEN_HEADER, required = false) @Nullable String given,
      @PathVariable long id) {
    access.check(given);
    if (tasks.adminGet(id) == null) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
    int requeued;
    try {
      requeued = tasks.requeueDead(id);
    } catch (DuplicateKeyException e) {
      throw new ResponseStatusException(HttpStatus.CONFLICT, "a task with the same key is queued or running", e);
    }
    if (requeued == 0) throw new ResponseStatusException(HttpStatus.CONFLICT, "only a DEAD task can be requeued");
    return TaskView.of(tasks.adminGet(id));
  }

  /**
   * Tasks of a state (default DEAD) and optionally a type and priority, newest first, with their last error;
   * {@code due=true} keeps the QUEUED tasks that may run now (no effect on another state), {@code error} one error group
   * (its key as {@code errors} gives it). DONE tasks are purged after 14 days, DEAD ones only
   * when they harvested a route that has harvested since.
   */
  @GetMapping("/api/admin/tasks")
  public TaskPage list(
      @RequestHeader(name = AdminOrcids.TOKEN_HEADER, required = false) @Nullable String given,
      @RequestParam(required = false) @Nullable String type,
      @RequestParam(defaultValue = "DEAD") String state,
      @RequestParam(required = false) @Nullable TaskPriority priority,
      @RequestParam(defaultValue = "false") boolean due,
      @RequestParam(required = false) @Nullable String error,
      @RequestParam(defaultValue = "50") int limit,
      @RequestParam(defaultValue = "0") int offset) {
    access.check(given);
    TaskState s;
    try {
      s = TaskState.valueOf(state);
    } catch (IllegalArgumentException e) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "state must be one of QUEUED, RUNNING, DONE, DEAD");
    }
    if (limit < 1 || limit > MAX_LIMIT || offset < 0) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "limit must be 1.." + MAX_LIMIT + ", offset >= 0");
    }
    String t = type == null || type.isBlank() ? null : type.strip();
    boolean dueOnly = due && s == TaskState.QUEUED;
    // a DONE task may keep the error of an earlier try; grouping those read millions of rows to say nothing useful
    List<ErrorGroup> groups = s == TaskState.DONE ? List.of()
        : tasks.errorGroups(t, s, priority, dueOnly, ERROR_GROUPS).stream()
            .map(r -> new ErrorGroup((String) r.get("error"), ((Number) r.get("n")).longValue())).toList();
    long total = tasks.adminCount(t, s, priority, dueOnly, error, MAX_TOTAL + 1);
    return new TaskPage(Math.min(total, MAX_TOTAL), total > MAX_TOTAL, groups,
        tasks.adminList(t, s, priority, dueOnly, error, limit, offset).stream().map(TaskView::of).toList());
  }
}

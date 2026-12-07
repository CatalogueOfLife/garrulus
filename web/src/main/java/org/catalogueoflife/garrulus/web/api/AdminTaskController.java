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
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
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
 * Enqueues a task by hand and lists tasks with their last error (admin token or admin session, {@link AdminAccess});
 * not mapped at all (404) without either way configured ({@link AdminAccessConfigured}).
 */
@RestController
@Conditional(AdminAccessConfigured.class)
public class AdminTaskController {

  static final int MAX_LIMIT = 500;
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

  /** The page of tasks, with the error groups of all tasks of that type and state (the error filter aside). */
  public record TaskPage(long total, List<ErrorGroup> errors, List<TaskView> items) {}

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
   * Tasks of a state (default DEAD) and optionally a type, newest first, with their last error; {@code error} keeps
   * one error group (its key as {@code errors} gives it). DEAD tasks are never purged, DONE ones after 14 days.
   */
  @GetMapping("/api/admin/tasks")
  public TaskPage list(
      @RequestHeader(name = AdminOrcids.TOKEN_HEADER, required = false) @Nullable String given,
      @RequestParam(required = false) @Nullable String type,
      @RequestParam(defaultValue = "DEAD") String state,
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
    List<ErrorGroup> groups = tasks.errorGroups(t, s, ERROR_GROUPS).stream()
        .map(r -> new ErrorGroup((String) r.get("error"), ((Number) r.get("n")).longValue())).toList();
    return new TaskPage(tasks.adminCount(t, s, error), groups,
        tasks.adminList(t, s, error, limit, offset).stream().map(TaskView::of).toList());
  }
}

package org.catalogueoflife.garrulus.indexer.task;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.catalogueoflife.garrulus.indexer.cost.BudgetExhaustedException;
import org.catalogueoflife.garrulus.indexer.service.ServiceDown;
import org.catalogueoflife.garrulus.indexer.service.ServiceRegister;
import org.catalogueoflife.garrulus.store.task.Task;
import org.catalogueoflife.garrulus.store.task.TaskQueue;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.boot.convert.DurationStyle;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Polls the task queue and runs the claimed tasks of all registered {@link TaskHandler}s on virtual threads,
 * at most {@code garrulus.indexer.workers} at a time. Every finished task claims again at once from its own thread,
 * so short tasks do not leave workers idle until the next scheduled poll; that poll remains the fallback for tasks
 * enqueued elsewhere and for {@code run_after} becoming due. A claim made this way never triggers another one, so an
 * empty queue costs at most one claim per finished task, never a busy loop. There is a single indexer instance, so every RUNNING
 * task found at startup belongs to a dead process and is requeued (or set DEAD when it already used all its
 * attempts). While a handler runs, a heartbeat refreshes the task's lock time, so the periodic stale requeue only
 * catches tasks whose process stopped heartbeating. A {@link ServiceDown} (a service held down by the service register; it wins over any exception wrapping it), {@link BudgetExhaustedException} or {@link ServiceOutageException} (also as a cause) is not a
 * failure: the task is QUEUED again at its {@code retryAt} without using an attempt. Of the tasks that met a held service
 * only the first {@value #SCOUTS} come back right after the hold (one of them is the service's test); the others stay away
 * until the service is up ({@link #release}), so a long outage does not send every waiting task round and round. An outage deferral of a task first
 * enqueued more than 24 hours ago is logged as a WARN, so a task that only ever meets "outages" does not wait unseen.
 * Completion, failure and that deferral are fenced by the attempt number.
 *
 * <p><b>Caps per type</b> ({@code garrulus.indexer.type-limits}, e.g. {@code RESOLVE_CONTENT=10,LINK_WORK=4}): at most
 * that many tasks of the type run at once, so a long run of slow, network-bound tasks cannot take every worker while
 * tasks of other types wait. A claim leaves the types at their cap out and takes of every other type at most as many
 * tasks as it has places left, so one claim fills all free workers and none takes a type past its cap. The queue order
 * (priority, run_after, id) is kept among the types that may run.
 *
 * <p><b>Time limits per type</b> ({@code garrulus.indexer.type-timeouts}, e.g. {@code RESOLVE_CONTENT=30m}): a task of the
 * type that runs longer is stopped at the next heartbeat ({@link #stopOverdue}). Its stack goes to the log, its thread is
 * interrupted, and the attempt counts as failed whatever the handler then does, so the task runs again and its worker is
 * free. A task that hangs would otherwise hold its worker until a restart, as the heartbeat keeps it fresh. A handler of
 * a listed type must let an interrupt through: an interrupted request is no answer to be remembered. Types without a limit
 * may run for hours (harvests, imports); the admin Status page names tasks that have run for more than an hour.
 *
 * <p><b>Turns by publisher</b> ({@code garrulus.indexer.spread-types}, default {@code RESOLVE_CONTENT,PDF_FETCH}; blank = plain
 * queue order): tasks of these types are claimed by turns among the first {@code garrulus.indexer.spread-scan} (2000)
 * due tasks, grouped by their work's DOI prefix (else its journal), so one publisher's backlog does not fill every slot
 * and wait on its one host's spacing while other journals wait ({@link TaskQueue#claimSpread}). Priority still comes
 * first, and a publisher alone still gets every slot.
 */
@Component
public class TaskDispatcher implements DisposableBean {

  private static final Logger LOG = LoggerFactory.getLogger(TaskDispatcher.class);
  private static final int MAX_ERROR_LENGTH = 2000;
  /** An outage deferral of a task older than this is logged as a WARN. */
  static final Duration LONG_WAIT = Duration.ofHours(24);
  /** The random spread added to a held service's next try, so deferred tasks do not return in one second. */
  private static final long DOWN_SPREAD_MILLIS = 60_000;
  /** Of the tasks deferred during one hold of a service, this many come back right after it. */
  static final int SCOUTS = 20;
  /**
   * The others come back when the service is up, at the latest at a random time in this period after the hold: when no
   * scout came to ask the service (its names were cached meanwhile), one of them does.
   */
  static final Duration PARKED = Duration.ofHours(6);
  /** Tasks released in one statement, and statements in one run. */
  private static final int RELEASE_BATCH = 5_000;
  private static final int RELEASE_BATCHES = 10;

  private final TaskQueue queue;
  private final Map<String, TaskHandler> handlers = new HashMap<>();
  private final String workerId = "indexer-" + UUID.randomUUID();
  private final ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor();
  /** Claimed but not yet finished. Only polling increments it, so a stale read just under-claims. */
  private final AtomicInteger inFlight = new AtomicInteger();
  /** Tasks being handled right now by id, for the heartbeat and the time limits. */
  private final Map<Long, Run> running = new ConcurrentHashMap<>();
  /** Tasks being handled right now, per type, for the caps. */
  private final Map<String, AtomicInteger> runningByType = new ConcurrentHashMap<>();
  /** The caps of {@code garrulus.indexer.type-limits}; empty = none. */
  private final Map<String, Integer> limits;
  /** The time limits of {@code garrulus.indexer.type-timeouts}; empty = none. */
  private final Map<String, Duration> timeouts;
  /** The types whose claims take turns by publisher ({@code garrulus.indexer.spread-types}); empty = queue order. */
  private final Set<String> spread;
  private final int spreadScan;
  private final int workers;
  private final int maxAttempts;
  private final Duration backoff;
  private final Duration staleAfter;
  private final Clock clock;
  private final ServiceRegister services;
  /** The tasks deferred during the current hold, per service id. */
  private final Map<String, Hold> holds = new ConcurrentHashMap<>();
  private volatile boolean ready;
  private boolean stopped; // guarded by this

  /** The hold of a service that ends at {@code until} and the number of tasks it deferred so far. */
  private record Hold(Instant until, int deferred) {
  }

  /**
   * One attempt at a task. {@link #stop} interrupts its thread, which later runs other code (the task's bookkeeping, the
   * next claim): so only while the handler runs, between {@link #begin} and {@link #end}.
   */
  private static final class Run {
    final Task task;
    final long started = System.nanoTime();
    private @Nullable Thread handling; // guarded by this
    private boolean stopped; // guarded by this

    Run(Task task) {
      this.task = task;
    }

    synchronized void begin() {
      handling = Thread.currentThread();
    }

    /** The handler returned or threw: no interrupt comes any more, and one that came is cleared, for the database calls. */
    synchronized void end() {
      handling = null;
      if (stopped) Thread.interrupted();
    }

    /** Interrupts the handler, again when it did not end since; its stack at that moment, or null when it is not running. */
    synchronized StackTraceElement @Nullable [] stop() {
      if (handling == null) return null;
      StackTraceElement[] at = handling.getStackTrace();
      stopped = true;
      handling.interrupt();
      return at;
    }

    synchronized boolean stopped() {
      return stopped;
    }

    Duration ran() {
      return Duration.ofNanos(System.nanoTime() - started);
    }
  }

  /** Without caps per type. */
  public TaskDispatcher(TaskQueue queue, List<TaskHandler> handlerBeans, int workers, int maxAttempts, Duration backoff,
                        Duration staleAfter, Clock clock) {
    this(queue, handlerBeans, workers, maxAttempts, backoff, staleAfter, "", clock);
  }

  /** With caps per type, claims in plain queue order (no spread types), without time limits. */
  public TaskDispatcher(TaskQueue queue, List<TaskHandler> handlerBeans, int workers, int maxAttempts, Duration backoff,
                        Duration staleAfter, String typeLimits, Clock clock) {
    this(queue, handlerBeans, workers, maxAttempts, backoff, staleAfter, typeLimits, "", "", 0, clock,
        ServiceRegister.NONE);
  }

  @org.springframework.beans.factory.annotation.Autowired
  public TaskDispatcher(TaskQueue queue, List<TaskHandler> handlerBeans,
                        @Value("${garrulus.indexer.workers:8}") int workers,
                        @Value("${garrulus.indexer.max-attempts:5}") int maxAttempts,
                        @Value("${garrulus.indexer.backoff:1m}") Duration backoff,
                        @Value("${garrulus.indexer.stale-after:1h}") Duration staleAfter,
                        @Value("${garrulus.indexer.type-limits:}") String typeLimits,
                        @Value("${garrulus.indexer.type-timeouts:}") String typeTimeouts,
                        @Value("${garrulus.indexer.spread-types:RESOLVE_CONTENT,PDF_FETCH}") String spreadTypes,
                        @Value("${garrulus.indexer.spread-scan:2000}") int spreadScan,
                        Clock clock, ServiceRegister services) {
    this.queue = queue;
    this.limits = parseLimits(typeLimits);
    this.timeouts = parseTimeouts(typeTimeouts);
    this.spread = parseTypes(spreadTypes);
    this.spreadScan = spreadScan;
    this.workers = workers;
    this.maxAttempts = maxAttempts;
    this.backoff = backoff;
    this.staleAfter = staleAfter;
    this.clock = clock;
    this.services = services;
    for (TaskHandler h : handlerBeans) {
      if (!h.enabled()) {
        LOG.info("Task type {} is not handled by this process", h.type());
        continue;
      }
      if (handlers.put(h.type(), h) != null) {
        throw new IllegalStateException("Several task handlers for type " + h.type());
      }
    }
    for (String type : limits.keySet()) {
      if (!handlers.containsKey(type)) LOG.warn("garrulus.indexer.type-limits names {}, which this process does not handle", type);
    }
    for (String type : timeouts.keySet()) {
      if (!handlers.containsKey(type)) LOG.warn("garrulus.indexer.type-timeouts names {}, which this process does not handle", type);
    }
    if (!timeouts.isEmpty()) LOG.info("Running tasks stopped after, per type: {}", timeouts);
    if (!limits.isEmpty()) LOG.info("Running tasks capped per type: {} (of {} workers)", limits, workers);
    if (!spread.isEmpty()) LOG.info("Claims of {} take turns by publisher among the first {} due tasks", spread, spreadScan);
  }

  /** {@code TYPE,TYPE}; blank = none. */
  static Set<String> parseTypes(String spec) {
    Set<String> out = new java.util.TreeSet<>();
    if (spec == null) return out;
    for (String part : spec.split(",")) {
      if (!part.isBlank()) out.add(part.strip());
    }
    return out;
  }

  /** {@code TYPE=n,TYPE=n}; blank = no caps. */
  static Map<String, Integer> parseLimits(String spec) {
    Map<String, Integer> out = new java.util.TreeMap<>();
    if (spec == null || spec.isBlank()) return out;
    for (String part : spec.split(",")) {
      if (part.isBlank()) continue;
      int eq = part.indexOf('=');
      if (eq < 0) throw new IllegalArgumentException("garrulus.indexer.type-limits entries look like TYPE=n: " + part);
      int n = Integer.parseInt(part.substring(eq + 1).strip());
      if (n < 1) throw new IllegalArgumentException("garrulus.indexer.type-limits needs a cap of at least 1: " + part);
      out.put(part.substring(0, eq).strip(), n);
    }
    return out;
  }

  /** {@code TYPE=30m,TYPE=2h}; blank = no limits. */
  static Map<String, Duration> parseTimeouts(String spec) {
    Map<String, Duration> out = new java.util.TreeMap<>();
    if (spec == null || spec.isBlank()) return out;
    for (String part : spec.split(",")) {
      if (part.isBlank()) continue;
      int eq = part.indexOf('=');
      if (eq < 0) throw new IllegalArgumentException("garrulus.indexer.type-timeouts entries look like TYPE=30m: " + part);
      Duration d = DurationStyle.detectAndParse(part.substring(eq + 1).strip());
      if (!d.isPositive()) throw new IllegalArgumentException("garrulus.indexer.type-timeouts needs a time above 0: " + part);
      out.put(part.substring(0, eq).strip(), d);
    }
    return out;
  }

  /** Requeues what a previous process left RUNNING; polling only starts after this. */
  @EventListener(ApplicationReadyEvent.class)
  public void onStartup() {
    int n = queue.requeueRunning(null, maxAttempts);
    if (n > 0) {
      LOG.info("Requeued or killed {} tasks left RUNNING by a previous process", n);
    }
    ready = true;
  }

  /** Claims tasks for the free workers; also called by every finished task (see {@link #refill()}). */
  @Scheduled(fixedDelayString = "${garrulus.indexer.poll-interval:2s}", scheduler = SchedulerConfig.DISPATCHER)
  synchronized void poll() {
    if (!ready || stopped) {
      return;
    }
    int free = workers - inFlight.get();
    if (free <= 0) {
      return;
    }
    Map<String, Integer> types = claimable(free);
    if (types.isEmpty()) return;
    List<Task> got = spread.isEmpty() ? queue.claim(types, workerId, free)
        : queue.claimSpread(types, spread, workerId, free, spreadScan);
    for (Task task : got) start(task);
  }

  /** The handled types that are below their cap, with the number of tasks of each that may still start. */
  private Map<String, Integer> claimable(int free) {
    Map<String, Integer> out = new HashMap<>();
    for (String type : handlers.keySet()) {
      Integer cap = limits.get(type);
      int places = cap == null ? free : Math.min(free, cap - runningCount(type));
      if (places > 0) out.put(type, places);
    }
    return out;
  }

  int runningCount(String type) {
    AtomicInteger n = runningByType.get(type);
    return n == null ? 0 : n.get();
  }

  private void start(Task task) {
    inFlight.incrementAndGet();
    Run run = new Run(task);
    running.put(task.id(), run);
    runningByType.computeIfAbsent(task.type(), t -> new AtomicInteger()).incrementAndGet();
    executor.submit(() -> run(run));
  }

  /** Tasks whose process stopped reporting; a hung handler's stays fresh, see {@link #stopOverdue}. */
  @Scheduled(fixedDelayString = "${garrulus.indexer.requeue-interval:10m}", scheduler = SchedulerConfig.DISPATCHER)
  void requeueStale() {
    if (!ready) {
      return;
    }
    int n = queue.requeueRunning(staleAfter, maxAttempts);
    if (n > 0) {
      LOG.warn("Requeued or killed {} tasks that were RUNNING for more than {}", n, staleAfter);
    }
  }

  /** Stops the tasks past their type's time limit, then keeps the lock time of this process's live tasks fresh. */
  @Scheduled(fixedDelayString = "${garrulus.indexer.heartbeat-interval:2m}", scheduler = SchedulerConfig.DISPATCHER)
  void heartbeat() {
    stopOverdue();
    Set<Long> ids = Set.copyOf(running.keySet());
    if (!ids.isEmpty()) queue.heartbeat(ids);
  }

  /**
   * Interrupts the tasks that have run longer than their type's limit, with a WARN that shows where each one stood. One
   * that is still there at the next heartbeat is interrupted, and logged, again.
   */
  void stopOverdue() {
    for (Run run : running.values()) {
      Duration limit = timeouts.get(run.task.type());
      if (limit == null || run.ran().compareTo(limit) < 0) continue;
      boolean again = run.stopped();
      StackTraceElement[] at = run.stop();
      if (at == null) continue; // it ended just now
      LOG.warn("Task {} ({}) {} after {} s, its limit is {} s; it was at{}", run.task.id(), run.task.type(),
          again ? "has not ended yet and is interrupted again" : "is stopped", run.ran().toSeconds(), limit.toSeconds(),
          stack(at));
    }
  }

  private static String stack(StackTraceElement[] at) {
    if (at.length == 0) return " an unknown place";
    StringBuilder sb = new StringBuilder();
    for (StackTraceElement e : at) sb.append("\n\tat ").append(e);
    return sb.toString();
  }

  private void run(Run run) {
    Task task = run.task;
    try {
      run.begin();
      try {
        handlers.get(task.type()).handle(task);
      } finally {
        run.end();
      }
      if (run.stopped()) { // it swallowed the interrupt: what it did meanwhile may be half of the work
        stopped(run, null);
        return;
      }
      if (!queue.complete(task.id(), task.attempts())) {
        LOG.warn("Task {} ({}) attempt {} finished, but it was requeued or claimed again meanwhile; result ignored",
            task.id(), task.type(), task.attempts());
      }
    } catch (Throwable e) { // an Error must not leave the task RUNNING either
      if (run.stopped()) { // whatever the interrupt was turned into: no outage, no budget
        stopped(run, e);
        return;
      }
      ServiceDown down = serviceDownCause(e); // first: it wins over a wrapping outage or budget exception
      if (down != null) {
        Instant retryAt = comeBack(down);
        if (waitingLong(task, clock.instant())) {
          LOG.warn("Task {} ({}) was enqueued at {} and still waits for {}; deferred again until {}",
              task.id(), task.type(), task.created(), down.serviceId(), retryAt);
        }
        LOG.info("Task {} ({}) waits for {} until it is up or {}", task.id(), task.type(), down.serviceId(), retryAt);
        putBack(task, retryAt, down.serviceId());
        return;
      }
      BudgetExhaustedException budget = budgetCause(e);
      if (budget != null) {
        defer(task, "the " + budget.service() + " budget", budget.retryAt());
        return;
      }
      ServiceOutageException outage = outageCause(e);
      if (outage != null) {
        if (waitingLong(task, clock.instant())) {
          LOG.warn("Task {} ({}) was enqueued at {} and still waits for {}; deferred again until {}",
              task.id(), task.type(), task.created(), outage.service(), outage.retryAt());
        }
        defer(task, outage.service(), outage.retryAt());
        return;
      }
      LOG.warn("Task {} ({}) failed on attempt {}", task.id(), task.type(), task.attempts(), e);
      failed(task, e.toString(), nonRetryable(e) ? task.attempts() : maxAttempts);
    } finally {
      running.remove(task.id(), run);
      runningByType.get(task.type()).decrementAndGet();
      inFlight.decrementAndGet();
      refill();
    }
  }

  /** A task that ran past its time limit: a failed attempt, tried again after the backoff. */
  private void stopped(Run run, @Nullable Throwable e) {
    Task task = run.task;
    String error = "Stopped after " + run.ran().toSeconds() + " s: longer than the limit of "
        + timeouts.get(task.type()).toSeconds() + " s for " + task.type() + (e == null ? "" : " (" + e + ")");
    LOG.warn("Task {} ({}) attempt {} ended: {}", task.id(), task.type(), task.attempts(), error);
    failed(task, error, maxAttempts);
  }

  private void failed(Task task, String error, int attempts) {
    try {
      if (!queue.fail(task.id(), task.attempts(), truncate(error), attempts, backoff)) {
        LOG.warn("Task {} ({}) attempt {} failed, but it was requeued or claimed again meanwhile; result ignored",
            task.id(), task.type(), task.attempts());
      }
    } catch (Throwable e) {
      LOG.error("Could not record failure of task {}", task.id(), e);
    }
  }

  /**
   * Fills the slot a task just freed without waiting for the next scheduled poll. It runs on the worker's own thread
   * after the handler returned, so it holds no lock but the dispatcher's own monitor, and a refill never leads to
   * another refill: an empty queue falls back to the scheduled poll. After {@link #destroy()} it claims nothing.
   */
  private void refill() {
    try {
      poll();
    } catch (Throwable e) {
      LOG.warn("Could not claim tasks after a task finished; the next scheduled poll tries again", e);
    }
  }

  public static boolean nonRetryable(Throwable e) {
    for (Throwable t = e; t != null; t = t.getCause() == t ? null : t.getCause()) {
      if (t instanceof NonRetryableTaskException) return true;
    }
    return false;
  }

  /** A spent budget or a service outage is not a failure: the task waits without using an attempt. */
  private void defer(Task task, String waitingFor, Instant retryAt) {
    LOG.info("Task {} ({}) waits for {} until {}", task.id(), task.type(), waitingFor, retryAt);
    putBack(task, retryAt, null);
  }

  /** {@code service}: the id of the service held down that the task waits for, else null. */
  private void putBack(Task task, Instant retryAt, @Nullable String service) {
    try {
      if (!(service == null ? queue.defer(task.id(), task.attempts(), retryAt)
          : queue.defer(task.id(), task.attempts(), retryAt, service))) {
        LOG.warn("Task {} ({}) attempt {} was deferred, but it was requeued or claimed again meanwhile; ignored",
            task.id(), task.type(), task.attempts());
      }
    } catch (Throwable e2) {
      LOG.error("Could not defer task {}", task.id(), e2);
    }
  }

  /**
   * When a task that met a held service comes back by itself: for the first {@link #SCOUTS} of a hold right after it, with
   * a little spread, so that they do not all come back in the same second; for the others within {@link #PARKED}.
   */
  private Instant comeBack(ServiceDown down) {
    Instant now = clock.instant();
    Hold hold = holds.compute(down.serviceId(), (id, h) -> h == null || !now.isBefore(h.until())
        ? new Hold(down.nextTry(), 1) : new Hold(h.until(), h.deferred() + 1));
    long spread = hold.deferred() <= SCOUTS ? DOWN_SPREAD_MILLIS : PARKED.toMillis();
    return down.nextTry().plusMillis(ThreadLocalRandom.current().nextLong(spread + 1));
  }

  /**
   * Makes the tasks due that wait for a service which is not down (any more). It asks the register, not an event, so it
   * also finds the tasks that a process before this one deferred.
   */
  @Scheduled(fixedDelayString = "${garrulus.indexer.release-interval:10s}", scheduler = SchedulerConfig.DISPATCHER)
  void release() {
    if (!ready) return;
    Set<String> up = services.notDown();
    int n = 0;
    for (int i = 0; i < RELEASE_BATCHES; i++) {
      int got = queue.release(up, RELEASE_BATCH);
      n += got;
      if (got < RELEASE_BATCH) break;
    }
    if (n > 0) LOG.info("{} tasks no longer wait: their service is up again", n);
  }

  /** True if the task was first enqueued more than {@link #LONG_WAIT} before {@code now}. */
  static boolean waitingLong(Task task, Instant now) {
    return task.created() != null && task.created().isBefore(now.minus(LONG_WAIT));
  }

  /** The exception itself or its first cause that is a ServiceDown (a service held down), else null. */
  public static @Nullable ServiceDown serviceDownCause(Throwable e) {
    for (Throwable t = e; t != null; t = t.getCause()) {
      if (t instanceof ServiceDown d) return d;
      if (t.getCause() == t) break;
    }
    return null;
  }

  /** The exception itself or its first cause that is a BudgetExhaustedException, else null. */
  public static @Nullable BudgetExhaustedException budgetCause(Throwable e) {
    for (Throwable t = e; t != null; t = t.getCause()) {
      if (t instanceof BudgetExhaustedException b) return b;
      if (t.getCause() == t) break;
    }
    return null;
  }

  /** The exception itself or its first cause that is a ServiceOutageException, else null. */
  public static @Nullable ServiceOutageException outageCause(Throwable e) {
    for (Throwable t = e; t != null; t = t.getCause()) {
      if (t instanceof ServiceOutageException o) return o;
      if (t.getCause() == t) break;
    }
    return null;
  }

  private static String truncate(String s) {
    return s.length() <= MAX_ERROR_LENGTH ? s : s.substring(0, MAX_ERROR_LENGTH);
  }

  /** Stops claiming, then gives in-flight handlers up to 30 s; what is left is requeued on the next startup. */
  @Override
  public void destroy() throws InterruptedException {
    synchronized (this) {
      stopped = true;
    }
    executor.shutdown();
    if (!executor.awaitTermination(30, TimeUnit.SECONDS)) {
      LOG.warn("{} tasks still running at shutdown; they stay RUNNING until requeued", inFlight.get());
    }
  }
}

package org.catalogueoflife.garrulus.web.api;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.function.Supplier;
import org.catalogueoflife.garrulus.store.content.PdfLinkMapper;
import org.catalogueoflife.garrulus.store.content.WorkPdfMapper;
import org.catalogueoflife.garrulus.store.task.TaskMapper;
import org.catalogueoflife.garrulus.store.task.TaskPriority;
import org.catalogueoflife.garrulus.store.work.WorkMapper;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Conditional;
import org.springframework.stereotype.Component;

/**
 * The counts of the admin status that read whole tables (tasks, works, PDFs): with millions of works they take a minute
 * or two, so no request waits for them. {@link #current()} answers with the last ones at once and has new ones taken in
 * the background when those are older than {@link #COUNTS_FOR}; {@link #fresh()} waits for new ones. One count runs at a
 * time. Kept in memory only: after a start there are none until the first count is done.
 */
@Component
@Conditional(AdminAccessConfigured.class)
class StatusCounts {

  /** How long counts are served, from the end of their count, before new ones are taken; also the rest after a failure. */
  static final Duration COUNTS_FOR = Duration.ofSeconds(60);
  /** The hosts the PDF section lists. */
  static final int PDF_HOSTS = 100;
  private static final Duration PDF_DAYS = Duration.ofDays(30);
  /** A count that took longer than this is logged with the time of each part. */
  private static final Duration SLOW = Duration.ofSeconds(10);
  private static final Logger LOG = LoggerFactory.getLogger(StatusCounts.class);

  /** Taken from {@code asOf} on; {@code millis}: how long each part took. */
  record Counts(Instant asOf, Map<String, Map<String, Long>> tasks, Map<String, Map<String, Long>> works,
      Map<String, AdminStatusController.TaskFlow> taskFlow, List<WorkPdfMapper.StoreSize> pdfStores,
      long pdfBytesLast30Days, List<PdfLinkMapper.HostOutcome> pdfHosts, Map<String, Long> millis) {}

  /** The last counts (null before the first) and whether new ones are being taken. */
  record Current(@Nullable Counts counts, boolean counting) {}

  private record Run(Instant started, CompletableFuture<Counts> done) {}

  private final TaskMapper tasks;
  private final WorkMapper works;
  private final WorkPdfMapper pdfs;
  private final PdfLinkMapper pdfLinks;
  private final Clock clock;
  private final Object lock = new Object();
  private @Nullable Counts kept; // guarded by lock
  private @Nullable Run running; // guarded by lock
  private @Nullable Instant ended; // guarded by lock: the end of the last count, failed or not

  StatusCounts(TaskMapper tasks, WorkMapper works, WorkPdfMapper pdfs, PdfLinkMapper pdfLinks, Clock clock) {
    this.tasks = tasks;
    this.works = works;
    this.pdfs = pdfs;
    this.pdfLinks = pdfLinks;
    this.clock = clock;
  }

  /** The last counts, at once; starts new ones in the background when they are due. */
  Current current() {
    synchronized (lock) {
      if (running == null && (ended == null || !clock.instant().isBefore(ended.plus(COUNTS_FOR)))) start();
      return new Current(kept, running != null);
    }
  }

  /** Counts begun after this call; waits for them, and first for a count that is running already. */
  Counts fresh() {
    Instant asked = clock.instant();
    while (true) {
      Run run;
      synchronized (lock) {
        if (running == null) start();
        run = running;
      }
      boolean own = !run.started().isBefore(asked);
      try {
        Counts c = run.done().join();
        if (own) return c;
      } catch (CompletionException e) {
        if (own) throw e.getCause() instanceof RuntimeException r ? r : e;
      }
    }
  }

  /** Under the lock, with none running. */
  private void start() {
    Run run = new Run(clock.instant(), new CompletableFuture<>());
    running = run;
    Thread.ofVirtual().name("status-counts").start(() -> {
      Counts c = null;
      Throwable failure = null;
      try {
        c = count(run.started());
      } catch (RuntimeException | Error e) {
        failure = e;
        LOG.warn("The counts of the admin status failed", e);
      }
      synchronized (lock) {
        if (c != null) kept = c;
        ended = clock.instant();
        running = null;
      }
      if (failure == null) run.done().complete(c);
      else run.done().completeExceptionally(failure);
    });
  }

  private Counts count(Instant now) {
    Map<String, Long> millis = new LinkedHashMap<>();
    Instant since = now.minus(PDF_DAYS);
    Counts c = new Counts(now,
        timed(millis, "tasks", () -> AdminStatusController.nested(tasks.countByTypeAndState(), "type", "state")),
        timed(millis, "works", () -> AdminStatusController.nested(works.countByStateAndTextLevel(), "state", "text_level")),
        taskFlow(timed(millis, "queued", tasks::queuedFlow),
            timed(millis, "done", () -> tasks.doneFlow(now.minus(Duration.ofDays(1)), now.minus(Duration.ofHours(1))))),
        timed(millis, "pdfStores", pdfs::sizes), timed(millis, "pdfBytes", () -> pdfs.bytesSince(since)),
        timed(millis, "pdfHosts", () -> pdfLinks.hostOutcomes(since, PDF_HOSTS)), millis);
    long total = millis.values().stream().mapToLong(Long::longValue).sum();
    if (total > SLOW.toMillis()) LOG.info("The counts of the admin status took {} ms: {}", total, millis);
    return c;
  }

  private static <T> T timed(Map<String, Long> millis, String part, Supplier<T> query) {
    long t0 = System.nanoTime();
    T result = query.get();
    millis.put(part, Duration.ofNanos(System.nanoTime() - t0).toMillis());
    return result;
  }

  /** {@link AdminStatusController.TaskFlow} per type that has QUEUED tasks or finished one in the last day, by type name. */
  private static Map<String, AdminStatusController.TaskFlow> taskFlow(List<TaskMapper.QueuedFlow> queued,
      List<TaskMapper.DoneFlow> finished) {
    Map<String, Map<String, Long>> due = new TreeMap<>();
    Map<String, Long> waiting = new TreeMap<>();
    Map<String, Instant> oldest = new TreeMap<>();
    for (TaskMapper.QueuedFlow q : queued) {
      if (q.due()) {
        due.computeIfAbsent(q.type(), k -> new LinkedHashMap<>())
            .merge(TaskPriority.fromCode(q.priority()).name(), q.n(), Long::sum);
        oldest.merge(q.type(), q.oldest(), (a, b) -> a.isBefore(b) ? a : b);
      } else {
        waiting.merge(q.type(), q.n(), Long::sum);
      }
    }
    Map<String, TaskMapper.DoneFlow> done = new TreeMap<>();
    for (TaskMapper.DoneFlow d : finished) {
      done.put(d.type(), d);
    }
    Map<String, AdminStatusController.TaskFlow> out = new TreeMap<>();
    TreeSet<String> types = new TreeSet<>(due.keySet());
    types.addAll(waiting.keySet());
    types.addAll(done.keySet());
    for (String t : types) {
      TaskMapper.DoneFlow d = done.get(t);
      out.put(t, new AdminStatusController.TaskFlow(due.getOrDefault(t, Map.of()), waiting.getOrDefault(t, 0L),
          d == null ? 0 : d.recent(), d == null ? 0 : d.total(), d == null ? null : d.p50(), d == null ? null : d.p90(),
          oldest.get(t)));
    }
    return out;
  }
}

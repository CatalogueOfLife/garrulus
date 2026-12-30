package org.catalogueoflife.garrulus.indexer.content.pdf;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import org.catalogueoflife.garrulus.finder.api.FinderJson;
import org.catalogueoflife.garrulus.indexer.http.HttpStats;
import org.catalogueoflife.garrulus.indexer.task.ServiceOutageException;
import org.catalogueoflife.garrulus.indexer.task.TaskHandler;
import org.catalogueoflife.garrulus.store.task.Task;
import org.catalogueoflife.garrulus.store.task.TaskQueue;
import org.catalogueoflife.garrulus.store.work.Work;
import org.catalogueoflife.garrulus.store.work.WorkMapper;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * {@code PDF_FETCH}, payload {@code {"workId":n}} (key {@code pdf:fetch:<id>}, queued by {@code PDF_PENDING} and
 * {@code PDF_READ}): downloads and stores one PDF of a work of the history or the catch-up ({@link PdfRoute#download})
 * and queues {@code PDF_READ} for it at its own priority and run_after. It needs no GROBID, so downloads go on while
 * GROBID is down or slow, each at the pace its site allows. The work's own articles task ({@code RESOLVE_CONTENT}) has
 * long run: nobody waits for this one.
 *
 * <p>When the host of a candidate is busy and no other candidate had a PDF, the task waits for the host's turn (no
 * attempt used); one queued for more than a day ends instead, as does a work whose hosts are down or whose day's cap is
 * spent: {@code PDF_PENDING} takes it up again a day later. A full store defers it a day.
 */
@Component
public class PdfFetchHandler implements TaskHandler {

  public static final String TYPE = "PDF_FETCH";
  /** The start of its dedup key, followed by the work's id. */
  public static final String KEY = "pdf:fetch:";
  /** A task that waited this long for a busy host ends. */
  static final Duration MAX_WAIT = Duration.ofDays(1);
  private static final Logger LOG = LoggerFactory.getLogger(PdfFetchHandler.class);

  private final PdfRoute route;
  private final WorkMapper works;
  private final TaskQueue queue;
  private final Clock clock;
  private @Nullable HttpStats stats;

  public PdfFetchHandler(PdfRoute route, WorkMapper works, TaskQueue queue, Clock clock) {
    this.route = route;
    this.works = works;
    this.queue = queue;
    this.clock = clock;
  }

  /** Spring: where the time is counted (none in tests). */
  @Autowired(required = false)
  public void setStats(@Nullable HttpStats stats) {
    this.stats = stats;
  }

  @Override
  public String type() {
    return TYPE;
  }

  @Override
  public void handle(Task task) throws Exception {
    long workId = FinderJson.mapper().readTree(task.payload()).path("workId").asLong();
    Work work = works.get(workId);
    if (work == null) {
      LOG.info("PDF_FETCH for unknown work {} (merged or deleted meanwhile)", workId);
      return;
    }
    long t0 = System.nanoTime();
    boolean stored = false;
    try {
      PdfRoute.Download d = route.download(work);
      stored = d.stored();
      if (stored) {
        queue.enqueue(PdfReadHandler.TYPE, "{\"workId\":" + workId + "}", task.priority(), PdfReadHandler.KEY + workId,
            task.runAfter());
      } else if (d.busyUntil() != null && !waitedLong(task)) {
        throw new ServiceOutageException(PdfRoute.HOST_BUSY, d.busyUntil());
      }
    } finally {
      if (stats != null) stats.step(TYPE, stored, System.nanoTime() - t0);
    }
  }

  private boolean waitedLong(Task task) {
    Instant created = task.created();
    return created != null && created.isBefore(clock.instant().minus(MAX_WAIT));
  }
}

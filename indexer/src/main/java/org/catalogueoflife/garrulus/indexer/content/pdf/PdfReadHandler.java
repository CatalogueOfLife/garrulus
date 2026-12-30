package org.catalogueoflife.garrulus.indexer.content.pdf;

import org.catalogueoflife.garrulus.finder.api.FinderJson;
import org.catalogueoflife.garrulus.indexer.content.ResolveContentHandler;
import org.catalogueoflife.garrulus.indexer.http.HttpStats;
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
 * {@code PDF_READ}, payload {@code {"workId":n}} (key {@code pdf:read:<id>}, queued by {@code PDF_FETCH}): has GROBID
 * read the work's stored PDF ({@link PdfRoute#read}) and stores the full text as {@code RESOLVE_CONTENT} would, which
 * queues FIND_NAMES when the text is new ({@link ResolveContentHandler#takeUp}). How many run at once
 * ({@code garrulus.indexer.type-limits}) is what the history asks of GROBID; the PDFs of new articles are read in their
 * RESOLVE_CONTENT and come on top.
 *
 * <p>GROBID down: the task waits without using an attempt, the PDF stays stored. A PDF without a readable text sends the
 * work back to {@code PDF_FETCH} when it has another candidate to ask.
 */
@Component
public class PdfReadHandler implements TaskHandler {

  public static final String TYPE = "PDF_READ";
  /** The start of its dedup key, followed by the work's id. */
  public static final String KEY = "pdf:read:";
  private static final Logger LOG = LoggerFactory.getLogger(PdfReadHandler.class);

  private final PdfRoute route;
  private final ResolveContentHandler resolve;
  private final WorkMapper works;
  private final TaskQueue queue;
  private @Nullable HttpStats stats;

  public PdfReadHandler(PdfRoute route, ResolveContentHandler resolve, WorkMapper works, TaskQueue queue) {
    this.route = route;
    this.resolve = resolve;
    this.works = works;
    this.queue = queue;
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
      LOG.info("PDF_READ for unknown work {} (merged or deleted meanwhile)", workId);
      return;
    }
    long t0 = System.nanoTime();
    boolean text = false;
    try {
      PdfRoute.Reading r = route.read(work);
      if (r.content() != null) {
        text = true;
        Work now = works.get(workId); // GROBID may take minutes: its abstract may have come, or the work been merged
        if (now != null) resolve.takeUp(task, now, r.content());
      } else if (r.more()) {
        queue.enqueue(PdfFetchHandler.TYPE, "{\"workId\":" + workId + "}", task.priority(),
            PdfFetchHandler.KEY + workId, task.runAfter());
      }
    } finally {
      if (stats != null) stats.step(TYPE, text, System.nanoTime() - t0);
    }
  }
}

package org.catalogueoflife.garrulus.indexer.content.pdf;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import org.catalogueoflife.garrulus.finder.api.FinderJson;
import org.catalogueoflife.garrulus.indexer.task.TaskHandler;
import org.catalogueoflife.garrulus.indexer.zobodat.ZobodatProperties;
import org.catalogueoflife.garrulus.store.content.PdfLinkMapper;
import org.catalogueoflife.garrulus.store.content.PdfLinkMapper.PendingWork;
import org.catalogueoflife.garrulus.store.task.Task;
import org.catalogueoflife.garrulus.store.task.TaskMapper;
import org.catalogueoflife.garrulus.store.task.TaskPriority;
import org.catalogueoflife.garrulus.store.task.TaskQueue;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;

/**
 * {@code PDF_PENDING}, payload {@code {"limit":n}} (default {@code garrulus.content.pdf.pending-per-run}, 2000, at most
 * 100000; hourly by {@link PdfScheduler}, or by hand): fills the queue of PDF downloads up to {@code limit} tasks that may
 * run now, with {@code PDF_FETCH {"workId":n}} for works that {@code RESOLVE_CONTENT} left without a full text:
 * <ol>
 *   <li>works not of origin {@code BACKFILL} with a candidate {@code DOWN}, {@code CAPPED}, {@code BUSY} or
 *       {@code STORED} (downloaded, never read) last tried more than a day ago, or, with
 *       {@code garrulus.zobodat.enabled}, left {@code EXCLUDED_HOST} on zobodat.at;</li>
 *   <li>works with a candidate never tried, by id: most of the history;</li>
 *   <li>works of origin {@code BACKFILL} as in the first step.</li>
 * </ol>
 * The history goes at BACKFILL priority, the others at REPROCESS. This is the only way a PDF of the history is asked for:
 * its {@code RESOLVE_CONTENT} does not. Tasks that wait for a busy host's turn do not count against the limit, so a slow
 * site never holds the others back. Nothing is queued while the PDF route is off or the day's cap
 * ({@code backfill-daily-cap}) is spent; a full store defers the task a day. GROBID is not asked: a PDF can be stored
 * while it is down.
 */
@Component
public class PdfPendingHandler implements TaskHandler {

  public static final String TYPE = "PDF_PENDING";
  static final int MAX_LIMIT = 100_000;
  static final Duration RETRY_AFTER = Duration.ofDays(1);
  private static final int PAGE = 1000;
  private static final Logger LOG = LoggerFactory.getLogger(PdfPendingHandler.class);

  private final PdfRoute route;
  private final PdfLinkMapper links;
  private final TaskMapper tasks;
  private final TaskQueue queue;
  private final Clock clock;
  private final int defaultLimit;
  private final ZobodatProperties zobodat;

  @Autowired
  public PdfPendingHandler(PdfRoute route, PdfLinkMapper links, TaskMapper tasks, TaskQueue queue, Clock clock,
      @Value("${garrulus.content.pdf.pending-per-run:2000}") int defaultLimit, ZobodatProperties zobodat) {
    this.route = route;
    this.links = links;
    this.tasks = tasks;
    this.queue = queue;
    this.clock = clock;
    this.defaultLimit = defaultLimit;
    this.zobodat = zobodat;
  }

  @Override
  public String type() {
    return TYPE;
  }

  @Override
  public void handle(Task task) throws Exception {
    if (!route.active()) {
      LOG.info("PDF pending: the PDF route is off, nothing queued");
      return;
    }
    if (!route.downloadsLeft()) {
      LOG.info("PDF pending: the day's cap of downloads is spent, nothing queued");
      return;
    }
    route.checkStoreSize();
    JsonNode p = FinderJson.mapper().readTree(task.payload());
    int limit = Math.max(1, Math.min(MAX_LIMIT, p.path("limit").asInt(defaultLimit)));
    long waiting = tasks.countDue(PdfFetchHandler.TYPE);
    int room = (int) Math.max(0, limit - waiting);
    Instant retryBefore = clock.instant().minus(RETRY_AFTER);

    int retried = room == 0 ? 0 : enqueue(retryWorks(false, retryBefore, room), room);
    int untried = 0;
    long afterId = 0;
    while (retried + untried < room) {
      List<PendingWork> page = links.untriedWorks(afterId, PdfFetchHandler.KEY, PdfReadHandler.KEY, PAGE);
      untried += enqueue(page, room - retried - untried);
      if (page.size() < PAGE) break;
      afterId = page.get(page.size() - 1).id();
    }
    int left = room - retried - untried;
    if (left > 0) retried += enqueue(retryWorks(true, retryBefore, left), left);
    LOG.info("PDF pending: {} works queued for PDF_FETCH, {} of them again ({} were waiting, limit {})",
        retried + untried, retried, waiting, limit);
  }

  private List<PendingWork> retryWorks(boolean backfill, Instant retryBefore, int limit) {
    return links.retryWorks(backfill, retryBefore, zobodat.enabled(), PdfFetchHandler.KEY, PdfReadHandler.KEY, limit);
  }

  /** Queues at most {@code max} of them, passing over those with a PDF task already; how many. */
  private int enqueue(List<PendingWork> works, int max) {
    int n = 0;
    for (PendingWork w : works) {
      if (n == max) break;
      if (w.queued()) continue;
      queue.enqueue(PdfFetchHandler.TYPE, "{\"workId\":" + w.id() + "}",
          w.backfill() ? TaskPriority.BACKFILL : TaskPriority.REPROCESS, PdfFetchHandler.KEY + w.id());
      n++;
    }
    return n;
  }
}

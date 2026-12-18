package org.catalogueoflife.garrulus.indexer.content.pdf;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import org.catalogueoflife.garrulus.finder.api.FinderJson;
import org.catalogueoflife.garrulus.indexer.content.ResolveContentHandler;
import org.catalogueoflife.garrulus.indexer.http.HttpProblem;
import org.catalogueoflife.garrulus.indexer.service.ServiceRegister;
import org.catalogueoflife.garrulus.indexer.task.ServiceOutageException;
import org.catalogueoflife.garrulus.indexer.task.TaskHandler;
import org.catalogueoflife.garrulus.indexer.zobodat.ZobodatProperties;
import org.catalogueoflife.garrulus.store.content.PdfLinkMapper;
import org.catalogueoflife.garrulus.store.content.WorkPdf;
import org.catalogueoflife.garrulus.store.content.WorkPdfMapper;
import org.catalogueoflife.garrulus.store.task.Task;
import org.catalogueoflife.garrulus.store.task.TaskPriority;
import org.catalogueoflife.garrulus.store.task.TaskQueue;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;

/**
 * {@code PDF_PENDING}, payload {@code {"limit":n}} (default {@code garrulus.content.pdf.pending-per-run}, 2000, at most
 * 10000; daily by {@link PdfScheduler}, or by hand): queues {@code RESOLVE_CONTENT {"workId":n,"freeOnly":true}} at
 * REPROCESS (key {@code resolve:pdf:<id>}) for at most {@code limit} works without full text that
 * <ul>
 *   <li>have a candidate never tried (stored before the route existed or while it was off),</li>
 *   <li>or one {@code DOWN}, {@code CAPPED} or {@code BUSY} last tried more than a day ago,</li>
 *   <li>or, with {@code garrulus.zobodat.enabled}, one left {@code EXCLUDED_HOST} on zobodat.at,</li>
 *   <li>or a stored PDF without any TEI and not marked unreadable by the current GROBID (it was stored while GROBID
 *       went down; checked on disk),</li>
 * </ul>
 * works not of origin {@code BACKFILL} first, then by id. No continuation: a work that was tried drops out, so the next
 * run reads what is still or newly due. GROBID is asked for its version first: down is an outage (the task waits 30
 * minutes); without a GROBID URL the PDF route is off and nothing is queued.
 */
@Component
public class PdfPendingHandler implements TaskHandler {

  public static final String TYPE = "PDF_PENDING";
  static final int MAX_LIMIT = 10000;
  static final Duration RETRY_AFTER = Duration.ofDays(1);
  private static final int PAGE = 500;
  private static final Duration OUTAGE_DELAY = Duration.ofMinutes(30);
  private static final Logger LOG = LoggerFactory.getLogger(PdfPendingHandler.class);

  private final PdfLinkMapper links;
  private final WorkPdfMapper pdfs;
  private final PdfStore store;
  private final TaskQueue queue;
  private final Clock clock;
  private final @Nullable GrobidPdfClient grobid;
  private final int defaultLimit;
  private final ZobodatProperties zobodat;

  public PdfPendingHandler(PdfLinkMapper links, WorkPdfMapper pdfs, PdfStore store, PdfProperties props,
      TaskQueue queue, Clock clock, int defaultLimit) {
    this(links, pdfs, store, props, queue, clock, defaultLimit, ServiceRegister.NONE, ZobodatProperties.OFF);
  }

  @Autowired
  public PdfPendingHandler(PdfLinkMapper links, WorkPdfMapper pdfs, PdfStore store, PdfProperties props,
      TaskQueue queue, Clock clock, @Value("${garrulus.content.pdf.pending-per-run:2000}") int defaultLimit,
      ServiceRegister register, ZobodatProperties zobodat) {
    this.zobodat = zobodat;
    this.links = links;
    this.pdfs = pdfs;
    this.store = store;
    this.queue = queue;
    this.clock = clock;
    this.grobid = props.active() ? new GrobidPdfClient(props.grobidUrl(), props.grobidTimeout(), register) : null;
    this.defaultLimit = defaultLimit;
  }

  @Override
  public String type() {
    return TYPE;
  }

  @Override
  public void handle(Task task) throws Exception {
    if (grobid == null) {
      LOG.info("PDF pending: the PDF route is off (no GROBID URL), nothing queued");
      return;
    }
    String version;
    try {
      version = grobid.version();
    } catch (HttpProblem e) {
      if (!e.retryable()) throw e;
      throw new ServiceOutageException("GROBID", clock.instant().plus(OUTAGE_DELAY), e);
    }
    JsonNode p = FinderJson.mapper().readTree(task.payload());
    int limit = Math.max(1, Math.min(MAX_LIMIT, p.path("limit").asInt(defaultLimit)));
    Instant retryBefore = clock.instant().minus(RETRY_AFTER);
    boolean afterBackfill = false;
    long afterId = 0;
    int queued = 0;
    while (queued < limit) {
      List<PdfLinkMapper.PendingWork> page = links.pendingWorks(afterBackfill, afterId, retryBefore, zobodat.enabled(), PAGE);
      for (PdfLinkMapper.PendingWork w : page) {
        if (queued >= limit) break;
        if (w.due() || unconverted(w.id(), version)) {
          queue.enqueue(ResolveContentHandler.TYPE, "{\"workId\":" + w.id() + ",\"freeOnly\":true}",
              TaskPriority.REPROCESS, "resolve:pdf:" + w.id(), task.runAfter());
          queued++;
        }
      }
      if (page.size() < PAGE) break;
      PdfLinkMapper.PendingWork last = page.get(page.size() - 1);
      afterBackfill = last.backfill();
      afterId = last.id();
    }
    LOG.info("PDF pending: {} works queued for RESOLVE_CONTENT (limit {})", queued, limit);
  }

  /** A stored PDF of the work that has no TEI at all and that GROBID {@code version} did not find unreadable. */
  private boolean unconverted(long workId, String version) {
    for (WorkPdf pdf : pdfs.forWork(workId)) {
      boolean open = "OPEN".equals(pdf.store());
      if (store.exists(pdf.sha256(), open) && !store.hasAnyTei(pdf.sha256(), open)
          && !store.unreadable(pdf.sha256(), open, version)) {
        return true;
      }
    }
    return false;
  }
}

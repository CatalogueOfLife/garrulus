package org.catalogueoflife.garrulus.indexer.content.pdf;

import java.time.Clock;
import java.time.Duration;
import java.util.List;
import org.catalogueoflife.garrulus.finder.api.FinderJson;
import org.catalogueoflife.garrulus.indexer.content.ResolveContentHandler;
import org.catalogueoflife.garrulus.indexer.http.HttpProblem;
import org.catalogueoflife.garrulus.indexer.service.ServiceRegister;
import org.catalogueoflife.garrulus.indexer.task.ServiceOutageException;
import org.catalogueoflife.garrulus.indexer.task.TaskHandler;
import org.catalogueoflife.garrulus.store.content.WorkPdf;
import org.catalogueoflife.garrulus.store.content.WorkPdfMapper;
import org.catalogueoflife.garrulus.store.task.Task;
import org.catalogueoflife.garrulus.store.task.TaskPriority;
import org.catalogueoflife.garrulus.store.task.TaskQueue;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;

/**
 * {@code PDF_REGROBID}, payload {@code {"afterId":0,"batch":200}} (admin only, never scheduled): the one way GROBID reads
 * a stored PDF again. For the stored PDFs of the next {@code batch} works (by work id) whose TEI of the <em>current</em>
 * GROBID version is missing, and which that version has not marked unreadable, it runs GROBID and keeps the new TEI next
 * to the PDF (older TEI files stay). Every work that holds such a PDF then gets {@code RESOLVE_CONTENT
 * {"workId":n,"reprocess":true}} at REPROCESS (key {@code resolve:regrobid:<workId>:<version>}): the PDF route prefers the
 * current TEI, and {@code RESOLVE_CONTENT} enqueues {@code FIND_NAMES} only when the document changed. A full batch
 * continues at REPROCESS (key {@code pdf-regrobid:next:<afterId>}). A missing PDF is skipped; a PDF GROBID cannot read
 * is marked unreadable for that version; GROBID down defers the task 30 minutes without an attempt (what is done stays
 * done); a PDF GROBID took but did not finish within {@code garrulus.content.pdf.grobid-timeout} is marked unreadable
 * for that version and the batch goes on. Needs {@code garrulus.content.pdf.grobid-url}, else the task logs a WARN and does nothing.
 */
@Component
public class PdfRegrobidHandler implements TaskHandler {

  public static final String TYPE = "PDF_REGROBID";
  static final int DEFAULT_BATCH = 200;
  static final int MAX_BATCH = 2000;
  static final Duration OUTAGE_DELAY = Duration.ofMinutes(30);
  private static final Logger LOG = LoggerFactory.getLogger(PdfRegrobidHandler.class);

  private final PdfStore store;
  private final WorkPdfMapper pdfs;
  private final TaskQueue queue;
  private final Clock clock;
  private final GrobidPdfClient grobid;

  public PdfRegrobidHandler(PdfProperties props, PdfStore store, WorkPdfMapper pdfs, TaskQueue queue, Clock clock) {
    this(props, store, pdfs, queue, clock, ServiceRegister.NONE);
  }

  @Autowired
  public PdfRegrobidHandler(PdfProperties props, PdfStore store, WorkPdfMapper pdfs, TaskQueue queue, Clock clock,
      ServiceRegister register) {
    this.store = store;
    this.pdfs = pdfs;
    this.queue = queue;
    this.clock = clock;
    this.grobid = props.active() ? new GrobidPdfClient(props.grobidUrl(), props.grobidTimeout(), register) : null;
  }

  @Override
  public String type() {
    return TYPE;
  }

  @Override
  public void handle(Task task) throws Exception {
    if (grobid == null) {
      LOG.warn("PDF_REGROBID does nothing: no GROBID configured (GARRULUS_GROBID_URL)");
      return;
    }
    JsonNode p = FinderJson.mapper().readTree(task.payload());
    long afterId = p.path("afterId").asLong(0);
    int batch = Math.max(1, Math.min(MAX_BATCH, p.path("batch").asInt(DEFAULT_BATCH)));
    String version = version();
    List<Long> workIds = pdfs.workIdsWithPdf(afterId, batch);
    int converted = 0;
    for (long workId : workIds) {
      for (WorkPdf row : pdfs.forWork(workId)) {
        if (regrobid(row, version)) converted++;
      }
    }
    LOG.info("PDF regrobid {}: {} PDFs of {} works after work id {} read again", version, converted, workIds.size(),
        afterId);
    if (workIds.size() == batch) {
      queue.enqueue(TYPE, "{\"afterId\":" + workIds.get(workIds.size() - 1) + ",\"batch\":" + batch + "}",
          TaskPriority.REPROCESS, "pdf-regrobid:next:" + afterId, task.runAfter());
    }
  }

  private String version() {
    try {
      return grobid.version();
    } catch (HttpProblem e) {
      if (!e.retryable()) throw e;
      throw new ServiceOutageException("GROBID", clock.instant().plus(OUTAGE_DELAY), e);
    }
  }

  /** Runs GROBID on the stored PDF when this version has no TEI of it yet; true when a new TEI was written. */
  private boolean regrobid(WorkPdf row, String version) {
    String sha = row.sha256();
    boolean open = "OPEN".equals(row.store());
    if (!store.exists(sha, open)) return false; // gone (removed by hand): nothing to read
    if (store.hasTei(sha, open, version) || store.unreadable(sha, open, version)) return false;
    byte[] pdf = store.get(sha, open).orElse(null);
    if (pdf == null) return false;
    byte[] tei;
    try {
      tei = grobid.processFulltext(pdf);
    } catch (HttpProblem e) {
      if (e.retryable()) throw new ServiceOutageException("GROBID", clock.instant().plus(OUTAGE_DELAY), e);
      LOG.info("GROBID {} cannot read the PDF {} of work {}: {}", version, sha, row.workId(), e.getMessage());
      store.markUnreadable(sha, open, version);
      return false;
    }
    store.putTei(sha, open, version, tei);
    // every work that holds the file has a new TEI to take up, not only the one that triggered the run
    for (long id : pdfs.workIdsBySha(sha, row.store())) {
      queue.enqueue(ResolveContentHandler.TYPE, "{\"workId\":" + id + ",\"reprocess\":true}", TaskPriority.REPROCESS,
          "resolve:regrobid:" + id + ":" + version);
    }
    return true;
  }
}

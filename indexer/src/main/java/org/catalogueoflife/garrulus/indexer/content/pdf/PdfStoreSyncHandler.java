package org.catalogueoflife.garrulus.indexer.content.pdf;

import java.util.List;
import java.util.Set;
import org.catalogueoflife.garrulus.indexer.content.LicencePolicy;
import org.catalogueoflife.garrulus.indexer.task.TaskHandler;
import org.catalogueoflife.garrulus.store.content.WorkPdf;
import org.catalogueoflife.garrulus.store.content.WorkPdfMapper;
import org.catalogueoflife.garrulus.store.crawl.CrawlHostMapper;
import org.catalogueoflife.garrulus.store.task.Task;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * {@code PDF_STORE_SYNC}, payload {@code {}}, daily ({@code garrulus.content.pdf.sync-cron}): keeps the two PDF trees in
 * step with the works.
 *
 * <ol>
 *   <li>A row whose store disagrees with the work's current licence (an open licence in the closed store, any other in
 *       the open store) has its file and TEI files moved into the other tree and its {@code store} set. Several works
 *       may share one file (rows of one sha256): while another row in the source store still needs the file it is
 *       <em>copied</em>, and the source drops its copy only with the last row that leaves it.</li>
 *   <li>Closed PDFs on a host that has meanwhile reserved text and data mining ({@code crawl_host.tdm_reserved_at}, a
 *       header, a meta tag or a TDMRep file reserving every path) are deleted with their TEI files and their rows; the
 *       host of the URL asked and of the URL that served the PDF both count, whatever the scheme or port. A file other
 *       CLOSED rows still hold stays.</li>
 * </ol>
 * A missing file is never an error: the row stays as it is (the {@code pdf-closed} folder may have been deleted by hand,
 * an emergency) and the run counts it, one INFO line per run. Idempotent; paged by {@code (work id, sha256)}, so a row
 * that stays mismatched does not hold the next page back.
 */
@Component
public class PdfStoreSyncHandler implements TaskHandler {

  public static final String TYPE = "PDF_STORE_SYNC";
  static final int BATCH = 1000;
  private static final Logger LOG = LoggerFactory.getLogger(PdfStoreSyncHandler.class);

  /** What a run did: rows moved, rows whose file was copied (shared), rows deleted, rows left alone for a missing file. */
  public record Result(int moved, int copied, int deleted, int missing) {
  }

  private final WorkPdfMapper pdfs;
  private final CrawlHostMapper hosts;
  private final PdfStore store;
  private final LicencePolicy policy;

  public PdfStoreSyncHandler(WorkPdfMapper pdfs, CrawlHostMapper hosts, PdfStore store, LicencePolicy policy) {
    this.pdfs = pdfs;
    this.hosts = hosts;
    this.store = store;
    this.policy = policy;
  }

  @Override
  public String type() {
    return TYPE;
  }

  @Override
  public void handle(Task task) {
    Result r = run();
    LOG.info("PDF store sync: {} rows moved, {} copied (file shared), {} deleted (reserved hosts), {} left alone "
        + "because their file is missing", r.moved(), r.copied(), r.deleted(), r.missing());
  }

  Result run() {
    int moved = 0;
    int copied = 0;
    int missing = 0;
    Set<String> open = policy.openCodes();
    long afterWork = 0;
    String afterSha = "";
    while (true) {
      List<WorkPdf> page = pdfs.mismatchedStores(open, afterWork, afterSha, BATCH);
      for (WorkPdf row : page) {
        switch (relocate(row)) {
          case MOVED -> moved++;
          case COPIED -> copied++;
          case MISSING -> missing++;
        }
      }
      if (page.size() < BATCH) break;
      WorkPdf last = page.get(page.size() - 1);
      afterWork = last.workId();
      afterSha = last.sha256();
    }

    int deleted = 0;
    // by host name: a reservation holds for every scheme and port of the host
    List<String> reserved = hosts.tdmReservedHosts().stream().map(PdfStoreSyncHandler::hostName)
        .filter(java.util.Objects::nonNull).distinct().toList();
    if (!reserved.isEmpty()) {
      afterWork = 0;
      afterSha = "";
      while (true) {
        List<WorkPdf> page = pdfs.closedOnHostsPage(reserved, afterWork, afterSha, BATCH);
        for (WorkPdf row : page) {
          if (!store.exists(row.sha256(), false)) {
            missing++;
            continue;
          }
          pdfs.delete(row.workId(), row.sha256());
          if (pdfs.countSha(row.sha256(), "CLOSED") == 0) store.deleteClosed(row.sha256());
          deleted++;
        }
        if (page.size() < BATCH) break;
        WorkPdf last = page.get(page.size() - 1);
        afterWork = last.workId();
        afterSha = last.sha256();
      }
    }
    return new Result(moved, copied, deleted, missing);
  }

  private static @org.jspecify.annotations.Nullable String hostName(String key) {
    try {
      return org.catalogueoflife.garrulus.indexer.http.CrawlPolicy.hostName(java.net.URI.create(key));
    } catch (IllegalArgumentException e) {
      return null;
    }
  }

  private enum Outcome { MOVED, COPIED, MISSING }

  /** Puts the row's file in the tree its work's licence asks for and sets the row's store. */
  private Outcome relocate(WorkPdf row) {
    String sha = row.sha256();
    boolean toOpen = "CLOSED".equals(row.store()); // a closed row is a mismatch because its licence is open
    String target = toOpen ? "OPEN" : "CLOSED";
    if (store.exists(sha, !toOpen)) {
      // another row of the source store still needs the file: keep it there, copy for this row
      boolean shared = pdfs.countSha(sha, row.store()) > 1;
      if (shared) store.copy(sha, toOpen);
      else store.move(sha, toOpen);
      pdfs.setStore(row.workId(), sha, target);
      return shared ? Outcome.COPIED : Outcome.MOVED;
    }
    if (store.exists(sha, toOpen)) {
      // the file already lies where the row now belongs (a work sharing it moved it)
      pdfs.setStore(row.workId(), sha, target);
      return Outcome.MOVED;
    }
    return Outcome.MISSING;
  }
}

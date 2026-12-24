package org.catalogueoflife.garrulus.indexer.licence;

import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import org.catalogueoflife.garrulus.finder.api.FinderJson;
import org.catalogueoflife.garrulus.indexer.content.LicencePolicy;
import org.catalogueoflife.garrulus.indexer.content.ResolveContentHandler;
import org.catalogueoflife.garrulus.indexer.content.pdf.PdfRoute;
import org.catalogueoflife.garrulus.indexer.content.pdf.PdfStoreSyncHandler;
import org.catalogueoflife.garrulus.indexer.content.route.AbstractRoute;
import org.catalogueoflife.garrulus.indexer.content.route.OpenAlexTeiRoute;
import org.catalogueoflife.garrulus.indexer.task.TaskHandler;
import org.catalogueoflife.garrulus.store.blob.BlobStore;
import org.catalogueoflife.garrulus.store.content.Content;
import org.catalogueoflife.garrulus.store.content.ContentMapper;
import org.catalogueoflife.garrulus.store.content.PdfLinkMapper;
import org.catalogueoflife.garrulus.store.content.WorkPdf;
import org.catalogueoflife.garrulus.store.content.WorkPdfLink;
import org.catalogueoflife.garrulus.store.content.WorkPdfMapper;
import org.catalogueoflife.garrulus.store.licence.WorkLicenceMapper;
import org.catalogueoflife.garrulus.store.task.Task;
import org.catalogueoflife.garrulus.store.task.TaskPriority;
import org.catalogueoflife.garrulus.store.task.TaskQueue;
import org.catalogueoflife.garrulus.store.work.Layer;
import org.catalogueoflife.garrulus.store.work.Work;
import org.catalogueoflife.garrulus.store.work.WorkMapper;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;

/**
 * {@code LICENCE_APPLY}, payload {@code {"workIds":[…],"withhold":bool}} (queued by {@code LICENCE_REINTERPRET}, and by
 * a harvest that changed the licence of a work already resolved): computes each work's licence again from its kept values ({@link WorkLicences}) and
 * makes what Garrulus keeps follow it.
 *
 * <ul>
 *   <li>PDF candidates and stored PDFs of a layer take that layer's licence as it reads now (not OpenAlex's, whose
 *       candidates carry their location's licence).</li>
 *   <li>When the work's licence changed, {@code work.license} alone is written, and the content rows the work's licence
 *       governs ({@code OPENALEX_TEI}, {@code ABSTRACT}, and {@code PDF} through {@link LicencePolicy#governing} with
 *       the stored PDF's licence) take the new licence and are kept when it is open. A row no longer kept is not
 *       served at once; its blobs are deleted when no other kept row references them, unless {@code withhold} (a
 *       suspended page: the blobs stay, so a confirmation brings the row back without a fetch); without withhold the
 *       blobs of rows withheld earlier go too, also when the licence did not change (a suspended page removed or
 *       recoded to a closed licence). {@code from}, the reading a changed value gave before, keeps that licence from
 *       being taken for the access layer's ({@link WorkLicences#recompute(List, String, String, String)}). A row kept again
 *       whose blobs are gone, or a work that opens with no full text kept, is fetched again ({@code RESOLVE_CONTENT
 *       {"workId":n,"freeOnly":true}} at REPROCESS; the PDF route converts a PDF it stored without downloading it).
 *   </li>
 *   <li>Each of these rows is decided on its own: one that still carries another licence than the one governing it, or
 *       is kept under a closed one, follows also when {@code work.license} is right already (a harvest wrote it).</li>
 *   <li>A changed work with a stored PDF queues the day's {@code PDF_STORE_SYNC}, which moves the files between the
 *       open and closed trees.</li>
 * </ul>
 * Names, mentions, the index, search documents and alerts are not touched: the licence is in none of them.
 */
@Component
public class LicenceApplyHandler implements TaskHandler {

  public static final String TYPE = "LICENCE_APPLY";
  private static final Logger LOG = LoggerFactory.getLogger(LicenceApplyHandler.class);
  /** The content routes whose licence is the work's (the PDF route's through the stored PDF's). */
  private static final Set<String> GOVERNED = Set.of(OpenAlexTeiRoute.ROUTE, AbstractRoute.ROUTE, PdfRoute.ROUTE);

  private final WorkMapper works;
  private final WorkLicenceMapper workLicences;
  private final ContentMapper contents;
  private final PdfLinkMapper links;
  private final WorkPdfMapper pdfs;
  private final BlobStore blobs;
  private final LicencePolicy policy;
  private final TaskQueue queue;
  private final TransactionTemplate tx;
  private final Clock clock;

  public LicenceApplyHandler(WorkMapper works, WorkLicenceMapper workLicences, ContentMapper contents,
      PdfLinkMapper links, WorkPdfMapper pdfs, BlobStore blobs, LicencePolicy policy, TaskQueue queue,
      TransactionTemplate tx, Clock clock) {
    this.works = works;
    this.workLicences = workLicences;
    this.contents = contents;
    this.links = links;
    this.pdfs = pdfs;
    this.blobs = blobs;
    this.policy = policy;
    this.queue = queue;
    this.tx = tx;
    this.clock = clock;
  }

  @Override
  public String type() {
    return TYPE;
  }

  /** The payload for these works. */
  public static String payload(List<Long> workIds, boolean withhold) {
    return payload(workIds, withhold, null);
  }

  /** The payload for these works after a value's reading changed from {@code from} (see {@link WorkLicences}). */
  public static String payload(List<Long> workIds, boolean withhold, @Nullable String from) {
    var node = FinderJson.mapper().createObjectNode();
    var ids = node.putArray("workIds");
    workIds.forEach(ids::add);
    node.put("withhold", withhold);
    if (from != null) node.put("from", from);
    return node.toString();
  }

  @Override
  public void handle(Task task) throws Exception {
    JsonNode p = FinderJson.mapper().readTree(task.payload());
    boolean withhold = p.path("withhold").asBoolean(false);
    @Nullable String from = p.path("from").asString(null);
    boolean pdfMoved = false;
    int changed = 0;
    for (JsonNode id : p.path("workIds")) {
      Outcome o = apply(id.asLong(), withhold, from);
      if (o.changed()) changed++;
      pdfMoved |= o.pdfMoved();
    }
    if (pdfMoved) {
      queue.enqueue(PdfStoreSyncHandler.TYPE, "{}", TaskPriority.REPROCESS,
          "pdf-store-sync:" + LocalDate.now(clock.withZone(ZoneOffset.UTC)));
    }
    if (changed > 0) LOG.info("{} of {} works took a new licence", changed, p.path("workIds").size());
  }

  private record Outcome(boolean changed, boolean pdfMoved) {
  }

  private Outcome apply(long workId, boolean withhold, @Nullable String from) {
    Work w = works.get(workId);
    if (w == null) return new Outcome(false, false);
    var rows = workLicences.forWork(workId);
    String now = WorkLicences.recompute(rows, w.license(), w.accessLayer(), from);
    Map<Layer, List<String>> byLayer = WorkLicences.byLayer(rows);
    boolean changed = !Objects.equals(now, w.license());
    List<String> unreferenced = new ArrayList<>();
    boolean[] hasPdf = new boolean[1];
    boolean rowChanged = Boolean.TRUE.equals(tx.execute(status -> {
      relicenseLinks(workId, byLayer);
      if (changed) works.setLicense(workId, now);
      List<WorkPdf> stored = pdfs.forWork(workId);
      boolean fullTextKept = false;
      boolean refetch = false;
      boolean moved = false;
      for (Content c : contents.listByWork(workId)) {
        if (!GOVERNED.contains(c.route())) {
          if (Boolean.TRUE.equals(c.retained()) && !AbstractRoute.ROUTE.equals(c.route())) fullTextKept = true;
          continue;
        }
        String gov = PdfRoute.ROUTE.equals(c.route()) ? policy.governing(pdfLicence(stored, c, now), now) : now;
        boolean keep = policy.isOpen(gov);
        boolean was = Boolean.TRUE.equals(c.retained());
        // the work's licence is right already, and so is the row: a harvest may have written the one without the other
        if (!changed && Objects.equals(gov, c.license()) && (keep || !was)) {
          // a row withheld earlier whose closure is now confirmed (also a redelivered task): its blobs go
          if (!keep && !was && !withhold) {
            unreferenced.add(c.rawSha256());
            unreferenced.add(c.docSha256());
          }
          continue;
        }
        moved = true;
        if (!keep) {
          contents.setRetention(c.id(), gov, false);
          if (!withhold) {
            unreferenced.add(c.rawSha256());
            unreferenced.add(c.docSha256());
          }
        } else if (was || (blobs.exists(c.rawSha256()) && blobs.exists(c.docSha256()))) {
          contents.setRetention(c.id(), gov, true);
          if (!AbstractRoute.ROUTE.equals(c.route())) fullTextKept = true;
        } else {
          contents.setRetention(c.id(), gov, false);
          // an abstract is no reason to ask again when the harvest, not a changed reading, opened the work
          if (changed || !AbstractRoute.ROUTE.equals(c.route())) refetch = true;
        }
      }
      if (changed && policy.isOpen(now) && !policy.isOpen(w.license()) && !fullTextKept) refetch = true;
      if (refetch) {
        // in the transaction: a task redelivered after the commit finds the licences unchanged and would not ask again
        queue.enqueue(ResolveContentHandler.TYPE, "{\"workId\":" + workId + ",\"freeOnly\":true}",
            TaskPriority.REPROCESS, "resolve:licence:" + workId);
      }
      hasPdf[0] = !stored.isEmpty();
      return moved;
    }));
    // after the commit; a redelivered task deletes them again (rows not kept under a closed licence, see above)
    for (String sha : new LinkedHashSet<>(unreferenced)) {
      if (sha != null && contents.retainedRefs(sha) == 0) blobs.delete(sha);
    }
    return new Outcome(changed || rowChanged, (changed || rowChanged) && hasPdf[0]);
  }

  /** The licence of the stored PDF a {@code PDF} row was converted from (by URL), else the work's. */
  private static @Nullable String pdfLicence(List<WorkPdf> stored, Content c, @Nullable String work) {
    for (WorkPdf p : stored) {
      if (p.url().equals(c.sourceUrl())) return p.licence() != null ? p.licence() : work;
    }
    return work;
  }

  /**
   * The candidates of each layer (origin = layer name) that keeps values, OpenAlex's aside, whose licence is not what the
   * layer reads now take it, and so do the PDFs stored from them.
   */
  private void relicenseLinks(long workId, Map<Layer, List<String>> byLayer) {
    List<WorkPdfLink> all = null;
    for (var e : byLayer.entrySet()) {
      if (e.getKey() == Layer.OPENALEX) continue;
      String origin = e.getKey().name();
      String to = LicencePolicy.layerLicence(e.getKey(), e.getValue());
      if (all == null) all = links.forWork(workId);
      Set<String> from = new LinkedHashSet<>();
      boolean fromNull = false;
      for (WorkPdfLink l : all) {
        if (!origin.equals(l.origin()) || Objects.equals(l.licence(), to)) continue;
        if (l.licence() == null) fromNull = true;
        else from.add(l.licence());
      }
      for (String f : from) {
        links.relicense(workId, origin, f, to);
        pdfs.relicense(workId, origin, f, to);
      }
      if (fromNull) {
        links.relicense(workId, origin, null, to);
        pdfs.relicense(workId, origin, null, to);
      }
    }
  }
}

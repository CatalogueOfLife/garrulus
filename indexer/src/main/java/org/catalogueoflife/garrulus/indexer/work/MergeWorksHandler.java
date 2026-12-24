package org.catalogueoflife.garrulus.indexer.work;

import org.catalogueoflife.garrulus.finder.api.FinderJson;
import org.catalogueoflife.garrulus.indexer.harvest.WorksPager;
import org.catalogueoflife.garrulus.indexer.task.TaskHandler;
import org.catalogueoflife.garrulus.store.account.HitMapper;
import org.catalogueoflife.garrulus.store.content.ContentMapper;
import org.catalogueoflife.garrulus.indexer.content.pdf.PdfStore;
import org.catalogueoflife.garrulus.store.content.PdfLinkMapper;
import org.catalogueoflife.garrulus.store.content.WorkPdf;
import org.catalogueoflife.garrulus.store.content.WorkPdfMapper;
import org.catalogueoflife.garrulus.indexer.lang.LanguageService;
import org.catalogueoflife.garrulus.store.ident.WorkIdentifierMapper;
import org.catalogueoflife.garrulus.store.lang.LanguageEvidenceMapper;
import org.catalogueoflife.garrulus.store.lang.WorkTextMapper;
import org.catalogueoflife.garrulus.store.ident.WorkSightingMapper;
import org.catalogueoflife.garrulus.store.task.Task;
import org.catalogueoflife.garrulus.store.task.TaskPriority;
import org.catalogueoflife.garrulus.store.task.TaskQueue;
import org.catalogueoflife.garrulus.store.work.Layer;
import org.catalogueoflife.garrulus.store.work.Work;
import org.catalogueoflife.garrulus.store.licence.WorkLicenceMapper;
import org.catalogueoflife.garrulus.store.work.WorkMapper;
import org.catalogueoflife.garrulus.store.work.WorkMerger;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;

/**
 * {@code MERGE_WORKS}, payload {@code {"survivor":min,"other":max}}: two rows turned out to be the same article. In one
 * transaction (both rows locked, older first) the younger is merged into the older with {@link WorkMerger} (the
 * younger's meta layer is its layer, BLR when unknown), its identifiers, sightings, content rows, PDF links, stored PDFs (not a
 * closed one whose file is gone, nor its link) and hits move over
 * (a route, layer or (subscription, kind) the survivor has already is dropped, so nobody is notified twice) and the
 * younger is deleted, its mentions with it. When content moved or the survivor's abstract changed (and it is past
 * DISCOVERED), its text level and document may differ: RESOLVE_CONTENT, free routes only, at REPROCESS (key
 * {@code merge-content:<survivor>:<other>}, this task's run_after), which recomputes the level and names the work
 * again when its document changed. A survivor still DISCOVERED gets the same task when the younger was past DISCOVERED, or
 * when it came with the backfill and the younger did not: its own chain may wait for months. The younger's language
 * evidence and text versions move too (a signal the survivor has already is dropped) and the survivor's language is
 * decided again. A missing work (already merged) is a no-op; two different DOIs are never merged.
 * Idempotent.
 */
@Component
public class MergeWorksHandler implements TaskHandler {

  private static final Logger LOG = LoggerFactory.getLogger(MergeWorksHandler.class);

  private final WorkMapper works;
  private final WorkIdentifierMapper identifiers;
  private final WorkSightingMapper sightings;
  private final ContentMapper contents;
  private final PdfLinkMapper pdfLinks;
  private final WorkPdfMapper pdfs;
  private final PdfStore pdfStore;
  private final HitMapper hits;
  private final TaskQueue queue;
  private final TransactionTemplate tx;
  private final LanguageEvidenceMapper evidence;
  private final WorkTextMapper texts;
  private final LanguageService languages;
  private final WorkLicenceMapper workLicences;

  public MergeWorksHandler(WorkMapper works, WorkIdentifierMapper identifiers, WorkSightingMapper sightings,
      ContentMapper contents, HitMapper hits, TaskQueue queue, TransactionTemplate tx, LanguageEvidenceMapper evidence,
      WorkTextMapper texts, LanguageService languages, PdfLinkMapper pdfLinks, WorkPdfMapper pdfs, PdfStore pdfStore,
      WorkLicenceMapper workLicences) {
    this.workLicences = workLicences;
    this.evidence = evidence;
    this.texts = texts;
    this.languages = languages;
    this.works = works;
    this.identifiers = identifiers;
    this.sightings = sightings;
    this.contents = contents;
    this.pdfLinks = pdfLinks;
    this.pdfs = pdfs;
    this.pdfStore = pdfStore;
    this.hits = hits;
    this.queue = queue;
    this.tx = tx;
  }

  @Override
  public String type() {
    return WorksPager.MERGE_WORKS;
  }

  @Override
  public void handle(Task task) throws Exception {
    JsonNode p = FinderJson.mapper().readTree(task.payload());
    long a = p.path("survivor").asLong();
    long b = p.path("other").asLong();
    long survivorId = Math.min(a, b);
    long otherId = Math.max(a, b);
    if (survivorId == otherId) return;
    tx.executeWithoutResult(status -> merge(survivorId, otherId, task));
  }

  private void merge(long survivorId, long otherId, Task task) {
    Work survivor = works.findForUpdate(survivorId); // id order: no deadlock with a concurrent upsert
    Work other = works.findForUpdate(otherId);
    if (survivor == null || other == null) {
      LOG.info("Merge of works {} and {}: nothing to do, a row is gone", survivorId, otherId);
      return;
    }
    if (survivor.doi() != null && other.doi() != null && !survivor.doi().equalsIgnoreCase(other.doi())) {
      LOG.warn("Not merging works {} (DOI {}) and {} (DOI {}): the DOIs differ", survivorId, survivor.doi(), otherId,
          other.doi());
      return;
    }
    Layer layer = other.metaLayer() == null ? Layer.BLR : Layer.valueOf(other.metaLayer());
    WorkMerger.Merged merged = WorkMerger.merge(survivor, other, layer);
    int ids = identifiers.moveAll(otherId, survivorId);
    int sights = sightings.moveAll(otherId, survivorId);
    workLicences.moveWork(otherId, survivorId); // a layer's values the survivor has win, as its sighting does
    int moved = contents.moveContents(otherId, survivorId);
    // a closed PDF of the younger whose file was removed by hand is not moved, nor its candidate: on the survivor it
    // would stop every later PDF fetch (a closed PDF that is gone is never fetched again)
    for (WorkPdf gone : pdfs.forWork(otherId)) {
      if ("CLOSED".equals(gone.store()) && !pdfStore.exists(gone.sha256(), false)) {
        pdfs.delete(otherId, gone.sha256());
        pdfLinks.delete(otherId, gone.url());
      }
    }
    int movedLinks = pdfLinks.moveAll(otherId, survivorId); // a URL or sha256 the survivor has is dropped
    int movedPdfs = pdfs.moveAll(otherId, survivorId);
    int movedHits = hits.moveHits(otherId, survivorId);
    evidence.moveAll(otherId, survivorId); // evidence and text versions the survivor lacks; the decision follows below
    texts.moveAll(otherId, survivorId);
    works.deleteWork(otherId); // frees its DOI and OpenAlex id for the survivor
    if (merged.changed()) works.updateMerged(merged.work());
    languages.decide(survivorId);
    Work after = merged.work();
    boolean abstractChanged = !java.util.Objects.equals(survivor.abstractText(), after.abstractText())
        || !java.util.Objects.equals(survivor.abstractJats(), after.abstractJats())
        || !java.util.Objects.equals(survivor.abstractSource(), after.abstractSource())
        || !java.util.Objects.equals(survivor.abstractJatsSource(), after.abstractJatsSource());
    boolean resolved = survivor.state() != null && !"DISCOVERED".equals(survivor.state());
    // a survivor still DISCOVERED is named by its own RESOLVE_CONTENT -> FIND_NAMES chain, unless that chain waits behind
    // the whole backfill and the younger was named already or on its way there as new literature
    boolean ahead = other.state() != null && !"DISCOVERED".equals(other.state())
        || "BACKFILL".equals(survivor.origin()) && !"BACKFILL".equals(other.origin());
    if (resolved ? moved > 0 || abstractChanged : ahead) {
      // the text level decides the document the finder reads: RESOLVE_CONTENT recomputes it from the content rows
      // (moved full text counts), fetches closed full text again (its spool entry was keyed by the younger) and
      // enqueues FIND_NAMES when the document differs from the one named
      WorksPager.enqueueReresolve(queue, survivorId, TaskPriority.REPROCESS, "merge-content:" + survivorId + ":" + otherId,
          task.runAfter());
    }
    LOG.info("Merged work {} into {}: {} identifiers, {} sightings, {} content rows, {} PDF links, {} PDFs, {} hits moved",
        otherId, survivorId, ids, sights, moved, movedLinks, movedPdfs, movedHits);
  }
}

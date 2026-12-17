package org.catalogueoflife.garrulus.indexer.licence;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.catalogueoflife.garrulus.finder.api.FinderJson;
import org.catalogueoflife.garrulus.indexer.crossref.CrossrefClient;
import org.catalogueoflife.garrulus.indexer.link.DoiBatching;
import org.catalogueoflife.garrulus.indexer.task.TaskHandler;
import org.catalogueoflife.garrulus.store.licence.WorkLicenceMapper;
import org.catalogueoflife.garrulus.store.task.Task;
import org.catalogueoflife.garrulus.store.task.TaskPriority;
import org.catalogueoflife.garrulus.store.task.TaskQueue;
import org.catalogueoflife.garrulus.store.work.Layer;
import org.catalogueoflife.garrulus.store.work.Work;
import org.catalogueoflife.garrulus.store.work.WorkMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;

/**
 * {@code LICENCE_BACKFILL}, payload {@code {"afterId":0,"batch":100}} (admin only, BACKGROUND; runs only with the
 * go-ahead after the deploy): gives the works stored before licence values were kept their {@code CROSSREF} values.
 * Per batch of works in id order (those without a DOI skipped) it asks Crossref for their licences
 * ({@code /works?filter=doi:…&select=DOI,license}, one request through the polite pool), keeps the values
 * ({@link LicenceValues}) and queues {@code LICENCE_APPLY} for the works whose licence they change; then the next batch.
 * Other layers fill their values on their next harvest.
 */
@Component
public class LicenceBackfillHandler implements TaskHandler {

  public static final String TYPE = "LICENCE_BACKFILL";
  static final int MAX_BATCH = 100;
  private static final Logger LOG = LoggerFactory.getLogger(LicenceBackfillHandler.class);

  private final WorkMapper works;
  private final CrossrefClient crossref;
  private final LicenceValues licenceValues;
  private final WorkLicenceMapper workLicences;
  private final TaskQueue queue;

  public LicenceBackfillHandler(WorkMapper works, CrossrefClient crossref, LicenceValues licenceValues,
      WorkLicenceMapper workLicences, TaskQueue queue) {
    this.works = works;
    this.crossref = crossref;
    this.licenceValues = licenceValues;
    this.workLicences = workLicences;
    this.queue = queue;
  }

  @Override
  public String type() {
    return TYPE;
  }

  @Override
  public void handle(Task task) throws Exception {
    JsonNode p = FinderJson.mapper().readTree(task.payload());
    long afterId = p.path("afterId").asLong(0);
    int batch = Math.max(1, Math.min(MAX_BATCH, p.path("batch").asInt(MAX_BATCH)));
    List<Work> list = works.listAfter(afterId, batch);
    if (list.isEmpty()) {
      LOG.info("Licence backfill done after work {}", afterId);
      return;
    }
    List<String> dois = list.stream().map(Work::doi).filter(Objects::nonNull).distinct().toList();
    Map<String, List<String>> found = new HashMap<>();
    DoiBatching.each(dois, crossref::licences).forEach(found::putAll);
    Instant now = Instant.now();
    List<Long> changed = new ArrayList<>();
    for (Work w : list) {
      if (w.doi() == null) continue;
      List<String> values = found.get(DoiBatching.key(w.doi()));
      if (values == null) continue; // Crossref does not know the DOI
      licenceValues.record(w.id(), Layer.CROSSREF, values, now);
      String licence = WorkLicences.recompute(workLicences.forWork(w.id()), w.license(), w.accessLayer());
      if (!Objects.equals(licence, w.license())) changed.add(w.id());
    }
    long last = list.getLast().id();
    if (!changed.isEmpty()) {
      queue.enqueue(LicenceApplyHandler.TYPE, LicenceApplyHandler.payload(changed, false), TaskPriority.BACKGROUND,
          "licence-apply:backfill:" + afterId);
    }
    queue.enqueue(TYPE, FinderJson.mapper().createObjectNode().put("afterId", last).put("batch", batch).toString(),
        TaskPriority.BACKGROUND, "licence-backfill:" + last);
    LOG.info("Licence backfill: works {} to {}, {} with a DOI Crossref knows, {} to apply", afterId + 1, last,
        found.size(), changed.size());
  }
}

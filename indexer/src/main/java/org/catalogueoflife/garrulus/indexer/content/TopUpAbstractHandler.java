package org.catalogueoflife.garrulus.indexer.content;

import org.catalogueoflife.garrulus.finder.api.FinderJson;
import org.catalogueoflife.garrulus.indexer.content.route.AbstractRoute;
import org.catalogueoflife.garrulus.indexer.content.topup.AbstractTopUps;
import org.catalogueoflife.garrulus.indexer.task.TaskHandler;
import org.catalogueoflife.garrulus.store.source.Source;
import org.catalogueoflife.garrulus.store.source.SourceMapper;
import org.catalogueoflife.garrulus.store.task.Task;
import org.catalogueoflife.garrulus.store.work.Work;
import org.catalogueoflife.garrulus.store.work.WorkMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * {@code TOP_UP_ABSTRACT}, payload {@code {"workId":n}} (key {@code topup:<id>}, queued by {@code RESOLVE_CONTENT} at its
 * own priority and run_after): asks the slow abstract services (CiNii) about a work of the history that has no abstract
 * yet ({@link AbstractTopUps#runLater}). An abstract found is stored as {@code RESOLVE_CONTENT} would, which queues
 * FIND_NAMES ({@link ResolveContentHandler#takeUpAbstract}). How many run at once is capped
 * ({@code garrulus.indexer.type-limits}): the service takes one request at a time, more would only hold workers.
 *
 * <p>The service down: the task waits without using an attempt. Its key refused: the task ends, nothing is remembered.
 * Run again after its abstract was stored but not taken up, it takes it up.
 */
@Component
public class TopUpAbstractHandler implements TaskHandler {

  public static final String TYPE = "TOP_UP_ABSTRACT";
  /** The start of its dedup key, followed by the work's id. */
  public static final String KEY = "topup:";
  private static final Logger LOG = LoggerFactory.getLogger(TopUpAbstractHandler.class);

  private final AbstractTopUps topUps;
  private final ResolveContentHandler resolve;
  private final WorkMapper works;
  private final SourceMapper sources;

  public TopUpAbstractHandler(AbstractTopUps topUps, ResolveContentHandler resolve, WorkMapper works,
      SourceMapper sources) {
    this.topUps = topUps;
    this.resolve = resolve;
    this.works = works;
    this.sources = sources;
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
      LOG.info("TOP_UP_ABSTRACT for unknown work {} (merged or deleted meanwhile)", workId);
      return;
    }
    Source source = work.sourceId() == null ? null : sources.get(work.sourceId());
    boolean changed = topUps.runLater(work, source).changed();
    if (!changed && !AbstractRoute.hasAbstract(work)) return; // one it has may be from a run that ended before the next step
    Work now = works.get(workId); // with the abstract just stored
    if (now != null) resolve.takeUpAbstract(task, now);
  }
}

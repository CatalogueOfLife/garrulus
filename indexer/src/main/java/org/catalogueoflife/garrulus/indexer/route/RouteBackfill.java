package org.catalogueoflife.garrulus.indexer.route;

import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import org.catalogueoflife.garrulus.finder.api.FinderJson;
import org.catalogueoflife.garrulus.indexer.layer.LayerHarvestHandler;
import org.catalogueoflife.garrulus.indexer.layer.LayerMode;
import org.catalogueoflife.garrulus.indexer.layer.crossref.CrossrefHistoryLayer;
import org.catalogueoflife.garrulus.indexer.layer.crossref.HarvestCrossrefHistoryHandler;
import org.catalogueoflife.garrulus.indexer.source.GoneSource;
import org.catalogueoflife.garrulus.indexer.task.TaskHandler;
import org.catalogueoflife.garrulus.store.route.SourceRoute;
import org.catalogueoflife.garrulus.store.route.SourceRouteMapper;
import org.catalogueoflife.garrulus.store.source.Source;
import org.catalogueoflife.garrulus.store.source.SourceMapper;
import org.catalogueoflife.garrulus.store.task.Task;
import org.catalogueoflife.garrulus.store.task.TaskMapper;
import org.catalogueoflife.garrulus.store.task.TaskPriority;
import org.catalogueoflife.garrulus.store.task.TaskQueue;
import org.catalogueoflife.garrulus.store.work.Layer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;

/**
 * The history of a journal back to {@code garrulus.first-year} (2000) through its own routes, at {@code BACKFILL}
 * priority, from 1 January of that year to {@value RouteLifecycle#ONBOARDING_DAYS} days before today (the onboarding pass
 * covers the rest); works get origin {@code BACKFILL}.
 *
 * <ul>
 *   <li>Per ACTIVE route a {@code HARVEST_<layer>} job in {@code BACKFILL} mode, key {@code route-backfill:<routeId>},
 *   unless the route was backfilled before ({@code backfilled_at}).</li>
 *   <li>{@code HARVEST_CROSSREF_HISTORY} by the journal's ISSNs, key {@code route-backfill:crossref:<sourceId>}, unless
 *   it ran to its end before ({@code source.crossref_history_at}).</li>
 *   <li>A job with a QUEUED or RUNNING page (its first page or any continuation) is never started a second time.</li>
 * </ul>
 *
 * {@link RouteLifecycle} starts it for journals without an OpenAlex id. {@code ROUTE_BACKFILL}
 * ({@code {"sourceId":n,"force":false}}) is the admin entry for any journal; {@code "force":true} reads backfilled
 * routes and a read Crossref history again (still never in parallel to a running one).
 */
@Component
public class RouteBackfill implements TaskHandler {

  public static final String TYPE = "ROUTE_BACKFILL";
  private static final Logger LOG = LoggerFactory.getLogger(RouteBackfill.class);

  private final SourceRouteMapper routes;
  private final SourceMapper sources;
  private final TaskQueue queue;
  private final TaskMapper tasks;
  private final Clock clock;
  private final int firstYear;

  public RouteBackfill(SourceRouteMapper routes, SourceMapper sources, TaskQueue queue, TaskMapper tasks,
      Clock clock, @Value("${garrulus.first-year:2000}") int firstYear) {
    this.firstYear = firstYear;
    this.routes = routes;
    this.sources = sources;
    this.queue = queue;
    this.tasks = tasks;
    this.clock = clock;
  }

  @Override
  public String type() {
    return TYPE;
  }

  @Override
  public void handle(Task task) {
    JsonNode p = FinderJson.mapper().readTree(task.payload());
    long sourceId = p.path("sourceId").asLong(0);
    if (sourceId == 0) throw new IllegalArgumentException(TYPE + " needs a sourceId: " + task.payload());
    if (sources.get(sourceId) == null) { // merged into another journal or deleted since the task was queued
      GoneSource.log(LOG, sources, TYPE, sourceId);
      return;
    }
    enqueue(sourceId, p.path("force").asBoolean(false));
  }

  /** The automatic backfill: what was not read before. */
  public void enqueue(long sourceId) {
    enqueue(sourceId, false);
  }

  public void enqueue(long sourceId, boolean force) {
    Source source = sources.get(sourceId);
    if (source == null) throw new IllegalArgumentException("Unknown source " + sourceId);
    if ("CEASED".equals(source.publicationStatus())) {
      LOG.info("Route backfill of source {} ({}) skipped: the journal has ceased publication", sourceId, source.title());
      return;
    }
    LocalDate from = LocalDate.of(firstYear, 1, 1);
    LocalDate until = LocalDate.now(clock.withZone(ZoneOffset.UTC)).minusDays(RouteLifecycle.ONBOARDING_DAYS);
    int n = 0;
    for (SourceRoute r : routes.forSource(sourceId)) {
      if (queueRoute(r, from, until, force)) n++;
    }
    boolean crossref = !CrossrefHistoryLayer.issns(source).isEmpty()
        && (force || sources.crossrefHistoryDone(sourceId) == null)
        && !running(HarvestCrossrefHistoryHandler.TYPE, "s" + sourceId);
    if (crossref) {
      queue.enqueue(HarvestCrossrefHistoryHandler.TYPE, LayerHarvestHandler.firstPayload("s" + sourceId, null,
          List.of(sourceId), from, until, LayerMode.BACKFILL), TaskPriority.BACKFILL,
          "route-backfill:crossref:" + sourceId);
    }
    LOG.info("Route backfill of source {} from {} to {}: {} routes{}", sourceId, from, until, n,
        crossref ? " and the Crossref history" : "");
  }

  /**
   * The backfill of one route only ({@link RouteLifecycle} for a route whose journal OpenAlex has: a ZOBODAT route is
   * backfilled whatever OpenAlex holds, and nothing else of the journal is). Same rules as {@link #enqueue(long)}: an
   * ACTIVE route not backfilled before, of a journal that has not ceased, not while a pass of it is queued or running.
   */
  public void enqueueRoute(long routeId) {
    SourceRoute r = routes.get(routeId);
    if (r == null || r.sourceId() == null) return;
    Source source = sources.get(r.sourceId());
    if (source == null || "CEASED".equals(source.publicationStatus())) {
      LOG.info("Route backfill of route {} skipped: the journal is gone or has ceased publication", routeId);
      return;
    }
    LocalDate from = LocalDate.of(firstYear, 1, 1);
    LocalDate until = LocalDate.now(clock.withZone(ZoneOffset.UTC)).minusDays(RouteLifecycle.ONBOARDING_DAYS);
    queueRoute(r, from, until, false);
  }

  /** Queues the backfill of the route when it is due; true when it did. */
  private boolean queueRoute(SourceRoute r, LocalDate from, LocalDate until, boolean force) {
    if (!"ACTIVE".equals(r.status()) || (r.backfilledAt() != null && !force)) return false;
    Layer layer;
    try {
      layer = Layer.valueOf(r.layer());
    } catch (IllegalArgumentException e) {
      LOG.warn("Route {} has the unknown layer {}; not backfilled", r.id(), r.layer());
      return false;
    }
    if (running("HARVEST_" + layer.name(), "r" + r.id())) {
      LOG.info("Route {} is being backfilled already", r.id());
      return false;
    }
    queue.enqueue("HARVEST_" + layer.name(), LayerHarvestHandler.firstPayload("r" + r.id(), r.id(),
        List.of(r.sourceId()), from, until, LayerMode.BACKFILL), TaskPriority.BACKFILL, "route-backfill:" + r.id());
    return true;
  }

  /** Whether a page of the job (first or continuation) is QUEUED or RUNNING. */
  private boolean running(String type, String scope) {
    return tasks.countLiveJob(type, scope, LayerMode.BACKFILL.name()) > 0;
  }
}

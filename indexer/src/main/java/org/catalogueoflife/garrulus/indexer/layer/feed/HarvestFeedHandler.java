package org.catalogueoflife.garrulus.indexer.layer.feed;

import java.time.Clock;
import org.catalogueoflife.garrulus.finder.api.FinderJson;
import org.catalogueoflife.garrulus.indexer.harvest.HarvestOutage;
import org.catalogueoflife.garrulus.indexer.http.CrawlRefused;
import org.catalogueoflife.garrulus.indexer.layer.HarvestLayer;
import org.catalogueoflife.garrulus.indexer.layer.LayerHarvestHandler;
import org.catalogueoflife.garrulus.indexer.layer.LayerJob;
import org.catalogueoflife.garrulus.indexer.layer.LayerWriter;
import org.catalogueoflife.garrulus.indexer.layer.NotAFeedException;
import org.catalogueoflife.garrulus.indexer.route.RouteLifecycle;
import org.catalogueoflife.garrulus.store.harvest.HarvestRunMapper;
import org.catalogueoflife.garrulus.store.route.SourceRouteMapper;
import org.catalogueoflife.garrulus.store.source.SourceMapper;
import org.catalogueoflife.garrulus.store.task.Task;
import org.catalogueoflife.garrulus.store.task.TaskQueue;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;

/**
 * {@code HARVEST_FEED}. A feed URL that answers with something other than a feed (an HTML error page with status 200),
 * one that robots.txt disallows and one whose site opted out of search ({@code search=no}) mark the route BROKEN with
 * the reason; the task ends DONE and its run stays FAILED. An unreadable robots.txt and network errors stay outages and
 * defer the page.
 */
@Component
public class HarvestFeedHandler extends LayerHarvestHandler {

  private static final Logger LOG = LoggerFactory.getLogger(HarvestFeedHandler.class);

  private final FeedLayer layer;
  private final RouteLifecycle lifecycle;
  private final SourceRouteMapper routes;

  public HarvestFeedHandler(LayerWriter writer, TaskQueue queue, HarvestRunMapper runs, SourceRouteMapper routes,
      SourceMapper sources, HarvestOutage outage, Clock clock, Environment env, FeedLayer layer,
      RouteLifecycle lifecycle) {
    super(writer, queue, runs, routes, sources, outage, clock, env);
    this.layer = layer;
    this.lifecycle = lifecycle;
    this.routes = routes;
  }

  @Override
  protected HarvestLayer layer() {
    return layer;
  }

  /** The route's lifecycle: ACTIVE after its onboarding pass, backfilled after its (empty) backfill. */
  @Override
  protected void lastPage(LayerJob job) {
    lifecycle.lastPage(job);
  }

  @Override
  public void handle(Task task) throws Exception {
    try {
      super.handle(task);
    } catch (NotAFeedException e) {
      broken(task, e);
    } catch (CrawlRefused e) {
      if (e.reason() == CrawlRefused.Reason.ROBOTS_UNAVAILABLE) throw e;
      broken(task, e);
    }
  }

  private void broken(Task task, Exception e) throws Exception {
    JsonNode p = FinderJson.mapper().readTree(task.payload());
    if (!p.hasNonNull("routeId")) throw e;
    long routeId = p.path("routeId").asLong();
    routes.setStatus(routeId, "BROKEN", e.getMessage());
    LOG.warn("Feed route {}: {}; the route is BROKEN", routeId, e.getMessage());
  }
}

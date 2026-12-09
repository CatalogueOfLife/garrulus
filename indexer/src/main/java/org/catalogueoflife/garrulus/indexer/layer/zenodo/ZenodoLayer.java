package org.catalogueoflife.garrulus.indexer.layer.zenodo;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import org.catalogueoflife.garrulus.finder.api.FinderJson;
import org.catalogueoflife.garrulus.indexer.http.PoliteHttp;
import org.catalogueoflife.garrulus.indexer.layer.HarvestLayer;
import org.catalogueoflife.garrulus.indexer.layer.HarvestedWork;
import org.catalogueoflife.garrulus.indexer.layer.LayerJob;
import org.catalogueoflife.garrulus.indexer.layer.LayerPage;
import org.catalogueoflife.garrulus.indexer.layer.blr.ZenodoClient;
import org.catalogueoflife.garrulus.indexer.task.NonRetryableTaskException;
import org.catalogueoflife.garrulus.store.route.SourceRoute;
import org.catalogueoflife.garrulus.store.route.SourceRouteMapper;
import org.catalogueoflife.garrulus.store.work.Layer;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;

/**
 * The Zenodo layer: journals that publish on Zenodo, one route per journal. The route config is
 * {@code {"community":"zoonova"}}, {@code {"journalTitle":"Basteria"}} or both (an AND); the job reads the article
 * records created in its window, newest first, 25 to a page ({@link ZenodoClient#articles}). The position is the page
 * number. A community Zenodo does not know is a failure that no retry fixes: the task is DEAD at once and the route
 * BROKEN ({@code /api/records?communities=} would silently answer every record of Zenodo, the layer never uses it).
 * Zenodo pages no further than {@value #MAX_RESULTS} results: a job that reaches the cap ends with a WARN naming the
 * route (the sets of a journal route are far below it).
 */
@Component
public class ZenodoLayer implements HarvestLayer {

  /** Zenodo answers 400 for a page whose last result would lie past this. */
  static final int MAX_RESULTS = 10_000;
  private static final Logger LOG = LoggerFactory.getLogger(ZenodoLayer.class);

  private final ZenodoClient client;
  private final SourceRouteMapper routes;

  public ZenodoLayer(PoliteHttp http, SourceRouteMapper routes,
      @Value("${garrulus.zenodo.base-url:https://zenodo.org}") String baseUrl) {
    this.client = new ZenodoClient(http, baseUrl);
    this.routes = routes;
  }

  @Override
  public Layer layer() {
    return Layer.ZENODO;
  }

  @Override
  public LayerPage page(LayerJob job, @Nullable String position) {
    if (job.routeId() == null) throw new IllegalArgumentException("A Zenodo harvest needs a route");
    SourceRoute route = routes.get(job.routeId());
    if (route == null) throw new IllegalArgumentException("Unknown route " + job.routeId());
    JsonNode cfg = FinderJson.mapper().readTree(route.config());
    String community = text(cfg, "community");
    String journalTitle = text(cfg, "journalTitle");
    if (community == null && journalTitle == null) {
      throw new IllegalArgumentException("Zenodo route " + route.id() + " needs a community or a journalTitle");
    }
    int pageNo = position == null ? 1 : Integer.parseInt(position);
    LocalDate until = job.until();
    ZenodoClient.ZenodoPage page;
    try {
      page = client.articles(community, journalTitle, job.from(), until, pageNo);
    } catch (ZenodoClient.UnknownCommunity e) {
      throw new NonRetryableTaskException(e.getMessage());
    }
    List<HarvestedWork> works = new ArrayList<>();
    int skipped = 0;
    for (JsonNode r : page.records()) {
      HarvestedWork hw = ZenodoRecords.toHarvested(r, route.sourceId());
      if (hw == null) skipped++;
      else works.add(hw);
    }
    String next = null;
    if (page.hasNext()) {
      if ((long) pageNo * ZenodoClient.PAGE_SIZE < MAX_RESULTS) {
        next = String.valueOf(pageNo + 1);
      } else {
        LOG.warn("Zenodo route {} has more than {} records in its window ({} to {}): the rest is not read", route.id(),
            MAX_RESULTS, job.from(), until == null ? "now" : until);
      }
    }
    return new LayerPage(works, next, 1, skipped);
  }

  private static @Nullable String text(JsonNode n, String field) {
    JsonNode v = n.path(field);
    if (v.isMissingNode() || v.isNull()) return null;
    String s = v.asString().strip();
    return s.isEmpty() ? null : s;
  }
}

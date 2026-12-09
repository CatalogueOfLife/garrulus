package org.catalogueoflife.garrulus.indexer.layer.datacite;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import org.catalogueoflife.garrulus.finder.api.FinderJson;
import org.catalogueoflife.garrulus.indexer.http.PoliteHttp;
import org.catalogueoflife.garrulus.indexer.layer.HarvestLayer;
import org.catalogueoflife.garrulus.indexer.layer.HarvestedWork;
import org.catalogueoflife.garrulus.indexer.layer.LayerJob;
import org.catalogueoflife.garrulus.indexer.layer.LayerPage;
import org.catalogueoflife.garrulus.indexer.task.NonRetryableTaskException;
import org.catalogueoflife.garrulus.store.route.SourceRoute;
import org.catalogueoflife.garrulus.store.route.SourceRouteMapper;
import org.catalogueoflife.garrulus.store.work.Layer;
import org.jspecify.annotations.Nullable;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;

/**
 * The DataCite layer: journals whose DOIs are registered with DataCite, one route per journal. The route config is
 * {@code {"prefix":"10.48716"}} or {@code {"client":"shf.croaa"}} (exactly one), with the optional {@code query}
 * (DataCite's query string, ANDed with the window), {@code types} ({@code resourceTypeGeneral} values kept, default
 * {@code JournalArticle} and {@code Text}) and {@code urlHost} (a prefix shared by several journals: keep only the
 * records whose landing page is on that host or a subdomain, {@link DataCiteRecords}). The job reads the DOIs updated
 * in its window ({@link DataCiteClient#page}); the position is DataCite's cursor (null: the first page).
 *
 * <p>Cursor paging has no limit on the number of results, so, unlike Zenodo, a large window is never cut by date. The
 * cursor DataCite hands out stands for a position in creation order and nothing else: the filter is sent again with
 * every page.
 */
@Component
public class DataCiteLayer implements HarvestLayer {

  private final DataCiteClient client;
  private final SourceRouteMapper routes;

  public DataCiteLayer(PoliteHttp http, SourceRouteMapper routes,
      @Value("${garrulus.datacite.base-url:https://api.datacite.org}") String baseUrl) {
    this.client = new DataCiteClient(http, baseUrl);
    this.routes = routes;
  }

  @Override
  public Layer layer() {
    return Layer.DATACITE;
  }

  /** What is wrong with a route config, or null: exactly one valid {@code prefix} or {@code client} is needed. */
  public static @Nullable String problem(JsonNode cfg) {
    String prefix = text(cfg, "prefix");
    String clientId = text(cfg, "client");
    if (prefix == null && clientId == null) return "prefix or client is needed in the route config";
    if (prefix != null && clientId != null) return "only one of prefix and client is allowed in the route config";
    if (prefix != null && !DataCiteClient.validPrefix(prefix)) return "invalid DOI prefix " + prefix;
    if (clientId != null && !DataCiteClient.validClient(clientId)) return "invalid DataCite client " + clientId;
    return null;
  }

  @Override
  public LayerPage page(LayerJob job, @Nullable String position) {
    if (job.routeId() == null) throw new IllegalArgumentException("A DataCite harvest needs a route");
    SourceRoute route = routes.get(job.routeId());
    if (route == null) throw new IllegalArgumentException("Unknown route " + job.routeId());
    JsonNode cfg = FinderJson.mapper().readTree(route.config());
    String problem = problem(cfg);
    if (problem != null) throw new NonRetryableTaskException("DataCite route " + route.id() + ": " + problem);
    Set<String> types = DataCiteRecords.types(cfg);
    String urlHost = text(cfg, "urlHost");
    DataCiteClient.DataCitePage page;
    try {
      page = client.page(text(cfg, "prefix"), text(cfg, "client"), text(cfg, "query"), job.from(), job.until(),
          position == null ? DataCiteClient.FIRST_CURSOR : position, DataCiteClient.PAGE_SIZE);
    } catch (DataCiteClient.RefusedLink e) {
      throw new NonRetryableTaskException(e.getMessage());
    }
    List<HarvestedWork> works = new ArrayList<>();
    int skipped = 0;
    for (JsonNode r : page.records()) {
      HarvestedWork hw = DataCiteRecords.toHarvested(r, route.sourceId(), types, urlHost);
      if (hw == null) skipped++;
      else works.add(hw);
    }
    return new LayerPage(works, page.nextCursor(), 1, skipped);
  }

  static @Nullable String text(JsonNode n, String field) {
    JsonNode v = n.path(field);
    if (v.isMissingNode() || v.isNull()) return null;
    String s = v.asString().strip();
    return s.isEmpty() ? null : s;
  }
}

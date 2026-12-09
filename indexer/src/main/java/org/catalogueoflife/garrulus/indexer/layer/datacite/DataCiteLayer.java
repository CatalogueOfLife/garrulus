package org.catalogueoflife.garrulus.indexer.layer.datacite;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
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
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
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
 * every page, whatever the next link carries.
 *
 * <p>A next cursor that does not move forward ends the job as the last page (WARN): one equal to the cursor just sent
 * would be dropped as a duplicate of the running task and leave the run RUNNING for good, one that goes back would loop.
 * DataCite's cursors are base64url of {@code <created epoch ms>,<doi>}; when both decode, the next must be greater in
 * that order ({@link #advances}); a cursor that does not decode is followed.
 */
@Component
public class DataCiteLayer implements HarvestLayer {

  private static final Logger LOG = LoggerFactory.getLogger(DataCiteLayer.class);
  private static final java.util.regex.Pattern HOST = java.util.regex.Pattern.compile("[a-z0-9-]+(?:\\.[a-z0-9-]+)+");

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
    String urlHost = text(cfg, "urlHost");
    if (urlHost != null && !HOST.matcher(urlHost).matches()) {
      return "urlHost must be a host name such as klapalekiana.cz";
    }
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
    String current = position == null ? DataCiteClient.FIRST_CURSOR : position;
    String next = page.nextCursor();
    if (next != null && !advances(current, next)) {
      LOG.warn("DataCite route {}: the next cursor {} does not move on from {}; the job ends here", route.id(), next,
          current);
      next = null;
    }
    return new LayerPage(works, next, 1, skipped);
  }

  /**
   * True when {@code next} is a cursor that moves forward from {@code current}: different, and, when both decode as
   * {@code <epoch ms>,<doi>}, greater in (ms, doi) order. Cursors that do not decode are not compared.
   */
  static boolean advances(String current, String next) {
    if (next.equals(current)) return false;
    Object[] c = decode(current);
    Object[] n = decode(next);
    if (c == null || n == null) return true;
    int byTime = Long.compare((Long) n[0], (Long) c[0]);
    return byTime != 0 ? byTime > 0 : ((String) n[1]).compareTo((String) c[1]) > 0;
  }

  /** {@code [ms, doi]} of a cursor, or null when it is not base64url of {@code <digits>,<text>}. */
  private static Object @Nullable [] decode(String cursor) {
    try {
      String s = new String(Base64.getUrlDecoder().decode(cursor), StandardCharsets.UTF_8);
      int comma = s.indexOf(',');
      if (comma <= 0) return null;
      return new Object[] {Long.parseLong(s.substring(0, comma)), s.substring(comma + 1)};
    } catch (IllegalArgumentException e) {
      return null;
    }
  }

  static @Nullable String text(JsonNode n, String field) {
    JsonNode v = n.path(field);
    if (v.isMissingNode() || v.isNull()) return null;
    String s = v.asString().strip();
    return s.isEmpty() ? null : s;
  }
}

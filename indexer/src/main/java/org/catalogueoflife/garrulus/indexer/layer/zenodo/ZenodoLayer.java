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
import org.catalogueoflife.garrulus.store.source.JournalTitleKey;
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
 * number, with {@code @<day>} once a large window was cut. A community Zenodo does not know is a failure that no retry fixes: the task is DEAD at once and the route
 * BROKEN ({@code /api/records?communities=} would silently answer every record of Zenodo, the layer never uses it).
 * A route with a {@code journalTitle} keeps only the records of that journal ({@link ZenodoRecords#ofJournal}).
 * Zenodo pages no further than 10,000 results: a window of {@value #SPLIT_AT} records read is cut by date, as BLR does
 * (position {@code <page>@<day>}, see {@link #next}).
 */
@Component
public class ZenodoLayer implements HarvestLayer {

  /** Records of one window read before it is cut by day (Zenodo pages no further than 10,000 results). */
  static final int SPLIT_AT = 9000;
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
    if (community != null && !ZenodoClient.validCommunity(community)) {
      throw new NonRetryableTaskException("invalid Zenodo community " + community);
    }
    int at = position == null ? -1 : position.indexOf('@');
    int pageNo = position == null ? 1 : Integer.parseInt(at < 0 ? position : position.substring(0, at));
    LocalDate top = at < 0 ? job.until() : LocalDate.parse(position.substring(at + 1));
    ZenodoClient.ZenodoPage page;
    try {
      page = client.articles(community, journalTitle, job.from(), top, pageNo);
    } catch (ZenodoClient.UnknownCommunity e) {
      throw new NonRetryableTaskException(e.getMessage());
    }
    // a title query is a phrase match: keep the records of the route's own journal only
    String titleKey = journalTitle == null ? null : JournalTitleKey.of(journalTitle);
    List<HarvestedWork> works = new ArrayList<>();
    int skipped = 0;
    for (JsonNode r : page.records()) {
      HarvestedWork hw = journalTitle != null && !ZenodoRecords.ofJournal(r, titleKey) ? null
          : ZenodoRecords.toHarvested(r, route.sourceId());
      if (hw == null) skipped++;
      else works.add(hw);
    }
    return new LayerPage(works, next(job, route, page, pageNo, top), 1, skipped);
  }

  /**
   * The next position: the next page of the window, or, once {@value #SPLIT_AT} records of it have been read (Zenodo
   * pages no further than 10,000 results), page 1 of the window cut at the day of the oldest record read ({@code
   * <page>@<day>}; newest first, so the rest lies at that day or below; that day is read again, the upsert is
   * idempotent). A window whose top day alone holds more is cut a day lower and the rest of that day is given up
   * (WARN). Null after the last page.
   */
  private @Nullable String next(LayerJob job, SourceRoute route, ZenodoClient.ZenodoPage page, int pageNo,
      @Nullable LocalDate top) {
    if (!page.hasNext()) return null;
    String suffix = top == null ? "" : "@" + top;
    if ((long) pageNo * ZenodoClient.PAGE_SIZE < SPLIT_AT) return (pageNo + 1) + suffix;
    LocalDate oldest = null;
    for (JsonNode r : page.records()) {
      String c = r.path("created").asString("");
      if (c.length() < 10) continue;
      LocalDate d = LocalDate.parse(c.substring(0, 10));
      if (oldest == null || d.isBefore(oldest)) oldest = d;
    }
    if (oldest == null) return (pageNo + 1) + suffix;
    LocalDate cut = oldest;
    if (top != null && !cut.isBefore(top)) {
      cut = top.minusDays(1);
      LOG.warn("Zenodo route {}: more than {} records created on {}; the rest of that day is skipped", route.id(),
          SPLIT_AT, top);
    }
    return cut.isBefore(job.from()) ? null : "1@" + cut;
  }

  private static @Nullable String text(JsonNode n, String field) {
    JsonNode v = n.path(field);
    if (v.isMissingNode() || v.isNull()) return null;
    String s = v.asString().strip();
    return s.isEmpty() ? null : s;
  }
}

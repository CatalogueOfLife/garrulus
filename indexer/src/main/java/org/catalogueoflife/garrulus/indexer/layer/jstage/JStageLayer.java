package org.catalogueoflife.garrulus.indexer.layer.jstage;

import java.net.URI;
import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import org.catalogueoflife.garrulus.finder.api.FinderJson;
import org.catalogueoflife.garrulus.indexer.http.PoliteHttp;
import org.catalogueoflife.garrulus.indexer.layer.ArticlePages;
import org.catalogueoflife.garrulus.indexer.layer.HarvestLayer;
import org.catalogueoflife.garrulus.indexer.layer.HarvestedWork;
import org.catalogueoflife.garrulus.indexer.layer.LayerJob;
import org.catalogueoflife.garrulus.indexer.layer.LayerMode;
import org.catalogueoflife.garrulus.indexer.layer.LayerPage;
import org.catalogueoflife.garrulus.indexer.layer.LayerWorks;
import org.catalogueoflife.garrulus.indexer.layer.PageMeta;
import org.catalogueoflife.garrulus.indexer.layer.jstage.JStageClient.JStageEntry;
import org.catalogueoflife.garrulus.indexer.task.NonRetryableTaskException;
import org.catalogueoflife.garrulus.store.content.TextLookupMapper;
import org.catalogueoflife.garrulus.store.ident.WorkIdentifierMapper;
import org.catalogueoflife.garrulus.store.route.SourceRoute;
import org.catalogueoflife.garrulus.store.route.SourceRouteMapper;
import org.catalogueoflife.garrulus.store.work.Layer;
import org.catalogueoflife.garrulus.store.work.Work;
import org.catalogueoflife.garrulus.store.work.WorkMapper;
import org.catalogueoflife.garrulus.store.work.WorkUpsert;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;

/**
 * The J-STAGE layer: Japanese journals on J-STAGE, one route per journal. The route config is
 * {@code {"cdjournal":"venus"}} (J-STAGE's journal code, lower-case letters and digits). The job reads the articles of
 * the journal published from the year of its {@code from} day on (a LIVE job from the year before it on, for December
 * issues go online in January; never before {@code garrulus.first-year}; entries
 * after the year of {@code until} are dropped) through the WebAPI ({@link JStageClient}); the position is the next
 * {@code start} and the page reads already made in this job ({@code <start>:<reads>}), null for the first page.
 *
 * <p>The API has no abstract. An entry whose work is not stored yet, or is stored without an abstract and whose page
 * was not read within {@value #PAGE_RETRY_DAYS} days ({@code text_lookup} {@value #PAGE_LOOKUP}), gets one {@link
 * ArticlePages#read} of its article page (the meta tags: abstract, date, language), at most {@code
 * garrulus.jstage.page-requests-per-run} per job, all pages of it together; a BACKFILL job reads every entry of an API
 * page that wants its page (the budget is per API page there, the position's reads restart at 0). The page address is built from the
 * article id on {@code garrulus.jstage.page-base-url} (the API's own links are never fetched), so a page is always
 * on J-STAGE's host; those requests are journal-site fetches under the crawling policy (robots.txt, minimum delay;
 * the PDF links J-STAGE's robots.txt disallows are never requested). A page the policy refuses or that cannot be read
 * stores the entry from the API alone and is remembered; an outage (5xx, timeout, robots.txt unreadable) ends the page
 * reads of the job and is not remembered, so the next run reads them again. The reads are remembered once the page's
 * works are stored ({@link LayerPage#afterStore}), not at the end of the job.
 *
 * <p>ERR_001 of a page is no error when the journal has articles in other years: the page is empty and the last (one
 * all-years probe tells). A journal code J-STAGE does not know (ERR_001 for all years) is a non-retryable failure that
 * marks the route BROKEN; any other error status fails the task like any error.
 */
@Component
public class JStageLayer implements HarvestLayer {

  /** The {@code text_lookup} service of a work whose article page was read. */
  static final String PAGE_LOOKUP = "JSTAGE_PAGE";
  static final int PAGE_RETRY_DAYS = 180;
  private static final Duration PAGE_RETRY = Duration.ofDays(PAGE_RETRY_DAYS);
  private static final Logger LOG = LoggerFactory.getLogger(JStageLayer.class);

  private final PoliteHttp http;
  private final JStageClient client;
  private final SourceRouteMapper routes;
  private final WorkIdentifierMapper identifiers;
  private final WorkMapper works;
  private final TextLookupMapper lookups;
  private final Clock clock;
  private final String pageBase;
  private final int pageRequestsPerRun;
  private final int firstYear;

  public JStageLayer(PoliteHttp http, SourceRouteMapper routes, WorkIdentifierMapper identifiers, WorkMapper works,
      TextLookupMapper lookups, Clock clock,
      @Value("${garrulus.jstage.base-url:https://api.jstage.jst.go.jp}") String baseUrl,
      @Value("${garrulus.jstage.page-base-url:https://www.jstage.jst.go.jp}") String pageBaseUrl,
      @Value("${garrulus.jstage.page-requests-per-run:50}") int pageRequestsPerRun,
      @Value("${garrulus.first-year:2000}") int firstYear) {
    this.http = http;
    this.client = new JStageClient(http, baseUrl);
    this.routes = routes;
    this.identifiers = identifiers;
    this.works = works;
    this.lookups = lookups;
    this.clock = clock;
    this.pageBase = pageBaseUrl.endsWith("/") ? pageBaseUrl.substring(0, pageBaseUrl.length() - 1) : pageBaseUrl;
    this.pageRequestsPerRun = pageRequestsPerRun;
    this.firstYear = firstYear;
  }

  @Override
  public Layer layer() {
    return Layer.JSTAGE;
  }

  /** What is wrong with a route config, or null: a valid {@code cdjournal} is needed. */
  public static @Nullable String problem(JsonNode cfg) {
    String code = text(cfg, "cdjournal");
    if (code == null) return "cdjournal is needed in the route config";
    if (!JStageClient.validCdjournal(code)) return "invalid J-STAGE journal code " + code;
    return null;
  }

  /**
   * The next {@code start} (1-based), the page reads the job has made so far and whether the site was down for one of
   * them (then the job reads no more pages): {@code <start>:<reads>} or {@code <start>:<reads>:down}.
   */
  private record Position(int start, int reads, boolean down) {

    static Position parse(@Nullable String s) {
      if (s == null) return new Position(1, 0, false);
      String[] p = s.split(":");
      return new Position(Integer.parseInt(p[0]), p.length > 1 ? Integer.parseInt(p[1]) : 0,
          p.length > 2 && "down".equals(p[2]));
    }

    String text() {
      return start + ":" + reads + (down ? ":down" : "");
    }
  }

  /** An entry of the page with its work as the API alone gives it, the stored work and the page read, if any. */
  private record Row(JStageEntry entry, HarvestedWork work, ArticlePages.@Nullable Fetched fetched) {
  }

  /** A page read whose outcome is recorded once its work is stored. */
  private record Attempt(HarvestedWork work, boolean found) {
  }

  @Override
  public LayerPage page(LayerJob job, @Nullable String position) {
    if (job.routeId() == null) throw new IllegalArgumentException("A J-STAGE harvest needs a route");
    SourceRoute route = routes.get(job.routeId());
    if (route == null) throw new IllegalArgumentException("Unknown route " + job.routeId());
    JsonNode cfg = FinderJson.mapper().readTree(route.config());
    String problem = problem(cfg);
    if (problem != null) throw new NonRetryableTaskException("J-STAGE route " + route.id() + ": " + problem);
    String cdjournal = text(cfg, "cdjournal");
    long sourceId = route.sourceId();
    Position pos = Position.parse(position);

    JStageClient.JStagePage page;
    // J-STAGE is asked by publication year, not by the day an article went online: December issues appear in January, so
    // a LIVE job asks for the year before its window too (what is known already is only merged again)
    int fromYear = Math.max(job.from().getYear() - (job.mode() == LayerMode.LIVE ? 1 : 0), firstYear);
    try {
      page = client.search(cdjournal, fromYear, pos.start(), JStageClient.PAGE_SIZE);
    } catch (JStageClient.JStageError e) {
      // ERR_001 is also the answer for a year (or a window) with no articles; one probe over all years tells a journal
      // without hits from a code J-STAGE does not know. Any other error code fails the task like any error.
      if (!JStageClient.NO_HITS.equals(e.code())) throw e;
      if (isKnown(cdjournal, route.id())) return new LayerPage(List.of(), null, 2, 0);
      throw new NonRetryableTaskException("unknown J-STAGE journal code " + cdjournal);
    }
    Integer lastYear = job.until() == null ? null : job.until().getYear();

    List<Row> rows = new ArrayList<>();
    java.util.Map<String, Integer> abstracts = new java.util.HashMap<>();
    int skipped = 0;
    int calls = 1;
    // LIVE and ONBOARDING keep the budget per job; a BACKFILL reads every entry of an API page that wants its page
    // (the page is the only abstract source of these journals), so its reads count per API page
    boolean backfill = job.mode() == LayerMode.BACKFILL;
    int budget = backfill ? Integer.MAX_VALUE : pageRequestsPerRun;
    int reads = backfill ? 0 : pos.reads();
    boolean down = pos.down(); // the site is down for this job: its other pages too, they are read next run
    for (JStageEntry e : page.entries()) {
      HarvestedWork hw = JStageRecords.toHarvested(e, null, sourceId);
      Short year = hw == null ? null : hw.work().year();
      if (hw == null || year != null && (year < firstYear || lastYear != null && year > lastYear)) {
        skipped++;
        continue;
      }
      ArticlePages.Fetched fetched = null;
      String articleId = JStageRecords.articleId(e);
      if (articleId != null && !down && reads < budget) {
        Long known = LayerWorks.find(identifiers, hw.ids(), sourceId);
        Work stored = known == null ? null : works.get(known);
        if (wantsPage(known, stored)) {
          reads++;
          calls++;
          fetched = ArticlePages.fetch(http, URI.create(pageBase + "/article/" + articleId + "/_article"), LOG);
          if (fetched.meta() == null && !fetched.record()) {
            down = true; // an outage: not remembered, the pages are read next run
          } else if (fetched.meta() != null && fetched.meta().abstractHtml() != null) {
            abstracts.merge(fetched.meta().abstractKey(), 1, Integer::sum);
          }
        }
      }
      rows.add(new Row(e, hw, fetched));
    }

    List<HarvestedWork> out = new ArrayList<>();
    List<Attempt> attempts = new ArrayList<>();
    for (Row r : rows) {
      HarvestedWork hw = r.work();
      ArticlePages.Fetched fetched = r.fetched();
      if (fetched != null && (fetched.meta() != null || fetched.record())) {
        PageMeta meta = fetched.meta();
        // an abstract two or more pages of the run share is the site's, not the article's
        if (meta != null && meta.abstractHtml() != null && abstracts.get(meta.abstractKey()) > 1) {
          meta = meta.withoutAbstract();
        }
        if (meta != null) {
          HarvestedWork enriched = JStageRecords.toHarvested(r.entry(), meta, sourceId);
          if (enriched != null) hw = enriched;
        }
        attempts.add(new Attempt(hw, hw.work().abstractJats() != null));
      }
      out.add(hw);
    }
    LOG.info("J-STAGE route {} ({}): {} entries from {}, {} article pages read", route.id(), cdjournal,
        page.entries().size(), pos.start(), calls - 1);

    String next = !page.entries().isEmpty() && pos.start() + JStageClient.PAGE_SIZE <= page.total()
        ? new Position(pos.start() + JStageClient.PAGE_SIZE, backfill ? 0 : reads, down).text() : null;
    return new LayerPage(out, next, calls, skipped, () -> { }, () -> {
      for (Attempt a : attempts) {
        Long id = LayerWorks.find(identifiers, a.work().ids(), sourceId);
        if (id != null) lookups.record(id, PAGE_LOOKUP, a.found());
      }
    });
  }

  /** True when the journal has articles in some year: the one probe after an ERR_001 for a year. */
  private boolean isKnown(String cdjournal, long routeId) {
    try {
      client.search(cdjournal, 0, 1, 1);
      LOG.info("J-STAGE route {} ({}): no articles in the window, the journal is known", routeId, cdjournal);
      return true;
    } catch (JStageClient.JStageError e) {
      if (JStageClient.NO_HITS.equals(e.code())) return false;
      throw e;
    }
  }

  /**
   * A work not stored yet, or stored without an abstract whose page was not read within {@value #PAGE_RETRY_DAYS}
   * days. A stored work that has an abstract (Crossref's, or the layer's own) is never read.
   */
  private boolean wantsPage(@Nullable Long known, @Nullable Work stored) {
    if (known == null) return true;
    if (stored == null || WorkUpsert.effectiveAbstract(stored) != null) return false;
    return !lookups.triedSince(known, PAGE_LOOKUP, clock.instant().minus(PAGE_RETRY));
  }

  private static @Nullable String text(JsonNode n, String field) {
    JsonNode v = n.path(field);
    if (v.isMissingNode() || v.isNull()) return null;
    String s = v.asString().strip();
    return s.isEmpty() ? null : s;
  }
}

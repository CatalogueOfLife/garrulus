package org.catalogueoflife.garrulus.indexer.layer.jstage;

import java.net.URI;
import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import org.catalogueoflife.garrulus.finder.api.FinderJson;
import org.catalogueoflife.garrulus.indexer.http.CrawlRefused;
import org.catalogueoflife.garrulus.indexer.http.HttpProblem;
import org.catalogueoflife.garrulus.indexer.http.PoliteHttp;
import org.catalogueoflife.garrulus.indexer.layer.ArticlePages;
import org.catalogueoflife.garrulus.indexer.layer.HarvestLayer;
import org.catalogueoflife.garrulus.indexer.layer.HarvestedWork;
import org.catalogueoflife.garrulus.indexer.layer.LayerJob;
import org.catalogueoflife.garrulus.indexer.layer.LayerPage;
import org.catalogueoflife.garrulus.indexer.layer.PageMeta;
import org.catalogueoflife.garrulus.indexer.layer.jstage.JStageClient.JStageEntry;
import org.catalogueoflife.garrulus.indexer.task.NonRetryableTaskException;
import org.catalogueoflife.garrulus.store.content.TextLookupMapper;
import org.catalogueoflife.garrulus.store.ident.IdScheme;
import org.catalogueoflife.garrulus.store.ident.Identifier;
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
 * the journal published from the year of its {@code from} day on (never before {@code garrulus.first-year}; entries
 * after the year of {@code until} are dropped) through the WebAPI ({@link JStageClient}); the position is the next
 * {@code start} and the page reads already made in this job ({@code <start>:<reads>}), null for the first page.
 *
 * <p>The API has no abstract. An entry whose work is not stored yet, or is stored without an abstract and whose page
 * was not read within {@value #PAGE_RETRY_DAYS} days ({@code text_lookup} {@value #PAGE_LOOKUP}), gets one {@link
 * ArticlePages#read} of its article page (the meta tags: abstract, date, language), at most {@code
 * garrulus.jstage.page-requests-per-run} per job, all pages of it together. The page address is built from the
 * article id on {@code garrulus.jstage.page-base-url} (the API's own links are never fetched), so a page is always
 * on J-STAGE's host; those requests are journal-site fetches under the crawling policy (robots.txt, minimum delay;
 * the PDF links J-STAGE's robots.txt disallows are never requested). A page the policy refuses or that cannot be read
 * stores the entry from the API alone and is remembered; an outage (5xx, timeout, robots.txt unreadable) ends the page
 * reads of the job and is not remembered, so the next run reads them again. The reads are remembered once the page's
 * works are stored ({@link LayerPage#afterStore}), not at the end of the job.
 *
 * <p>An error answer of the API (an unknown journal code) is a non-retryable failure that marks the route BROKEN.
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

  /** The next {@code start} (1-based) and the page reads the job has made so far. */
  private record Position(int start, int reads) {

    static Position parse(@Nullable String s) {
      if (s == null) return new Position(1, 0);
      int colon = s.indexOf(':');
      return new Position(Integer.parseInt(colon < 0 ? s : s.substring(0, colon)),
          colon < 0 ? 0 : Integer.parseInt(s.substring(colon + 1)));
    }

    String text() {
      return start + ":" + reads;
    }
  }

  /** The result of asking for an article page: {@code meta} is null when nothing could be read. */
  private record Fetched(@Nullable PageMeta meta, boolean record) {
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
    try {
      page = client.search(cdjournal, Math.max(job.from().getYear(), firstYear), pos.start(), JStageClient.PAGE_SIZE);
    } catch (JStageClient.JStageError e) {
      throw new NonRetryableTaskException(e.getMessage());
    }
    Integer lastYear = job.until() == null ? null : job.until().getYear();

    List<HarvestedWork> out = new ArrayList<>();
    List<Attempt> attempts = new ArrayList<>();
    int skipped = 0;
    int calls = 1;
    int reads = pos.reads();
    boolean down = false; // the site is down for this job: its other pages too, they are read next run
    for (JStageEntry e : page.entries()) {
      HarvestedWork hw = JStageRecords.toHarvested(e, null, sourceId);
      Short year = hw == null ? null : hw.work().year();
      if (hw == null || year != null && (year < firstYear || lastYear != null && year > lastYear)) {
        skipped++;
        continue;
      }
      Long known = workId(hw, sourceId);
      Work stored = known == null ? null : works.get(known);
      String articleId = JStageRecords.articleId(e);
      if (articleId != null && !down && reads < pageRequestsPerRun && wantsPage(known, stored)) {
        reads++;
        calls++;
        Fetched fetched = fetch(articleId);
        if (fetched.meta() == null && !fetched.record()) {
          down = true;
        } else {
          PageMeta meta = fetched.meta();
          HarvestedWork enriched = meta == null ? hw : JStageRecords.toHarvested(e, meta, sourceId);
          if (enriched != null) hw = enriched;
          attempts.add(new Attempt(hw, hw.work().abstractJats() != null));
        }
      }
      out.add(hw);
    }
    LOG.info("J-STAGE route {} ({}): {} entries from {}, {} article pages read", route.id(), cdjournal,
        page.entries().size(), pos.start(), calls - 1);

    String next = !page.entries().isEmpty() && pos.start() + JStageClient.PAGE_SIZE <= page.total()
        ? new Position(pos.start() + JStageClient.PAGE_SIZE, reads).text() : null;
    return new LayerPage(out, next, calls, skipped, () -> { }, () -> {
      for (Attempt a : attempts) {
        Long id = workId(a.work(), sourceId);
        if (id != null) lookups.record(id, PAGE_LOOKUP, a.found());
      }
    });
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

  /** The id of the stored work of the entry by its DOI or J-STAGE id, else by its URL within the journal. */
  private @Nullable Long workId(HarvestedWork hw, long sourceId) {
    List<Identifier> strong = hw.ids().stream().filter(i -> !IdScheme.URL.code().equals(i.scheme())).toList();
    if (!strong.isEmpty()) {
      List<Long> found = identifiers.findWorkIds(strong);
      if (!found.isEmpty()) return found.getFirst();
    }
    List<Identifier> weak = hw.ids().stream().filter(i -> IdScheme.URL.code().equals(i.scheme())).toList();
    if (!weak.isEmpty()) {
      List<Long> found = identifiers.findWorkIdsInSource(weak, sourceId);
      if (!found.isEmpty()) return found.getFirst();
    }
    return null;
  }

  /**
   * Reads the article page. A refusal of the crawling policy or a page that cannot be read is no meta; it is worth
   * remembering ({@code record}) unless it is an outage (robots.txt unreadable, a retryable failure).
   */
  private Fetched fetch(String articleId) {
    URI uri = URI.create(pageBase + "/article/" + articleId + "/_article");
    try {
      return new Fetched(ArticlePages.read(http, uri), true);
    } catch (CrawlRefused e) {
      LOG.info("J-STAGE article page {} not read: {}", PoliteHttp.redact(uri), e.getMessage());
      return new Fetched(null, e.reason() != CrawlRefused.Reason.ROBOTS_UNAVAILABLE);
    } catch (HttpProblem e) {
      LOG.warn("J-STAGE article page {} unreadable ({}); the entry is stored from the API alone", PoliteHttp.redact(uri),
          e.getMessage());
      return new Fetched(null, !e.retryable());
    }
  }

  private static @Nullable String text(JsonNode n, String field) {
    JsonNode v = n.path(field);
    if (v.isMissingNode() || v.isNull()) return null;
    String s = v.asString().strip();
    return s.isEmpty() ? null : s;
  }
}

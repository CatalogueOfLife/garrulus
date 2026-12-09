package org.catalogueoflife.garrulus.indexer.layer.feed;

import java.net.URI;
import java.net.http.HttpResponse;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.catalogueoflife.garrulus.finder.api.FinderJson;
import org.catalogueoflife.garrulus.indexer.content.LicencePolicy;
import org.catalogueoflife.garrulus.indexer.http.CrawlRefused;
import org.catalogueoflife.garrulus.indexer.http.HttpProblem;
import org.catalogueoflife.garrulus.indexer.http.PoliteHttp;
import org.catalogueoflife.garrulus.indexer.layer.ArticlePages;
import org.catalogueoflife.garrulus.indexer.layer.HarvestLayer;
import org.catalogueoflife.garrulus.indexer.layer.HarvestedWork;
import org.catalogueoflife.garrulus.indexer.layer.LayerJob;
import org.catalogueoflife.garrulus.indexer.layer.LayerMode;
import org.catalogueoflife.garrulus.indexer.layer.LayerPage;
import org.catalogueoflife.garrulus.indexer.layer.PageMeta;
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
 * The journal feed layer: one route per job, one page per job, the whole feed. The route config is
 * {@code {"url":"<feed>","scope":"journal","pages":true}}. The feed is fetched conditionally in {@code LIVE} mode
 * ({@code If-None-Match}/{@code If-Modified-Since} from the route's stored validators; a 304 is an empty page) and
 * unconditionally while {@code ONBOARDING}, which has to read the items; {@code BACKFILL} is an empty page, a feed has
 * no history. The new validators are stored once the works are stored (the page's completion), so a failed page is read
 * again.
 *
 * <p>Every item becomes a work ({@link FeedItems}) written through the normal upsert, which merges by layer rank (a feed
 * only fills what no other layer has, and its JATS abstract never stands beside plain text) and records the FEED
 * sighting; there is no separate "known item" write. What differs is the page read: an item that is new and has no
 * DOI, or a stored work that has no DOI and no abstract, gets one request to its link
 * ({@link ArticlePages}: DOI, abstract, date, PDF link), at most {@code garrulus.feeds.page-requests-per-run} per job,
 * never when the route says {@code "pages": false}, and a work whose page was read is not read again for 180 days
 * ({@code text_lookup} {@value #PAGE_LOOKUP}). A page the crawling policy refuses, or that cannot be read, leaves the
 * item stored from the feed alone. The PDF link of the page becomes {@code best_oa_url} only for an open licence.
 *
 * <p>A link carried by two or more items (an issue page, a blog's start page) is no address of any one of them: those
 * items are stored without it, so different articles never merge through it; the same holds for a DOI that two items
 * name (an announcement that cites another article). An item left without any identifier is skipped, as are those
 * before {@code garrulus.first-year}.
 */
@Component
public class FeedLayer implements HarvestLayer {

  private static final Logger LOG = LoggerFactory.getLogger(FeedLayer.class);

  /** The {@code text_lookup} service of a work whose article page was read. */
  static final String PAGE_LOOKUP = "FEED_PAGE";
  static final Duration PAGE_RETRY = Duration.ofDays(180);

  private final PoliteHttp http;
  private final SourceRouteMapper routes;
  private final WorkIdentifierMapper identifiers;
  private final WorkMapper works;
  private final TextLookupMapper lookups;
  private final LicencePolicy licences;
  private final Clock clock;
  private final int pageRequestsPerRun;
  private final int firstYear;

  public FeedLayer(PoliteHttp http, SourceRouteMapper routes, WorkIdentifierMapper identifiers, WorkMapper works,
      TextLookupMapper lookups, LicencePolicy licences, Clock clock,
      @Value("${garrulus.feeds.page-requests-per-run:50}") int pageRequestsPerRun,
      @Value("${garrulus.first-year:2000}") int firstYear) {
    this.http = http;
    this.routes = routes;
    this.identifiers = identifiers;
    this.works = works;
    this.lookups = lookups;
    this.licences = licences;
    this.clock = clock;
    this.pageRequestsPerRun = pageRequestsPerRun;
    this.firstYear = firstYear;
  }

  @Override
  public Layer layer() {
    return Layer.FEED;
  }

  /** A page read whose outcome is recorded once its work is stored. */
  private record Attempt(HarvestedWork work, boolean found) {
  }

  @Override
  public LayerPage page(LayerJob job, @Nullable String position) {
    if (job.routeId() == null) throw new IllegalArgumentException("A feed harvest needs a route");
    if (job.mode() == LayerMode.BACKFILL) return new LayerPage(List.of(), null, 0, 0); // a feed has no history
    long routeId = job.routeId();
    SourceRoute route = routes.get(routeId);
    if (route == null) throw new IllegalArgumentException("Unknown route " + routeId);
    JsonNode cfg = FinderJson.mapper().readTree(route.config());
    String url = text(cfg, "url");
    if (url == null) throw new IllegalArgumentException("Feed route " + routeId + " needs a url");
    JsonNode scope = cfg.path("scope");
    if (!scope.isMissingNode() && !scope.isNull() && !"journal".equals(scope.asString())) {
      throw new IllegalArgumentException("Feed route " + routeId + ": publisher-wide feeds come later");
    }
    boolean pagesOn = !(cfg.path("pages").isBoolean() && !cfg.path("pages").booleanValue());
    URI uri = URI.create(url);

    Map<String, String> headers = new HashMap<>();
    if (job.mode() == LayerMode.LIVE) { // an onboarding pass has to read the items
      SourceRouteMapper.HttpState state = routes.httpState(routeId);
      if (state != null && state.etag() != null) headers.put("If-None-Match", state.etag());
      if (state != null && state.lastModified() != null) headers.put("If-Modified-Since", state.lastModified());
    }
    HttpResponse<byte[]> resp;
    try {
      resp = FeedFetch.get(http, uri, headers);
    } catch (CrawlRefused e) {
      if (e.reason() == CrawlRefused.Reason.SEARCH_OPT_OUT) routes.setOptOut(routeId, "search=no");
      throw e;
    }
    if (resp.statusCode() == 304) return new LayerPage(List.of(), null, 1, 0); // nothing changed, nothing to do
    String etag = resp.headers().firstValue("ETag").orElse(null);
    String modified = resp.headers().firstValue("Last-Modified").orElse(null);
    Feed feed = FeedParser.parse(resp.body(), uri); // NotAFeedException: the handler marks the route BROKEN
    long sourceId = route.sourceId();
    Runnable validators = () -> routes.setHttpState(routeId, etag, modified);
    if (feed.items().isEmpty()) {
      return new LayerPage(List.of(), null, 1, 0, () -> {
        validators.run();
        routes.setError(routeId, "feed has no items");
      });
    }

    LocalDate today = LocalDate.now(clock.withZone(ZoneOffset.UTC));
    List<HarvestedWork> out = new ArrayList<>();
    List<Attempt> attempts = new ArrayList<>();
    int calls = 1;
    int skipped = 0;
    int budget = pageRequestsPerRun;
    for (FeedItem item : withoutShared(feed.items())) {
      HarvestedWork hw = FeedItems.toHarvested(item, sourceId, today);
      if (hw == null || hw.ids().isEmpty() || tooOld(hw.work())) {
        skipped++;
        continue;
      }
      if (pagesOn && budget > 0 && item.link() != null && wantsPage(hw, sourceId)) {
        budget--;
        calls++;
        Attempt a = readPage(item, hw, sourceId, today);
        if (a != null) attempts.add(a);
        hw = a != null ? a.work() : hw;
      }
      out.add(hw);
    }
    LOG.info("Feed route {}: {} items, {} article pages read", routeId, feed.items().size(), calls - 1);
    return new LayerPage(out, null, calls, skipped, () -> {
      validators.run();
      for (Attempt a : attempts) {
        Long id = workId(a.work(), sourceId);
        if (id != null) lookups.record(id, PAGE_LOOKUP, a.found());
      }
    });
  }

  // ---- shared links and DOIs ----

  /**
   * The items without the addresses they share: a link or URL guid that two or more items carry, and a DOI that two or
   * more items name, is taken off those items.
   */
  static List<FeedItem> withoutShared(List<FeedItem> items) {
    Map<String, Integer> urls = new HashMap<>();
    Map<String, Integer> dois = new HashMap<>();
    for (FeedItem i : items) {
      for (String u : urlsOf(i)) urls.merge(u, 1, Integer::sum);
      String doi = doi(i);
      if (doi != null) dois.merge(doi, 1, Integer::sum);
    }
    List<FeedItem> out = new ArrayList<>(items.size());
    for (FeedItem i : items) {
      String link = i.link() == null ? null : url(i.link().toString());
      boolean sharedLink = link != null && urls.get(link) > 1;
      String guidUrl = isUrl(i.guid()) ? url(i.guid()) : null;
      boolean sharedGuid = guidUrl != null && urls.get(guidUrl) > 1;
      String doi = doi(i);
      boolean sharedDoi = doi != null && dois.get(doi) > 1;
      out.add(!sharedLink && !sharedGuid && !sharedDoi ? i : new FeedItem(i.title(), sharedLink ? null : i.link(),
          sharedGuid ? null : i.guid(), i.authors(), i.date(), sharedDoi ? null : i.doi(), i.issns(), i.journal(),
          i.volume(), i.issue(), i.firstPage(), i.lastPage(), i.rights(), i.categories(), i.abstractHtml(),
          i.pdfLinks()));
    }
    return out;
  }

  private static Set<String> urlsOf(FeedItem i) {
    Set<String> out = new HashSet<>(); // one count per item, however many of its fields name the address
    if (i.link() != null) {
      String u = url(i.link().toString());
      if (u != null) out.add(u);
    }
    if (isUrl(i.guid())) {
      String u = url(i.guid());
      if (u != null) out.add(u);
    }
    return out;
  }

  private static boolean isUrl(@Nullable String guid) {
    return guid != null && guid.regionMatches(true, 0, "http", 0, 4);
  }

  private static @Nullable String url(@Nullable String raw) {
    Identifier id = IdScheme.id(IdScheme.URL, raw);
    return id == null ? null : id.value();
  }

  private static @Nullable String doi(FeedItem i) {
    Identifier id = IdScheme.id(IdScheme.DOI, i.doi());
    return id == null ? null : id.value();
  }

  // ---- known works and the page read ----

  private boolean tooOld(Work w) {
    Integer year = w.year() != null ? Integer.valueOf(w.year()) : w.publicationDate() == null ? null
        : Integer.valueOf(w.publicationDate().getYear());
    return year != null && year < firstYear;
  }

  /** The id of the stored work the item belongs to by DOI (or another strong identifier), else by URL in its journal. */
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
   * A new item without a DOI, or a stored work that still has neither DOI nor abstract and whose page was not read
   * within {@value #PAGE_RETRY} days. A stored work with a DOI or an abstract is never read: the merge with Crossref
   * or the feed's own abstract brings the rest.
   */
  private boolean wantsPage(HarvestedWork hw, long sourceId) {
    Long known = workId(hw, sourceId);
    if (known == null) return hw.work().doi() == null;
    Work stored = works.get(known);
    if (stored == null || stored.doi() != null || WorkUpsert.effectiveAbstract(stored) != null) return false;
    return !lookups.triedSince(known, PAGE_LOOKUP, clock.instant().minus(PAGE_RETRY));
  }

  /**
   * Reads the item's page and returns the item enriched with what it says. Null when the read must be tried again next
   * run (an outage of the site, robots.txt unreadable): the item is stored from the feed alone and nothing recorded.
   * Otherwise the attempt, to be recorded when the work is stored; a refusal or a page without anything useful is
   * recorded as a miss.
   */
  private @Nullable Attempt readPage(FeedItem item, HarvestedWork hw, long sourceId, LocalDate today) {
    PageMeta meta;
    try {
      meta = ArticlePages.read(http, item.link());
    } catch (CrawlRefused e) {
      LOG.info("Article page {} not read: {}", PoliteHttp.redact(item.link()), e.getMessage());
      return e.reason() == CrawlRefused.Reason.ROBOTS_UNAVAILABLE ? null : new Attempt(hw, false);
    } catch (HttpProblem e) {
      LOG.warn("Article page {} unreadable ({}); the item is stored from the feed alone", PoliteHttp.redact(item.link()),
          e.getMessage());
      return e.retryable() ? null : new Attempt(hw, false);
    }
    boolean found = meta.doi() != null || meta.abstractHtml() != null;
    // what the page says fills what the feed lacks; the page's own date wins over the feed's publication time
    FeedItem enriched = new FeedItem(item.title(), item.link(), item.guid(), item.authors(),
        meta.date() != null ? meta.date().toString() : item.date(), item.doi() != null ? item.doi() : meta.doi(),
        item.issns(), item.journal(), item.volume(), item.issue(), item.firstPage(), item.lastPage(), item.rights(),
        item.categories(), hw.work().abstractJats() == null && meta.abstractHtml() != null ? meta.abstractHtml()
            : item.abstractHtml(), item.pdfLinks());
    HarvestedWork out = FeedItems.toHarvested(enriched, sourceId, today);
    if (out == null) return new Attempt(hw, found);
    if (meta.pdfUrl() != null && licences.isOpen(out.work().license())) out = withPdf(out, meta.pdfUrl());
    return new Attempt(out, found);
  }

  private static HarvestedWork withPdf(HarvestedWork hw, String pdf) {
    Work w = hw.work();
    Work copy = new Work(w.id(), w.openalexId(), w.doi(), w.sourceId(), w.title(), w.publicationDate(), w.year(),
        w.volume(), w.issue(), w.pages(), w.authors(), w.type(), w.language(), w.oaStatus(), w.license(), pdf,
        w.abstractText(), w.abstractSource(), w.origin(), w.state(), w.textLevel(), w.codes(), w.taxgroups(),
        w.hasActs(), w.firstSeenAt(), w.modified(), w.abstractJats(), w.pmcid(), w.openalexHasTei(),
        w.openalexCheckedAt(), w.metaLayer(), w.abstractJatsSource(), w.accessLayer(), w.languageSource(),
        w.titleLang(), w.abstractLang(), w.titleEn(), w.titleEnKind());
    return new HarvestedWork(copy, hw.layer(), hw.ids(), hw.declaredLanguage(), hw.texts(), hw.titleLang(),
        hw.abstractLang());
  }

  private static @Nullable String text(JsonNode n, String field) {
    JsonNode v = n.path(field);
    if (v.isMissingNode() || v.isNull()) return null;
    String s = v.asString().strip();
    return s.isEmpty() ? null : s;
  }
}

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
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.regex.Pattern;
import java.util.Set;
import org.catalogueoflife.garrulus.finder.api.FinderJson;
import org.catalogueoflife.garrulus.indexer.content.LicencePolicy;
import org.catalogueoflife.garrulus.indexer.http.PoliteHttp;
import org.catalogueoflife.garrulus.indexer.layer.ArticlePages;
import org.catalogueoflife.garrulus.indexer.layer.HarvestLayer;
import org.catalogueoflife.garrulus.indexer.layer.HarvestedWork;
import org.catalogueoflife.garrulus.indexer.layer.LayerJob;
import org.catalogueoflife.garrulus.indexer.layer.LayerWorks;
import org.catalogueoflife.garrulus.indexer.layer.LayerMode;
import org.catalogueoflife.garrulus.indexer.layer.LayerPage;
import org.catalogueoflife.garrulus.indexer.layer.NotAFeedException;
import org.catalogueoflife.garrulus.indexer.layer.PageMeta;
import org.catalogueoflife.garrulus.store.content.TextLookupMapper;
import org.catalogueoflife.garrulus.store.content.PdfCandidate;
import org.catalogueoflife.garrulus.store.ident.IdScheme;
import org.catalogueoflife.garrulus.store.ident.Identifier;
import org.catalogueoflife.garrulus.store.ident.WorkIdentifierMapper;
import org.catalogueoflife.garrulus.store.layer.LayerUnmatchedTitleMapper;
import org.catalogueoflife.garrulus.store.route.SourceRoute;
import org.catalogueoflife.garrulus.store.route.SourceRouteMapper;
import org.catalogueoflife.garrulus.store.source.SourceMapper;
import org.catalogueoflife.garrulus.store.work.Layer;
import org.catalogueoflife.garrulus.store.work.TitleKey;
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
 * item stored from the feed alone; a page read that meets an outage (5xx, a timeout, robots.txt unreadable) ends the
 * page reads of the run, so a site that is down costs one read per poll, and the next poll reads the feed again. The
 * PDF link of the page becomes {@code best_oa_url} only for an open licence.
 *
 * <p>A link carried by two or more items (an issue page, a blog's start page) is no address of any one of them: those
 * items are stored without it, so different articles never merge through it; the same holds for a DOI that two items
 * name (an announcement that cites another article), and for a page abstract two pages of the run share (a site's
 * tagline in {@code dc.description}). An item left without any identifier is skipped, as are those
 * before {@code garrulus.first-year}.
 *
 * <p>A publisher feed ({@code "scope":"multi"}, a route without a journal) is read the same way, with one difference:
 * each item is first placed on its journal ({@link FeedPlacement}), and a placed item is handled exactly like an item of
 * that journal's own feed (skips, dates, identifiers, page reads out of the one per-run budget, the DOI-holder rule per
 * journal). An item of a journal that is known but not followed, an ambiguous one and one that names no journal is
 * skipped; one of an unknown journal is noted in {@code layer_unmatched_title} (once per item) as a discovery signal.
 * A journal's route that says {@code multi} is BROKEN ("a publisher feed belongs to no journal").
 */
@Component
public class FeedLayer implements HarvestLayer {

  private static final Logger LOG = LoggerFactory.getLogger(FeedLayer.class);

  /** The {@code text_lookup} service of a work whose article page was read. */
  static final String PAGE_LOOKUP = "FEED_PAGE";
  static final Duration PAGE_RETRY = Duration.ofDays(180);
  static final String NO_ITEMS = "feed has no items";
  /** The route's {@code last_error} when items share one link and have no DOI: {@code <n> items share ...}. */
  private static final Pattern SHARED_ERROR = Pattern.compile("\\d+ items share one link and have no DOI: not stored");

  private final PoliteHttp http;
  private final SourceRouteMapper routes;
  private final WorkIdentifierMapper identifiers;
  private final WorkMapper works;
  private final TextLookupMapper lookups;
  private final LicencePolicy licences;
  private final SourceMapper sources;
  private final LayerUnmatchedTitleMapper unmatched;
  private final Clock clock;
  private final int pageRequestsPerRun;
  private final int firstYear;

  public FeedLayer(PoliteHttp http, SourceRouteMapper routes, WorkIdentifierMapper identifiers, WorkMapper works,
      TextLookupMapper lookups, LicencePolicy licences, SourceMapper sources, LayerUnmatchedTitleMapper unmatched,
      Clock clock,
      @Value("${garrulus.feeds.page-requests-per-run:50}") int pageRequestsPerRun,
      @Value("${garrulus.first-year:2000}") int firstYear) {
    this.http = http;
    this.routes = routes;
    this.identifiers = identifiers;
    this.works = works;
    this.lookups = lookups;
    this.licences = licences;
    this.sources = sources;
    this.unmatched = unmatched;
    this.clock = clock;
    this.pageRequestsPerRun = pageRequestsPerRun;
    this.firstYear = firstYear;
  }

  @Override
  public Layer layer() {
    return Layer.FEED;
  }

  /** The route's reason when a journal's route says {@code "scope":"multi"}: the route is BROKEN. */
  public static final String PUBLISHER_WITH_JOURNAL = "a publisher feed belongs to no journal";

  /** A route whose configuration contradicts itself: the handler marks it BROKEN with the message. */
  static final class FeedConfigException extends NotAFeedException {
    FeedConfigException(String message, URI feed) {
      super(message, feed);
    }
  }

  /** An item of the feed with the journal it belongs to, what is known about its stored work and its page. */
  private record Row(FeedItem item, long sourceId, HarvestedWork work, @Nullable Long known, @Nullable Work stored,
      ArticlePages.@Nullable Fetched fetched) {
  }

  /** What a publisher feed's run did with its items, for the log. */
  private static final class PlacementCounts {
    int placed;
    int notFollowed;
    int ambiguous;
    int unknown;
    int unplaceable;
  }

  /** An item of a journal nobody holds, noted (once per item) after the page's works are stored. */
  private record UnknownItem(String itemKey, String titleKey, String journal, @Nullable String issn) {
  }

  /** A page read whose outcome is recorded once its work is stored. */
  private record Attempt(HarvestedWork work, long sourceId, boolean found) {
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
    String scope = text(cfg, "scope");
    if (scope != null && !"journal".equals(scope) && !"multi".equals(scope)) {
      throw new IllegalArgumentException("Feed route " + routeId + ": unknown feed scope: " + scope);
    }
    boolean multi = "multi".equals(scope); // a publisher feed: no journal, each item is placed
    Long routeSource = route.sourceId();
    if (multi && routeSource != null) throw new FeedConfigException(PUBLISHER_WITH_JOURNAL, URI.create(url));
    if (!multi && routeSource == null) {
      throw new IllegalArgumentException("Feed route " + routeId + " has no journal and is no publisher feed");
    }
    boolean pagesOn = !(cfg.path("pages").isBoolean() && !cfg.path("pages").booleanValue());
    URI uri = URI.create(url);

    Map<String, String> headers = new HashMap<>();
    if (job.mode() == LayerMode.LIVE) { // an onboarding pass has to read the items
      SourceRouteMapper.HttpState state = routes.httpState(routeId);
      if (state != null && state.etag() != null) headers.put("If-None-Match", state.etag());
      if (state != null && state.lastModified() != null) headers.put("If-Modified-Since", state.lastModified());
    }
    // a refusal of the crawling policy goes to the handler, which marks the route BROKEN (and records search=no)
    HttpResponse<byte[]> resp = FeedFetch.get(http, uri, headers);
    if (resp.statusCode() == 304) { // nothing changed, nothing to do; what the last 200 said about the feed stays
      String keep = route.lastError() != null && (NO_ITEMS.equals(route.lastError())
          || SHARED_ERROR.matcher(route.lastError()).matches()) ? route.lastError() : null;
      return new LayerPage(List.of(), null, 1, 0, keep == null ? () -> { } : () -> routes.setError(routeId, keep));
    }
    String etag = resp.headers().firstValue("ETag").orElse(null);
    String modified = resp.headers().firstValue("Last-Modified").orElse(null);
    Feed feed = FeedParser.parse(resp.body(), uri); // NotAFeedException: the handler marks the route BROKEN
    if (feed.items().isEmpty()) {
      return new LayerPage(List.of(), null, 1, 0, () -> {
        routes.setHttpState(routeId, etag, modified);
        routes.setError(routeId, NO_ITEMS);
      });
    }

    LocalDate today = LocalDate.now(clock.withZone(ZoneOffset.UTC));
    List<FeedItem> items = withoutShared(feed.items());
    FeedPlacement placement = multi ? FeedPlacement.forRun(sources) : null;
    PlacementCounts counts = new PlacementCounts();
    List<UnknownItem> unknownItems = new ArrayList<>();
    List<Row> rows = new ArrayList<>();
    int calls = 1;
    int skipped = 0;
    int sharedNoDoi = 0;
    int budget = pageRequestsPerRun; // one budget for the whole feed, whatever the journals
    boolean unread = false; // an item still wants its page: the next poll must read the feed again
    for (int n = 0; n < items.size(); n++) {
      FeedItem item = items.get(n);
      // a journal feed's items belong to the route's journal; a publisher feed's are placed after the skips, so an
      // editorial or an item without identifier is never a discovery signal
      long sourceId = routeSource == null ? 0 : routeSource;
      HarvestedWork hw = FeedItems.toHarvested(item, sourceId, today);
      if (hw == null || tooOld(hw.work())) {
        skipped++;
        continue;
      }
      if (hw.ids().isEmpty()) { // nothing identifies it: stored again on every poll if it were stored at all
        skipped++;
        if (lostLink(feed.items().get(n), item)) sharedNoDoi++;
        continue;
      }
      if (placement != null) {
        switch (placement.place(item)) {
          case FeedPlacement.Placed p -> {
            counts.placed++;
            sourceId = p.sourceId();
            hw = FeedItems.toHarvested(item, sourceId, today);
          }
          case FeedPlacement.NotFollowed x -> {
            counts.notFollowed++;
            skipped++;
            continue;
          }
          case FeedPlacement.Ambiguous x -> {
            counts.ambiguous++;
            skipped++;
            continue;
          }
          case FeedPlacement.Unknown u -> {
            counts.unknown++;
            skipped++;
            unknownItems.add(new UnknownItem(hw.ids().getFirst().value(), u.titleKey(),
                u.journal() != null ? u.journal() : u.issn() != null ? u.issn() : u.titleKey(), u.issn()));
            continue;
          }
          case FeedPlacement.Unplaceable x -> {
            counts.unplaceable++;
            skipped++;
            continue;
          }
        }
      }
      Long known = workId(hw, sourceId);
      Work stored = known == null ? null : works.get(known);
      ArticlePages.Fetched fetched = null;
      if (pagesOn && item.link() != null && wantsPage(hw, known, stored)) {
        if (budget > 0) {
          budget--;
          calls++;
          fetched = ArticlePages.fetch(http, item.link(), LOG);
          if (fetched.meta() == null && !fetched.record()) {
            // an outage (5xx, timeout, robots.txt unreadable): the site is down for this run, its other pages too;
            // they are all read next run
            unread = true;
            budget = 0;
          }
        } else {
          unread = true;
        }
      }
      rows.add(new Row(item, sourceId, hw, known, stored, fetched));
    }
    if (sharedNoDoi > 0) {
      LOG.warn("Feed route {}: {} items share one link and have no DOI: not stored", routeId, sharedNoDoi);
    }

    // a page's DOI is the item's only when no other item of the run carries it and no other article of the journal
    // holds it: some platforms put the issue's or the journal's DOI into citation_doi
    Set<String> feedDois = new HashSet<>();
    Map<String, Integer> pageDois = new HashMap<>();
    // likewise a page abstract two pages share is the site's (a tagline in dc.description), not the article's
    Map<String, Integer> pageAbstracts = new HashMap<>();
    for (Row r : rows) {
      if (r.work().work().doi() != null) feedDois.add(r.work().work().doi());
      PageMeta meta = r.fetched() == null ? null : r.fetched().meta();
      if (meta != null && meta.doi() != null) pageDois.merge(meta.doi(), 1, Integer::sum);
      if (meta != null && meta.abstractHtml() != null) pageAbstracts.merge(meta.abstractKey(), 1, Integer::sum);
    }
    List<HarvestedWork> out = new ArrayList<>();
    List<Attempt> attempts = new ArrayList<>();
    for (Row r : rows) {
      HarvestedWork hw = r.work();
      boolean pageDate = false;
      if (r.fetched() != null) {
        PageMeta meta = r.fetched().meta();
        String pageDoi = meta == null ? null : meta.doi();
        if (pageDoi != null && (feedDois.contains(pageDoi) || pageDois.get(pageDoi) > 1
            || heldByAnother(pageDoi, r.work(), r.known(), r.sourceId()))) {
          pageDoi = null;
        }
        if (meta != null && meta.abstractHtml() != null && pageAbstracts.get(meta.abstractKey()) > 1) {
          meta = meta.withoutAbstract();
        }
        if (meta != null) {
          HarvestedWork enriched = enrich(r.item(), hw, meta, pageDoi, r.sourceId(), today);
          pageDate = meta.date() != null && enriched != null;
          if (enriched != null) hw = enriched;
        }
        if (r.fetched().record()) {
          boolean found = meta != null && (pageDoi != null || meta.abstractHtml() != null);
          attempts.add(new Attempt(hw, r.sourceId(), found));
        }
      }
      // a work that has a date keeps it: the feed's publication time must not undo the page's or Crossref's date
      if (!pageDate && r.stored() != null && r.stored().publicationDate() != null) hw = withoutDate(hw);
      out.add(hw);
    }
    LOG.info("Feed route {}: {} items, {} article pages read", routeId, feed.items().size(), calls - 1);
    if (multi) {
      LOG.info("Publisher feed route {}: {} items placed, {} of journals not followed, {} ambiguous, {} of unknown "
          + "journals, {} naming no journal", routeId, counts.placed, counts.notFollowed, counts.ambiguous,
          counts.unknown, counts.unplaceable);
    }
    boolean pending = unread;
    int shared = sharedNoDoi;
    return new LayerPage(out, null, calls, skipped, () -> {
      // validators only when every item got what it wanted: else the next poll must not be answered 304
      if (pending) routes.setHttpState(routeId, null, null);
      else routes.setHttpState(routeId, etag, modified);
      for (Attempt a : attempts) {
        Long id = workId(a.work(), a.sourceId());
        if (id != null) lookups.record(id, PAGE_LOOKUP, a.found());
      }
      if (shared > 0) routes.setError(routeId, shared + " items share one link and have no DOI: not stored");
    }, () -> {
      // the discovery signal of the journals nobody holds: one row per item, so every poll counts it once
      for (UnknownItem u : unknownItems) {
        unmatched.record(Layer.FEED.name(), u.itemKey(), u.titleKey(), u.journal(), u.issn());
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

  /** True when the sharing rule took the item's link or URL guid, so it lost the address it had. */
  private static boolean lostLink(FeedItem before, FeedItem after) {
    return (before.link() != null && after.link() == null) || (isUrl(before.guid()) && after.guid() == null);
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
    return LayerWorks.find(identifiers, hw.ids(), sourceId);
  }

  /**
   * A new item without a DOI, or a stored work that still has neither DOI nor abstract and whose page was not read
   * within {@value #PAGE_RETRY} days. A stored work with a DOI or an abstract is never read: the merge with Crossref
   * or the feed's own abstract brings the rest.
   */
  private boolean wantsPage(HarvestedWork hw, @Nullable Long known, @Nullable Work stored) {
    if (known == null) return hw.work().doi() == null;
    if (stored == null || stored.doi() != null || WorkUpsert.effectiveAbstract(stored) != null) return false;
    return !lookups.triedSince(known, PAGE_LOOKUP, clock.instant().minus(PAGE_RETRY));
  }

  /** True when another article of this journal (not the item's own stored work) with a different or key-less title holds the DOI. */
  private boolean heldByAnother(String doi, HarvestedWork hw, @Nullable Long known, long sourceId) {
    Work holder = works.findByDoi(doi);
    if (holder == null || holder.sourceId() == null || holder.sourceId() != sourceId) return false;
    if (known != null && Objects.equals(holder.id(), known)) return false;
    // a title without a key (under 4 words, generic: "Editorial", "Volume 12 issue 3") says nothing: different
    String a = TitleKey.of(holder.title());
    String b = TitleKey.of(hw.work().title());
    return a == null || b == null || !a.equals(b);
  }

  /**
   * The item with what its page says: the DOI ({@code pageDoi}, already vetted), the abstract when the feed gave none
   * usable, the date (the page's own date wins over the feed's publication time) and, for an open licence, the PDF link.
   */
  private @Nullable HarvestedWork enrich(FeedItem item, HarvestedWork hw, PageMeta meta, @Nullable String pageDoi,
      long sourceId, LocalDate today) {
    FeedItem enriched = new FeedItem(item.title(), item.link(), item.guid(), item.authors(),
        meta.date() != null ? meta.date().toString() : item.date(), item.doi() != null ? item.doi() : pageDoi,
        item.issns(), item.journal(), item.volume(), item.issue(), item.firstPage(), item.lastPage(), item.rights(),
        item.categories(), hw.work().abstractJats() == null && meta.abstractHtml() != null ? meta.abstractHtml()
            : item.abstractHtml(), item.pdfLinks());
    HarvestedWork out = FeedItems.toHarvested(enriched, sourceId, today);
    if (out == null) return null;
    if (meta.pdfUrl() != null) {
      // the page's PDF is a candidate whatever the licence; only an open one is also the work's best_oa_url
      out = out.withPdfCandidates(List.of(new PdfCandidate(meta.pdfUrl(), "PAGE", out.work().license(), false)));
      if (licences.isOpen(out.work().license())) out = withWork(out, meta.pdfUrl(), true);
    }
    return out;
  }

  private static HarvestedWork withoutDate(HarvestedWork hw) {
    return withWork(hw, null, false);
  }

  /** A copy with {@code bestOaUrl} set (when {@code pdf}), or without publication date and year (otherwise). */
  private static HarvestedWork withWork(HarvestedWork hw, @Nullable String pdf, boolean setPdf) {
    Work w = hw.work();
    Work copy = new Work(w.id(), w.openalexId(), w.doi(), w.sourceId(), w.title(),
        setPdf ? w.publicationDate() : null, setPdf ? w.year() : null, w.volume(), w.issue(), w.pages(), w.authors(),
        w.type(), w.language(), w.oaStatus(), w.license(), setPdf ? pdf : w.bestOaUrl(), w.abstractText(),
        w.abstractSource(), w.origin(), w.state(), w.textLevel(), w.codes(), w.taxgroups(), w.hasActs(),
        w.firstSeenAt(), w.modified(), w.abstractJats(), w.pmcid(), w.openalexHasTei(), w.openalexCheckedAt(),
        w.metaLayer(), w.abstractJatsSource(), w.accessLayer(), w.languageSource(), w.titleLang(), w.abstractLang(),
        w.titleEn(), w.titleEnKind());
    return new HarvestedWork(copy, hw.layer(), hw.ids(), hw.declaredLanguage(), hw.texts(), hw.titleLang(),
        hw.abstractLang(), hw.pdfCandidates(), hw.licenceValues());
  }

  private static @Nullable String text(JsonNode n, String field) {
    JsonNode v = n.path(field);
    if (v.isMissingNode() || v.isNull()) return null;
    String s = v.asString().strip();
    return s.isEmpty() ? null : s;
  }
}

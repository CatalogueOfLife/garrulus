package org.catalogueoflife.garrulus.indexer.lookup;

import java.net.URI;
import java.net.URISyntaxException;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.catalogueoflife.garrulus.finder.api.FinderJson;
import org.catalogueoflife.garrulus.indexer.http.CrawlRefused;
import org.catalogueoflife.garrulus.indexer.http.HostRefused;
import org.catalogueoflife.garrulus.indexer.http.HttpProblem;
import org.catalogueoflife.garrulus.indexer.http.PoliteHttp;
import org.catalogueoflife.garrulus.indexer.layer.NotAFeedException;
import org.catalogueoflife.garrulus.indexer.layer.feed.Feed;
import org.catalogueoflife.garrulus.indexer.layer.feed.FeedCheck;
import org.catalogueoflife.garrulus.indexer.layer.feed.FeedItem;
import org.catalogueoflife.garrulus.indexer.layer.feed.FeedItems;
import org.catalogueoflife.garrulus.indexer.layer.feed.FeedTemplates;
import org.catalogueoflife.garrulus.indexer.registry.JournalPage;
import org.catalogueoflife.garrulus.indexer.registry.PageFacts;
import org.catalogueoflife.garrulus.indexer.registry.PageMarkup;
import org.catalogueoflife.garrulus.indexer.registry.RouteHint;
import org.catalogueoflife.garrulus.indexer.registry.SiteKind;
import org.catalogueoflife.garrulus.store.ident.WorkIdentifierMapper;
import org.catalogueoflife.garrulus.store.route.SourceRoute;
import org.catalogueoflife.garrulus.store.route.SourceRouteMapper;
import org.catalogueoflife.garrulus.store.source.Source;
import org.catalogueoflife.garrulus.store.work.WorkMapper;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * The site lookup's engine (spec "Site lookup"), shared by {@code LOOKUP_SITE} ({@link #run}) and feed discovery
 * ({@link #discover}). It writes nothing: no candidate, signal, route or work.
 *
 * <p>Steps, in this order: read the address ({@link JournalPage}: public hosts, DNS pinned, redirects checked, the
 * crawling policy per hop; an address that is no HTML page but parses as a feed is the first candidate, and the feed's
 * site link is read as the page); collect the candidate feeds ({@link FeedCandidates}, templates filled from the page
 * and the journals matched so far); fetch and parse them through {@link PoliteHttp} (the crawling policy; its crawl
 * delays are never shortened); match the known journals, the feeds' DOIs included ({@link JournalMatcher}); decide per
 * feed and journal whether it belongs ({@link FeedCheck}); recommend one feed.
 *
 * <p><b>Deadline.</b> The clock is read once before each fetch (the page, each feed); once it has reached the deadline
 * nothing more is fetched and the feeds left are reported as {@link LookupReport#NOT_CHECKED}. A fetch already started
 * is not cancelled (each has its own time-outs). For the same reason {@link #run} reads every feed in one exchange
 * ({@link PoliteHttp#getOnce}: no retries, no Retry-After waits; a 429 or 5xx is "site unavailable"); {@link #discover},
 * which runs in the background, keeps {@link PoliteHttp#get}'s retries. The crawl delay before a request is still
 * waited for (it is never shortened), so a site with a long {@code Crawl-delay} can take one delay past the deadline.
 *
 * <p>Hosts of {@link ExcludedHosts} are never fetched: not the address, not a candidate, not a redirect target of
 * either (a feed redirected into one is reported as "excluded host"). Candidates on a trusted authority other than
 * the address's own are left out ({@link FeedCandidates#refused}).
 */
@Component
public class SiteLookupService {

  private static final Logger LOG = LoggerFactory.getLogger(SiteLookupService.class);
  /** A feed date more than this many days ahead is left out of a feed's newest date (the feed layer's future cut). */
  static final int FUTURE_DAYS = 7;
  static final String TIME_LIMIT = "the time limit was reached before the page was read";
  static final String NO_ITEMS = "the feed has no items";
  private static final Set<String> USABLE = Set.of("PENDING", "VERIFIED", "ACTIVE");

  private final PoliteHttp http;
  private final JournalPage page;
  private final FeedTemplates templates;
  private final JournalMatcher matcher;
  private final FeedCheck feedCheck;
  private final SourceRouteMapper routes;
  private final ExcludedHosts excluded;
  private final Clock clock;

  @Autowired
  public SiteLookupService(PoliteHttp http, JournalPage page, FeedTemplates templates, JournalMatcher matcher,
      WorkMapper works, WorkIdentifierMapper identifiers, SourceRouteMapper routes, ExcludedHosts excluded,
      Clock clock) {
    this(http, page, templates, matcher, new FeedCheck(works, identifiers), routes, excluded, clock);
  }

  /** {@code clock} is read once before each fetch, to keep the deadline. */
  public SiteLookupService(PoliteHttp http, JournalPage page, FeedTemplates templates, JournalMatcher matcher,
      FeedCheck feedCheck, SourceRouteMapper routes, ExcludedHosts excluded, Clock clock) {
    this.http = http;
    this.page = page;
    this.templates = templates;
    this.matcher = matcher;
    this.feedCheck = feedCheck;
    this.routes = routes;
    this.excluded = excluded;
    this.clock = clock;
  }

  /** The page read, and the address itself when it is a feed (already parsed); or why the lookup failed. */
  private record Read(@Nullable PageFacts facts, @Nullable URI addressFeed, @Nullable Feed feed,
      @Nullable String failed) {
    static Read failed(String reason) {
      return new Read(null, null, null, reason);
    }
  }

  /** What an admin typed. Every failure, an outage included, is the report's {@code failed}; nothing is thrown for it. */
  public LookupReport run(String address, Instant deadline) {
    URI typed = clean(address);
    if (typed == null) return LookupReport.failed(null, LookupReport.INVALID);
    Read read = readAddress(typed, deadline, false);
    if (read.failed() != null) {
      LOG.info("Site lookup of {} failed: {}", typed, read.failed());
      return LookupReport.failed(null, read.failed());
    }
    PageFacts facts = read.facts();
    Map<URI, Feed> parsed = new LinkedHashMap<>();
    if (read.addressFeed() != null) parsed.put(read.addressFeed(), read.feed());
    List<JournalMatcher.Match> first = matcher.match(facts, typed, facts.feedLinks(), Map.of());
    List<FeedCandidates.Candidate> candidates = FeedCandidates.collect(facts, read.addressFeed(),
        first.stream().map(JournalMatcher.Match::source).toList(), templates, false,
        FeedCandidates.refused(excluded, http::trusts, typed));
    Checked checked = check(candidates, parsed, deadline, true);
    List<JournalMatcher.Match> matches = matcher.match(facts, typed,
        candidates.stream().map(FeedCandidates.Candidate::url).toList(), parsed);
    return report(facts, matches, candidates, parsed, checked, deadline);
  }

  /**
   * Feed discovery for one journal: its homepage is read (when it has one), the candidates are its page's feeds and
   * the <em>checked</em> templates whose host matches its homepage's (filled from it and its ISSNs; a journal without a
   * homepage gets none), and the journal is the only match (no site-wide matching).
   * {@code failed} is {@link LookupReport#ROBOTS} or {@link LookupReport#SEARCH_OPT_OUT} (the homepage is refused),
   * {@link LookupReport#SITE_UNAVAILABLE} (an outage: try again later), {@link LookupReport#EXCLUDED_HOST} or
   * {@link LookupReport#NO_HOMEPAGE} (no homepage, so nothing to read and no template). A homepage that cannot be
   * read otherwise (a 404, not HTML) still lets the templates be tried.
   */
  public LookupReport discover(Source journal, Instant deadline) {
    URI home = clean(journal.homepage());
    PageFacts facts = null;
    URI addressFeed = null;
    Map<URI, Feed> parsed = new LinkedHashMap<>();
    if (home != null) {
      Read read = readAddress(home, deadline, true);
      if (read.failed() != null) {
        LOG.info("Feed discovery of source {} ({}): {}", journal.id(), home, read.failed());
        return LookupReport.failed(null, read.failed());
      }
      facts = read.facts();
      addressFeed = read.addressFeed();
      if (addressFeed != null) parsed.put(addressFeed, read.feed());
    }
    List<FeedCandidates.Candidate> candidates = FeedCandidates.collect(facts, addressFeed, List.of(journal), templates,
        true, FeedCandidates.refused(excluded, http::trusts, home));
    if (home == null && candidates.isEmpty()) return LookupReport.failed(null, LookupReport.NO_HOMEPAGE);
    Checked checked = check(candidates, parsed, deadline, false);
    return report(facts, List.of(new JournalMatcher.Match(journal, List.of(), 0)), candidates, parsed, checked,
        deadline);
  }

  // ---- step 1: the address ----

  /**
   * Reads the address as a page, or as a feed when it is no HTML page. {@code lenient} (discovery): a page that cannot
   * be read for good (a 404, neither page nor feed) gives empty facts instead of a failure; refusals and outages still
   * fail.
   */
  private Read readAddress(URI address, Instant deadline, boolean lenient) {
    if (excluded.excluded(address)) return Read.failed(LookupReport.EXCLUDED_HOST);
    if (!timeLeft(deadline)) return Read.failed(TIME_LIMIT);
    JournalPage.Fetched f = page.fetch(address, excluded::excluded);
    if (f.reason() == null) {
      try {
        return new Read(PageFacts.read(f.uri(), f.html()), null, null, null);
      } catch (PageMarkup.TooSlow e) {
        return lenient ? new Read(empty(f.uri(), null), null, null, null) : Read.failed(LookupReport.TOO_SLOW);
      }
    }
    if (!JournalPage.NO_ISSN_FOUND.equals(f.reason())) {
      String reason = pageReason(f);
      boolean forGood = JournalPage.PAGE_UNREACHABLE.equals(f.reason()) && f.crawl() == null && !f.retryable();
      return lenient && forGood ? new Read(empty(address, null), null, null, null) : Read.failed(reason);
    }
    // not HTML: perhaps the address is a feed (read again through the crawling policy, which checks the host too)
    if (!timeLeft(deadline)) return Read.failed(TIME_LIMIT);
    Feed feed;
    try {
      // the admin's lookup waits: one exchange, no retries; discovery runs in the background and may retry
      feed = FeedCheck.read(http, f.uri(), excluded::excluded, !lenient);
    } catch (HostRefused e) {
      return Read.failed(LookupReport.EXCLUDED_HOST);
    } catch (CrawlRefused e) {
      return Read.failed(refusal(e.reason(), LookupReport.ROBOTS));
    } catch (NotAFeedException e) {
      return lenient ? new Read(empty(f.uri(), null), null, null, null) : Read.failed(LookupReport.NOT_A_PAGE);
    } catch (HttpProblem e) {
      if (e.retryable()) return Read.failed(LookupReport.SITE_UNAVAILABLE);
      return lenient ? new Read(empty(f.uri(), null), null, null, null) : Read.failed(LookupReport.UNREADABLE);
    }
    URI feedUrl = f.uri();
    PageFacts facts = empty(feedUrl, feed.title());
    URI site = FeedCandidates.clean(feed.link());
    if (site != null && !site.equals(feedUrl) && !excluded.excluded(site) && timeLeft(deadline)) {
      JournalPage.Fetched p = page.fetch(site, excluded::excluded);
      if (p.reason() == null) {
        try {
          facts = PageFacts.read(p.uri(), p.html());
        } catch (PageMarkup.TooSlow e) {
          // the feed's own facts
        }
      } else {
        LOG.info("Site lookup: the site page {} of the feed {} was not read: {}", site, feedUrl, pageReason(p));
      }
    }
    return new Read(facts, feedUrl, feed, null);
  }

  private static PageFacts empty(URI page, @Nullable String title) {
    return new PageFacts(page, title, List.of(), SiteKind.OTHER, null, List.of(), List.of());
  }

  private static String pageReason(JournalPage.Fetched f) {
    if (JournalPage.EXCLUDED_HOST.equals(f.reason())) return LookupReport.EXCLUDED_HOST;
    if (f.crawl() != null) return refusal(f.crawl(), LookupReport.ROBOTS);
    return switch (f.reason()) {
      case JournalPage.ADDRESS_NOT_PUBLIC -> LookupReport.NOT_PUBLIC;
      case JournalPage.ADDRESS_UNKNOWN -> LookupReport.UNKNOWN_HOST;
      case JournalPage.NO_ISSN_FOUND -> LookupReport.NOT_A_PAGE;
      default -> f.retryable() ? LookupReport.SITE_UNAVAILABLE : LookupReport.UNREADABLE;
    };
  }

  private static String refusal(CrawlRefused.Reason reason, String robots) {
    return switch (reason) {
      case ROBOTS -> robots;
      case SEARCH_OPT_OUT -> LookupReport.SEARCH_OPT_OUT;
      case ROBOTS_UNAVAILABLE -> LookupReport.SITE_UNAVAILABLE;
    };
  }

  // ---- step 3: the feeds ----

  /** The problems of the feeds that could not be used, by URL, and the URLs the deadline left. */
  private record Checked(Map<URI, String> problems, List<String> notChecked) {}

  /**
   * Fetches and parses the candidates in order. {@code once}: single exchanges without retries or Retry-After waits (the
   * admin's lookup, which must keep its deadline); else {@link PoliteHttp#get}'s retries (discovery). A redirect into an
   * excluded host is not followed.
   */
  private Checked check(List<FeedCandidates.Candidate> candidates, Map<URI, Feed> parsed, Instant deadline,
      boolean once) {
    Map<URI, String> problems = new HashMap<>();
    List<String> notChecked = new ArrayList<>();
    boolean late = false;
    for (FeedCandidates.Candidate c : candidates) {
      URI url = c.url();
      if (parsed.containsKey(url)) continue;
      if (late || !timeLeft(deadline)) {
        late = true;
        problems.put(url, LookupReport.NOT_CHECKED);
        notChecked.add(url.toString());
        continue;
      }
      try {
        parsed.put(url, FeedCheck.read(http, url, excluded::excluded, once));
      } catch (HostRefused e) {
        problems.put(url, LookupReport.EXCLUDED_HOST);
      } catch (CrawlRefused e) {
        problems.put(url, refusal(e.reason(), "robots.txt disallows this feed"));
      } catch (NotAFeedException e) {
        problems.put(url, e.getMessage());
      } catch (HttpProblem e) {
        problems.put(url, e.retryable() ? LookupReport.SITE_UNAVAILABLE : e.getMessage());
      } catch (RuntimeException e) {
        LOG.info("Site lookup: the feed {} could not be read: {}", url, e.toString());
        problems.put(url, e.getMessage() != null ? e.getMessage() : e.toString());
      }
    }
    return new Checked(problems, notChecked);
  }

  private boolean timeLeft(Instant deadline) {
    return clock.instant().isBefore(deadline);
  }

  // ---- the report ----

  private LookupReport report(@Nullable PageFacts facts, List<JournalMatcher.Match> matches,
      List<FeedCandidates.Candidate> candidates, Map<URI, Feed> parsed, Checked checked, Instant deadline) {
    List<Source> journals = matches.stream().map(JournalMatcher.Match::source).toList();
    Source best = journals.isEmpty() ? null : journals.getFirst();
    LocalDate lastDay = LocalDate.ofInstant(deadline, ZoneOffset.UTC).plusDays(FUTURE_DAYS);

    List<LookupReport.FeedView> views = new ArrayList<>();
    for (FeedCandidates.Candidate c : candidates) {
      Feed feed = parsed.get(c.url());
      if (feed == null) {
        views.add(new LookupReport.FeedView(c.url().toString(), c.origin(), null, 0, 0, 0, null, Map.of(), false,
            checked.problems().get(c.url()), false));
        continue;
      }
      FeedCheck.Result r = feedCheck.summarise(c.url(), feed, journals);
      views.add(new LookupReport.FeedView(c.url().toString(), c.origin(), format(r.kind()), r.items(), r.doiShare(),
          r.abstractShare(), newest(feed, lastDay), r.belongs(), r.multiJournal(), r.items() == 0 ? NO_ITEMS : null,
          false));
    }
    // recommended: of the feeds that pass for the best match as VERIFY_ROUTE decides (FeedCheck.passes; without a
    // match: that parse with items), the best by DOI share, abstract share, items; the first of equals. A publisher
    // feed (several journals) is never recommended.
    boolean bestHasWorks = best != null && feedCheck.hasWorks(best.id());
    LookupReport.FeedView pick = null;
    for (LookupReport.FeedView v : views) {
      if (v.format() == null || v.items() == 0 || v.multiJournal()) continue;
      if (best != null) {
        FeedCheck.Belongs b = v.belongs().get(best.id());
        if (b == null || !FeedCheck.passes(b, bestHasWorks)) continue;
      }
      if (pick == null || BEST.compare(v, pick) > 0) pick = v;
    }
    List<LookupReport.FeedView> out = new ArrayList<>();
    for (LookupReport.FeedView v : views) {
      out.add(v != pick ? v : new LookupReport.FeedView(v.url(), v.origin(), v.format(), v.items(), v.doiShare(),
          v.abstractShare(), v.newest(), v.belongs(), v.multiJournal(), v.problem(), true));
    }
    return new LookupReport(facts == null ? null : page(facts), matches.stream().map(this::view).toList(), out,
        otherRoutes(facts), checked.notChecked(), null);
  }

  private static LookupReport.Page page(PageFacts facts) {
    return new LookupReport.Page(facts.page().toString(), facts.title(), facts.issns(), facts.kind().name());
  }

  /** A URL as given (stripped), without user info and fragment; null unless an absolute http(s) URL with a host. */
  private static @Nullable URI clean(@Nullable String s) {
    if (s == null || s.isBlank()) return null;
    try {
      return FeedCandidates.clean(new URI(s.strip()));
    } catch (URISyntaxException e) {
      return null;
    }
  }

  static String format(Feed.Kind kind) {
    return switch (kind) {
      case RSS2 -> "RSS 2.0";
      case RSS1 -> "RSS 1.0";
      case ATOM -> "Atom";
    };
  }

  static @Nullable LocalDate newest(Feed feed, LocalDate lastDay) {
    LocalDate newest = null;
    for (FeedItem item : feed.items()) {
      LocalDate d = FeedItems.dateOf(item.date());
      if (d != null && !d.isAfter(lastDay) && (newest == null || d.isAfter(newest))) newest = d;
    }
    return newest;
  }

  static List<LookupReport.RouteHint> otherRoutes(@Nullable PageFacts facts) {
    if (facts == null) return List.of();
    List<LookupReport.RouteHint> out = new ArrayList<>();
    for (RouteHint h : facts.hints()) {
      if ("FEED".equals(h.layer())) continue;
      out.add(new LookupReport.RouteHint(h.layer(), FinderJson.mapper().readTree(h.configJson())));
    }
    return out;
  }

  LookupReport.MatchView view(JournalMatcher.Match m) {
    Source s = m.source();
    boolean usable = false;
    List<String> urls = new ArrayList<>();
    for (SourceRoute r : routes.forSource(s.id())) {
      if (!"FEED".equals(r.layer())) continue;
      if (USABLE.contains(r.status())) usable = true;
      String url = FinderJson.mapper().readTree(r.config()).path("url").asString("");
      if (!url.isBlank()) urls.add(url);
    }
    return new LookupReport.MatchView(s.id(), s.title(), s.tier(), s.publicationStatus(), m.reasons(), m.doiHits(),
        usable, urls);
  }

  static final Comparator<LookupReport.FeedView> BEST = Comparator
      .comparingDouble(LookupReport.FeedView::doiShare)
      .thenComparingDouble(LookupReport.FeedView::abstractShare)
      .thenComparingInt(LookupReport.FeedView::items);
}

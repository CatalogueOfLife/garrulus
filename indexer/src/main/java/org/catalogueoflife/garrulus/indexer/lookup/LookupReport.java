package org.catalogueoflife.garrulus.indexer.lookup;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.catalogueoflife.garrulus.indexer.layer.feed.FeedCheck;
import org.jspecify.annotations.Nullable;
import tools.jackson.databind.JsonNode;

/**
 * What a site lookup found, stored as {@code site_lookup.result} (JSON through {@code FinderJson}, nulls left out).
 *
 * @param page the page read; null when the lookup failed before one was read (or discovery had no homepage)
 * @param matches the known journals, best first ({@link JournalMatcher})
 * @param feeds the candidate feeds in the order they were (or would have been) fetched ({@link FeedCandidates})
 * @param otherRoutes the page's other route hints (OAI, Magtech) with their config; feeds are under {@code feeds}
 * @param notChecked the URLs of the feeds the deadline left unread
 * @param failed why the lookup failed (the lookup's {@code FAILED} reason); null for a lookup that ran
 */
public record LookupReport(@Nullable Page page, List<MatchView> matches, List<FeedView> feeds,
    List<RouteHint> otherRoutes, List<String> notChecked, @Nullable String failed) {

  public static final String ROBOTS = "robots.txt disallows this page";
  public static final String SEARCH_OPT_OUT = "the site asks not to be searched (search=no)";
  public static final String SITE_UNAVAILABLE = "site unavailable, try again later";
  public static final String EXCLUDED_HOST = "excluded host";
  public static final String TOO_SLOW = "the page could not be read in time";
  public static final String NOT_A_PAGE = "the address is neither an HTML page nor a feed";
  public static final String NOT_PUBLIC = "the address is not a public web address";
  public static final String UNKNOWN_HOST = "the address's host does not resolve";
  public static final String UNREADABLE = "the page could not be read";
  public static final String INVALID = "not a web address (http or https)";
  /** Discovery only: a journal without a homepage and without a template its ISSNs fill. */
  public static final String NO_HOMEPAGE = "the journal has no homepage";
  /** A feed's problem when the deadline left it unread. */
  public static final String NOT_CHECKED = "not checked: time limit";

  public LookupReport {
    matches = List.copyOf(matches);
    feeds = List.copyOf(feeds);
    otherRoutes = List.copyOf(otherRoutes);
    notChecked = List.copyOf(notChecked);
  }

  public static LookupReport failed(@Nullable Page page, String reason) {
    return new LookupReport(page, List.of(), List.of(), List.of(), List.of(), reason);
  }

  /** The page read: its final URL (after redirects), title, ISSNs and site kind ({@code OJS}, {@code WORDPRESS}, ...). */
  public record Page(String finalUrl, @Nullable String title, List<String> issns, String kind) {}

  /**
   * A known journal.
   *
   * @param hasFeedRoute it has a FEED route that is ACTIVE, VERIFIED or PENDING
   * @param routeUrls the URLs of its FEED routes, in any status (a feed it has already cannot be added again)
   */
  public record MatchView(long sourceId, String title, @Nullable String tier, @Nullable String publicationStatus,
      List<String> reasons, int doiHits, boolean hasFeedRoute, List<String> routeUrls) {}

  /**
   * A candidate feed.
   *
   * @param origin {@code address}, {@code page}, {@code gateway}, {@code template} or {@code guess}
   * @param format {@code RSS 2.0}, {@code RSS 1.0} or {@code Atom}; null when it was not read or did not parse
   * @param newest the newest item date, dates more than 7 days ahead left out
   * @param belongs per matched journal id
   * @param multiJournal items of several journals (a publisher's feed)
   * @param problem why it could not be used (a refusal, an HTTP error, not a feed, no items, not checked)
   * @param recommended the feed to add: of those that pass for the best match as {@code VERIFY_ROUTE} decides
   *     ({@link FeedCheck#passes}: {@code YES}, or {@code NO_EVIDENCE} for a journal without works), or without a match
   *     of those that parse with items, the highest DOI share, then abstract share, then item count. Discovery adds a
   *     route only for {@code YES}: it must not take this flag as its winner
   */
  public record FeedView(String url, String origin, @Nullable String format, int items, double doiShare,
      double abstractShare, @Nullable LocalDate newest, Map<Long, FeedCheck.Belongs> belongs, boolean multiJournal,
      @Nullable String problem, boolean recommended) {}

  /** A route the page suggests: the layer and its config object. */
  public record RouteHint(String layer, JsonNode config) {}
}

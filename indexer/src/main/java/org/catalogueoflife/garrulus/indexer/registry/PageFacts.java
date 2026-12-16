package org.catalogueoflife.garrulus.indexer.registry;

import java.net.URI;
import java.net.URISyntaxException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.catalogueoflife.garrulus.finder.api.FinderJson;
import org.catalogueoflife.garrulus.store.ident.Issn;
import org.catalogueoflife.garrulus.store.ident.WebUrls;
import org.jspecify.annotations.Nullable;

/**
 * What a journal's web page says, read once for the registration and the site lookup. The page is read from its first
 * 512 KB ({@link PageMarkup}) within {@link #PARSE_BUDGET}; a page that takes longer throws {@link PageMarkup.TooSlow}.
 *
 * @param page the address the page was read from
 * @param title {@code citation_journal_title}, else {@code og:site_name}, at most {@value #MAX_TITLE} code points; on a
 *     page below its site's root {@code og:title} comes before {@code og:site_name}, which there often names the
 *     publisher's platform ("Nature" on www.nature.com/npjsoilecol/), unless it is a generic page title such as "Home"
 *     ({@link #pageTitle})
 * @param issns at most {@value #MAX_ISSNS}: from the {@code citation_issn}, {@code prism.issn}, {@code prism.eissn} and
 *     {@code dc.identifier} metas, else the first {@value #TEXT_ISSNS} in the text, else from a Magtech path
 *     ({@code /EN/<ISSN>/…}); empty when the page names none
 * @param kind {@code MAGTECH} ("Powered by Beijing Magtech" or the Magtech path), else by the generator meta
 *     ({@code OJS}, {@code WORDPRESS}, {@code BLOGGER}), else {@code OTHER}
 * @param ojsBase for an Open Journal Systems page the journal's URL: the part before {@code /gateway/} of its web feed
 *     link on the same site, else up to {@code /index.php/<journal>}, else the page's path without a trailing
 *     {@code /index} or slash; null for any other page
 * @param feedLinks {@code <link rel="alternate">} of type {@code application/rss+xml}, {@code application/atom+xml} or
 *     {@code application/rdf+xml} (at most {@value #MAX_FEEDS}), resolved against the page (and its {@code <base>}),
 *     one per {@link WebUrls#normalise normal form} (the first as given); OJS gateway links first, {@code /rss} before
 *     {@code /rss2} before {@code /atom}, then page order
 * @param hints the MAGTECH route (Magtech site with an ISSN), the OAI route on the journal's {@code /oai} (OJS) and the
 *     FEED route {@code {"url"}} (the OJS gateway {@code /rss} link, else the first feed link; only a feed on the
 *     page's own host, case and {@code www.} ignored, that the caller does not refuse; never a WordPress
 *     {@code /feed/} or a {@code ?feed=} query feed), in that order
 */
public record PageFacts(URI page, @Nullable String title, List<String> issns, SiteKind kind, @Nullable String ojsBase,
    List<URI> feedLinks, List<RouteHint> hints) {

  static final int TEXT_ISSNS = 3;
  static final int MAX_ISSNS = 4;
  static final int MAX_TITLE = 500;
  static final int MAX_FEEDS = 20;
  static final Duration PARSE_BUDGET = Duration.ofSeconds(2);

  private static final Pattern MAGTECH_FOOTER = Pattern.compile("(?i)powered\\s{1,4}by\\s{1,4}beijing\\s{1,4}magtech");
  private static final Pattern MAGTECH_PATH = Pattern.compile("^/(?:CN|EN)/(\\d{4}-\\d{3}[\\dXx])/",
      Pattern.CASE_INSENSITIVE);
  private static final Pattern OJS_PATH = Pattern.compile("^(.*?/index\\.php/[^/]+)");
  private static final List<String> ISSN_METAS = List.of("citation_issn", "prism.issn", "prism.eissn", "dc.identifier");
  private static final Set<String> FEED_TYPES =
      Set.of("application/rss+xml", "application/atom+xml", "application/rdf+xml");
  private static final String GATEWAY = "/gateway/plugin/WebFeedGatewayPlugin/";

  /**
   * Reads the page; no feed host is refused (the FEED hint is still only on the page's own host).
   *
   * @throws PageMarkup.TooSlow when reading takes longer than {@link #PARSE_BUDGET}
   */
  public static PageFacts read(URI uri, String html) {
    return read(uri, html, u -> false);
  }

  /**
   * Reads the page; a feed {@code refusedFeed} names (an excluded host, a trusted authority) is never the FEED hint. The
   * feed links list it all the same.
   *
   * @throws PageMarkup.TooSlow when reading takes longer than {@link #PARSE_BUDGET}
   */
  public static PageFacts read(URI uri, String html, Predicate<URI> refusedFeed) {
    long until = System.nanoTime() + PARSE_BUDGET.toNanos();
    PageMarkup page = PageMarkup.scan(html, until);
    Map<String, List<String>> metas = page.metas();
    CharSequence text = new Budgeted(page.text(), until);

    LinkedHashSet<String> found = new LinkedHashSet<>();
    for (String name : ISSN_METAS) {
      for (String v : metas.getOrDefault(name, List.of())) {
        String n = Issn.normalise(v);
        if (n != null) found.add(n);
        else found.addAll(Issn.all(new Budgeted(v, until)));
      }
    }
    if (found.isEmpty()) Issn.all(text).stream().limit(TEXT_ISSNS).forEach(found::add);
    Matcher magtechPath = MAGTECH_PATH.matcher(uri.getRawPath() == null ? "" : uri.getRawPath());
    String pathIssn = magtechPath.find() ? Issn.normalise(magtechPath.group(1)) : null;
    if (found.isEmpty() && pathIssn != null) found.add(pathIssn);
    List<String> issns = found.stream().limit(MAX_ISSNS).toList();

    List<String> generators = metas.getOrDefault("generator", List.of()).stream()
        .map(g -> g.strip().toLowerCase(Locale.ROOT)).toList();
    boolean magtech = pathIssn != null || MAGTECH_FOOTER.matcher(text).find();
    boolean ojs = generators.stream().anyMatch(g -> g.contains("open journal systems"));
    SiteKind kind = magtech ? SiteKind.MAGTECH
        : ojs ? SiteKind.OJS
        : generators.stream().anyMatch(g -> g.contains("wordpress")) ? SiteKind.WORDPRESS
        : generators.stream().anyMatch(g -> g.contains("blogger")) ? SiteKind.BLOGGER
        : SiteKind.OTHER;

    URI base = uri;
    if (page.baseHref() != null) {
      try {
        base = uri.resolve(new URI(page.baseHref()));
      } catch (URISyntaxException | IllegalArgumentException e) {
        // an unusable base: the page's own address
      }
    }
    String ojsBase = ojs ? ojsJournal(uri, base, page.links()) : null;

    List<RouteHint> hints = new ArrayList<>();
    if (magtech && !issns.isEmpty()) {
      Map<String, Object> cfg = new LinkedHashMap<>();
      cfg.put("site", origin(uri));
      cfg.put("issn", pathIssn != null ? pathIssn : issns.getFirst());
      hints.add(new RouteHint("MAGTECH", FinderJson.mapper().writeValueAsString(cfg)));
    }
    if (ojs) {
      Map<String, Object> cfg = new LinkedHashMap<>();
      cfg.put("base", ojsBase + "/oai");
      cfg.put("prefix", "oai_dc");
      cfg.put("issns", issns);
      hints.add(new RouteHint("OAI", FinderJson.mapper().writeValueAsString(cfg)));
    }
    List<URI> feeds = feedLinks(base, page.links());
    URI feed = feedHint(uri, feeds, kind, refusedFeed);
    if (feed != null) {
      hints.add(new RouteHint("FEED", FinderJson.mapper().writeValueAsString(Map.of("url", feed.toString()))));
    }
    return new PageFacts(uri, cap(title(uri, metas)), issns, kind, ojsBase,
        feeds, List.copyOf(hints));
  }

  /**
   * The feed to suggest as a route, of the feeds on the page's own host ({@link #siteHost}) that {@code refused} does
   * not name: an OJS gateway {@code /rss} link (RSS 1.0), else the first feed link. A WordPress page's {@code /feed}
   * and {@code /feed/} endpoints (posts, comments) and any {@code ?feed=} query feed (WordPress without pretty links)
   * are never suggested: a registration's hint is fetched after the promotion with no other filter.
   */
  private static @Nullable URI feedHint(URI page, List<URI> feeds, SiteKind kind, Predicate<URI> refused) {
    String own = siteHost(page);
    List<URI> ownFeeds = feeds.stream()
        .filter(f -> own != null && own.equals(siteHost(f)) && !refused.test(f))
        .toList();
    for (URI f : ownFeeds) {
      if (gatewayRank(f) == 0) return f;
    }
    for (URI f : ownFeeds) {
      if (kind == SiteKind.WORDPRESS && f.getRawPath() != null && f.getRawPath().matches("(?s).*/feed/?")) continue;
      if (queryFeed(f)) continue;
      return f;
    }
    return null;
  }

  /** The host in lower case without a trailing dot and a leading {@code www.}; null without a host. */
  static @Nullable String siteHost(URI uri) {
    String host = uri.getHost();
    if (host == null) return null;
    host = host.toLowerCase(Locale.ROOT);
    if (host.endsWith(".")) host = host.substring(0, host.length() - 1);
    return host.startsWith("www.") ? host.substring(4) : host;
  }

  /** True for a URL with a {@code feed} query parameter ({@code ?feed=rss2}, {@code ?p=3&feed=atom}). */
  static boolean queryFeed(URI uri) {
    String q = uri.getRawQuery();
    if (q == null) return false;
    for (String param : q.split("[&;]")) {
      int eq = param.indexOf('=');
      if ((eq < 0 ? param : param.substring(0, eq)).equalsIgnoreCase("feed")) return true;
    }
    return false;
  }

  private static List<URI> feedLinks(URI base, List<Map<String, String>> links) {
    List<URI> found = new ArrayList<>();
    Set<String> seen = new HashSet<>();
    for (Map<String, String> a : links) {
      if (!hasToken(a.get("rel"), "alternate")) continue;
      String type = a.getOrDefault("type", "");
      int semi = type.indexOf(';');
      if (!FEED_TYPES.contains((semi < 0 ? type : type.substring(0, semi)).strip().toLowerCase(Locale.ROOT))) continue;
      String href = a.get("href");
      if (href == null || href.isBlank()) continue;
      URI resolved;
      try {
        resolved = base.resolve(new URI(PageMarkup.unescape(href).strip()));
      } catch (URISyntaxException | IllegalArgumentException e) {
        continue;
      }
      String normal = WebUrls.normalise(resolved.toString());
      if (normal != null && seen.add(normal)) found.add(resolved);
    }
    // stable: the OJS gateway links first by feed format, the others after them in page order
    found.sort(Comparator.comparingInt(PageFacts::gatewayRank));
    return found.size() > MAX_FEEDS ? List.copyOf(found.subList(0, MAX_FEEDS)) : List.copyOf(found);
  }

  private static int gatewayRank(URI feed) {
    String path = feed.getRawPath() == null ? "" : feed.getRawPath();
    int g = path.indexOf(GATEWAY);
    if (g < 0) return 10;
    return switch (path.substring(g + GATEWAY.length()).replaceAll("/+$", "")) {
      case "rss" -> 0;
      case "rss2" -> 1;
      case "atom" -> 2;
      default -> 3;
    };
  }

  private static boolean hasToken(@Nullable String value, String token) {
    if (value == null) return false;
    for (String t : value.strip().split("\\s+")) {
      if (t.equalsIgnoreCase(token)) return true;
    }
    return false;
  }

  /**
   * The journal's URL on an OJS site: the part before {@code /gateway/} of its web feed link on the same site, else up
   * to {@code /index.php/<journal>}, else the page's path without a trailing {@code /index} or slash.
   */
  static String ojsJournal(URI page, URI base, List<Map<String, String>> links) {
    String origin = origin(page);
    for (Map<String, String> a : links) {
      String href = a.get("href");
      int gateway = href == null ? -1 : href.indexOf("/gateway/plugin/");
      if (gateway > 0 && hasToken(a.get("rel"), "alternate")) {
        try {
          URI feed = base.resolve(new URI(PageMarkup.unescape(href.substring(0, gateway)).strip()));
          if (feed.getScheme() != null && origin(feed).equalsIgnoreCase(origin)) return feed.toString();
        } catch (URISyntaxException | IllegalArgumentException e) {
          // an unusable link: the path rules below
        }
      }
    }
    String path = page.getRawPath() == null ? "" : page.getRawPath();
    Matcher m = OJS_PATH.matcher(path);
    if (m.find()) return origin + m.group(1);
    path = path.replaceAll("/+$", "").replaceAll("/index$", "");
    return origin + path;
  }

  /** {@code scheme://host[:port]} of the page. */
  private static String origin(URI uri) {
    return uri.getScheme().toLowerCase(Locale.ROOT) + "://" + uri.getRawAuthority();
  }

  /** At most {@value #MAX_TITLE} code points, on one line. */
  private static @Nullable String cap(@Nullable String title) {
    if (title == null) return null;
    String t = title.replaceAll("[\\p{Cntrl}\\s]+", " ").strip();
    return t.codePointCount(0, t.length()) <= MAX_TITLE ? t : t.substring(0, t.offsetByCodePoints(0, MAX_TITLE));
  }

  /** Page titles that name no journal: {@code og:title} of a journal's home or about page. */
  private static final Set<String> GENERIC_TITLES = Set.of("home", "homepage", "home page", "welcome", "index",
      "start", "main", "about", "about us", "about the journal", "journal home", "journal homepage");
  /** The separators of a page title's parts ("Home | Journal X", "Journal of X – Publisher"). */
  private static final Pattern TITLE_PARTS = Pattern.compile("\\s+[|–—:-]\\s+");

  /** The journal's title as the page gives it (see {@link PageFacts#title()}). */
  static @Nullable String title(URI uri, Map<String, List<String>> metas) {
    String citation = firstOf(metas, "citation_journal_title");
    if (citation != null) return citation;
    String site = firstOf(metas, "og:site_name");
    String path = uri.getRawPath();
    if (path != null && !path.isEmpty() && !path.equals("/")) {
      String page = pageTitle(firstOf(metas, "og:title"), site);
      if (page != null) return page;
    }
    return site;
  }

  /**
   * {@code og:title} as a journal title: its parts without the generic ones ("Home") and without the site's own name;
   * the one part left, the whole title when several are left, null when none is (the site's name then stands).
   */
  static @Nullable String pageTitle(@Nullable String ogTitle, @Nullable String site) {
    if (ogTitle == null) return null;
    String t = ogTitle.replaceAll("[\\p{Cntrl}\\s]+", " ").strip();
    String siteName = site == null ? "" : site.replaceAll("[\\p{Cntrl}\\s]+", " ").strip();
    List<String> left = new ArrayList<>();
    for (String part : TITLE_PARTS.split(t)) {
      String q = part.strip();
      if (q.isEmpty() || GENERIC_TITLES.contains(q.toLowerCase(Locale.ROOT)) || q.equalsIgnoreCase(siteName)) continue;
      left.add(q);
    }
    return left.isEmpty() ? null : left.size() == 1 ? left.getFirst() : t;
  }

  private static @Nullable String firstOf(Map<String, List<String>> metas, String... names) {
    for (String n : names) {
      for (String v : metas.getOrDefault(n, List.of())) {
        if (!v.isBlank()) return v;
      }
    }
    return null;
  }

  /** A text whose reading by a regular expression stops at the deadline. */
  private record Budgeted(CharSequence text, long until) implements CharSequence {
    @Override
    public int length() {
      return text.length();
    }

    @Override
    public char charAt(int index) {
      if ((index & 0x3FF) == 0 && System.nanoTime() > until) throw new PageMarkup.TooSlow();
      return text.charAt(index);
    }

    @Override
    public CharSequence subSequence(int start, int end) {
      return new Budgeted(text.subSequence(start, end), until);
    }

    @Override
    public String toString() {
      return text.toString();
    }
  }
}

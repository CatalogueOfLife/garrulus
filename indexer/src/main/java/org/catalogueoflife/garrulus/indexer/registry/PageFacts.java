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
 * @param title {@code citation_journal_title} or {@code og:site_name}, at most {@value #MAX_TITLE} code points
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
 *     FEED route {@code {"url"}} (the OJS gateway {@code /rss} link, else the first feed link; not a WordPress
 *     {@code /feed/}), in that order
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
   * Reads the page.
   *
   * @throws PageMarkup.TooSlow when reading takes longer than {@link #PARSE_BUDGET}
   */
  public static PageFacts read(URI uri, String html) {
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
    URI feed = feedHint(feeds, kind);
    if (feed != null) {
      hints.add(new RouteHint("FEED", FinderJson.mapper().writeValueAsString(Map.of("url", feed.toString()))));
    }
    return new PageFacts(uri, cap(firstOf(metas, "citation_journal_title", "og:site_name")), issns, kind, ojsBase,
        feeds, List.copyOf(hints));
  }

  /**
   * The feed to suggest as a route: an OJS gateway {@code /rss} link (RSS 1.0), else the first feed link. A WordPress
   * page's {@code /feed} and {@code /feed/} endpoints (posts, comments) are never suggested.
   */
  private static @Nullable URI feedHint(List<URI> feeds, SiteKind kind) {
    for (URI f : feeds) {
      if (gatewayRank(f) == 0) return f;
    }
    for (URI f : feeds) {
      if (kind == SiteKind.WORDPRESS && f.getRawPath() != null && f.getRawPath().matches("(?s).*/feed/?")) continue;
      return f;
    }
    return null;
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

package org.catalogueoflife.garrulus.indexer.lookup;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.function.Predicate;
import org.catalogueoflife.garrulus.indexer.layer.feed.FeedTemplates;
import org.catalogueoflife.garrulus.indexer.registry.PageFacts;
import org.catalogueoflife.garrulus.indexer.registry.SiteKind;
import org.catalogueoflife.garrulus.store.ident.WebUrls;
import org.catalogueoflife.garrulus.store.source.Source;
import org.jspecify.annotations.Nullable;

/**
 * The feeds a site lookup (or feed discovery) checks, in the order they are fetched, at most {@value #MAX}:
 * <ol>
 *   <li>the address itself when it is a feed ({@code address});</li>
 *   <li>the page's feed links ({@code page}), the OJS gateway links on the page's own origin (scheme, host and port)
 *       first by format ({@code rss}, {@code rss2}, {@code atom}), the others in page order;</li>
 *   <li>the OJS gateway {@code <ojs>/gateway/plugin/WebFeedGatewayPlugin/rss} of an OJS page ({@code gateway});</li>
 *   <li>the publisher templates ({@code template}), filled from the page's address and ISSNs, then from each matched
 *       journal's homepage and ISSNs;</li>
 *   <li>for a WordPress site, {@code /feed/} at the site root ({@code guess}).</li>
 * </ol>
 * An OJS announcement feed is replaced by the article feed of the same format ({@link #articleFeed}). One candidate per
 * {@link WebUrls#normalise normal form} (the first wins), user info and fragment removed, refused
 * ones left out (templates included): hosts of {@link ExcludedHosts}, and trusted authorities (a configured service or a
 * {@code garrulus.http.trusted-hosts} entry, which skip the public-host check) other than the looked-up address's own,
 * so a page cannot make the lookup fetch a local service ({@link #refused}).
 */
public final class FeedCandidates {

  /** At most this many feeds are checked per lookup. */
  public static final int MAX = 6;

  private static final String GATEWAY = "/gateway/plugin/WebFeedGatewayPlugin/";
  private static final String ANNOUNCEMENTS = "/gateway/plugin/AnnouncementFeedGatewayPlugin/";

  /** A feed to check and where it came from: {@code address}, {@code page}, {@code gateway}, {@code template}, {@code guess}. */
  public record Candidate(URI url, String origin) {}

  private FeedCandidates() {}

  /**
   * @param facts the page read; null when there is none (discovery of a journal without a homepage: only its templates)
   * @param addressFeed the address, when it is itself a feed
   * @param journals the journals matched so far, whose homepages and ISSNs fill templates
   * @param checkedOnly discovery: only template rows fetched live and passed, and none for a journal without a homepage
   *     (a row's host must match the homepage's; the lookup fills ISSN-only rows of any host for such a journal)
   */
  public static List<Candidate> collect(@Nullable PageFacts facts, @Nullable URI addressFeed, List<Source> journals,
      FeedTemplates templates, boolean checkedOnly, ExcludedHosts excluded) {
    return collect(facts, addressFeed, journals, templates, checkedOnly, refused(excluded, u -> false, null));
  }

  /** As above; {@code refused} names the candidates left out ({@link #refused}). */
  public static List<Candidate> collect(@Nullable PageFacts facts, @Nullable URI addressFeed, List<Source> journals,
      FeedTemplates templates, boolean checkedOnly, Predicate<URI> refused) {
    Collector out = new Collector(refused);
    if (addressFeed != null) out.add(addressFeed, "address");
    if (facts != null) {
      String own = origin(facts.page());
      List<URI> links = new ArrayList<>(facts.feedLinks());
      links.sort(Comparator.comparingInt(u -> own != null && own.equals(origin(u)) ? gatewayRank(u) : 10));
      for (URI link : links) out.add(link, "page");
      if (facts.ojsBase() != null) out.add(uri(stripSlashes(facts.ojsBase()) + GATEWAY + "rss"), "gateway");
      for (FeedTemplates.Candidate c : templates.expand(facts.page(), facts.issns(), facts.ojsBase(), checkedOnly)) {
        out.add(c.url(), "template");
      }
    }
    for (Source j : journals) {
      URI home = homepage(j.homepage());
      // discovery asks a publisher's host only for a journal whose homepage is on it (no blind requests by ISSN)
      if (home == null && checkedOnly) continue;
      List<String> issns = new ArrayList<>(j.issns() == null ? List.of() : j.issns());
      if (j.issnL() != null && !issns.contains(j.issnL())) issns.add(j.issnL());
      for (FeedTemplates.Candidate c : templates.expand(home, issns, null, checkedOnly)) {
        out.add(c.url(), "template");
      }
    }
    if (facts != null && facts.kind() == SiteKind.WORDPRESS && origin(facts.page()) != null) {
      out.add(uri(origin(facts.page()) + "/feed/"), "guess");
    }
    return out.found.size() > MAX ? List.copyOf(out.found.subList(0, MAX)) : List.copyOf(out.found);
  }

  /**
   * The candidates a lookup leaves out: an excluded host, or a trusted authority ({@code trusted}, PoliteHttp's trust)
   * other than the authority of the looked-up {@code address} (a lookup of a trusted host itself stays possible).
   */
  public static Predicate<URI> refused(ExcludedHosts excluded, Predicate<URI> trusted, @Nullable URI address) {
    String own = origin(address);
    return u -> excluded.excluded(u) || trusted.test(u) && (own == null || !own.equals(origin(u)));
  }

  private static final class Collector {
    final Predicate<URI> refused;
    final List<Candidate> found = new ArrayList<>();
    final Set<String> seen = new HashSet<>();

    Collector(Predicate<URI> refused) {
      this.refused = refused;
    }

    void add(@Nullable URI raw, String origin) {
      URI url = articleFeed(clean(raw));
      if (url == null || refused.test(url)) return;
      String normal = WebUrls.normalise(url.toString());
      if (normal != null && seen.add(normal)) found.add(new Candidate(url, origin));
    }
  }

  /**
   * An OJS announcement feed ({@code /gateway/plugin/AnnouncementFeedGatewayPlugin/<format>}, the journal's news, which
   * many OJS pages link) as the article feed of the same format ({@code WebFeedGatewayPlugin}); any other URL as it is.
   */
  static @Nullable URI articleFeed(@Nullable URI u) {
    if (u == null || u.getRawPath() == null || !u.getRawPath().contains(ANNOUNCEMENTS)) return u;
    URI out = uri(u.toString().replace(ANNOUNCEMENTS, GATEWAY));
    return out == null ? u : out;
  }

  /** The URL without user info and fragment; null for anything but an absolute http(s) URL. */
  static @Nullable URI clean(@Nullable URI u) {
    if (u == null || u.getScheme() == null || u.getRawAuthority() == null) return null;
    String scheme = u.getScheme().toLowerCase(Locale.ROOT);
    if (!scheme.equals("http") && !scheme.equals("https")) return null;
    String authority = u.getRawAuthority();
    authority = authority.substring(authority.lastIndexOf('@') + 1);
    StringBuilder s = new StringBuilder(scheme).append("://").append(authority)
        .append(u.getRawPath() == null ? "" : u.getRawPath());
    if (u.getRawQuery() != null) s.append('?').append(u.getRawQuery());
    URI out = uri(s.toString());
    return out == null || out.getHost() == null ? null : out;
  }

  private static @Nullable URI homepage(@Nullable String homepage) {
    if (homepage == null || homepage.isBlank()) return null;
    return clean(uri(homepage.strip()));
  }

  private static @Nullable URI uri(String s) {
    try {
      return new URI(s);
    } catch (URISyntaxException e) {
      return null;
    }
  }

  /** {@code scheme://host[:port]}, lower case, the default port left out; null without a host. */
  static @Nullable String origin(@Nullable URI u) {
    if (u == null || u.getScheme() == null || u.getHost() == null) return null;
    String scheme = u.getScheme().toLowerCase(Locale.ROOT);
    int port = u.getPort();
    boolean dflt = port == -1 || (scheme.equals("http") && port == 80) || (scheme.equals("https") && port == 443);
    return scheme + "://" + u.getHost().toLowerCase(Locale.ROOT) + (dflt ? "" : ":" + port);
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

  private static String stripSlashes(String s) {
    int end = s.length();
    while (end > 0 && s.charAt(end - 1) == '/') end--;
    return s.substring(0, end);
  }
}

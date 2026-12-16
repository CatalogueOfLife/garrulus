package org.catalogueoflife.garrulus.indexer.lookup;

import java.net.URI;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import org.catalogueoflife.garrulus.indexer.layer.feed.Feed;
import org.catalogueoflife.garrulus.indexer.layer.feed.FeedItem;
import org.catalogueoflife.garrulus.indexer.registry.PageFacts;
import org.catalogueoflife.garrulus.store.ident.Issn;
import org.catalogueoflife.garrulus.store.registry.IssnLinkMapper;
import org.catalogueoflife.garrulus.store.route.SourceRouteMapper;
import org.catalogueoflife.garrulus.store.source.HomepageHost;
import org.catalogueoflife.garrulus.store.source.JournalTitleKey;
import org.catalogueoflife.garrulus.store.source.Source;
import org.catalogueoflife.garrulus.store.source.SourceMapper;
import org.catalogueoflife.garrulus.store.work.WorkMapper;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Component;

/**
 * The known journals a looked-up site belongs to, each with its reasons:
 * <ul>
 *   <li>{@code issn}: an ISSN of the page is one of the journal's (or its ISSN-L);</li>
 *   <li>{@code issn-l}: through {@code issn_link}, the page's ISSN shares its ISSN-L with one of the journal's;</li>
 *   <li>{@code homepage-host}: the journal's homepage is on the host of the address (or of the page it led to), counted
 *       only when at most {@value #MAX_HOST_JOURNALS} journals share that host;</li>
 *   <li>{@code homepage-path}: on a host more journals share (a platform), the homepage is the address or a prefix of it
 *       (or the address one of the homepage); the platform's root names no journal;</li>
 *   <li>{@code route-url}: one of the journal's route URLs is the address, the page, a candidate feed or the OJS OAI
 *       endpoint (all in the normal form of the admin site search);</li>
 *   <li>{@code title}: the journal's title is the page title (case ignored), or, for a journal found by another reason,
 *       has its {@link JournalTitleKey};</li>
 *   <li>{@code feed-dois}: DOIs of the parsed feeds' items are works of the journal ({@link Match#doiHits()}).</li>
 * </ul>
 * A page that names ISSNs contradicts a journal with ISSNs of its own, none of them the page's: such a journal is dropped
 * unless an ISSN (through {@code issn_link}) or its works in the feeds hold it, so a platform's brand in a title or a
 * shared route URL ("Nature" on www.nature.com/npjsoilecol/) names no journal.
 * At most {@value #MAX} journals, by number of reasons, then DOI hits, then id. Ceased or excluded journals are kept:
 * the report shows their status.
 */
@Component
public class JournalMatcher {

  public static final int MAX = 5;
  static final int MAX_HOST_JOURNALS = 3;

  /** A known journal and why it matches; {@code doiHits} counts the distinct feed DOIs that are its works. */
  public record Match(Source source, List<String> reasons, int doiHits) {}

  private final SourceMapper sources;
  private final IssnLinkMapper issnLinks;
  private final SourceRouteMapper routes;
  private final WorkMapper works;

  public JournalMatcher(SourceMapper sources, IssnLinkMapper issnLinks, SourceRouteMapper routes, WorkMapper works) {
    this.sources = sources;
    this.issnLinks = issnLinks;
    this.routes = routes;
    this.works = works;
  }

  /** A journal while it is being matched. */
  private static final class Found {
    final Source source;
    final Set<String> reasons = new LinkedHashSet<>();
    int doiHits;

    Found(Source source) {
      this.source = source;
    }
  }

  /**
   * @param facts the page read (its {@code page} is the final URL after redirects)
   * @param address the address as typed
   * @param feeds the candidate feeds
   * @param parsed the feeds that parsed, by URL; empty before the feeds are read
   */
  public List<Match> match(PageFacts facts, URI address, List<URI> feeds, Map<URI, Feed> parsed) {
    Map<Long, Found> found = new LinkedHashMap<>();

    // ISSNs of the page, then their ISSN-L siblings
    Set<String> issns = new LinkedHashSet<>();
    for (String s : facts.issns()) {
      String n = Issn.normalise(s);
      if (n != null) issns.add(n);
    }
    for (String issn : issns) {
      for (Source s : sources.findByIssn(issn)) add(found, s, "issn");
    }
    Set<String> linked = new LinkedHashSet<>();
    for (String issn : issns) {
      String l = issnLinks.issnL(issn);
      if (l == null) continue;
      linked.add(l);
      linked.addAll(issnLinks.siblings(l));
    }
    linked.removeAll(issns);
    for (String sibling : linked) {
      for (Source s : sources.findByIssn(sibling)) {
        if (!found.containsKey(s.id())) add(found, s, "issn-l");
      }
    }

    // the homepage: by host on a host few journals share, else by path
    Set<String> addresses = new LinkedHashSet<>();
    String typed = norm(address.toString());
    String finalUrl = norm(facts.page().toString());
    if (typed != null) addresses.add(stripQuery(typed));
    if (finalUrl != null) addresses.add(stripQuery(finalUrl));
    Set<String> hosts = new LinkedHashSet<>();
    for (URI u : List.of(address, facts.page())) {
      String h = HomepageHost.of(u.toString());
      if (h != null) hosts.add(h);
    }
    for (String host : hosts) {
      List<Source> onHost = sources.listByHomepageHost(host);
      if (onHost.size() <= MAX_HOST_JOURNALS) {
        for (Source s : onHost) add(found, s, "homepage-host");
        continue;
      }
      for (Source s : onHost) {
        String home = norm(s.homepage());
        if (home == null) continue;
        home = stripQuery(home);
        for (String a : addresses) {
          if (a.indexOf('/') < 0) continue; // the platform's root names no journal
          if (a.equals(home) || a.startsWith(home + "/") || home.startsWith(a + "/")) {
            add(found, s, "homepage-path");
            break;
          }
        }
      }
    }

    // routes
    Set<String> routeUrls = new LinkedHashSet<>();
    if (typed != null) routeUrls.add(typed);
    if (finalUrl != null) routeUrls.add(finalUrl);
    for (URI f : feeds) {
      String n = norm(f.toString());
      if (n != null) routeUrls.add(n);
    }
    if (facts.ojsBase() != null) {
      String oai = norm(facts.ojsBase() + "/oai");
      if (oai != null) routeUrls.add(oai);
    }
    if (!routeUrls.isEmpty()) {
      for (Long id : routes.sourceIdsByRouteUrl(List.copyOf(routeUrls))) add(found, id, "route-url");
    }

    // the title: exact (case ignored), or the title key of a journal found otherwise
    String title = facts.title() == null ? null : facts.title().strip();
    if (title != null && !title.isEmpty()) {
      for (Long id : sources.idsByTitle(title)) add(found, id, "title");
      String key = JournalTitleKey.of(title);
      if (key != null) {
        for (Found f : found.values()) {
          if (key.equals(JournalTitleKey.of(f.source.title()))) f.reasons.add("title");
        }
      }
    }

    // DOIs of the feeds' items that are works
    Set<String> dois = new LinkedHashSet<>();
    for (Feed feed : parsed.values()) {
      for (FeedItem item : feed.items()) {
        if (item.doi() != null) dois.add(item.doi());
      }
    }
    if (!dois.isEmpty()) {
      for (Map<String, Object> row : works.sourcesByDois(List.copyOf(dois))) {
        Object id = row.get("source_id");
        Object n = row.get("n");
        if (!(id instanceof Number sid) || !(n instanceof Number hits)) continue;
        Found f = add(found, sid.longValue(), "feed-dois");
        if (f != null) f.doiHits = hits.intValue();
      }
    }

    if (!issns.isEmpty()) found.values().removeIf(f -> contradicted(f, issns));

    List<Found> all = new ArrayList<>(found.values());
    all.sort(Comparator.comparingInt((Found f) -> -f.reasons.size())
        .thenComparingInt(f -> -f.doiHits)
        .thenComparingLong(f -> f.source.id()));
    List<Match> out = new ArrayList<>();
    for (Found f : all.subList(0, Math.min(MAX, all.size()))) {
      out.add(new Match(f.source, List.copyOf(f.reasons), f.doiHits));
    }
    return out;
  }

  /** A journal the page's ISSNs speak against: its own ISSNs are none of them, and no ISSN or feed DOI holds it. */
  static boolean contradicted(Found f, Set<String> pageIssns) {
    if (f.reasons.contains("issn") || f.reasons.contains("issn-l") || f.doiHits > 0) return false;
    Set<String> own = new LinkedHashSet<>();
    if (f.source.issns() != null) {
      for (String s : f.source.issns()) {
        String n = Issn.normalise(s);
        if (n != null) own.add(n);
      }
    }
    String l = Issn.normalise(f.source.issnL());
    if (l != null) own.add(l);
    return !own.isEmpty() && own.stream().noneMatch(pageIssns::contains);
  }

  private static Found add(Map<Long, Found> found, Source s, String reason) {
    Found f = found.computeIfAbsent(s.id(), k -> new Found(s));
    f.reasons.add(reason);
    return f;
  }

  private @Nullable Found add(Map<Long, Found> found, long id, String reason) {
    Found f = found.get(id);
    if (f == null) {
      Source s = sources.get(id);
      if (s == null) return null;
      f = new Found(s);
      found.put(id, f);
    }
    f.reasons.add(reason);
    return f;
  }

  /**
   * The normal form of the admin site search, as {@code SourceMapper.norm} writes it in SQL: no trailing slash, lower
   * case, no {@code http(s)://}, no leading {@code www.}. Null for null or blank.
   */
  static @Nullable String norm(@Nullable String url) {
    if (url == null || url.isBlank()) return null;
    String s = url.strip();
    int end = s.length();
    while (end > 0 && s.charAt(end - 1) == '/') end--;
    return s.substring(0, end).toLowerCase(Locale.ROOT).replaceFirst("^https?://(www\\.)?", "");
  }

  private static String stripQuery(String normal) {
    int cut = normal.length();
    for (char c : new char[] {'?', '#'}) {
      int i = normal.indexOf(c);
      if (i >= 0 && i < cut) cut = i;
    }
    String s = normal.substring(0, cut);
    int end = s.length();
    while (end > 0 && s.charAt(end - 1) == '/') end--;
    return s.substring(0, end);
  }
}

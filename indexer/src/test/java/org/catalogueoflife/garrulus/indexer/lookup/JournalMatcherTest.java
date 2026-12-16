package org.catalogueoflife.garrulus.indexer.lookup;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.net.URI;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.catalogueoflife.garrulus.indexer.layer.feed.Feed;
import org.catalogueoflife.garrulus.indexer.layer.feed.FeedItem;
import org.catalogueoflife.garrulus.indexer.registry.PageFacts;
import org.catalogueoflife.garrulus.indexer.registry.SiteKind;
import org.catalogueoflife.garrulus.store.registry.IssnLinkMapper;
import org.catalogueoflife.garrulus.store.route.SourceRouteMapper;
import org.catalogueoflife.garrulus.store.source.Source;
import org.catalogueoflife.garrulus.store.source.SourceMapper;
import org.catalogueoflife.garrulus.store.work.WorkMapper;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

class JournalMatcherTest {

  SourceMapper sources;
  IssnLinkMapper issnLinks;
  SourceRouteMapper routes;
  WorkMapper works;
  JournalMatcher matcher;
  final Map<Long, Source> byId = new HashMap<>();

  @BeforeEach
  void setUp() {
    sources = mock(SourceMapper.class);
    issnLinks = mock(IssnLinkMapper.class);
    routes = mock(SourceRouteMapper.class);
    works = mock(WorkMapper.class);
    when(sources.findByIssn(anyString())).thenReturn(List.of());
    when(sources.listByHomepageHost(anyString())).thenReturn(List.of());
    when(sources.idsByTitle(anyString())).thenReturn(List.of());
    when(routes.sourceIdsByRouteUrl(anyList())).thenReturn(List.of());
    when(works.sourcesByDois(anyList())).thenReturn(List.of());
    when(sources.get(anyLong())).thenAnswer(i -> byId.get(i.<Long>getArgument(0)));
    matcher = new JournalMatcher(sources, issnLinks, routes, works);
  }

  private Source journal(long id, String title, @Nullable String homepage, String... issns) {
    Source s = new Source(id, null, null, List.of(issns), title, null, null, null, null, "FOLLOWED", "MANUAL", null, true,
        null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, homepage);
    byId.put(id, s);
    return s;
  }

  private static PageFacts facts(String page, @Nullable String title, List<String> issns, @Nullable String ojs) {
    return new PageFacts(URI.create(page), title, issns, ojs == null ? SiteKind.OTHER : SiteKind.OJS, ojs, List.of(),
        List.of());
  }

  private static Map<Long, List<String>> reasons(List<JournalMatcher.Match> matches) {
    Map<Long, List<String>> out = new java.util.LinkedHashMap<>();
    for (JournalMatcher.Match m : matches) out.put(m.source().id(), m.reasons());
    return out;
  }

  @Test
  void issnAndIssnL() {
    Source a = journal(1, "Alpha", null, "1234-5679");
    Source b = journal(2, "Beta", null, "2345-6787");
    when(sources.findByIssn("1234-5679")).thenReturn(List.of(a));
    when(issnLinks.issnL("1234-5679")).thenReturn("2345-6787");
    when(issnLinks.siblings("2345-6787")).thenReturn(List.of("1234-5679", "2345-6787"));
    when(sources.findByIssn("2345-6787")).thenReturn(List.of(a, b));
    URI page = URI.create("https://j.example.org/");
    List<JournalMatcher.Match> m = matcher.match(facts("https://j.example.org/", null, List.of("1234-5679"), null),
        page, List.of(), Map.of());
    assertThat(reasons(m)).containsExactly(Map.entry(1L, List.of("issn")), Map.entry(2L, List.of("issn-l")));
  }

  @Test
  void theDifferentIssnsOfThePageDropATitleOrRouteMatch() {
    journal(31, "Nature", "https://www.nature.com/nature", "0028-0836", "1476-4687");
    journal(32, "Untitled", null);
    when(sources.idsByTitle("Nature")).thenReturn(List.of(31L, 32L));
    URI page = URI.create("https://www.nature.com/npjsoilecol/");
    // the page names an ISSN Nature does not hold: the title alone does not make it Nature's; a journal without ISSNs stays
    assertThat(reasons(matcher.match(facts(page.toString(), "Nature", List.of("3091-2814"), null), page, List.of(), Map.of())))
        .containsOnlyKeys(32L);
    // without an ISSN on the page the title still counts
    assertThat(reasons(matcher.match(facts(page.toString(), "Nature", List.of(), null), page, List.of(), Map.of())))
        .containsOnlyKeys(31L, 32L);
    // its works in the feed hold it
    when(works.sourcesByDois(anyList())).thenReturn(List.of(Map.of("source_id", 31L, "n", 3L)));
    Feed feed = new Feed(Feed.Kind.RSS2, "x", List.of(item("10.1038/x")));
    URI rss = URI.create("https://www.nature.com/npjsoilecol.rss");
    assertThat(reasons(matcher.match(facts(page.toString(), "Nature", List.of("3091-2814"), null), page, List.of(rss),
        Map.of(rss, feed)))).containsKey(31L);
  }

  @Test
  void homepageHostCountsWhenFewJournalsShareIt() {
    journal(3, "Gamma", "https://www.j.example.org/");
    when(sources.listByHomepageHost("j.example.org")).thenReturn(List.of(byId.get(3L)));
    List<JournalMatcher.Match> m = matcher.match(facts("https://j.example.org/about", null, List.of(), null),
        URI.create("https://j.example.org/about"), List.of(), Map.of());
    assertThat(reasons(m)).containsExactly(Map.entry(3L, List.of("homepage-host")));
  }

  @Test
  void sharedPlatformHostMatchesByPathOnly() {
    List<Source> four = List.of(journal(11, "A", "https://platform.example.org/journal/a"),
        journal(12, "B", "https://platform.example.org/journal/b/"),
        journal(13, "C", "https://platform.example.org/journal/c"),
        journal(14, "D", "https://platform.example.org/journal/bb"));
    when(sources.listByHomepageHost("platform.example.org")).thenReturn(four);
    URI address = URI.create("https://platform.example.org/journal/b/issue/current");
    List<JournalMatcher.Match> m = matcher.match(facts(address.toString(), null, List.of(), null), address, List.of(),
        Map.of());
    assertThat(reasons(m)).containsExactly(Map.entry(12L, List.of("homepage-path")));
    // the platform's root names no journal
    URI root = URI.create("https://platform.example.org/");
    assertThat(matcher.match(facts(root.toString(), null, List.of(), null), root, List.of(), Map.of())).isEmpty();
  }

  @Test
  void routeUrlOfAddressFeedsAndOaiEndpoint() {
    journal(21, "Delta", null);
    when(routes.sourceIdsByRouteUrl(anyList())).thenReturn(List.of(21L));
    String ojs = "https://www.J.example.org/index.php/bex";
    List<JournalMatcher.Match> m = matcher.match(facts(ojs + "/index", null, List.of(), ojs),
        URI.create("https://j.example.org/index.php/bex/"), List.of(URI.create("https://j.example.org/feed.xml/")),
        Map.of());
    assertThat(reasons(m)).containsExactly(Map.entry(21L, List.of("route-url")));
    @SuppressWarnings("unchecked")
    ArgumentCaptor<List<String>> prefixes = ArgumentCaptor.forClass(List.class);
    verify(routes).sourceIdsByRouteUrl(prefixes.capture());
    assertThat(prefixes.getValue()).contains("j.example.org/index.php/bex", "j.example.org/index.php/bex/index",
        "j.example.org/feed.xml", "j.example.org/index.php/bex/oai");
  }

  @Test
  void titleExactOrByKeyForAJournalFoundOtherwise() {
    journal(31, "Bulletin of Examples", null);
    Source byIssn = journal(32, "The Bulletin of Examples.", null, "1234-5679");
    when(sources.idsByTitle("Bulletin of Examples")).thenReturn(List.of(31L));
    when(sources.findByIssn("1234-5679")).thenReturn(List.of(byIssn));
    List<JournalMatcher.Match> m = matcher.match(facts("https://j.example.org/", "Bulletin of Examples",
        List.of("1234-5679"), null), URI.create("https://j.example.org/"), List.of(), Map.of());
    assertThat(reasons(m)).containsExactly(Map.entry(32L, List.of("issn", "title")), Map.entry(31L, List.of("title")));
  }

  private static FeedItem item(String doi) {
    return new FeedItem("An article", null, null, List.of(), null, doi, List.of(), null, null, null, null, null,
        List.of(), List.of(), null, List.of());
  }

  @Test
  void feedDoisCountPerJournal() {
    journal(41, "Epsilon", null);
    when(works.sourcesByDois(anyList())).thenReturn(List.of(Map.of("source_id", 41L, "n", 3L)));
    URI feed = URI.create("https://j.example.org/feed.xml");
    Feed parsed = new Feed(Feed.Kind.RSS2, "x", List.of(item("10.9999/a"), item("10.9999/b"), item("10.9999/c"),
        item("10.9999/a")));
    List<JournalMatcher.Match> m = matcher.match(facts("https://j.example.org/", null, List.of(), null),
        URI.create("https://j.example.org/"), List.of(feed), Map.of(feed, parsed));
    assertThat(reasons(m)).containsExactly(Map.entry(41L, List.of("feed-dois")));
    assertThat(m.getFirst().doiHits()).isEqualTo(3);
    @SuppressWarnings("unchecked")
    ArgumentCaptor<List<String>> dois = ArgumentCaptor.forClass(List.class);
    verify(works).sourcesByDois(dois.capture());
    assertThat(dois.getValue()).containsExactlyInAnyOrder("10.9999/a", "10.9999/b", "10.9999/c");
  }

  @Test
  void atMostFiveByReasonsThenDoiHits() {
    for (long id = 51; id <= 57; id++) journal(id, "J" + id, null);
    when(sources.findByIssn("1234-5679")).thenReturn(List.of(byId.get(57L)));
    when(works.sourcesByDois(anyList())).thenReturn(List.of(
        Map.of("source_id", 51L, "n", 1L), Map.of("source_id", 52L, "n", 6L), Map.of("source_id", 53L, "n", 2L),
        Map.of("source_id", 54L, "n", 5L), Map.of("source_id", 55L, "n", 3L), Map.of("source_id", 56L, "n", 4L),
        Map.of("source_id", 57L, "n", 1L)));
    URI feed = URI.create("https://j.example.org/feed.xml");
    Feed parsed = new Feed(Feed.Kind.RSS2, "x", List.of(item("10.9999/a")));
    List<JournalMatcher.Match> m = matcher.match(facts("https://j.example.org/", null, List.of("1234-5679"), null),
        URI.create("https://j.example.org/"), List.of(feed), Map.of(feed, parsed));
    assertThat(m).extracting(x -> x.source().id()).containsExactly(57L, 52L, 54L, 56L, 55L);
  }

  @Test
  void nothingKnownNothingMatched() {
    assertThat(matcher.match(facts("https://j.example.org/", "Unknown", List.of(), null),
        URI.create("https://j.example.org/"), List.of(), Map.of())).isEmpty();
    verify(sources, org.mockito.Mockito.never()).get(anyLong());
  }
}

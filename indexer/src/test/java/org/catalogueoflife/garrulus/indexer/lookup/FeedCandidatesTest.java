package org.catalogueoflife.garrulus.indexer.lookup;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.util.List;
import org.catalogueoflife.garrulus.indexer.layer.feed.FeedTemplates;
import org.catalogueoflife.garrulus.indexer.registry.PageFacts;
import org.catalogueoflife.garrulus.indexer.registry.SiteKind;
import org.catalogueoflife.garrulus.store.source.Source;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;

class FeedCandidatesTest {

  private static final String GW = "/gateway/plugin/WebFeedGatewayPlugin/";
  private static final FeedTemplates TEMPLATES = FeedTemplates.parse("""
      # host	template	checked	note
      *	{ojs}/gateway/plugin/WebFeedGatewayPlugin/rss		OJS gateway
      onlinelibrary.wiley.com	https://onlinelibrary.wiley.com/feed/{issn_nohyphen}/most-recent	2026-12-01	Wiley
      j.example.org	{root}/rss.php		unchecked row
      zobodat.at	{root}/feed.xml		excluded
      """);
  private static final ExcludedHosts EXCLUDED = ExcludedHosts.of("zobodat.at");

  private static PageFacts facts(String page, SiteKind kind, @Nullable String ojs, List<String> issns, String... links) {
    return new PageFacts(URI.create(page), "Bulletin of Examples", issns, kind, ojs,
        java.util.Arrays.stream(links).map(URI::create).toList(), List.of());
  }

  static Source journal(long id, @Nullable String homepage, String... issns) {
    return new Source(id, null, null, List.of(issns), "Journal " + id, null, null, null, null, "FOLLOWED", "MANUAL", null,
        true, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, homepage);
  }

  private static List<String> urls(List<FeedCandidates.Candidate> c) {
    return c.stream().map(x -> x.url().toString()).toList();
  }

  private static List<String> origins(List<FeedCandidates.Candidate> c) {
    return c.stream().map(FeedCandidates.Candidate::origin).toList();
  }

  @Test
  void ownGatewayLinksFirstThenPageLinksThenGatewayThenTemplatesThenGuess() {
    String ojs = "http://j.example.org/index.php/bex";
    PageFacts f = facts(ojs + "/index", SiteKind.OJS, ojs, List.of(),
        // PageFacts puts every gateway link first, the foreign one included
        "http://other.example/index.php/x" + GW + "rss",
        ojs + GW + "atom",
        "http://j.example.org/news.xml");
    List<FeedCandidates.Candidate> c = FeedCandidates.collect(f, null, List.of(), TEMPLATES, false, EXCLUDED);
    assertThat(urls(c)).containsExactly(
        ojs + GW + "atom",
        "http://other.example/index.php/x" + GW + "rss",
        "http://j.example.org/news.xml",
        ojs + GW + "rss",
        "http://j.example.org/rss.php");
    assertThat(origins(c)).containsExactly("page", "page", "page", "gateway", "template");
  }

  @Test
  void theAddressFeedIsFirstAndDuplicatesByNormalFormGoOnce() {
    PageFacts f = facts("http://j.example.org/", SiteKind.OTHER, null, List.of(),
        "HTTP://J.example.org/feed.xml/", "http://j.example.org/feed.xml?utm_source=x");
    List<FeedCandidates.Candidate> c = FeedCandidates.collect(f, URI.create("http://j.example.org/feed.xml"), List.of(),
        FeedTemplates.parse(""), false, EXCLUDED);
    assertThat(urls(c)).containsExactly("http://j.example.org/feed.xml");
    assertThat(origins(c)).containsExactly("address");
  }

  @Test
  void excludedHostsAreDroppedTemplatesIncluded() {
    PageFacts f = facts("https://www.zobodat.at/journal", SiteKind.WORDPRESS, null, List.of(),
        "https://www.zobodat.at/feed.rss", "https://sub.zobodat.at/x.rss", "https://ok.example.org/x.rss");
    List<FeedCandidates.Candidate> c = FeedCandidates.collect(f, null, List.of(), TEMPLATES, false, EXCLUDED);
    assertThat(urls(c)).containsExactly("https://ok.example.org/x.rss");
  }

  @Test
  void userInfoIsStripped() {
    PageFacts f = facts("http://j.example.org/", SiteKind.OTHER, null, List.of(), "http://user:pw@j.example.org/feed.xml");
    List<FeedCandidates.Candidate> c = FeedCandidates.collect(f, null, List.of(), FeedTemplates.parse(""), false,
        EXCLUDED);
    assertThat(urls(c)).containsExactly("http://j.example.org/feed.xml");
  }

  @Test
  void wordpressGuessOnlyForWordpressSites() {
    PageFacts wp = facts("https://society.example.org/about/", SiteKind.WORDPRESS, null, List.of());
    assertThat(urls(FeedCandidates.collect(wp, null, List.of(), FeedTemplates.parse(""), false, EXCLUDED)))
        .containsExactly("https://society.example.org/feed/");
    assertThat(origins(FeedCandidates.collect(wp, null, List.of(), FeedTemplates.parse(""), false, EXCLUDED)))
        .containsExactly("guess");
    PageFacts other = facts("https://society.example.org/about/", SiteKind.OTHER, null, List.of());
    assertThat(FeedCandidates.collect(other, null, List.of(), FeedTemplates.parse(""), false, EXCLUDED)).isEmpty();
  }

  @Test
  void atMostSix() {
    PageFacts f = facts("http://j.example.org/", SiteKind.WORDPRESS, null, List.of(),
        "http://j.example.org/1.xml", "http://j.example.org/2.xml", "http://j.example.org/3.xml",
        "http://j.example.org/4.xml", "http://j.example.org/5.xml", "http://j.example.org/6.xml",
        "http://j.example.org/7.xml");
    List<FeedCandidates.Candidate> c = FeedCandidates.collect(f, null, List.of(), TEMPLATES, false, EXCLUDED);
    assertThat(c).hasSize(FeedCandidates.MAX);
    assertThat(urls(c)).last().isEqualTo("http://j.example.org/6.xml");
  }

  @Test
  void templatesOfMatchedJournalsAndCheckedOnly() {
    PageFacts f = facts("http://j.example.org/", SiteKind.OTHER, null, List.of());
    Source wiley = journal(7, "https://onlinelibrary.wiley.com/journal/14390469", "1439-0469");
    assertThat(urls(FeedCandidates.collect(f, null, List.of(wiley), TEMPLATES, false, EXCLUDED))).containsExactly(
        "http://j.example.org/rss.php", "https://onlinelibrary.wiley.com/feed/14390469/most-recent");
    // discovery: only checked rows
    assertThat(urls(FeedCandidates.collect(f, null, List.of(wiley), TEMPLATES, true, EXCLUDED))).containsExactly(
        "https://onlinelibrary.wiley.com/feed/14390469/most-recent");
  }

  @Test
  void withoutAHomepageDiscoveryHasNoTemplateTheLookupTheIssnRows() {
    Source noHomepage = journal(8, null, "1439-0469");
    // discovery (checked rows only): a fixed-host row needs the journal's homepage on its host (R15)
    assertThat(FeedCandidates.collect(null, null, List.of(noHomepage), TEMPLATES, true, EXCLUDED)).isEmpty();
    // the lookup fills the ISSN-only rows of any host for a matched journal without a homepage
    assertThat(urls(FeedCandidates.collect(null, null, List.of(noHomepage), TEMPLATES, false, EXCLUDED)))
        .contains("https://onlinelibrary.wiley.com/feed/14390469/most-recent");
    // with a homepage on the row's host, discovery uses it
    Source wiley = journal(9, "https://onlinelibrary.wiley.com/journal/14390469", "1439-0469");
    assertThat(urls(FeedCandidates.collect(null, null, List.of(wiley), TEMPLATES, true, EXCLUDED)))
        .containsExactly("https://onlinelibrary.wiley.com/feed/14390469/most-recent");
  }

  @Test
  void trustedAuthoritiesOtherThanTheAddressesOwnAreLeftOut() {
    // a page on a public site names a "feed" on a trusted local service (a CLB bundle, an internal API)
    PageFacts f = facts("https://j.example.org/", SiteKind.OTHER, null, List.of(),
        "http://localhost:18100/dataset", "https://api.internal.example:8443/feed", "https://j.example.org/feed.xml");
    java.util.function.Predicate<URI> trusted = u -> "localhost".equals(u.getHost())
        || "api.internal.example".equals(u.getHost());
    URI address = URI.create("https://j.example.org/");
    assertThat(urls(FeedCandidates.collect(f, null, List.of(), FeedTemplates.parse(""), false,
        FeedCandidates.refused(EXCLUDED, trusted, address)))).containsExactly("https://j.example.org/feed.xml");
    // a lookup of the trusted host itself still checks its own feeds
    PageFacts own = facts("http://localhost:18100/", SiteKind.OTHER, null, List.of(),
        "http://localhost:18100/feed.xml", "https://api.internal.example:8443/feed");
    assertThat(urls(FeedCandidates.collect(own, null, List.of(), FeedTemplates.parse(""), false,
        FeedCandidates.refused(EXCLUDED, trusted, URI.create("http://LOCALHOST:18100/x")))))
        .containsExactly("http://localhost:18100/feed.xml");
  }

  @Test
  void anOjsAnnouncementFeedBecomesTheArticleFeed() {
    String ojs = "https://j.example.org/index.php/bex";
    PageFacts f = facts(ojs + "/index", SiteKind.OJS, ojs, List.of(),
        ojs + "/gateway/plugin/AnnouncementFeedGatewayPlugin/atom");
    List<FeedCandidates.Candidate> c = FeedCandidates.collect(f, null, List.of(), TEMPLATES, false, EXCLUDED);
    assertThat(urls(c)).containsExactly(ojs + GW + "atom", ojs + GW + "rss", "https://j.example.org/rss.php");
    assertThat(urls(c)).noneMatch(u -> u.contains("Announcement"));
  }
}

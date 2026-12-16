package org.catalogueoflife.garrulus.indexer.registry;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;

/** What a journal page says: ISSNs, title, kind of site, OJS base, feed links and route hints. */
class PageFactsTest {

  private static String page(String name) throws IOException {
    return Files.readString(Path.of("src/test/resources/pages", name), StandardCharsets.UTF_8);
  }

  private static List<String> uris(PageFacts f) {
    return f.feedLinks().stream().map(URI::toString).toList();
  }

  /** A page with these metas (property for og:, name for the others). */
  private static String metas(String... kv) {
    StringBuilder b = new StringBuilder("<html><head>");
    for (int i = 0; i < kv.length; i += 2) {
      String attr = kv[i].startsWith("og:") ? "property" : "name";
      b.append("<meta ").append(attr).append("=\"").append(kv[i]).append("\" content=\"").append(kv[i + 1]).append("\">");
    }
    return b.append("</head><body></body></html>").toString();
  }

  @Test
  void belowTheRootTheOgTitleNamesTheJournalNotThePlatform() {
    // www.nature.com/npjsoilecol/: og:site_name is the platform's brand
    String nature = metas("og:site_name", "Nature", "og:title", "npj Soil Ecology", "prism.issn", "3091-2814");
    assertThat(PageFacts.read(URI.create("https://www.nature.com/npjsoilecol/"), nature).title()).isEqualTo("npj Soil Ecology");
    // at the root the site's name stands
    assertThat(PageFacts.read(URI.create("https://www.nature.com/"), nature).title()).isEqualTo("Nature");
    // citation_journal_title always comes first
    assertThat(PageFacts.read(URI.create("https://p.example.org/j/"),
        metas("citation_journal_title", "Journal of X", "og:title", "Something else")).title()).isEqualTo("Journal of X");
  }

  @Test
  void anOgTitleLosesItsGenericPartsAndTheSitesName() {
    URI page = URI.create("https://p.example.org/journal/x/");
    assertThat(PageFacts.read(page, metas("og:site_name", "Journal X", "og:title", "Home | Journal X")).title())
        .isEqualTo("Journal X");
    assertThat(PageFacts.read(page, metas("og:site_name", "Publisher", "og:title", "Home – Journal of X")).title())
        .isEqualTo("Journal of X");
    assertThat(PageFacts.read(page, metas("og:site_name", "Springer", "og:title", "Journal of X - Springer")).title())
        .isEqualTo("Journal of X");
    assertThat(PageFacts.read(page, metas("og:site_name", "Journal X", "og:title", "About the journal")).title())
        .isEqualTo("Journal X");
    assertThat(PageFacts.read(page, metas("og:title", "Home")).title()).isNull();
  }

  @Test
  void ojsPageGivesBaseOaiHintAndGatewayFirst() throws IOException {
    URI uri = URI.create("https://ojs.example.org/index.php/jie/issue/current");
    PageFacts f = PageFacts.read(uri, page("page-ojs-journal.html"));
    assertThat(f.kind()).isEqualTo(SiteKind.OJS);
    assertThat(f.page()).isEqualTo(uri);
    assertThat(f.title()).isEqualTo("Journal of Imaginary Entomology");
    assertThat(f.issns()).containsExactly("1234-5679");
    assertThat(f.ojsBase()).isEqualTo("https://ojs.example.org/index.php/jie");
    assertThat(f.hints()).containsExactly(new RouteHint("OAI",
        "{\"base\":\"https://ojs.example.org/index.php/jie/oai\",\"prefix\":\"oai_dc\",\"issns\":[\"1234-5679\"]}"),
        new RouteHint("FEED",
            "{\"url\":\"https://ojs.example.org/index.php/jie/gateway/plugin/WebFeedGatewayPlugin/rss\"}"));
    // gateway links first (rss before rss2 before atom), then the others in page order; the atom twin is a duplicate
    assertThat(uris(f)).containsExactly(
        "https://ojs.example.org/index.php/jie/gateway/plugin/WebFeedGatewayPlugin/rss",
        "https://ojs.example.org/index.php/jie/gateway/plugin/WebFeedGatewayPlugin/rss2",
        "https://ojs.example.org/index.php/jie/gateway/plugin/WebFeedGatewayPlugin/atom",
        "https://ojs.example.org/news.xml");
  }

  @Test
  void wordpressKindAndFeedLinks() throws IOException {
    PageFacts f = PageFacts.read(URI.create("https://botany.example.org/"), page("page-wordpress-site.html"));
    assertThat(f.kind()).isEqualTo(SiteKind.WORDPRESS);
    assertThat(f.ojsBase()).isNull();
    assertThat(f.title()).isEqualTo("Invented Botany Letters");
    assertThat(f.issns()).containsExactly("2118-9773");
    assertThat(uris(f)).containsExactly("https://botany.example.org/feed/", "https://botany.example.org/comments/feed/");
    assertThat(f.hints()).isEmpty();
  }

  @Test
  void bloggerKind() throws IOException {
    PageFacts f = PageFacts.read(URI.create("https://mothnotes.example.org/"), page("page-blogger-site.html"));
    assertThat(f.kind()).isEqualTo(SiteKind.BLOGGER);
    assertThat(uris(f)).containsExactly("https://mothnotes.example.org/feeds/posts/default",
        "https://mothnotes.example.org/feeds/posts/default?alt=rss");
  }

  @Test
  void magtechKindAndIssnFromPath() throws IOException {
    PageFacts f = PageFacts.read(URI.create("https://zoo.example.org/EN/1005-0094/home"),
        page("page-magtech-article.html"));
    assertThat(f.kind()).isEqualTo(SiteKind.MAGTECH);
    assertThat(f.issns()).containsExactly("1005-0094");
    assertThat(f.hints()).containsExactly(new RouteHint("MAGTECH",
        "{\"site\":\"https://zoo.example.org\",\"issn\":\"1005-0094\"}"));
  }

  @Test
  void magtechFooterWithoutAnyIssnIsKindMagtechWithNoHint() throws IOException {
    PageFacts f = PageFacts.read(URI.create("https://zoo.example.org/EN/home"), page("page-magtech-article.html"));
    assertThat(f.kind()).isEqualTo(SiteKind.MAGTECH);
    assertThat(f.issns()).isEmpty();
    assertThat(f.hints()).isEmpty();
  }

  @Test
  void relativeAndEscapedFeedLinksResolved() throws IOException {
    PageFacts f = PageFacts.read(URI.create("https://journal.example.org/index"), page("page-relative-feeds.html"));
    assertThat(f.kind()).isEqualTo(SiteKind.OTHER);
    // base href /archive/v2/; rel tokens and type are case-insensitive, type parameters ignored, &amp; unescaped,
    // protocol-relative resolved with the page's scheme, mailto dropped, the upper-case twin of the second dropped
    assertThat(uris(f)).containsExactly(
        "https://journal.example.org/archive/v2/feed.xml?a=1&b=2",
        "https://journal.example.org/archive/atom.xml",
        "https://other.example.org/atom.xml");
  }

  @Test
  void duplicatesByNormalisedFormKeepTheFirstAsGiven() {
    String html = "<html><head><meta name=\"citation_issn\" content=\"1175-5326\">"
        + "<link rel=\"alternate\" type=\"application/rss+xml\" href=\"https://J.example.org:443/feed/?utm_source=x\">"
        + "<link rel=\"alternate\" type=\"application/rss+xml\" href=\"https://j.example.org/feed\">"
        + "</head></html>";
    PageFacts f = PageFacts.read(URI.create("https://j.example.org/"), html);
    assertThat(uris(f)).containsExactly("https://J.example.org:443/feed/?utm_source=x");
  }

  @Test
  void nonFeedAlternatesIgnored() throws IOException {
    PageFacts f = PageFacts.read(URI.create("https://journal.example.org/"), page("page-nonfeed-alternates.html"));
    assertThat(uris(f)).containsExactly("https://journal.example.org/feed.xml");
  }

  @Test
  void aPageWithoutIssnHasNoIssnsAndTheOtherFactsStillCome() {
    String html = "<html><head><meta name=\"generator\" content=\"WordPress 6\"><title>x</title></head></html>";
    PageFacts f = PageFacts.read(URI.create("https://x.example.org/"), html);
    assertThat(f.issns()).isEmpty();
    assertThat(f.kind()).isEqualTo(SiteKind.WORDPRESS);
  }

  @Test
  void ojsBaseFallsBackToThePath() {
    String html = "<html><head><meta name=\"generator\" content=\"Open Journal Systems 3.4\">"
        + "<meta name=\"citation_issn\" content=\"1175-5326\"></head></html>";
    assertThat(PageFacts.read(URI.create("https://o.example.org/index.php/abc/issue/archive"), html).ojsBase())
        .isEqualTo("https://o.example.org/index.php/abc");
    assertThat(PageFacts.read(URI.create("https://o.example.org/journal/index"), html).ojsBase())
        .isEqualTo("https://o.example.org/journal");
  }

  @Test
  void feedHintIsTheFirstFeedLinkWhenThereIsNoGatewayRss() {
    String html = "<html><head><meta name=\"citation_issn\" content=\"1175-5326\">"
        + "<link rel=\"alternate\" type=\"application/atom+xml\" href=\"/news/atom.xml\">"
        + "<link rel=\"alternate\" type=\"application/rss+xml\" href=\"/news/rss.xml\"></head></html>";
    PageFacts f = PageFacts.read(URI.create("https://journal.example.org/"), html);
    assertThat(f.hints()).containsExactly(
        new RouteHint("FEED", "{\"url\":\"https://journal.example.org/news/atom.xml\"}"));
  }

  @Test
  void wordpressPageSkipsItsFeedEndpointsButKeepsOtherFeeds() {
    String html = "<html><head><meta name=\"generator\" content=\"WordPress 6.5\">"
        + "<link rel=\"alternate\" type=\"application/rss+xml\" href=\"/feed\">"
        + "<link rel=\"alternate\" type=\"application/rss+xml\" href=\"/comments/feed/\">"
        + "<link rel=\"alternate\" type=\"application/rss+xml\" href=\"/issues.xml\"></head></html>";
    PageFacts f = PageFacts.read(URI.create("https://journal.example.org/"), html);
    assertThat(f.hints()).containsExactly(
        new RouteHint("FEED", "{\"url\":\"https://journal.example.org/issues.xml\"}"));
  }

  @Test
  void magtechPageGivesMagtechThenFeed() {
    String html = "<html><body>Powered by Beijing Magtech <link rel=\"alternate\" type=\"application/rss+xml\" "
        + "href=\"/rss.xml\"></body></html>";
    PageFacts f = PageFacts.read(URI.create("https://zoo.example.org/EN/1005-0094/home"), html);
    assertThat(f.hints()).extracting(RouteHint::layer).containsExactly("MAGTECH", "FEED");
  }

  // ---- final fixes: R12 and query feeds ----

  private static String withFeeds(String... hrefs) {
    StringBuilder b = new StringBuilder("<html><head><meta name=\"citation_issn\" content=\"1175-5326\">");
    for (String h : hrefs) b.append("<link rel=\"alternate\" type=\"application/rss+xml\" href=\"").append(h).append("\">");
    return b.append("</head></html>").toString();
  }

  @Test
  void aFeedHintOnlyOnThePagesOwnHost() {
    URI page = URI.create("https://journal.example.org/");
    // another host is no hint; the feed list keeps it
    PageFacts f = PageFacts.read(page, withFeeds("https://publisher.example.com/all.rss"));
    assertThat(uris(f)).containsExactly("https://publisher.example.com/all.rss");
    assertThat(f.hints()).isEmpty();
    // the first feed on the page's host wins, www. and case ignored
    f = PageFacts.read(page, withFeeds("https://publisher.example.com/all.rss", "https://WWW.Journal.example.org/rss.xml"));
    assertThat(f.hints()).containsExactly(new RouteHint("FEED", "{\"url\":\"https://WWW.Journal.example.org/rss.xml\"}"));
    f = PageFacts.read(URI.create("https://www.journal.example.org/"), withFeeds("https://journal.example.org/rss.xml"));
    assertThat(f.hints()).extracting(RouteHint::layer).containsExactly("FEED");
  }

  @Test
  void aFeedHintNeverOnARefusedHost() {
    URI page = URI.create("https://journal.example.org/");
    PageFacts f = PageFacts.read(page, withFeeds("/rss.xml"), u -> "journal.example.org".equals(u.getHost()));
    assertThat(uris(f)).containsExactly("https://journal.example.org/rss.xml");
    assertThat(f.hints()).isEmpty();
  }

  @Test
  void wordpressQueryFeedsAreNoHint() {
    URI page = URI.create("https://journal.example.org/");
    assertThat(PageFacts.read(page, withFeeds("/?feed=rss2", "/index.php?feed=atom&p=3")).hints()).isEmpty();
    assertThat(PageFacts.read(page, withFeeds("/?feed=rss2", "/issues.xml")).hints())
        .containsExactly(new RouteHint("FEED", "{\"url\":\"https://journal.example.org/issues.xml\"}"));
  }
}

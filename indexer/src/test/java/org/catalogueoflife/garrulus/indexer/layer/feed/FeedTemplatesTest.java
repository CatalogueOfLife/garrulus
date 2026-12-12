package org.catalogueoflife.garrulus.indexer.layer.feed;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.util.List;
import org.catalogueoflife.garrulus.indexer.layer.feed.FeedTemplates.Candidate;
import org.junit.jupiter.api.Test;

class FeedTemplatesTest {

  private static final String ROWS = """
      # host\ttemplate\tchecked\tnote
      onlinelibrary.wiley.com\thttps://onlinelibrary.wiley.com/feed/{issn_nohyphen}/most-recent\t\tWiley
      *.tandfonline.com\thttps://www.tandfonline.com/feed/rss/{path2}\t2026-12-20\tT&F, /toc/<code>/current or /journals/<code>
      *.mdpi.com\thttps://www.mdpi.com/rss/journal/{path2}\t\tMDPI
      *.pensoft.net\thttps://{sub}.pensoft.net/rss.php\t\tPensoft
      *\t{ojs}/gateway/plugin/WebFeedGatewayPlugin/rss\t\tOJS
      *.blogspot.com\t{root}/feeds/posts/default\t\tBlogger
      *.ac.ir\t{root}/ju.rss\t\tSinaweb
      example.org\thttps://example.org/{path1}/{path2}/feed\t\tneeds two path parts
      """;

  private final FeedTemplates templates = FeedTemplates.parse(ROWS);

  private static List<String> urls(List<Candidate> c) {
    return c.stream().map(x -> x.url().toString()).toList();
  }

  @Test
  void wileyFilledPerIssnAtMostTwo() {
    List<Candidate> c = templates.expand(URI.create("https://onlinelibrary.wiley.com/journal/19968175"),
        List.of("1996-8175", "0040-0262", "1234-5679"), null, false);
    assertThat(urls(c)).containsExactly("https://onlinelibrary.wiley.com/feed/19968175/most-recent",
        "https://onlinelibrary.wiley.com/feed/00400262/most-recent");
    assertThat(c.get(0).template()).isEqualTo("https://onlinelibrary.wiley.com/feed/{issn_nohyphen}/most-recent");
    assertThat(c.get(0).checked()).isFalse();
  }

  @Test
  void noHomepageUsesRowsThatNeedOnlyAnIssn() {
    assertThat(urls(templates.expand(null, List.of("1996-8175"), null, false)))
        .containsExactly("https://onlinelibrary.wiley.com/feed/19968175/most-recent");
  }

  @Test
  void tandfCodeFromTocPath() {
    assertThat(urls(templates.expand(URI.create("https://www.tandfonline.com/toc/tapx20/current"), List.of(), null,
        false))).containsExactly("https://www.tandfonline.com/feed/rss/tapx20");
    assertThat(urls(templates.expand(URI.create("https://www.tandfonline.com/journals/tapx20"), List.of(), null, false)))
        .containsExactly("https://www.tandfonline.com/feed/rss/tapx20");
    assertThat(templates.expand(URI.create("https://tandfonline.com/toc/tapx20/current"), List.of(), null, false))
        .hasSize(1);
  }

  @Test
  void mdpiSlugFromJournalPath() {
    assertThat(urls(templates.expand(URI.create("https://www.mdpi.com/journal/diversity"), List.of(), null, false)))
        .containsExactly("https://www.mdpi.com/rss/journal/diversity");
  }

  @Test
  void pensoftSubdomainAndBloggerHomepage() {
    assertThat(urls(templates.expand(URI.create("https://zookeys.pensoft.net/"), List.of(), null, false)))
        .containsExactly("https://zookeys.pensoft.net/rss.php");
    assertThat(urls(templates.expand(URI.create("https://giornale.blogspot.com/?m=1#x"), List.of(), null, false)))
        .containsExactly("https://giornale.blogspot.com/feeds/posts/default");
  }

  @Test
  void rootRowsPointAtTheSiteRootFromADeepAddress() {
    assertThat(urls(templates.expand(URI.create("https://tbj.ui.ac.ir/article_123.html?x=1"), List.of(), null, false)))
        .containsExactly("https://tbj.ui.ac.ir/ju.rss");
    assertThat(urls(templates.expand(URI.create("https://giornale.blogspot.com:8443/2026/12/post.html"), List.of(), null,
        false))).containsExactly("https://giornale.blogspot.com:8443/feeds/posts/default");
    assertThat(urls(FeedTemplates.parse(
        "*.ac.ir\t{root}/ju.rss\t\t\n").expand(URI.create("https://tbj.ui.ac.ir"), List.of(), null, false)))
        .containsExactly("https://tbj.ui.ac.ir/ju.rss");
  }

  @Test
  void ojsRowNeedsOjsBase() {
    URI home = URI.create("https://journal.example.net/index.php/bex");
    assertThat(templates.expand(home, List.of(), null, false)).isEmpty();
    assertThat(urls(templates.expand(home, List.of(), "https://journal.example.net/index.php/bex/", false)))
        .containsExactly("https://journal.example.net/index.php/bex/gateway/plugin/WebFeedGatewayPlugin/rss");
  }

  @Test
  void unfillableRowGivesNothing() {
    // two path parts are needed
    assertThat(templates.expand(URI.create("https://example.org/only"), List.of(), null, false)).isEmpty();
    assertThat(urls(templates.expand(URI.create("https://example.org/a/b"), List.of(), null, false)))
        .containsExactly("https://example.org/a/b/feed");
    // {lastpath} is the last segment
    assertThat(urls(FeedTemplates.parse("example.org\thttps://example.org/{lastpath}/rss\t\t\n")
        .expand(URI.create("https://example.org/a/b/"), List.of(), null, false))).containsExactly("https://example.org/b/rss");
    // Wiley without an ISSN
    assertThat(templates.expand(URI.create("https://onlinelibrary.wiley.com/journal/x"), List.of(), null, false))
        .isEmpty();
    // a host no row matches
    assertThat(templates.expand(URI.create("https://other.example.com/a/b"), List.of("1234-5679"), null, false)).isEmpty();
  }

  @Test
  void checkedOnlyFilters() {
    URI home = URI.create("https://www.tandfonline.com/toc/tapx20/current");
    assertThat(templates.expand(home, List.of(), null, true)).hasSize(1).allMatch(Candidate::checked);
    assertThat(templates.expand(URI.create("https://www.mdpi.com/journal/diversity"), List.of(), null, true)).isEmpty();
  }

  @Test
  void aStarHostRowWithoutOjsIsRefused() {
    org.junit.jupiter.api.Assertions.assertThrows(IllegalArgumentException.class,
        () -> FeedTemplates.parse("*\thttps://x.example/{issn}/feed\t\tbad\n"));
  }

  @Test
  void theShippedFileLoadsAndHasNoCheckedRow() {
    FeedTemplates shipped = new FeedTemplates();
    assertThat(shipped.rows()).isNotEmpty().noneMatch(r -> r.checked() != null);
    assertThat(urls(shipped.expand(URI.create("https://onlinelibrary.wiley.com/journal/x"), List.of("1996-8175"), null,
        false))).containsExactly("https://onlinelibrary.wiley.com/feed/19968175/most-recent");
    assertThat(urls(shipped.expand(URI.create("https://tbj.ui.ac.ir/article_1.html"), List.of(), null, false)))
        .containsExactly("https://tbj.ui.ac.ir/ju.rss");
    assertThat(urls(shipped.expand(URI.create("https://journals.eco-vector.com/0006-8136"), List.of("0006-8136", "2658-6339"),
        null, false))).contains("https://journals.eco-vector.com/0006-8136/gateway/plugin/WebFeedGatewayPlugin/rss");
  }

  @Test
  void theShippedFileReachesWileySubdomainsNatureAndDergiPark() {
    FeedTemplates shipped = new FeedTemplates();
    assertThat(urls(shipped.expand(URI.create("https://esj-journals.onlinelibrary.wiley.com/journal/14401703"),
        List.of("1440-1703"), null, false))).containsExactly("https://onlinelibrary.wiley.com/feed/14401703/most-recent");
    assertThat(urls(shipped.expand(URI.create("https://www.nature.com/commsbio/"), List.of("2399-3642"), null, false)))
        .containsExactly("https://www.nature.com/commsbio.rss");
    assertThat(urls(shipped.expand(URI.create("https://dergipark.org.tr/tr/pub/anadolu"), List.of(), null, false)))
        .containsExactly("https://dergipark.org.tr/en/pub/anadolu/rss/lastissue/en");
    assertThat(urls(shipped.expand(URI.create("http://dergipark.gov.tr/mkuzfd"), List.of(), null, false)))
        .containsExactly("https://dergipark.org.tr/en/pub/mkuzfd/rss/lastissue/en");
  }
}

package org.catalogueoflife.garrulus.indexer.layer.feed;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import org.junit.jupiter.api.Test;

class FeedAbstractsTest {

  private static FeedItem item(String fixture, int n) throws IOException {
    return FeedParserTest.parse(fixture).items().get(n);
  }

  private static String jats(String fixture, int n) throws IOException {
    FeedItem i = item(fixture, n);
    return FeedAbstracts.toJats(i.abstractHtml(), org.catalogueoflife.garrulus.store.work.TitleText.clean(i.title()));
  }

  @Test
  void pensoftCitationLinesStripped() throws IOException {
    String j = jats("pensoft-rss2.xml", 0);
    assertThat(j).startsWith("<jats:p>A new species of the genus Plagiopholis is described")
        .doesNotContain("Abstract:").doesNotContain("DOI").doesNotContain("Authors").doesNotContain("ZooKeys 1299")
        .doesNotContain("HTML").doesNotContain("PDF").doesNotContain("XML");
    // the leading "Abstract:" is gone but the sentence is whole
    assertThat(j).contains("is described based on eight specimens").endsWith("</jats:p>");
    assertThat(j.split("<jats:p>")).hasSize(2); // one paragraph left
  }

  @Test
  void mdpiCitationHeaderStripped() throws IOException {
    FeedItem i = item("mdpi-rss1.xml", 0);
    String title = FeedItems.cleanTitle(i.title());
    String j = FeedAbstracts.toJats(i.abstractHtml(), title);
    assertThat(j).startsWith("<jats:p>This study presents a comprehensive histological analysis")
        .doesNotContain("doi").doesNotContain("Authors").doesNotContain("Krmpotic").doesNotContain("Vol. 18");
    assertThat(j.split("<jats:p>")).hasSize(2);
  }

  @Test
  void ojsItalicsKept() throws IOException {
    String j = jats("ojs-rss1.xml", 0);
    assertThat(j).startsWith("<jats:p><jats:italic>Examplea nowherensis</jats:italic> sp. nov. comes from")
        .contains("<jats:italic>Examplea fictus</jats:italic> Smith, 1901");
  }

  @Test
  void tandfVolumeLineIsNoAbstract() throws IOException {
    assertThat(jats("tandf-rss1.xml", 0)).isNull();
    assertThat(jats("tandf-rss1.xml", 2)).isNull();
  }

  @Test
  void wileyJournalLineIsNoAbstractAndHeadingDropped() throws IOException {
    assertThat(jats("wiley-rss2.xml", 2)).isNull(); // only "Journal …, Volume 51, Issue 4, …"
    String j = jats("wiley-rss2.xml", 0);
    assertThat(j).contains("<jats:italic>E. fictus</jats:italic>").contains("This made-up study compares imaginary moth")
        .doesNotContain("Abstract").doesNotContain("PDF").doesNotContain("<jats:p>Journal of Fictional");
  }

  @Test
  void wordpressParagraphKeptDownloadLinkDropped() throws IOException {
    String j = jats("wordpress-rss2.xml", 0);
    assertThat(j).contains("<jats:italic>Examplea fictus</jats:italic> sp. n. is described").doesNotContain("Download");
  }

  @Test
  void shortOrNullGivesNull() {
    assertThat(FeedAbstracts.toJats(null, "T")).isNull();
    assertThat(FeedAbstracts.toJats("   ", "T")).isNull();
    assertThat(FeedAbstracts.toJats("<p>Too short to be an abstract of anything.</p>", "T")).isNull();
    assertThat(FeedAbstracts.toJats("<p>" + "word ".repeat(19) + "</p>", "T")).isNull(); // 76 letters
    assertThat(FeedAbstracts.toJats("<p>" + "word ".repeat(30) + "</p>", "T")).isNotNull();
  }

  @Test
  void teaserEndingInEllipsisIsNoAbstract() {
    String body = "Male adult of Examplea fictus sp. n. is described based on invented material collected in springs of "
        + "the hills of Nowhere and compared with its congeners";
    for (String end : new String[] {" [\u2026]", " [&#8230;]", "\u2026", "...", " [...]"}) {
      assertThat(FeedAbstracts.toJats("<p>" + body + end + "</p>", "T")).as(end).isNull();
    }
    assertThat(FeedAbstracts.toJats("<p>" + body + ".</p>", "T")).isNotNull();
    assertThat(FeedAbstracts.toJats("<p>" + body + " (cf. Smith et al. ...) and more.</p>", "T")).isNotNull();
  }

  @Test
  void hostileMarkupIsLinear() {
    String spaces = " ".repeat(200_000);
    org.junit.jupiter.api.Assertions.assertTimeoutPreemptively(java.time.Duration.ofSeconds(5), () -> {
      FeedAbstracts.toJats("<" + spaces + "<" + spaces + "p" + spaces, "T");
      FeedAbstracts.toJats(("<" + " ".repeat(20_000)).repeat(10), "T");
      FeedAbstracts.toJats("<a href=x>" + spaces + "Download" + spaces + "</a>".repeat(3), "T");
      FeedAbstracts.toJats("<p>Volume 3" + spaces + ",</p><p>x" + spaces + "</p>", "T");
      FeedAbstracts.toJats("<p>" + "word ".repeat(40_000) + "</p>", "T");
    });
  }

  @Test
  void textEqualToTitleIsNoAbstract() {
    String title = "A new species of the genus Examplea from the made-up mountains of Nowhere, with a long title that "
        + "goes on and on for more than one hundred letters in total";
    assertThat(FeedAbstracts.toJats("<p>" + title + "</p>", title)).isNull();
    assertThat(FeedAbstracts.toJats("<p><b>Journal, Vol. 3, Pages 5: " + title + "</b></p>", title)).isNull();
  }

  @Test
  void labelledLinesAndLinkListsDropped() {
    String body = "This is the real abstract of an invented paper on Examplea, long enough to count as such, since it "
        + "says a few things about specimens, localities and measurements.";
    String html = "<p>Keywords: a, b, c</p><p>Author: Jane Example</p><p>Volume 3, Issue 4, 2026</p>"
        + "<p><a href=\"x\">HTML</a> | <a href=\"y\">PDF</a></p><p>Examplea Journal 12: 33-45</p><p>" + body + "</p>";
    assertThat(FeedAbstracts.toJats(html, "T")).isEqualTo("<jats:p>" + body + "</jats:p>");
  }

  @Test
  void leadingAbstractLabelRemovedAlsoInBold() {
    String body = "We describe a new invented species of Examplea from Nowhere and compare it with its imaginary "
        + "congeners in a short key that is all made up.";
    assertThat(FeedAbstracts.toJats("<p><b>Abstract:</b> " + body + "</p>", "T")).contains(body)
        .doesNotContain("Abstract");
    assertThat(FeedAbstracts.toJats("Abstract: " + body, "T")).isEqualTo("<jats:p>" + body + "</jats:p>");
  }

  @Test
  void plainTextWithoutParagraphsIsOneParagraph() {
    String body = "Plain text abstract without any markup at all, which is just long enough to be kept as it stands, "
        + "even though a feed gave it with no paragraph tags whatsoever.";
    assertThat(FeedAbstracts.toJats(body, "T")).isEqualTo("<jats:p>" + body + "</jats:p>");
  }
}

package org.catalogueoflife.garrulus.indexer.layer.feed;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.time.LocalDate;
import org.catalogueoflife.garrulus.indexer.layer.HarvestedWork;
import org.catalogueoflife.garrulus.store.ident.IdScheme;
import org.catalogueoflife.garrulus.store.ident.Identifier;
import org.catalogueoflife.garrulus.store.work.Layer;
import org.catalogueoflife.garrulus.store.work.Work;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;

class FeedItemsTest {

  private static final LocalDate TODAY = LocalDate.of(2026, 12, 9);
  private static final long SOURCE = 77L;

  private static @Nullable HarvestedWork map(String fixture, int n) throws IOException {
    return FeedItems.toHarvested(FeedParserTest.parse(fixture).items().get(n), SOURCE, TODAY);
  }

  private static HarvestedWork mapXml(String itemXml) {
    return FeedItems.toHarvested(FeedParserTest.oneItem(itemXml), SOURCE, TODAY);
  }

  private static boolean hasId(HarvestedWork hw, IdScheme scheme, String value) {
    return hw.ids().stream().anyMatch(i -> i.scheme().equals(scheme.code()) && i.value().equals(value));
  }

  @Test
  void pensoftCitationLinesStripped() throws IOException {
    HarvestedWork hw = map("pensoft-rss2.xml", 0);
    Work w = hw.work();
    assertThat(hw.layer()).isEqualTo(Layer.FEED);
    assertThat(w.sourceId()).isEqualTo(SOURCE);
    assertThat(w.title()).isEqualTo(
        "A new species of Plagiopholis Boulenger, 1893 (Serpentes, Pseudoxenodontidae) from southern Yunnan, China");
    assertThat(w.doi()).isEqualTo("10.3897/zookeys.1299.217759");
    assertThat(w.abstractJats()).startsWith("<jats:p>A new species of the genus").doesNotContain("DOI")
        .doesNotContain("Authors").doesNotContain("PDF");
    assertThat(w.abstractJatsSource()).isEqualTo("FEED");
    assertThat(w.abstractSource()).isNull(); // the CHECK of abstract_source has no FEED
    assertThat(w.abstractText()).isNull();
    assertThat(w.publicationDate()).isEqualTo(LocalDate.of(2026, 12, 8));
    assertThat(w.year()).isEqualTo((short) 2026);
    assertThat(w.type()).isEqualTo("article");
    assertThat(w.license()).isNull();
    assertThat(hasId(hw, IdScheme.URL, "https://zookeys.pensoft.net/article/217759")).isTrue();
    assertThat(hw.ids().get(0)).isEqualTo(IdScheme.id(IdScheme.DOI, "10.3897/zookeys.1299.217759"));
  }

  @Test
  void feedEnclosureAndPageMetaAreCandidates() {
    HarvestedWork hw = mapXml("<title>An invented beetle from nowhere</title><link>https://pub.example.org/a/1/</link>"
        + "<enclosure url=\"https://pub.example.org/files/a.pdf\" type=\"application/pdf\"/>"
        + "<dc:rights>https://creativecommons.org/licenses/by/4.0/</dc:rights>");
    assertThat(hw.pdfCandidates()).containsExactly(
        new org.catalogueoflife.garrulus.store.content.PdfCandidate("https://pub.example.org/files/a.pdf", "FEED",
            "cc-by", false));
    assertThat(mapXml("<title>An invented beetle from nowhere</title><link>https://pub.example.org/a/1/</link>")
        .pdfCandidates()).isEmpty();
  }

  @Test
  void mdpiRightsGiveCcBy() throws IOException {
    HarvestedWork hw = map("mdpi-rss1.xml", 0);
    Work w = hw.work();
    assertThat(w.license()).isEqualTo("cc-by");
    assertThat(w.title()).isEqualTo("Beyond the Amniote Dichotomy: Osteoderm Development in Armadillos (Xenarthra) "
        + "Shares Conserved Ossification Patterns with Some Sauropsids"); // the citation prefix is gone
    assertThat(w.doi()).isEqualTo("10.3390/d18120777");
    assertThat(w.volume()).isEqualTo("18");
    assertThat(w.issue()).isEqualTo("12");
    assertThat(w.pages()).isEqualTo("777");
    assertThat(w.publicationDate()).isEqualTo(LocalDate.of(2026, 12, 9));
    assertThat(w.authors()).startsWith("[{\"name\":\"Cecilia M. Krmpotic\"},{\"name\":\"Alejo C. Scarano\"}")
        .endsWith("{\"name\":\"Claudio G. Barbeito\"}]");
    assertThat(w.abstractJats()).startsWith("<jats:p>This study presents").doesNotContain("Krmpotic");
  }

  @Test
  void mdpiDoubleEscapedEntityInTitle() throws IOException {
    assertThat(map("mdpi-rss1.xml", 1).work().title()).startsWith("Biogeographical Structure").contains("Yucatán Peninsula")
        .doesNotContain("&");
  }

  @Test
  void wileyDoiFromLink() throws IOException {
    HarvestedWork hw = map("wiley-rss2.xml", 1);
    assertThat(hw.work().doi()).isEqualTo("10.5555/jfe.70086");
    assertThat(hw.work().title()).isEqualTo("A note on the invented genus Placeholderia"); // <i> stripped
    assertThat(hw.work().authors()).isEqualTo("[{\"name\":\"Maria Sample\"},{\"name\":\"Pedro Exemplo\"}]");
    // the 2 abstract-less volume line and a short abstract: no JATS, no source
    assertThat(hw.work().abstractJats()).isNull();
    assertThat(hw.work().abstractJatsSource()).isNull();
    // dc:date, as written; the cover date (1 Oct) is only the last resort
    assertThat(hw.work().publicationDate()).isEqualTo(LocalDate.of(2026, 12, 7));
    // the link without af=R is the URL id
    assertThat(hasId(hw, IdScheme.URL, "https://fictional.example.com/doi/10.5555/jfe.70086")).isTrue();
    HarvestedWork first = map("wiley-rss2.xml", 0);
    assertThat(first.work().authors()).isEqualTo(
        "[{\"name\":\"Jane Example\"},{\"name\":\"Loukia Sample\"},{\"name\":\"Joan Carles Placeholder\"},"
            + "{\"name\":\"Dean C. Fictus\"}]");
    assertThat(first.work().abstractJats()).contains("<jats:italic>E. fictus</jats:italic>");
  }

  @Test
  void editorialSkipped() throws IOException {
    assertThat(map("ojs-rss1.xml", 2)).isNull(); // "Editorial: …"
    assertThat(map("blogger-atom.xml", 1)).isNull(); // "Call for papers"
    assertThat(map("blogger-atom.xml", 2)).isNull(); // "Obituary"
    assertThat(map("wordpress-rss2.xml", 2)).isNull(); // "Obituary"
    assertThat(mapXml("<title>Why a new genus</title><category>Editorial</category>")).isNull();
    assertThat(mapXml("<title>Why a new genus</title><category> NEWS </category>")).isNull();
    assertThat(mapXml("<title>Why a new genus</title><category>Announcements</category>")).isNull();
    assertThat(mapXml("<title>Why a new genus</title><category>Events</category>")).isNull();
    assertThat(mapXml("<title>Why a new genus</title><category>Research Article</category>")).isNotNull();
    assertThat(mapXml("<title>Why a new genus</title><category>News and Views on Plants</category>")).isNotNull(); // whole value
    assertThat(mapXml("<title>Editorial Board changes in the genus Examplea</title>")).isNotNull(); // a real title
    assertThat(mapXml("<title>Event-related changes in Examplea</title>")).isNotNull();
    assertThat(mapXml("<title>News-based species lists of Examplea</title>")).isNotNull();
    assertThat(mapXml("<title>Events in the life of Examplea</title>")).isNotNull();
    assertThat(mapXml("<title>News - what is new in Examplea</title>")).isNull();
    assertThat(mapXml("<title>Obituary of Dr Example</title>")).isNull();
  }

  @Test
  void skippedWithoutUsableTitle() {
    assertThat(mapXml("<link>https://x.example.org/a</link>")).isNull();
    assertThat(mapXml("<title> &lt;i&gt;&lt;/i&gt; </title>")).isNull();
    assertThat(mapXml("<title>Title Pending 26137</title><link>https://x.example.org/a</link>")).isNull();
  }

  @Test
  void erratumTyped() throws IOException {
    HarvestedWork wiley = map("wiley-rss2.xml", 2); // "Corrigendum: invented errors"
    assertThat(wiley).isNotNull();
    assertThat(wiley.work().type()).isEqualTo("erratum");
    assertThat(mapXml("<title>Something fixed</title><category>Erratum</category>").work().type()).isEqualTo("erratum");
    assertThat(mapXml("<title>Correction: invented errors</title>").work().type()).isEqualTo("erratum");
    assertThat(mapXml("<title>Correction to: invented errors</title>").work().type()).isEqualTo("erratum");
    assertThat(mapXml("<title>Corrigendum</title>").work().type()).isEqualTo("erratum");
    assertThat(mapXml("<title>Corrections in the genus Examplea</title>").work().type()).isEqualTo("article");
    assertThat(mapXml("<title>Correction of the type locality of Examplea fictus</title>").work().type())
        .isEqualTo("article");
    assertThat(mapXml("<title>Corrected taxonomy of the genus Examplea</title>").work().type()).isEqualTo("article");
  }

  @Test
  void doiNormalisedFromEncodedLink() {
    HarvestedWork hw = mapXml("<title>A paper on Examplea</title>"
        + "<link>https://pub.example.org/doi/full/10.5555/ABC.%281%29-2/full?af=R</link>");
    assertThat(hw.work().doi()).isNotNull().isEqualTo(hw.work().doi().toLowerCase());
    assertThat(hw.ids().get(0).scheme()).isEqualTo("DOI");
    // the same normalisation as IdScheme.id gives for the DOI of the item
    FeedItem item = FeedParserTest.oneItem("<title>x</title>"
        + "<link>https://pub.example.org/doi/full/10.5555/ABC.%281%29-2/full?af=R</link>");
    assertThat(hw.work().doi()).isEqualTo(IdScheme.id(IdScheme.DOI, item.doi()).value());
    // a DOI written as a resolver URL in dc:identifier
    HarvestedWork other = mapXml("<title>A paper on Examplea</title><dc:identifier>https://doi.org/10.5555/XYZ.9</dc:identifier>");
    assertThat(other.work().doi()).isEqualTo("10.5555/xyz.9");
  }

  @Test
  void rfc1123DateParsed() {
    assertThat(date("<pubDate>Tue, 8 Dec 2026 18:51:34 +0000</pubDate>")).isEqualTo(LocalDate.of(2026, 12, 8));
    assertThat(date("<pubDate>Mon, 07 Dec 2026 22:23:41 -0800</pubDate>")).isEqualTo(LocalDate.of(2026, 12, 7));
    assertThat(date("<pubDate>Wed, 9 Dec 2026 11:45:08 GMT</pubDate>")).isEqualTo(LocalDate.of(2026, 12, 9));
    assertThat(date("<pubDate>Wed, 09 Dec 2026 11:45:08 EST</pubDate>")).isEqualTo(LocalDate.of(2026, 12, 9));
    assertThat(date("<pubDate>9 Dec 2026</pubDate>")).isEqualTo(LocalDate.of(2026, 12, 9));
    assertThat(date("<pubDate>Thu, 03 Dec 26 09:56:12 +0000</pubDate>")).isEqualTo(LocalDate.of(2026, 12, 3));
  }

  @Test
  void isoDatesAndPartialDates() {
    assertThat(date("<dc:date>2026-06-18T01:57:26Z</dc:date>")).isEqualTo(LocalDate.of(2026, 6, 18));
    assertThat(date("<dc:date>2026-12-07T10:23:41-08:00</dc:date>")).isEqualTo(LocalDate.of(2026, 12, 7));
    assertThat(date("<dc:date>2026-12-09</dc:date>")).isEqualTo(LocalDate.of(2026, 12, 9));
    assertThat(date("<dc:date>2026-03</dc:date>")).isEqualTo(LocalDate.of(2026, 3, 1));
    HarvestedWork yearOnly = mapXml("<title>x y z</title><dc:date>2025</dc:date>");
    assertThat(yearOnly.work().publicationDate()).isNull();
    assertThat(yearOnly.work().year()).isEqualTo((short) 2025);
    for (String bad : new String[] {"yesterday", "2026-13-45", "31 Feb 2026", "", "99999"}) {
      HarvestedWork hw = mapXml("<title>x y z</title><dc:date>" + bad + "</dc:date>");
      assertThat(hw.work().publicationDate()).as(bad).isNull();
      assertThat(hw.work().year()).as(bad).isNull();
    }
    assertThat(mapXml("<title>x y z</title>").work().publicationDate()).isNull();
  }

  @Test
  void datesMoreThanAWeekAheadAreDropped() throws IOException {
    // an issue date as the only date: placed by first-seen instead (HitWindow rejects dates beyond today + 7)
    HarvestedWork ahead = mapXml("<title>x y z</title><prism:coverDate>2026-12-17</prism:coverDate>");
    assertThat(ahead.work().publicationDate()).isNull();
    assertThat(ahead.work().year()).isNull();
    assertThat(date("<dc:date>2026-12-16</dc:date>")).isEqualTo(LocalDate.of(2026, 12, 16)); // today + 7: kept
    assertThat(date("<dc:date>2026-12-17T00:00:00Z</dc:date>")).isNull(); // today + 8
    assertThat(mapXml("<title>x y z</title><dc:date>2027</dc:date>").work().year()).isNull();
    assertThat(mapXml("<title>x y z</title><dc:date>2026</dc:date>").work().year()).isEqualTo((short) 2026);
    // T&F: dc:date (online) is used and the later cover date ignored
    assertThat(map("tandf-rss1.xml", 0).work().publicationDate()).isEqualTo(LocalDate.of(2026, 6, 18));
  }

  @Test
  void hostileInputIsLinear() {
    String spaces = " ".repeat(200_000);
    org.junit.jupiter.api.Assertions.assertTimeoutPreemptively(java.time.Duration.ofSeconds(5), () -> {
      FeedItem item = FeedParserTest.oneItem("<title>A paper on Examplea</title><description>"
          + ("&lt;" + spaces).repeat(2) + "</description><dc:rights>" + spaces + "(" + spaces + "</dc:rights>"
          + "<category>" + spaces + "</category><dc:date>" + spaces + "x</dc:date>");
      FeedItems.toHarvested(item, SOURCE, TODAY);
    });
  }

  private static LocalDate date(String xml) {
    return mapXml("<title>A paper on Examplea</title>" + xml).work().publicationDate();
  }

  @Test
  void licenceFromFirstRightsValueThatMaps() throws IOException {
    assertThat(map("blogger-atom.xml", 0).work().license()).isEqualTo("cc-by"); // "Creative Commons Attribution 4.0"
    assertThat(map("ojs-rss1.xml", 0).work().license()).isNull(); // "Copyright (c) 2026 Example Press"
    HarvestedWork two = mapXml("<title>x y z</title><dc:rights>(c) Press</dc:rights>"
        + "<dc:rights>https://creativecommons.org/licenses/by-nc/4.0/</dc:rights><prism:copyright>CC BY 4.0</prism:copyright>");
    assertThat(two.work().license()).isEqualTo("cc-by-nc");
    assertThat(two.licenceValues()).startsWith("(c) Press", "https://creativecommons.org/licenses/by-nc/4.0/");
    assertThat(mapXml("<title>x y z</title><dc:rights>Creative Commons Attribution-NonCommercial-NoDerivatives 4.0 "
        + "International License</dc:rights>").work().license()).isEqualTo("cc-by-nc-nd");
    assertThat(mapXml("<title>x y z</title><dc:rights>CC0 1.0</dc:rights>").work().license()).isEqualTo("cc0");
    assertThat(mapXml("<title>x y z</title><dc:rights>https://publisher.example.org/terms</dc:rights>").work().license())
        .isNull();
  }

  @Test
  void urlIdsFromLinkAndDifferentGuid() throws IOException {
    HarvestedWork wp = map("wordpress-rss2.xml", 0);
    assertThat(wp.ids()).extracting(Identifier::scheme).containsOnly("URL");
    assertThat(wp.ids()).hasSize(2); // permalink and the ?p= guid
    assertThat(hasId(wp, IdScheme.URL, "https://wp.example.org/publication/examplea-fictus-sp-n")).isTrue();
    // a guid equal to the link, or no URL at all, adds nothing
    HarvestedWork same = mapXml("<title>x y z</title><link>https://x.example.org/a</link><guid>https://x.example.org/a/</guid>");
    assertThat(same.ids()).hasSize(1);
    HarvestedWork doiGuid = mapXml("<title>x y z</title><link>https://x.example.org/a</link><guid>10.5555/x.1</guid>");
    assertThat(doiGuid.ids()).hasSize(2).first().isEqualTo(IdScheme.id(IdScheme.DOI, "10.5555/x.1"));
    // relative T&F links are already resolved by the parser; af=R is dropped by the URL scheme
    HarvestedWork tf = map("tandf-rss1.xml", 1);
    assertThat(hasId(tf, IdScheme.URL, "https://feeds.example.org/doi/full/10.5555/sn.2026.0002")).isTrue();
  }

  @Test
  void bloggerAnnouncementKeepsTitleTypeAndAbstractIsShort() throws IOException {
    HarvestedWork hw = map("blogger-atom.xml", 0);
    assertThat(hw.work().title()).isEqualTo("New issue: a new species of Examplea from Nowhere");
    assertThat(hw.work().abstractJats()).isNull(); // under 100 letters
    assertThat(hw.work().publicationDate()).isEqualTo(LocalDate.of(2026, 2, 18));
  }

  @Test
  void tandfNoAbstractAndVolumeIssue() throws IOException {
    Work w = map("tandf-rss1.xml", 0).work();
    assertThat(w.abstractJats()).isNull();
    assertThat(w.volume()).isEqualTo("24");
    assertThat(w.issue()).isEqualTo("2");
    assertThat(w.publicationDate()).isEqualTo(LocalDate.of(2026, 6, 18)); // dc:date, not the cover date
    assertThat(w.authors()).isEqualTo("[]"); // an affiliation run, not names
    assertThat(map("tandf-rss1.xml", 2).work().title()).startsWith("Book review"); // kept: not in the skip list
  }

  @Test
  void pagesFromRange() {
    assertThat(mapXml("<title>x y z</title><prism:startingPage>151</prism:startingPage><prism:endingPage>173</prism:endingPage>")
        .work().pages()).isEqualTo("151-173");
    assertThat(mapXml("<title>x y z</title><prism:startingPage>151</prism:startingPage>").work().pages()).isEqualTo("151");
    assertThat(mapXml("<title>x y z</title>").work().pages()).isNull();
  }

  @Test
  void authorsSplitOnlyWhenSafe() {
    assertThat(mapXml("<title>x y z</title><dc:creator>Smith, J.</dc:creator>").work().authors())
        .isEqualTo("[{\"name\":\"Smith, J.\"}]");
    assertThat(mapXml("<title>x y z</title><dc:creator>Jane Example; John Sample</dc:creator>").work().authors())
        .isEqualTo("[{\"name\":\"Jane Example\"},{\"name\":\"John Sample\"}]");
    assertThat(mapXml("<title>x y z</title><dc:creator>Jane Example, John Sample and Alice Placeholder</dc:creator>")
        .work().authors()).isEqualTo("[{\"name\":\"Jane Example\"},{\"name\":\"John Sample\"},{\"name\":\"Alice Placeholder\"}]");
  }
}

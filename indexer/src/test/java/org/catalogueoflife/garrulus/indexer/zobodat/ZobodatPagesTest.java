package org.catalogueoflife.garrulus.indexer.zobodat;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.net.URI;
import java.util.List;
import org.catalogueoflife.garrulus.indexer.zobodat.ZobodatPages.Article;
import org.catalogueoflife.garrulus.indexer.zobodat.ZobodatPages.SeriesPage;
import org.catalogueoflife.garrulus.indexer.zobodat.ZobodatPages.SeriesRef;
import org.catalogueoflife.garrulus.indexer.zobodat.ZobodatPages.Volume;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.junit.jupiter.api.Test;

/** Hand-made, trimmed fixtures with the markup of the pages on zobodat.at (no request is ever made). */
class ZobodatPagesTest {

  private static final URI SITE = URI.create("https://www.zobodat.at/");
  private static final URI CARINTHIA = URI.create("https://www.zobodat.at/publikation_series.php?id=2853");
  private static final String SEIDEN = "Beiträge zur Kenntnis der wilden Seidenspinner";

  private static Document load(String name, URI base) throws IOException {
    try (var in = ZobodatPagesTest.class.getResourceAsStream("/zobodat/" + name)) {
      return Jsoup.parse(in, "UTF-8", base.toString());
    }
  }

  private static List<Article> seiden() throws IOException {
    return ZobodatPages.articles(load("volume-seidenspinner.html", SITE), SEIDEN, "24_2", SITE);
  }

  @Test
  void indexHas3Series() throws IOException {
    List<SeriesRef> series = ZobodatPages.series(load("series-index.html", SITE));
    assertThat(series).containsExactly(
        new SeriesRef(21115, "Abhandlungen aus dem Gebiete der Naturwissenschaften Hamburg"),
        new SeriesRef(2853, "Carinthia II"),
        new SeriesRef(21619, SEIDEN));
  }

  @Test
  void seriesPageVolumesNewestFirst() throws IOException {
    SeriesPage page = ZobodatPages.series(load("series-seidenspinner.html", CARINTHIA), CARINTHIA);
    assertThat(page.title()).isEqualTo(SEIDEN);
    assertThat(page.volumes()).extracting(Volume::label).containsExactly("24_5", "13");
    assertThat(page.volumes()).extracting(Volume::year).containsExactly(2026, 2015);
    assertThat(page.volumes()).extracting(Volume::id).containsExactly(77477, 73929);
    assertThat(page.volumes().get(0).title()).isEqualTo("Beiträge zur Kenntnis der wilden Seidenspinner 24/5");
    assertThat(page.next()).isNull();
    assertThat(page.issns()).isEmpty();
    assertThat(page.homepage()).isNull();
  }

  @Test
  void carinthiaVolumeLabelsKeepUnderscores() throws IOException {
    SeriesPage page = ZobodatPages.series(load("series-carinthia.html", CARINTHIA), CARINTHIA);
    assertThat(page.volumes()).extracting(Volume::label).containsExactly("216_136_1", "215_135_2");
    assertThat(page.volumes()).extracting(Volume::year).containsExactly(2026, 2025);
    // the label alone is also the title where the site gives nothing more
    assertThat(page.volumes().get(0).title()).isEqualTo("216_136_1");
  }

  @Test
  void yearFromAPlainRangeOrNothing() {
    assertThat(ZobodatPages.volume(1, "13 (2014-2015): Band 13")).isEqualTo(new Volume(1, "13", 2015, "Band 13"));
    assertThat(ZobodatPages.volume(2, "7 (2009): x")).isEqualTo(new Volume(2, "7", 2009, "x"));
    assertThat(ZobodatPages.volume(3, "Sonderheft: x")).isEqualTo(new Volume(3, "Sonderheft", null, "x"));
  }

  @Test
  void seriesNextPage() throws IOException {
    SeriesPage first = ZobodatPages.series(load("series-carinthia.html", CARINTHIA), CARINTHIA);
    assertThat(first.next()).isEqualTo(URI.create("https://www.zobodat.at/publikation_series.php?id=2853&volumes_p=2"));
    // the last page has no next arrow
    SeriesPage last = ZobodatPages.series(load("series-carinthia-p2.html", CARINTHIA), CARINTHIA);
    assertThat(last.next()).isNull();
    assertThat(last.volumes()).extracting(Volume::label).containsExactly("82");
  }

  @Test
  void issnAndUrlFromHeader() throws IOException {
    SeriesPage page = ZobodatPages.series(load("series-carinthia.html", CARINTHIA), CARINTHIA);
    assertThat(page.title()).isEqualTo("Carinthia II");
    assertThat(page.issns()).containsExactly("0374-6771");
    assertThat(page.homepage()).isEqualTo(URI.create("http://www.naturwissenschaft-ktn.at"));
  }

  @Test
  void noVolumes() throws IOException {
    URI base = URI.create("https://www.zobodat.at/publikation_series.php?id=21446");
    SeriesPage page = ZobodatPages.series(load("series-weevils.html", base), base);
    assertThat(page.title()).isEqualTo("Weevil News");
    assertThat(page.volumes()).isEmpty();
    assertThat(page.next()).isNull();
    assertThat(page.issns()).containsExactly("1615-3472");
    // an attribute glued to the one before it (target="_blank"href=...) is still read
    assertThat(page.homepage()).isEqualTo(URI.create("https://curci.de/"));
  }

  @Test
  void titleWithDashKept() throws IOException {
    Article a = seiden().get(0);
    assertThat(a.id()).isEqualTo(555025);
    assertThat(a.title()).isEqualTo("Süd-Kalimantan – entomologische und andere Beobachtungen. South Kalimantan – "
        + "entomological and other observations");
    assertThat(a.year()).isEqualTo(2026);
  }

  @Test
  void pagesAndPdf() throws IOException {
    Article a = seiden().get(0);
    assertThat(a.pages()).isEqualTo("43 - 64");
    assertThat(a.pdf()).isEqualTo(URI.create("https://www.zobodat.at/pdf/Beitr-Kenntnis-wilden-Seidenspinner_24_2_0043-0064.pdf"));
  }

  @Test
  void authorsInOrder() throws IOException {
    assertThat(seiden().get(0).authors()).containsExactly("Ulrich Paukstadt", "Laela Hayati Paukstadt");
  }

  @Test
  void onePageArticle() throws IOException {
    Article a = seiden().get(2);
    assertThat(a.pages()).isEqualTo("76");
    // the title equals the series title: only the suffix from the right is cut
    assertThat(a.title()).isEqualTo(SEIDEN);
    assertThat(a.authors()).containsExactly("Ulrich Paukstadt");
  }

  @Test
  void missingFinalStop() throws IOException {
    Article a = seiden().get(1);
    assertThat(a.pages()).isEqualTo("73 - 75");
    assertThat(a.title()).endsWith("(Lepidoptera: Saturniidae)").doesNotContain("24_2");
  }

  @Test
  void authorsLinkedOrNotAndNoneAtAll() throws IOException {
    List<Article> l = ZobodatPages.articles(load("volume-lbb.html", SITE), "Linzer biologische Beiträge", "0038_2", SITE);
    assertThat(l).hasSize(3);
    assertThat(l.get(0).authors()).containsExactly("Franz Essl");
    assertThat(l.get(1).authors()).containsExactly("Stefan Brameshuber", "Stefan Langmaier", "Robert A. Patzner");
    assertThat(l.get(2).authors()).isEmpty();
    assertThat(l.get(2).title()).isEqualTo("GESAMTINHALTSVERZEICHNIS");
    assertThat(l.get(2).year()).isEqualTo(2006);
    assertThat(l.get(2).id()).isEqualTo(43990);
  }

  @Test
  void lineBreaksInATitleBecomeSpaces() throws IOException {
    List<Article> l = ZobodatPages.articles(load("volume-lbb.html", SITE), "Linzer biologische Beiträge", "0038_2", SITE);
    assertThat(l.get(0).title()).isEqualTo(
        "Bemerkenswerte floristische Funde aus Wien, Niederösterreich, dem Burgenland und der Steiermark, Teil IV");
    assertThat(l.get(0).pages()).isEqualTo("1071 - 1103");
  }

  @Test
  void aVolumeLabelThatDiffersFromTheCitationStillCutsFromTheRight() throws IOException {
    // the volume page is headed "LBB 38/2/2006" while the citation line says "0038_2"
    List<Article> l = ZobodatPages.articles(load("volume-lbb.html", SITE), "Linzer biologische Beiträge",
        "LBB 38/2/2006", SITE);
    assertThat(l.get(1).title()).isEqualTo("Makrozoobenthos-Untersuchungen an einem begradigten und einem "
        + "revitalisierten Bachabschnitt im Stadtgebiet von Salzburg");
    assertThat(l.get(1).pages()).isEqualTo("1221 - 1232");
  }

  @Test
  void nextArticlePageResolvedAgainstTheDocumentLocation() throws IOException {
    URI base = URI.create("https://www.zobodat.at/publikation_volumes.php?id=77100");
    Document d = load("volume-lbb.html", base);
    assertThat(ZobodatPages.next(d)).isEqualTo(
        URI.create("https://www.zobodat.at/publikation_volumes.php?id=77100&articles_p=2"));
    assertThat(ZobodatPages.next(load("volume-seidenspinner.html", base))).isNull();
  }

  /** A volume page of the given citation lines (the site's markup, trimmed): each entry has a Zitat and a PDF link. */
  private static Document page(String... citations) {
    StringBuilder b = new StringBuilder("<ul class='search-results-list fancy wide'>");
    int n = 1;
    for (String c : citations) {
      b.append("<li class='result result-list even'><div class='content'><div class='title'>").append(c)
          .append("</div><div><a href='publikation_articles.php?id=").append(n)
          .append("'>Zitat</a> | <a href='pdf/f").append(n++).append(".pdf'>PDF</a></div></div></li>");
    }
    return Jsoup.parse(b.append("</ul>").toString(), SITE.toString());
  }

  private static List<Article> parse(String series, String label, String... citations) {
    return ZobodatPages.articles(page(citations), series, label, SITE);
  }

  @Test
  void aSeriesNameWithADashIsCutWhole() {
    List<Article> l = parse("Berichte – Teil 2", "7",
        "Anna Beispiel (2001): Ein Titel – Zusatz – Berichte – Teil 2 – 7: 5 - 9.",
        // the label of the volume differs from the one in the line: the series alone still cuts
        "Anna Beispiel (2001): Noch ein Titel – Berichte – Teil 2 – 0007: 11.");
    assertThat(l).extracting(Article::title).containsExactly("Ein Titel – Zusatz", "Noch ein Titel");
    assertThat(l).extracting(Article::pages).containsExactly("5 - 9", "11");
  }

  @Test
  void pagesWithAColon() {
    Article a = parse("Berichte", "7", "Anna Beispiel (2001): Ein Titel – Berichte – 7: 12 - 15: Taf. 2.").get(0);
    assertThat(a.title()).isEqualTo("Ein Titel");
    assertThat(a.pages()).isEqualTo("12 - 15: Taf. 2");
    // also when the label has to be found by the series alone
    Article b = parse("Berichte", "8", "Anna Beispiel (2001): Ein Titel – Berichte – 7: 12 - 15: Taf. 2.").get(0);
    assertThat(b.title()).isEqualTo("Ein Titel");
    assertThat(b.pages()).isEqualTo("12 - 15: Taf. 2");
  }

  @Test
  void aNameWithADashInTheSeriesGivenWrongIsSkippedNotHalfCut() {
    // series differs from the line and has a dash: the last-two-groups rule is not applied; the entry is skipped
    assertThat(parse("Berichte – Teil 3", "7", "Anna Beispiel (2001): Ein Titel – Berichte – Teil 2 – 7: 5 - 9.")).isEmpty();
  }

  @Test
  void anEntryWithoutTheSuffixIsSkipped() {
    List<Article> l = parse("Berichte", "7",
        "Anna Beispiel (2001): Ein Titel ohne Zitatende",
        "Anna Beispiel (2001): Gut – Berichte – 7: 3.");
    assertThat(l).extracting(Article::id).containsExactly(2);
  }

  @Test
  void aTitleWithAYearInBracketsAndAColonIsNotSplit() {
    Article a = parse("Berichte", "7",
        "Anna Beispiel, Bernd Muster (2001): Zur Gattung Beispiel (1758): eine Revision – Berichte – 7: 3 - 4.").get(0);
    assertThat(a.authors()).containsExactly("Anna Beispiel", "Bernd Muster");
    assertThat(a.year()).isEqualTo(2001);
    assertThat(a.title()).isEqualTo("Zur Gattung Beispiel (1758): eine Revision");
  }

  @Test
  void aBracketedNicknameInTheAuthorsIsKept() {
    Article a = parse("Berichte", "7", "Anna (Annie) Beispiel (2001): Ein Titel – Berichte – 7: 3.").get(0);
    assertThat(a.authors()).containsExactly("Anna (Annie) Beispiel");
    assertThat(a.year()).isEqualTo(2001);
  }

  @Test
  void anEntryWithoutTheYearFormIsSkipped() {
    // no "(year):" up front: the "(1758): " inside the title must not stand in for it
    List<Article> l = parse("Berichte", "7",
        "Anna Beispiel: Zur Gattung Beispiel (1758): eine Revision – Berichte – 7: 3 - 4.",
        "Zur Gattung Beispiel – Berichte – 7: 3 - 4.");
    assertThat(l).isEmpty();
  }

  @Test
  void anIdBeyondTheIntRangeSkipsTheRow() {
    Document d = Jsoup.parse("<ul><li class='result'><div class='title'>x (2001): T – S – 1: 2.</div>"
        + "<a href='publikation_articles.php?id=12345678901'>Zitat</a></li></ul>", SITE.toString());
    assertThat(ZobodatPages.articles(d, "S", "1", SITE)).isEmpty();
    Document idx = Jsoup.parse("<ul><li class='result'><a href='publikation_series.php?id=12345678901'></a>"
        + "<div class='title'>A</div></li></ul>");
    assertThat(ZobodatPages.series(idx)).isEmpty();
  }
}

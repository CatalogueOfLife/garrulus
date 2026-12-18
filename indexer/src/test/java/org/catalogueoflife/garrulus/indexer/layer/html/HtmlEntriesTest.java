package org.catalogueoflife.garrulus.indexer.layer.html;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.util.List;
import org.catalogueoflife.garrulus.indexer.layer.HarvestedWork;
import org.catalogueoflife.garrulus.indexer.layer.html.kit.PartialDate;
import org.catalogueoflife.garrulus.store.ident.IdScheme;
import org.catalogueoflife.garrulus.store.ident.Identifier;
import org.catalogueoflife.garrulus.store.work.Layer;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;

class HtmlEntriesTest {

  private static final long SOURCE = 42L;
  private static final String ABSTRACT = "<p>The new species <i>Carabus exemplaris</i> is described from the "
      + "mountains of an invented range and compared with its closest relatives, from which it differs in the shape "
      + "of the pronotum and the colour of the elytra.</p>";

  private static Entry entry(String title, List<String> authors, @Nullable String volume, @Nullable String pages,
      @Nullable PartialDate date, @Nullable String abs, @Nullable String doi, @Nullable String article,
      @Nullable String pdf) {
    return new Entry(title, authors, volume, null, pages, date, abs, doi, article == null ? null : URI.create(article),
        pdf == null ? null : URI.create(pdf), null);
  }

  private static Entry thin(String title) {
    return entry(title, List.of(), null, null, null, null, null, "https://example.org/a/1", null);
  }

  private static List<String> values(HarvestedWork h, IdScheme scheme) {
    return h.ids().stream().filter(i -> i.scheme().equals(scheme.toString())).map(Identifier::value).toList();
  }

  @Test
  void thinEntriesBecomeWorksOrNothing() {
    // no title: not stored
    assertThat(HtmlEntries.toHarvested(thin("  "), SOURCE)).isNull();
    // no key: not stored
    assertThat(HtmlEntries.toHarvested(entry("A title", List.of(), null, null, null, null, null, null, null), SOURCE))
        .isNull();
    // a year-only date sets year and no publication date; no authors, no abstract, no PDF: still a work
    HarvestedWork h = HtmlEntries.toHarvested(entry("A thin title", List.of(), null, null, new PartialDate(2025, null, null),
        null, null, "https://example.org/a/2", null), SOURCE);
    assertThat(h).isNotNull();
    assertThat(h.layer()).isEqualTo(Layer.HTML);
    assertThat(h.work().sourceId()).isEqualTo(SOURCE);
    assertThat(h.work().year()).isEqualTo((short) 2025);
    assertThat(h.work().publicationDate()).isNull();
    assertThat(h.work().abstractJats()).isNull();
    assertThat(h.work().abstractJatsSource()).isNull();
    assertThat(h.work().license()).isNull();
    assertThat(h.pdfCandidates()).isEmpty();
    // a full date sets both
    HarvestedWork f = HtmlEntries.toHarvested(entry("Dated", List.of("Jane Doe", "Max Muster"), "12", "5-17",
        new PartialDate(2025, 3, 7), null, null, "https://example.org/a/3", null), SOURCE);
    assertThat(f.work().publicationDate()).hasToString("2025-03-07");
    assertThat(f.work().volume()).isEqualTo("12");
    assertThat(f.work().pages()).isEqualTo("5-17");
    assertThat(f.work().authors()).contains("Jane Doe").contains("Max Muster");
  }

  @Test
  void compositeKeyOnlyEntryIsNotStored() {
    Entry e = entry("A title", List.of("Doe, J."), "3", "10-12", null, null, null, null, null);
    assertThat(e.key()).isEqualTo("v3p10aDoe, J.");
    // no DOI, article URL or PDF URL: nothing to find the work again by, so it would be inserted anew on every visit
    assertThat(HtmlEntries.toHarvested(e, SOURCE)).isNull();
  }

  @Test
  void titleIsCleanedLikeEveryLayersTitle() {
    HarvestedWork h = HtmlEntries.toHarvested(thin("A new <i>Carabus</i>  from &amp; beyond"), SOURCE);
    assertThat(h.work().title()).isEqualTo("A new Carabus from & beyond");
  }

  @Test
  void keyPrefersDoiThenUrls() {
    Entry all = entry("T", List.of("Doe, J."), "3", "10-12", null, null, "https://doi.org/10.1234/ABC.1",
        "https://www.example.org/a/1/", "https://example.org/p.pdf");
    assertThat(all.key()).isEqualTo("10.1234/abc.1");
    Entry noDoi = entry("T", List.of("Doe, J."), "3", "10-12", null, null, null, "https://www.example.org/a/1/", "https://example.org/p.pdf");
    assertThat(noDoi.key()).isEqualTo("https://www.example.org/a/1");
    Entry pdfOnly = entry("T", List.of("Doe, J."), "3", "10-12", null, null, null, null, "https://example.org/p.pdf");
    assertThat(pdfOnly.key()).isEqualTo("https://example.org/p.pdf");
    Entry composite = entry("T", List.of("Doe, J.", "Roe, K."), "3", "10-12", null, null, null, null, null);
    assertThat(composite.key()).isEqualTo("v3p10aDoe, J.");
    assertThat(entry("T", List.of("Doe"), null, "10", null, null, null, null, null).key()).isNull();
    assertThat(entry("T", List.of("Doe"), "3", null, null, null, null, null, null).key()).isNull();
    assertThat(entry("T", List.of(), "3", "10", null, null, null, null, null).key()).isNull();
  }

  @Test
  void extraIdentifiers() {
    Identifier zo = IdScheme.id(IdScheme.ZOBODAT, "4711");
    Entry e = new Entry("T", List.of("Doe, J."), "3", null, "10-12", null, null, null,
        URI.create("https://www.zobodat.at/publikation_articles.php?id=4711"), URI.create("https://example.org/p.pdf"),
        null, List.of(zo));
    assertThat(e.identifiers()).containsExactly(zo);
    // the entry key is the identifier, before the URLs; a DOI still comes first
    assertThat(e.key()).isEqualTo("4711");
    Entry withDoi = new Entry("T", List.of(), null, null, null, null, null, "10.1234/abc", null, null, null, List.of(zo));
    assertThat(withDoi.key()).isEqualTo("10.1234/abc");
    // the 11-argument constructor has none
    assertThat(thin("T").identifiers()).isEmpty();
    assertThat(e.hash()).isNotEqualTo(new Entry("T", List.of("Doe, J."), "3", null, "10-12", null, null, null,
        URI.create("https://www.zobodat.at/publikation_articles.php?id=4711"), URI.create("https://example.org/p.pdf"),
        null).hash());

    HarvestedWork h = HtmlEntries.toHarvested(e, SOURCE);
    assertThat(values(h, IdScheme.ZOBODAT)).containsExactly("4711");
    assertThat(values(h, IdScheme.URL)).containsExactly("https://www.zobodat.at/publikation_articles.php?id=4711");
    assertThat(values(h, IdScheme.DOI)).isEmpty();
    // an identifier is enough to store an entry that has no URL at all
    HarvestedWork only = HtmlEntries.toHarvested(
        new Entry("T", List.of(), null, null, null, null, null, null, null, null, null, List.of(zo)), SOURCE);
    assertThat(only).isNotNull();
    assertThat(values(only, IdScheme.ZOBODAT)).containsExactly("4711");
  }

  @Test
  void hashChangesWithAnyField() {
    Entry a = thin("One");
    assertThat(a.hash()).hasSize(64).isEqualTo(thin("One").hash());
    assertThat(a.hash()).isNotEqualTo(thin("Two").hash());
    Entry withAbstract = entry("One", List.of(), null, null, null, ABSTRACT, null, "https://example.org/a/1", null);
    assertThat(withAbstract.hash()).isNotEqualTo(a.hash());
  }

  @Test
  void pdfUrlIsTheUrlIdentifierOnlyWithoutDoiAndArticle() {
    String pdf = "https://example.org/files/p1.pdf";
    HarvestedWork onlyPdf = HtmlEntries.toHarvested(entry("T", List.of(), null, null, null, null, null, null, pdf), SOURCE);
    assertThat(values(onlyPdf, IdScheme.URL)).containsExactly("https://example.org/files/p1.pdf");
    assertThat(values(onlyPdf, IdScheme.DOI)).isEmpty();

    HarvestedWork withArticle = HtmlEntries.toHarvested(
        entry("T", List.of(), null, null, null, null, null, "https://example.org/a/9", pdf), SOURCE);
    assertThat(values(withArticle, IdScheme.URL)).containsExactly("https://example.org/a/9");

    HarvestedWork withDoi = HtmlEntries.toHarvested(
        entry("T", List.of(), null, null, null, null, "10.1234/xyz", null, pdf), SOURCE);
    assertThat(values(withDoi, IdScheme.DOI)).containsExactly("10.1234/xyz");
    assertThat(values(withDoi, IdScheme.URL)).isEmpty();
    assertThat(withDoi.work().doi()).isEqualTo("10.1234/xyz");
  }

  @Test
  void abstractBecomesHtmlJats() {
    HarvestedWork h = HtmlEntries.toHarvested(
        entry("A new species", List.of(), null, null, null, ABSTRACT, null, "https://example.org/a/1", null), SOURCE);
    assertThat(h.work().abstractJatsSource()).isEqualTo("HTML");
    assertThat(h.work().abstractJats()).contains("<jats:italic>Carabus exemplaris</jats:italic>");
    String teaser = "<p>A short teaser of about sixty letters that says nothing at all more.</p>";
    HarvestedWork t = HtmlEntries.toHarvested(
        entry("A new species", List.of(), null, null, null, teaser, null, "https://example.org/a/1", null), SOURCE);
    assertThat(t.work().abstractJats()).isNull();
    assertThat(t.work().abstractJatsSource()).isNull();
  }

  @Test
  void pdfCandidateOriginHtml() {
    HarvestedWork h = HtmlEntries.toHarvested(
        entry("T", List.of(), null, null, null, null, null, "https://example.org/a/1", "https://example.org/p.pdf"), SOURCE);
    assertThat(h.pdfCandidates()).hasSize(1);
    assertThat(h.pdfCandidates().get(0).origin()).isEqualTo("HTML");
    assertThat(h.pdfCandidates().get(0).url()).isEqualTo("https://example.org/p.pdf");
    assertThat(h.pdfCandidates().get(0).licence()).isNull();
    assertThat(h.pdfCandidates().get(0).repository()).isFalse();
  }

  @Test
  void declaredLanguageIsCarried() {
    Entry e = new Entry("T", List.of(), null, null, null, null, null, null, URI.create("https://example.org/a/1"), null, "de");
    assertThat(HtmlEntries.toHarvested(e, SOURCE).declaredLanguage()).isEqualTo("de");
  }
}

package org.catalogueoflife.garrulus.indexer.crossref;

import static org.junit.jupiter.api.Assertions.*;

import java.io.IOException;
import java.io.InputStream;
import java.time.LocalDate;
import java.util.List;
import org.catalogueoflife.garrulus.finder.api.FinderJson;
import org.catalogueoflife.garrulus.indexer.openalex.WorkRecord;
import org.catalogueoflife.garrulus.store.content.PdfCandidate;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

class CrossrefWorksTest {

  static JsonNode item(int i) throws IOException {
    try (InputStream in = CrossrefWorksTest.class.getResourceAsStream("/crossref/works-page.json")) {
      return FinderJson.mapper().readTree(in).path("message").path("items").get(i);
    }
  }

  @Test
  void keepsJatsAbstract() throws IOException {
    WorkRecord w = CrossrefWorks.parse(item(0));
    assertTrue(w.abstractJats().startsWith("<jats:p>A review of the ground beetles"), w.abstractJats());
    assertTrue(w.abstractJats().endsWith("</jats:p>"));
    assertNull(w.abstractText());
    assertEquals("10.3897/zookeys.100.1545", w.doi());
    assertEquals("Ground beetles of the Ukraine (Coleoptera, Carabidae)", w.title());
    assertEquals(LocalDate.of(2011, 5, 20), w.publicationDate());
    assertEquals((short) 2011, w.year());
    assertEquals("100", w.volume());
    assertEquals("503-515", w.pages());
    assertEquals("article", w.type());
    assertEquals("cc-by", w.license());
    assertEquals(java.util.List.of("http://creativecommons.org/licenses/by/3.0/"), w.licenceValues());
    assertNull(w.openalexId());
    assertNull(w.openalexHasTei());
    assertNull(w.sourceOpenalexId());
    assertTrue(w.authors().contains("Alexander Putchkov"), w.authors());
  }

  @Test
  void partialDateKeepsTheYear() {
    JsonNode n = FinderJson.mapper().readTree(
        "{\"DOI\":\"10.1/X\",\"title\":[\"T\"],\"published\":{\"date-parts\":[[2020]]},\"license\":[]}");
    WorkRecord w = CrossrefWorks.parse(n);
    assertEquals("10.1/x", w.doi());
    assertNull(w.publicationDate());
    assertEquals((short) 2020, w.year());
    assertNull(w.abstractJats());
    assertNull(w.license());
  }

  @Test
  void issnsListed() throws IOException {
    assertEquals(List.of("1313-2970", "1313-2989"), CrossrefWorks.issns(item(0)));
  }

  private static LocalDate latest(String published) {
    return CrossrefWorks.latestPublished(FinderJson.mapper().readTree("{\"published\":" + published + "}"));
  }

  /** M2-K2: a partial date counts at its latest possible day. */
  @Test
  void latestPublishedDay() {
    assertEquals(LocalDate.of(2015, 12, 31), latest("{\"date-parts\":[[2015]]}"));
    assertEquals(LocalDate.of(2024, 2, 29), latest("{\"date-parts\":[[2024, 2]]}"));
    assertEquals(LocalDate.of(2023, 2, 28), latest("{\"date-parts\":[[2023, 2]]}"));
    assertEquals(LocalDate.of(2026, 7, 4), latest("{\"date-parts\":[[2026, 7, 4]]}"));
    assertNull(latest("{\"date-parts\":[[null]]}"));
    assertNull(latest("{\"date-parts\":[[2026, 13]]}"));
    assertNull(CrossrefWorks.latestPublished(FinderJson.mapper().readTree("{}")));
  }

  @Test
  void titleLosesMarkupAndEntities() {
    JsonNode n = FinderJson.mapper().readTree("{\"DOI\":\"10.1/T\",\"title\":[\"Identification of geraniol from\\n"
        + "                    <i>Fraxinus mandschurica</i>\\n                    (Mulsant &amp; Rey)\"]}");
    assertEquals("Identification of geraniol from Fraxinus mandschurica (Mulsant & Rey)", CrossrefWorks.parse(n).title());
  }

  @Test
  void originalTitle() {
    JsonNode n = FinderJson.mapper().readTree("{\"DOI\":\"10.1/x\",\"title\":[\"Two new genera of cockroaches\"],"
        + "\"original-title\":[\"中国西南地区蜚蠊科两新属\"]}");
    assertEquals(List.of(new org.catalogueoflife.garrulus.indexer.layer.TextIn("TITLE", null, "ORIGINAL",
        "中国西南地区蜚蠊科两新属", org.catalogueoflife.garrulus.store.work.Layer.CROSSREF)), CrossrefWorks.texts(n));
    assertEquals("Two new genera of cockroaches", CrossrefWorks.parse(n).title());
    // equal to the title or absent: nothing
    assertTrue(CrossrefWorks.texts(FinderJson.mapper().readTree(
        "{\"title\":[\"Same\"],\"original-title\":[\"Same\"]}")).isEmpty());
    assertTrue(CrossrefWorks.texts(FinderJson.mapper().readTree("{\"title\":[\"T\"],\"original-title\":[]}")).isEmpty());
    assertTrue(CrossrefClient.SELECT.contains("original-title"));
  }

  @Test
  void everyLicenceUrlIsKeptInOrder() {
    JsonNode n = FinderJson.mapper().readTree("{\"DOI\":\"10.1/X\",\"title\":[\"T\"],\"license\":["
        + "{\"URL\":\"https://www.elsevier.com/tdm/userlicense/1.0/\"},"
        + "{\"URL\":\"http://creativecommons.org/licenses/by-nc/4.0/\"}]}");
    WorkRecord w = CrossrefWorks.parse(n);
    assertEquals(java.util.List.of("https://www.elsevier.com/tdm/userlicense/1.0/",
        "http://creativecommons.org/licenses/by-nc/4.0/"), w.licenceValues());
    assertEquals("cc-by-nc", w.license());
  }

  @Test
  void unmappedLicenceUrlsAreNotedOnlyWhenNoneMaps() {
    org.catalogueoflife.garrulus.indexer.licence.LicenceMisses.reset();
    JsonNode closed = FinderJson.mapper().readTree("[{\"URL\":\"https://www.elsevier.com/tdm/userlicense/1.0/\"},"
        + "{\"URL\":\"https://www.elsevier.com/legal/tdmrep-license\"}]");
    JsonNode open = FinderJson.mapper().readTree("[{\"URL\":\"https://www.elsevier.com/tdm/userlicense/1.0/\"},"
        + "{\"URL\":\"http://creativecommons.org/licenses/by/4.0/\"}]");
    assertEquals("cc-by", CrossrefWorks.licenseNoted(open, "10.1/open"));
    assertNull(CrossrefWorks.licenseNoted(closed, "10.1/closed"));
    var noted = org.catalogueoflife.garrulus.indexer.licence.LicenceMissesAccess.drainValues();
    assertEquals(java.util.Set.of("CROSSREF https://www.elsevier.com/tdm/userlicense/1.0/ 10.1/closed",
        "CROSSREF https://www.elsevier.com/legal/tdmrep-license 10.1/closed"), noted);
  }

  @Test
  void depositedCcUrlsWithoutHyphensOrWithADoubledPrefixMap() {
    JsonNode bync = FinderJson.mapper().readTree("[{\"URL\":\"http://creativecommons.org/licenses/bync/4.0/\"}]");
    JsonNode doubled = FinderJson.mapper().readTree(
        "[{\"URL\":\"http://creativecommons.org/licenses/cc-by-nc/4.0/\"}]");
    JsonNode cc0 = FinderJson.mapper().readTree(
        "[{\"URL\":\"https://creativecommons.org/share-your-work/public-domain/cc0/\"}]");
    JsonNode bare = FinderJson.mapper().readTree("[{\"URL\":\"https://creativecommons.org/licenses/\"}]");
    assertEquals("cc-by-nc", CrossrefWorks.license(bync));
    assertEquals("cc-by-nc", CrossrefWorks.license(doubled));
    assertEquals("cc0", CrossrefWorks.license(cc0));
    assertNull(CrossrefWorks.license(bare));
    assertEquals("ogl", CrossrefWorks.license(FinderJson.mapper().readTree(
        "[{\"URL\":\"http://www.nationalarchives.gov.uk/doc/open-government-licence/version/2/\"}]")));
  }

  @Test
  void crossrefPdfLinksAreCandidates() {
    JsonNode n = FinderJson.mapper().readTree("""
        {"DOI":"10.1/X","title":["T"],"published":{"date-parts":[[2020]]},
         "license":[{"URL":"http://creativecommons.org/licenses/by/4.0/"}],
         "link":[{"URL":"https://pub.example/tm.pdf","content-type":"application/pdf","intended-application":"text-mining"},
                 {"URL":"https://pub.example/sc.pdf","content-type":"application/pdf","intended-application":"similarity-checking"},
                 {"URL":"https://pub.example/a.pdf","content-type":"application/pdf","intended-application":"syndication"},
                 {"URL":"https://pub.example/tm.xml","content-type":"text/xml","intended-application":"text-mining"},
                 {"URL":"https://pub.example/u.pdf","content-type":"unspecified","intended-application":"similarity-checking"},
                 {"content-type":"application/pdf"}]}""");
    WorkRecord w = CrossrefWorks.parse(n);
    assertEquals(List.of(
        new PdfCandidate("https://pub.example/tm.pdf", "CROSSREF", "cc-by", false),
        new PdfCandidate("https://pub.example/sc.pdf", "CROSSREF", "cc-by", false),
        new PdfCandidate("https://pub.example/a.pdf", "CROSSREF", "cc-by", false)),
        w.pdfCandidates());
  }

  @Test
  void itemWithoutLinksGivesNoCandidatesAndSelectAsksForLinks() {
    assertTrue(CrossrefWorks.parse(FinderJson.mapper().readTree(
        "{\"DOI\":\"10.1/X\",\"title\":[\"T\"],\"license\":[]}")).pdfCandidates().isEmpty());
    assertTrue(CrossrefClient.SELECT.contains(",link"), CrossrefClient.SELECT);
  }
}

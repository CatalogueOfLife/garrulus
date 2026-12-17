package org.catalogueoflife.garrulus.indexer.layer.zenodo;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import org.catalogueoflife.garrulus.finder.api.FinderJson;
import org.catalogueoflife.garrulus.indexer.layer.HarvestedWork;
import org.catalogueoflife.garrulus.store.content.PdfCandidate;
import org.catalogueoflife.garrulus.store.ident.Identifier;
import org.catalogueoflife.garrulus.store.work.Layer;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;

class ZenodoRecordsTest {

  static String fixture(String name) throws IOException {
    try (var in = ZenodoRecordsTest.class.getResourceAsStream("/zenodo/" + name)) {
      return new String(in.readAllBytes(), StandardCharsets.UTF_8);
    }
  }

  static JsonNode record(String file, int i) throws IOException {
    return FinderJson.mapper().readTree(fixture(file)).path("hits").path("hits").get(i);
  }

  @Test
  void zoonovaRecordMapped() throws IOException {
    HarvestedWork hw = ZenodoRecords.toHarvested(record("rdm-z2-zoonova.json", 0), 7L);

    assertThat(hw.layer()).isEqualTo(Layer.ZENODO);
    assertThat(hw.ids()).containsExactly(new Identifier("DOI", "10.5281/zenodo.23604359"),
        new Identifier("ZENODO", "23604359"));
    var w = hw.work();
    assertThat(w.doi()).isEqualTo("10.5281/zenodo.23604359");
    assertThat(w.sourceId()).isEqualTo(7L);
    assertThat(w.title()).startsWith("First interception in the United Kingdom of the short-palped cranefly");
    assertThat(w.publicationDate()).isEqualTo(LocalDate.of(2026, 10, 24));
    assertThat(w.year()).isEqualTo((short) 2026);
    assertThat(w.volume()).isNull();
    assertThat(w.issue()).isEqualTo("55");
    assertThat(w.pages()).isEqualTo("1-5");
    assertThat(w.type()).isEqualTo("article");
    assertThat(w.license()).isEqualTo("cc-by");
    assertThat(w.abstractJatsSource()).isEqualTo("ZENODO");
    assertThat(w.abstractJats()).contains("<jats:italic>Rhipidia (Rhipidia) domestica</jats:italic> Osten Sacken");
    assertThat(w.abstractText()).isNull();
    JsonNode authors = FinderJson.mapper().readTree(w.authors());
    assertThat(authors).hasSize(3);
    assertThat(authors.get(0).path("name").asString()).isEqualTo("R.J. Deady");
    assertThat(authors.get(0).path("orcid").asString()).isEqualTo("0000-0002-3072-3838");
    assertThat(hw.declaredLanguage()).isNull();
  }

  @Test
  void externalDoiPreferred() throws IOException {
    HarvestedWork hw = ZenodoRecords.toHarvested(record("rdm-z5-faunitaxys-articles.json", 0), 7L);

    assertThat(hw.work().doi()).isEqualTo("10.57800/faunitaxys-10(60)");
    assertThat(hw.ids()).containsExactly(new Identifier("DOI", "10.57800/faunitaxys-10(60)"),
        new Identifier("ZENODO", "18864008"));
    assertThat(hw.work().volume()).isEqualTo("10");
    assertThat(hw.work().issue()).isEqualTo("60");
    assertThat(hw.work().pages()).isEqualTo("1-8");
    assertThat(hw.work().license()).isEqualTo("cc-by-nc-nd");
    assertThat(hw.licenceValues()).isNotEmpty();
    assertThat(org.catalogueoflife.garrulus.indexer.content.LicencePolicy.layerLicence(
        org.catalogueoflife.garrulus.store.work.Layer.ZENODO, hw.licenceValues())).isEqualTo("cc-by-nc-nd");
    assertThat(hw.work().publicationDate()).isEqualTo(LocalDate.of(2022, 12, 31));
  }

  @Test
  void aRelatedIdenticalDoiBeatsZenodosOwn() throws IOException {
    ObjectNode r = (ObjectNode) record("rdm-z2-zoonova.json", 0).deepCopy();
    ((ObjectNode) r.path("metadata")).set("related_identifiers", FinderJson.mapper().readTree("""
        [{"identifier":"10.5281/zenodo.23604358","scheme":"doi","relation_type":{"id":"isversionof"}},
         {"identifier":"10.1234/ZooNova.55.1","scheme":"doi","relation_type":{"id":"isidenticalto"}}]"""));

    HarvestedWork hw = ZenodoRecords.toHarvested(r, 7L);

    assertThat(hw.work().doi()).isEqualTo("10.1234/zoonova.55.1");
    assertThat(hw.ids()).extracting(Identifier::scheme).containsExactly("DOI", "ZENODO");
  }

  @Test
  void plaziCitationLineIsNoAbstract() throws IOException {
    HarvestedWork hw = ZenodoRecords.toHarvested(record("rdm-z5-faunitaxys-articles.json", 1), 7L);

    assertThat(record("rdm-z5-faunitaxys-articles.json", 1).path("metadata").path("description").asString())
        .contains("Faunitaxys (New York, N.Y.) 10 (49): 1-4, DOI: 10.57800/faunitaxys-10(49)");
    assertThat(hw.work().abstractJats()).isNull();
    assertThat(hw.work().abstractJatsSource()).isNull();
    assertThat(hw.work().title()).startsWith("Euthycaelus janae");
    HarvestedWork first = ZenodoRecords.toHarvested(record("rdm-z5-faunitaxys-articles.json", 0), 7L);
    assertThat(first.work().abstractJats()).isNull();
  }

  @Test
  void aRealAbstractThatMentionsADoiStaysAnAbstract() throws IOException {
    ObjectNode r = (ObjectNode) record("rdm-z2-zoonova.json", 0).deepCopy();
    ((ObjectNode) r.path("metadata")).put("description", "<p>" + "We describe a new species of cranefly from the "
        + "horticultural trade and discuss how plant movements spread craneflies across Europe. ".repeat(6)
        + "Data: DOI: 10.5281/zenodo.1234567</p>");
    assertThat(ZenodoRecords.toHarvested(r, 7L).work().abstractJats()).contains("We describe a new species");
  }

  @Test
  void yearOnlyDate() throws IOException {
    ObjectNode r = (ObjectNode) record("rdm-z2-zoonova.json", 0).deepCopy();
    ((ObjectNode) r.path("metadata")).put("publication_date", "2019");
    var w = ZenodoRecords.toHarvested(r, 7L).work();
    assertThat(w.publicationDate()).isNull();
    assertThat(w.year()).isEqualTo((short) 2019);

    ((ObjectNode) r.path("metadata")).put("publication_date", "2019-05");
    w = ZenodoRecords.toHarvested(r, 7L).work();
    assertThat(w.publicationDate()).isNull();
    assertThat(w.year()).isEqualTo((short) 2019);
  }

  @Test
  void declaredLanguageFromThreeLetterCode() throws IOException {
    ObjectNode r = (ObjectNode) record("rdm-z2-zoonova.json", 0).deepCopy();
    ((ObjectNode) r.path("metadata")).set("languages", FinderJson.mapper().readTree("[{\"id\":\"fra\"}]"));
    HarvestedWork hw = ZenodoRecords.toHarvested(r, 7L);
    assertThat(hw.declaredLanguage()).isEqualTo("fra");
    assertThat(hw.work().language()).isEqualTo("fr");
  }

  @Test
  void noTitleOrNoArticleIsNothing() throws IOException {
    ObjectNode r = (ObjectNode) record("rdm-z2-zoonova.json", 0).deepCopy();
    ((ObjectNode) r.path("metadata")).put("title", "  ");
    assertThat(ZenodoRecords.toHarvested(r, 7L)).isNull();

    ObjectNode treatment = (ObjectNode) record("rdm-z2-zoonova.json", 0).deepCopy();
    ((ObjectNode) ((ObjectNode) treatment.path("metadata")).path("resource_type")).put("id",
        "publication-taxonomictreatment");
    assertThat(ZenodoRecords.toHarvested(treatment, 7L)).isNull();
  }

  @Test
  void anUnmappedLicenceStaysNull() throws IOException {
    ObjectNode r = (ObjectNode) record("rdm-z2-zoonova.json", 0).deepCopy();
    ((ObjectNode) r.path("metadata")).set("rights", FinderJson.mapper().readTree(
        "[{\"id\":\"other-closed\",\"props\":{\"url\":\"https://example.org/terms\"}}]"));
    assertThat(ZenodoRecords.toHarvested(r, 7L).work().license()).isNull();
  }

  @Test
  void aShortAbstractThatCitesADoiButNotTheTitleIsKept() throws IOException {
    ObjectNode r = (ObjectNode) record("rdm-z2-zoonova.json", 0).deepCopy();
    ((ObjectNode) r.path("metadata")).put("description", "<p>The cranefly was intercepted on imported rosemary "
        + "and identified from adult males; the specimens are deposited in the museum (DOI: 10.5281/zenodo.99999).</p>");
    assertThat(ZenodoRecords.toHarvested(r, 7L).work().abstractJats()).contains("intercepted on imported rosemary");
  }

  @Test
  void zenodoPdfFileIsACandidate() throws IOException {
    ObjectNode r = (ObjectNode) record("rdm-z2-zoonova.json", 0).deepCopy();
    ObjectNode entries = r.putObject("files").putObject("entries");
    entries.putObject("paper.pdf").put("key", "paper.pdf").put("mimetype", "application/pdf").putObject("links")
        .put("content", "https://zenodo.org/api/records/23604359/files/paper.pdf/content");
    entries.putObject("supp.zip").put("key", "supp.zip").put("mimetype", "application/zip");
    // no content link: built from the record's page; the mime type is missing, the name says PDF
    entries.putObject("Second Paper.PDF").put("key", "Second Paper.PDF");

    HarvestedWork hw = ZenodoRecords.toHarvested(r, 7L);
    assertThat(hw.pdfCandidates()).containsExactly(
        new PdfCandidate("https://zenodo.org/api/records/23604359/files/paper.pdf/content", "ZENODO", "cc-by", true),
        new PdfCandidate("https://zenodo.org/records/23604359/files/Second%20Paper.PDF?download=1", "ZENODO", "cc-by",
            true));
  }

  @Test
  void zenodoRecordWithoutFilesHasNoCandidates() throws IOException {
    assertThat(ZenodoRecords.toHarvested(record("rdm-z2-zoonova.json", 0), 7L).pdfCandidates()).isEmpty();
  }

  private static JsonNode withJournal(String title) throws IOException {
    ObjectNode r = (ObjectNode) record("rdm-z2-zoonova.json", 0).deepCopy();
    ObjectNode cf = (ObjectNode) r.path("custom_fields");
    if (title == null) cf.remove("journal:journal");
    else ((ObjectNode) cf.path("journal:journal")).put("title", title);
    return r;
  }

  @Test
  void ofJournalKeepsTheRoutesOwnJournalOnly() throws IOException {
    String key = org.catalogueoflife.garrulus.store.source.JournalTitleKey.of("Journal of Biodiversity and Conservation");
    assertThat(ZenodoRecords.ofJournal(withJournal("Journal of Biodiversity and Conservation"), key)).isTrue();
    assertThat(ZenodoRecords.ofJournal(withJournal("JOURNAL OF BIODIVERSITY & CONSERVATION"), key)).isTrue();
    assertThat(ZenodoRecords.ofJournal(withJournal("International Journal of Biodiversity and Conservation"), key))
        .isFalse();
    assertThat(ZenodoRecords.ofJournal(withJournal(null), key)).isFalse();
    assertThat(ZenodoRecords.ofJournal(withJournal("Journal of Biodiversity and Conservation"), null)).isFalse();

    String bytom = org.catalogueoflife.garrulus.store.source.JournalTitleKey.of(
        "Annals of the Upper Silesian Museum in Bytom");
    assertThat(ZenodoRecords.ofJournal(withJournal("ANNALS OF THE UPPER SILESIAN MUSEUM IN BYTOM, ENTOMOLOGY"), bytom))
        .isTrue();
    assertThat(ZenodoRecords.ofJournal(withJournal("Annals of the Upper Silesian Museum in Bytom Botany Review"),
        bytom)).isFalse(); // a longer title without a citation separator is another journal
  }
}

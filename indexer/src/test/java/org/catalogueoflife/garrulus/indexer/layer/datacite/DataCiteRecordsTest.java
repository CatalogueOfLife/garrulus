package org.catalogueoflife.garrulus.indexer.layer.datacite;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.List;
import java.util.Set;
import org.catalogueoflife.garrulus.finder.api.FinderJson;
import org.catalogueoflife.garrulus.indexer.layer.HarvestedWork;
import org.catalogueoflife.garrulus.indexer.layer.TextIn;
import org.catalogueoflife.garrulus.store.content.PdfCandidate;
import org.catalogueoflife.garrulus.store.ident.Identifier;
import org.catalogueoflife.garrulus.store.work.Layer;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;

class DataCiteRecordsTest {

  static final Set<String> TYPES = DataCiteRecords.DEFAULT_TYPES;

  static String fixture(String name) throws IOException {
    try (var in = DataCiteRecordsTest.class.getResourceAsStream("/datacite/" + name)) {
      return new String(in.readAllBytes(), StandardCharsets.UTF_8);
    }
  }

  static JsonNode record(String file, int i) throws IOException {
    return FinderJson.mapper().readTree(fixture(file)).path("data").get(i);
  }

  @Test
  void faunitaxysTextRecordWithAbstract() throws IOException {
    HarvestedWork hw = DataCiteRecords.toHarvested(record("dc-faunitaxys.json", 0), 7L, TYPES, null);

    assertThat(hw.layer()).isEqualTo(Layer.DATACITE);
    assertThat(hw.ids()).containsExactly(new Identifier("DOI", "10.57800/faunitaxys-10(18)"));
    var w = hw.work();
    assertThat(w.doi()).isEqualTo("10.57800/faunitaxys-10(18)");
    assertThat(w.sourceId()).isEqualTo(7L);
    // entities decoded; the first title without a titleType is the work's title
    assertThat(w.title()).isEqualTo("A new species of Elytrimitatrix (Grossifemora) Santos-Silva & Hovore "
        + "(Coleoptera, Disteniidae, Disteniinae)");
    assertThat(hw.titleLang()).isEqualTo("en");
    assertThat(w.publicationDate()).isNull(); // Issued is the year only
    assertThat(w.year()).isEqualTo((short) 2022);
    assertThat(w.type()).isEqualTo("article");
    assertThat(w.license()).isEqualTo("cc-by-nc-nd");
    assertThat(w.abstractJatsSource()).isEqualTo("DATACITE");
    assertThat(w.abstractJats()).contains("Elytrimitatrix (Grossifemora) maculata sp. nov. is described from Mexico");
    assertThat(w.abstractText()).isNull();
    assertThat(hw.abstractLang()).isEqualTo("en");
    assertThat(hw.declaredLanguage()).isEqualTo("en");
    assertThat(w.language()).isEqualTo("en");
    JsonNode authors = FinderJson.mapper().readTree(w.authors());
    assertThat(authors).hasSize(2);
    assertThat(authors.get(0).path("name").asString()).isEqualTo("Juan Pablo Botero");
    assertThat(authors.get(0).path("orcid").asString()).isEqualTo("0000-0002-5547-7987");
    // the French title and abstract are parallel versions
    assertThat(hw.texts()).containsExactlyInAnyOrder(
        new TextIn("TITLE", "fr", "PARALLEL", "Une nouvelle espèce du genre Elytrimitatrix (Grossifemora) "
            + "Santos-Silva & Hovore (Coleoptera, Disteniidae, Disteniinae)."),
        new TextIn("ABSTRACT", "fr", "PARALLEL", "Elytrimitatrix (Grossifemora) maculata sp. nov. est décrite du "
            + "Mexique (Chiapas). Elle est comparée aux espèces les plus proches et une clé de détermination est "
            + "proposée."));
  }

  @Test
  void journalArticleWithYearOnly() throws IOException {
    HarvestedWork hw = DataCiteRecords.toHarvested(record("dc-bullshf.json", 0), 7L, TYPES, null);

    var w = hw.work();
    assertThat(w.doi()).isEqualTo("10.48716/bullshf.189-15");
    assertThat(w.title()).startsWith("Découverte d’une nouvelle station d’Hémidactyle verruqueux");
    assertThat(w.publicationDate()).isNull();
    assertThat(w.year()).isEqualTo((short) 2026);
    assertThat(w.abstractJats()).isNull();
    assertThat(w.abstractJatsSource()).isNull();
    assertThat(w.license()).isNull();
    assertThat(w.language()).isEqualTo("fr");
    assertThat(hw.titleLang()).isEqualTo("fr");
    assertThat(hw.abstractLang()).isNull();
    assertThat(hw.texts()).isEmpty();
    assertThat(FinderJson.mapper().readTree(w.authors())).hasSize(2);
  }

  @Test
  void fullIssuedDateAndContainerFields() throws IOException {
    ObjectNode r = (ObjectNode) record("dc-bullshf.json", 0).deepCopy();
    ObjectNode a = (ObjectNode) r.path("attributes");
    a.putArray("dates").addObject().put("date", "2026-11-27").put("dateType", "Issued");
    ObjectNode c = a.putObject("container");
    c.put("volume", "189").put("issue", "2").put("firstPage", "15").put("lastPage", "21");

    var w = DataCiteRecords.toHarvested(r, 7L, TYPES, null).work();
    assertThat(w.publicationDate()).isEqualTo(LocalDate.of(2026, 11, 27));
    assertThat(w.year()).isEqualTo((short) 2026);
    assertThat(w.volume()).isEqualTo("189");
    assertThat(w.issue()).isEqualTo("2");
    assertThat(w.pages()).isEqualTo("15-21");
  }

  @Test
  void licenceFromTheIdentifierWhenTheUriIsNone() throws IOException {
    ObjectNode r = (ObjectNode) record("dc-bullshf.json", 0).deepCopy();
    r.path("attributes").withArray("rightsList").addObject().put("rightsIdentifier", "cc0-1.0");
    HarvestedWork hw = DataCiteRecords.toHarvested(r, 7L, TYPES, null);
    assertThat(hw.work().license()).isEqualTo("cc0");
    assertThat(hw.licenceValues()).contains("cc0-1.0");
  }

  @Test
  void dataCiteContentUrlIsACandidate() throws IOException {
    ObjectNode r = (ObjectNode) record("dc-bullshf.json", 0).deepCopy();
    ObjectNode a = (ObjectNode) r.path("attributes");
    a.put("contentUrl", "https://files.example.org/bullshf/189-15.pdf?download=1");
    a.putArray("rightsList").addObject().put("rightsUri", "https://creativecommons.org/licenses/by/4.0/legalcode");
    assertThat(DataCiteRecords.toHarvested(r, 7L, TYPES, null).pdfCandidates()).containsExactly(
        new PdfCandidate("https://files.example.org/bullshf/189-15.pdf?download=1", "DATACITE", "cc-by", true));

    // a list of content URLs; one with another name is a PDF when the record's formats say so
    a.putArray("contentUrl").add("https://files.example.org/x/download/77");
    a.putArray("formats").add("application/pdf");
    assertThat(DataCiteRecords.toHarvested(r, 7L, TYPES, null).pdfCandidates()).extracting(PdfCandidate::url)
        .containsExactly("https://files.example.org/x/download/77");

    // no PDF hint at all: no candidate
    a.putArray("formats").add("application/zip");
    a.put("contentUrl", "https://files.example.org/x/data.zip");
    assertThat(DataCiteRecords.toHarvested(r, 7L, TYPES, null).pdfCandidates()).isEmpty();
    assertThat(DataCiteRecords.toHarvested(record("dc-bullshf.json", 0), 7L, TYPES, null).pdfCandidates()).isEmpty();
  }

  @Test
  void translatedTitleIsParallel() throws IOException {
    ObjectNode r = (ObjectNode) record("dc-bullshf.json", 0).deepCopy();
    ObjectNode t = r.path("attributes").withArray("titles").addObject();
    t.put("title", "Discovery of a new locality of the Turkish gecko").put("titleType", "TranslatedTitle")
        .put("lang", "en");
    HarvestedWork hw = DataCiteRecords.toHarvested(r, 7L, TYPES, null);
    assertThat(hw.work().title()).startsWith("Découverte");
    assertThat(hw.texts()).containsExactly(new TextIn("TITLE", "en", "PARALLEL",
        "Discovery of a new locality of the Turkish gecko"));
  }

  @Test
  void typeFilterSkipsDatasets() throws IOException {
    ObjectNode r = (ObjectNode) record("dc-bullshf.json", 0).deepCopy();
    ((ObjectNode) r.path("attributes").path("types")).put("resourceTypeGeneral", "Dataset");
    assertThat(DataCiteRecords.toHarvested(r, 7L, TYPES, null)).isNull();
    // a route may list the type it wants
    assertThat(DataCiteRecords.toHarvested(r, 7L, Set.of("dataset"), null)).isNotNull();
  }

  @Test
  void urlHostKeepsOnlyThatJournal() throws IOException {
    JsonNode klapalekiana = record("dc-klapalekiana.json", 0);
    assertThat(DataCiteRecords.toHarvested(klapalekiana, 7L, TYPES, "klapalekiana.cz")).isNotNull();
    assertThat(DataCiteRecords.toHarvested(klapalekiana, 7L, TYPES, "www.klapalekiana.cz")).isNull();
    assertThat(DataCiteRecords.toHarvested(klapalekiana, 7L, TYPES, "other-journal.cz")).isNull();
    ObjectNode sub = (ObjectNode) klapalekiana.deepCopy();
    ((ObjectNode) sub.path("attributes")).put("url", "https://WWW.Klapalekiana.CZ/cz/x.html");
    assertThat(DataCiteRecords.toHarvested(sub, 7L, TYPES, "klapalekiana.cz")).isNotNull();
    ObjectNode lookalike = (ObjectNode) klapalekiana.deepCopy();
    ((ObjectNode) lookalike.path("attributes")).put("url", "https://notklapalekiana.cz/x.html");
    assertThat(DataCiteRecords.toHarvested(lookalike, 7L, TYPES, "klapalekiana.cz")).isNull();
    ObjectNode noUrl = (ObjectNode) klapalekiana.deepCopy();
    ((ObjectNode) noUrl.path("attributes")).putNull("url");
    assertThat(DataCiteRecords.toHarvested(noUrl, 7L, TYPES, "klapalekiana.cz")).isNull();
    assertThat(DataCiteRecords.toHarvested(noUrl, 7L, TYPES, null)).isNotNull(); // no urlHost, no check
  }

  @Test
  void untypedParallelTitleOfAnotherLanguage() throws IOException {
    HarvestedWork hw = DataCiteRecords.toHarvested(record("dc-klapalekiana.json", 1), 7L, TYPES, null);
    assertThat(hw.work().title()).startsWith("Komentovaný seznam nálezů");
    assertThat(hw.titleLang()).isEqualTo("cs");
    assertThat(hw.texts()).extracting(TextIn::lang, TextIn::kind).containsExactly(
        org.assertj.core.groups.Tuple.tuple("en", "PARALLEL"));
  }

  @Test
  void aRecordWithoutTitleOrDoiIsSkipped() throws IOException {
    ObjectNode noTitle = (ObjectNode) record("dc-bullshf.json", 0).deepCopy();
    ((ObjectNode) noTitle.path("attributes")).putArray("titles");
    assertThat(DataCiteRecords.toHarvested(noTitle, 7L, TYPES, null)).isNull();
    ObjectNode noDoi = (ObjectNode) record("dc-bullshf.json", 0).deepCopy();
    ((ObjectNode) noDoi.path("attributes")).remove("doi");
    assertThat(DataCiteRecords.toHarvested(noDoi, 7L, TYPES, null)).isNull();
  }

  @Test
  void routeTypesAreReadFromTheConfig() {
    assertThat(DataCiteRecords.types(FinderJson.mapper().readTree("{\"prefix\":\"10.1\"}")))
        .isEqualTo(Set.of("journalarticle", "text"));
    assertThat(DataCiteRecords.types(FinderJson.mapper().readTree("{\"types\":[\"Preprint\",\"Text\"]}")))
        .isEqualTo(Set.of("preprint", "text"));
    assertThat(List.copyOf(DataCiteRecords.DEFAULT_TYPES)).hasSize(2);
  }
}

package org.catalogueoflife.garrulus.indexer.openalex;

import static org.junit.jupiter.api.Assertions.*;

import java.io.IOException;
import java.io.InputStream;
import java.time.LocalDate;
import java.util.List;
import org.catalogueoflife.garrulus.finder.api.FinderJson;
import org.catalogueoflife.garrulus.store.content.PdfCandidate;
import org.catalogueoflife.garrulus.store.work.Work;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

class OpenAlexWorksTest {

  static JsonNode fixture(String name) throws IOException {
    try (InputStream in = OpenAlexWorksTest.class.getResourceAsStream("/openalex/" + name)) {
      return FinderJson.mapper().readTree(in);
    }
  }

  @Test
  void parsesZookeysWork() throws IOException {
    WorkRecord w = OpenAlexWorks.parse(fixture("work-W7221721627.json"));
    assertEquals("W7221721627", w.openalexId());
    assertEquals("10.3897/zookeys.1294.203117", w.doi());
    assertTrue(w.title().startsWith("Integrative taxonomy reveals a new species"));
    assertEquals(LocalDate.of(2026, 10, 13), w.publicationDate());
    assertEquals((short) 2026, w.year());
    assertEquals("1294", w.volume());
    assertNull(w.issue());
    assertEquals("333-353", w.pages());
    assertEquals("article", w.type());
    assertEquals("en", w.language());
    assertEquals("gold", w.oaStatus());
    assertEquals("cc-by", w.license());
    assertEquals("https://zookeys.pensoft.net/article/203117/download/pdf/", w.bestOaUrl());
    assertEquals("PMC13684320", w.pmcid());
    assertTrue(w.openalexHasTei());
    assertEquals("S199213172", w.sourceOpenalexId());
    assertTrue(w.abstractText().startsWith("A new species of the arcid"), w.abstractText());
    assertNull(w.abstractJats());

    JsonNode authors = FinderJson.mapper().readTree(w.authors());
    assertEquals(4, authors.size());
    assertEquals("Manal Al-Kandari", authors.get(0).get("name").asString());
    assertEquals("0000-0003-0073-7929", authors.get(0).get("orcid").asString());
    assertNull(authors.get(3).get("orcid"), "absent orcid is omitted");
  }

  @Test
  void toWorkFillsOriginAndAbstractSource() throws IOException {
    Work w = OpenAlexWorks.parse(fixture("work-W7221721627.json")).toWork(7L, "LIVE");
    assertEquals(7L, w.sourceId());
    assertEquals("LIVE", w.origin());
    assertEquals("OPENALEX_INVERTED", w.abstractSource());
    assertEquals("W7221721627", w.openalexId());
    assertEquals("PMC13684320", w.pmcid());
    assertTrue(w.openalexHasTei());
    assertNull(w.state());
  }

  @Test
  void licenceOfAnotherVersionDoesNotCount() {
    // a closed Zootaxa article whose best OA location is its Plazi treatment on Zenodo (W7202147510)
    JsonNode n = FinderJson.mapper().readTree("""
        {"id":"https://openalex.org/W7202147510","doi":"https://doi.org/10.11646/zootaxa.5866.2.14",
         "best_oa_location":{"license":"public-domain","version":"submittedVersion","is_oa":true},
         "primary_location":{"license":null,"version":"publishedVersion","is_oa":false}}""");
    assertNull(OpenAlexWorks.parse(n).license());
    assertEquals(java.util.List.of(), OpenAlexWorks.parse(n).licenceValues());
    JsonNode published = FinderJson.mapper().readTree("""
        {"id":"https://openalex.org/W2","best_oa_location":{"license":"cc-by","version":"publishedVersion"},
         "primary_location":{"license":null}}""");
    assertEquals("cc-by", OpenAlexWorks.parse(published).license());
    assertEquals(java.util.List.of("cc-by"), OpenAlexWorks.parse(published).licenceValues());
  }

  @Test
  void licenceFallsBackToPrimaryLocationAndNormalises() {
    JsonNode n = FinderJson.mapper().readTree("""
        {"id":"https://openalex.org/W1","doi":"HTTPS://DOI.ORG/10.1/ABC",
         "best_oa_location":null,"primary_location":{"license":"CC-BY-SA"},
         "ids":{"pmcid":"https://www.ncbi.nlm.nih.gov/pmc/articles/PMC123/"},
         "has_content":{"grobid_xml":false}}""");
    WorkRecord w = OpenAlexWorks.parse(n);
    assertEquals("10.1/abc", w.doi());
    assertEquals("cc-by-sa", w.license());
    assertEquals("PMC123", w.pmcid());
    assertFalse(w.openalexHasTei());
    assertNull(w.abstractText());
    assertNull(w.sourceOpenalexId());
  }

  @Test
  void titleLosesMarkupAndEntities() {
    JsonNode n = FinderJson.mapper().readTree(
        "{\"id\":\"https://openalex.org/W1\",\"title\":\"Fruit set of plum (\\n <i>Prunus salicina</i>\\n ) in Mulsant &amp; Rey\"}");
    assertEquals("Fruit set of plum (Prunus salicina) in Mulsant & Rey", OpenAlexWorks.parse(n).title());
  }

  @Test
  void everyLocationPdfIsACandidate() {
    JsonNode n = FinderJson.mapper().readTree("""
        {"id":"https://openalex.org/W1","doi":"https://doi.org/10.1/abc",
         "locations":[
           {"pdf_url":"https://pub.example/a.pdf","license":"cc-by","source":{"type":"journal"}},
           {"pdf_url":"HTTPS://Repo.Example/files/a.pdf#page=2","license":"CC-BY-NC","source":{"type":"repository"}},
           {"pdf_url":"https://pub.example/a.pdf","license":null,"source":{"type":"journal"}},
           {"pdf_url":"ftp://repo.example/a.pdf","license":null,"source":{"type":"repository"}},
           {"pdf_url":null,"landing_page_url":"https://pub.example/a","source":{"type":"journal"}}]}""");
    WorkRecord w = OpenAlexWorks.parse(n);
    assertEquals(List.of(
        new PdfCandidate("https://pub.example/a.pdf", "OPENALEX", "cc-by", false),
        new PdfCandidate("HTTPS://Repo.Example/files/a.pdf#page=2", "OPENALEX", "cc-by-nc", true),
        new PdfCandidate("https://pub.example/a.pdf", "OPENALEX", null, false),
        new PdfCandidate("ftp://repo.example/a.pdf", "OPENALEX", null, true)), w.pdfCandidates());
  }

  @Test
  void landingPageOnlyLocationGivesNone() {
    JsonNode n = FinderJson.mapper().readTree("""
        {"id":"https://openalex.org/W1","locations":[{"pdf_url":null,"landing_page_url":"https://pub.example/a",
         "license":"cc-by","source":{"type":"journal"}}]}""");
    assertTrue(OpenAlexWorks.parse(n).pdfCandidates().isEmpty());
    assertTrue(OpenAlexWorks.parse(FinderJson.mapper().readTree("{\"id\":\"https://openalex.org/W1\"}"))
        .pdfCandidates().isEmpty());
  }

  @Test
  void selectAsksForLocations() {
    assertTrue(OpenAlexWorks.SELECT.contains(",locations"), OpenAlexWorks.SELECT);
  }
}

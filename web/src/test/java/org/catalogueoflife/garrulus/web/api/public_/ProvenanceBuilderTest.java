package org.catalogueoflife.garrulus.web.api.public_;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.List;
import org.catalogueoflife.garrulus.store.ident.IdentifierLink;
import org.catalogueoflife.garrulus.store.ident.WorkSightingMapper.Sighting;
import org.catalogueoflife.garrulus.web.api.public_.dto.LayerLine;
import org.catalogueoflife.garrulus.web.api.public_.dto.Provenance;
import org.junit.jupiter.api.Test;

class ProvenanceBuilderTest {

  static final Instant T1 = Instant.parse("2026-03-01T10:00:00Z");
  static final Instant T2 = Instant.parse("2026-03-02T10:00:00Z");
  static final Instant T3 = Instant.parse("2026-03-03T10:00:00Z");

  static IdentifierLink id(String scheme, String value, String url) {
    return new IdentifierLink(scheme, scheme, value, url);
  }

  static LayerLine line(Provenance p, String layer) {
    return p.layers().stream().filter(l -> l.layer().equals(layer)).findFirst().orElseThrow();
  }

  @Test
  void oneLayerOneLine() {
    Provenance p = ProvenanceBuilder.build(List.of(new Sighting("OPENALEX", T1)), "OPENALEX", "OPENALEX_INVERTED", null,
        List.of(id("OPENALEX", "W1", "https://openalex.org/W1")));
    assertThat(p.layers()).hasSize(1);
    LayerLine l = p.layers().get(0);
    assertThat(l.layer()).isEqualTo("OPENALEX");
    assertThat(l.label()).isEqualTo("OpenAlex");
    assertThat(l.firstSeen()).isEqualTo(T1);
    assertThat(l.url()).isEqualTo("https://openalex.org/W1");
    assertThat(l.roles()).containsExactly("metadata", "abstract");
    assertThat(p.abstractSource()).isNull();
    assertThat(p.fulltext()).isNull();
  }

  @Test
  void feedOnlyOneLine() {
    Provenance p = ProvenanceBuilder.build(List.of(new Sighting("FEED", T1)), "FEED", "FEED", null,
        List.of(id("URL", "https://j.example/a", "https://j.example/a")));
    assertThat(p.layers()).hasSize(1);
    assertThat(p.layers().get(0).label()).isEqualTo("Journal feed");
    assertThat(p.layers().get(0).url()).isEqualTo("https://j.example/a");
    assertThat(p.layers().get(0).roles()).containsExactly("metadata", "abstract");
  }

  @Test
  void rolesFromMetaAbstractAndContent() {
    Provenance p = ProvenanceBuilder.build(
        List.of(new Sighting("CROSSREF", T1), new Sighting("OPENALEX", T2), new Sighting("EUROPEPMC", T3)),
        "CROSSREF", "CROSSREF", "EUROPEPMC",
        List.of(id("DOI", "10.1/a", "https://doi.org/10.1/a"), id("OPENALEX", "W1", "https://openalex.org/W1"),
            id("PMCID", "PMC9", "https://pmc.example/PMC9")));
    assertThat(line(p, "CROSSREF").roles()).containsExactly("metadata", "abstract");
    assertThat(line(p, "CROSSREF").url()).isEqualTo("https://api.crossref.org/works/10.1/a");
    assertThat(line(p, "OPENALEX").roles()).isEmpty();
    assertThat(line(p, "EUROPEPMC").roles()).containsExactly("fulltext");
    assertThat(line(p, "EUROPEPMC").label()).isEqualTo("Europe PMC");
    assertThat(line(p, "EUROPEPMC").url()).isEqualTo("https://pmc.example/PMC9");
    assertThat(p.abstractSource()).isNull();
    assertThat(p.fulltext()).isNull();
  }

  @Test
  void europePmcPrefersPmidToPmcid() {
    Provenance p = ProvenanceBuilder.build(List.of(new Sighting("EUROPEPMC", T1)), null, null, null,
        List.of(id("PMCID", "PMC9", "https://pmc.example/PMC9"), id("PMID", "9", "https://pubmed.example/9")));
    assertThat(p.layers().get(0).url()).isEqualTo("https://pubmed.example/9");
  }

  @Test
  void blrLinksToZenodoElsePlazi() {
    var both = ProvenanceBuilder.build(List.of(new Sighting("BLR", T1)), null, null, null,
        List.of(id("PLAZI", "abc", "https://plazi.example/abc"), id("ZENODO", "5", "https://zenodo.org/records/5")));
    assertThat(both.layers().get(0).url()).isEqualTo("https://zenodo.org/records/5");
    var blr = ProvenanceBuilder.build(List.of(new Sighting("BLR", T1)), null, null, null,
        List.of(id("PLAZI", "abc", "https://plazi.example/abc"), id("BLR", "5", "https://zenodo.org/records/5")));
    assertThat(blr.layers().get(0).url()).isEqualTo("https://zenodo.org/records/5");
    var plazi = ProvenanceBuilder.build(List.of(new Sighting("BLR", T1)), null, null, null,
        List.of(id("PLAZI", "abc", "https://plazi.example/abc")));
    assertThat(plazi.layers().get(0).url()).isEqualTo("https://plazi.example/abc");
  }

  @Test
  void topUpAbstractIsTopLevel() {
    List<Sighting> s = List.of(new Sighting("OPENALEX", T1));
    assertThat(ProvenanceBuilder.build(s, "OPENALEX", "SCIELO", null, List.of()).abstractSource()).isEqualTo("SciELO");
    assertThat(ProvenanceBuilder.build(s, "OPENALEX", "SPRINGER", null, List.of()).abstractSource())
        .isEqualTo("Springer Nature");
    assertThat(ProvenanceBuilder.build(s, "OPENALEX", "CINII", null, List.of()).abstractSource())
        .isEqualTo("CiNii Research");
    // Europe PMC's top-up: no EUROPEPMC sighting, so there is no layer line to carry it
    Provenance p = ProvenanceBuilder.build(s, "OPENALEX", "EUROPEPMC", null, List.of());
    assertThat(p.abstractSource()).isEqualTo("Europe PMC");
    assertThat(p.layers()).hasSize(1);
    assertThat(p.layers().get(0).roles()).containsExactly("metadata");
  }

  @Test
  void abstractOfALayerWithoutALineIsNamedAtTopLevel() {
    Provenance p = ProvenanceBuilder.build(List.of(new Sighting("OPENALEX", T1)), "OPENALEX", "CROSSREF_JATS", null,
        List.of());
    assertThat(p.abstractSource()).isEqualTo("Crossref");
  }

  @Test
  void contentRouteNotALayerIsTopLevel() {
    Provenance p = ProvenanceBuilder.build(List.of(new Sighting("OPENALEX", T1)), "OPENALEX", "OPENALEX_INVERTED", "PMC",
        List.of());
    assertThat(p.fulltext()).isEqualTo("PMC");
    assertThat(p.layers().get(0).roles()).containsExactly("metadata", "abstract");
    assertThat(ProvenanceBuilder.build(List.of(), null, null, "PENSOFT", List.of()).fulltext()).isEqualTo("Pensoft");
    assertThat(ProvenanceBuilder.build(List.of(), null, null, "OPENALEX_TEI", List.of()).fulltext())
        .isEqualTo("OpenAlex (TEI)");
    assertThat(ProvenanceBuilder.build(List.of(), null, null, "GROBID_LOCAL", List.of()).fulltext()).isEqualTo("GROBID");
    assertThat(ProvenanceBuilder.build(List.of(), null, null, "OAI_JATS", List.of()).fulltext()).isEqualTo("OAI JATS");
    assertThat(ProvenanceBuilder.build(List.of(), null, null, "INSTITUTIONAL", List.of()).fulltext())
        .isEqualTo("Institutional");
    assertThat(ProvenanceBuilder.build(List.of(), null, null, "PDF", List.of()).fulltext()).isEqualTo("PDF (GROBID)");
  }

  @Test
  void europePmcFulltextWithoutASightingIsTopLevel() {
    Provenance p = ProvenanceBuilder.build(List.of(new Sighting("OPENALEX", T1)), null, null, "EUROPEPMC", List.of());
    assertThat(p.fulltext()).isEqualTo("Europe PMC");
  }

  @Test
  void oaiJatsFulltextGivesTheOaiLineTheRole() {
    Provenance p = ProvenanceBuilder.build(List.of(new Sighting("OAI", T1)), null, null, "OAI_JATS", List.of());
    assertThat(p.layers().get(0).roles()).containsExactly("fulltext");
    assertThat(p.fulltext()).isNull();
    Provenance none = ProvenanceBuilder.build(List.of(new Sighting("OPENALEX", T1)), null, null, "OAI_JATS", List.of());
    assertThat(none.fulltext()).isEqualTo("OAI JATS");
  }

  @Test
  void metaLayerWithoutSightingGivesNoMetadataRole() {
    Provenance p = ProvenanceBuilder.build(List.of(new Sighting("OPENALEX", T1)), "CROSSREF", null, null, List.of());
    assertThat(p.layers().get(0).roles()).isEmpty();
  }

  @Test
  void layerWithoutIdentifierHasNoUrl() {
    Provenance p = ProvenanceBuilder.build(
        List.of(new Sighting("FEED", T1), new Sighting("OAI", T2), new Sighting("CROSSREF", T3)), null, null, null,
        List.of(id("OAI", "oai:x:1", null)));
    assertThat(line(p, "FEED").url()).isNull();
    assertThat(line(p, "OAI").url()).isNull(); // the identifier exists but has no page
    assertThat(line(p, "CROSSREF").url()).isNull();
    assertThat(line(p, "OAI").label()).isEqualTo("OAI-PMH repository");
  }

  @Test
  void noSightingsEmptyLayers() {
    Provenance p = ProvenanceBuilder.build(List.of(), "CROSSREF", "CROSSREF", null, List.of());
    assertThat(p.layers()).isEmpty();
  }

  @Test
  void orderedByFirstSeen() {
    Provenance p = ProvenanceBuilder.build(
        List.of(new Sighting("OPENALEX", T3), new Sighting("OAI", T1), new Sighting("CROSSREF", T1),
            new Sighting("DATACITE", T2)),
        null, null, null, List.of());
    assertThat(p.layers()).extracting(LayerLine::layer).containsExactly("CROSSREF", "OAI", "DATACITE", "OPENALEX");
  }

  @Test
  void everyLayerHasItsLabel() {
    for (var e : java.util.Map.ofEntries(java.util.Map.entry("CROSSREF", "Crossref"),
        java.util.Map.entry("OPENALEX", "OpenAlex"), java.util.Map.entry("EUROPEPMC", "Europe PMC"),
        java.util.Map.entry("DATACITE", "DataCite"), java.util.Map.entry("OAI", "OAI-PMH repository"),
        java.util.Map.entry("JSTAGE", "J-STAGE"), java.util.Map.entry("MAGTECH", "Magtech site"),
        java.util.Map.entry("BLR", "BLR"), java.util.Map.entry("ZENODO", "Zenodo"),
        java.util.Map.entry("FEED", "Journal feed"), java.util.Map.entry("HTML", "Journal website")).entrySet()) {
      Provenance p = ProvenanceBuilder.build(List.of(new Sighting(e.getKey(), T1)), null, null, null, List.of());
      assertThat(p.layers().get(0).label()).as(e.getKey()).isEqualTo(e.getValue());
    }
    // a layer added to the enum needs a label here and in the builder
    assertThat(java.util.Arrays.stream(org.catalogueoflife.garrulus.store.work.Layer.values()).map(Enum::name))
        .containsExactlyInAnyOrder("CROSSREF", "OPENALEX", "EUROPEPMC", "DATACITE", "OAI", "JSTAGE", "MAGTECH", "BLR",
            "ZENODO", "FEED", "HTML");
  }

  @Test
  void htmlLayerLabelledJournalWebsite() {
    Provenance p = ProvenanceBuilder.build(List.of(new Sighting("HTML", T1)), null, null, null,
        List.of(id("URL", "https://journal.example.org/article/1", "https://journal.example.org/article/1")));
    assertThat(line(p, "HTML").label()).isEqualTo("Journal website");
    assertThat(line(p, "HTML").url()).isEqualTo("https://journal.example.org/article/1");
  }

  @Test
  void registryLinesLinkTheRegistrysOwnRecord() {
    Provenance p = ProvenanceBuilder.build(
        List.of(new Sighting("CROSSREF", T1), new Sighting("DATACITE", T2)), null, null, null,
        List.of(id("DOI", "10.5281/zenodo.1<2>", "https://doi.org/10.5281/zenodo.1%3C2%3E")));
    assertThat(line(p, "CROSSREF").url()).isEqualTo("https://api.crossref.org/works/10.5281/zenodo.1%3C2%3E");
    assertThat(line(p, "DATACITE").url()).isEqualTo("https://api.datacite.org/dois/10.5281/zenodo.1%3C2%3E");
    Provenance stored = ProvenanceBuilder.build(List.of(new Sighting("CROSSREF", T1)), null, null, null,
        List.of(id("DOI", "10.1/a", "https://doi.org/10.1/a"),
            id("CROSSREF", "10.1/a", "https://api.crossref.org/works/10.1/a")));
    assertThat(line(stored, "CROSSREF").url()).isEqualTo("https://api.crossref.org/works/10.1/a");
    assertThat(line(ProvenanceBuilder.build(List.of(new Sighting("CROSSREF", T1)), null, null, null, List.of()),
        "CROSSREF").url()).isNull();
  }
}

package org.catalogueoflife.garrulus.web.api.public_;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.catalogueoflife.garrulus.store.ident.IdScheme;
import org.catalogueoflife.garrulus.store.ident.IdentifierLink;
import org.catalogueoflife.garrulus.store.ident.WorkSightingMapper.Sighting;
import org.catalogueoflife.garrulus.web.api.public_.dto.LayerLine;
import org.catalogueoflife.garrulus.web.api.public_.dto.Provenance;
import org.jspecify.annotations.Nullable;

/**
 * A work's provenance from what is stored: the sightings of the harvest layers, the layer that owns the metadata
 * ({@code work.meta_layer}), the source of the abstract the page shows and the route of the full text. A role that
 * no layer line can hold goes to the top-level {@code abstract} or {@code fulltext} label.
 */
final class ProvenanceBuilder {

  static final String METADATA = "metadata";
  static final String ABSTRACT = "abstract";
  static final String FULLTEXT = "fulltext";

  /** The harvest layers ({@code Layer}) by name. */
  private static final Map<String, String> LAYER_LABELS = Map.ofEntries(
      Map.entry("CROSSREF", "Crossref"), Map.entry("OPENALEX", "OpenAlex"), Map.entry("EUROPEPMC", "Europe PMC"),
      Map.entry("DATACITE", "DataCite"), Map.entry("OAI", "OAI-PMH repository"), Map.entry("JSTAGE", "J-STAGE"),
      Map.entry("MAGTECH", "Magtech site"), Map.entry("BLR", "BLR"), Map.entry("ZENODO", "Zenodo"),
      Map.entry("FEED", "Journal feed"), Map.entry("HTML", "Journal website"));

  /**
   * The layer an {@code abstract_source} or {@code abstract_jats_source} value stands for, or the label of a
   * top-up (never a layer line). EUROPEPMC is both a layer and a top-up; it is the layer when the work has a
   * Europe PMC sighting. PUBLISHER and INSTITUTIONAL are allowed by the schema but no code writes them any more.
   */
  private static final Map<String, String> ABSTRACT_LAYER = Map.ofEntries(
      Map.entry("CROSSREF", "CROSSREF"), Map.entry("CROSSREF_JATS", "CROSSREF"),
      Map.entry("OPENALEX_INVERTED", "OPENALEX"), Map.entry("OAI", "OAI"), Map.entry("MAGTECH", "MAGTECH"),
      Map.entry("JSTAGE", "JSTAGE"), Map.entry("ZENODO", "ZENODO"), Map.entry("DATACITE", "DATACITE"),
      Map.entry("FEED", "FEED"), Map.entry("HTML", "HTML"), Map.entry("EUROPEPMC", "EUROPEPMC"));
  private static final Map<String, String> ABSTRACT_OTHER = Map.of(
      "SPRINGER", "Springer Nature", "SCIELO", "SciELO", "CINII", "CiNii Research", "PUBLISHER", "Publisher",
      "INSTITUTIONAL", "Institutional");

  /** The content routes ({@code content.route}); ABSTRACT is no full text. */
  private static final Map<String, String> ROUTE_LABELS = Map.of(
      "PENSOFT", "Pensoft", "EUROPEPMC", "Europe PMC", "PMC", "PMC", "OPENALEX_TEI", "OpenAlex (TEI)",
      "GROBID_LOCAL", "GROBID", "OAI_JATS", "OAI JATS", "INSTITUTIONAL", "Institutional", "PDF", "PDF (GROBID)");
  /** The content routes that are also harvest layers. */
  private static final Map<String, String> ROUTE_LAYER = Map.of("EUROPEPMC", "EUROPEPMC", "OAI_JATS", "OAI");

  /** Identifier schemes of a layer's record, the first found wins. */
  private static final Map<String, List<String>> LINK_SCHEMES = Map.of(
      "OPENALEX", List.of("OPENALEX"),
      "EUROPEPMC", List.of("PMID", "PMCID"), "ZENODO", List.of("ZENODO"), "JSTAGE", List.of("JSTAGE"),
      "MAGTECH", List.of("MAGTECH"), "OAI", List.of("OAI"), "BLR", List.of("ZENODO", "BLR", "PLAZI"),
      "FEED", List.of("URL"), "HTML", List.of("URL"));

  private ProvenanceBuilder() {
  }

  /**
   * @param sightings the work's sightings, in any order
   * @param metaLayer {@code work.meta_layer}
   * @param abstractSource the stored source value of the abstract the page shows (JATS source when the JATS abstract
   *     is shown, else the plain-text source), null when it shows none
   * @param fulltextRoute the {@code content.route} of the full text, null unless the work has a full text
   * @param identifiers the identifiers of the work as the detail shows them
   */
  static Provenance build(List<Sighting> sightings, @Nullable String metaLayer, @Nullable String abstractSource,
      @Nullable String fulltextRoute, List<IdentifierLink> identifiers) {
    Set<String> seen = new HashSet<>();
    sightings.forEach(s -> seen.add(s.layer()));

    String abstractLayer = abstractSource == null ? null : ABSTRACT_LAYER.get(abstractSource);
    if (abstractLayer != null && !seen.contains(abstractLayer)) {
      abstractLayer = null;
    }
    String abstractTop = null;
    if (abstractSource != null && abstractLayer == null) {
      abstractTop = ABSTRACT_OTHER.get(abstractSource);
      if (abstractTop == null) {
        String layer = ABSTRACT_LAYER.get(abstractSource);
        abstractTop = layer != null ? LAYER_LABELS.get(layer) : abstractSource;
      }
    }

    String routeLayer = fulltextRoute == null ? null : ROUTE_LAYER.get(fulltextRoute);
    if (routeLayer != null && !seen.contains(routeLayer)) {
      routeLayer = null;
    }
    String fulltextTop = fulltextRoute == null || routeLayer != null ? null
        : ROUTE_LABELS.getOrDefault(fulltextRoute, fulltextRoute);

    // a meta_layer without a sighting gets no metadata role: there is no line to hold it (intended)
    List<LayerLine> lines = new ArrayList<>();
    for (Sighting s : sightings.stream()
        .sorted(Comparator.comparing(Sighting::firstSeen).thenComparing(Sighting::layer)).toList()) {
      List<String> roles = new ArrayList<>();
      if (s.layer().equals(metaLayer)) {
        roles.add(METADATA);
      }
      if (s.layer().equals(abstractLayer)) {
        roles.add(ABSTRACT);
      }
      if (s.layer().equals(routeLayer)) {
        roles.add(FULLTEXT);
      }
      lines.add(new LayerLine(s.layer(), LAYER_LABELS.getOrDefault(s.layer(), s.layer()), s.firstSeen(),
          url(s.layer(), identifiers), List.copyOf(roles)));
    }
    return new Provenance(List.copyOf(lines), abstractTop, fulltextTop);
  }

  private static @Nullable String url(String layer, List<IdentifierLink> identifiers) {
    if (layer.equals("CROSSREF") || layer.equals("DATACITE")) {
      return registryRecord(layer, identifiers);
    }
    for (String scheme : LINK_SCHEMES.getOrDefault(layer, List.of())) {
      for (IdentifierLink l : identifiers) {
        if (l.scheme().equals(scheme) && l.url() != null) {
          return l.url();
        }
      }
    }
    return null;
  }

  /**
   * The registry's own record of the work's DOI: Crossref's {@code api.crossref.org/works/<doi>}, DataCite's
   * {@code api.datacite.org/dois/<doi>} (not doi.org, which leads to the publisher's page).
   */
  private static @Nullable String registryRecord(String layer, List<IdentifierLink> identifiers) {
    for (IdentifierLink l : identifiers) {
      if (layer.equals("CROSSREF") && l.scheme().equals("CROSSREF") && l.url() != null) {
        return l.url();
      }
    }
    for (IdentifierLink l : identifiers) {
      if (l.scheme().equals("DOI")) {
        return layer.equals("CROSSREF")
            ? IdScheme.CROSSREF.url(IdScheme.Entity.WORK, l.value())
            : "https://api.datacite.org/dois/" + IdScheme.encodePathValue(l.value());
      }
    }
    return null;
  }
}

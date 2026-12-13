package org.catalogueoflife.garrulus.store.source;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

/**
 * Mirrors the {@code source} table columns; id, created and modified are ignored on insert. {@code level}
 * ({@code TAXONOMIC}, {@code SPECIES}, {@code BROAD}, {@code NONE} or null: never measured) and the figures it was
 * measured from ({@code speciesPerWork}, {@code namesPerWork} (any rank but OTU), {@code actShare}, {@code levelWorks}, {@code levelBasis},
 * {@code levelMeasuredAt}) are written by the indexer's measurement only, never by an insert or {@code update}.
 */
public record Source(
    Long id,
    String openalexId,
    String issnL,
    List<String> issns,
    String title,
    String publisher,
    String host,
    Boolean isOa,
    Boolean inDoaj,
    String tier,
    String origin,
    String adapterConfig,
    Boolean active,
    List<String> subfields,
    String primarySubfield,
    String level,
    List<String> taxgroups,
    String taxgroupShares,
    List<String> codes,
    String oaModel,
    String country,
    Float speciesPerWork,
    Float actShare,
    Integer worksPerYear,
    Instant lastHarvested,
    Instant created,
    Instant modified,
    Instant onboardedAt,
    String tierSetBy,
    String publicationStatus,
    String ceasedReason,
    Integer lastIssueYear,
    Long continuedBy,
    String statusSetBy,
    Instant statusChanged,
    LocalDate dormantSince,
    String dormantEvidence,
    Instant dormantDismissedAt,
    Float candidateScore,
    Instant candidateScoredAt,
    String disciplineSource,
    String disciplineSetBy,
    LocalDate doajDiscontinued,
    List<String> successorIssns,
    String homepage,
    String levelSetBy,
    String levelBasis,
    Integer levelWorks,
    Instant levelMeasuredAt,
    Float namesPerWork) {

  /** The 29 original columns; the registry columns take their defaults (ACTIVE, DERIVED, no successors, no homepage). */
  public Source(Long id, String openalexId, String issnL, List<String> issns, String title, String publisher,
      String host, Boolean isOa, Boolean inDoaj, String tier, String origin, String adapterConfig, Boolean active,
      List<String> subfields, String primarySubfield, String level, List<String> taxgroups,
      String taxgroupShares, List<String> codes, String oaModel, String country, Float speciesPerWork, Float actShare,
      Integer worksPerYear, Instant lastHarvested, Instant created, Instant modified, Instant onboardedAt,
      String tierSetBy) {
    this(id, openalexId, issnL, issns, title, publisher, host, isOa, inDoaj, tier, origin, adapterConfig, active,
        subfields, primarySubfield, level, taxgroups, taxgroupShares, codes, oaModel, country, speciesPerWork,
        actShare, worksPerYear, lastHarvested, created, modified, onboardedAt, tierSetBy, "ACTIVE", null, null, null,
        null, null, null, null, null, null, null, null, "DERIVED", null, List.of(), null, "MEASURED", null, null, null, null);
  }

  /** The 29 original columns and the homepage; the registry columns take their defaults. */
  public Source(Long id, String openalexId, String issnL, List<String> issns, String title, String publisher,
      String host, Boolean isOa, Boolean inDoaj, String tier, String origin, String adapterConfig, Boolean active,
      List<String> subfields, String primarySubfield, String level, List<String> taxgroups,
      String taxgroupShares, List<String> codes, String oaModel, String country, Float speciesPerWork, Float actShare,
      Integer worksPerYear, Instant lastHarvested, Instant created, Instant modified, Instant onboardedAt,
      String tierSetBy, String homepage) {
    this(id, openalexId, issnL, issns, title, publisher, host, isOa, inDoaj, tier, origin, adapterConfig, active,
        subfields, primarySubfield, level, taxgroups, taxgroupShares, codes, oaModel, country, speciesPerWork,
        actShare, worksPerYear, lastHarvested, created, modified, onboardedAt, tierSetBy, "ACTIVE", null, null, null,
        null, null, null, null, null, null, null, null, "DERIVED", null, List.of(), homepage, "MEASURED", null, null, null, null);
  }
}

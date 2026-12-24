package org.catalogueoflife.garrulus.store.stats;

import java.time.Instant;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.catalogueoflife.garrulus.store.lang.LanguageYear;
import org.jspecify.annotations.Nullable;

/**
 * Nightly rebuilds of the derived tables {@code name_ubiquity} (one atomic statement) and the five public statistics
 * tables. Those are computed into staging tables ({@code stage…}, V42) and then published ({@code publish…}), so that
 * all five can change in one short transaction. The {@code rebuild…} methods do both for one table on its own.
 */
@Mapper
public interface StatsMapper {

  /**
   * Replaces {@code name_ubiquity}: per name the number of indexed (INDEXED or NOTIFIED) works with year at least
   * {@code fromYear} that mention it outside references, and its share (a fraction) of all such works. Empty when
   * there are no such works. Returns the rows written.
   */
  int rebuildUbiquity(@Param("fromYear") int fromYear);

  /** Empties the staging tables. Outside the publishing transaction: a TRUNCATE takes a transaction id at once. */
  int clearStages();

  /** The rows of all staging tables: what the {@code stage…} methods returned, unless a crash of Postgres emptied one. */
  long stagedRows();

  int stageTaxonStats();

  int stageTaxonLanguageStats();

  int stageLanguageStats();

  int stageTaxonNodes();

  int stageSourceTaxonStats();

  int publishTaxonStats();

  int publishTaxonLanguageStats();

  int publishLanguageStats();

  int publishTaxonNodes();

  int publishSourceTaxonStats();

  /**
   * Replaces {@code taxon_stats}: per (taxon, year) the indexed works with a non-reference name under the taxon, and
   * those among them with a main-subject name there. Works without a year are skipped. Returns the rows written,
   * without those that did not change (so do the rebuilds below).
   */
  default int rebuildTaxonStats() {
    clearStages();
    stageTaxonStats();
    return publishTaxonStats();
  }

  /**
   * Replaces {@code taxon_node}: every taxon of the current release's matches (their classifications and accepted
   * usages; synonyms are no nodes) with its parent, name and rank. Returns the rows written.
   */
  default int rebuildTaxonNodes() {
    clearStages();
    stageTaxonNodes();
    return publishTaxonNodes();
  }

  /**
   * Replaces {@code source_taxon_stats}: per (journal, taxon) the indexed works of the journal with a non-reference
   * name under the taxon, all years (works without a year too). Returns the rows written.
   */
  default int rebuildSourceTaxonStats() {
    clearStages();
    stageSourceTaxonStats();
    return publishSourceTaxonStats();
  }

  /**
   * The number of names whose ubiquity penalty factor min(1, share / full) differs by more than {@code threshold}
   * from the one of {@code scored_share} (null counts as 0). A name that left {@code name_ubiquity} stays there with
   * share 0 until it is marked scored, so it counts as changed too.
   */
  int changedUbiquityCount(@Param("full") double full, @Param("threshold") double threshold);

  /** When {@code name_ubiquity} was last rebuilt; null when it is empty. */
  @Nullable Instant ubiquityComputedAt();

  /**
   * Sets {@code scored_share = share} for the changed names (all rows if {@code all}) and deletes the rows with share 0
   * that were scored. Only rows computed at or before {@code computedUntil} (null: all): a share computed later is not
   * the one the works were scored with. Returns the rows marked.
   */
  default int markUbiquityScored(double full, double threshold, boolean all, @Nullable Instant computedUntil) {
    int n = setScoredShare(full, threshold, all, computedUntil);
    deleteScoredZero();
    return n;
  }

  int setScoredShare(@Param("full") double full, @Param("threshold") double threshold, @Param("all") boolean all,
      @Param("computedUntil") @Nullable Instant computedUntil);

  int deleteScoredZero();

  /**
   * Replaces {@code taxon_language_stats}: per (taxon, language, year) the indexed works with a non-reference name under
   * the taxon, like {@link #rebuildTaxonStats}; an undecided language is {@code ''}. Returns the rows written.
   */
  default int rebuildTaxonLanguageStats() {
    clearStages();
    stageTaxonLanguageStats();
    return publishTaxonLanguageStats();
  }

  /**
   * Replaces {@code language_stats}: the indexed works with a year per language and year for the whole set
   * ({@code none}) and for each taxgroup, code and journal country on its own. Returns the rows written.
   */
  default int rebuildLanguageStats() {
    clearStages();
    stageLanguageStats();
    return publishLanguageStats();
  }

  /**
   * A slice of {@code language_stats}: {@code dim} is none (value ''), taxgroup, code or country. Ordered by year, then
   * works descending.
   */
  List<LanguageYear> languages(@Param("dim") String dim, @Param("value") String value,
      @Param("yearFrom") @Nullable Integer yearFrom, @Param("yearTo") @Nullable Integer yearTo);

  /** The rows of {@code taxon_language_stats} of the taxon, by year, then works descending. */
  List<LanguageYear> taxonLanguages(@Param("taxonId") String taxonId);
}

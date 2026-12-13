package org.catalogueoflife.garrulus.indexer.stats;

/**
 * The thresholds of a journal's level ({@code garrulus.levels.*}, journal levels 2026-12-13). Checked top down, the
 * first rule met wins: {@code TAXONOMIC} when at least {@code taxonomicActShare} of the works have an act in title or
 * abstract, {@code SPECIES} at {@code speciesNames} or more species-level names per work, {@code BROAD} at {@code
 * broadNames} or more names of any rank but OTU per work (genera and families count: a fossil journal naming genera is
 * BROAD; 2026-12-14), else {@code NONE}. {@code minWorks} indexed works of the last 3 years measure a followed journal
 * from the index, else (and for a candidate) its newest sample of at least {@code minArticles} articles does.
 */
public record LevelProperties(float taxonomicActShare, float speciesNames, float broadNames, int minWorks,
    int minArticles) {

  public static final LevelProperties DEFAULTS = new LevelProperties(0.05f, 1.0f, 0.1f, 20, 5);

  /** {@code TAXONOMIC}, {@code SPECIES}, {@code BROAD} or {@code NONE} for these (mean per work or article) figures. */
  public String level(double speciesPerWork, double namesPerWork, double actShare) {
    // compared as floats, the thresholds' type: 1 act in 20 works (0.05 as a double) meets 0.05f, and the figures are
    // stored as real, so a figure read back from the database gives the same level as the one just measured
    float acts = (float) actShare;
    float species = (float) speciesPerWork;
    float names = (float) namesPerWork;
    if (acts >= taxonomicActShare) return "TAXONOMIC";
    if (species >= speciesNames) return "SPECIES";
    if (names >= broadNames) return "BROAD";
    return "NONE";
  }
}

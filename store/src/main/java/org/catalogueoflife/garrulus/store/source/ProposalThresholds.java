package org.catalogueoflife.garrulus.store.source;

/**
 * When a journal's figures propose a tier change, shown in the admin list and never applied.
 *
 * <p>A harvested journal, from its name density and act rate (written nightly by {@code CATEGORISE_SOURCES}): PROMOTE a
 * BROAD journal with an act rate of at least {@code promoteActRate} and {@code promoteNames} names per work; DEMOTE a
 * CORE journal with an act rate below {@code demoteCoreActRate} and fewer than {@code demoteCoreNames} names per work,
 * and a BROAD one with fewer than {@code demoteBroadNames}.
 *
 * <p>A candidate, from its newest sample when that read at least {@code candidateMinArticles} articles: CORE with at
 * least {@code candidateCoreNames} names per article or an act share of at least {@code candidateCoreActShare}; else
 * BROAD with at least {@code candidateBroadNames}; else EXCLUDE with fewer than {@code candidateExcludeNames} and no
 * act.
 */
public record ProposalThresholds(float promoteActRate, float promoteNames, float demoteCoreActRate,
    float demoteCoreNames, float demoteBroadNames, int candidateMinArticles, float candidateCoreNames,
    float candidateCoreActShare, float candidateBroadNames, float candidateExcludeNames) {

  /** The candidate thresholds' start values (2026-12-12; tune them with the followed journals' samples). */
  public static final int CANDIDATE_MIN_ARTICLES = 5;
  public static final float CANDIDATE_CORE_NAMES = 5f;
  public static final float CANDIDATE_CORE_ACT_SHARE = 0.10f;
  public static final float CANDIDATE_BROAD_NAMES = 2f;
  public static final float CANDIDATE_EXCLUDE_NAMES = 0.2f;

  /** The harvested journals' thresholds with the candidate start values. */
  public ProposalThresholds(float promoteActRate, float promoteNames, float demoteCoreActRate, float demoteCoreNames,
      float demoteBroadNames) {
    this(promoteActRate, promoteNames, demoteCoreActRate, demoteCoreNames, demoteBroadNames, CANDIDATE_MIN_ARTICLES,
        CANDIDATE_CORE_NAMES, CANDIDATE_CORE_ACT_SHARE, CANDIDATE_BROAD_NAMES, CANDIDATE_EXCLUDE_NAMES);
  }
}

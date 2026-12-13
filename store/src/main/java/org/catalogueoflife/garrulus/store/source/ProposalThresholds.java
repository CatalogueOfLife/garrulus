package org.catalogueoflife.garrulus.store.source;

/**
 * When a journal's figures propose a tier, shown in the admin list and never applied. One rule for every journal
 * (decided 2026-12-13): CORE with at least {@code coreNames} names per article or an act share of at least
 * {@code coreActShare}; else BROAD with at least {@code broadNames}; else below.
 *
 * <p>A candidate, from its newest sample when that read at least {@code minArticles} articles: CORE or BROAD as the rule
 * says, or EXCLUDE with fewer than {@code excludeNames} names per article and no act.
 *
 * <p>A followed journal, from its name density and act rate (indexed works of the last 3 years, written nightly by
 * {@code CATEGORISE_SOURCES}): PROMOTE a BROAD journal the rule makes CORE; DEMOTE a CORE journal it does not, and a
 * BROAD journal it makes neither CORE nor BROAD.
 */
public record ProposalThresholds(int minArticles, float coreNames, float coreActShare, float broadNames,
    float excludeNames) {}

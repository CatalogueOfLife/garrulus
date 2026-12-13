package org.catalogueoflife.garrulus.store.source;

/**
 * When a candidate's figures propose a tier, shown in the admin list and never applied: from its newest sample when
 * that read at least {@code minArticles} articles, FOLLOW with at least {@code coreNames} or {@code broadNames} names
 * per article or an act share of at least {@code coreActShare}, or EXCLUDE with fewer than {@code excludeNames} names
 * per article and no act. A followed journal has no proposal until the journal levels replace this rule.
 */
public record ProposalThresholds(int minArticles, float coreNames, float coreActShare, float broadNames,
    float excludeNames) {}

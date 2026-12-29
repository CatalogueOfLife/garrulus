package org.catalogueoflife.garrulus.store.source;

import org.jspecify.annotations.Nullable;

/**
 * The admin list of sources: each filter is optional. {@code dormant}, {@code revival}, {@code registered} and
 * {@code proposal} (the level's proposal) select true or, with false, the others. {@code sort} is {@code score},
 * {@code title}, {@code id}, {@code works} (the works held, most first) or {@code acts} (the level's act share, highest
 * first). A country is matched case-insensitively. {@code q} finds a title containing it
 * (case-insensitively), an ISSN or ISSN-L (with or without the hyphen) or an OpenAlex id (also as a URL).
 * {@code site} ({@link SiteQuery#of} of {@code q}, null for a plain term) adds the journals whose homepage or route
 * URL it names. {@code missingRoute} (a route layer such as {@code FEED}) keeps the journals without a working route of
 * that layer (none PENDING, VERIFIED or ACTIVE: a BROKEN or PAUSED one counts as missing); {@code homepage} selects
 * the journals with (true) or without (false) a homepage. {@code proposalIs} keeps the journals with that proposal
 * ({@code FOLLOW} or {@code EXCLUDE} for a candidate, {@code UNFOLLOW} for a followed journal). {@code level} keeps the
 * journals of that level ({@code TAXONOMIC}, {@code SPECIES}, {@code BROAD}, {@code NONE}) or, as {@code UNMEASURED},
 * those without one. {@code collection} (a slug) keeps the member journals of that collection, public or not.
 * {@code minScore} keeps the journals with at least that candidate score (0 to 1), so none without a score.
 */
public record AdminSourceQuery(@Nullable String tier, @Nullable Boolean active, @Nullable String q,
    @Nullable String origin, @Nullable String country, @Nullable String publicationStatus,
    @Nullable Boolean dormant, @Nullable Boolean registered, @Nullable Boolean proposal, @Nullable Boolean revival,
    @Nullable String missingRoute, @Nullable Boolean homepage, @Nullable SiteQuery site, String sort,
    @Nullable String proposalIs, @Nullable String level, @Nullable String collection, @Nullable Float minScore) {

  /** Without a collection or a minimum score. */
  public AdminSourceQuery(@Nullable String tier, @Nullable Boolean active, @Nullable String q, @Nullable String origin,
      @Nullable String country, @Nullable String publicationStatus, @Nullable Boolean dormant,
      @Nullable Boolean registered, @Nullable Boolean proposal, @Nullable Boolean revival,
      @Nullable String missingRoute, @Nullable Boolean homepage, @Nullable SiteQuery site, String sort,
      @Nullable String proposalIs, @Nullable String level) {
    this(tier, active, q, origin, country, publicationStatus, dormant, registered, proposal, revival, missingRoute,
        homepage, site, sort, proposalIs, level, null, null);
  }

  /** Without a level. */
  public AdminSourceQuery(@Nullable String tier, @Nullable Boolean active, @Nullable String q, @Nullable String origin,
      @Nullable String country, @Nullable String publicationStatus, @Nullable Boolean dormant,
      @Nullable Boolean registered, @Nullable Boolean proposal, @Nullable Boolean revival,
      @Nullable String missingRoute, @Nullable Boolean homepage, @Nullable SiteQuery site, String sort,
      @Nullable String proposalIs) {
    this(tier, active, q, origin, country, publicationStatus, dormant, registered, proposal, revival, missingRoute,
        homepage, site, sort, proposalIs, null);
  }

  /** Without a proposal value or a level. */
  public AdminSourceQuery(@Nullable String tier, @Nullable Boolean active, @Nullable String q, @Nullable String origin,
      @Nullable String country, @Nullable String publicationStatus, @Nullable Boolean dormant,
      @Nullable Boolean registered, @Nullable Boolean proposal, @Nullable Boolean revival,
      @Nullable String missingRoute, @Nullable Boolean homepage, @Nullable SiteQuery site, String sort) {
    this(tier, active, q, origin, country, publicationStatus, dormant, registered, proposal, revival, missingRoute,
        homepage, site, sort, null, null);
  }
}

package org.catalogueoflife.garrulus.store.source;

import org.jspecify.annotations.Nullable;

/**
 * The admin list of sources: each filter is optional. {@code dormant}, {@code revival}, {@code registered} and
 * {@code proposal} (a name-density proposal) select true or, with false, the others. {@code sort} is {@code score},
 * {@code title} or {@code id}. A country is matched case-insensitively. {@code q} finds a title containing it
 * (case-insensitively), an ISSN or ISSN-L (with or without the hyphen) or an OpenAlex id (also as a URL).
 * {@code site} ({@link SiteQuery#of} of {@code q}, null for a plain term) adds the journals whose homepage or route
 * URL it names. {@code missingRoute} (a route layer such as {@code FEED}) keeps the journals without a working route of
 * that layer (none PENDING, VERIFIED or ACTIVE: a BROKEN or PAUSED one counts as missing); {@code homepage} selects
 * the journals with (true) or without (false) a homepage. {@code proposalIs} keeps the journals with that proposal
 * ({@code PROMOTE}, {@code DEMOTE}; for a candidate {@code CORE}, {@code BROAD} or {@code EXCLUDE}).
 */
public record AdminSourceQuery(@Nullable String tier, @Nullable Boolean active, @Nullable String q,
    @Nullable String origin, @Nullable String country, @Nullable String publicationStatus,
    @Nullable Boolean dormant, @Nullable Boolean registered, @Nullable Boolean proposal, @Nullable Boolean revival,
    @Nullable String missingRoute, @Nullable Boolean homepage, @Nullable SiteQuery site, String sort,
    @Nullable String proposalIs) {

  /** Without a proposal value. */
  public AdminSourceQuery(@Nullable String tier, @Nullable Boolean active, @Nullable String q, @Nullable String origin,
      @Nullable String country, @Nullable String publicationStatus, @Nullable Boolean dormant,
      @Nullable Boolean registered, @Nullable Boolean proposal, @Nullable Boolean revival,
      @Nullable String missingRoute, @Nullable Boolean homepage, @Nullable SiteQuery site, String sort) {
    this(tier, active, q, origin, country, publicationStatus, dormant, registered, proposal, revival, missingRoute,
        homepage, site, sort, null);
  }
}

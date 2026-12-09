package org.catalogueoflife.garrulus.store.route;

import java.time.Instant;
import org.jspecify.annotations.Nullable;

/**
 * How a source is reached on one layer. {@code config} is a JSON object; status is PENDING, VERIFIED, ACTIVE, PAUSED
 * or BROKEN, origin SEED, DISCOVERED, ADMIN or REGISTERED. Mirrors {@code source_route}; {@code optOut} is the
 * site's opt-out that stopped the route (a {@code Content-Signal} such as {@code search=no}), or a TDM reservation.
 * {@code sourceId} is null only for a publisher feed (layer FEED, config scope {@code multi}), which serves several
 * journals and is placed per item.
 */
public record SourceRoute(
    long id,
    @Nullable Long sourceId,
    String layer,
    String config,
    String status,
    String origin,
    @Nullable Instant verifiedAt,
    @Nullable Instant lastOk,
    @Nullable String lastError,
    @Nullable Instant onboardedAt,
    @Nullable Instant backfilledAt,
    Instant created,
    @Nullable String optOut) {

  /** A route without a recorded opt-out. */
  public SourceRoute(long id, @Nullable Long sourceId, String layer, String config, String status, String origin,
      @Nullable Instant verifiedAt, @Nullable Instant lastOk, @Nullable String lastError,
      @Nullable Instant onboardedAt, @Nullable Instant backfilledAt, Instant created) {
    this(id, sourceId, layer, config, status, origin, verifiedAt, lastOk, lastError, onboardedAt, backfilledAt, created,
        null);
  }
}

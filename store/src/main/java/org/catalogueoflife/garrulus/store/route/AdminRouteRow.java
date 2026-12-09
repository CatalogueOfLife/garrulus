package org.catalogueoflife.garrulus.store.route;

import java.time.Instant;
import org.jspecify.annotations.Nullable;

/** A route of the admin list of all routes, with what the list shows of its journal (nothing for a publisher feed, which has no journal). */
public record AdminRouteRow(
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
    @Nullable String sourceTitle,
    @Nullable String sourceTier,
    @Nullable Boolean sourceActive,
    @Nullable String sourcePublicationStatus,
    @Nullable String optOut) {
}

package org.catalogueoflife.garrulus.store.lookup;

import java.time.Instant;
import org.jspecify.annotations.Nullable;

/**
 * One admin lookup of a journal site ({@code LOOKUP_SITE}): the address as typed and normalised, who asked, its state
 * ({@code QUEUED}, {@code RUNNING}, {@code DONE}, {@code FAILED}), the reason of a failure and the report (JSON).
 * Mirrors {@code site_lookup}.
 */
public record SiteLookup(
    long id,
    String url,
    String urlNorm,
    @Nullable Long requestedBy,
    Instant created,
    @Nullable Instant started,
    @Nullable Instant finished,
    String state,
    @Nullable String reason,
    @Nullable String resultJson) {
}

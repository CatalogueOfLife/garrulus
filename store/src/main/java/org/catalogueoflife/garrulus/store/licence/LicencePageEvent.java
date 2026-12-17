package org.catalogueoflife.garrulus.store.licence;

import java.time.Instant;
import org.jspecify.annotations.Nullable;

/**
 * Mirrors {@code licence_page_event}: what happened to a licence page (CREATED, CONFIRMED, RECODED, REMOVED, SUSPENDED,
 * BASELINE), by whom (an admin's ORCID, {@code token}, {@code check} or {@code licence-pages.tsv}).
 */
public record LicencePageEvent(@Nullable Long id, String pageKey, Instant at, String actor, String action,
    @Nullable String oldCode, @Nullable String newCode, @Nullable String policyHash, @Nullable String note) {}

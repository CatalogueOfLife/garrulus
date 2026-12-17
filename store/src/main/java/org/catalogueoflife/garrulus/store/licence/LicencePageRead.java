package org.catalogueoflife.garrulus.store.licence;

import java.time.Instant;
import org.jspecify.annotations.Nullable;

/** Mirrors {@code licence_page_read}: an admin's request to read a policy page, and what the indexer extracted. */
public record LicencePageRead(long id, String url, @Nullable String selector, String state, @Nullable String reason,
    @Nullable String finalUrl, @Nullable String policyText, @Nullable String policyHash, @Nullable String requestedBy,
    Instant created, @Nullable Instant finished) {}

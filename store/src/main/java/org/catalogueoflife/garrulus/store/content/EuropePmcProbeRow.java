package org.catalogueoflife.garrulus.store.content;

import java.time.Instant;
import org.jspecify.annotations.Nullable;

/**
 * What a Europe PMC search said about one DOI ({@code key}: stripped, lower case): whether it has a record, its PMCID
 * and PMID, whether a record with that PMCID is open access, and its HTML abstract (kept only for a work that had none).
 */
public record EuropePmcProbeRow(String key, boolean found, @Nullable String pmcid, @Nullable String pmid,
    boolean openAccess, @Nullable String abstractHtml, @Nullable Instant probedAt) {
}

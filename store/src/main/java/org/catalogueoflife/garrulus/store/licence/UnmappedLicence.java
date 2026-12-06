package org.catalogueoflife.garrulus.store.licence;

import java.time.Instant;
import org.jspecify.annotations.Nullable;

/** A licence value the indexer could not map to a code, how often it was met, and a record that carried it. */
public record UnmappedLicence(String origin, String value, long seen, Instant firstSeen, Instant lastSeen,
    @Nullable String example) {
}

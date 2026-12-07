package org.catalogueoflife.garrulus.store.licence;

import java.time.Instant;
import org.jspecify.annotations.Nullable;

/**
 * A licence value the indexer could not map to a code, how often it was met, and a record that carried it;
 * {@code ignoredAt} is set when an admin marked it as no licence to map (it is still counted).
 */
public record UnmappedLicence(String origin, String value, long seen, Instant firstSeen, Instant lastSeen,
    @Nullable String example, @Nullable Instant ignoredAt) {
}

package org.catalogueoflife.garrulus.store.layer;

import java.time.Instant;
import org.jspecify.annotations.Nullable;

/**
 * The unmatched feed items of one journal title key: the commonest spelling of the name, the first ISSN seen, how many
 * items, the newest first sighting and one example item key.
 */
public record UnmatchedTitle(String titleKey, String journal, @Nullable String issn, int items, Instant lastSeen,
    String example) {
}

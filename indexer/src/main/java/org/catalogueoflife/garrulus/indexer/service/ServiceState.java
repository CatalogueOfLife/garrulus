package org.catalogueoflife.garrulus.indexer.service;

import java.time.Instant;
import org.jspecify.annotations.Nullable;

/**
 * A service's state as the register holds it: {@code UP}, {@code DOWN} or {@code UNKNOWN} (not contacted since it
 * entered the register). While a passive test is in flight the service stays {@code DOWN}.
 *
 * @param since since when in this state (null while UNKNOWN)
 * @param lastError the last failure message, redacted, at most 500 characters
 * @param nextTry while DOWN: when the next request is let through as the test
 */
public record ServiceState(String id, String state, @Nullable Instant since, @Nullable Instant lastFailureAt,
    @Nullable String lastError, @Nullable Instant nextTry) {
}

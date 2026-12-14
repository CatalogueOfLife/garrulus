package org.catalogueoflife.garrulus.store.search;

import java.time.Instant;
import org.jspecify.annotations.Nullable;

/**
 * One Elasticsearch index Garrulus built. {@code state} is BUILDING, LIVE, RETIRED or FAILED; {@code startSeq} the
 * outbox position its build began at, {@code cursorSeq} how far its sync has read; {@code builtUntilId} and
 * {@code docs} the build's progress through the work ids.
 */
public record SearchIndexRow(String name, int schemaVersion, String state, Instant created, long startSeq,
    long cursorSeq, long builtUntilId, long docs, @Nullable Instant swappedAt, @Nullable Instant syncedAt,
    @Nullable String lastError, @Nullable String taskKey) {}

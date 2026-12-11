package org.catalogueoflife.garrulus.store.service;

import java.time.Instant;
import org.jspecify.annotations.Nullable;

/**
 * The stored up/down state of one external service. Mirrors {@code service_status}. {@code state} is {@code UP},
 * {@code DOWN} or {@code UNKNOWN}; {@code inRegister} is false for a service the running indexer no longer has.
 */
public record ServiceStatusRow(
    String id,
    String name,
    String url,
    String state,
    @Nullable Instant since,
    @Nullable Instant lastOkAt,
    @Nullable Instant lastFailureAt,
    @Nullable String lastError,
    @Nullable Instant nextTry,
    int holdSeconds,
    @Nullable Instant testRequestedAt,
    @Nullable Instant testedAt,
    @Nullable String testResult,
    boolean inRegister) {}

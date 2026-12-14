package org.catalogueoflife.garrulus.store.search;

import java.time.Instant;

/** A schema version of the search index that a web instance reads with, last reported at {@code seenAt}. */
public record SearchReaderRow(int version, Instant seenAt) {}

package org.catalogueoflife.garrulus.store.search;

import java.time.Instant;

/** A work the search index refused, with the index it was written to and the error. */
public record SearchFailureRow(long workId, String indexName, String error, Instant at) {}

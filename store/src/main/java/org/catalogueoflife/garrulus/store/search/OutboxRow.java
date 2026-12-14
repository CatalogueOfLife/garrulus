package org.catalogueoflife.garrulus.store.search;

/** A change queued for the search index: the work to index again (or remove) and its place in the outbox. */
public record OutboxRow(long seq, long workId) {}

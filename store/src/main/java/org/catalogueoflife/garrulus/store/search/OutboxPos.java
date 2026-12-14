package org.catalogueoflife.garrulus.store.search;

/** A place in the search outbox: the writing transaction's id (an xid8 as a number) and the row's seq, in that order. */
public record OutboxPos(long xid, long seq) {}

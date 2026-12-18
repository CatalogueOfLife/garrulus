package org.catalogueoflife.garrulus.store.collection;

/** A journal with a website host, for the domain collections; {@code publicJournal} is active and FOLLOWED. */
public record SourceHost(long id, String host, boolean publicJournal) {}

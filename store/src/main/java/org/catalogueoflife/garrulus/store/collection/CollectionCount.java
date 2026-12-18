package org.catalogueoflife.garrulus.store.collection;

/** The number of public journals (active, FOLLOWED) of a collection. */
public record CollectionCount(long collectionId, int journals) {}

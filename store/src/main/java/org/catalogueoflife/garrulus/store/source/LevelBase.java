package org.catalogueoflife.garrulus.store.source;

/**
 * What the index says of one followed journal ({@link SourceMapper#levelBase}): its recent indexed {@code works} and,
 * per work, the mean number of species-level names in title and abstract and the share of works with an act there.
 */
public record LevelBase(long sourceId, int works, double speciesPerWork, double actShare) {
}

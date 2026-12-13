package org.catalogueoflife.garrulus.store.source;

/**
 * What the index says of one followed journal ({@link SourceMapper#levelBase}): its recent indexed {@code works} and,
 * per work, the mean number of species-level names in title and abstract, of names of any rank but OTU there, and the
 * share of works with an act there.
 */
public record LevelBase(long sourceId, int works, double speciesPerWork, double namesPerWork, double actShare) {
}

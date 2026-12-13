package org.catalogueoflife.garrulus.store.source;

/**
 * The newest usable sample of a journal whose level comes from a sample ({@link SourceMapper#sampleLevelBase}): its
 * article count and, per article, the species-level names, the names of any rank but OTU and the share with an act.
 */
public record SampleLevelBase(long sourceId, int articles, float speciesPerArticle, float namesPerArticle,
    float actShare) {
}

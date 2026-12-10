package org.catalogueoflife.garrulus.store.source;

/** The number of works of one journal ({@link SourceMapper#countWorks}). */
public record SourceWorkCount(long sourceId, long works) {
}

package org.catalogueoflife.garrulus.search.admin;

/**
 * Size of an index. {@code docs} counts Lucene documents of the primaries, the nested name documents included, so it
 * is about the works plus their names, not the number of works.
 */
public record IndexStats(long docs, long primaryBytes, long totalBytes) {
}

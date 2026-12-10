package org.catalogueoflife.garrulus.store.source;

/** An OpenAlex source id that names the same journal as {@code sourceId} but is not its own id ({@link SourceAliasMapper}). */
public record OpenalexAlias(String openalexId, long sourceId) {
}

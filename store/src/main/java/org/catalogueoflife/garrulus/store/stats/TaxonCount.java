package org.catalogueoflife.garrulus.store.stats;

import org.jspecify.annotations.Nullable;

/** A taxon of the tree and its listed works in the asked scope; {@code works} is null where it has none there. */
public record TaxonCount(@Nullable String id, String name, @Nullable String rank, @Nullable Long works) {}

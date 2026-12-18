package org.catalogueoflife.garrulus.store.collection;

import org.jspecify.annotations.Nullable;

/**
 * A named group of journals ({@code collection}, V35). {@code kind} is {@code CURATED} (an admin's) or {@code DOMAIN}
 * (all journals of {@code domain}, rebuilt nightly). The slug is fixed once created. {@code id} is ignored by insert.
 */
public record Collection(
    long id,
    String slug,
    String kind,
    @Nullable String domain,
    String title,
    @Nullable String description,
    @Nullable String homepage,
    boolean titleSetByAdmin) {}

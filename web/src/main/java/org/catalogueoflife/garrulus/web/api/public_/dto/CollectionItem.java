package org.catalogueoflife.garrulus.web.api.public_.dto;

import org.jspecify.annotations.Nullable;

/** A collection of journals; {@code journals} counts the public ones (active, FOLLOWED). */
public record CollectionItem(String slug, String kind, @Nullable String domain, String title,
    @Nullable String description, @Nullable String homepage, int journals) {}

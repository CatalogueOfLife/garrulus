package org.catalogueoflife.garrulus.web.api.public_.dto;

import java.util.List;
import org.jspecify.annotations.Nullable;

/** A collection with the ids of its public journals. */
public record CollectionDetail(String slug, String kind, @Nullable String domain, String title,
    @Nullable String description, @Nullable String homepage, int journals, List<Long> journalIds) {}

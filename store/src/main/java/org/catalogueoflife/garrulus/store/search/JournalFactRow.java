package org.catalogueoflife.garrulus.store.search;

import java.util.List;
import org.jspecify.annotations.Nullable;

/** What a journal adds to a search: its measured level, subfields, open-access model and country. */
public record JournalFactRow(long id, @Nullable String level, List<String> subfields, @Nullable String oaModel,
    @Nullable String country) {}

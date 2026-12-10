package org.catalogueoflife.garrulus.store.source;

import java.util.List;
import org.jspecify.annotations.Nullable;

/**
 * The light row of every journal for the duplicates page of the admin: enough to group by {@link JournalTitleKey} and
 * to show what the groups hold, without loading {@link Source}.
 */
public record SourceTitle(long id, String title, String tier, @Nullable String host, String publicationStatus,
    List<String> issns, @Nullable String openalexId, @Nullable String homepage, long works) {
}

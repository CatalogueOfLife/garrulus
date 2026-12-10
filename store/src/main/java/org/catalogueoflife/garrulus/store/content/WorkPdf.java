package org.catalogueoflife.garrulus.store.content;

import java.time.Instant;
import org.jspecify.annotations.Nullable;

/** A fetched PDF ({@code work_pdf}): {@code store} is OPEN (kept, servable) or CLOSED (indexer only). */
public record WorkPdf(long workId, String sha256, String url, long bytes, String store, @Nullable String licence,
    @Nullable Instant fetchedAt) {
}

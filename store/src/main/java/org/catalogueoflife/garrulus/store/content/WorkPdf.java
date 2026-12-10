package org.catalogueoflife.garrulus.store.content;

import java.time.Instant;
import org.jspecify.annotations.Nullable;

/**
 * A fetched PDF ({@code work_pdf}): {@code store} is OPEN (kept, servable) or CLOSED (indexer only). {@code url} is the
 * candidate asked, {@code finalUrl} the URL that served the bytes after redirects (null when it was the same, or for a
 * row written before V21); {@code licence} the licence the PDF was fetched under (the candidate's, else the work's).
 */
public record WorkPdf(long workId, String sha256, String url, long bytes, String store, @Nullable String licence,
    @Nullable Instant fetchedAt, @Nullable String finalUrl) {

  /** A row without a final URL (served by the URL asked). */
  public WorkPdf(long workId, String sha256, String url, long bytes, String store, @Nullable String licence,
      @Nullable Instant fetchedAt) {
    this(workId, sha256, url, bytes, store, licence, fetchedAt, null);
  }
}

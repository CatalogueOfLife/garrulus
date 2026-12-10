package org.catalogueoflife.garrulus.store.crawl;

import java.time.Instant;
import org.jspecify.annotations.Nullable;

/**
 * What the crawler knows of one host (key {@code host:port}): its robots.txt as last read, the content signal found
 * there, when it reserved text and data mining, whether it refuses search engines, and how often it refused PDF fetches (the count since it last
 * accepted one, and until when PDFs are skipped). Mirrors {@code crawl_host}.
 */
public record CrawlHost(
    String hostKey,
    @Nullable Integer robotsStatus,
    @Nullable String robotsBody,
    @Nullable Instant robotsFetchedAt,
    @Nullable String contentSignal,
    @Nullable Instant tdmReservedAt,
    boolean searchRefused,
    Instant modified,
    int pdfRefusals,
    @Nullable Instant pdfSkipUntil) {

  /** A host row without PDF refusals. */
  public CrawlHost(String hostKey, @Nullable Integer robotsStatus, @Nullable String robotsBody,
      @Nullable Instant robotsFetchedAt, @Nullable String contentSignal, @Nullable Instant tdmReservedAt,
      boolean searchRefused, Instant modified) {
    this(hostKey, robotsStatus, robotsBody, robotsFetchedAt, contentSignal, tdmReservedAt, searchRefused, modified, 0,
        null);
  }
}

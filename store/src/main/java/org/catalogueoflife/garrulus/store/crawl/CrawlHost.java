package org.catalogueoflife.garrulus.store.crawl;

import java.time.Instant;
import org.jspecify.annotations.Nullable;

/**
 * What the crawler knows of one host (key {@code host:port}): its robots.txt as last read, the content signal found
 * there, when it reserved text and data mining, and whether it refuses search engines. Mirrors {@code crawl_host}.
 */
public record CrawlHost(
    String hostKey,
    @Nullable Integer robotsStatus,
    @Nullable String robotsBody,
    @Nullable Instant robotsFetchedAt,
    @Nullable String contentSignal,
    @Nullable Instant tdmReservedAt,
    boolean searchRefused,
    Instant modified) {
}

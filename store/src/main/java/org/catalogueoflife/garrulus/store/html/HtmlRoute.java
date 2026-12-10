package org.catalogueoflife.garrulus.store.html;

import java.time.Instant;
import org.jspecify.annotations.Nullable;

/**
 * What the HTML layer remembers of one route: the number of entries its last listing showed, the last visit, the last
 * time a new issue appeared, and the visits that failed in a row. Mirrors {@code html_route}.
 */
public record HtmlRoute(long routeId, @Nullable Integer listingCount, @Nullable Instant lastVisit,
    @Nullable Instant lastNewIssue, int failedVisits) {
}

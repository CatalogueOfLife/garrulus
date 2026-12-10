package org.catalogueoflife.garrulus.store.html;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.jspecify.annotations.Nullable;

/**
 * One issue (or volume page) of a route: its key, label and page, when it was first seen and last read, the content
 * hash of every entry read from it ({@code entries}: entry key to hash) and the candidate keys the adapter could not
 * parse ({@code unparsed}). Mirrors {@code html_issue}.
 */
public record HtmlIssue(long routeId, String issueKey, @Nullable String label, String url, Instant firstSeen,
    @Nullable Instant lastRead, Map<String, String> entries, List<String> unparsed) {
}

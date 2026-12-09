package org.catalogueoflife.garrulus.store.feed;

import java.time.LocalDate;
import org.jspecify.annotations.Nullable;

/**
 * The feed layer's lead on one day over the 28 days up to it: {@code works} the feed saw before Crossref and OpenAlex,
 * the median and 90th percentile of that lead in hours (null without such works), and {@code onlyFeed} works only the
 * feed has seen for 14 days or more. Mirrors {@code feed_lead}.
 */
public record FeedLead(LocalDate day, int works, @Nullable Double medianHours, @Nullable Double p90Hours,
    int onlyFeed) {
}

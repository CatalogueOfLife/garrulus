package org.catalogueoflife.garrulus.store.feed;

import java.time.Instant;

/**
 * The last feed discovery of a followed journal: when it ran, its outcome ({@code ROUTE_ADDED}, {@code NO_FEED},
 * {@code NONE_BELONGS}, {@code UNCONFIRMED}, {@code REFUSED}, {@code NO_HOMEPAGE}) and the candidates it looked at
 * (JSON). Mirrors {@code source_feed_discovery}.
 */
public record FeedDiscovery(long sourceId, Instant runAt, String outcome, String candidatesJson) {
}

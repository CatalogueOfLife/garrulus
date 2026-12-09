package org.catalogueoflife.garrulus.indexer.registry;

/**
 * A way to reach a discovered journal: the layer (OAI, MAGTECH, FEED, EUROPEPMC) and its config as a JSON object
 * (FEED: {@code {"url": "<feed>"}}). A candidate may carry several (an OJS page gives OAI and FEED).
 */
public record RouteHint(String layer, String configJson) {
}

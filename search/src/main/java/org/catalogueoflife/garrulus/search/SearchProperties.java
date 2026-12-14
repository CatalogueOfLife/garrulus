package org.catalogueoflife.garrulus.search;

import java.time.Duration;
import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * {@code garrulus.search.*}. Both apps read the hosts and the index prefix; the rest is read by one of them
 * ({@code timeout} by web, the others by the indexer) and falls back to these defaults where an app's
 * {@code application.yml} does not set it.
 *
 * @param esUrls       Elasticsearch hosts, {@code http://host:port}
 * @param index        prefix of the aliases and indices; Garrulus touches nothing else
 * @param timeout      socket timeout of a search (web)
 * @param bulkTimeout  socket timeout of the indexer's calls (bulk writes, index administration)
 * @param shards       primary shards of a new index
 * @param syncInterval how often the indexer polls the outbox
 * @param syncBatch    outbox rows per bulk
 * @param syncEnabled  false switches the indexer's sync, bootstrap and retirement off
 */
@ConfigurationProperties("garrulus.search")
public record SearchProperties(
    @DefaultValue("http://localhost:9200") List<String> esUrls,
    @DefaultValue("garrulus-works") String index,
    @DefaultValue("2s") Duration timeout,
    @DefaultValue("60s") Duration bulkTimeout,
    @DefaultValue("5") int shards,
    @DefaultValue("2s") Duration syncInterval,
    @DefaultValue("1000") int syncBatch,
    @DefaultValue("true") boolean syncEnabled) {
}

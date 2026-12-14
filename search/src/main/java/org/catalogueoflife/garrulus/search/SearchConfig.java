package org.catalogueoflife.garrulus.search;

import co.elastic.clients.elasticsearch.ElasticsearchClient;
import co.elastic.clients.json.jackson.Jackson3JsonpMapper;
import co.elastic.clients.transport.rest5_client.Rest5ClientTransport;
import co.elastic.clients.transport.rest5_client.low_level.Rest5Client;
import java.net.URI;
import java.time.Duration;
import org.apache.hc.core5.util.Timeout;
import org.catalogueoflife.garrulus.search.doc.WorkDocLoader;
import org.catalogueoflife.garrulus.search.doc.WorkDocWriter;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;

/**
 * The Elasticsearch clients. They connect lazily: nothing here contacts Elasticsearch at start, so an app starts
 * without it. {@code searchClient} (socket timeout {@code garrulus.search.timeout}) is web's, {@code bulkClient}
 * ({@code bulk-timeout}) the indexer's; the connect timeout is 1 s for both.
 */
@Configuration
@EnableConfigurationProperties(SearchProperties.class)
@Import({WorkDocLoader.class, WorkDocWriter.class})
public class SearchConfig {

  static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(1);

  @Bean
  ElasticsearchClient searchClient(SearchProperties props) {
    return client(props, props.timeout());
  }

  @Bean
  ElasticsearchClient bulkClient(SearchProperties props) {
    return client(props, props.bulkTimeout());
  }

  static ElasticsearchClient client(SearchProperties props, Duration socketTimeout) {
    Rest5Client rest = Rest5Client.builder(props.esUrls().stream().map(URI::create).toList())
        .setConnectionConfigCallback(c -> c
            .setConnectTimeout(Timeout.of(CONNECT_TIMEOUT))
            .setSocketTimeout(Timeout.of(socketTimeout)))
        // the response timeout bounds the wait for an answer; the library's default is none
        .setRequestConfigCallback(r -> r.setResponseTimeout(Timeout.of(socketTimeout)))
        .build();
    return new ElasticsearchClient(new Rest5ClientTransport(rest, new Jackson3JsonpMapper()));
  }
}

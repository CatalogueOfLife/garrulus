package org.catalogueoflife.garrulus.indexer.search;

import co.elastic.clients.elasticsearch.ElasticsearchClient;
import org.catalogueoflife.garrulus.search.SearchProperties;
import org.catalogueoflife.garrulus.search.admin.SearchIndices;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** The index administration of the indexer: on the {@code bulkClient} (long timeout), guarded by the index prefix. */
@Configuration
class SearchIndicesConfig {

  @Bean
  SearchIndices searchIndices(@Qualifier("bulkClient") ElasticsearchClient client, SearchProperties props) {
    return new SearchIndices(client, props.index());
  }
}

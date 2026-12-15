package org.catalogueoflife.garrulus.web.search;

import co.elastic.clients.elasticsearch.ElasticsearchClient;
import java.time.Clock;
import org.catalogueoflife.garrulus.search.SearchProperties;
import org.catalogueoflife.garrulus.search.SearchSchema;
import org.catalogueoflife.garrulus.search.admin.SearchIndices;
import org.catalogueoflife.garrulus.search.query.JournalFacts;
import org.catalogueoflife.garrulus.search.query.WorkSearch;
import org.catalogueoflife.garrulus.store.search.SearchDocMapper;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * The public work search: {@link WorkSearch} on the alias of this build's schema version, through the client with the
 * short socket timeout. Nothing here contacts Elasticsearch at start.
 */
@Configuration
public class SearchBeans {

  /** Read again every minute by {@link JournalFactsRefresh}. */
  @Bean
  JournalFacts journalFacts(SearchDocMapper mapper) {
    return new JournalFacts(mapper, Clock.systemUTC());
  }

  @Bean
  WorkSearch workSearch(@Qualifier("searchClient") ElasticsearchClient client, JournalFacts facts,
      SearchProperties props) {
    return new WorkSearch(client, facts, SearchSchema.alias(props.index()));
  }

  /** Index sizes and node disks for the admin Index tab (reads only), on the client with the short socket timeout. */
  @Bean
  SearchIndices searchIndices(@Qualifier("searchClient") ElasticsearchClient client, SearchProperties props) {
    return new SearchIndices(client, props.index());
  }
}

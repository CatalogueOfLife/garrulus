package org.catalogueoflife.garrulus.search;

import static org.assertj.core.api.Assertions.assertThat;

import co.elastic.clients.elasticsearch.ElasticsearchClient;
import java.lang.reflect.Proxy;
import org.catalogueoflife.garrulus.search.test.EsTestContainer;
import org.catalogueoflife.garrulus.store.search.SearchDocMapper;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

class SearchConfigIT {

  @Test
  void clientReachesTheContainer() {
    new ApplicationContextRunner()
        .withUserConfiguration(SearchConfig.class)
        // WorkDocLoader needs the mapper, which a real app gets from its mapper scan
        .withBean(SearchDocMapper.class, () -> (SearchDocMapper) Proxy.newProxyInstance(
            getClass().getClassLoader(), new Class<?>[] {SearchDocMapper.class}, (proxy, method, args) -> null))
        .withPropertyValues("garrulus.search.es-urls=" + EsTestContainer.url())
        .run(ctx -> {
          assertThat(ctx).hasNotFailed();
          assertThat(ctx.getBean(SearchProperties.class).timeout()).hasSeconds(2);
          for (String bean : new String[] {"searchClient", "bulkClient"}) {
            ElasticsearchClient client = ctx.getBean(bean, ElasticsearchClient.class);
            assertThat(client.info().version().number()).isEqualTo("9.3.0");
          }
          ElasticsearchClient client = ctx.getBean("searchClient", ElasticsearchClient.class);
          String index = "garrulus-works-config-it";
          try (var definition = SearchSchema.indexDefinition()) {
            assertThat(client.indices().create(c -> c.index(index).withJson(definition)).acknowledged()).isTrue();
          } finally {
            client.indices().delete(d -> d.index(index).ignoreUnavailable(true));
          }
        });
  }
}

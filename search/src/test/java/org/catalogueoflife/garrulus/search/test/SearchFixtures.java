package org.catalogueoflife.garrulus.search.test;

import co.elastic.clients.elasticsearch.ElasticsearchClient;
import co.elastic.clients.elasticsearch.indices.GetIndexResponse;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.catalogueoflife.garrulus.search.SearchProperties;
import org.catalogueoflife.garrulus.search.SearchSchema;
import org.catalogueoflife.garrulus.search.doc.WorkDoc;
import org.catalogueoflife.garrulus.search.doc.WorkDocLoader;
import org.catalogueoflife.garrulus.search.doc.WorkDocWriter;
import org.catalogueoflife.garrulus.store.search.SearchDocMapper;
import org.springframework.context.ApplicationContext;

/**
 * Elasticsearch fixtures of the ITs, for any context that has the store's mappers, {@link WorkDocLoader},
 * {@link WorkDocWriter}, the {@code bulkClient} and {@link SearchProperties}.
 */
public final class SearchFixtures {

  private SearchFixtures() {
  }

  /**
   * Makes sure the alias of the test prefix points to an index (created, with refresh 1s, when missing), writes every
   * listed work and refreshes. The alias's name is {@link SearchSchema#alias}.
   */
  public static void indexAll(ApplicationContext ctx) {
    SearchProperties props = ctx.getBean(SearchProperties.class);
    ElasticsearchClient client = ctx.getBean("bulkClient", ElasticsearchClient.class);
    String alias = SearchSchema.alias(props.index());
    try {
      if (!client.indices().existsAlias(a -> a.name(alias)).value()) {
        createIndex(client, SearchSchema.newIndexName(props.index(), Instant.now()), alias);
      }
      SearchDocMapper mapper = ctx.getBean(SearchDocMapper.class);
      WorkDocLoader loader = ctx.getBean(WorkDocLoader.class);
      WorkDocWriter writer = ctx.getBean(WorkDocWriter.class);
      long after = 0;
      while (true) {
        List<Long> ids = mapper.listedIdsAfter(after, 500);
        if (ids.isEmpty()) break;
        Map<Long, WorkDoc> docs = loader.load(ids);
        var result = writer.write(client, alias, ids, docs, true);
        if (!result.rejected().isEmpty()) throw new IllegalStateException("documents rejected: " + result.rejected());
        after = ids.getLast();
      }
      client.indices().refresh(r -> r.index(alias));
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  /**
   * Creates an index with the definition of the works index and refresh 1s; with an alias when {@code alias} is not
   * null.
   */
  public static void createIndex(ElasticsearchClient client, String name, String alias) throws IOException {
    try (InputStream definition = SearchSchema.indexDefinition()) {
      client.indices().create(c -> {
        c.index(name).withJson(definition);
        if (alias != null) c.aliases(alias, a -> a);
        return c;
      });
    }
    client.indices().putSettings(s -> s.index(name).settings(i -> i.refreshInterval(t -> t.time("1s"))));
  }

  /** Deletes every index (and so every alias) under the test prefix and nothing else. */
  public static void reset(ApplicationContext ctx) {
    String prefix = ctx.getBean(SearchProperties.class).index();
    if (!prefix.startsWith("garrulus-test-")) throw new IllegalStateException("not a test prefix: " + prefix);
    ElasticsearchClient client = ctx.getBean("bulkClient", ElasticsearchClient.class);
    try {
      GetIndexResponse found = client.indices().get(g -> g.index(prefix + "-*").ignoreUnavailable(true)
          .allowNoIndices(true));
      for (String name : new ArrayList<>(found.indices().keySet())) {
        if (SearchSchema.ours(prefix, name)) client.indices().delete(d -> d.index(name).ignoreUnavailable(true));
      }
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }
}

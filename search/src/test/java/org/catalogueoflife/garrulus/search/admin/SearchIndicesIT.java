package org.catalogueoflife.garrulus.search.admin;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import co.elastic.clients.elasticsearch.ElasticsearchClient;
import co.elastic.clients.json.jackson.Jackson3JsonpMapper;
import co.elastic.clients.transport.rest5_client.Rest5ClientTransport;
import co.elastic.clients.transport.rest5_client.low_level.Rest5Client;
import java.io.IOException;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import org.catalogueoflife.garrulus.search.SearchProperties;
import org.catalogueoflife.garrulus.search.SearchSchema;
import org.catalogueoflife.garrulus.search.SearchUnavailableException;
import org.catalogueoflife.garrulus.search.test.AbstractSearchIT;
import org.catalogueoflife.garrulus.search.test.SearchFixtures;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.ApplicationContext;

class SearchIndicesIT extends AbstractSearchIT {

  @Autowired ApplicationContext ctx;
  @Autowired SearchProperties props;
  @Autowired @Qualifier("bulkClient") ElasticsearchClient client;

  private SearchIndices indices;
  private String a;
  private String b;

  @BeforeEach
  void setUp() {
    indices = new SearchIndices(client, props.index());
    Instant now = Instant.now();
    a = SearchSchema.newIndexName(props.index(), now);
    b = SearchSchema.newIndexName(props.index(), now.plusSeconds(1));
  }

  @AfterEach
  void reset() {
    SearchFixtures.reset(ctx);
  }

  @Test
  void createsWithTheDefinitionAndListsIndicesUnderThePrefix() throws IOException {
    indices.create(a, 2, Map.of());
    assertThat(indices.list()).containsExactly(a);
    var settings = client.indices().getSettings(s -> s.index(a)).get(a).settings().index();
    assertThat(settings.numberOfShards()).isEqualTo("2");
    assertThat(settings.numberOfReplicas()).isEqualTo("0");
    assertThat(settings.refreshInterval().time()).isEqualTo("-1");
    // the mapping of works-index.json is in place
    var mapping = client.indices().getMapping(m -> m.index(a)).get(a).mappings();
    assertThat(mapping.properties()).containsKey("names");

    indices.create(b, 1, Map.of());
    assertThat(indices.list()).containsExactly(a, b);
  }

  @Test
  void aSettingsOverrideIsAppliedOnTop() throws IOException {
    indices.create(a, 1, Map.of("index.mapping.nested_objects.limit", 1));
    var settings = client.indices().getSettings(s -> s.index(a)).get(a).settings().index();
    assertThat(settings.mapping().nestedObjects().limit()).isEqualTo(1L);
  }

  @Test
  void anAliasMovesInOneCallAndIsNeverOnBoth() throws IOException {
    String alias = SearchSchema.alias(props.index());
    indices.create(a, 1, Map.of());
    indices.create(b, 1, Map.of());
    assertThat(indices.aliasTarget(alias)).isNull();

    indices.moveAlias(alias, null, a);
    assertThat(indices.aliasTarget(alias)).isEqualTo(a);

    indices.moveAlias(alias, a, b);
    assertThat(indices.aliasTarget(alias)).isEqualTo(b);
    assertThat(client.indices().getAlias(g -> g.name(alias)).aliases().keySet()).containsExactly(b);
  }

  @Test
  void setsReplicasAndRefreshAndReadsStats() throws IOException {
    indices.create(a, 1, Map.of());
    indices.setReplicas(a, 1);
    indices.setRefresh(a, "1s");
    indices.refresh(a);
    var settings = client.indices().getSettings(s -> s.index(a)).get(a).settings().index();
    assertThat(settings.numberOfReplicas()).isEqualTo("1");
    assertThat(settings.refreshInterval().time()).isEqualTo("1s");

    // one node cannot hold the replica: yellow, so a short wait ends in the exception
    assertThatThrownBy(() -> indices.waitGreen(a, Duration.ofSeconds(2))).isInstanceOf(SearchUnavailableException.class);
    indices.setReplicas(a, 0);
    indices.waitGreen(a, Duration.ofSeconds(30));

    IndexStats stats = indices.stats(a);
    assertThat(stats.docs()).isZero();
    assertThat(stats.primaryBytes()).isNotNegative();
    assertThat(stats.totalBytes()).isGreaterThanOrEqualTo(stats.primaryBytes());
  }

  @Test
  void countsTheDocumentsOfAnIndexAndRefusesOtherNames() throws IOException {
    indices.create(a, 1, Map.of());
    assertThat(indices.count(a)).isZero();
    client.index(i -> i.index(a).id("1").document(Map.of("id", 1, "year", 2020)));
    indices.refresh(a);
    assertThat(indices.count(a)).isEqualTo(1);
    assertThatThrownBy(() -> indices.count("clbprod")).isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> indices.count(props.index() + "-*")).isInstanceOf(IllegalArgumentException.class);
  }

  @Test
  void deleteRemovesTheIndexAndIsIdempotent() {
    indices.create(a, 1, Map.of());
    indices.delete(a);
    assertThat(indices.list()).isEmpty();
    indices.delete(a);
  }

  @Test
  void refusesEveryNameOutsideThePrefixBeforeSendingAnything() {
    // a client that cannot connect: the refusal must come before any request
    ElasticsearchClient dead = new ElasticsearchClient(new Rest5ClientTransport(
        Rest5Client.builder(java.net.URI.create("http://127.0.0.1:1")).build(), new Jackson3JsonpMapper()));
    SearchIndices refusing = new SearchIndices(dead, props.index());
    assertThatThrownBy(() -> refusing.delete("clbprod")).isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> refusing.create("clbprod", 1, Map.of())).isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> refusing.aliasTarget("clbprod")).isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> refusing.moveAlias("clbprod", null, a)).isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> refusing.moveAlias(SearchSchema.alias(props.index()), "clbprod", a))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> refusing.moveAlias(SearchSchema.alias(props.index()), a, "clbprod"))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> refusing.setReplicas("clbprod", 1)).isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> refusing.setRefresh("clbprod", "1s")).isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> refusing.refresh("clbprod")).isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> refusing.waitGreen("clbprod", Duration.ofSeconds(1)))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> refusing.stats("clbprod")).isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> refusing.delete("garrulus-test")).isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> refusing.delete("*")).isInstanceOf(IllegalArgumentException.class);
    // a list or a wildcard under the prefix is still more than one name
    assertThatThrownBy(() -> refusing.delete("garrulus-works-a,clbprod")).isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> refusing.delete("garrulus-works-*")).isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> refusing.delete(props.index() + "-a,clbprod")).isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> refusing.delete(props.index() + "-*")).isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> refusing.aliasTarget(props.index() + "-a,clbprod"))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> refusing.stats(props.index() + "-*")).isInstanceOf(IllegalArgumentException.class);
  }

  @Test
  void refusesABlankOrUnplainPrefix() {
    assertThatThrownBy(() -> new SearchIndices(client, "")).isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> new SearchIndices(client, "  ")).isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> new SearchIndices(client, null)).isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> new SearchIndices(client, "garrulus,clbprod")).isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> new SearchIndices(client, "garrulus-*")).isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> new SearchIndices(client, "Garrulus")).isInstanceOf(IllegalArgumentException.class);
  }

  @Test
  void anUnreachableServerIsSearchUnavailable() {
    ElasticsearchClient dead = new ElasticsearchClient(new Rest5ClientTransport(
        Rest5Client.builder(java.net.URI.create("http://127.0.0.1:1")).build(), new Jackson3JsonpMapper()));
    SearchIndices unreachable = new SearchIndices(dead, props.index());
    assertThatThrownBy(unreachable::list).isInstanceOf(SearchUnavailableException.class);
    assertThatThrownBy(() -> unreachable.delete(a)).isInstanceOf(SearchUnavailableException.class);
  }

  @Test
  void readsTheNodeDisksAndTheWatermark() {
    indices.create(a, 1, Map.of());
    var disks = indices.nodeDisks();
    assertThat(disks).hasSize(1);
    NodeDisk node = disks.getFirst();
    assertThat(node.node()).isNotBlank();
    assertThat(node.totalBytes()).isPositive();
    assertThat(node.usedBytes()).isPositive();
    assertThat(node.availBytes()).isPositive();
    assertThat(node.shards()).isEqualTo(1);
    assertThat(indices.lowWatermark()).isEqualTo("85%");
  }
}

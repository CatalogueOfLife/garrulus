package org.catalogueoflife.garrulus.search.doc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import co.elastic.clients.elasticsearch.ElasticsearchClient;
import co.elastic.clients.json.jackson.Jackson3JsonpMapper;
import co.elastic.clients.transport.rest5_client.Rest5ClientTransport;
import co.elastic.clients.transport.rest5_client.low_level.Rest5Client;
import java.io.IOException;
import java.net.URI;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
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
import org.springframework.jdbc.core.JdbcTemplate;

class WorkDocWriterIT extends AbstractSearchIT {

  @Autowired ApplicationContext ctx;
  @Autowired JdbcTemplate jdbc;
  @Autowired WorkDocLoader loader;
  @Autowired WorkDocWriter writer;
  @Autowired SearchProperties props;
  @Autowired @Qualifier("bulkClient") ElasticsearchClient client;

  private String index;

  @BeforeEach
  void createIndex() throws IOException {
    // a stamp no other test uses: an index of this installation's form, which the reset deletes
    index = SearchSchema.newIndexName(props.index(), Instant.parse("2001-01-01T00:00:00Z"));
    SearchFixtures.createIndex(client, index, null);
  }

  @AfterEach
  void reset() {
    SearchFixtures.reset(ctx);
  }

  private static WorkDoc doc(long id, int names) {
    List<WorkDocNames> list = new java.util.ArrayList<>();
    for (int i = 0; i < names; i++) {
      list.add(new WorkDocNames("n" + i, List.of("a", "b"), "Insecta", true, true, false, false, true, List.of()));
    }
    return new WorkDoc(id, 7L, 2026, LocalDate.of(2026, 12, 1), Instant.parse("2026-12-01T10:00:00Z"), null,
        Instant.parse("2026-12-01T10:00:00Z"), List.of(), List.of(), false, true, null, List.of(), List.of(),
        "text", list, List.of());
  }

  private long count() throws IOException {
    client.indices().refresh(r -> r.index(index));
    return client.count(c -> c.index(index)).count();
  }

  @Test
  void indexesAndDeletes() throws IOException {
    var first = writer.write(client, index, List.of(1L, 2L), Map.of(1L, doc(1, 1), 2L, doc(2, 1)), false);
    assertThat(first.indexed()).isEqualTo(2);
    assertThat(first.deleted()).isZero();
    assertThat(first.rejected()).isEmpty();
    assertThat(count()).isEqualTo(2);

    // 2 has no document any more, 3 never had one: a delete of a missing document is no failure
    var second = writer.write(client, index, List.of(2L, 3L), Map.of(), false);
    assertThat(second.indexed()).isZero();
    assertThat(second.deleted()).isEqualTo(1);
    assertThat(second.rejected()).isEmpty();
    assertThat(count()).isEqualTo(1);
  }

  @Test
  void aRefusedDocumentIsRejectedAndTheOthersAreWritten() throws IOException {
    client.indices().putSettings(s -> s.index(index)
        .settings(i -> i.mapping(m -> m.nestedObjects(n -> n.limit(1L)))));
    var result = writer.write(client, index, List.of(1L, 2L), Map.of(1L, doc(1, 2), 2L, doc(2, 1)), false);
    assertThat(result.indexed()).isEqualTo(1);
    assertThat(result.rejected()).containsOnlyKeys(1L);
    assertThat(result.rejected().get(1L)).containsIgnoringCase("nested");
    assertThat(count()).isEqualTo(1);
  }

  @Test
  void aMissingAliasMakesTheWriteUnavailable() throws IOException {
    // an index of that name is no alias, and a name that does not exist would be created without require_alias
    assertThatThrownBy(() -> writer.write(client, index, List.of(1L), Map.of(1L, doc(1, 1)), true))
        .isInstanceOf(SearchUnavailableException.class);
    String missing = props.index() + "-v1-missing";
    assertThatThrownBy(() -> writer.write(client, missing, List.of(1L), Map.of(1L, doc(1, 1)), true))
        .isInstanceOf(SearchUnavailableException.class);
    assertThat(client.indices().exists(e -> e.index(missing)).value()).isFalse();
  }

  @Test
  void aRequestThatFailsAsAWholeIsUnavailable() {
    ElasticsearchClient dead = new ElasticsearchClient(new Rest5ClientTransport(
        Rest5Client.builder(List.of(URI.create("http://127.0.0.1:1"))).build(), new Jackson3JsonpMapper()));
    assertThatThrownBy(() -> writer.write(dead, index, List.of(1L), Map.of(1L, doc(1, 1)), false))
        .isInstanceOf(SearchUnavailableException.class);
  }

  @Test
  void aFullDocumentFromPostgresFitsTheStrictMapping() throws IOException {
    long work = DocFixtures.work(jdbc, "INDEXED", "Zoo title", "English", "<jats:p>abstract</jats:p>", null);
    long name = DocFixtures.nameString(jdbc, "BINOMIAL");
    DocFixtures.workName(jdbc, work, name, 1, true, true, false, false, true, "{SP_NOV}");
    DocFixtures.mention(jdbc, work, name, "SP_NOV");
    DocFixtures.identifier(jdbc, work, "DOI", "10.1/strict");
    jdbc.update("UPDATE work SET has_acts = true, has_names = true, language = 'en' WHERE id = ?", work);

    var docs = loader.load(List.of(work));
    var result = writer.write(client, index, List.of(work), docs, false);
    assertThat(result.rejected()).isEmpty();
    assertThat(result.indexed()).isEqualTo(1);
    client.indices().refresh(r -> r.index(index));
    // the mapping has no _source: the doc is found by a search on each kind of field
    long found = client.search(s -> s.index(index).size(0).trackTotalHits(t -> t.enabled(true)).query(q -> q.bool(b -> b
        .filter(f -> f.term(t -> t.field("id").value(work)))
        .filter(f -> f.term(t -> t.field("language").value("en")))
        .filter(f -> f.range(r -> r.date(d -> d.field("listDate").gte("2026-12-01").lte("2026-12-01"))))
        .filter(f -> f.match(m -> m.field("text").query("zoo")))
        .filter(f -> f.nested(n -> n.path("names").query(nq -> nq.bool(nb -> nb
            .filter(x -> x.term(t -> t.field("names.name").value(Long.toString(name))))
            .filter(x -> x.term(t -> t.field("names.abstract").value(true))))))))), Void.class)
        .hits().total().value();
    assertThat(found).isEqualTo(1);
  }

  @Test
  void indexAllWritesEveryListedWorkIntoTheAlias() throws IOException {
    long work = DocFixtures.work(jdbc, "INDEXED", "Fixture work", null, null, null);
    SearchFixtures.indexAll(ctx);
    String alias = SearchSchema.alias(props.index());
    assertThat(client.count(c -> c.index(alias).query(q -> q.term(t -> t.field("id").value(work)))).count())
        .isEqualTo(1);
    SearchFixtures.reset(ctx);
    assertThat(client.indices().existsAlias(a -> a.name(alias)).value()).isFalse();
  }
}

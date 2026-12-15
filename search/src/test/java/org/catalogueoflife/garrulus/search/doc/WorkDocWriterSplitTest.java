package org.catalogueoflife.garrulus.search.doc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import co.elastic.clients.elasticsearch.ElasticsearchClient;
import co.elastic.clients.elasticsearch._types.ElasticsearchException;
import co.elastic.clients.elasticsearch._types.ErrorResponse;
import co.elastic.clients.elasticsearch.core.BulkRequest;
import co.elastic.clients.elasticsearch.core.BulkResponse;
import co.elastic.clients.elasticsearch.core.bulk.BulkOperation;
import co.elastic.clients.elasticsearch.core.bulk.BulkResponseItem;
import co.elastic.clients.elasticsearch.core.bulk.OperationType;
import co.elastic.clients.json.JsonpMapper;
import co.elastic.clients.json.NdJsonpSerializable;
import co.elastic.clients.json.jackson.Jackson3JsonpMapper;
import co.elastic.clients.transport.ElasticsearchTransport;
import co.elastic.clients.transport.Endpoint;
import co.elastic.clients.transport.TransportException;
import co.elastic.clients.transport.TransportOptions;
import co.elastic.clients.transport.http.TransportHttpClient;
import co.elastic.clients.transport.rest5_client.Rest5ClientOptions;
import co.elastic.clients.util.BinaryData;
import java.io.IOException;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import org.catalogueoflife.garrulus.search.SearchUnavailableException;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;

/**
 * A write is sent in bulks that stay under {@link WorkDocWriter#MAX_BULK_BYTES}, so no request passes Elasticsearch's
 * {@code http.max_content_length}; a 413 all the same splits the bulk, and refuses a document that is too large alone.
 * Against a fake transport that records the requests it is sent.
 */
class WorkDocWriterSplitTest {

  private static final JsonpMapper MAPPER = new Jackson3JsonpMapper();

  /** Answers every bulk as written, or with a 413 when it is over {@code refuseOver} bytes; records what it got. */
  static class FakeTransport implements ElasticsearchTransport {
    final List<Long> bytes = new ArrayList<>();
    final List<List<String>> ids = new ArrayList<>();
    long refuseOver = Long.MAX_VALUE;
    /** A 413 without a JSON body (the transport's own exception) instead of an Elasticsearch error. */
    boolean bare;

    @Override
    @SuppressWarnings("unchecked")
    public <Q, R, E> R performRequest(Q request, Endpoint<Q, R, E> endpoint, @Nullable TransportOptions options)
        throws IOException {
      BulkRequest bulk = (BulkRequest) request;
      long size = ndJsonBytes(bulk);
      List<String> got = bulk.operations().stream().map(o -> o.isIndex() ? o.index().id() : o.delete().id()).toList();
      if (size > refuseOver) {
        if (bare) throw new TransportException(new Status413(), "Request failed with status code '413'", "es/bulk");
        throw new ElasticsearchException("es/bulk", ErrorResponse.of(e -> e.status(413)
            .error(c -> c.type("request_entity_too_large").reason("too long"))));
      }
      bytes.add(size);
      ids.add(got);
      List<BulkResponseItem> items = new ArrayList<>();
      for (BulkOperation o : bulk.operations()) {
        boolean index = o.isIndex();
        String id = index ? o.index().id() : o.delete().id();
        items.add(BulkResponseItem.of(i -> i.operationType(index ? OperationType.Index : OperationType.Delete)
            .index("garrulus-works-v1-x").id(id).status(index ? 201 : 200).result(index ? "created" : "deleted")));
      }
      return (R) BulkResponse.of(b -> b.errors(false).took(1).items(items));
    }

    @Override
    public <Q, R, E> CompletableFuture<R> performRequestAsync(Q request, Endpoint<Q, R, E> endpoint,
        @Nullable TransportOptions options) {
      throw new UnsupportedOperationException();
    }

    @Override
    public JsonpMapper jsonpMapper() {
      return MAPPER;
    }

    @Override
    public TransportOptions options() {
      return Rest5ClientOptions.of(null);
    }

    @Override
    public void close() {
    }
  }

  /** The bytes of the request body the real transport sends: every line of the ndjson and its line end. */
  static long ndJsonBytes(NdJsonpSerializable value) throws IOException {
    long n = 0;
    Iterator<?> it = value._serializables();
    while (it.hasNext()) {
      Object item = it.next();
      if (item == null) continue;
      if (item instanceof NdJsonpSerializable nd && item != value) {
        n += ndJsonBytes(nd);
      } else {
        n += BinaryData.of(item, MAPPER).size() + 1;
      }
    }
    return n;
  }

  /** The answer the transport wraps in a {@link TransportException}: a 413 without a body. */
  static final class Status413 implements TransportHttpClient.Response {
    @Override
    public TransportHttpClient.@Nullable Node node() {
      return null;
    }

    @Override
    public int statusCode() {
      return 413;
    }

    @Override
    public @Nullable String header(String name) {
      return null;
    }

    @Override
    public List<String> headers(String name) {
      return List.of();
    }

    @Override
    public @Nullable BinaryData body() {
      return null;
    }

    @Override
    public @Nullable Object originalResponse() {
      return null;
    }

    @Override
    public void close() {
    }
  }

  private final WorkDocWriter writer = new WorkDocWriter();
  private final FakeTransport transport = new FakeTransport();
  private final ElasticsearchClient client = new ElasticsearchClient(transport);

  /** A document with {@code names} names: about 150 bytes each. */
  private static WorkDoc doc(long id, int names) {
    List<WorkDocNames> list = new ArrayList<>();
    for (int i = 0; i < names; i++) {
      list.add(new WorkDocNames(Long.toString(1_000_000L + i), List.of("taxon-" + i, "genus-" + i, "family-" + i),
          "Insecta", false, true, false, false, true, List.of()));
    }
    return new WorkDoc(id, 7L, 2026, LocalDate.of(2026, 12, 1), Instant.parse("2026-12-01T10:00:00Z"), null,
        Instant.parse("2026-12-01T10:00:00Z"), List.of(), List.of(), false, true, null, List.of(), List.of(),
        "text", list, List.of());
  }

  private static long size(WorkDoc doc) {
    return BinaryData.of(doc, MAPPER).size();
  }

  @Test
  void aWriteLargerThanTheCapGoesInSeveralBulksEachUnderIt() {
    // 120 works of about 230 KB: about 27 MB in all
    Map<Long, WorkDoc> docs = new LinkedHashMap<>();
    for (long id = 1; id <= 120; id++) docs.put(id, doc(id, 1500));
    List<Long> ids = new ArrayList<>(docs.keySet());
    ids.add(999L); // not listed: a delete

    var result = writer.write(client, "garrulus-works-v1", ids, docs, true);

    assertThat(result.indexed()).isEqualTo(120);
    assertThat(result.deleted()).isEqualTo(1);
    assertThat(result.rejected()).isEmpty();
    assertThat(transport.bytes).hasSizeGreaterThanOrEqualTo(2)
        .allSatisfy(b -> assertThat(b).isLessThanOrEqualTo(WorkDocWriter.MAX_BULK_BYTES));
    // every work once, in the order given
    assertThat(transport.ids.stream().flatMap(List::stream).toList())
        .isEqualTo(ids.stream().map(String::valueOf).toList());
  }

  @Test
  void aSmallWriteIsOneBulk() {
    var result = writer.write(client, "garrulus-works-v1", List.of(1L, 2L, 3L), Map.of(1L, doc(1, 3), 2L, doc(2, 3)),
        true);
    assertThat(result.indexed()).isEqualTo(2);
    assertThat(transport.ids).containsExactly(List.of("1", "2", "3"));
  }

  @Test
  void aDocumentOverTheCapGoesAlone() {
    long cap = 4 * size(doc(1, 20));
    Map<Long, WorkDoc> docs = new LinkedHashMap<>();
    docs.put(1L, doc(1, 20));
    docs.put(2L, doc(2, 20));
    docs.put(3L, doc(3, 200)); // larger than the cap by itself
    docs.put(4L, doc(4, 20));
    docs.put(5L, doc(5, 20));

    var result = writer.write(client, "garrulus-works-v1", List.copyOf(docs.keySet()), docs, true, cap);

    assertThat(result.indexed()).isEqualTo(5);
    assertThat(transport.ids).containsExactly(List.of("1", "2"), List.of("3"), List.of("4", "5"));
    for (int i = 0; i < transport.ids.size(); i++) {
      if (!transport.ids.get(i).equals(List.of("3"))) assertThat(transport.bytes.get(i)).isLessThanOrEqualTo(cap);
    }
  }

  @Test
  void a413SplitsTheBulkInHalvesUntilItPasses() {
    Map<Long, WorkDoc> docs = new LinkedHashMap<>();
    for (long id = 1; id <= 8; id++) docs.put(id, doc(id, 20));
    // Elasticsearch takes less than the cap: about two documents a request
    transport.refuseOver = 2 * size(doc(1, 20)) + 200;

    var result = writer.write(client, "garrulus-works-v1", List.copyOf(docs.keySet()), docs, true);

    assertThat(result.indexed()).isEqualTo(8);
    assertThat(result.rejected()).isEmpty();
    assertThat(transport.ids).containsExactly(List.of("1", "2"), List.of("3", "4"), List.of("5", "6"),
        List.of("7", "8"));
  }

  @Test
  void a413OnOneDocumentRefusesThatWorkAndWritesTheOthers() {
    Map<Long, WorkDoc> docs = new LinkedHashMap<>();
    docs.put(1L, doc(1, 5));
    docs.put(2L, doc(2, 400));
    docs.put(3L, doc(3, 5));
    transport.refuseOver = size(doc(2, 400)) / 2;

    var result = writer.write(client, "garrulus-works-v1", List.copyOf(docs.keySet()), docs, true);

    assertThat(result.indexed()).isEqualTo(2);
    assertThat(result.rejected()).containsOnlyKeys(2L);
    assertThat(result.rejected().get(2L)).contains("413");
    assertThat(transport.ids.stream().flatMap(List::stream).toList()).containsExactly("1", "3");
  }

  @Test
  void a413WithoutABodyIsTreatedTheSame() {
    Map<Long, WorkDoc> docs = new LinkedHashMap<>();
    docs.put(1L, doc(1, 5));
    docs.put(2L, doc(2, 400));
    transport.refuseOver = size(doc(2, 400)) / 2;
    transport.bare = true;

    var result = writer.write(client, "garrulus-works-v1", List.copyOf(docs.keySet()), docs, true);

    assertThat(result.indexed()).isEqualTo(1);
    assertThat(result.rejected()).containsOnlyKeys(2L);
  }

  @Test
  void anotherFailedRequestStaysUnavailable() {
    ElasticsearchClient failing = new ElasticsearchClient(new FakeTransport() {
      @Override
      public <Q, R, E> R performRequest(Q request, Endpoint<Q, R, E> endpoint, @Nullable TransportOptions options)
          throws IOException {
        throw new IOException("connection refused");
      }
    });
    assertThatThrownBy(() -> writer.write(failing, "garrulus-works-v1", List.of(1L), Map.of(1L, doc(1, 1)), true))
        .isInstanceOf(SearchUnavailableException.class);
  }
}

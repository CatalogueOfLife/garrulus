package org.catalogueoflife.garrulus.search.doc;

import co.elastic.clients.elasticsearch.ElasticsearchClient;
import co.elastic.clients.elasticsearch._types.ElasticsearchException;
import co.elastic.clients.elasticsearch.core.BulkResponse;
import co.elastic.clients.elasticsearch.core.bulk.BulkOperation;
import co.elastic.clients.elasticsearch.core.bulk.BulkResponseItem;
import co.elastic.clients.elasticsearch.core.bulk.OperationType;
import co.elastic.clients.json.JsonpMapper;
import co.elastic.clients.transport.TransportException;
import co.elastic.clients.util.BinaryData;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.catalogueoflife.garrulus.search.SearchUnavailableException;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Component;

/**
 * Writes documents to an index or alias in bulk requests of at most {@link #MAX_BULK_BYTES}; stateless, the client is a
 * parameter.
 */
@Component
public class WorkDocWriter {

  /**
   * The most one bulk request carries, well below Elasticsearch's {@code http.max_content_length} (100 MB by default):
   * one work with 16,000 names is about 5 MB, a rebuild batch of 10,000 works may be far more than the limit.
   */
  static final long MAX_BULK_BYTES = 16L * 1024 * 1024;
  /** What an operation adds to its document: the action line ({@code {"index":{"_id":"…"}}}) and the line ends. */
  static final int OPERATION_BYTES = 64;
  /** Request Entity Too Large: the bulk was over the cluster's {@code http.max_content_length}. */
  private static final int TOO_LARGE = 413;

  /**
   * @param indexed  documents written
   * @param deleted  documents that existed and were deleted
   * @param rejected work id to Elasticsearch's reason, for each item it refused
   */
  public record WriteResult(int indexed, int deleted, Map<Long, String> rejected) {

    WriteResult plus(WriteResult o) {
      Map<Long, String> all = new LinkedHashMap<>(rejected);
      all.putAll(o.rejected);
      return new WriteResult(indexed + o.indexed, deleted + o.deleted, all);
    }
  }

  /** One operation of a write, with the bytes it adds to a request. */
  private record Op(long workId, BulkOperation operation, long bytes) {}

  /**
   * Writes {@code ids}: a work with a document in {@code docs} is indexed, one without is deleted (deleting a document
   * that is not there is no failure). With {@code requireAlias} the target must be an alias (a request to a missing one
   * is refused item by item instead of creating an index of that name).
   *
   * <p>The operations go in the order of {@code ids}, in bulk requests that each stay under {@link #MAX_BULK_BYTES} (the
   * documents are serialized once, to measure them, and sent as they are); a document larger than that goes alone.
   * A request Elasticsearch still refuses as too large (413) is split in half and each half sent again; a single
   * document refused so is {@code rejected} like any document Elasticsearch refuses for itself (a 4xx such as the
   * nested-objects limit): it will be refused again.
   *
   * @throws SearchUnavailableException when a request fails as a whole (unreachable, a timeout, 429 or a 5xx) or
   *     an item fails for a reason that a later try can cure: status 429 or 5xx (thread pool full, shard not started)
   *     or a missing index or alias. Nothing is lost by sending the whole write again (the requests before the failing
   *     one were written; every operation is a full index or delete).
   */
  public WriteResult write(ElasticsearchClient client, String target, Collection<Long> ids, Map<Long, WorkDoc> docs,
      boolean requireAlias) {
    return write(client, target, ids, docs, requireAlias, MAX_BULK_BYTES);
  }

  /** {@link #write} with another cap per request (tests). */
  WriteResult write(ElasticsearchClient client, String target, Collection<Long> ids, Map<Long, WorkDoc> docs,
      boolean requireAlias, long maxBytes) {
    WriteResult total = new WriteResult(0, 0, Map.of());
    if (ids.isEmpty()) return total;
    JsonpMapper mapper = client._jsonpMapper();
    List<Op> chunk = new ArrayList<>();
    long bytes = 0;
    for (Long id : ids) {
      Op op = op(id, docs.get(id), mapper);
      if (!chunk.isEmpty() && bytes + op.bytes() > maxBytes) {
        total = total.plus(send(client, target, chunk, requireAlias));
        chunk = new ArrayList<>();
        bytes = 0;
      }
      chunk.add(op);
      bytes += op.bytes();
    }
    return total.plus(send(client, target, chunk, requireAlias));
  }

  private static Op op(long id, @Nullable WorkDoc doc, JsonpMapper mapper) {
    String docId = Long.toString(id);
    if (doc == null) return new Op(id, BulkOperation.of(o -> o.delete(d -> d.id(docId))), OPERATION_BYTES);
    // serialized here, once: the transport sends BinaryData as it is
    BinaryData json = BinaryData.of(doc, mapper);
    return new Op(id, BulkOperation.of(o -> o.index(i -> i.id(docId).document(json))), json.size() + OPERATION_BYTES);
  }

  /** One bulk request; a 413 splits it, see {@link #write}. */
  private static WriteResult send(ElasticsearchClient client, String target, List<Op> chunk, boolean requireAlias) {
    List<BulkOperation> operations = chunk.stream().map(Op::operation).toList();
    BulkResponse response;
    try {
      response = client.bulk(b -> b.index(target).requireAlias(requireAlias).operations(operations));
    } catch (ElasticsearchException | IOException e) {
      if (status(e) == TOO_LARGE) {
        if (chunk.size() == 1) {
          return new WriteResult(0, 0, Map.of(chunk.getFirst().workId(),
              "the document is too large for one request (HTTP 413, http.max_content_length)"));
        }
        int half = chunk.size() / 2;
        return send(client, target, chunk.subList(0, half), requireAlias)
            .plus(send(client, target, chunk.subList(half, chunk.size()), requireAlias));
      }
      if (e instanceof ElasticsearchException es) {
        if (es.status() == 429 || es.status() >= 500) {
          throw new SearchUnavailableException("search is unavailable: bulk write refused with " + es.status(), es);
        }
        throw es;
      }
      throw new SearchUnavailableException("search is unavailable: " + e.getMessage(), e);
    }
    return summarise(response.items());
  }

  /** The HTTP status of a failed request: Elasticsearch's error, or the transport's for an answer without one. */
  static int status(Throwable e) {
    for (Throwable t = e; t != null; t = t.getCause()) {
      if (t instanceof ElasticsearchException es) return es.status();
      if (t instanceof TransportException te) return te.statusCode();
      if (t.getCause() == t) break;
    }
    return -1;
  }

  /** Counts the items of a bulk answer; the classification of failures is described on {@link #write}. */
  static WriteResult summarise(List<BulkResponseItem> items) {
    int indexed = 0;
    int deleted = 0;
    Map<Long, String> rejected = new LinkedHashMap<>();
    for (BulkResponseItem item : items) {
      boolean delete = item.operationType() == OperationType.Delete;
      if (item.error() != null) {
        if (unavailable(item)) {
          // every operation is a full index or delete, so the caller can send the whole batch again
          throw new SearchUnavailableException("search is unavailable: " + item.error().type() + " (status "
              + item.status() + ") for work " + item.id() + ": " + reason(item));
        }
        rejected.put(Long.valueOf(item.id()), reason(item));
      } else if (delete) {
        if ("deleted".equals(item.result())) deleted++;
      } else {
        indexed++;
      }
    }
    return new WriteResult(indexed, deleted, rejected);
  }

  /** Back-pressure (429), a server error (5xx) or a missing index or alias: retrying the batch can succeed. */
  private static boolean unavailable(BulkResponseItem item) {
    return item.status() == 429 || item.status() >= 500 || "index_not_found_exception".equals(item.error().type());
  }

  private static String reason(BulkResponseItem item) {
    var error = item.error();
    String reason = error.reason();
    return reason != null ? reason : error.type();
  }
}

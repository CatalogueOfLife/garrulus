package org.catalogueoflife.garrulus.search.doc;

import co.elastic.clients.elasticsearch.ElasticsearchClient;
import co.elastic.clients.elasticsearch._types.ElasticsearchException;
import co.elastic.clients.elasticsearch.core.BulkResponse;
import co.elastic.clients.elasticsearch.core.bulk.BulkOperation;
import co.elastic.clients.elasticsearch.core.bulk.BulkResponseItem;
import co.elastic.clients.elasticsearch.core.bulk.OperationType;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.catalogueoflife.garrulus.search.SearchUnavailableException;
import org.springframework.stereotype.Component;

/** Writes documents to an index or alias with one bulk request; stateless, the client is a parameter. */
@Component
public class WorkDocWriter {

  /**
   * @param indexed  documents written
   * @param deleted  documents that existed and were deleted
   * @param rejected work id to Elasticsearch's reason, for each item it refused
   */
  public record WriteResult(int indexed, int deleted, Map<Long, String> rejected) {}

  /**
   * One bulk request for {@code ids}: a work with a document in {@code docs} is indexed, one without is deleted
   * (deleting a document that is not there is no failure). With {@code requireAlias} the target must be an alias
   * (a request to a missing one is refused item by item instead of creating an index of that name).
   *
   * Items Elasticsearch refuses for the document itself (a 4xx such as the nested-objects limit) are returned in
   * {@code rejected}; they will be refused again.
   *
   * @throws SearchUnavailableException when the request fails as a whole (unreachable, a timeout, 429 or a 5xx) or
   *     an item fails for a reason that a later try can cure: status 429 or 5xx (thread pool full, shard not started)
   *     or a missing index or alias. Nothing is lost by sending the whole batch again.
   */
  public WriteResult write(ElasticsearchClient client, String target, Collection<Long> ids, Map<Long, WorkDoc> docs,
      boolean requireAlias) {
    if (ids.isEmpty()) return new WriteResult(0, 0, Map.of());
    List<BulkOperation> operations = new ArrayList<>(ids.size());
    for (Long id : ids) {
      WorkDoc doc = docs.get(id);
      String docId = Long.toString(id);
      operations.add(doc != null
          ? BulkOperation.of(o -> o.index(i -> i.id(docId).document(doc)))
          : BulkOperation.of(o -> o.delete(d -> d.id(docId))));
    }
    BulkResponse response;
    try {
      response = client.bulk(b -> b.index(target).requireAlias(requireAlias).operations(operations));
    } catch (ElasticsearchException e) {
      if (e.status() == 429 || e.status() >= 500) {
        throw new SearchUnavailableException("search is unavailable: bulk write refused with " + e.status(), e);
      }
      throw e;
    } catch (IOException e) {
      throw new SearchUnavailableException("search is unavailable: " + e.getMessage(), e);
    }

    return summarise(response.items());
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

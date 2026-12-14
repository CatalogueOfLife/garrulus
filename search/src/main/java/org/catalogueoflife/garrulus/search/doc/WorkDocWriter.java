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
   * @throws SearchUnavailableException when the request as a whole fails: unreachable, a timeout, 429 or a 5xx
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

    int indexed = 0;
    int deleted = 0;
    Map<Long, String> rejected = new LinkedHashMap<>();
    for (BulkResponseItem item : response.items()) {
      boolean delete = item.operationType() == OperationType.Delete;
      if (item.error() != null) {
        rejected.put(Long.valueOf(item.id()), reason(item));
      } else if (delete) {
        if ("deleted".equals(item.result())) deleted++;
      } else {
        indexed++;
      }
    }
    return new WriteResult(indexed, deleted, rejected);
  }

  private static String reason(BulkResponseItem item) {
    var error = item.error();
    String reason = error.reason();
    return reason != null ? reason : error.type();
  }
}

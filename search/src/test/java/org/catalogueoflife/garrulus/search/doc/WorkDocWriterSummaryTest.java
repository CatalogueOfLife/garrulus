package org.catalogueoflife.garrulus.search.doc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import co.elastic.clients.elasticsearch.core.bulk.BulkResponseItem;
import co.elastic.clients.elasticsearch.core.bulk.OperationType;
import java.util.List;
import org.catalogueoflife.garrulus.search.SearchUnavailableException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** How the items of a bulk answer are classified: written, unavailable (retry the batch) or rejected (permanent). */
class WorkDocWriterSummaryTest {

  private static BulkResponseItem item(OperationType op, long id, int status, String result, String errorType,
      String reason) {
    return BulkResponseItem.of(b -> {
      b.operationType(op).index("garrulus-works-v1-x").id(Long.toString(id)).status(status);
      if (result != null) b.result(result);
      if (errorType != null) b.error(e -> e.type(errorType).reason(reason));
      return b;
    });
  }

  @Test
  void countsWrittenAndDeletedAndTreatsAMissingDeleteAsNoFailure() {
    var result = WorkDocWriter.summarise(List.of(
        item(OperationType.Index, 1, 201, "created", null, null),
        item(OperationType.Index, 2, 200, "updated", null, null),
        item(OperationType.Delete, 3, 200, "deleted", null, null),
        item(OperationType.Delete, 4, 404, "not_found", null, null)));
    assertThat(result.indexed()).isEqualTo(2);
    assertThat(result.deleted()).isEqualTo(1);
    assertThat(result.rejected()).isEmpty();
  }

  @Test
  void aDocumentErrorIsRejectedForGood() {
    var result = WorkDocWriter.summarise(List.of(
        item(OperationType.Index, 1, 201, "created", null, null),
        item(OperationType.Index, 2, 400, null, "document_parsing_exception", "nested limit exceeded")));
    assertThat(result.indexed()).isEqualTo(1);
    assertThat(result.rejected()).containsOnlyKeys(2L);
    assertThat(result.rejected().get(2L)).contains("nested limit");
  }

  @ParameterizedTest
  @CsvSource({
      "429, es_rejected_execution_exception",
      "503, unavailable_shards_exception",
      "500, exception",
      "504, process_cluster_event_timeout_exception",
      "404, index_not_found_exception",
      "400, index_not_found_exception"})
  void transientItemErrorsMakeTheWriteUnavailable(int status, String type) {
    var items = List.of(
        item(OperationType.Index, 1, 201, "created", null, null),
        item(OperationType.Index, 2, status, null, type, "reason of " + type));
    assertThatThrownBy(() -> WorkDocWriter.summarise(items))
        .isInstanceOf(SearchUnavailableException.class)
        .hasMessageContaining(type);
  }
}

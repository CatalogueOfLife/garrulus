package org.catalogueoflife.garrulus.search.query;

import static org.assertj.core.api.Assertions.assertThat;

import co.elastic.clients.elasticsearch._types.FieldValue;
import co.elastic.clients.elasticsearch._types.query_dsl.Query;
import java.util.List;
import org.catalogueoflife.garrulus.store.search.JournalFactRow;
import org.catalogueoflife.garrulus.store.search.WorkFilter;
import org.junit.jupiter.api.Test;

class FilterQueriesTest {

  private static JournalFactRow row(long id, String... collections) {
    return new JournalFactRow(id, null, List.of(), null, null, List.of(collections));
  }

  private static FilterQueries queries(JournalFactRow... rows) {
    return new FilterQueries(new JournalFacts(() -> List.of(rows), new MutableClock()));
  }

  @Test
  void collectionExpandsToMembers() {
    var q = queries(row(1, "zobodat"), row(2, "zobodat", "springer"), row(3, "springer"), row(4))
        .collection(WorkFilter.builder().collection("zobodat").build());
    assertThat(q).isNotNull();
    assertThat(q.isTerms()).isTrue();
    assertThat(q.terms().field()).isEqualTo("source");
    assertThat(q.terms().terms().value().stream().map(FieldValue::stringValue)).containsExactly("1", "2");
  }

  @Test
  void collectionWithoutMembersMatchesNothing() {
    var fq = queries(row(1, "springer"), row(2));
    assertThat(fq.collection(WorkFilter.builder().collection("zobodat").build()).isMatchNone()).isTrue();
    assertThat(fq.of(WorkFilter.builder().collection("zobodat").build()).isMatchNone()).isTrue();
  }

  @Test
  void noCollectionNoClause() {
    assertThat(queries(row(1, "zobodat")).collection(WorkFilter.builder().build())).isNull();
  }
}

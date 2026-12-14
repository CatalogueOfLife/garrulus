package org.catalogueoflife.garrulus.indexer.search;

import static org.assertj.core.api.Assertions.assertThat;

import co.elastic.clients.elasticsearch._types.ElasticsearchException;
import co.elastic.clients.elasticsearch._types.ErrorCause;
import co.elastic.clients.elasticsearch._types.ErrorResponse;
import co.elastic.clients.transport.TransportException;
import java.io.IOException;
import java.net.ConnectException;
import org.catalogueoflife.garrulus.search.SearchUnavailableException;
import org.junit.jupiter.api.Test;

class SearchOutcomeTest {

  private static ElasticsearchException es(int status) {
    return new ElasticsearchException("endpoint", ErrorResponse.of(r -> r.status(status)
        .error(ErrorCause.of(c -> c.type("t").reason("r")))));
  }

  @Test
  void aConnectionFailureIsAnOutage() {
    assertThat(SearchOutcome.of(new SearchUnavailableException("down", new ConnectException("refused"))))
        .isEqualTo(SearchOutcome.OUTAGE);
    assertThat(SearchOutcome.of(new SearchUnavailableException("down", new IOException("timeout"))))
        .isEqualTo(SearchOutcome.OUTAGE);
  }

  @Test
  void gatewayAndUnavailableStatusesAreOutages() {
    for (int status : new int[] {502, 503, 504}) {
      assertThat(SearchOutcome.of(new SearchUnavailableException("x", es(status)))).as("" + status)
          .isEqualTo(SearchOutcome.OUTAGE);
    }
  }

  @Test
  void backPressureAServerErrorAndARefusedRequestAreAnswers() {
    for (int status : new int[] {429, 500, 501}) {
      assertThat(SearchOutcome.of(new SearchUnavailableException("x", es(status)))).as("" + status)
          .isEqualTo(SearchOutcome.ANSWERED);
    }
    assertThat(SearchOutcome.of(es(400))).isEqualTo(SearchOutcome.ANSWERED);
    assertThat(SearchOutcome.of(es(404))).isEqualTo(SearchOutcome.ANSWERED);
    // an item error: the HTTP answer was 200, no cause
    assertThat(SearchOutcome.of(new SearchUnavailableException("item refused with 429"))).isEqualTo(SearchOutcome.ANSWERED);
  }

  @Test
  void somethingElseSaysNothingAboutTheService() {
    assertThat(SearchOutcome.of(new IllegalStateException("bug"))).isEqualTo(SearchOutcome.NONE);
    assertThat(SearchOutcome.of(new IllegalStateException("bug", new IllegalArgumentException())))
        .isEqualTo(SearchOutcome.NONE);
  }
}

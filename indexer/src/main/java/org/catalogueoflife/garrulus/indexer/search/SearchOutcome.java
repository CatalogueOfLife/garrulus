package org.catalogueoflife.garrulus.indexer.search;

import co.elastic.clients.elasticsearch._types.ElasticsearchException;
import co.elastic.clients.transport.rest5_client.low_level.ResponseException;
import java.io.IOException;
import org.catalogueoflife.garrulus.indexer.service.Permit;
import org.catalogueoflife.garrulus.search.SearchUnavailableException;

/**
 * What a failed write to Elasticsearch says to the service register ({@link Permit}'s contract, ADR-0015): only an
 * outage is a failure, that is a connection failure before the status line (an {@link IOException} somewhere in the
 * cause chain) or an answer whose status is 502, 503 or 504 ({@link Permit#failureStatus}), as an
 * {@link ElasticsearchException} or the low-level client's {@link ResponseException}.
 * Every other answer is {@link #ANSWERED}: a 429 (back-pressure), a plain 500, a 4xx that is re-thrown, and a bulk
 * item error (the HTTP answer was 200 and the {@link SearchUnavailableException} has no cause). Anything else (a
 * programming error in building the request, say) says nothing about the service: {@link #NONE}.
 */
enum SearchOutcome {
  /** An outage: {@code Permit.failed}. */
  OUTAGE,
  /** The service answered: {@code Permit.ok}. */
  ANSWERED,
  /** No statement about the service: close the permit without an outcome. */
  NONE;

  static SearchOutcome of(Throwable failure) {
    boolean answered = failure instanceof SearchUnavailableException || failure instanceof ElasticsearchException;
    for (Throwable t = failure; t != null; t = t.getCause()) {
      if (t instanceof ElasticsearchException e) {
        if (Permit.failureStatus(e.status())) return OUTAGE;
        answered = true;
      } else if (t instanceof ResponseException e) {
        // the low-level client's answer with a status it did not turn into an ElasticsearchException (a plain 500)
        if (Permit.failureStatus(e.getResponse().getStatusCode())) return OUTAGE;
        answered = true;
      } else if (t instanceof IOException) {
        return OUTAGE;
      }
      if (t.getCause() == t) break;
    }
    return answered ? ANSWERED : NONE;
  }
}

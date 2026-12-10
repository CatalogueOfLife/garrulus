package org.catalogueoflife.garrulus.indexer.http;

import java.net.URI;

/** A body above the response's size cap, read no further: a non-retryable {@link HttpProblem} without status. */
public final class ResponseTooLarge extends HttpProblem {

  public ResponseTooLarge(URI uri, long maxBytes, Throwable cause) {
    super(uri, 0, false, "response larger than " + maxBytes + " bytes: " + uri, cause);
  }
}

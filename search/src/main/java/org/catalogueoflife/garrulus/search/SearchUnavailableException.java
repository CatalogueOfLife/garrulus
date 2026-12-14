package org.catalogueoflife.garrulus.search;

/** Elasticsearch could not answer: unreachable, a timeout, a 5xx, a missing alias or a failed shard. */
public class SearchUnavailableException extends RuntimeException {

  public SearchUnavailableException(String message) {
    super(message);
  }

  public SearchUnavailableException(String message, Throwable cause) {
    super(message, cause);
  }
}

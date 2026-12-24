package org.catalogueoflife.garrulus.indexer.http;

import java.net.URI;
import java.time.Duration;

/**
 * The host's turn did not come within the wait the caller allowed ({@code PoliteHttp.get(..., Duration)}): no in-flight
 * slot was free, or too many requests wait for its spacing. Nothing was sent. Not a failure of the host; the caller tries
 * again later, best after {@link #retryAfter()}.
 */
public class HostBusy extends RuntimeException {

  private final URI uri;
  private final Duration retryAfter;

  public HostBusy(URI uri, Duration retryAfter) {
    super("Host busy, other requests to it come first: " + uri);
    this.uri = uri;
    this.retryAfter = retryAfter;
  }

  /** When the host may have a turn: each caller sent away gets a later time ({@link HostLimiter#comeBack}). */
  public Duration retryAfter() {
    return retryAfter;
  }

  /** The URL that was not sent (secret query parameters masked). */
  public URI uri() {
    return uri;
  }
}

package org.catalogueoflife.garrulus.indexer.http;

import java.net.URI;

/**
 * No in-flight slot of the host was free within the wait the caller allowed ({@code PoliteHttp.get(..., Duration)}):
 * nothing was sent. Not a failure of the host; the caller tries again later.
 */
public class HostBusy extends RuntimeException {

  private final URI uri;

  public HostBusy(URI uri) {
    super("Host busy, a request is in flight: " + uri);
    this.uri = uri;
  }

  /** The URL that was not sent (secret query parameters masked). */
  public URI uri() {
    return uri;
  }
}

package org.catalogueoflife.garrulus.indexer.http;

import java.net.URI;

/**
 * A request not sent because the caller refuses its host ({@link PoliteHttp#get(URI, java.util.Map, String,
 * java.util.function.Predicate)}): the start URL or a redirect hop names one of the caller's excluded hosts. Not
 * retryable, status 0; {@link #uri()} is the refused hop.
 */
public final class HostRefused extends HttpProblem {

  public HostRefused(URI hop) {
    super(hop, 0, false, "excluded host: " + hop, null);
  }
}

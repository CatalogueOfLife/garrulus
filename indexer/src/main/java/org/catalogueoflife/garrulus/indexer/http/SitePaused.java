package org.catalogueoflife.garrulus.indexer.http;

import java.net.URI;
import java.time.Instant;
import java.time.temporal.ChronoUnit;

/**
 * A request to a site that kept failing and is left alone for a while ({@link SitePauses}), refused without touching the
 * network: retryable, status 0, so every caller treats it like the outage it is. Nothing was sent.
 */
public final class SitePaused extends HttpProblem {

  private final Instant nextTry;

  /** {@code site}: the limiter key ({@link PoliteHttp#keyFor}); {@code uri}: the request's URL (redacted here). */
  SitePaused(String site, URI uri, Instant since, Instant nextTry) {
    super(PoliteHttp.redact(uri), 0, true, site + " has not answered since " + since.truncatedTo(ChronoUnit.SECONDS)
        + ", next try " + nextTry.truncatedTo(ChronoUnit.SECONDS) + ": " + PoliteHttp.redact(uri), null);
    this.nextTry = nextTry;
  }

  /** When the site lets a request through again. */
  public Instant nextTry() {
    return nextTry;
  }
}

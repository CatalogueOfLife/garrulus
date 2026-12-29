package org.catalogueoflife.garrulus.indexer.http;

import java.net.URI;
import java.time.Duration;

/**
 * Another thread has been reading the site's robots.txt or TDMRep file for longer than a request waits for it ({@link
 * RuleFileLock}): retryable, status 0, so every caller treats it like an outage and comes back. Nothing was sent, and it
 * says nothing about the site.
 */
public final class RuleFileBusy extends HttpProblem {

  RuleFileBusy(URI uri, Duration waited) {
    super(PoliteHttp.redact(uri), 0, true, "Waited " + waited.toSeconds()
        + " s for another request that reads the site's robots.txt or TDMRep file: " + PoliteHttp.redact(uri), null);
  }
}

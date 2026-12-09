package org.catalogueoflife.garrulus.indexer.http;

import java.net.URI;

/**
 * A request the crawling policy did not send ({@link CrawlPolicy}): robots.txt disallows the URL, the site asks not to
 * be used for search, or its robots.txt could not be read. Status 0; the message is written for admins (a route's last
 * error). {@link Reason#ROBOTS_UNAVAILABLE} is retryable, an outage like a 503 ({@code HarvestOutage} defers the task
 * without using an attempt); the two refusals are not.
 */
public final class CrawlRefused extends HttpProblem {

  public enum Reason {
    /** robots.txt disallows the URL for Garrulus. */
    ROBOTS,
    /** A {@code Content-Signal} with {@code search=no} (robots.txt or a response header). */
    SEARCH_OPT_OUT,
    /** robots.txt answered 5xx or not at all: everything is disallowed until it is asked again (1 hour). */
    ROBOTS_UNAVAILABLE
  }

  private final Reason reason;

  public CrawlRefused(URI uri, Reason reason, String message) {
    super(uri, 0, reason == Reason.ROBOTS_UNAVAILABLE, message, null);
    this.reason = reason;
  }

  public Reason reason() {
    return reason;
  }
}

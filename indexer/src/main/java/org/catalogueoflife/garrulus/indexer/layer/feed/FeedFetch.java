package org.catalogueoflife.garrulus.indexer.layer.feed;

import java.net.URI;
import java.net.http.HttpResponse;
import java.util.HashMap;
import java.util.Map;
import org.catalogueoflife.garrulus.indexer.http.HttpProblem;
import org.catalogueoflife.garrulus.indexer.http.PoliteHttp;

/**
 * Reads a feed through {@link PoliteHttp} (so robots.txt and opt-outs are obeyed): an answer of 2xx or 304 is returned,
 * any other status is a non-retryable {@link HttpProblem}, and a body over {@value #MAX_BYTES} bytes (20 MB) is refused
 * the same way. Extra request headers (the conditional GET's {@code If-None-Match} and {@code If-Modified-Since}) go
 * through.
 */
public final class FeedFetch {

  /** The largest feed body read. */
  public static final long MAX_BYTES = 20L * 1024 * 1024;

  private static final String ACCEPT = "application/rss+xml, application/atom+xml, application/rdf+xml, application/xml, "
      + "text/xml;q=0.9, */*;q=0.1";

  private FeedFetch() {}

  public static HttpResponse<byte[]> get(PoliteHttp http, URI feed, Map<String, String> headers) {
    Map<String, String> h = new HashMap<>(headers);
    h.putIfAbsent("Accept", ACCEPT);
    HttpResponse<byte[]> resp = http.get(feed, h);
    int status = resp.statusCode();
    if (status != 304 && (status < 200 || status >= 300)) {
      throw new HttpProblem(feed, status, false, "HTTP " + status + " from the feed " + feed, null);
    }
    if (resp.body() != null && resp.body().length > MAX_BYTES) {
      throw new HttpProblem(feed, status, false, "feed larger than 20 MB: " + feed, null);
    }
    return resp;
  }
}

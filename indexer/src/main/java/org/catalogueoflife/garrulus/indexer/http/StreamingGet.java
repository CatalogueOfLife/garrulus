package org.catalogueoflife.garrulus.indexer.http;

import java.io.IOException;
import java.net.HttpURLConnection;
import java.net.URI;
import java.net.URLConnection;
import java.time.Duration;
import org.catalogueoflife.garrulus.indexer.service.Permit;
import org.catalogueoflife.garrulus.indexer.service.ServiceDown;
import org.catalogueoflife.garrulus.indexer.service.ServiceRegister;

/**
 * A GET whose body is read as a stream, through {@link HttpURLConnection}: its read timeout applies to every read of the
 * socket, while the JDK HttpClient has none for a body, so a download that stalls would block for ever. Used for the
 * OpenAlex snapshot files and the XR zip. The caller reads the body and disconnects.
 */
public final class StreamingGet {

  /** An open connection and its status; the response head has arrived. */
  public record Opened(HttpURLConnection connection, int status) {}

  /** Opens a connection to a URI; replaceable in tests. */
  @FunctionalInterface
  interface Connector {
    URLConnection connect(URI uri) throws IOException;
  }

  private StreamingGet() {}

  /**
   * Sends the GET (User-Agent of {@link PoliteHttp}, redirects followed) and waits for the response head. A connection
   * that cannot be made or a head that does not arrive within the read timeout is a retryable {@link HttpProblem}, an
   * unknown host a non-retryable one; the connection is closed then.
   *
   * <p>A service of the register is asked first: held down, a {@link ServiceDown} and nothing is sent. The head is its
   * outcome: 502, 503 and 504 a failure ({@link Permit#failureStatus}), any other status (a plain 500 included, or a
   * redirect to another host) an answer, an I/O failure before the head a failure (an unknown host as the register
   * counts it). What happens to the body later is none.
   */
  public static Opened open(URI uri, Duration connectTimeout, Duration readTimeout, ServiceRegister services) {
    return open(uri, connectTimeout, readTimeout, services, u -> u.toURL().openConnection());
  }

  /** As {@link #open(URI, Duration, Duration, ServiceRegister)} outside any register. */
  static Opened open(URI uri, Duration connectTimeout, Duration readTimeout, Connector connector) {
    return open(uri, connectTimeout, readTimeout, ServiceRegister.NONE, connector);
  }

  static Opened open(URI uri, Duration connectTimeout, Duration readTimeout, ServiceRegister services,
      Connector connector) {
    URI safe = PoliteHttp.redact(uri);
    try (Permit permit = services.acquire(uri)) {
      HttpURLConnection conn = null;
      try {
        conn = (HttpURLConnection) connector.connect(uri);
        conn.setConnectTimeout(millis(connectTimeout));
        conn.setReadTimeout(millis(readTimeout));
        conn.setInstanceFollowRedirects(true);
        conn.setRequestProperty("User-Agent", PoliteHttp.userAgent());
        int status = conn.getResponseCode();
        if (Permit.failureStatus(status) && onStart(uri, conn)) {
          permit.failed("HTTP " + status + ": " + safe);
        } else {
          permit.ok(); // an answer, or the start answered with a redirect to another host
        }
        return new Opened(conn, status);
      } catch (IOException e) {
        boolean unknown = PoliteHttp.unknownHost(e);
        if (conn == null || onStart(uri, conn)) {
          if (unknown) {
            permit.unknownHost("Unknown host: " + safe);
          } else {
            permit.failed("I/O failure: " + safe);
          }
        } else {
          permit.ok(); // the start redirected, another host failed
        }
        if (conn != null) conn.disconnect();
        if (unknown) throw new HttpProblem(uri, 0, false, "Unknown host: " + uri, e);
        throw new HttpProblem(uri, 0, true, "I/O failure: " + uri, e);
      }
    }
  }

  /**
   * True while the connection still points at the start URL's authority (no redirect to another host). A redirect within
   * the authority followed by a 502, 503, 504 or an I/O failure counts as a failure: the connection does not show the
   * redirect's head.
   */
  private static boolean onStart(URI start, HttpURLConnection conn) {
    try {
      return PoliteHttp.sameAuthority(start, conn.getURL().toURI());
    } catch (java.net.URISyntaxException e) {
      return true;
    }
  }

  private static int millis(Duration d) {
    return (int) Math.min(Integer.MAX_VALUE, d.toMillis()); // 0: no timeout
  }
}

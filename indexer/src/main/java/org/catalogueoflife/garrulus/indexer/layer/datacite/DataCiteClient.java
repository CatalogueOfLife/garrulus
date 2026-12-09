package org.catalogueoflife.garrulus.indexer.layer.datacite;

import java.net.URI;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import org.catalogueoflife.garrulus.finder.api.FinderJson;
import org.catalogueoflife.garrulus.indexer.http.HttpProblem;
import org.catalogueoflife.garrulus.indexer.http.PoliteHttp;
import org.jspecify.annotations.Nullable;
import tools.jackson.databind.JsonNode;

/**
 * The DataCite REST API ({@code /dois}, JSON:API, keyless) through {@link PoliteHttp}: the DOIs of a prefix or of a
 * DataCite client, read by cursor ({@code page[cursor]}, which has no limit on the number of results, unlike the
 * offset paging that stops at 10,000).
 *
 * <p>The {@code links.next} DataCite answers carries only the cursor, prefix/client and page size: it drops {@code
 * query} (and {@code sort}). The client therefore takes the cursor out of it ({@link DataCitePage#nextCursor}) and the
 * caller asks again with the route's own filter. A next link on another host than the configured base URL, or one
 * without a cursor, is refused ({@link RefusedLink}): a hostile answer cannot send the harvest anywhere else.
 */
public class DataCiteClient {

  /** Records of a harvest page (DataCite allows up to 1000). */
  public static final int PAGE_SIZE = 200;
  /** The first cursor: DataCite starts cursor paging at {@code page[cursor]=1}. */
  public static final String FIRST_CURSOR = "1";

  static final String JSON_API = "application/vnd.api+json";
  private static final Pattern PREFIX = Pattern.compile("10\\.\\d{4,9}");
  private static final Pattern CLIENT = Pattern.compile("[a-z0-9][a-z0-9.-]{0,99}");
  private static final Pattern CURSOR = Pattern.compile("[A-Za-z0-9_=-]{1,300}");

  /** One page: its records, the cursor of the next page (null on the last page) and DataCite's total for the filter. */
  public record DataCitePage(List<JsonNode> records, @Nullable String nextCursor, long total) {
  }

  /** The answer's next link must not be followed: another host, or no usable cursor. Not retryable. */
  public static final class RefusedLink extends RuntimeException {
    RefusedLink(String message) {
      super(message);
    }
  }

  private final PoliteHttp http;
  private final URI base;

  public DataCiteClient(PoliteHttp http, String baseUrl) {
    this.http = http;
    this.base = URI.create(baseUrl.endsWith("/") ? baseUrl.substring(0, baseUrl.length() - 1) : baseUrl);
  }

  /** A DOI prefix such as {@code 10.57800}: nothing that could carry a query parameter of its own. */
  public static boolean validPrefix(@Nullable String prefix) {
    return prefix != null && PREFIX.matcher(prefix).matches();
  }

  /** A DataCite client id such as {@code shf.croaa}. */
  public static boolean validClient(@Nullable String client) {
    return client != null && CLIENT.matcher(client).matches();
  }

  /**
   * The page at {@code cursor} ({@link #FIRST_CURSOR} for the first) of the DOIs of a prefix or a client (exactly one
   * of them), updated from {@code from} (when not null) to the end of {@code until} (to now when null) and, when
   * {@code query} is not null, matching DataCite's query string (ANDed). Cursor order is by creation, not by update;
   * the window only filters.
   */
  public DataCitePage page(@Nullable String prefix, @Nullable String client, @Nullable String query,
      @Nullable LocalDate from, @Nullable LocalDate until, String cursor, int size) {
    if ((prefix == null) == (client == null)) throw new IllegalArgumentException("one of prefix and client");
    if (!CURSOR.matcher(cursor).matches()) throw new RefusedLink("not a DataCite cursor: " + cursor);
    List<String> clauses = new ArrayList<>();
    if (from != null) {
      clauses.add("updated:[" + from + "T00:00:00Z TO " + (until == null ? "*" : until + "T23:59:59Z") + "]");
    }
    if (query != null && !query.isBlank()) clauses.add(clauses.isEmpty() ? query.strip() : "(" + query.strip() + ")");
    StringBuilder q = new StringBuilder(base + "/dois?");
    q.append(prefix != null ? "prefix=" + enc(prefix) : "client-id=" + enc(client));
    if (!clauses.isEmpty()) q.append("&query=").append(enc(String.join(" AND ", clauses)));
    q.append("&page%5Bcursor%5D=").append(enc(cursor)).append("&page%5Bsize%5D=").append(size);
    URI uri = URI.create(q.toString());
    HttpResponse<byte[]> resp = http.get(uri, Map.of("Accept", JSON_API));
    int status = resp.statusCode();
    if (status != 200) {
      throw new HttpProblem(uri, status, status >= 500 || status == 429, "DataCite answered " + status, null);
    }
    JsonNode root;
    try {
      root = FinderJson.mapper().readTree(resp.body());
    } catch (RuntimeException e) {
      throw new HttpProblem(uri, status, false, "DataCite answered unreadable JSON", e);
    }
    List<JsonNode> records = new ArrayList<>();
    root.path("data").forEach(records::add);
    String next = root.path("links").path("next").asString("").strip();
    return new DataCitePage(records, next.isEmpty() || records.isEmpty() ? null : cursorOf(next),
        root.path("meta").path("total").asLong(0));
  }

  /** The cursor of a next link of this client's host; anything else is refused. */
  private String cursorOf(String next) {
    URI uri;
    try {
      uri = URI.create(next);
    } catch (IllegalArgumentException e) {
      throw new RefusedLink("DataCite next link is not a URL");
    }
    if (!sameAuthority(uri)) {
      throw new RefusedLink("DataCite next link points to another host (" + uri.getHost() + "), refused");
    }
    String raw = uri.getRawQuery();
    if (raw != null) {
      for (String pair : raw.split("&")) {
        int eq = pair.indexOf('=');
        if (eq > 0 && "page[cursor]".equals(URLDecoder.decode(pair.substring(0, eq), StandardCharsets.UTF_8))) {
          String cursor = URLDecoder.decode(pair.substring(eq + 1), StandardCharsets.UTF_8);
          if (CURSOR.matcher(cursor).matches()) return cursor;
        }
      }
    }
    throw new RefusedLink("DataCite next link has no cursor, refused");
  }

  private boolean sameAuthority(URI uri) {
    return base.getScheme().equalsIgnoreCase(uri.getScheme()) && base.getHost().equalsIgnoreCase(uri.getHost())
        && port(base) == port(uri);
  }

  private static int port(URI u) {
    return u.getPort() >= 0 ? u.getPort() : "https".equalsIgnoreCase(u.getScheme()) ? 443 : 80;
  }

  private static String enc(String s) {
    return URLEncoder.encode(s, StandardCharsets.UTF_8);
  }
}

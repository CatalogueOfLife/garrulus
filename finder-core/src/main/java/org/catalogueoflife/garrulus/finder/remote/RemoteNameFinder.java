package org.catalogueoflife.garrulus.finder.remote;

import org.catalogueoflife.garrulus.finder.api.*;
import org.jspecify.annotations.Nullable;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * A {@link NameFinder} that calls a finder service speaking {@code finder-api.yaml}: {@code GET /v1/info} (fetched once)
 * and {@code POST /v1/find}. Free of Spring, so any tool can use it. Only 502/503/504 (503: the service cannot reach
 * gnfinder; 502/504: a gateway in front of it) and a failure to connect are a {@link FinderUnavailableException}, 409 is a
 * {@link FinderMismatchException} and 429 a {@link FinderBusyException}; any other status, a timeout or a broken connection
 * is a plain {@link IllegalStateException}, a failure of this document. A timeout covers the whole exchange, the body
 * included: a machine that falls asleep in the middle of an answer cannot hold the caller for ever.
 */
public class RemoteNameFinder implements NameFinder {
  /** Large documents are slow, so the request timeout is generous. */
  static final Duration REQUEST_TIMEOUT = Duration.ofMinutes(5);
  static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(10);
  private static final int EXCERPT = 300;
  private static final JsonMapper MAPPER = FinderJson.mapper();

  private final URI base;
  private final HttpClient http;
  private final String userAgent;
  private final @Nullable String token;
  private volatile FinderInfo info;

  /** @param http only its proxy, TLS and executor settings are used; connect timeout is set by the client builder, see {@link #defaultClient()} */
  public RemoteNameFinder(URI baseUrl, HttpClient http) {
    this(baseUrl, http, null);
  }

  /** @param token sent as {@code Authorization: Bearer}; null or blank = none */
  public RemoteNameFinder(URI baseUrl, HttpClient http, @Nullable String token) {
    this.token = token == null || token.isBlank() ? null : token.strip();
    String b = baseUrl.toString();
    this.base = URI.create(b.endsWith("/") ? b.substring(0, b.length() - 1) : b);
    this.http = http;
    String v = RemoteNameFinder.class.getPackage().getImplementationVersion();
    this.userAgent = "Garrulus/" + (v == null ? "dev" : v) + " (+https://www.catalogueoflife.org)";
  }

  public RemoteNameFinder(URI baseUrl) {
    this(baseUrl, defaultClient());
  }

  /** A client with the 10 second connect timeout. */
  public static HttpClient defaultClient() {
    return HttpClient.newBuilder().connectTimeout(CONNECT_TIMEOUT).build();
  }

  @Override
  public FinderInfo info() {
    FinderInfo i = info;
    if (i == null) {
      HttpRequest req = request("/v1/info").header("Accept", "application/json").GET().build();
      info = i = send(req, FinderInfo.class, Duration.ofSeconds(30));
    }
    return i;
  }

  @Override
  public FinderResult find(Document doc, FinderOptions opts) {
    return find(doc, opts, null, REQUEST_TIMEOUT);
  }

  /** @param expect the finder the service has to be, else it answers 409 without looking at the document; null = any */
  public FinderResult find(Document doc, FinderOptions opts, @Nullable FinderInfo expect, Duration timeout) {
    Map<String, Object> body = new LinkedHashMap<>();
    body.put("document", doc);
    if (opts != null) body.put("options", opts);
    if (expect != null) body.put("expect", expect);
    HttpRequest req = request("/v1/find")
        .header("Content-Type", "application/json").header("Accept", "application/json")
        .POST(HttpRequest.BodyPublishers.ofString(MAPPER.writeValueAsString(body), StandardCharsets.UTF_8)).build();
    return send(req, FinderResult.class, timeout);
  }

  private HttpRequest.Builder request(String path) {
    HttpRequest.Builder b = HttpRequest.newBuilder(URI.create(base + path)).header("User-Agent", userAgent);
    return token == null ? b : b.header("Authorization", "Bearer " + token);
  }

  /** The response within {@code timeout}, body included; the client's own request timeout ends with the headers. */
  private HttpResponse<String> exchange(HttpRequest req, Duration timeout) throws IOException, InterruptedException {
    CompletableFuture<HttpResponse<String>> f = http.sendAsync(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
    try {
      return f.get(timeout.toMillis(), TimeUnit.MILLISECONDS);
    } catch (TimeoutException e) {
      throw new HttpTimeoutException("no complete answer within " + timeout.toSeconds() + " s");
    } catch (ExecutionException e) {
      if (e.getCause() instanceof IOException io) throw io;
      throw new IOException(e.getCause());
    } finally {
      f.cancel(true); // aborts the exchange unless it is complete
    }
  }

  private <T> T send(HttpRequest req, Class<T> type, Duration timeout) {
    try {
      HttpResponse<String> resp = exchange(req, timeout);
      if (resp.statusCode() != 200) {
        String b = resp.body() == null ? "" : resp.body();
        String msg = "Finder at " + req.uri() + " returned HTTP " + resp.statusCode() + ": "
            + (b.length() > EXCERPT ? b.substring(0, EXCERPT) + "..." : b);
        throw switch (resp.statusCode()) {
          case 409 -> new FinderMismatchException(msg);
          case 429 -> new FinderBusyException(msg);
          default -> ConnectFailures.isUnavailableStatus(resp.statusCode()) ? new FinderUnavailableException(msg)
              : new IllegalStateException(msg);
        };
      }
      return MAPPER.readValue(resp.body(), type);
    } catch (IOException e) {
      if (ConnectFailures.isConnectFailure(e)) {
        throw new FinderUnavailableException("Cannot call finder at " + req.uri() + ": " + e, e);
      }
      throw new IllegalStateException("Finder at " + req.uri() + " failed on this request: " + e, e);
    } catch (JacksonException e) {
      throw new IllegalStateException("Finder at " + req.uri() + " returned invalid JSON: " + e.getOriginalMessage(), e);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new IllegalStateException("Interrupted while calling the finder at " + req.uri(), e);
    }
  }
}

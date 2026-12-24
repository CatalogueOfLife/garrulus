package org.catalogueoflife.garrulus.indexer.content.pdf;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpConnectTimeoutException;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.catalogueoflife.garrulus.indexer.http.HttpProblem;
import org.catalogueoflife.garrulus.indexer.http.PoliteHttp;
import org.catalogueoflife.garrulus.indexer.service.Permit;
import org.catalogueoflife.garrulus.indexer.service.ServiceRegister;
import org.jspecify.annotations.Nullable;

/**
 * The local GROBID ({@code POST {base}/api/processFulltextDocument}, the PDF in the multipart field {@code input},
 * without consolidation, which would call Crossref), as the eval harness's {@code GrobidClient} calls it. It is a
 * local service, not an external one: its own JDK client, the configured URL only, no redirects, no token. An
 * unreachable or busy GROBID (connection refused or any other I/O failure, 503) and an interrupt are a retryable
 * {@link HttpProblem}; any other answer but 200 with a body (a PDF GROBID cannot read gives 500 or 204) and a PDF GROBID
 * took but did not finish within the timeout ({@link #timedOut}) a non-retryable one: the callers mark such a PDF
 * unreadable for that GROBID version. Used by the PDF route and by the institutional route (Wiley's PDFs).
 *
 * <p>Every request reports to the {@link ServiceRegister} (GROBID's base URL is {@code GROBID} or
 * {@code GROBID_INSTITUTIONAL} there): a refused or lost connection, a connect timeout, a 503 on a conversion and a
 * failing version request (I/O, 502, 503, 504) are failures; any other answer counts as ok (a 500 or 204 on a PDF
 * it cannot read, a 500 or 4xx on the version, a version that is none), and so does a PDF GROBID took but did not
 * finish in time. While GROBID is held
 * down, a call throws {@link org.catalogueoflife.garrulus.indexer.service.ServiceDown} (a retryable {@link HttpProblem})
 * without a request, {@link #version()} also when it holds a cached reading.
 */
public final class GrobidPdfClient {

  /** Large PDFs with many tables take GROBID a while. */
  static final Duration TIMEOUT = Duration.ofMinutes(5);
  private final Duration timeout;
  private static final Duration VERSION_TIMEOUT = Duration.ofSeconds(30);
  /** A GROBID upgraded while the indexer runs is noticed within this time. */
  static final Duration VERSION_TTL = Duration.ofHours(1);
  /** {@code {"version":"0.8.2","revision":"…"}} of GROBID 0.7 and later. */
  private static final Pattern JSON_VERSION = Pattern.compile("\"version\"\\s*:\\s*\"([^\"]+)\"");

  private final URI base;
  private final URI endpoint;
  private final HttpClient http;
  private final ServiceRegister register;
  private volatile @Nullable String version;
  private volatile long versionReadAt;

  public GrobidPdfClient(String baseUrl) {
    this(baseUrl, TIMEOUT);
  }

  /** With the default timeout, reporting every request to {@code register}. */
  public GrobidPdfClient(String baseUrl, ServiceRegister register) {
    this(baseUrl, TIMEOUT, register);
  }

  /** {@code timeout}: how long one PDF may take (GROBID answers when it is done). */
  public GrobidPdfClient(String baseUrl, Duration timeout) {
    this(baseUrl, timeout, ServiceRegister.NONE);
  }

  /** As {@link #GrobidPdfClient(String, Duration)}, reporting every request to {@code register}. */
  public GrobidPdfClient(String baseUrl, Duration timeout, ServiceRegister register) {
    this.timeout = timeout;
    this.register = register;
    String b = baseUrl.strip();
    if (b.endsWith("/")) b = b.substring(0, b.length() - 1);
    this.base = URI.create(b);
    this.endpoint = URI.create(b + "/api/processFulltextDocument");
    this.http = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NEVER)
        .connectTimeout(Duration.ofSeconds(10)).build();
  }

  /**
   * GROBID's version ({@code GET {base}/api/version}: JSON with {@code version}, or plain text in older releases), kept
   * for an hour ({@link #VERSION_TTL}), or until a conversion is refused or lost: the stored TEI files are named after
   * it. GROBID down is a retryable {@link HttpProblem}, also when an older reading is kept (GROBID cannot convert anything then); so are a server error
   * (5xx) and an interrupt, while a 4xx or an answer that is no version (a wrong URL) is a non-retryable one.
   */
  public String version() {
    String v = version;
    URI uri = URI.create(base + "/api/version");
    if (v != null && System.nanoTime() - versionReadAt < VERSION_TTL.toNanos()) {
      register.checkNotHeld(uri); // a GROBID held down (another client, a manual test) is down for a cached reading too
      return v;
    }
    HttpRequest req = HttpRequest.newBuilder(uri).timeout(VERSION_TIMEOUT).header("User-Agent", PoliteHttp.userAgent())
        .GET().build();
    HttpResponse<String> resp;
    try (Permit permit = register.acquire(base)) {
      try {
        resp = http.send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
      } catch (IOException e) {
        String msg = "GROBID at " + uri + " is not available: " + e;
        report(permit, e, msg);
        throw new HttpProblem(uri, 0, true, msg, e);
      } catch (InterruptedException e) {
        // an interrupt says nothing about the URL: an outage for the caller, with the flag kept (no outcome)
        Thread.currentThread().interrupt();
        throw new HttpProblem(uri, 0, true, "Interrupted while calling GROBID", e);
      }
      if (Permit.failureStatus(resp.statusCode())) {
        permit.failed("GROBID at " + uri + " returned HTTP " + resp.statusCode());
      } else {
        permit.ok();
      }
    }
    int s = resp.statusCode();
    @Nullable String parsed = s == 200 ? parseVersion(resp.body()) : null;
    if (parsed == null) {
      // a server error is GROBID being down or busy (retryable); a 4xx or a 200 that is no version (another service
      // at that URL) is a wrong URL that will repeat
      throw new HttpProblem(uri, s, s >= 500, "GROBID at " + uri + " returned HTTP " + s + " without a version", null);
    }
    versionReadAt = System.nanoTime();
    version = parsed;
    return parsed;
  }

  /** The version of an {@code /api/version} answer, null for none. */
  static @Nullable String parseVersion(@Nullable String body) {
    if (body == null) return null;
    String b = body.strip();
    if (b.startsWith("{")) {
      Matcher m = JSON_VERSION.matcher(b);
      return m.find() && !m.group(1).isBlank() ? m.group(1).strip() : null;
    }
    return b.isEmpty() || b.length() > 64 || b.contains("<") ? null : b;
  }

  /** The TEI XML of the PDF's full text. */
  public byte[] processFulltext(byte[] pdf) {
    String boundary = "garrulus-" + UUID.randomUUID();
    HttpRequest req = HttpRequest.newBuilder(endpoint).timeout(timeout)
        .header("Content-Type", "multipart/form-data; boundary=" + boundary)
        .header("Accept", "application/xml")
        .header("User-Agent", PoliteHttp.userAgent())
        .POST(multipart(boundary, pdf)).build();
    HttpResponse<byte[]> resp;
    try (Permit permit = register.acquire(base)) {
      try {
        resp = http.send(req, HttpResponse.BodyHandlers.ofByteArray());
      } catch (HttpTimeoutException e) {
        if (e instanceof HttpConnectTimeoutException) {
          forgetVersion();
          String msg = "GROBID at " + endpoint + " is not available: " + e;
          permit.failed(msg);
          throw new HttpProblem(endpoint, 0, true, msg, e);
        }
        // GROBID took the PDF and is still at it: this PDF, not GROBID, is the problem (GROBID is up)
        permit.ok();
        throw new HttpProblem(endpoint, 0, false, "GROBID did not finish the PDF within " + timeout, e);
      } catch (IOException e) {
        forgetVersion();
        String msg = "GROBID at " + endpoint + " is not available: " + e;
        report(permit, e, msg);
        throw new HttpProblem(endpoint, 0, true, msg, e);
      } catch (InterruptedException e) {
        // an interrupt (a shutdown) says nothing about the PDF: an outage for the caller, never an unreadable mark
        Thread.currentThread().interrupt();
        throw new HttpProblem(endpoint, 0, true, "Interrupted while calling GROBID", e);
      }
      // a 500 or 204 is GROBID's answer to a PDF it cannot read; only a busy or down GROBID (503) is a failure
      if (resp.statusCode() == 503) {
        permit.failed("GROBID at " + endpoint + " returned HTTP 503");
      } else {
        permit.ok();
      }
    }
    int s = resp.statusCode();
    if (s == 200 && resp.body() != null && resp.body().length > 0) return resp.body();
    if (s == 503) forgetVersion();
    throw new HttpProblem(endpoint, s, s == 503, "GROBID at " + endpoint + " returned HTTP " + s, null);
  }

  /**
   * GROBID refused or lost a conversion (connection refused, 503): the version read an hour ago says nothing now, so the
   * next {@link #version()} asks again and nothing is downloaded while GROBID is down. Not for a PDF it cannot finish.
   */
  private void forgetVersion() {
    version = null;
  }

  /** A request that got no answer: an unknown host (a local service: no failure, see {@link Permit}), else a failure. */
  private static void report(Permit permit, IOException e, String message) {
    for (Throwable t = e; t != null; t = t.getCause()) {
      if (t instanceof java.net.UnknownHostException) {
        permit.unknownHost(message);
        return;
      }
      if (t.getCause() == t) break;
    }
    permit.failed(message);
  }

  /** True when the problem is GROBID not finishing a PDF within the timeout. */
  public static boolean timedOut(HttpProblem p) {
    return p.getCause() instanceof HttpTimeoutException && !(p.getCause() instanceof HttpConnectTimeoutException);
  }

  /** The body around the PDF, which is sent from its own array: never copied into a second one of its size. */
  static HttpRequest.BodyPublisher multipart(String boundary, byte[] pdf) {
    String crlf = "\r\n";
    byte[] head = ("--" + boundary + crlf
        + "Content-Disposition: form-data; name=\"input\"; filename=\"input.pdf\"" + crlf
        + "Content-Type: application/pdf" + crlf + crlf).getBytes(StandardCharsets.US_ASCII);
    StringBuilder tail = new StringBuilder(crlf);
    field(tail, boundary, "consolidateHeader", "0");
    field(tail, boundary, "consolidateCitations", "0");
    tail.append("--").append(boundary).append("--").append(crlf);
    return HttpRequest.BodyPublishers.concat(HttpRequest.BodyPublishers.ofByteArray(head),
        HttpRequest.BodyPublishers.ofByteArray(pdf),
        HttpRequest.BodyPublishers.ofByteArray(tail.toString().getBytes(StandardCharsets.US_ASCII)));
  }

  private static void field(StringBuilder sb, String boundary, String name, String value) {
    String crlf = "\r\n";
    sb.append("--").append(boundary).append(crlf)
        .append("Content-Disposition: form-data; name=\"").append(name).append('"').append(crlf).append(crlf)
        .append(value).append(crlf);
  }
}

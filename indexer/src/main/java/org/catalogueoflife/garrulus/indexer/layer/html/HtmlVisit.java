package org.catalogueoflife.garrulus.indexer.layer.html;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpResponse;
import java.nio.charset.Charset;
import java.nio.charset.IllegalCharsetNameException;
import java.nio.charset.StandardCharsets;
import java.nio.charset.UnsupportedCharsetException;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.catalogueoflife.garrulus.indexer.http.HttpProblem;
import org.catalogueoflife.garrulus.indexer.http.PoliteHttp;
import org.catalogueoflife.garrulus.indexer.layer.html.kit.Pages;
import org.catalogueoflife.garrulus.store.route.SourceRouteMapper;
import org.jsoup.nodes.Document;
import org.jspecify.annotations.Nullable;
import tools.jackson.databind.JsonNode;

/**
 * The {@link SiteContext} of one page of an HTML job (or of a dry {@code VERIFY_ROUTE} read): every request goes through
 * {@link PoliteHttp#get}, so the crawling policy applies and its refusals reach the caller. Every answer is kept for
 * the visit by URL, the listing's included, so an adapter that reads the same page twice (a cumulative page that is
 * listing and pseudo-issue at once) costs one request; {@link #fetches()} counts the requests sent.
 *
 * <p>The first {@link #listing} read of a visit is the conditional one when the visit was given validators: a 304 is
 * {@link ListingUnchanged}, a 200 records the answer's own validators ({@link #etag()}, {@link #lastModified()}) for
 * the layer to store once the visit has gone well. An answer that is not 2xx is a non-retryable {@link HttpProblem}
 * (5xx and 429 are retried by {@code PoliteHttp} itself and come as a retryable one).
 *
 * <p>{@link #known} answers from the entries the route stored of the issue being read ({@link #reading}); the layer
 * keeps the stored entries the adapter skipped ({@link #kept()}).
 */
final class HtmlVisit implements SiteContext {

  private static final String ACCEPT_HTML = "text/html, application/xhtml+xml;q=0.9, */*;q=0.1";
  private static final Pattern HEADER_CHARSET = Pattern.compile("(?i)charset\\s*=\\s*[\"']?([A-Za-z0-9_.:-]+)");
  /** How much of a page is handed to the crawling policy's meta scan (TDM reservation). */
  private static final int META_SCAN = 64 * 1024;

  private record Answer(byte[] body, @Nullable String contentType, URI at) {
  }

  private final PoliteHttp http;
  private final JsonNode config;
  private final URI base;
  private final int firstYear;
  private final SourceRouteMapper.@Nullable HttpState validators;
  private final Map<URI, Answer> answers = new HashMap<>();
  private int fetches;
  private boolean listingRead;
  private @Nullable String etag;
  private @Nullable String lastModified;

  /** @param validators the route's stored validators for a conditional listing read; null reads it unconditionally */
  HtmlVisit(PoliteHttp http, JsonNode config, URI base, int firstYear,
      SourceRouteMapper.@Nullable HttpState validators) {
    this.http = http;
    this.config = config;
    this.base = base;
    this.firstYear = firstYear;
    this.validators = validators;
  }

  @Override
  public JsonNode config() {
    return config;
  }

  @Override
  public URI base() {
    return base;
  }

  @Override
  public int firstYear() {
    return firstYear;
  }

  @Override
  public Document listing(URI url) throws IOException {
    Answer a = answers.get(url);
    if (a == null) {
      Map<String, String> headers = new HashMap<>();
      headers.put("Accept", ACCEPT_HTML);
      boolean conditional = false;
      if (!listingRead && validators != null) {
        if (validators.etag() != null) headers.put("If-None-Match", validators.etag());
        if (validators.lastModified() != null) headers.put("If-Modified-Since", validators.lastModified());
        conditional = headers.size() > 1;
      }
      boolean first = !listingRead;
      listingRead = true;
      HttpResponse<byte[]> resp = send(url, headers);
      if (resp.statusCode() == 304 && conditional) throw new ListingUnchanged();
      a = answer(url, resp);
      if (first) {
        etag = resp.headers().firstValue("ETag").orElse(null);
        lastModified = resp.headers().firstValue("Last-Modified").orElse(null);
      }
      observe(a);
    }
    return Pages.parse(a.body(), a.contentType(), a.at(), null);
  }

  @Override
  public Document page(URI url) throws IOException {
    return page(url, null);
  }

  @Override
  public Document page(URI url, @Nullable Charset forced) throws IOException {
    Answer a = answers.get(url);
    if (a == null) {
      a = answer(url, send(url, Map.of("Accept", ACCEPT_HTML)));
      observe(a);
    }
    return Pages.parse(a.body(), a.contentType(), a.at(), forced);
  }

  @Override
  public String text(URI url) throws IOException {
    Answer a = answers.get(url);
    if (a == null) a = answer(url, send(url, Map.of("Accept", "*/*")));
    byte[] b = a.body();
    Charset cs = charset(a.contentType());
    int start = cs == StandardCharsets.UTF_8 && b.length >= 3 && (b[0] & 0xFF) == 0xEF && (b[1] & 0xFF) == 0xBB
        && (b[2] & 0xFF) == 0xBF ? 3 : 0;
    return new String(b, start, b.length - start, cs);
  }

  /** Keys {@link #known} answers true for: what the route stored of the issue being read. */
  private Set<String> stored = Set.of();
  /** The keys {@link #known} answered true for since the issue's read began. */
  private final Set<String> kept = new LinkedHashSet<>();

  @Override
  public boolean known(String entryKey) {
    if (!stored.contains(entryKey)) return false;
    kept.add(entryKey);
    return true;
  }

  /** Begins the read of an issue of which the route stored entries with these keys (none for a new issue). */
  void reading(Set<String> storedKeys) {
    stored = storedKeys;
    kept.clear();
  }

  /** The stored keys the adapter was told are known during the current issue's read: it may not have read them again. */
  Set<String> kept() {
    return Set.copyOf(kept);
  }

  /** The requests this visit sent; answers served from the visit's cache are not counted. */
  int fetches() {
    return fetches;
  }

  /** The ETag of the visit's first listing read (a 200), null without one. */
  @Nullable String etag() {
    return etag;
  }

  /** The Last-Modified of the visit's first listing read (a 200), null without one. */
  @Nullable String lastModified() {
    return lastModified;
  }

  private HttpResponse<byte[]> send(URI url, Map<String, String> headers) {
    fetches++;
    return http.get(url, headers);
  }

  private Answer answer(URI url, HttpResponse<byte[]> resp) {
    int status = resp.statusCode();
    if (status < 200 || status >= 300) {
      URI safe = PoliteHttp.redact(url);
      throw new HttpProblem(safe, status, false, "HTTP " + status + " from " + safe, null);
    }
    Answer a = new Answer(resp.body() == null ? new byte[0] : resp.body(),
        resp.headers().firstValue("Content-Type").orElse(null), resp.uri() != null ? resp.uri() : url);
    answers.put(url, a);
    return a;
  }

  /** Records a {@code tdm-reservation} meta of the page for its site (the meta tags are ASCII: any decoding finds them). */
  private void observe(Answer a) {
    byte[] b = a.body();
    http.observeMeta(a.at(), new String(b, 0, Math.min(b.length, META_SCAN), StandardCharsets.ISO_8859_1));
  }

  private static Charset charset(@Nullable String contentType) {
    if (contentType != null) {
      Matcher m = HEADER_CHARSET.matcher(contentType);
      if (m.find()) {
        try {
          return Charset.forName(m.group(1));
        } catch (IllegalCharsetNameException | UnsupportedCharsetException e) {
          // an unknown name: UTF-8
        }
      }
    }
    return StandardCharsets.UTF_8;
  }
}

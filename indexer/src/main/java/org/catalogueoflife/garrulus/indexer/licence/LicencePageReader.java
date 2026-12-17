package org.catalogueoflife.garrulus.indexer.licence;

import java.net.URI;
import java.net.http.HttpResponse;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.catalogueoflife.garrulus.indexer.http.CrawlRefused;
import org.catalogueoflife.garrulus.indexer.http.HostRefused;
import org.catalogueoflife.garrulus.indexer.http.HttpProblem;
import org.catalogueoflife.garrulus.indexer.http.PoliteHttp;
import org.catalogueoflife.garrulus.indexer.lookup.ExcludedHosts;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Component;

/**
 * Reads a licence page under the crawling policy ({@link PoliteHttp}: robots.txt, spacing, excluded hosts) and extracts
 * its policy ({@link PolicyExtractor}). Shared by the admin's read ({@code LICENCE_PAGE_READ}) and the monthly check.
 */
@Component
public class LicencePageReader {

  /**
   * What a read gave: the URL that answered and the policy (null: the page shows none), or why it could not be read
   * ({@code failure}: {@code HTTP <status>}, {@code crawl refused}, {@code excluded host}, {@code not HTML},
   * {@code not a CSS selector}, or the client's message).
   */
  public record Result(@Nullable String finalUrl, PolicyExtractor.@Nullable Extract extract, @Nullable String failure) {

    static Result failed(String why) {
      return new Result(null, null, why);
    }

    public boolean ok() {
      return failure == null;
    }
  }

  private static final Pattern CHARSET = Pattern.compile("charset=\"?([A-Za-z0-9._:-]+)");
  private static final Map<String, String> HEADERS = Map.of("Accept", "text/html,application/xhtml+xml;q=0.9,*/*;q=0.1");

  private final PoliteHttp http;
  private final ExcludedHosts excluded;

  public LicencePageReader(PoliteHttp http, ExcludedHosts excluded) {
    this.http = http;
    this.excluded = excluded;
  }

  public Result read(String url, @Nullable String selector) {
    String u = url.strip();
    int hash = u.indexOf('#');
    URI uri;
    try {
      uri = URI.create(hash >= 0 ? u.substring(0, hash) : u); // the fragment stays with the extractor
    } catch (IllegalArgumentException e) {
      return Result.failed("not a URL");
    }
    if (uri.getHost() == null
        || !("http".equalsIgnoreCase(uri.getScheme()) || "https".equalsIgnoreCase(uri.getScheme()))) {
      return Result.failed("not an http(s) URL");
    }
    HttpResponse<byte[]> resp;
    try {
      resp = http.get(uri, HEADERS, (String) null, excluded::excluded);
    } catch (CrawlRefused e) {
      return Result.failed("crawl refused");
    } catch (HostRefused e) {
      return Result.failed("excluded host");
    } catch (HttpProblem e) {
      return Result.failed(e.status() > 0 ? "HTTP " + e.status() : e.getMessage());
    }
    if (resp.statusCode() >= 400) return Result.failed("HTTP " + resp.statusCode());
    String type = resp.headers().firstValue("Content-Type").orElse("").toLowerCase(Locale.ROOT);
    byte[] body = resp.body() == null ? new byte[0] : resp.body();
    boolean html = type.contains("html") || (type.isEmpty() && new String(body, 0, Math.min(body.length, 512),
        StandardCharsets.ISO_8859_1).stripLeading().startsWith("<"));
    if (!html) return Result.failed("not HTML");
    String finalUrl = resp.uri() == null ? uri.toString() : resp.uri().toString();
    String withFragment = hash >= 0 ? finalUrl + u.substring(hash) : finalUrl;
    try {
      return new Result(finalUrl, PolicyExtractor.extract(new String(body, charset(type)), withFragment, selector),
          null);
    } catch (IllegalArgumentException e) {
      return Result.failed("not a CSS selector");
    }
  }

  private static Charset charset(String type) {
    Matcher m = CHARSET.matcher(type);
    if (m.find()) {
      try {
        return Charset.forName(m.group(1));
      } catch (RuntimeException e) {
        // an unknown charset: UTF-8
      }
    }
    return StandardCharsets.UTF_8;
  }
}

package org.catalogueoflife.garrulus.eval.corpus;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import org.catalogueoflife.garrulus.finder.api.FinderJson;
import org.jspecify.annotations.Nullable;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * Reads a running Garrulus through its public API (no token) and abstracts from Crossref, for the live curated set. With a
 * cache directory every answer is kept there ({@code works/<id>.json}, {@code ids-<language>.json},
 * {@code crossref/<doi>.json}, a missing work or abstract as a marker), so a rerun samples the same works and a document
 * whose text may not be stored is rebuilt from what was annotated, not from what the API answers today.
 */
public class GarrulusClient implements LiveSource {
  public static final String DEFAULT_API = "https://garrulus.app";
  public static final String DEFAULT_CROSSREF = "https://api.crossref.org";
  /** The list endpoint pages no further. */
  static final int MAX_OFFSET = 10_000;
  private static final int PAGE = 100;
  private static final String MISSING = "_missing";
  private static final JsonMapper MAPPER = FinderJson.mapper();

  private final HttpClient http;
  private final String api;
  private final String crossref;
  private final @Nullable Path cache;
  private final long delayMillis;
  private long maxId = -1;

  /**
   * @param cache directory for the answers, null for none
   * @param delayMillis pause before every request that goes out (the API is the production site)
   */
  public GarrulusClient(HttpClient http, String api, String crossref, @Nullable Path cache, long delayMillis) {
    this.http = http;
    this.api = strip(api);
    this.crossref = strip(crossref);
    this.cache = cache;
    this.delayMillis = delayMillis;
  }

  /** The production API and Crossref, cached in {@code eval/work/live-cache}, 100 ms between requests. */
  public static GarrulusClient defaults(HttpClient http) {
    String api = System.getenv("GARRULUS_EVAL_API");
    return new GarrulusClient(http, api == null || api.isBlank() ? DEFAULT_API : api, DEFAULT_CROSSREF,
        Path.of("eval/work/live-cache"), 100);
  }

  public String api() {
    return api;
  }

  @Override
  public long maxId() {
    if (maxId < 0) {
      long lo = 1;
      long hi = 2;
      while (exists(hi)) {
        lo = hi;
        hi *= 2;
      }
      while (hi - lo > 1) {
        long mid = (lo + hi) / 2;
        if (exists(mid)) lo = mid;
        else hi = mid;
      }
      maxId = lo;
    }
    return maxId;
  }

  private boolean exists(long id) {
    return fetch(api + "/api/works/" + id) != null;
  }

  @Override
  public @Nullable List<Long> ids(String language) {
    Path file = cache == null ? null : cache.resolve("ids-" + language + ".json");
    JsonNode cached = read(file);
    if (cached != null) return cached.isNull() ? null : longs(cached);
    List<Long> out = new ArrayList<>();
    long total = -1;
    for (int offset = 0; offset <= MAX_OFFSET; offset += PAGE) {
      JsonNode page = fetch(api + "/api/works?language=" + language + "&limit=" + PAGE + "&offset=" + offset);
      if (page == null) throw new IllegalStateException("No work list for language " + language);
      total = page.path("total").asLong();
      JsonNode results = page.path("results");
      for (JsonNode w : results) out.add(w.path("id").asLong());
      if (results.size() < PAGE || out.size() >= total) break;
    }
    List<Long> result = total > out.size() ? null : out;
    write(file, result == null ? MAPPER.nullNode() : MAPPER.valueToTree(result));
    return result;
  }

  @Override
  public @Nullable JsonNode work(long id) {
    Path file = cache == null ? null : cache.resolve("works").resolve(id + ".json");
    JsonNode cached = read(file);
    if (cached != null) return cached.has(MISSING) ? null : cached;
    JsonNode w = fetch(api + "/api/works/" + id);
    write(file, w != null ? w : marker());
    return w;
  }

  @Override
  public @Nullable String jats(@Nullable String doi) {
    if (doi == null || doi.isBlank()) return null;
    Path file = cache == null ? null : cache.resolve("crossref").resolve(doi.toLowerCase(java.util.Locale.ROOT)
        .replaceAll("[^a-z0-9._-]+", "_") + ".json");
    JsonNode cached = read(file);
    if (cached == null) {
      JsonNode r = fetch(crossref + "/works/" + doi.replace("%", "%25").replace("#", "%23").replace("?", "%3F").replace(" ", "%20"));
      ObjectNode keep = MAPPER.createObjectNode();
      String abs = r == null ? "" : r.path("message").path("abstract").asString("");
      if (abs.isBlank()) keep.put(MISSING, true);
      else keep.put("abstract", abs);
      write(file, keep);
      cached = keep;
    }
    return cached.has(MISSING) ? null : cached.path("abstract").asString();
  }

  private static ObjectNode marker() {
    return MAPPER.createObjectNode().put(MISSING, true);
  }

  private static List<Long> longs(JsonNode arr) {
    List<Long> out = new ArrayList<>();
    for (JsonNode n : arr) out.add(n.asLong());
    return out;
  }

  private static @Nullable JsonNode read(@Nullable Path file) {
    if (file == null || !Files.isRegularFile(file)) return null;
    try {
      return MAPPER.readTree(Files.readString(file));
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  private static void write(@Nullable Path file, JsonNode node) {
    if (file == null) return;
    try {
      Files.createDirectories(file.getParent());
      Files.writeString(file, MAPPER.writeValueAsString(node));
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  /** The JSON answer, null for a 404; any other status fails. */
  private @Nullable JsonNode fetch(String url) {
    HttpRequest req = HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(60))
        .header("User-Agent", OpenAlexClient.USER_AGENT).header("Accept", "application/json").GET().build();
    try {
      if (delayMillis > 0) Thread.sleep(delayMillis);
      HttpResponse<String> resp = http.send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
      if (resp.statusCode() == 404) return null;
      if (resp.statusCode() != 200) throw new IllegalStateException("HTTP " + resp.statusCode() + " for " + url);
      return MAPPER.readTree(resp.body());
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new IllegalStateException("Interrupted", e);
    }
  }

  private static String strip(String url) {
    return url.endsWith("/") ? url.substring(0, url.length() - 1) : url;
  }
}

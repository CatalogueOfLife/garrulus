package org.catalogueoflife.garrulus.indexer.layer.html;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.catalogueoflife.garrulus.finder.api.FinderJson;
import org.catalogueoflife.garrulus.indexer.layer.html.kit.Pages;
import org.jsoup.nodes.Document;
import tools.jackson.databind.JsonNode;

/**
 * A {@link SiteContext} for adapter tests: serves classpath resources by URL and answers nothing else (an
 * {@link IOException} naming the URL, as a failed fetch would). URLs are compared percent-decoded, so a link written
 * with {@code [} and {@code ]} finds a page registered with {@code %5B} and {@code %5D}. {@code listing} behaves like
 * {@code page} (never a 304) but is recorded in {@link #listed()}. Every URL asked for is recorded in {@link #fetched()}.
 * {@link #known} answers from the keys given to {@link #holding}, as if the route had stored them for the issue read.
 */
public final class FakeSiteContext implements SiteContext {

  private final URI base;
  private final JsonNode config;
  private final int firstYear;
  private final Map<String, String> resources = new HashMap<>();
  private final List<URI> fetched = new ArrayList<>();
  private final List<URI> listed = new ArrayList<>();
  private final Set<String> held = new HashSet<>();

  public FakeSiteContext(String base, String configJson, int firstYear) {
    this.base = URI.create(base);
    this.config = FinderJson.mapper().readTree(configJson);
    this.firstYear = firstYear;
  }

  public FakeSiteContext(String base) {
    this(base, "{}", 2000);
  }

  /** Serves the classpath resource at the URL; a path such as {@code /volumes} is taken against the base. */
  public FakeSiteContext serve(String urlOrPath, String resource) {
    URI u = urlOrPath.startsWith("http") ? URI.create(urlOrPath) : base.resolve(urlOrPath);
    resources.put(canonical(u), resource);
    return this;
  }

  /** Entry keys the route holds for the issue being read: {@link #known} answers true for them. */
  public FakeSiteContext holding(String... entryKeys) {
    held.addAll(List.of(entryKeys));
    return this;
  }

  /** The URLs asked for, in order (a repeated page appears again). */
  public List<URI> fetched() {
    return List.copyOf(fetched);
  }

  /** The URLs asked for through {@link #listing}, in order; the others went through {@code page}. */
  public List<URI> listed() {
    return List.copyOf(listed);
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
    listed.add(url);
    return page(url);
  }

  @Override
  public Document page(URI url) throws IOException {
    return page(url, null);
  }

  @Override
  public Document page(URI url, Charset forced) throws IOException {
    return Pages.parse(bytes(url), "text/html; charset=utf-8", url, forced);
  }

  @Override
  public boolean known(String entryKey) {
    return held.contains(entryKey);
  }

  @Override
  public String text(URI url) throws IOException {
    return new String(bytes(url), StandardCharsets.UTF_8);
  }

  private byte[] bytes(URI url) throws IOException {
    fetched.add(url);
    String resource = resources.get(canonical(url));
    if (resource == null) throw new IOException("no page served at " + url);
    try (InputStream in = FakeSiteContext.class.getClassLoader().getResourceAsStream(resource)) {
      if (in == null) throw new IOException("no classpath resource " + resource + " for " + url);
      return in.readAllBytes();
    }
  }

  private static String canonical(URI u) {
    return URLDecoder.decode(u.toString().replace("+", "%2B"), StandardCharsets.UTF_8);
  }
}

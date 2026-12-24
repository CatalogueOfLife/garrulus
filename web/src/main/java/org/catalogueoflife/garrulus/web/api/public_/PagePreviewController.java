package org.catalogueoflife.garrulus.web.api.public_;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.catalogueoflife.garrulus.store.collection.Collection;
import org.catalogueoflife.garrulus.store.collection.CollectionMapper;
import org.catalogueoflife.garrulus.store.index.NameString;
import org.catalogueoflife.garrulus.store.names.NameMapper;
import org.catalogueoflife.garrulus.store.search.SearchMapper;
import org.catalogueoflife.garrulus.store.source.Source;
import org.catalogueoflife.garrulus.store.source.SourceMapper;
import org.catalogueoflife.garrulus.store.work.TitleText;
import org.catalogueoflife.garrulus.store.work.Work;
import org.catalogueoflife.garrulus.store.work.WorkMapper;
import org.catalogueoflife.garrulus.web.api.public_.dto.Author;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

/**
 * The SPA's index.html for a work, name, taxon, journal or collection page, with that page's title and description in the
 * {@code <title>}, the description and the Open Graph / X tags, plus {@code og:url} and a canonical link. Link previews
 * (Slack, Mastodon, iMessage, ...) read only the static HTML, so without this every page would preview as the site.
 *
 * <p>Off unless {@code garrulus.web.spa-index} names the deployed index.html (the file Apache serves from the
 * docroot); then Apache proxies these five page paths here ({@code /work/}, {@code /name/}, {@code /taxon/},
 * {@code /source/}, {@code /collection/}). Without it every path answers 404 and Apache keeps serving
 * the static file. An unknown id answers the unchanged index.html with status 404, so the SPA still shows its own
 * "not found" page. The file is read again when its modification time changes (a frontend deploy).
 */
@RestController
public class PagePreviewController {

  private static final Logger LOG = LoggerFactory.getLogger(PagePreviewController.class);
  private static final Set<String> PUBLIC_TIERS = Set.of("FOLLOWED");
  private static final Pattern TAXON_ID = Pattern.compile("[A-Za-z0-9._-]{1,64}");
  private static final int DESCRIPTION_LENGTH = 200;

  private final SearchMapper search;
  private final WorkMapper works;
  private final SourceMapper sources;
  private final CollectionMapper collections;
  private final NameMapper names;
  private final @Nullable Path index;
  private final String publicUrl;
  private @Nullable FileTime readAt;
  private @Nullable String html;

  public PagePreviewController(SearchMapper search, WorkMapper works, SourceMapper sources, CollectionMapper collections,
      NameMapper names, @Value("${garrulus.web.spa-index:}") String spaIndex, @Value("${garrulus.public-url}") String publicUrl) {
    this.search = search;
    this.works = works;
    this.sources = sources;
    this.collections = collections;
    this.names = names;
    this.index = spaIndex.isBlank() ? null : Path.of(spaIndex);
    this.publicUrl = publicUrl.replaceAll("/+$", "");
  }

  /** What a page shows in a link preview. */
  record Preview(String title, String description, String path) {}

  @GetMapping("/work/{id}")
  public ResponseEntity<String> work(@PathVariable String id) {
    Long n = number(id);
    Work w = n != null && search.isIndexed(n) ? works.get(n) : null;
    if (w == null) return page(null);
    String title = w.title() == null || w.title().isBlank() ? "Work " + n : w.title();
    StringBuilder d = new StringBuilder();
    List<Author> authors = WorkController.authors(w.authors());
    if (!authors.isEmpty()) {
      d.append(authors.getFirst().name()).append(authors.size() > 1 ? " et al." : "");
    }
    Source s = w.sourceId() == null ? null : sources.get(w.sourceId());
    if (s != null) d.append(d.isEmpty() ? "" : " · ").append(s.title());
    if (w.year() != null) d.append(d.isEmpty() ? "" : " · ").append(w.year());
    if (w.abstractText() != null && !w.abstractText().isBlank()) {
      d.append(d.isEmpty() ? "" : ". ").append(w.abstractText());
    }
    return page(new Preview(title, d.toString(), "/work/" + n));
  }

  @GetMapping("/name/{id}")
  public ResponseEntity<String> name(@PathVariable String id) {
    Long n = number(id);
    NameString h = n == null ? null : names.get(n);
    if (h == null) return page(null);
    return page(new Preview(h.name(),
        "Papers in journals of biodiversity science that mention " + h.name() + ", found by Garrulus.", "/name/" + n));
  }

  @GetMapping("/taxon/{id}")
  public ResponseEntity<String> taxon(@PathVariable String id) {
    if (!TAXON_ID.matcher(id).matches()) return page(null);
    NameMapper.UsageName u = names.usage(id);
    // a taxon no name of the index is matched to still has a page (the SPA asks ChecklistBank): a neutral preview
    String name = u == null ? "Taxon " + id : u.name();
    return page(new Preview(name, "Papers on " + name
        + " and everything below it in the Catalogue of Life, found by Garrulus.", "/taxon/" + id));
  }

  @GetMapping("/source/{id}")
  public ResponseEntity<String> source(@PathVariable String id) {
    Long n = number(id);
    Source s = n == null ? null : sources.getOrSurvivor(n); // a merged journal's page previews the survivor
    if (s == null || !Boolean.TRUE.equals(s.active()) || !PUBLIC_TIERS.contains(s.tier())) return page(null);
    return page(new Preview(s.title(),
        s.title() + ": recent papers and the scientific names in them, found by Garrulus.", "/source/" + s.id()));
  }

  @GetMapping("/collection/{slug}")
  public ResponseEntity<String> collection(@PathVariable String slug) {
    Collection c = collections.bySlug(slug); // the slug as given, like the API
    if (c == null) return page(null);
    return page(collectionPreview(c.slug(), c.title(), c.description()));
  }

  /** The preview of a collection page: its description, or a sentence about the collection when it has none. */
  static Preview collectionPreview(String slug, String title, @Nullable String description) {
    boolean has = description != null && !description.isBlank();
    return new Preview(title, has ? description : title + ": journals of biodiversity science grouped in one collection,"
        + " with the scientific names in their papers, found by Garrulus.", "/collection/" + slug);
  }

  private ResponseEntity<String> page(@Nullable Preview p) {
    String base = indexHtml();
    if (base == null) return ResponseEntity.notFound().build();
    return ResponseEntity.status(p == null ? HttpStatus.NOT_FOUND : HttpStatus.OK)
        .contentType(new MediaType("text", "html", java.nio.charset.StandardCharsets.UTF_8))
        .cacheControl(CacheControl.noCache())
        .body(p == null ? base : withPreview(base, p, publicUrl));
  }

  /** The deployed index.html, read again after a deploy; null when off or unreadable. */
  private synchronized @Nullable String indexHtml() {
    if (index == null) return null;
    try {
      FileTime t = Files.getLastModifiedTime(index);
      if (html == null || !t.equals(readAt)) {
        html = Files.readString(index);
        readAt = t;
      }
      return html;
    } catch (IOException e) {
      LOG.warn("Cannot read the SPA index {}: {}", index, e.toString());
      return html; // the last good copy, if any
    }
  }

  private static @Nullable Long number(String id) {
    try {
      long n = Long.parseLong(id);
      return n > 0 ? n : null;
    } catch (NumberFormatException e) {
      return null;
    }
  }

  /**
   * The index with the page's title ("Garrulus — title" in {@code <title>}, the bare title in og:title), its
   * description (plain text, at most {@value #DESCRIPTION_LENGTH} code points) and its URL. Tags the file lacks are
   * left out; og:url and the canonical link go before {@code </head>}.
   */
  static String withPreview(String html, Preview p, String publicUrl) {
    String title = plain(p.title());
    String description = shorten(plain(p.description()));
    String url = publicUrl + p.path();
    String out = html.replaceFirst("<title>[^<]*</title>",
        Matcher.quoteReplacement("<title>" + escape("Garrulus — " + title) + "</title>"));
    out = content(out, "property", "og:title", title);
    out = content(out, "name", "twitter:title", title);
    out = content(out, "name", "description", description);
    out = content(out, "property", "og:description", description);
    out = content(out, "name", "twitter:description", description);
    String extra = "<meta property=\"og:url\" content=\"" + escape(url) + "\" />\n    <link rel=\"canonical\" href=\""
        + escape(url) + "\" />\n  </head>";
    return out.replaceFirst("</head>", Matcher.quoteReplacement(extra));
  }

  /** Sets the content of the first {@code <meta attr="key" content="…">}, if the file has one. */
  private static String content(String html, String attr, String key, String value) {
    Pattern tag = Pattern.compile("(<meta\\s+" + attr + "=\"" + Pattern.quote(key) + "\"\\s+content=\")[^\"]*(\")");
    return tag.matcher(html).replaceFirst("$1" + Matcher.quoteReplacement(escape(value)) + "$2");
  }

  /**
   * Text without markup and with its HTML entities decoded (OpenAlex abstracts carry "&amp;"), whitespace collapsed:
   * {@link TitleText#clean}, so {@link #escape} encodes each character once.
   */
  static String plain(String s) {
    String c = TitleText.clean(s);
    return c == null ? "" : c;
  }

  /** At most {@value #DESCRIPTION_LENGTH} code points, cut at a word with an ellipsis. */
  static String shorten(String s) {
    if (s.codePointCount(0, s.length()) <= DESCRIPTION_LENGTH) return s;
    String cut = s.substring(0, s.offsetByCodePoints(0, DESCRIPTION_LENGTH));
    int space = cut.lastIndexOf(' ');
    return (space > DESCRIPTION_LENGTH / 2 ? cut.substring(0, space) : cut).strip() + "…";
  }

  static String escape(String s) {
    return s.replace("&", "&amp;").replace("\"", "&quot;").replace("<", "&lt;").replace(">", "&gt;");
  }
}

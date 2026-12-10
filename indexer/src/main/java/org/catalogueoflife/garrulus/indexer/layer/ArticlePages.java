package org.catalogueoflife.garrulus.indexer.layer;

import java.net.URI;
import java.net.http.HttpResponse;
import java.nio.ByteBuffer;
import java.nio.charset.Charset;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.time.DateTimeException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.catalogueoflife.garrulus.indexer.http.CrawlRefused;
import org.catalogueoflife.garrulus.indexer.http.HttpProblem;
import org.catalogueoflife.garrulus.indexer.http.PoliteHttp;
import org.catalogueoflife.garrulus.store.ident.IdScheme;
import org.catalogueoflife.garrulus.store.ident.Issn;
import org.catalogueoflife.garrulus.store.work.TitleText;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;

/**
 * Reads the meta tags of an article's web page ({@code citation_*}, Dublin Core, PRISM, Open Graph) through
 * {@link PoliteHttp}: the one reader the Magtech and the feed layers share. Only the first 512 KB of the body and
 * only its head are looked at. A {@link org.catalogueoflife.garrulus.indexer.http.CrawlRefused} of the crawling policy
 * propagates; so does any other {@link HttpProblem}, which includes every non-2xx answer. A 2xx answer that is not
 * HTML is an empty page.
 */
public final class ArticlePages {

  /** The part of a body that is read. */
  static final int MAX_BYTES = 512 * 1024;
  /** The longest meta tag looked at; a longer one (or one never closed) is skipped. */
  private static final int MAX_TAG = 16 * 1024;

  private static final Pattern META_START = Pattern.compile("<meta[\\s/]", Pattern.CASE_INSENSITIVE);
  private static final Pattern HEAD_END = Pattern.compile("</head\\s*>", Pattern.CASE_INSENSITIVE);
  private static final Pattern ATTR =
      Pattern.compile("([^\\s=/\"'<>]+)(?:\\s*=\\s*(?:\"([^\"]*)\"|'([^']*)'|([^\\s\"'>]+)))?");
  private static final Pattern CHARSET = Pattern.compile("charset\\s*=\\s*[\"']?([A-Za-z0-9_.:-]+)", Pattern.CASE_INSENSITIVE);
  private static final Pattern DATE = Pattern.compile("^\\s*(\\d{4})[-/.](\\d{1,2})(?:[-/.](\\d{1,2}))?(?!\\d)");

  private static final List<String> DATE_KEYS = List.of("citation_publication_date", "citation_date",
      "citation_online_date", "dc.date", "prism.publicationdate");
  /** The article's own date, as far as a page says it: not the online date, Dublin Core's or PRISM's. */
  private static final List<String> PUBLICATION_DATE_KEYS = List.of("citation_publication_date", "citation_date");
  private static final List<String> ISSN_KEYS = List.of("citation_issn", "prism.issn", "prism.eissn");
  /** {@code abstract} is what J-STAGE writes (it has no {@code citation_abstract}); its {@code description} is a site slogan. */
  private static final List<String> ABSTRACT_KEYS =
      List.of("citation_abstract", "dc.description", "dcterms.abstract", "abstract");

  private ArticlePages() {
  }

  /** One meta tag: its key ({@code name}, else {@code property}), the raw content and the tag's {@code lang}. */
  private record Tag(String key, String content, @Nullable String lang) {
  }

  /**
   * The result of {@link #fetch}: {@code meta} is null when nothing could be read; {@code record} says the outcome is
   * worth remembering (a refusal or a page that is not there will not change soon, an outage will).
   */
  public record Fetched(@Nullable PageMeta meta, boolean record) {
  }

  /**
   * Reads a page for a layer that stores its entry from its own data alone when the page cannot be had. A refusal of
   * the crawling policy or a page that cannot be read is no meta; it is worth remembering ({@code record}) unless it is
   * an outage (robots.txt unreadable, a retryable failure): then the read is tried again next run and the caller
   * should stop reading pages of that site for this run.
   */
  public static Fetched fetch(PoliteHttp http, URI page, Logger log) {
    try {
      return new Fetched(read(http, page), true);
    } catch (CrawlRefused e) {
      log.info("Article page {} not read: {}", PoliteHttp.redact(page), e.getMessage());
      return new Fetched(null, e.reason() != CrawlRefused.Reason.ROBOTS_UNAVAILABLE);
    } catch (HttpProblem e) {
      log.warn("Article page {} unreadable ({}); the entry is stored without it", PoliteHttp.redact(page),
          e.getMessage());
      return new Fetched(null, !e.retryable());
    }
  }

  /** A page read through redirects: its meta and the address that answered (the last hop). */
  public record Landed(PageMeta meta, URI uri) {
  }

  public static PageMeta read(PoliteHttp http, URI page) {
    return load(http, page, false, u -> false).meta();
  }

  /**
   * As {@link #read}, for an address that redirects to the page (a DOI): relative links ({@code citation_pdf_url}) are
   * resolved against, and a {@code tdm-reservation} meta is recorded for, the address that answered, not the one asked.
   * A redirect hop that {@code refused} names is not sent ({@link org.catalogueoflife.garrulus.indexer.http.HostRefused}).
   */
  public static Landed readLanded(PoliteHttp http, URI page, Predicate<URI> refused) {
    return load(http, page, true, refused);
  }

  private static Landed load(PoliteHttp http, URI asked, boolean atFinal, Predicate<URI> refused) {
    HttpResponse<byte[]> resp = http.get(asked, Map.of("Accept", "text/html"), null, refused);
    URI page = atFinal && resp.uri() != null ? resp.uri() : asked;
    int status = resp.statusCode();
    if (status < 200 || status >= 300) {
      URI safe = PoliteHttp.redact(asked);
      throw new HttpProblem(safe, status, false, "HTTP " + status + " from article page: " + safe, null);
    }
    String type = resp.headers().firstValue("Content-Type").orElse("");
    String mime = type.split(";", 2)[0].strip().toLowerCase(Locale.ROOT);
    if (!mime.isEmpty() && !mime.equals("text/html") && !mime.equals("application/xhtml+xml")) {
      return new Landed(PageMeta.EMPTY, page);
    }
    byte[] body = resp.body();
    String html = decode(body, Math.min(body.length, MAX_BYTES), type);
    http.observeMeta(page, html);
    return new Landed(parse(page, headOf(html)), page);
  }

  private static String headOf(String html) {
    Matcher end = HEAD_END.matcher(html);
    return end.find() ? html.substring(0, end.start()) : html;
  }

  static PageMeta parse(URI page, String head) {
    List<Tag> tags = tags(head);
    Map<String, List<String>> byKey = new HashMap<>();
    String titleLanguage = null;
    String originalTitle = null;
    boolean tdm = false;
    for (Tag t : tags) {
      byKey.computeIfAbsent(t.key(), k -> new ArrayList<>()).add(t.content());
      if (t.key().equals("tdm-reservation") && t.content().strip().equals("1")) tdm = true;
      if (titleLanguage == null && t.key().equals("citation_title") && t.lang() != null) {
        String lang = t.lang().strip();
        String title = TitleText.clean(t.content());
        if (!lang.isEmpty() && !lang.toLowerCase(Locale.ROOT).startsWith("en") && title != null) {
          titleLanguage = lang;
          originalTitle = title;
        }
      }
    }
    String language = first(byKey, "citation_language"); // dc.language is a site default on some platforms: not read
    List<String> authors = all(byKey, "citation_author");
    if (authors.isEmpty()) authors = all(byKey, "dc.creator");
    String journal = first(byKey, "citation_journal_title");
    if (journal == null) journal = first(byKey, "og:site_name");
    return new PageMeta(doi(byKey), date(byKey, DATE_KEYS), date(byKey, PUBLICATION_DATE_KEYS), language, titleLanguage, originalTitle, abstractHtml(byKey),
        pdfUrl(page, first(byKey, "citation_pdf_url")), authors, issns(byKey), journal, tdm);
  }

  private static @Nullable String doi(Map<String, List<String>> byKey) {
    for (String key : List.of("citation_doi", "dc.identifier", "prism.doi")) {
      for (String v : all(byKey, key)) {
        String doi = IdScheme.DOI.normalise(v);
        if (doi != null) return doi;
      }
    }
    return null;
  }

  private static @Nullable LocalDate date(Map<String, List<String>> byKey, List<String> keys) {
    for (String key : keys) {
      for (String v : all(byKey, key)) {
        LocalDate d = date(v);
        if (d != null) return d;
      }
    }
    return null;
  }

  /** yyyy-mm-dd, yyyy/mm/dd or yyyy-mm (day 1), with anything after it (a time); a year alone or text is null. */
  static @Nullable LocalDate date(@Nullable String s) {
    if (s == null) return null;
    Matcher m = DATE.matcher(s);
    if (!m.find()) return null;
    try {
      return LocalDate.of(Integer.parseInt(m.group(1)), Integer.parseInt(m.group(2)),
          m.group(3) == null ? 1 : Integer.parseInt(m.group(3)));
    } catch (DateTimeException e) {
      return null;
    }
  }

  private static List<String> issns(Map<String, List<String>> byKey) {
    Set<String> out = new LinkedHashSet<>();
    for (String key : ISSN_KEYS) {
      for (String v : all(byKey, key)) {
        String issn = Issn.normalise(v);
        if (issn != null) out.add(issn);
      }
    }
    return List.copyOf(out);
  }

  private static @Nullable String abstractHtml(Map<String, List<String>> byKey) {
    for (String key : ABSTRACT_KEYS) {
      for (String raw : byKey.getOrDefault(key, List.of())) {
        String v = TitleText.decode(raw).strip();
        if (!v.isEmpty()) return v;
      }
    }
    return null;
  }

  private static @Nullable String pdfUrl(URI page, @Nullable String raw) {
    if (raw == null) return null;
    try {
      URI u = page.resolve(raw.strip());
      String scheme = u.getScheme();
      return u.getHost() != null && ("http".equalsIgnoreCase(scheme) || "https".equalsIgnoreCase(scheme))
          ? u.toString() : null;
    } catch (IllegalArgumentException e) {
      return null;
    }
  }

  private static @Nullable String first(Map<String, List<String>> byKey, String key) {
    List<String> l = all(byKey, key);
    return l.isEmpty() ? null : l.getFirst();
  }

  /** The cleaned, non-empty values of a key in page order. */
  private static List<String> all(Map<String, List<String>> byKey, String key) {
    List<String> out = new ArrayList<>();
    for (String raw : byKey.getOrDefault(key, List.of())) {
      String v = TitleText.clean(raw);
      if (v != null) out.add(v);
    }
    return out;
  }

  /** Every meta tag with a name (or property) and a content, in page order. Tags are scanned with their quotes. */
  private static List<Tag> tags(String head) {
    List<Tag> out = new ArrayList<>();
    Matcher start = META_START.matcher(head);
    int from = 0;
    while (start.find(from)) {
      int open = start.end() - 1; // the character after "<meta"
      int close = tagEnd(head, open);
      if (close < 0) {
        from = start.end();
        continue;
      }
      from = close + 1;
      String name = null;
      String property = null;
      String content = null;
      String lang = null;
      Matcher a = ATTR.matcher(head.substring(open, close));
      while (a.find()) {
        String v = a.group(2) != null ? a.group(2) : a.group(3) != null ? a.group(3) : a.group(4);
        if (v == null) continue;
        switch (a.group(1).toLowerCase(Locale.ROOT)) {
          case "name" -> name = name == null ? v : name;
          case "property" -> property = property == null ? v : property;
          case "content" -> content = content == null ? v : content;
          case "lang", "xml:lang" -> lang = lang == null ? v : lang;
          default -> { }
        }
      }
      String key = name != null ? name : property;
      if (key != null && content != null) out.add(new Tag(key.strip().toLowerCase(Locale.ROOT), content, lang));
    }
    return out;
  }

  /** The index of the {@code >} that closes the tag whose attributes start at {@code from}, or -1. */
  private static int tagEnd(String s, int from) {
    char quote = 0;
    int limit = Math.min(s.length(), from + MAX_TAG);
    for (int i = from; i < limit; i++) {
      char c = s.charAt(i);
      if (quote != 0) {
        if (c == quote) quote = 0;
      } else if (c == '"' || c == '\'') {
        quote = c;
      } else if (c == '>') {
        return i;
      }
    }
    return -1;
  }

  /** UTF-8 unless the Content-Type or a {@code <meta charset>} in the first bytes says otherwise; never throws. */
  private static String decode(byte[] body, int length, String contentType) {
    Charset cs = charset(contentType);
    if (cs == null) {
      String probe = new String(body, 0, Math.min(length, 4096), StandardCharsets.ISO_8859_1);
      Matcher m = META_START.matcher(probe);
      while (cs == null && m.find()) {
        int end = probe.indexOf('>', m.end());
        Matcher c = CHARSET.matcher(probe.substring(m.end(), end < 0 ? probe.length() : end));
        if (c.find()) cs = charset(c.group(0));
      }
    }
    if (cs == null) cs = StandardCharsets.UTF_8;
    try {
      return cs.newDecoder().onMalformedInput(CodingErrorAction.REPLACE).onUnmappableCharacter(CodingErrorAction.REPLACE)
          .decode(ByteBuffer.wrap(body, 0, length)).toString();
    } catch (java.nio.charset.CharacterCodingException e) {
      return new String(body, 0, length, StandardCharsets.UTF_8);
    }
  }

  private static @Nullable Charset charset(String text) {
    Matcher m = CHARSET.matcher(text);
    if (!m.find()) return null;
    try {
      return Charset.forName(m.group(1));
    } catch (RuntimeException e) { // unknown or illegal name
      return null;
    }
  }
}

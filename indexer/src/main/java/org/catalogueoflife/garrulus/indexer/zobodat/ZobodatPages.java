package org.catalogueoflife.garrulus.indexer.zobodat;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.jsoup.nodes.Node;
import org.jsoup.nodes.TextNode;
import org.jspecify.annotations.Nullable;

/**
 * Reads the literature pages of ZOBODAT (zobodat.at), which has no feed, OAI or API: the series index
 * ({@code publikation_series.php}), a series page with its volumes, newest first and 100 to a page
 * ({@code &volumes_p=2}), and a volume page with its articles. Parsing only: nothing here makes a request.
 *
 * <p>A volume's list entry reads {@code <label> (<year>): <title>}; an article's citation line reads {@code
 * <authors> (<year>): <title> – <series> – <label>: <pages>.}, the authors linked to {@code personen.php} or plain text.
 * The title is cut from the right by the suffix, never split at the first dash: titles contain " – " themselves, and
 * the German and English halves of a title are kept together.
 */
public final class ZobodatPages {

  private ZobodatPages() {}

  /** A series of the index. */
  public record SeriesRef(int id, String title) {}

  /**
   * A volume of a series page.
   *
   * @param label what the site calls the volume, e.g. {@code 24_5} or {@code 13}
   * @param year the year in brackets, the later one of a range ({@code 2014-2015} gives 2015); null when there is none
   */
  public record Volume(int id, String label, @Nullable Integer year, String title) {}

  /**
   * A series page.
   *
   * @param issns the ISSNs of the header, hyphenated, empty when it has none
   * @param homepage the {@code URL:} of the header
   * @param volumes newest first
   * @param next the next page of volumes, null on the last page
   */
  public record SeriesPage(String title, List<String> issns, @Nullable URI homepage, List<Volume> volumes,
      @Nullable URI next) {}

  /**
   * An article of a volume page.
   *
   * @param id the {@code publikation_articles.php} id
   * @param year the year of the citation line (the later one of a range), null when it gives none
   * @param title the title as the site prints it, German and English together
   * @param pages as printed ({@code 43 - 64}, {@code 76}), null when none
   * @param pdf the PDF, null when the entry has none
   */
  public record Article(int id, List<String> authors, @Nullable Integer year, String title, @Nullable String pages,
      @Nullable URI pdf) {}

  private static final Pattern ID = Pattern.compile("[?&]id=(\\d{1,9})(?!\\d)");
  private static final Pattern ISSN = Pattern.compile("ISSN\\b[^0-9\\n]{0,25}(\\d{4})-?(\\d{3}[\\dXx])");
  /** {@code (2026)}, {@code (2014-2015)} and the empty {@code ()}, followed by the colon after the year. */
  private static final Pattern YEAR_COLON = Pattern.compile("\\(\\s*(?:(\\d{4})(?:\\s*[-–/]\\s*(\\d{4}))?)?\\s*\\):\\s*");
  private static final Pattern VOLUME_YEAR = Pattern.compile("^(.+?)\\s+" + YEAR_COLON.pattern() + "(.*)$", Pattern.DOTALL);
  private static final Pattern VOLUME_PLAIN = Pattern.compile("^(.+?):\\s*(.*)$", Pattern.DOTALL);
  /**
   * The head of a citation line: the authors (no colons; a bracket such as a nickname {@code (Max)} is fine), then the first {@code (2026):} or {@code
   * (2014-2015):} of the line. Anchored at the start, so a {@code (1758): } inside the title is not taken for it.
   */
  private static final Pattern ARTICLE_HEAD =
      Pattern.compile("^((?:[^():]|\\((?!\\s*\\d{4})[^()]*\\))*?)\\s*\\(\\s*(\\d{4})(?:\\s*[-–/]\\s*(\\d{4}))?\\s*\\):\\s*(.*)$", Pattern.DOTALL);
  /** The suffix of a series name that is given but whose label differs: the label is what follows up to the first colon. */
  private static final String ANY_LABEL = "\\s[–-]\\s([^:]+?):\\s*(.*?)\\.?\\s*$";
  /** The last two dashes cut, for a series name the caller gave differently from the citation (no dash in the name). */
  private static final Pattern LAST_TWO_GROUPS =
      Pattern.compile("^(.*)\\s–\\s[^–]+?\\s–\\s([^:–]+):\\s*(.*?)\\.?\\s*$", Pattern.DOTALL);
  private static final org.slf4j.Logger LOG = org.slf4j.LoggerFactory.getLogger(ZobodatPages.class);
  private static final String COMMA = "\u0001";

  /** The series of the index ({@code publikation_series.php}), in page order. */
  public static List<SeriesRef> series(Document index) {
    List<SeriesRef> out = new ArrayList<>();
    for (Element li : index.select("li.result")) {
      Element a = li.selectFirst("a[href^=publikation_series.php]");
      Element title = li.selectFirst("div.title");
      Integer id = a == null ? null : id(a.attr("href"));
      if (id == null || title == null || title.text().isBlank()) continue;
      out.add(new SeriesRef(id, clean(title.text())));
    }
    return out;
  }

  /** A series page: header (title, ISSNs, URL), the volumes of this page and the link to the next. */
  public static SeriesPage series(Document page, URI base) {
    Element h1 = page.selectFirst("div.detail-container h1");
    Element header = page.selectFirst("div.detail-container");
    String headerText = header == null ? "" : header.wholeText();
    List<Volume> volumes = new ArrayList<>();
    for (Element li : page.select("li.result")) {
      Element a = li.selectFirst("a[href^=publikation_volumes.php]");
      Element title = li.selectFirst("div.title");
      Integer id = a == null ? null : id(a.attr("href"));
      if (id == null || title == null || title.text().isBlank()) continue;
      volumes.add(volume(id, clean(title.text())));
    }
    return new SeriesPage(h1 == null ? "" : clean(h1.text()), issns(headerText), homepage(header, base), volumes,
        next(page, base));
  }

  /**
   * The articles of a volume page, in page order. The series title and the volume label are those the citation line ends
   * with ({@code – <series> – <label>: <pages>.}); when the label differs there (the volume page may be headed
   * differently), the last two dashes are cut instead.
   */
  public static List<Article> articles(Document volume, String seriesTitle, String volumeLabel, URI base) {
    Pattern exact = Pattern.compile("^(.*)\\s[–-]\\s" + Pattern.quote(seriesTitle) + "\\s[–-]\\s"
        + Pattern.quote(volumeLabel) + ":\\s*(.*?)\\.?\\s*$", Pattern.DOTALL);
    Pattern seriesOnly = Pattern.compile("^(.*)\\s[–-]\\s" + Pattern.quote(seriesTitle) + ANY_LABEL, Pattern.DOTALL);
    boolean dashInSeries = seriesTitle.contains(" – ") || seriesTitle.contains(" - ");
    List<Article> out = new ArrayList<>();
    for (Element li : volume.select("li.result")) {
      Element zitat = li.selectFirst("a[href^=publikation_articles.php]");
      Element line = li.selectFirst("div.title");
      Integer id = zitat == null ? null : id(zitat.attr("href"));
      if (id == null || line == null) continue;
      String text = clean(line.text());
      Matcher h = ARTICLE_HEAD.matcher(text);
      if (!h.matches()) {
        LOG.warn("ZOBODAT article {} skipped: no '(year):' after the authors in '{}'", id, shorten(text));
        continue;
      }
      List<String> authors = authors(h.group(1), line);
      Integer year = year(h.group(2), h.group(3));
      String rest = h.group(4);
      // the exact series and label, else the series alone, else (only for a series without a dash) the last two groups
      Matcher s = exact.matcher(rest);
      int pagesGroup = 2;
      if (!s.matches()) {
        pagesGroup = 3;
        s = seriesOnly.matcher(rest);
        if (!s.matches() && !dashInSeries) s = LAST_TWO_GROUPS.matcher(rest);
      }
      if (!s.matches()) {
        LOG.warn("ZOBODAT article {} skipped: no ' – series – label: pages' at the end of '{}'", id, shorten(text));
        continue;
      }
      String title = s.group(1).strip();
      String pages = s.group(pagesGroup).strip();
      if (title.isBlank()) continue;
      Element pdf = li.selectFirst("a[href^=pdf/], a[href^=/pdf/]");
      out.add(new Article(id, authors, year, title, pages.isEmpty() ? null : pages,
          pdf == null ? null : resolve(base, pdf.attr("href"))));
    }
    return out;
  }

  private static String shorten(String s) {
    return s.length() <= 160 ? s : s.substring(0, 160) + "...";
  }

  /** The next page of a list (the paginator's next arrow), resolved against the document's own location, or null. */
  public static @Nullable URI next(Document page) {
    String loc = page.location();
    return next(page, loc == null || loc.isBlank() ? null : URI.create(loc));
  }

  /** The next page of a list (the paginator's next arrow), resolved against {@code base}, or null on the last page. */
  public static @Nullable URI next(Document page, @Nullable URI base) {
    Element a = page.selectFirst("div.paginator span.arrow.next a[href]");
    if (a == null) return null;
    return resolve(base, a.attr("href"));
  }

  /** {@code <label> (<year>): <title>}; without the brackets the text before the first colon is the label. */
  static Volume volume(int id, String text) {
    Matcher m = VOLUME_YEAR.matcher(text);
    if (m.matches()) return new Volume(id, m.group(1).strip(), year(m.group(2), m.group(3)), m.group(4).strip());
    m = VOLUME_PLAIN.matcher(text);
    if (m.matches()) return new Volume(id, m.group(1).strip(), null, m.group(2).strip());
    return new Volume(id, text, null, text);
  }

  private static @Nullable Integer year(@Nullable String first, @Nullable String second) {
    String y = second != null ? second : first;
    return y == null ? null : Integer.valueOf(y);
  }

  /** The names before the year, split at commas; a linked name that has a comma itself stays whole. */
  private static List<String> authors(String head, Element line) {
    for (Element a : line.select("a[href^=personen.php]")) {
      String name = clean(a.text());
      if (name.contains(",")) head = head.replace(name, name.replace(",", COMMA));
    }
    List<String> out = new ArrayList<>();
    for (String part : head.split(",")) {
      String name = clean(part.replace(COMMA, ","));
      if (!name.isEmpty()) out.add(name);
    }
    return out;
  }

  private static List<String> issns(String header) {
    Set<String> out = new LinkedHashSet<>();
    Matcher m = ISSN.matcher(header);
    while (m.find()) out.add(m.group(1) + "-" + m.group(2).toUpperCase(Locale.ROOT));
    return List.copyOf(out);
  }

  /** The link that follows the text {@code URL:} in the header. */
  private static @Nullable URI homepage(@Nullable Element header, URI base) {
    if (header == null) return null;
    for (Element a : header.select("a[href]")) {
      Node prev = a.previousSibling();
      if (!(prev instanceof TextNode t)) continue;
      String before = t.getWholeText().stripTrailing();
      if (!before.regionMatches(true, Math.max(0, before.length() - 4), "URL:", 0, 4)) continue;
      String href = a.attr("href").strip();
      if (href.regionMatches(true, 0, "www.", 0, 4)) href = "http://" + href;
      URI uri = resolve(base, href);
      if (uri != null && uri.getScheme() != null && uri.getScheme().toLowerCase(Locale.ROOT).startsWith("http")) {
        return uri;
      }
    }
    return null;
  }

  private static @Nullable Integer id(String href) {
    Matcher m = ID.matcher(href);
    return m.find() ? Integer.valueOf(m.group(1)) : null;
  }

  /** Whitespace (line breaks, non-breaking spaces) folded to single spaces. */
  private static String clean(String s) {
    return s.replace('\u00a0', ' ').replaceAll("\\s+", " ").strip();
  }

  /**
   * Resolves a link against the page. A reference of only a query ({@code ?id=2853&volumes_p=2}) keeps the page's path,
   * which {@link URI#resolve} does not do; an unencoded space is encoded.
   */
  private static @Nullable URI resolve(@Nullable URI base, String href) {
    String h = href.strip().replace(" ", "%20");
    if (h.isEmpty()) return null;
    try {
      if (base != null && h.startsWith("?")) {
        String path = base.getRawPath() == null ? "" : base.getRawPath();
        return new URI(base.getScheme() + "://" + base.getRawAuthority() + path + h);
      }
      URI uri = new URI(h);
      return base == null ? uri : base.resolve(uri);
    } catch (URISyntaxException | IllegalArgumentException e) {
      return null;
    }
  }
}

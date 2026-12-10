package org.catalogueoflife.garrulus.indexer.layer.feed;

import java.time.DateTimeException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.catalogueoflife.garrulus.finder.api.FinderJson;
import org.catalogueoflife.garrulus.indexer.content.LicencePolicy;
import org.catalogueoflife.garrulus.indexer.layer.HarvestedWork;
import org.catalogueoflife.garrulus.store.content.PdfCandidate;
import org.catalogueoflife.garrulus.store.ident.IdScheme;
import org.catalogueoflife.garrulus.store.ident.Identifier;
import org.catalogueoflife.garrulus.store.work.Layer;
import org.catalogueoflife.garrulus.store.work.TitleText;
import org.catalogueoflife.garrulus.store.work.Work;
import org.jspecify.annotations.Nullable;

/**
 * Maps a parsed feed item to a work of the {@link Layer#FEED} layer: the title, a DOI and page URLs as identifiers, the
 * date, volume, issue, pages and authors the feed gives, a licence code from its rights statements and an abstract
 * cleaned by {@link FeedAbstracts}. The feed ranks below every other layer, so any field another layer has wins. A date
 * more than a week ahead (Wiley and T&F feeds give the issue date) is dropped, so the work is placed by when it was seen.
 *
 * <p>The abstract goes into {@code abstract_jats} with {@code abstract_jats_source} FEED; {@code abstract_source}
 * stays null because its CHECK constraint does not list FEED. The journal name and ISSNs of an item are not stored:
 * the route knows its source.
 */
public final class FeedItems {

  /** Items that are no articles, by category (whole value) or as the whole title or its start before a colon or dash. */
  private static final Set<String> SKIPPED_CATEGORIES = Set.of("editorial", "editorials", "news", "announcement",
      "announcements", "call for papers", "calls for papers", "event", "events", "obituary", "obituaries");
  /** The word alone, or followed by a colon or a dash with spaces ("Editorial: …", "News – …"); never "Event-related …". */
  private static final Pattern SKIPPED_TITLE = Pattern.compile(
      "(?i)^(?:editorials?|news|announcements?|calls? for papers|events?|obituar(?:y|ies)|in memoriam)"
          + "(?:\\s{0,3}[:–—].*|\\s-\\s.*)?$|^obituary\\s.*$", Pattern.DOTALL);
  private static final Set<String> ERRATUM_CATEGORIES = Set.of("erratum", "errata", "corrigendum", "corrigenda",
      "correction", "corrections");
  /** The notice forms only: "Erratum", "Corrigendum: …", "Correction to …"; "Corrections in the genus …" is an article. */
  private static final Pattern ERRATUM_TITLE = Pattern.compile(
      "(?i)^(?:erratum|errata|corrigendum|corrigenda|corrections?)(?:\\s{0,3}:.*|\\s(?:to|for|on)\\b.*)?$", Pattern.DOTALL);
  /** MDPI writes the citation into the title: {@code Diversity, Vol. 18, Pages 777: The title}. */
  private static final Pattern CITATION_PREFIX = Pattern.compile(
      "^[^:]{1,120}?,\\s*Vol\\.\\s*\\d+,\\s*(?:Pages?|Article|No\\.)\\s*[\\w.-]+:\\s+(?=\\S)");

  private static final Pattern ISO_DATE = Pattern.compile("^(\\d{4})-(\\d{2})(?:-(\\d{2}))?(?:[T\\s].*)?$", Pattern.DOTALL);
  private static final Pattern YEAR = Pattern.compile("^(\\d{4})$");
  /** RFC 1123 / 822: {@code Tue, 8 Dec 2026 18:51:34 +0000}, also {@code 9 Dec 2026}, zone names and 2-digit years. */
  private static final Pattern RFC_DATE = Pattern.compile(
      "^(?:[A-Za-z]{3,9},?\\s+)?(\\d{1,2})\\s+([A-Za-z]{3,9})\\.?,?\\s+(\\d{4}|\\d{2})(?:\\s.*)?$", Pattern.DOTALL);
  private static final List<String> MONTHS = List.of("jan", "feb", "mar", "apr", "may", "jun", "jul", "aug", "sep", "oct",
      "nov", "dec");

  /** {@code Creative Commons Attribution-NonCommercial 4.0 International} and the like, without the version. */
  private static final Pattern CC_WORDS = Pattern.compile(
      "^(?:creative commons )?attribution((?:[\\s,-]+(?:non-?commercial|no-?derivatives?|no-?derivs|share-?alike))*)"
          + "(?:\\s+v?\\d\\.\\d)?(?:\\s+(?:international|unported|generic|licen[cs]e|public))*$");

  private FeedItems() {}

  /** Items dated further ahead than this many days (an issue date) are placed by their first-seen day (HitWindow). */
  static final int FUTURE_DAYS = 7;

  /**
   * @param todayUtc the current UTC day: a date more than {@value #FUTURE_DAYS} days after it is not kept
   * @return the work, or null for an item to skip: no title once cleaned, a placeholder title, or an editorial, news,
   *     announcement, call for papers, event or obituary item
   */
  public static @Nullable HarvestedWork toHarvested(FeedItem item, long sourceId, LocalDate todayUtc) {
    String title = cleanTitle(item.title());
    if (title == null || TitleText.isPlaceholder(title)) return null;
    if (skipped(title, item.categories())) return null;

    List<Identifier> ids = new ArrayList<>();
    Identifier doi = IdScheme.id(IdScheme.DOI, item.doi());
    if (doi != null) ids.add(doi);
    addUrl(ids, item.link() == null ? null : item.link().toString());
    String guid = item.guid();
    if (guid != null && guid.regionMatches(true, 0, "http", 0, 4)) addUrl(ids, guid);

    Parsed date = date(item.date(), todayUtc);
    String abs = FeedAbstracts.toJats(item.abstractHtml(), title);
    Work w = new Work(null, null, doi == null ? null : doi.value(), sourceId, title, date.date, date.year,
        blankToNull(item.volume()), blankToNull(item.issue()), pages(item), authors(item.authors()),
        erratum(title, item.categories()) ? "erratum" : "article", null, null, licence(item.rights()), null, null, null,
        null, null, null, null, null, null, null, null, abs, null, null, null, null, abs == null ? null : "FEED", null);
    List<PdfCandidate> pdfs = new ArrayList<>();
    for (java.net.URI u : item.pdfLinks()) pdfs.add(new PdfCandidate(u.toString(), "FEED", w.license(), false));
    return new HarvestedWork(w, Layer.FEED, ids, null, List.of(), null, null, pdfs);
  }

  // ---- title ----

  /**
   * The title as text: markup and entities removed ({@link TitleText#clean} decodes repeatedly, which undoes the
   * double escaping MDPI writes), an MDPI citation prefix dropped. Null when nothing is left.
   */
  static @Nullable String cleanTitle(@Nullable String raw) {
    String t = TitleText.clean(raw);
    if (t == null) return null;
    Matcher m = CITATION_PREFIX.matcher(t);
    if (m.find()) t = t.substring(m.end()).strip();
    return t.isEmpty() ? null : t;
  }

  private static boolean skipped(String title, List<String> categories) {
    for (String c : categories) if (SKIPPED_CATEGORIES.contains(normCategory(c))) return true;
    return SKIPPED_TITLE.matcher(title).matches();
  }

  private static boolean erratum(String title, List<String> categories) {
    for (String c : categories) if (ERRATUM_CATEGORIES.contains(normCategory(c))) return true;
    return ERRATUM_TITLE.matcher(title).matches();
  }

  private static String normCategory(String c) {
    return c.strip().toLowerCase(Locale.ROOT).replaceAll("\\s+", " ");
  }

  // ---- identifiers ----

  private static void addUrl(List<Identifier> ids, @Nullable String url) {
    Identifier id = IdScheme.id(IdScheme.URL, url);
    if (id != null && !ids.contains(id)) ids.add(id);
  }

  // ---- date ----

  private record Parsed(@Nullable LocalDate date, @Nullable Short year) {}

  /** The date as written (its own zone): an ISO date or date-time, an RFC 1123/822 date, {@code yyyy-mm}, a year. */
  private static Parsed date(@Nullable String raw, LocalDate todayUtc) {
    Parsed p = parse(raw);
    LocalDate latest = todayUtc.plusDays(FUTURE_DAYS);
    boolean ahead = p.date != null ? p.date.isAfter(latest) : p.year != null && p.year > todayUtc.getYear();
    return ahead ? new Parsed(null, null) : p;
  }

  /** The calendar day a feed date gives, as written (no zone shift, no future cut); null for a bare year or an unreadable date. */
  public static @Nullable LocalDate dateOf(@Nullable String raw) {
    return parse(raw).date;
  }

  private static Parsed parse(@Nullable String raw) {
    if (raw == null) return new Parsed(null, null);
    String s = raw.strip();
    try {
      Matcher m = ISO_DATE.matcher(s);
      if (m.matches()) {
        int y = Integer.parseInt(m.group(1));
        int mo = Integer.parseInt(m.group(2));
        int d = m.group(3) == null ? 1 : Integer.parseInt(m.group(3));
        return of(LocalDate.of(y, mo, d));
      }
      m = RFC_DATE.matcher(s);
      if (m.matches()) {
        int mo = MONTHS.indexOf(m.group(2).substring(0, 3).toLowerCase(Locale.ROOT)) + 1;
        if (mo == 0) return new Parsed(null, null);
        int y = Integer.parseInt(m.group(3));
        if (m.group(3).length() == 2) y += y < 70 ? 2000 : 1900;
        return of(LocalDate.of(y, mo, Integer.parseInt(m.group(1))));
      }
      m = YEAR.matcher(s);
      if (m.matches()) return new Parsed(null, (short) Integer.parseInt(m.group(1)));
    } catch (DateTimeException | NumberFormatException e) {
      // an impossible date such as 2026-13-45 or 31 Feb 2026: no date
    }
    return new Parsed(null, null);
  }

  private static Parsed of(LocalDate d) {
    return new Parsed(d, (short) d.getYear());
  }

  // ---- bibliographic fields ----

  private static @Nullable String pages(FeedItem item) {
    String first = blankToNull(item.firstPage());
    String last = blankToNull(item.lastPage());
    if (first == null) return last;
    return last == null || last.equals(first) ? first : first + "-" + last;
  }

  private static @Nullable String blankToNull(@Nullable String s) {
    return s == null || s.isBlank() ? null : s.strip();
  }

  /**
   * The feed's authors as the JSON the work stores. An entry may list several authors: it is split at semicolons, or at
   * commas (and " and ", " & ") when every piece has more than one word, so that "Smith, J." stays whole. An entry
   * with a digit is an affiliation run (Taylor &amp; Francis puts the affiliations into the creator) and is left out.
   */
  private static String authors(List<String> entries) {
    List<Map<String, String>> out = new ArrayList<>();
    for (String entry : entries) {
      if (entry.chars().anyMatch(Character::isDigit)) continue;
      String e = entry.replace(" and ", ", ").replace(" & ", ", ");
      List<String> names = new ArrayList<>();
      if (e.indexOf(';') >= 0) {
        for (String p : e.split(";")) names.add(p);
      } else if (e.indexOf(',') >= 0 && java.util.Arrays.stream(e.split(",")).allMatch(p -> p.strip().indexOf(' ') > 0)) {
        for (String p : e.split(",")) names.add(p);
      } else {
        names.add(entry);
      }
      for (String n : names) {
        String name = n.strip();
        if (!name.isEmpty()) out.add(new LinkedHashMap<>(Map.of("name", name)));
      }
    }
    return FinderJson.mapper().writeValueAsString(out);
  }

  // ---- licence ----

  /** The code of the first rights value that maps to a licence; null when none does. */
  private static @Nullable String licence(List<String> rights) {
    for (String r : rights) {
      String code = licenceCode(r);
      if (code != null) return code;
    }
    return null;
  }

  private static @Nullable String licenceCode(String value) {
    String v = value.strip().replaceAll("\\s+", " ");
    if (v.isEmpty()) return null;
    if (v.regionMatches(true, 0, "http", 0, 4)) return LicencePolicy.urlCode(v);
    String code = LicencePolicy.normalise(v);
    if (LicencePolicy.isCode(code)) return code;
    String words = v.toLowerCase(Locale.ROOT).replaceAll("\\s*\\([^)]*\\)", "").strip();
    Matcher m = CC_WORDS.matcher(words);
    if (!m.matches()) return null;
    String terms = m.group(1);
    StringBuilder sb = new StringBuilder("cc-by");
    if (terms.contains("noncommercial") || terms.contains("non-commercial")) sb.append("-nc");
    if (terms.contains("noderiv") || terms.contains("no-deriv")) sb.append("-nd");
    if (terms.contains("sharealike") || terms.contains("share-alike")) sb.append("-sa");
    return sb.toString();
  }
}

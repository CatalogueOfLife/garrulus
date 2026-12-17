package org.catalogueoflife.garrulus.indexer.layer.datacite;

import java.net.URI;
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
import org.catalogueoflife.garrulus.indexer.layer.TextIn;
import org.catalogueoflife.garrulus.indexer.layer.feed.FeedAbstracts;
import org.catalogueoflife.garrulus.indexer.licence.LicenceMisses;
import org.catalogueoflife.garrulus.store.content.PdfCandidate;
import org.catalogueoflife.garrulus.store.ident.IdScheme;
import org.catalogueoflife.garrulus.store.ident.Identifier;
import org.catalogueoflife.garrulus.store.lang.LanguageCodes;
import org.catalogueoflife.garrulus.store.work.Layer;
import org.catalogueoflife.garrulus.store.work.TitleText;
import org.catalogueoflife.garrulus.store.work.Work;
import org.jspecify.annotations.Nullable;
import tools.jackson.databind.JsonNode;

/**
 * Maps a DataCite DOI record ({@code data[]} of {@code /dois}) to a {@link HarvestedWork} of the {@link
 * Layer#DATACITE} layer. The work carries its DOI only (DataCite has no other identifier).
 *
 * <ul>
 *   <li>The title is the first one without a {@code titleType}; later ones of another language and {@code
 *   TranslatedTitle}s are PARALLEL versions (Faunitaxys registers English and French titles, both untyped).</li>
 *   <li>The date is the {@code Issued} date when it is a full date, else the year ({@code Issued} year, else {@code
 *   publicationYear}). The container is empty for most journals; when it is there it gives volume, issue and pages.</li>
 *   <li>The licence is read from {@code rightsList[].rightsUri}, then from {@code rightsIdentifier}.</li>
 *   <li>The abstract is a {@code descriptionType} {@code Abstract} through {@link FeedAbstracts#toJats}, the one in the
 *   record's language (else the title's, else the first); abstracts of other languages are PARALLEL.</li>
 * </ul>
 *
 * Null when the record's {@code resourceTypeGeneral} is not among the route's types (Faunitaxys registers {@code
 * Text}, the default also keeps {@code JournalArticle}), when {@code urlHost} is given and the landing page is not on
 * that host, or when the record has no DOI or title.
 */
public final class DataCiteRecords {

  /** {@code resourceTypeGeneral} values kept unless the route says otherwise, lower case. */
  public static final Set<String> DEFAULT_TYPES = Set.of("journalarticle", "text");
  private static final Pattern DATE = Pattern.compile("^(\\d{4})(?:-(\\d{2})(?:-(\\d{2}))?)?.*$", Pattern.DOTALL);
  private static final Pattern ORCID_URL = Pattern.compile("^https?://(?:www\\.)?orcid\\.org/", Pattern.CASE_INSENSITIVE);

  private DataCiteRecords() {
  }

  /** The route's {@code types} (lower case), else {@link #DEFAULT_TYPES}. */
  public static Set<String> types(JsonNode cfg) {
    JsonNode t = cfg.path("types");
    if (!t.isArray()) return DEFAULT_TYPES;
    Set<String> out = new java.util.LinkedHashSet<>();
    for (JsonNode v : t) {
      String s = v.asString("").strip().toLowerCase(Locale.ROOT);
      if (!s.isEmpty()) out.add(s);
    }
    return out.isEmpty() ? DEFAULT_TYPES : Set.copyOf(out);
  }

  /**
   * @param types lower-case {@code resourceTypeGeneral} values to keep
   * @param urlHost keep only records whose landing page is on this host or a subdomain of it; null: no check
   */
  public static @Nullable HarvestedWork toHarvested(JsonNode record, long sourceId, Set<String> types,
      @Nullable String urlHost) {
    return toHarvested(record, sourceId, types, urlHost, true);
  }

  /** As above; {@code countLicences} false (a route's verification) leaves unmapped licences uncounted: only a harvest counts them. */
  public static @Nullable HarvestedWork toHarvested(JsonNode record, long sourceId, Set<String> types,
      @Nullable String urlHost, boolean countLicences) {
    JsonNode a = record.path("attributes");
    String type = text(a.path("types"), "resourceTypeGeneral");
    if (type == null || !types.contains(type.toLowerCase(Locale.ROOT))) return null;
    if (urlHost != null && !onHost(text(a, "url"), urlHost)) return null;
    Identifier doi = IdScheme.id(IdScheme.DOI, text(a, "doi"));
    if (doi == null) return null;

    String title = null;
    String titleLang = null;
    List<TextIn> texts = new ArrayList<>();
    for (JsonNode t : a.path("titles")) {
      String clean = TitleText.clean(text(t, "title"));
      if (clean == null || clean.isBlank()) continue;
      String lang = LanguageCodes.normalise(text(t, "lang"));
      String titleType = text(t, "titleType");
      if (titleType == null) {
        if (title == null) {
          title = clean;
          titleLang = lang;
        } else if (lang != null && !lang.equals(titleLang)) {
          texts.add(new TextIn("TITLE", lang, "PARALLEL", clean));
        }
      } else if ("TranslatedTitle".equalsIgnoreCase(titleType)) {
        texts.add(new TextIn("TITLE", lang, "PARALLEL", clean));
      }
    }
    if (title == null) return null;

    String declared = text(a, "language");
    String language = LanguageCodes.normalise(declared);
    String abs = null;
    String absLang = null;
    for (JsonNode d : abstractsByPreference(a.path("descriptions"), language, titleLang)) {
      String html = text(d, "description");
      String lang = LanguageCodes.normalise(text(d, "lang"));
      String jats = FeedAbstracts.toJats(html, title);
      if (jats == null) continue;
      if (abs == null) {
        abs = jats;
        absLang = lang;
      } else if (lang != null && !lang.equals(absLang)) {
        String plain = TitleText.clean(html);
        if (plain != null && !plain.isBlank()) texts.add(new TextIn("ABSTRACT", lang, "PARALLEL", plain));
      }
    }

    LocalDate date = null;
    Short year = null;
    for (JsonNode d : a.path("dates")) {
      if (!"Issued".equalsIgnoreCase(d.path("dateType").asString(""))) continue;
      Matcher dm = DATE.matcher(d.path("date").asString("").strip());
      if (!dm.matches()) continue;
      int y = Integer.parseInt(dm.group(1));
      year = (short) y;
      if (dm.group(2) != null && dm.group(3) != null) {
        try {
          date = LocalDate.of(y, Integer.parseInt(dm.group(2)), Integer.parseInt(dm.group(3)));
        } catch (DateTimeException e) {
          date = null;
        }
      }
      break;
    }
    if (year == null && a.path("publicationYear").canConvertToInt() && a.path("publicationYear").asInt() > 0) {
      year = (short) a.path("publicationYear").asInt();
    }

    JsonNode container = a.path("container");
    String first = text(container, "firstPage");
    String last = text(container, "lastPage");
    String pages = first == null ? null : last == null || last.equals(first) ? first : first + "-" + last;
    List<String> licenceValues = licenceValues(a.path("rightsList"));
    String license = license(licenceValues, doi.value(), countLicences);
    Work w = new Work(null, null, doi.value(), sourceId, title, date, year, text(container, "volume"),
        text(container, "issue"), pages, authors(a.path("creators")), "article", language, null, license, null,
        null, null, null, null, null, null, null, null, null, null, abs, null, null, null, null,
        abs == null ? null : "DATACITE", null);
    return new HarvestedWork(w, Layer.DATACITE, List.of(doi), declared, texts, titleLang, absLang,
        pdfCandidates(a, license), licenceValues);
  }

  /**
   * The record's {@code contentUrl} values (a string or a list) that are PDFs as repository candidates: a path ending
   * {@code .pdf}, or any content URL of a record whose {@code formats} say {@code application/pdf} or whose resource
   * type names a PDF.
   */
  static List<PdfCandidate> pdfCandidates(JsonNode attributes, @Nullable String licence) {
    List<String> urls = new ArrayList<>();
    JsonNode cu = attributes.path("contentUrl");
    if (cu.isArray()) {
      for (JsonNode u : cu) {
        String s = u.asString("").strip();
        if (!s.isEmpty()) urls.add(s);
      }
    } else if (!cu.isMissingNode() && !cu.isNull() && !cu.asString("").isBlank()) {
      urls.add(cu.asString("").strip());
    }
    boolean typed = false;
    for (JsonNode f : attributes.path("formats")) {
      if (f.asString("").toLowerCase(Locale.ROOT).contains("pdf")) typed = true;
    }
    List<PdfCandidate> out = new ArrayList<>();
    for (String u : urls) {
      String path = u;
      int cut = path.indexOf('#');
      if (cut >= 0) path = path.substring(0, cut);
      cut = path.indexOf('?');
      if (cut >= 0) path = path.substring(0, cut);
      if (typed || path.toLowerCase(Locale.ROOT).endsWith(".pdf")) out.add(new PdfCandidate(u, "DATACITE", licence, true));
    }
    return out;
  }

  /** The Abstract descriptions, those in the record's language first, then those in the title's, then the rest. */
  private static List<JsonNode> abstractsByPreference(JsonNode descriptions, @Nullable String language,
      @Nullable String titleLang) {
    List<JsonNode> preferred = new ArrayList<>();
    List<JsonNode> titleLike = new ArrayList<>();
    List<JsonNode> rest = new ArrayList<>();
    for (JsonNode d : descriptions) {
      if (!"Abstract".equalsIgnoreCase(d.path("descriptionType").asString(""))) continue;
      String lang = LanguageCodes.normalise(text(d, "lang"));
      if (lang != null && lang.equals(language)) preferred.add(d);
      else if (lang != null && lang.equals(titleLang)) titleLike.add(d);
      else rest.add(d);
    }
    preferred.addAll(titleLike);
    preferred.addAll(rest);
    return preferred;
  }

  /** True when the landing page's host is {@code urlHost} or a subdomain of it (case ignored). */
  static boolean onHost(@Nullable String url, String urlHost) {
    if (url == null) return false;
    String host;
    try {
      host = URI.create(url.strip()).getHost();
    } catch (IllegalArgumentException e) {
      return false;
    }
    if (host == null) return false;
    String h = host.toLowerCase(Locale.ROOT);
    String want = urlHost.strip().toLowerCase(Locale.ROOT);
    return h.equals(want) || h.endsWith("." + want);
  }

  /** {@code [{"name":"Given Family","orcid":…},…]} as the stored authors JSON, in the form Crossref's authors have. */
  private static String authors(JsonNode creators) {
    List<Map<String, String>> out = new ArrayList<>();
    for (JsonNode c : creators) {
      String given = text(c, "givenName");
      String family = text(c, "familyName");
      boolean org = "Organizational".equalsIgnoreCase(c.path("nameType").asString(""));
      String name = !org && given != null && family != null ? given + " " + family : text(c, "name");
      if (name == null) name = family != null ? family : given;
      if (name == null) continue;
      String orcid = null;
      for (JsonNode i : c.path("nameIdentifiers")) {
        if ("ORCID".equalsIgnoreCase(i.path("nameIdentifierScheme").asString(""))) {
          String id = text(i, "nameIdentifier");
          if (id != null) orcid = ORCID_URL.matcher(id).replaceFirst("");
        }
      }
      Map<String, String> m = new LinkedHashMap<>();
      m.put("name", name);
      m.put("orcid", orcid);
      out.add(m);
    }
    return FinderJson.mapper().writeValueAsString(out);
  }

  /** The raw values of {@code rightsList[]}: every {@code rightsUri}, then every {@code rightsIdentifier}. */
  static List<String> licenceValues(JsonNode rights) {
    List<String> values = new ArrayList<>();
    for (JsonNode r : rights) {
      String url = text(r, "rightsUri");
      if (url != null) values.add(url);
    }
    for (JsonNode r : rights) {
      String id = text(r, "rightsIdentifier");
      if (id != null) values.add(id);
    }
    return values;
  }

  /** The code of the first of {@code rightsList[]} that gives one: the {@code rightsUri}s, then the identifiers. */
  private static @Nullable String license(List<String> values, String example, boolean count) {
    String code = LicencePolicy.layerLicence(Layer.DATACITE, values);
    if (code == null && count) LicenceMisses.noteAll(LicenceMisses.DATACITE, values, example);
    return code;
  }

  private static @Nullable String text(JsonNode n, String field) {
    JsonNode v = n.path(field);
    if (v.isMissingNode() || v.isNull()) return null;
    String s = v.asString().strip();
    return s.isEmpty() ? null : s;
  }
}

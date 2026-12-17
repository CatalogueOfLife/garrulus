package org.catalogueoflife.garrulus.indexer.openalex;

import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.catalogueoflife.garrulus.finder.api.FinderJson;
import org.catalogueoflife.garrulus.finder.doc.AbstractConverter;
import org.catalogueoflife.garrulus.indexer.content.LicencePolicy;
import org.catalogueoflife.garrulus.store.content.PdfCandidate;
import org.catalogueoflife.garrulus.store.work.TitleText;
import org.catalogueoflife.garrulus.store.work.WorkUpsert;
import org.jspecify.annotations.Nullable;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.JsonNode;

/** Maps an OpenAlex work object (fetched with {@link #SELECT}) to a {@link WorkRecord}. */
public final class OpenAlexWorks {

  public static final String SELECT = "id,doi,title,publication_date,biblio,authorships,type,language,open_access,"
      + "best_oa_location,primary_location,locations,abstract_inverted_index,ids,has_content";

  private static final String ID_PREFIX = "https://openalex.org/";

  private OpenAlexWorks() {
  }

  public static WorkRecord parse(JsonNode w) {
    LocalDate date = date(text(w, "publication_date"));
    JsonNode biblio = w.path("biblio");
    String first = text(biblio, "first_page");
    String last = text(biblio, "last_page");
    String pages = first == null ? null : (last == null || last.equals(first) ? first : first + "-" + last);

    String abstractText = null;
    JsonNode inv = w.path("abstract_inverted_index");
    if (inv.isObject()) {
      Map<String, List<Integer>> index = FinderJson.mapper().convertValue(inv, new TypeReference<>() { });
      String a = AbstractConverter.fromInvertedIndex(index);
      abstractText = a.isBlank() ? null : a;
    }

    String license = license(w);

    return new WorkRecord(
        shortId(text(w, "id")),
        WorkUpsert.normalizeDoi(text(w, "doi")),
        TitleText.clean(text(w, "title")),
        date,
        date == null ? null : (short) date.getYear(),
        text(biblio, "volume"),
        text(biblio, "issue"),
        pages,
        authors(w.path("authorships")),
        text(w, "type"),
        text(w, "language"),
        text(w.path("open_access"), "oa_status"),
        license == null ? null : license.strip().toLowerCase(Locale.ROOT),
        bestOaUrl(w),
        abstractText,
        null,
        pmcid(text(w.path("ids"), "pmcid")),
        w.path("has_content").path("grobid_xml").asBoolean(false),
        shortId(text(w.path("primary_location").path("source"), "id")),
        pdfCandidates(w.path("locations")),
        license == null || license.isBlank() ? List.of() : List.of(license.strip()));
  }

  /**
   * Every location's {@code pdf_url} as a candidate, with the location's licence (as {@link LicencePolicy#normalise}
   * writes it) and whether a repository serves it. A location with no PDF link (a landing page only) gives none.
   */
  static List<PdfCandidate> pdfCandidates(JsonNode locations) {
    List<PdfCandidate> out = new ArrayList<>();
    for (JsonNode l : locations) {
      String url = text(l, "pdf_url");
      if (url == null) continue;
      String licence = text(l, "license");
      out.add(new PdfCandidate(url, "OPENALEX", licence == null ? null : LicencePolicy.normalise(licence),
          "repository".equals(text(l.path("source"), "type"))));
    }
    return out;
  }

  private static @Nullable String bestOaUrl(JsonNode w) {
    String u = text(w.path("open_access"), "oa_url");
    if (u == null) u = text(w.path("best_oa_location"), "pdf_url");
    if (u == null) u = text(w.path("best_oa_location"), "landing_page_url");
    return u;
  }

  /** The trailing segment of an OpenAlex id URL, e.g. {@code W123}. */
  public static @Nullable String shortId(@Nullable String id) {
    if (id == null) return null;
    return id.startsWith(ID_PREFIX) ? id.substring(ID_PREFIX.length()) : id;
  }

  /** The trailing segment of the PMC article URL; bare digits get the PMC prefix. */
  static @Nullable String pmcid(@Nullable String url) {
    if (url == null) return null;
    String s = url.strip();
    while (s.endsWith("/")) s = s.substring(0, s.length() - 1);
    s = s.substring(s.lastIndexOf('/') + 1).toUpperCase(Locale.ROOT);
    if (s.isEmpty()) return null;
    if (s.chars().allMatch(Character::isDigit)) return "PMC" + s;
    return s.startsWith("PMC") ? s : null;
  }

  private static String authors(JsonNode authorships) {
    List<Map<String, String>> out = new ArrayList<>();
    for (JsonNode a : authorships) {
      JsonNode author = a.path("author");
      String name = text(author, "display_name");
      if (name == null) name = text(a, "raw_author_name");
      if (name == null) continue;
      String orcid = text(author, "orcid");
      if (orcid != null && orcid.contains("orcid.org/")) orcid = orcid.substring(orcid.indexOf("orcid.org/") + 10);
      Map<String, String> m = new java.util.LinkedHashMap<>();
      m.put("name", name);
      m.put("orcid", orcid);
      out.add(m);
    }
    return FinderJson.mapper().writeValueAsString(out);
  }

  private static @Nullable LocalDate date(@Nullable String s) {
    if (s == null) return null;
    try {
      return LocalDate.parse(s);
    } catch (DateTimeParseException e) {
      return null;
    }
  }

  private static @Nullable String text(JsonNode n, String field) {
    JsonNode v = n.path(field);
    if (v.isMissingNode() || v.isNull()) return null;
    String s = v.asString().strip();
    return s.isEmpty() ? null : s;
  }

  /**
   * The licence of the article itself. The best open-access location counts only when it is the published version (or
   * says no version): a submitted or accepted copy elsewhere (a Plazi treatment on Zenodo, a preprint) has its own
   * licence, which must not open the published article's text (OpenAlex labelled closed Zootaxa articles
   * "public-domain" from their Plazi treatments). Else the publisher's own location, which may have none.
   */
  static @Nullable String license(JsonNode w) {
    JsonNode best = w.path("best_oa_location");
    String version = text(best, "version");
    if (version == null || "publishedVersion".equals(version)) {
      String l = text(best, "license");
      if (l != null) return l;
    }
    return text(w.path("primary_location"), "license");
  }
}

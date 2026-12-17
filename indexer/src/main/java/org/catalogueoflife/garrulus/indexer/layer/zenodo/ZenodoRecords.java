package org.catalogueoflife.garrulus.indexer.layer.zenodo;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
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
import org.catalogueoflife.garrulus.indexer.layer.feed.FeedCheck;
import org.catalogueoflife.garrulus.indexer.licence.LicenceMisses;
import org.catalogueoflife.garrulus.store.content.PdfCandidate;
import org.catalogueoflife.garrulus.store.ident.IdScheme;
import org.catalogueoflife.garrulus.store.ident.Identifier;
import org.catalogueoflife.garrulus.store.lang.LanguageCodes;
import org.catalogueoflife.garrulus.store.source.JournalTitleKey;
import org.catalogueoflife.garrulus.store.work.Layer;
import org.catalogueoflife.garrulus.store.work.TitleText;
import org.catalogueoflife.garrulus.store.work.Work;
import org.jspecify.annotations.Nullable;
import tools.jackson.databind.JsonNode;

/**
 * Maps a Zenodo record in the InvenioRDM shape ({@code Accept: application/vnd.inveniordm.v1+json}) to a
 * {@link HarvestedWork} of the {@link Layer#ZENODO} layer.
 *
 * <ul>
 *   <li>DOI, in this order: the record's own external DOI ({@code pids.doi}, a journal's DOI registered elsewhere), a
 *   related DOI the record says it is identical to or a version of ({@code isidenticalto}, {@code isversionof}), the
 *   DOI Zenodo minted ({@code 10.5281/zenodo.*}). A Zenodo DOI is a work's DOI only when it is the record's only
 *   one.</li>
 *   <li>The abstract is the description (HTML) through {@link FeedAbstracts#toJats}; Plazi's description of a journal
 *   article is only its citation line ({@link #isCitationLine}), which is dropped, so such a work has no abstract.</li>
 * </ul>
 *
 * A record that is not a journal article ({@code metadata.resource_type.id}; the query asks for articles only, a
 * treatment or a figure is not one) and a record without a title give null.
 */
public final class ZenodoRecords {

  private static final String ZENODO_DOI_PREFIX = "10.5281/";
  private static final Set<String> SAME_ARTICLE = Set.of("isidenticalto", "isversionof");
  /** What a citation line adds to the title: authors, year, journal, volume, pages, DOI and URL. */
  private static final int MAX_CITATION_EXTRA = 400;
  private static final Pattern CITATION_ID = Pattern.compile("(?i)\\b(?:doi:?\\s*10\\.\\d{4,9}/|url:?\\s*https?://)");
  private static final Pattern DATE = Pattern.compile("^(\\d{4})(?:-(\\d{2})(?:-(\\d{2}))?)?.*$", Pattern.DOTALL);

  private ZenodoRecords() {
  }

  public static @Nullable HarvestedWork toHarvested(JsonNode record, long sourceId) {
    JsonNode m = record.path("metadata");
    String type = m.path("resource_type").path("id").asString("");
    if (!type.isEmpty() && !"publication-article".equals(type)) return null;
    String title = TitleText.clean(m.path("title").asString(null));
    if (title == null || title.isBlank()) return null;
    Identifier zenodo = IdScheme.id(IdScheme.ZENODO, record.path("id").asString(null));
    Identifier doi = doi(record);
    List<Identifier> ids = new ArrayList<>();
    if (doi != null) ids.add(doi);
    if (zenodo != null) ids.add(zenodo);
    if (ids.isEmpty()) return null; // a record that cannot be found again
    LocalDate date = null;
    Short year = null;
    Matcher dm = DATE.matcher(m.path("publication_date").asString("").strip());
    if (dm.matches()) {
      int y = Integer.parseInt(dm.group(1));
      year = (short) y;
      if (dm.group(2) != null && dm.group(3) != null) {
        try {
          date = LocalDate.of(y, Integer.parseInt(dm.group(2)), Integer.parseInt(dm.group(3)));
        } catch (DateTimeException e) {
          date = null;
        }
      }
    }
    JsonNode journal = record.path("custom_fields").path("journal:journal");
    String description = m.path("description").asString(null);
    String abs = isCitationLine(description, title) ? null : FeedAbstracts.toJats(description, title);
    List<String> licenceValues = licenceValues(m.path("rights"));
    String license = license(licenceValues, doi != null ? doi.value() : zenodo == null ? null : zenodo.value());
    String declared = declaredLanguage(m.path("languages"));
    Work w = new Work(null, null, doi == null ? null : doi.value(), sourceId, title, date, year,
        text(journal, "volume"), text(journal, "issue"), text(journal, "pages"), authors(m.path("creators")),
        "article", LanguageCodes.normalise(declared), null, license, null, null, null, null, null, null, null, null,
        null, null, null, abs, null, null, null, null, abs == null ? null : "ZENODO", null);
    return new HarvestedWork(w, Layer.ZENODO, ids, declared, List.<TextIn>of(), null, null,
        pdfCandidates(record, license), licenceValues);
  }

  /**
   * The record's PDF files ({@code files.entries}: mime type {@code application/pdf} or a name ending {@code .pdf}) as
   * repository candidates with the record's licence: the file's {@code links.content}, else the download address built
   * from the record's page ({@code links.self_html}). The search answer may carry no {@code files}: then none.
   */
  static List<PdfCandidate> pdfCandidates(JsonNode record, @Nullable String licence) {
    List<PdfCandidate> out = new ArrayList<>();
    JsonNode files = record.path("files").path("entries");
    for (JsonNode f : files) {
      String key = text(f, "key");
      String mime = text(f, "mimetype");
      boolean pdf = "application/pdf".equalsIgnoreCase(mime)
          || mime == null && key != null && key.toLowerCase(Locale.ROOT).endsWith(".pdf");
      if (!pdf) continue;
      String url = text(f.path("links"), "content");
      String page = text(record.path("links"), "self_html");
      if (url == null && key != null && page != null) {
        url = page + "/files/" + URLEncoder.encode(key, StandardCharsets.UTF_8).replace("+", "%20") + "?download=1";
      }
      if (url != null) out.add(new PdfCandidate(url, "ZENODO", licence, true));
    }
    return out;
  }

  /**
   * Plazi describes a journal article by its citation line: "Name (2022): Title. Faunitaxys 10 (60): 1-8, DOI:
   * 10.57800/faunitaxys-10(60), URL: http://dx.doi.org/10.5281/zenodo.15376942". That is no abstract: the description
   * is short, holds the record's own title, and names a DOI or URL (a real abstract that quotes its own title and a
   * DOI is long).
   */
  static boolean isCitationLine(@Nullable String description, String title) {
    if (description == null || description.isBlank()) return false;
    String text = TitleText.clean(description);
    if (text == null || text.length() > title.length() + MAX_CITATION_EXTRA) return false;
    return key(text).contains(key(title)) && CITATION_ID.matcher(text).find();
  }

  /** Lower-case letters and digits only. */
  private static String key(String s) {
    StringBuilder sb = new StringBuilder(s.length());
    s.toLowerCase(Locale.ROOT).codePoints().filter(Character::isLetterOrDigit).forEach(sb::appendCodePoint);
    return sb.toString();
  }

  /**
   * True when the record's journal ({@code custom_fields["journal:journal"].title}) is the journal whose
   * {@link JournalTitleKey} is {@code titleKey}: the same key, or a citation that starts with it ("ANNALS OF THE UPPER
   * SILESIAN MUSEUM IN BYTOM, ENTOMOLOGY", the rule of {@link FeedCheck#citesJournal}). Zenodo's title query is a phrase
   * match, so "Journal of Biodiversity and Conservation" also finds "International Journal of Biodiversity and
   * Conservation": a record of another journal, or one without a journal title, is not the route's.
   */
  public static boolean ofJournal(JsonNode record, @Nullable String titleKey) {
    if (titleKey == null) return false;
    String title = text(record.path("custom_fields").path("journal:journal"), "title");
    return title != null && (titleKey.equals(JournalTitleKey.of(title)) || FeedCheck.citesJournal(title, titleKey));
  }

  private static @Nullable Identifier doi(JsonNode record) {
    String own = text(record.path("pids").path("doi"), "identifier");
    if (own != null && !zenodoDoi(own)) return IdScheme.id(IdScheme.DOI, own);
    for (JsonNode ri : record.path("metadata").path("related_identifiers")) {
      if (!"doi".equals(ri.path("scheme").asString("")) || !SAME_ARTICLE.contains(
          ri.path("relation_type").path("id").asString("").toLowerCase(Locale.ROOT))) {
        continue;
      }
      String id = ri.path("identifier").asString("").strip();
      if (!id.isEmpty() && !zenodoDoi(id)) {
        Identifier doi = IdScheme.id(IdScheme.DOI, id);
        if (doi != null) return doi;
      }
    }
    return own == null ? null : IdScheme.id(IdScheme.DOI, own);
  }

  private static boolean zenodoDoi(String doi) {
    return doi.strip().toLowerCase(Locale.ROOT).startsWith(ZENODO_DOI_PREFIX);
  }

  /** {@code [{"name":"Given Family","orcid":…},…]} as the stored authors JSON, in the form Crossref's authors have. */
  private static String authors(JsonNode creators) {
    List<Map<String, String>> out = new ArrayList<>();
    for (JsonNode c : creators) {
      JsonNode p = c.path("person_or_org");
      String given = text(p, "given_name");
      String family = text(p, "family_name");
      String name = given != null && family != null && !given.equals(family) ? given + " " + family : text(p, "name");
      if (name == null) name = family != null ? family : given;
      if (name == null) continue;
      String orcid = null;
      for (JsonNode i : p.path("identifiers")) {
        if ("orcid".equals(i.path("scheme").asString(""))) orcid = text(i, "identifier");
      }
      Map<String, String> m = new LinkedHashMap<>();
      m.put("name", name);
      m.put("orcid", orcid);
      out.add(m);
    }
    return FinderJson.mapper().writeValueAsString(out);
  }

  /** The raw values of {@code metadata.rights[]} in order: each entry's {@code id}, then its licence URL. */
  static List<String> licenceValues(JsonNode rights) {
    List<String> values = new ArrayList<>();
    for (JsonNode r : rights) {
      String id = text(r, "id");
      if (id != null) values.add(id);
      String url = text(r.path("props"), "url");
      if (url != null) values.add(url);
    }
    return values;
  }

  /** The code of the first of {@code metadata.rights[]} that is one ({@code id}, else the licence URL); else null. */
  private static @Nullable String license(List<String> values, @Nullable String example) {
    String code = LicencePolicy.layerLicence(Layer.ZENODO, values);
    if (code == null) LicenceMisses.noteAll(LicenceMisses.ZENODO, values, example);
    return code;
  }

  /** The first {@code metadata.languages[].id} (ISO 639-3, "eng"), raw; the work stores it normalised. */
  private static @Nullable String declaredLanguage(JsonNode languages) {
    for (JsonNode l : languages) {
      String id = text(l, "id");
      if (id != null) return id;
    }
    return null;
  }

  private static @Nullable String text(JsonNode n, String field) {
    JsonNode v = n.path(field);
    if (v.isMissingNode() || v.isNull()) return null;
    String s = v.asString().strip();
    return s.isEmpty() ? null : s;
  }
}

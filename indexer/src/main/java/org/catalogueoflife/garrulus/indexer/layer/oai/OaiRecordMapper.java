package org.catalogueoflife.garrulus.indexer.layer.oai;

import java.net.URI;
import java.time.DateTimeException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.catalogueoflife.garrulus.finder.api.FinderJson;
import org.catalogueoflife.garrulus.indexer.content.LicencePolicy;
import org.catalogueoflife.garrulus.indexer.layer.HarvestedWork;
import org.catalogueoflife.garrulus.indexer.layer.TextIn;
import org.catalogueoflife.garrulus.indexer.licence.LicenceMisses;
import org.catalogueoflife.garrulus.store.content.PdfCandidate;
import org.catalogueoflife.garrulus.store.source.JournalTitleKey;
import org.catalogueoflife.garrulus.store.ident.IdScheme;
import org.catalogueoflife.garrulus.store.ident.Identifier;
import org.catalogueoflife.garrulus.store.lang.LanguageCodes;
import org.catalogueoflife.garrulus.store.work.Layer;
import org.catalogueoflife.garrulus.store.work.TitleText;
import org.catalogueoflife.garrulus.store.work.Work;
import org.jspecify.annotations.Nullable;
import org.w3c.dom.Element;
import org.w3c.dom.Node;

/**
 * Maps an {@link OaiRecord} of prefix {@code oai_dc} or {@code jats} to a {@link HarvestedWork} of the OAI layer.
 * Nothing is returned for a deleted record, one without metadata, an unknown prefix and a record without a title.
 * Further titles and descriptions ({@code dc:title}/{@code dc:description} after the first, JATS
 * {@code trans-title} and {@code trans-abstract}) are returned as PARALLEL {@link TextIn} versions with their
 * {@code xml:lang} (null when untagged); the first title's and description's language is the work's
 * {@code title_lang}/{@code abstract_lang}.
 */
public final class OaiRecordMapper {

  static final String DC = "http://purl.org/dc/elements/1.1/";
  private static final Pattern DATE = Pattern.compile("^(\\d{4})(?:-(\\d{2})(?:-(\\d{2}))?)?.*$", Pattern.DOTALL);
  /** A Creative Commons licence named in words: "CC BY 4.0", "CC-BY-NC-SA 3.0 Unported", "CC0 1.0". */
  private static final Pattern CC_TEXT = Pattern.compile(
      "^cc[ -]?(0|by(?:[ -](?:nc|nd|sa))*)(?:[ -]v?\\d\\.\\d)?(?: (?:international|unported))?$");
  /** A title that starts with a series name: "Linzer biologische Beiträge / Synopsis of …" (also ":"). */
  private static final Pattern SERIES_PREFIX = Pattern.compile("^(.+?)\\s*(?:/|:)\\s+(.+)$", Pattern.DOTALL);

  private OaiRecordMapper() {
  }

  public static Optional<HarvestedWork> toHarvested(OaiRecord r, long sourceId) {
    return toHarvested(r, sourceId, null);
  }

  /**
   * As {@link #toHarvested(OaiRecord, long)}, for a route of the journal titled {@code journalTitle}: a Dublin Core
   * title that starts with that title and a slash or colon ("Linzer biologische Beiträge / Synopsis of …", as some
   * repositories write the series into every article's title) loses that start.
   */
  public static Optional<HarvestedWork> toHarvested(OaiRecord r, long sourceId, @Nullable String journalTitle) {
    if (r.deleted() || r.metadata() == null) return Optional.empty();
    Parsed p = switch (r.prefix()) {
      case "oai_dc" -> dc(r.metadata(), JournalTitleKey.of(journalTitle));
      case "jats" -> jats(r.metadata());
      default -> null;
    };
    if (p == null || p.title == null) return Optional.empty();
    if (p.license == null) LicenceMisses.noteAll(LicenceMisses.OAI, p.rights, p.doi != null ? p.doi : r.identifier());
    List<Identifier> ids = new ArrayList<>();
    Identifier doi = IdScheme.id(IdScheme.DOI, p.doi);
    if (doi != null) ids.add(doi);
    Identifier oai = IdScheme.id(IdScheme.OAI, r.identifier());
    if (oai != null) ids.add(oai);
    for (String u : p.urls) {
      Identifier url = IdScheme.id(IdScheme.URL, u);
      if (url != null && !ids.contains(url)) ids.add(url);
    }
    Short year = p.year == null ? null : (short) p.year.intValue();
    boolean jats = p.abstractJats != null;
    Work w = new Work(null, null, doi == null ? null : doi.value(), sourceId, p.title, p.date, year, p.volume, p.issue,
        p.pages, p.authors, "article", LanguageCodes.normalise(p.language), null, p.license, null, jats ? null : p.abstractText,
        !jats && p.abstractText != null ? "OAI" : null, null, null, null, null, null, null, null, null, p.abstractJats,
        null, null, null, null, jats ? "OAI" : null, null);
    List<PdfCandidate> pdfs = new ArrayList<>();
    for (String u : p.pdfs) pdfs.add(new PdfCandidate(u, "OAI", p.license, false));
    return Optional.of(new HarvestedWork(w, Layer.OAI, ids, p.language, p.texts, LanguageCodes.normalise(p.titleLang),
        LanguageCodes.normalise(p.abstractLang), pdfs));
  }

  private static final class Parsed {
    String title;
    String authors;
    String doi;
    /** The article pages among the dc:identifier values: http(s), no DOI resolver, no PDF or download link. */
    final List<String> urls = new ArrayList<>();
    /** The PDF and OJS galley links among the dc:identifier and dc:relation values, in record order, without repeats. */
    final List<String> pdfs = new ArrayList<>();
    LocalDate date;
    Integer year;
    String volume;
    String issue;
    String pages;
    String abstractText;
    String abstractJats;
    String license;
    /** The licence values the record carries (dc:rights, a JATS license href), noted when none of them maps. */
    final List<String> rights = new ArrayList<>();
    String language;
    String titleLang;
    String abstractLang;
    final List<TextIn> texts = new ArrayList<>();
  }

  private static final String XML = "http://www.w3.org/XML/1998/namespace";

  /** The {@code xml:lang} of an element, null when it has none. */
  private static @Nullable String lang(Element e) {
    String l = e.getAttributeNS(XML, "lang");
    if (l.isEmpty()) l = e.getAttribute("xml:lang");
    return l.isBlank() ? null : l.strip();
  }

  // ---- Dublin Core ----

  private static Parsed dc(Element dc, @Nullable String journalKey) {
    Parsed p = new Parsed();
    for (Element t : elements(dc, DC, "title")) {
      String title = withoutSeries(TitleText.clean(t.getTextContent().strip()), journalKey);
      if (title == null || title.isBlank()) continue;
      if (p.title == null) {
        p.title = title;
        p.titleLang = lang(t);
      } else {
        p.texts.add(new TextIn("TITLE", lang(t), "PARALLEL", title));
      }
    }
    List<Map<String, String>> authors = new ArrayList<>();
    for (Element c : elements(dc, DC, "creator")) {
      String name = creator(c.getTextContent().strip());
      if (name.isEmpty()) continue;
      Map<String, String> m = new LinkedHashMap<>();
      m.put("name", name);
      m.put("orcid", orcid(c.getAttribute("id")));
      authors.add(m);
    }
    p.authors = FinderJson.mapper().writeValueAsString(authors);
    for (Element i : elements(dc, DC, "identifier")) {
      String text = i.getTextContent().strip();
      String d = doiOf(text);
      if (d != null) {
        if (p.doi == null) p.doi = d;
      } else if (isWebPage(text)) {
        p.urls.add(text);
      } else if (isPdfLink(text) && !p.pdfs.contains(text)) {
        p.pdfs.add(text);
      }
    }
    for (Element rel : elements(dc, DC, "relation")) {
      String text = rel.getTextContent().strip();
      if (isPdfLink(text) && !p.pdfs.contains(text)) p.pdfs.add(text);
    }
    String date = firstText(dc, DC, "date");
    if (date != null) date(date, p);
    for (Element d : elements(dc, DC, "description")) {
      String text = d.getTextContent().strip();
      if (text.isEmpty()) continue;
      if (p.abstractText == null) {
        p.abstractText = text;
        p.abstractLang = lang(d);
      } else {
        String clean = TitleText.clean(OaiPmhClient.stripIllegal(text)); // markup stripped like any other text
        if (clean != null) p.texts.add(new TextIn("ABSTRACT", lang(d), "PARALLEL", clean));
      }
    }
    for (Element rt : elements(dc, DC, "rights")) {
      p.rights.add(rt.getTextContent());
      String l = rightsLicense(rt.getTextContent().strip());
      if (l != null) {
        p.license = l;
        break;
      }
    }
    p.language = firstText(dc, DC, "language");
    return p;
  }

  /**
   * The ISSNs a record carries: {@code dc:source} and {@code dc:identifier} of oai_dc, {@code issn} in the
   * {@code journal-meta} of JATS.
   */
  public static Set<String> issns(OaiRecord r) {
    Set<String> out = new java.util.LinkedHashSet<>();
    if (r.metadata() == null) return out;
    List<Element> fields = new ArrayList<>();
    if ("jats".equals(r.prefix())) {
      // the journal's own ISSNs only, not those of cited works in the reference list
      for (Element meta : descendants(r.metadata(), "journal-meta")) fields.addAll(descendants(meta, "issn"));
    } else {
      fields.addAll(elements(r.metadata(), DC, "source"));
      fields.addAll(elements(r.metadata(), DC, "identifier"));
    }
    for (Element e : fields) {
      Matcher m = ISSN.matcher(e.getTextContent());
      while (m.find()) {
        String issn = m.group(1).toUpperCase(Locale.ROOT);
        if (validIssn(issn)) out.add(issn);
      }
    }
    return out;
  }

  /** The {@code dc:source} values of an oai_dc record, stripped, empty ones left out; none for other formats. */
  static List<String> sources(OaiRecord r) {
    List<String> out = new ArrayList<>();
    if (r.metadata() == null || "jats".equals(r.prefix())) return out;
    for (Element e : elements(r.metadata(), DC, "source")) {
      String s = e.getTextContent().strip();
      if (!s.isEmpty()) out.add(s);
    }
    return out;
  }

  private static final Pattern ISSN = Pattern.compile("(?<![\\d-])(\\d{4}-\\d{3}[\\dXx])(?![\\d-])");

  /** An ISSN {@code NNNN-NNNC} whose check digit is right (a page range such as 1234-1250 is not). */
  static boolean validIssn(String s) {
    if (s.length() != 9 || s.charAt(4) != '-') return false;
    String d = s.substring(0, 4) + s.substring(5);
    int sum = 0;
    for (int i = 0; i < 7; i++) {
      char c = d.charAt(i);
      if (c < '0' || c > '9') return false;
      sum += (c - '0') * (8 - i);
    }
    int check = (11 - sum % 11) % 11;
    char last = Character.toUpperCase(d.charAt(7));
    return check == 10 ? last == 'X' : last == (char) ('0' + check);
  }

  /** "Family, Given" becomes "Given Family"; anything else stays as it is. */
  static String creator(String s) {
    int i = s.indexOf(',');
    if (i > 0 && s.indexOf(',', i + 1) < 0) {
      String family = s.substring(0, i).strip();
      String given = s.substring(i + 1).strip();
      if (!given.isEmpty()) return given + " " + family;
      return family;
    }
    return s;
  }

  /** An http(s) value that is not a PDF, download link or listing page: the page of the article (the DOI resolver is handled before). */
  private static boolean isWebPage(String v) {
    String lower = v.toLowerCase(Locale.ROOT);
    return (lower.startsWith("http://") || lower.startsWith("https://")) && !isDownloadLink(v) && !isListingPage(v);
  }

  /**
   * An http(s) link to the PDF of an article: the path ends with {@code .pdf}, or it is an OJS galley download
   * ({@code …/article/download/<article>/<galley>}) or a {@code /download/pdf} link. Other download links (a
   * repository's text or data file) are not.
   */
  static boolean isPdfLink(String v) {
    String lower = v.toLowerCase(Locale.ROOT);
    if (!lower.startsWith("http://") && !lower.startsWith("https://")) return false;
    String path = pathOf(v).toLowerCase(Locale.ROOT);
    return path.endsWith(".pdf") || path.contains("/article/download/") || path.contains("/download/pdf");
  }

  /** An OJS listing page (an issue, the archive, the current issue) is the page of many articles, not of one. */
  static boolean isListingPage(String v) {
    String path = pathOf(v).toLowerCase(Locale.ROOT);
    while (path.endsWith("/")) path = path.substring(0, path.length() - 1);
    return path.contains("/issue/view/") || path.endsWith("/issue/view") || path.endsWith("/issue/archive")
        || path.endsWith("/issue/current");
  }

  /** The path of an http(s) URL without query and fragment. */
  private static String pathOf(String v) {
    String path = v.strip();
    int cut = path.indexOf('#');
    if (cut >= 0) path = path.substring(0, cut);
    cut = path.indexOf('?');
    if (cut >= 0) path = path.substring(0, cut);
    int slashes = path.indexOf("://");
    if (slashes >= 0) {
      int pathStart = path.indexOf('/', slashes + 3);
      path = pathStart < 0 ? "" : path.substring(pathStart);
    }
    return path;
  }

  /** A link to a file rather than to the article's page: the path ends with {@code .pdf} or has a download segment. */
  static boolean isDownloadLink(String v) {
    String path = pathOf(v).toLowerCase(Locale.ROOT);
    return path.endsWith(".pdf") || path.contains("/download/") || path.contains("/bitstream/");
  }

  private static final Pattern DOI_PREFIX = Pattern.compile("^(?:info:doi[/:]|doi:)\\s*", Pattern.CASE_INSENSITIVE);

  /**
   * The DOI of an identifier value: a bare DOI, {@code info:doi/…}, {@code info:doi:…}, {@code doi:…} or a URL on
   * doi.org (or a subdomain such as dx.doi.org); null for any other value.
   */
  static @Nullable String doiOf(String v) {
    String s = v.strip();
    String lower = s.toLowerCase(Locale.ROOT);
    if (lower.startsWith("http://") || lower.startsWith("https://")) {
      try {
        URI u = URI.create(s);
        String host = u.getHost() == null ? "" : u.getHost().toLowerCase(Locale.ROOT);
        if (!host.equals("doi.org") && !host.endsWith(".doi.org")) return null;
        // the decoded path: percent escapes resolved, a '+' kept (it is a character of DOIs, not a space)
        String path = u.getPath() == null ? "" : u.getPath();
        s = path.startsWith("/") ? path.substring(1) : path;
      } catch (IllegalArgumentException e) {
        return null;
      }
    } else {
      s = DOI_PREFIX.matcher(s).replaceFirst("");
    }
    s = s.strip();
    return s.startsWith("10.") ? IdScheme.DOI.normalise(s) : null;
  }

  /** The title without a leading series name equal to the journal's title (by {@link JournalTitleKey}). */
  static @Nullable String withoutSeries(@Nullable String title, @Nullable String journalKey) {
    if (title == null || journalKey == null) return title;
    Matcher m = SERIES_PREFIX.matcher(title);
    if (!m.matches() || !journalKey.equals(JournalTitleKey.of(m.group(1)))) return title;
    String rest = m.group(2).strip();
    return rest.isEmpty() ? title : rest;
  }

  /**
   * The Creative Commons code of a {@code dc:rights} value: a licence URL ({@link #license}) or a licence named in
   * words ("CC BY 4.0" gives {@code cc-by}, "CC0 1.0" {@code cc0}, "Open Government Licence v3.0" {@code ogl}); null
   * for anything else.
   */
  static @Nullable String rightsLicense(@Nullable String value) {
    String l = license(value);
    if (l != null || value == null) return l;
    if ("ogl".equals(LicencePolicy.normalise(value.replaceAll("\\s+", " ")))) return "ogl";
    Matcher m = CC_TEXT.matcher(value.strip().toLowerCase(Locale.ROOT).replaceAll("\\s+", " "));
    if (!m.matches()) return null;
    return m.group(1).equals("0") ? "cc0" : "cc-" + m.group(1).replace(' ', '-');
  }

  /**
   * The Creative Commons code ({@code cc-by}) of a licence URL. {@code work.license} holds such codes only, so any
   * other URL, and any text that is no URL, gives null.
   */
  static @Nullable String license(@Nullable String url) {
    if (url == null) return null;
    return url.strip().toLowerCase(Locale.ROOT).startsWith("http") ? LicencePolicy.urlCode(url) : null;
  }

  private static @Nullable String orcid(@Nullable String s) {
    if (s == null) return null;
    int i = s.indexOf("orcid.org/");
    String o = (i >= 0 ? s.substring(i + "orcid.org/".length()) : s).strip();
    return o.matches("\\d{4}-\\d{4}-\\d{4}-\\d{3}[\\dX]") ? o : null;
  }

  private static void date(String s, Parsed p) {
    Matcher m = DATE.matcher(s.strip());
    if (!m.matches()) return;
    int y = Integer.parseInt(m.group(1));
    p.year = y;
    if (m.group(2) != null && m.group(3) != null) {
      try {
        p.date = LocalDate.of(y, Integer.parseInt(m.group(2)), Integer.parseInt(m.group(3)));
      } catch (DateTimeException e) {
        p.date = null;
      }
    }
  }

  // ---- JATS ----

  private static Parsed jats(Element article) {
    Parsed p = new Parsed();
    Element meta = first(article, "article-meta");
    if (meta == null) return p;
    Element tg = first(meta, "title-group");
    Element at = tg == null ? null : first(tg, "article-title");
    p.title = at == null ? null : TitleText.clean(plain(at));
    String rootLang = lang(article);
    p.titleLang = at == null || lang(at) == null ? rootLang : lang(at);
    for (Element tt : descendants(meta, "trans-title")) {
      String text = TitleText.clean(plain(tt));
      if (text == null || text.isBlank()) continue;
      String l = lang(tt);
      if (l == null && tt.getParentNode() instanceof Element g) l = lang(g);
      p.texts.add(new TextIn("TITLE", l, "PARALLEL", text));
    }
    for (Element ta : children(meta, "trans-abstract")) {
      String text = plainAbstract(ta);
      if (!text.isEmpty()) p.texts.add(new TextIn("ABSTRACT", lang(ta), "PARALLEL", text));
    }
    List<Map<String, String>> authors = new ArrayList<>();
    for (Element c : descendants(meta, "contrib")) {
      String type = c.getAttribute("contrib-type");
      if (!type.isEmpty() && !type.equals("author")) continue;
      String name = contribName(c);
      if (name == null) continue;
      Map<String, String> m = new LinkedHashMap<>();
      m.put("name", name);
      m.put("orcid", contribOrcid(c));
      authors.add(m);
    }
    p.authors = FinderJson.mapper().writeValueAsString(authors);
    for (Element id : children(meta, "article-id")) {
      if ("doi".equals(id.getAttribute("pub-id-type"))) {
        p.doi = doiOf(id.getTextContent().strip());
        break;
      }
    }
    pubDate(meta, p);
    p.volume = firstChildText(meta, "volume");
    p.issue = firstChildText(meta, "issue");
    String fp = firstChildText(meta, "fpage");
    String lp = firstChildText(meta, "lpage");
    p.pages = fp == null ? null : lp == null || lp.equals(fp) ? fp : fp + "-" + lp;
    Element abs = null;
    for (Element a : children(meta, "abstract")) {
      if (a.getAttribute("abstract-type").isEmpty()) {
        abs = a;
        break;
      }
    }
    if (abs != null) {
      String x = inner(abs).strip();
      if (!x.isEmpty()) {
        p.abstractJats = x;
        p.abstractLang = lang(abs) == null ? rootLang : lang(abs);
      }
    }
    Element permissions = first(meta, "permissions");
    if (permissions != null) {
      for (Element l : descendants(permissions, "license")) {
        String href = l.getAttributeNS("http://www.w3.org/1999/xlink", "href");
        if (href.isEmpty()) href = l.getAttribute("xlink:href");
        p.rights.add(href.isEmpty() ? l.getTextContent() : href);
        String lic = license(href);
        if (lic != null) {
          p.license = lic;
          break;
        }
      }
    }
    String lang = article.getAttributeNS("http://www.w3.org/XML/1998/namespace", "lang");
    p.language = lang.isEmpty() ? null : lang;
    return p;
  }

  /** The paragraphs of an abstract as plain text, separated by blank lines (no markup, so it is safe anywhere). */
  private static String plainAbstract(Element abs) {
    List<String> paras = new ArrayList<>();
    for (Element par : descendants(abs, "p")) {
      String t = plain(par);
      if (!t.isEmpty()) paras.add(t);
    }
    return paras.isEmpty() ? plain(abs) : String.join("\n\n", paras);
  }

  private static @Nullable String contribName(Element c) {
    Element name = first(c, "name");
    if (name != null) {
      String given = firstChildText(name, "given-names");
      String sur = firstChildText(name, "surname");
      String n = given == null ? sur : sur == null ? given : given + " " + sur;
      if (n != null) return n;
    }
    Element sn = first(c, "string-name");
    if (sn != null && !sn.getTextContent().isBlank()) return sn.getTextContent().strip().replaceAll("\\s+", " ");
    Element collab = first(c, "collab");
    if (collab != null && !collab.getTextContent().isBlank()) return collab.getTextContent().strip();
    return null;
  }

  private static @Nullable String contribOrcid(Element c) {
    for (Element e : descendants(c, "contrib-id")) {
      String o = orcid(e.getTextContent());
      if (o != null) return o;
    }
    for (Element e : descendants(c, "uri")) {
      String o = orcid(e.getTextContent());
      if (o != null) return o;
    }
    return null;
  }

  /** The publication date: the {@code pub}/{@code epub} one, else the first with a year. */
  private static void pubDate(Element meta, Parsed p) {
    Element best = null;
    for (Element d : children(meta, "pub-date")) {
      boolean pub = "pub".equals(d.getAttribute("date-type")) || "epub".equals(d.getAttribute("pub-type"));
      if (best == null || pub && !"pub".equals(best.getAttribute("date-type"))) best = d;
      if (pub) break;
    }
    if (best == null) return;
    String y = firstChildText(best, "year");
    if (y == null || !y.matches("\\d{4}")) return;
    p.year = Integer.parseInt(y);
    String mo = firstChildText(best, "month");
    String d = firstChildText(best, "day");
    if (mo != null && d != null) {
      try {
        p.date = LocalDate.of(p.year, Integer.parseInt(mo), Integer.parseInt(d));
      } catch (DateTimeException | NumberFormatException e) {
        p.date = null;
      }
    }
  }

  // ---- DOM helpers ----

  /** The inner markup of an element as JATS: elements by local name, no attributes, no namespaces. */
  static String inner(Element e) {
    StringBuilder sb = new StringBuilder();
    for (Node n = e.getFirstChild(); n != null; n = n.getNextSibling()) serialise(n, sb);
    return sb.toString();
  }

  private static void serialise(Node n, StringBuilder sb) {
    if (n instanceof Element e) {
      String name = e.getLocalName();
      if (!e.hasChildNodes()) {
        sb.append('<').append(name).append("/>");
        return;
      }
      sb.append('<').append(name).append('>');
      for (Node c = e.getFirstChild(); c != null; c = c.getNextSibling()) serialise(c, sb);
      sb.append("</").append(name).append('>');
    } else if (n.getNodeType() == Node.TEXT_NODE || n.getNodeType() == Node.CDATA_SECTION_NODE) {
      sb.append(n.getNodeValue().replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;"));
    }
  }

  private static String plain(Element e) {
    return e.getTextContent().strip().replaceAll("\\s+", " ");
  }

  private static @Nullable String firstText(Element parent, String ns, String name) {
    for (Element e : elements(parent, ns, name)) {
      String s = e.getTextContent().strip();
      if (!s.isEmpty()) return s;
    }
    return null;
  }

  private static List<Element> elements(Element parent, String ns, String name) {
    List<Element> out = new ArrayList<>();
    for (Node n = parent.getFirstChild(); n != null; n = n.getNextSibling()) {
      if (n instanceof Element e && ns.equals(e.getNamespaceURI()) && name.equals(e.getLocalName())) out.add(e);
    }
    return out;
  }

  /** Child elements by local name, whatever their namespace. */
  private static List<Element> children(Element parent, String name) {
    List<Element> out = new ArrayList<>();
    for (Node n = parent.getFirstChild(); n != null; n = n.getNextSibling()) {
      if (n instanceof Element e && name.equals(e.getLocalName())) out.add(e);
    }
    return out;
  }

  private static @Nullable String firstChildText(Element parent, String name) {
    for (Element e : children(parent, name)) {
      String s = e.getTextContent().strip();
      if (!s.isEmpty()) return s;
    }
    return null;
  }

  private static @Nullable Element first(Element parent, String name) {
    List<Element> l = descendants(parent, name);
    return l.isEmpty() ? null : l.getFirst();
  }

  private static List<Element> descendants(Element parent, String name) {
    List<Element> out = new ArrayList<>();
    collect(parent, name, out);
    return out;
  }

  private static void collect(Element parent, String name, List<Element> out) {
    for (Node n = parent.getFirstChild(); n != null; n = n.getNextSibling()) {
      if (n instanceof Element e) {
        if (name.equals(e.getLocalName())) out.add(e);
        collect(e, name, out);
      }
    }
  }
}

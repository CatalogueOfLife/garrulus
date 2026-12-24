package org.catalogueoflife.garrulus.indexer.layer.oai;

import java.io.ByteArrayInputStream;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilderFactory;
import org.catalogueoflife.garrulus.finder.doc.XmlLimits;
import org.catalogueoflife.garrulus.indexer.http.HttpProblem;
import org.catalogueoflife.garrulus.indexer.http.PoliteHttp;
import org.jspecify.annotations.Nullable;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;

/** OAI-PMH 2.0 client for {@code ListRecords}, {@code Identify} and {@code ListSets}, through {@link PoliteHttp}. */
public class OaiPmhClient {

  /** OAI-PMH requests are spaced on their own limiter per host ({@link PoliteHttp#get(URI, Map, String)}). */
  public static final String CHANNEL = "oai";


  static final String NS = "http://www.openarchives.org/OAI/2.0/";

  /** One page of records and the resumption token of the next page (null on the last page). */
  public record OaiPage(List<OaiRecord> records, @Nullable String token) {
  }

  public record Identify(String repositoryName, String baseUrl, String granularity, String earliestDatestamp) {
  }

  /** The repository no longer knows the resumption token (it expired, or the repository was restarted). */
  public static class BadResumptionTokenException extends RuntimeException {
    public BadResumptionTokenException(String message) {
      super(message);
    }
  }

  private final PoliteHttp http;

  public OaiPmhClient(PoliteHttp http) {
    this.http = http;
  }

  /**
   * One page of {@code ListRecords}. With a token only the token is sent, else the prefix and the optional set and
   * dates. A repository without matching records gives an empty page.
   */
  public OaiPage listRecords(URI base, String prefix, @Nullable String set, @Nullable LocalDate from,
      @Nullable LocalDate until, @Nullable String token) {
    Map<String, String> q = new LinkedHashMap<>();
    q.put("verb", "ListRecords");
    if (token != null) {
      q.put("resumptionToken", token);
    } else {
      q.put("metadataPrefix", prefix);
      if (set != null && !set.isBlank()) q.put("set", set);
      if (from != null) q.put("from", from.toString());
      if (until != null) q.put("until", until.toString());
    }
    Element root = request(base, q);
    Element lr = child(root, "ListRecords");
    if (lr == null) return new OaiPage(List.of(), null);
    List<OaiRecord> records = new ArrayList<>();
    for (Element r : children(lr, "record")) records.add(record(r, prefix));
    return new OaiPage(records, token(lr));
  }

  /**
   * {@code GetRecord} of one identifier in a metadata prefix. Empty when the repository does not know the identifier
   * ({@code idDoesNotExist}), cannot give it in that prefix ({@code cannotDisseminateFormat}) or the record is deleted;
   * any other OAI error is a non-retryable problem, an outage or a bad status the usual {@code HttpProblem}.
   */
  public Optional<OaiRecord> getRecord(URI base, String identifier, String prefix) {
    Map<String, String> q = new LinkedHashMap<>();
    q.put("verb", "GetRecord");
    q.put("identifier", identifier);
    q.put("metadataPrefix", prefix);
    Element gr = child(request(base, q, Set.of("idDoesNotExist", "cannotDisseminateFormat")), "GetRecord");
    Element r = gr == null ? null : child(gr, "record");
    if (r == null) return Optional.empty();
    OaiRecord rec = record(r, prefix);
    return rec.deleted() ? Optional.empty() : Optional.of(rec);
  }

  public Identify identify(URI base) {
    Element id = child(request(base, Map.of("verb", "Identify")), "Identify");
    if (id == null) throw unreadable(base, "no Identify element", null);
    return new Identify(text(id, "repositoryName"), text(id, "baseURL"), text(id, "granularity"),
        text(id, "earliestDatestamp"));
  }

  /**
   * Whether the set has a record in the prefix: one {@code ListIdentifiers} request, instead of walking {@code ListSets}
   * (AJOL lists hundreds of sets over many pages, one of which comes back empty). {@code noRecordsMatch}, {@code
   * badArgument}, {@code noSetHierarchy} and {@code cannotDisseminateFormat} say no: an unknown set and an empty one look
   * alike there, so a caller asks {@link #listSets} next.
   */
  public boolean setHasRecords(URI base, String set, String prefix) {
    Map<String, String> q = new LinkedHashMap<>();
    q.put("verb", "ListIdentifiers");
    q.put("metadataPrefix", prefix);
    q.put("set", set);
    Element li = child(request(base, q, Set.of("badArgument", "noSetHierarchy", "cannotDisseminateFormat")), "ListIdentifiers");
    return li != null && !children(li, "header").isEmpty();
  }

  /** Every set of the repository; the walk ends at a resumption token it has seen before. */
  public List<String> listSets(URI base) {
    List<String> sets = new ArrayList<>();
    Set<String> seen = new HashSet<>();
    String token = null;
    do {
      Map<String, String> q = new LinkedHashMap<>();
      q.put("verb", "ListSets");
      if (token != null) q.put("resumptionToken", token);
      Element ls = child(request(base, q), "ListSets");
      if (ls == null) break;
      for (Element s : children(ls, "set")) {
        String spec = text(s, "setSpec");
        if (!spec.isEmpty()) sets.add(spec);
      }
      token = token(ls);
    } while (token != null && seen.add(token));
    return sets;
  }

  private Element request(URI base, Map<String, String> params) {
    return request(base, params, Set.of());
  }

  /** {@code emptyCodes}: OAI error codes that mean "nothing here" for this verb and give the root without a payload. */
  private Element request(URI base, Map<String, String> params, Set<String> emptyCodes) {
    StringBuilder sb = new StringBuilder(base.toString());
    char sep = base.getRawQuery() == null ? '?' : '&';
    for (Map.Entry<String, String> e : params.entrySet()) {
      sb.append(sep).append(e.getKey()).append('=').append(URLEncoder.encode(e.getValue(), StandardCharsets.UTF_8));
      sep = '&';
    }
    URI uri = URI.create(sb.toString());
    HttpResponse<byte[]> resp = http.get(uri, Map.of("Accept", "text/xml, application/xml"), CHANNEL);
    int status = resp.statusCode();
    if (status < 200 || status >= 300) {
      throw new HttpProblem(uri, status, false, "HTTP " + status + " from OAI-PMH endpoint: " + uri, null);
    }
    Element root;
    try {
      root = parse(resp.body()).getDocumentElement();
    } catch (Exception e) {
      throw unreadable(uri, e.getMessage(), e);
    }
    Element error = child(root, "error");
    if (error != null) {
      String code = error.getAttribute("code");
      String msg = error.getTextContent().strip();
      switch (code) {
        case "badResumptionToken" -> throw new BadResumptionTokenException(msg.isEmpty() ? code : msg);
        case "noRecordsMatch" -> {
          return root; // no ListRecords child: an empty page
        }
        default -> {
          if (emptyCodes.contains(code)) return root;
          throw new HttpProblem(uri, status, false, "OAI-PMH error " + code + ": " + msg + ": " + uri, null);
        }
      }
    }
    return root;
  }

  private static HttpProblem unreadable(URI uri, @Nullable String why, @Nullable Throwable cause) {
    return new HttpProblem(uri, 200, false, "Unreadable OAI-PMH response from " + uri + ": " + why, cause);
  }

  /** Characters XML 1.0 does not allow, as raw characters and as numeric references. */
  private static final java.util.regex.Pattern ILLEGAL = java.util.regex.Pattern.compile(
      "[^\\x09\\x0A\\x0D\\x20-\\uD7FF\\uE000-\\uFFFD\\x{10000}-\\x{10FFFF}]"
      + "|&#(?:0*(?:[0-8]|1[12]|1[4-9]|2\\d|3[01])|[xX]0*(?:[0-8]|[bB]|[cC]|[eEfF]|1[0-9a-fA-F]))(?![0-9a-fA-F]);");

  /** The text without the characters XML 1.0 does not allow (raw, and as numeric references). */
  public static String stripIllegal(String text) {
    return ILLEGAL.matcher(text).replaceAll("");
  }

  private static final String ROOT_END = "</OAI-PMH>";

  /**
   * The text cut to the document: from the XML declaration (else the {@code OAI-PMH} root) to the end of the root. A
   * server's PHP notices printed before or after it (Q'EUÑA's OJS prints one before every page with records) go.
   */
  static String trimToDocument(String text) {
    int start = text.indexOf("<?xml");
    if (start < 0) start = text.indexOf("<OAI-PMH");
    if (start < 0) start = 0;
    int end = text.lastIndexOf(ROOT_END);
    end = end < start ? text.length() : end + ROOT_END.length();
    return start == 0 && end == text.length() ? text : text.substring(start, end);
  }

  /**
   * Parses the response; on a syntax error the text around the document and illegal characters are removed and it is
   * read once more.
   */
  public static Document parse(byte[] xml) throws Exception {
    try {
      return build(new org.xml.sax.InputSource(new ByteArrayInputStream(xml)));
    } catch (org.xml.sax.SAXParseException e) {
      String text = new String(xml, StandardCharsets.UTF_8);
      String clean = ILLEGAL.matcher(trimToDocument(text)).replaceAll("");
      if (clean.equals(text)) throw e;
      return build(new org.xml.sax.InputSource(new java.io.StringReader(clean)));
    }
  }

  private static Document build(org.xml.sax.InputSource in) throws Exception {
    DocumentBuilderFactory f = DocumentBuilderFactory.newInstance();
    f.setNamespaceAware(true);
    f.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
    f.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
    f.setXIncludeAware(false);
    f.setExpandEntityReferences(false);
    XmlLimits.lift(f); // the doctype is refused above
    javax.xml.parsers.DocumentBuilder b = f.newDocumentBuilder();
    b.setErrorHandler(new org.xml.sax.helpers.DefaultHandler() { // silent: the exception is the report
      @Override
      public void fatalError(org.xml.sax.SAXParseException e) throws org.xml.sax.SAXException {
        throw e;
      }
    });
    return b.parse(in);
  }

  /** The records of a ListRecords response document. */
  static List<OaiRecord> readRecords(byte[] xml, String prefix) throws Exception {
    Element lr = child(parse(xml).getDocumentElement(), "ListRecords");
    List<OaiRecord> out = new ArrayList<>();
    if (lr != null) for (Element r : children(lr, "record")) out.add(record(r, prefix));
    return out;
  }

  private static OaiRecord record(Element r, String prefix) {
    Element header = child(r, "header");
    String identifier = header == null ? "" : text(header, "identifier");
    boolean deleted = header != null && "deleted".equals(header.getAttribute("status"));
    Instant datestamp = header == null ? null : instant(text(header, "datestamp"));
    List<String> sets = new ArrayList<>();
    if (header != null) for (Element s : children(header, "setSpec")) sets.add(s.getTextContent().strip());
    Element metadata = null;
    Element md = child(r, "metadata");
    if (md != null && !deleted) {
      for (Node n = md.getFirstChild(); n != null; n = n.getNextSibling()) {
        if (n instanceof Element e) {
          metadata = e;
          break;
        }
      }
    }
    return new OaiRecord(identifier, deleted, datestamp, sets, metadata, prefix);
  }

  static @Nullable Instant instant(String s) {
    if (s.isEmpty()) return null;
    try {
      return s.length() <= 10 ? LocalDate.parse(s).atStartOfDay().toInstant(ZoneOffset.UTC) : Instant.parse(s);
    } catch (DateTimeParseException e) {
      try {
        return LocalDateTime.parse(s).toInstant(ZoneOffset.UTC);
      } catch (DateTimeParseException e2) {
        return null;
      }
    }
  }

  private static @Nullable String token(Element list) {
    Element t = child(list, "resumptionToken");
    if (t == null) return null;
    String v = t.getTextContent().strip();
    return v.isEmpty() ? null : v;
  }

  private static String text(Element parent, String name) {
    Element e = child(parent, name);
    return e == null ? "" : e.getTextContent().strip();
  }

  /** The first child element in the OAI-PMH namespace with this local name. */
  private static @Nullable Element child(Element parent, String name) {
    List<Element> l = children(parent, name);
    return l.isEmpty() ? null : l.getFirst();
  }

  private static List<Element> children(Element parent, String name) {
    List<Element> out = new ArrayList<>();
    for (Node n = parent.getFirstChild(); n != null; n = n.getNextSibling()) {
      if (n instanceof Element e && NS.equals(e.getNamespaceURI()) && name.equals(e.getLocalName())) out.add(e);
    }
    return out;
  }
}

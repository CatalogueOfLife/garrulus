package org.catalogueoflife.garrulus.indexer.layer.feed;

import java.io.StringReader;
import java.net.URI;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javax.xml.XMLConstants;
import javax.xml.stream.XMLInputFactory;
import javax.xml.stream.XMLStreamConstants;
import javax.xml.stream.XMLStreamException;
import javax.xml.stream.XMLStreamReader;
import org.catalogueoflife.garrulus.indexer.layer.NotAFeedException;
import org.catalogueoflife.garrulus.indexer.layer.oai.OaiPmhClient;
import org.catalogueoflife.garrulus.store.ident.IdScheme;
import org.catalogueoflife.garrulus.store.ident.Issn;
import org.jspecify.annotations.Nullable;

/**
 * Reads RSS 0.9x/2.0, RSS 1.0 (RDF) and Atom journal feeds into {@link Feed}s. Feeds of many publishers differ in what
 * they carry (Pensoft puts everything into an HTML description, MDPI and OJS use PRISM and Dublin Core elements, Taylor
 * &amp; Francis relative RDF links), so every field takes the first of several known places and nothing is required.
 *
 * <p>The XML is read with a StAX reader without DTD support and without external entities, and nothing is ever
 * fetched. A document whose first read fails is read once more after the text has been repaired: illegal characters
 * removed, HTML named entities ({@code &nbsp;}, {@code &eacute;}) outside CDATA replaced by numeric references, bare
 * ampersands escaped, any other named entity left as literal text. An entity declared in a DOCTYPE (an external one
 * included) is therefore never expanded: it stays as the text {@code &name;} and no file or URL content reaches an item.
 */
public final class FeedParser {

  /** Items beyond this many are ignored. */
  public static final int MAX_ITEMS = 500;

  private static final int MAX_DEPTH = 64;
  private static final String XML_NS = "http://www.w3.org/XML/1998/namespace";

  private FeedParser() {}

  /**
   * Parses a feed body.
   *
   * @param feedUrl the URL the body came from: names the feed in errors and is the base of relative links
   * @throws NotAFeedException for an HTML page, a document with another root element or one that is not well-formed
   *     XML even after the repair
   */
  public static Feed parse(byte[] body, URI feedUrl) {
    if (looksLikeHtml(body)) throw new NotAFeedException(feedUrl, "HTML page");
    if (isBlank(body)) throw new NotAFeedException(feedUrl, "empty body");
    String text = decode(body); // the encoding is settled here, so the reader never meets a bad byte sequence
    Parsed parsed;
    try {
      parsed = new Reading(feedUrl).read(reader(new StringReader(text)));
    } catch (XMLStreamException first) { // only a reader error is retried; any other exception is a bug and propagates
      try {
        parsed = new Reading(feedUrl).read(reader(new StringReader(repair(text))));
      } catch (XMLStreamException second) {
        throw new NotAFeedException(feedUrl, "not well-formed XML: " + firstLine(second.getMessage()));
      }
    }
    return Mapper.map(parsed.kind(), parsed.root(), feedUrl);
  }

  private record Parsed(Feed.Kind kind, Node root) {}

  // ---- reading the XML ----

  private static XMLStreamReader reader(java.io.Reader source) throws XMLStreamException {
    XMLInputFactory f = XMLInputFactory.newFactory();
    f.setProperty(XMLInputFactory.SUPPORT_DTD, false);
    f.setProperty(XMLInputFactory.IS_SUPPORTING_EXTERNAL_ENTITIES, false);
    f.setProperty(XMLInputFactory.IS_NAMESPACE_AWARE, true);
    f.setProperty(XMLInputFactory.IS_COALESCING, true);
    f.setProperty(XMLInputFactory.IS_REPLACING_ENTITY_REFERENCES, true);
    f.setXMLReporter((message, errorType, relatedInformation, location) -> { }); // the exception is the report
    f.setXMLResolver((publicId, systemId, baseUri, ns) -> {
      throw new XMLStreamException("External resources are not resolved: " + systemId);
    });
    try {
      f.setProperty(XMLConstants.ACCESS_EXTERNAL_DTD, "");
      f.setProperty(XMLConstants.ACCESS_EXTERNAL_SCHEMA, "");
    } catch (IllegalArgumentException ignored) {
      // not supported by this implementation
    }
    return f.createXMLStreamReader(source);
  }

  /** The element tree of the parts of the document the mapping reads. */
  private static final class Node {
    final String key; // "<namespace class>:<local name>", e.g. "dc:creator", "rss:item", "atom:link"
    final Map<String, String> attrs = new LinkedHashMap<>(); // by local name, first wins
    final URI base; // xml:base in effect
    final List<Object> content = new ArrayList<>(); // String text and child Nodes in document order

    Node(String key, URI base) {
      this.key = key;
      this.base = base;
    }

    String local() {
      return key.substring(key.indexOf(':') + 1);
    }

    /** The element's own text, not its children's. */
    String text() {
      StringBuilder sb = new StringBuilder();
      for (Object o : content) if (o instanceof String s) sb.append(s);
      return sb.toString();
    }

    List<Node> children() {
      List<Node> out = new ArrayList<>();
      for (Object o : content) if (o instanceof Node n) out.add(n);
      return out;
    }

    List<Node> kids(String k) {
      List<Node> out = new ArrayList<>();
      for (Object o : content) if (o instanceof Node n && n.key.equalsIgnoreCase(k)) out.add(n);
      return out;
    }

    @Nullable Node kid(String k) {
      for (Object o : content) if (o instanceof Node n && n.key.equalsIgnoreCase(k)) return n;
      return null;
    }

    @Nullable String attr(String name) {
      return attrs.get(name);
    }
  }

  private static final class Reading {
    final URI feedUrl;
    int items;

    Reading(URI feedUrl) {
      this.feedUrl = feedUrl;
    }

    Parsed read(XMLStreamReader r) throws XMLStreamException {
      try {
        while (r.hasNext() && r.getEventType() != XMLStreamConstants.START_ELEMENT) r.next();
        if (r.getEventType() != XMLStreamConstants.START_ELEMENT) throw new NotAFeedException(feedUrl, "no root element");
        String rootName = r.getLocalName();
        Feed.Kind kind = switch (rootName) {
          case "rss" -> Feed.Kind.RSS2;
          case "RDF" -> Feed.Kind.RSS1;
          case "feed" -> Feed.Kind.ATOM;
          default -> throw new NotAFeedException(feedUrl, "root <" + rootName + ">");
        };
        Node root = build(r, feedUrl, 0);
        return new Parsed(kind, root);
      } finally {
        try {
          r.close();
        } catch (XMLStreamException ignored) {
          // nothing to do
        }
      }
    }

    /** Reads the element the reader is at, up to and including its end; returns null for an item over the limit. */
    @Nullable
    Node build(XMLStreamReader r, URI parentBase, int depth) throws XMLStreamException {
      if (depth > MAX_DEPTH) throw new NotAFeedException(feedUrl, "nested more than " + MAX_DEPTH + " levels");
      String key = classify(r.getNamespaceURI()) + ":" + r.getLocalName();
      URI base = parentBase;
      String xmlBase = r.getAttributeValue(XML_NS, "base");
      if (xmlBase != null && !xmlBase.isBlank()) {
        URI resolved = resolve(parentBase, xmlBase);
        if (resolved != null) base = resolved;
      }
      boolean counted = depth <= 2 && (key.equals("rss:item") || key.equals("atom:entry"));
      if (counted && items >= MAX_ITEMS) {
        skip(r);
        return null;
      }
      if (counted) items++;
      Node n = new Node(key, base);
      for (int i = 0; i < r.getAttributeCount(); i++) n.attrs.putIfAbsent(r.getAttributeLocalName(i), r.getAttributeValue(i));
      while (r.hasNext()) {
        switch (r.next()) {
          case XMLStreamConstants.START_ELEMENT -> {
            Node c = build(r, base, depth + 1);
            if (c != null) n.content.add(c);
          }
          case XMLStreamConstants.CHARACTERS, XMLStreamConstants.CDATA, XMLStreamConstants.SPACE,
              XMLStreamConstants.ENTITY_REFERENCE -> n.content.add(r.getText());
          case XMLStreamConstants.END_ELEMENT -> {
            return n;
          }
          default -> { }
        }
      }
      return n;
    }

    private static void skip(XMLStreamReader r) throws XMLStreamException {
      int open = 1;
      while (open > 0 && r.hasNext()) {
        int e = r.next();
        if (e == XMLStreamConstants.START_ELEMENT) open++;
        else if (e == XMLStreamConstants.END_ELEMENT) open--;
      }
    }
  }

  /** The class of a namespace: the mapping looks elements up by class and local name, whatever prefix the feed uses. */
  private static String classify(@Nullable String ns) {
    if (ns == null || ns.isEmpty()) return "rss";
    return switch (ns) {
      case "http://purl.org/rss/1.0/", "http://purl.org/rss/1.0", "http://my.netscape.com/rdf/simple/0.9/" -> "rss";
      case "http://www.w3.org/2005/Atom", "http://purl.org/atom/ns#" -> "atom";
      case "http://purl.org/dc/elements/1.1/", "http://purl.org/dc/terms/" -> "dc";
      case "http://purl.org/rss/1.0/modules/content/" -> "content";
      case "http://www.w3.org/1999/02/22-rdf-syntax-ns#" -> "rdf";
      case "http://web.resource.org/cc/", "http://backend.userland.com/creativeCommonsRssModule",
          "http://cyber.law.harvard.edu/rss/creativeCommonsRssModule.html" -> "cc";
      default -> ns.startsWith("http://prismstandard.org/namespaces/") ? "prism" : "other";
    };
  }

  // ---- mapping the tree to items ----

  private static final List<String> DATE_KEYS = List.of("prism:publicationDate", "dc:date",
      "rss:pubDate", "atom:published", "atom:updated", "prism:coverDate");
  private static final Pattern DOI_IN_LINK = Pattern.compile("10\\.\\d{4,9}/[^\\s\"'<>?#]+");
  private static final Pattern DOI_LABELLED =
      Pattern.compile("(?i)(?:\\bdoi\\s{0,5}:?\\s{0,5}|doi\\.org/)(10\\.\\d{4,9}/[^\\s\"'<>]+)");
  private static final Pattern DOI_SUFFIX = Pattern.compile("(?i)/(?:full|abstract|abs|pdf|epdf|fulltext)$");
  private static final Pattern ANCHOR_HREF = Pattern.compile("(?is)<a\\s[^>]{0,1000}?href\\s{0,20}=\\s{0,20}(?:\"([^\"]{0,2000})\"|'([^']{0,2000})')");
  private static final Pattern EMAIL_PAREN = Pattern.compile("^\\S+@\\S+\\s*\\((.+)\\)$");
  private static final Pattern EMAIL_ANGLE = Pattern.compile("<[^<>]*@[^<>]*>");
  private static final Pattern PAGE_RANGE = Pattern.compile("^\\s*(\\S+?)\\s*[-\u2013\u2014]\\s*(\\S+)\\s*$");

  private static final class Mapper {

    static Feed map(Feed.Kind kind, Node root, URI feedUrl) {
      Node channel = kind == Feed.Kind.ATOM ? root : root.kid("rss:channel");
      if (channel == null) channel = root; // an RSS without <channel>
      List<Node> itemNodes = new ArrayList<>();
      if (kind == Feed.Kind.ATOM) {
        itemNodes.addAll(root.kids("atom:entry"));
      } else {
        itemNodes.addAll(channel.kids("rss:item"));
        if (channel != root) itemNodes.addAll(root.kids("rss:item")); // RSS 1.0: items next to the channel
      }
      String title = text(kind == Feed.Kind.ATOM ? channel.kid("atom:title") : channel.kid("rss:title"));
      List<String> channelIssns = kind == Feed.Kind.ATOM ? List.of() : issns(channel);
      String channelJournal = kind == Feed.Kind.ATOM ? null : nullIfBlank(text(channel.kid("prism:publicationName")));
      List<FeedItem> items = new ArrayList<>();
      for (Node n : itemNodes) {
        if (items.size() >= MAX_ITEMS) break;
        items.add(item(n, feedUrl, channelIssns, channelJournal));
      }
      return new Feed(kind, nullIfBlank(norm(title)), items, channelLink(channel));
    }

    /** The channel's own {@code <link>} (RSS) or its {@code <link rel="alternate">} (Atom); never the feed itself. */
    static @Nullable URI channelLink(Node channel) {
      for (Node c : channel.kids("rss:link")) {
        String href = text(c);
        if (href.isEmpty()) href = c.attrs.getOrDefault("href", "").strip();
        URI u = httpUri(c.base, href);
        if (u != null) return u;
      }
      for (Node c : channel.kids("atom:link")) {
        if (!c.attrs.getOrDefault("rel", "alternate").equalsIgnoreCase("alternate")) continue;
        URI u = httpUri(c.base, c.attrs.getOrDefault("href", ""));
        if (u != null) return u;
      }
      return null;
    }

    static FeedItem item(Node it, URI feedUrl, List<String> channelIssns, @Nullable String channelJournal) {
      String title = text(first(it, "rss:title", "atom:title", "dc:title"));
      URI link = link(it, feedUrl);
      List<String> htmls = htmlTexts(it);
      List<URI> pdfs = pdfLinks(it, htmls, link == null ? it.base : link);
      String abstractHtml = null;
      for (String h : htmls) if (abstractHtml == null || h.length() > abstractHtml.length()) abstractHtml = h;
      List<String> issns = issns(it);
      String journal = nullIfBlank(text(it.kid("prism:publicationName")));
      if (journal == null) {
        String source = nullIfBlank(text(it.kid("dc:source")));
        if (source != null && Issn.normalise(source) == null) journal = source;
      }
      if (journal == null) journal = channelJournal;
      String firstPage = nullIfBlank(text(it.kid("prism:startingPage")));
      String lastPage = nullIfBlank(text(it.kid("prism:endingPage")));
      if (firstPage == null && lastPage == null) {
        String range = text(it.kid("prism:pageRange"));
        Matcher m = PAGE_RANGE.matcher(range.length() > 100 ? "" : range);
        if (m.matches()) {
          firstPage = m.group(1);
          lastPage = m.group(2);
        } else if (!range.isEmpty()) {
          firstPage = range;
        }
      }
      String issue = nullIfBlank(text(it.kid("prism:number")));
      if (issue == null) issue = nullIfBlank(text(it.kid("prism:issueIdentifier")));
      return new FeedItem(title, link, guid(it, feedUrl), authors(it), date(it), doi(it, htmls),
          issns.isEmpty() ? channelIssns : issns, journal, nullIfBlank(text(it.kid("prism:volume"))), issue, firstPage,
          lastPage, rights(it), categories(it), abstractHtml, pdfs);
    }

    // -- text helpers --

    /**
     * An element's text with markup kept as given, trimmed; "" for none. An element with child elements (Atom xhtml, or
     * an unescaped {@code <i>} in a title) is written out as markup with its text, so nothing of it is lost.
     */
    static String text(@Nullable Node n) {
      if (n == null) return "";
      if (!n.children().isEmpty()) {
        StringBuilder sb = new StringBuilder();
        for (Object o : n.content) write(o, sb);
        return sb.toString().strip();
      }
      return n.text().strip();
    }

    static void write(Object o, StringBuilder sb) {
      if (o instanceof String s) {
        sb.append(s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;"));
      } else if (o instanceof Node n) {
        String name = n.local();
        sb.append('<').append(name);
        for (Map.Entry<String, String> a : n.attrs.entrySet()) {
          if (a.getKey().equals("base")) continue;
          sb.append(' ').append(a.getKey()).append("=\"").append(a.getValue().replace("&", "&amp;").replace("\"", "&quot;")
              .replace("<", "&lt;")).append('"');
        }
        sb.append('>');
        for (Object c : n.content) write(c, sb);
        sb.append("</").append(name).append('>');
      }
    }

    /** Linear (a {@code [x]+$} regex is quadratic on a long run). */
    static String stripTrailing(String s, String chars) {
      int end = s.length();
      while (end > 0 && chars.indexOf(s.charAt(end - 1)) >= 0) end--;
      return s.substring(0, end);
    }

    static String norm(String s) {
      return s.replaceAll("[\\s\u00A0]+", " ").strip();
    }

    static @Nullable String nullIfBlank(@Nullable String s) {
      return s == null || s.isBlank() ? null : s;
    }

    static @Nullable Node first(Node n, String... keys) {
      for (String k : keys) {
        for (Node c : n.kids(k)) if (!text(c).isEmpty()) return c;
      }
      return null;
    }

    // -- fields --

    static @Nullable String date(Node it) {
      for (String k : DATE_KEYS) {
        for (Node c : it.kids(k)) {
          String t = text(c);
          if (!t.isEmpty()) return t;
        }
      }
      return null;
    }

    static @Nullable String guid(Node it, URI feedUrl) {
      String g = text(it.kid("rss:guid"));
      if (g.isEmpty()) g = text(it.kid("atom:id"));
      if (!g.isEmpty()) return g;
      String about = it.attr("about");
      if (about == null || about.isBlank()) return null;
      URI u = resolve(it.base, about);
      return u == null ? about.strip() : u.toString();
    }

    static @Nullable URI link(Node it, URI feedUrl) {
      for (Node c : it.kids("rss:link")) {
        String href = text(c);
        if (href.isEmpty()) href = c.attrs.getOrDefault("href", "").strip();
        URI u = httpUri(c.base, href);
        if (u != null) return u;
      }
      List<Node> atoms = it.kids("atom:link");
      for (Node c : atoms) { // alternate or unspecified first
        String rel = c.attrs.getOrDefault("rel", "alternate");
        if (rel.equalsIgnoreCase("alternate")) {
          String type = c.attrs.getOrDefault("type", "");
          if (type.toLowerCase(Locale.ROOT).contains("pdf")) continue;
          URI u = httpUri(c.base, c.attrs.getOrDefault("href", ""));
          if (u != null) return u;
        }
      }
      URI prismUrl = httpUri(it.base, text(it.kid("prism:url")));
      if (prismUrl != null) return prismUrl;
      Node guid = it.kid("rss:guid");
      if (guid != null && !"false".equalsIgnoreCase(guid.attr("isPermaLink"))) {
        URI u = httpUri(it.base, text(guid));
        if (u != null && text(guid).regionMatches(true, 0, "http", 0, 4)) return u;
      }
      String about = it.attr("about");
      if (about != null) return httpUri(it.base, about);
      return null;
    }

    static List<String> authors(Node it) {
      Set<String> out = new LinkedHashSet<>();
      for (Node c : it.kids("dc:creator")) {
        String a = stripTrailing(norm(c.text()), ",;").strip();
        if (!a.isEmpty()) out.add(a);
      }
      for (Node c : it.kids("rss:author")) {
        String a = stripEmail(norm(c.text()));
        if (a != null) out.add(a);
      }
      for (Node c : it.kids("atom:author")) {
        Node name = c.kid("atom:name");
        String a = name == null ? "" : norm(name.text());
        if (!a.isEmpty()) out.add(a);
      }
      return new ArrayList<>(out);
    }

    static @Nullable String stripEmail(String s) {
      if (s.isEmpty()) return null;
      if (s.length() > 1000) return s; // not an author string; no regex on it
      Matcher m = EMAIL_PAREN.matcher(s);
      if (m.matches()) s = m.group(1).strip();
      s = EMAIL_ANGLE.matcher(s).replaceAll("").strip();
      if (s.contains("@") && !s.contains(" ")) return null; // a bare address
      return s.isEmpty() ? null : s;
    }

    static List<String> issns(Node n) {
      Set<String> out = new LinkedHashSet<>();
      for (Node c : n.children()) {
        if (c.key.equalsIgnoreCase("prism:issn") || c.key.equalsIgnoreCase("prism:eissn")) {
          String v = Issn.normalise(text(c));
          if (v != null) out.add(v);
        }
      }
      return new ArrayList<>(out);
    }

    static List<String> rights(Node it) {
      Set<String> out = new LinkedHashSet<>();
      for (String k : List.of("dc:rights", "prism:copyright", "atom:rights")) {
        for (Node c : it.kids(k)) add(out, norm(text(c)));
      }
      for (Node c : it.children()) {
        if (c.key.equals("cc:license")) {
          String res = c.attr("resource");
          add(out, res != null ? norm(res) : norm(text(c)));
        } else if (c.key.equals("atom:link") && "license".equalsIgnoreCase(c.attr("rel"))) {
          URI u = resolve(c.base, c.attrs.getOrDefault("href", ""));
          add(out, u != null ? u.toString() : "");
        }
      }
      return new ArrayList<>(out);
    }

    static List<String> categories(Node it) {
      Set<String> out = new LinkedHashSet<>();
      for (Node c : it.kids("rss:category")) add(out, norm(text(c)));
      for (Node c : it.kids("dc:subject")) add(out, norm(text(c)));
      for (Node c : it.kids("atom:category")) {
        String t = c.attr("term");
        add(out, t != null && !t.isBlank() ? norm(t) : norm(c.attrs.getOrDefault("label", "")));
      }
      return new ArrayList<>(out);
    }

    static void add(Set<String> out, String s) {
      if (!s.isEmpty()) out.add(s);
    }

    /** The texts that may hold the abstract, as given and not blank, in the order of the brief. */
    static List<String> htmlTexts(Node it) {
      List<String> out = new ArrayList<>();
      for (String k : List.of("rss:description", "content:encoded", "atom:summary", "atom:content")) {
        for (Node c : it.kids(k)) {
          String t = text(c);
          if (!t.isEmpty()) out.add(t);
        }
      }
      return out;
    }

    /** {@code htmlBase}: what relative anchors in the item text are resolved against (the item's page, else the feed). */
    static List<URI> pdfLinks(Node it, List<String> htmls, URI htmlBase) {
      Set<URI> out = new LinkedHashSet<>();
      for (Node c : it.kids("rss:enclosure")) {
        String type = c.attrs.getOrDefault("type", "");
        String url = c.attrs.getOrDefault("url", "").strip();
        if (type.equalsIgnoreCase("application/pdf") || (type.isEmpty() && endsWithPdf(url))) {
          URI u = httpUri(c.base, url);
          if (u != null) out.add(u);
        }
      }
      for (Node c : it.kids("atom:link")) {
        if ("application/pdf".equalsIgnoreCase(c.attrs.get("type"))) {
          URI u = httpUri(c.base, c.attrs.getOrDefault("href", ""));
          if (u != null) out.add(u);
        }
      }
      for (String html : htmls) {
        Matcher m = ANCHOR_HREF.matcher(html);
        while (m.find()) {
          String href = (m.group(1) != null ? m.group(1) : m.group(2)).replace("&amp;", "&").strip();
          if (endsWithPdf(href)) {
            URI u = httpUri(htmlBase, href);
            if (u != null) out.add(u);
          }
        }
      }
      return new ArrayList<>(out);
    }

    static boolean endsWithPdf(String href) {
      String path = href;
      int cut = path.indexOf('#');
      if (cut >= 0) path = path.substring(0, cut);
      cut = path.indexOf('?');
      if (cut >= 0) path = path.substring(0, cut);
      path = path.toLowerCase(Locale.ROOT);
      return path.endsWith(".pdf") || path.endsWith("/download/pdf/") || path.endsWith("/download/pdf");
    }

    static @Nullable String doi(Node it, List<String> htmls) {
      String d = IdScheme.DOI.normalise(text(it.kid("prism:doi")));
      if (d != null) return d;
      for (Node c : it.kids("dc:identifier")) {
        d = IdScheme.DOI.normalise(text(c));
        if (d != null) return d;
      }
      d = IdScheme.DOI.normalise(text(it.kid("rss:guid")));
      if (d != null) return d;
      d = IdScheme.DOI.normalise(text(it.kid("atom:id")));
      if (d != null) return d;
      for (String candidate : linkStrings(it)) {
        Matcher m = DOI_IN_LINK.matcher(candidate);
        if (m.find()) {
          d = IdScheme.DOI.normalise(cleanDoi(m.group()));
          if (d != null) return d;
        }
      }
      // text: only a DOI the text labels as its own ("DOI: 10.…", a doi.org link); an unlabelled one is as likely a reference
      for (String h : htmls) {
        Matcher m = DOI_LABELLED.matcher(h);
        if (m.find()) {
          d = IdScheme.DOI.normalise(cleanDoi(m.group(1)));
          if (d != null) return d;
        }
      }
      return null;
    }

    static List<String> linkStrings(Node it) {
      List<String> out = new ArrayList<>();
      for (Node c : it.kids("rss:link")) out.add(text(c));
      for (Node c : it.kids("atom:link")) {
        if ("alternate".equalsIgnoreCase(c.attrs.getOrDefault("rel", "alternate"))) out.add(c.attrs.getOrDefault("href", ""));
      }
      out.add(text(it.kid("prism:url")));
      String about = it.attr("about");
      if (about != null) out.add(about);
      return out;
    }

    static String cleanDoi(String raw) {
      String s = stripTrailing(raw.strip(), ".,;:");
      s = DOI_SUFFIX.matcher(s).replaceFirst("");
      return stripTrailing(s, ".,;:");
    }
  }

  // ---- URLs ----

  /** {@code ref} resolved against {@code base}; null when it is not a URI even after encoding the characters feeds get wrong. */
  private static @Nullable URI resolve(URI base, String ref) {
    StringBuilder sb = new StringBuilder(ref.length() + 8);
    for (char c : ref.strip().toCharArray()) {
      if (c <= ' ' || "\"<>\\^`{|}".indexOf(c) >= 0) sb.append('%').append(String.format("%02X", (int) c & 0xFF));
      else sb.append(c);
    }
    try {
      return base.resolve(URI.create(sb.toString()));
    } catch (IllegalArgumentException e) {
      return null;
    }
  }

  /** An absolute http(s) URI, or null. */
  private static @Nullable URI httpUri(URI base, String ref) {
    if (ref == null || ref.isBlank()) return null;
    URI u = resolve(base, ref);
    if (u == null || u.getScheme() == null || u.getHost() == null) return null;
    String scheme = u.getScheme().toLowerCase(Locale.ROOT);
    return scheme.equals("http") || scheme.equals("https") ? u : null;
  }

  // ---- sniffing and repairing ----

  private static boolean isBlank(byte[] body) {
    for (byte b : body) if (b != ' ' && b != '\n' && b != '\r' && b != '\t') return false;
    return true;
  }

  private static boolean looksLikeHtml(byte[] body) {
    int n = Math.min(body.length, 2048);
    String head = new String(body, 0, n, StandardCharsets.ISO_8859_1);
    int i = 0;
    while (i < head.length()) {
      char c = head.charAt(i);
      if (c == ' ' || c == '\n' || c == '\r' || c == '\t' || c == '\uFEFF' || c == '\u00EF' || c == '\u00BB' || c == '\u00BF') i++;
      else break;
    }
    String start = head.substring(i, Math.min(head.length(), i + 20)).toLowerCase(Locale.ROOT);
    return start.startsWith("<!doctype html") || start.startsWith("<html");
  }

  private static final Pattern XML_DECL_ENCODING = Pattern.compile("^\\s*<\\?xml[^>]*encoding\\s*=\\s*[\"']([A-Za-z0-9._-]+)[\"']");

  /** The body as text: the encoding the XML declaration names (UTF-8 without one), bad bytes replaced. */
  private static String decode(byte[] body) {
    Charset cs = StandardCharsets.UTF_8;
    if (body.length >= 2 && (body[0] & 0xFF) == 0xFE && (body[1] & 0xFF) == 0xFF) {
      cs = StandardCharsets.UTF_16BE;
    } else if (body.length >= 2 && (body[0] & 0xFF) == 0xFF && (body[1] & 0xFF) == 0xFE) {
      cs = StandardCharsets.UTF_16LE;
    } else {
      String head = new String(body, 0, Math.min(body.length, 200), StandardCharsets.ISO_8859_1);
      Matcher m = XML_DECL_ENCODING.matcher(head.startsWith("\u00EF\u00BB\u00BF") ? head.substring(3) : head);
      if (m.find()) {
        try {
          cs = Charset.forName(m.group(1));
        } catch (RuntimeException ignored) {
          // unknown name: UTF-8
        }
      }
    }
    String text = new String(body, cs); // malformed input becomes U+FFFD
    return text.startsWith("\uFEFF") ? text.substring(1) : text;
  }

  private static final Pattern REFERENCE = Pattern.compile("&(?:(#[0-9]+;)|(#[xX][0-9a-fA-F]+;)|([A-Za-z][A-Za-z0-9]*);)?");
  private static final Set<String> XML_ENTITIES = Set.of("amp", "lt", "gt", "quot", "apos");

  /**
   * The text made well-formed: illegal characters removed, then outside CDATA every HTML named entity written as a
   * numeric reference, a bare ampersand as {@code &amp;} and any other named entity as literal text.
   */
  static String repair(String text) {
    String clean = declareKnownPrefixes(OaiPmhClient.stripIllegal(text));
    StringBuilder out = new StringBuilder(clean.length() + 64);
    int pos = 0;
    while (pos < clean.length()) {
      int start = clean.indexOf("<![CDATA[", pos);
      if (start < 0) break;
      int end = clean.indexOf("]]>", start + 9);
      if (end < 0) break; // unterminated: the rest is plain text and stays an error
      out.append(entities(clean.substring(pos, start)));
      out.append(clean, start, end + 3);
      pos = end + 3;
    }
    out.append(entities(clean.substring(pos)));
    return out.toString();
  }

  /** The prefixes feeds use without declaring them, and the namespaces they mean. */
  private static final Map<String, String> KNOWN_PREFIXES = Map.ofEntries(
      Map.entry("dc", "http://purl.org/dc/elements/1.1/"),
      Map.entry("dcterms", "http://purl.org/dc/terms/"),
      Map.entry("content", "http://purl.org/rss/1.0/modules/content/"),
      Map.entry("prism", "http://prismstandard.org/namespaces/basic/2.0/"),
      Map.entry("atom", "http://www.w3.org/2005/Atom"),
      Map.entry("rdf", "http://www.w3.org/1999/02/22-rdf-syntax-ns#"),
      Map.entry("cc", "http://web.resource.org/cc/"),
      Map.entry("creativeCommons", "http://backend.userland.com/creativeCommonsRssModule"),
      Map.entry("media", "http://search.yahoo.com/mrss/"),
      Map.entry("sy", "http://purl.org/rss/1.0/modules/syndication/"),
      Map.entry("slash", "http://purl.org/rss/1.0/modules/slash/"),
      Map.entry("wfw", "http://wellformedweb.org/CommentAPI/"));

  /**
   * Adds {@code xmlns:} declarations for the well-known prefixes to the root start tag when the text uses a prefix
   * that is declared nowhere (hand-rolled RSS 2.0 often writes {@code <dc:creator>} without declaring {@code dc}).
   * Linear: one scan for the root tag, one {@code indexOf} per use test.
   */
  static String declareKnownPrefixes(String text) {
    int[] root = rootStartTag(text);
    if (root == null) return text;
    StringBuilder add = new StringBuilder();
    for (Map.Entry<String, String> e : new java.util.TreeMap<>(KNOWN_PREFIXES).entrySet()) {
      String p = e.getKey();
      if (text.contains("xmlns:" + p + "=") || text.contains("xmlns:" + p + " =")) continue;
      if (usesPrefix(text, p)) add.append(" xmlns:").append(p).append("=\"").append(e.getValue()).append('"');
    }
    if (add.length() == 0) return text;
    int insertAt = root[1]; // just before '>' or '/>'
    if (insertAt > root[0] && text.charAt(insertAt - 1) == '/') insertAt--;
    return text.substring(0, insertAt) + add + text.substring(insertAt);
  }

  /** {@code <p:}, {@code </p:} or an attribute {@code p:name=}. */
  private static boolean usesPrefix(String text, String p) {
    if (text.contains("<" + p + ":") || text.contains("</" + p + ":")) return true;
    int from = 0;
    String needle = " " + p + ":";
    while ((from = text.indexOf(needle, from)) >= 0) {
      int i = from + needle.length();
      while (i < text.length() && (Character.isLetterOrDigit(text.charAt(i)) || text.charAt(i) == '-' || text.charAt(i) == '_')) i++;
      if (i > from + needle.length() && i < text.length() && text.charAt(i) == '=') return true;
      from += needle.length();
    }
    return false;
  }

  /** Start and the index of the closing '>' of the first element's start tag, skipping the prolog; null if none. */
  private static int @Nullable [] rootStartTag(String t) {
    int i = 0;
    int n = t.length();
    while (i < n) {
      int lt = t.indexOf('<', i);
      if (lt < 0 || lt + 1 >= n) return null;
      char c = t.charAt(lt + 1);
      if (c == '?') {
        int end = t.indexOf("?>", lt + 2);
        if (end < 0) return null;
        i = end + 2;
      } else if (t.startsWith("<!--", lt)) {
        int end = t.indexOf("-->", lt + 4);
        if (end < 0) return null;
        i = end + 3;
      } else if (c == '!') { // DOCTYPE, possibly with an internal subset in [...]
        int j = lt + 2;
        int bracket = 0;
        while (j < n) {
          char d = t.charAt(j);
          if (d == '[') bracket++;
          else if (d == ']') bracket--;
          else if (d == '>' && bracket <= 0) break;
          j++;
        }
        if (j >= n) return null;
        i = j + 1;
      } else if (Character.isLetter(c) || c == '_') {
        char quote = 0;
        for (int j = lt + 1; j < n; j++) {
          char d = t.charAt(j);
          if (quote != 0) {
            if (d == quote) quote = 0;
          } else if (d == '"' || d == '\'') {
            quote = d;
          } else if (d == '>') {
            return new int[] {lt, j};
          }
        }
        return null;
      } else {
        return null;
      }
    }
    return null;
  }

  private static String entities(String text) {
    if (text.indexOf('&') < 0) return text;
    Matcher m = REFERENCE.matcher(text);
    StringBuilder sb = new StringBuilder(text.length() + 16);
    while (m.find()) {
      String replacement;
      if (m.group(1) != null || m.group(2) != null) {
        replacement = m.group();
      } else if (m.group(3) != null) {
        String name = m.group(3);
        Integer cp = HTML_ENTITIES.get(name);
        replacement = XML_ENTITIES.contains(name) ? m.group() : cp != null ? "&#" + cp + ";" : "&amp;" + name + ";";
      } else {
        replacement = "&amp;"; // a bare ampersand
      }
      m.appendReplacement(sb, Matcher.quoteReplacement(replacement));
    }
    m.appendTail(sb);
    return sb.toString();
  }

  private static String firstLine(@Nullable String message) {
    if (message == null) return "unreadable";
    int nl = message.indexOf('\n');
    String line = (nl < 0 ? message : message.substring(0, nl)).strip();
    return line.length() > 200 ? line.substring(0, 200) : line;
  }

  /** HTML named entities (HTML 4: Latin-1, symbols, Greek, punctuation) and a few later ones, to their code points. */
  static final Map<String, Integer> HTML_ENTITIES = entityTable();

  private static Map<String, Integer> entityTable() {
    Map<String, Integer> m = new LinkedHashMap<>();
    String latin1 = "nbsp iexcl cent pound curren yen brvbar sect uml copy ordf laquo not shy reg macr deg plusmn sup2 sup3 "
        + "acute micro para middot cedil sup1 ordm raquo frac14 frac12 frac34 iquest Agrave Aacute Acirc Atilde Auml Aring "
        + "AElig Ccedil Egrave Eacute Ecirc Euml Igrave Iacute Icirc Iuml ETH Ntilde Ograve Oacute Ocirc Otilde Ouml times "
        + "Oslash Ugrave Uacute Ucirc Uuml Yacute THORN szlig agrave aacute acirc atilde auml aring aelig ccedil egrave "
        + "eacute ecirc euml igrave iacute icirc iuml eth ntilde ograve oacute ocirc otilde ouml divide oslash ugrave uacute "
        + "ucirc uuml yacute thorn yuml";
    int cp = 160;
    for (String n : latin1.split(" ")) m.put(n, cp++);
    String greekUpper = "Alpha Beta Gamma Delta Epsilon Zeta Eta Theta Iota Kappa Lambda Mu Nu Xi Omicron Pi Rho";
    cp = 913;
    for (String n : greekUpper.split(" ")) m.put(n, cp++);
    cp = 931;
    for (String n : "Sigma Tau Upsilon Phi Chi Psi Omega".split(" ")) m.put(n, cp++);
    cp = 945;
    String greekLower = "alpha beta gamma delta epsilon zeta eta theta iota kappa lambda mu nu xi omicron pi rho sigmaf sigma tau "
        + "upsilon phi chi psi omega";
    for (String n : greekLower.split(" ")) m.put(n, cp++);
    Object[] others = {"OElig", 338, "oelig", 339, "Scaron", 352, "scaron", 353, "Yuml", 376, "fnof", 402, "circ", 710,
        "tilde", 732, "ensp", 8194, "emsp", 8195, "thinsp", 8201, "zwnj", 8204, "zwj", 8205, "lrm", 8206, "rlm", 8207,
        "ndash", 8211, "mdash", 8212, "lsquo", 8216, "rsquo", 8217, "sbquo", 8218, "ldquo", 8220, "rdquo", 8221,
        "bdquo", 8222, "dagger", 8224, "Dagger", 8225, "bull", 8226, "hellip", 8230, "permil", 8240, "prime", 8242,
        "Prime", 8243, "lsaquo", 8249, "rsaquo", 8250, "oline", 8254, "frasl", 8260, "euro", 8364, "trade", 8482,
        "larr", 8592, "uarr", 8593, "rarr", 8594, "darr", 8595, "harr", 8596, "part", 8706, "nabla", 8711, "isin", 8712,
        "sum", 8721, "minus", 8722, "radic", 8730, "infin", 8734, "there4", 8756, "asymp", 8776, "ne", 8800,
        "equiv", 8801, "le", 8804, "ge", 8805, "female", 9792, "male", 9794};
    for (int i = 0; i < others.length; i += 2) m.put((String) others[i], (Integer) others[i + 1]);
    return Map.copyOf(m);
  }
}

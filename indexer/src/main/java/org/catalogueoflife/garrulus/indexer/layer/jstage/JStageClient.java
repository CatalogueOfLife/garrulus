package org.catalogueoflife.garrulus.indexer.layer.jstage;

import java.net.URI;
import java.net.http.HttpResponse;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import org.catalogueoflife.garrulus.indexer.http.HttpProblem;
import org.catalogueoflife.garrulus.indexer.http.PoliteHttp;
import org.catalogueoflife.garrulus.indexer.layer.oai.OaiPmhClient;
import org.catalogueoflife.garrulus.store.work.TitleText;
import org.jspecify.annotations.Nullable;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;

/**
 * The J-STAGE WebAPI ({@code /searchapi/do?service=3}, an Atom feed with PRISM and OpenSearch elements, keyless) through
 * {@link PoliteHttp}: the articles of a journal by its J-STAGE code ({@code cdjournal}), from a publication year on,
 * paged by {@code start} (1-based) and {@code count}. The API has no abstract and no date but the year.
 *
 * <p>An error is an HTTP 200 whose {@code <result><status>} is not {@code 0} and whose entry is empty. ERR_001 means
 * "no hits": an unknown {@code cdjournal}, but also a known journal asked from a year it has no articles in; it is a
 * {@link JStageError} (never an empty page) and the caller tells the two apart by asking over all years. Any other
 * error status (ERR_014, an invalid parameter) is an {@link IllegalStateException}: an ordinary failure that is tried
 * again. A {@code WARN_...} status is only a warning and the entries are read. The XML is read with the same hardened parser as OAI-PMH (a DOCTYPE is refused,
 * nothing external is resolved).
 */
public class JStageClient {

  /** Entries of a harvest page; the WebAPI allows up to 1000. */
  public static final int PAGE_SIZE = 100;
  /** The status of an answer without hits: an unknown journal, or a year without articles. */
  public static final String NO_HITS = "ERR_001";
  private static final Pattern CDJOURNAL = Pattern.compile("[a-z0-9]{1,64}");

  /**
   * One article of the answer. {@code link} is the English article link, else the Japanese one; {@code authors} the
   * English names, else the Japanese ones; {@code pubYear} is the {@code pubyear} text.
   */
  public record JStageEntry(@Nullable String titleEn, @Nullable String titleJa, @Nullable String link,
      @Nullable String doi, @Nullable String volume, @Nullable String number, @Nullable String startingPage,
      @Nullable String endingPage, @Nullable String pubYear, List<String> authors, @Nullable String cdjournal) {

    public JStageEntry {
      authors = List.copyOf(authors);
    }
  }

  /** One page: its entries and J-STAGE's total for the query. */
  public record JStagePage(List<JStageEntry> entries, long total) {
  }

  /** J-STAGE answered ERR_001 (no hits) in a 200 answer. Not retryable: {@link #code()} is the status. */
  public static final class JStageError extends HttpProblem {
    private final String code;

    JStageError(URI uri, String code, String message) {
      super(uri, 200, false, message, null);
      this.code = code;
    }

    /** The status, such as {@code ERR_001}. */
    public String code() {
      return code;
    }
  }

  private final PoliteHttp http;
  private final String base;

  public JStageClient(PoliteHttp http, String baseUrl) {
    this.http = http;
    this.base = baseUrl.endsWith("/") ? baseUrl.substring(0, baseUrl.length() - 1) : baseUrl;
  }

  /** A J-STAGE journal code such as {@code venus} or {@code jjsystent}: lower-case letters and digits. */
  public static boolean validCdjournal(@Nullable String cdjournal) {
    return cdjournal != null && CDJOURNAL.matcher(cdjournal).matches();
  }

  /**
   * The articles of a journal published in {@code pubYearFrom} or later ({@code 0} or less: any year), from the
   * 1-based entry {@code start}, at most {@code count}.
   *
   * @throws JStageError ERR_001, no hits (an unknown journal code, or a year the journal has no articles in)
   * @throws HttpProblem a non-200 answer (5xx and 429 are retryable) or an answer that is not a J-STAGE feed
   */
  public JStagePage search(String cdjournal, int pubYearFrom, int start, int count) {
    if (!validCdjournal(cdjournal)) throw new IllegalArgumentException("not a J-STAGE journal code: " + cdjournal);
    URI uri = URI.create(base + "/searchapi/do?service=3&cdjournal=" + cdjournal
        + (pubYearFrom > 0 ? "&pubyearfrom=" + pubYearFrom : "") + "&start=" + start + "&count=" + count);
    HttpResponse<byte[]> resp = http.get(uri, Map.of("Accept", "application/xml"));
    int status = resp.statusCode();
    if (status != 200) {
      throw new HttpProblem(uri, status, status >= 500 || status == 429, "J-STAGE answered " + status, null);
    }
    Document doc;
    try {
      doc = OaiPmhClient.parse(resp.body());
    } catch (Exception e) {
      throw unreadable(uri, e.getMessage(), e);
    }
    Element root = doc.getDocumentElement();
    Element result = child(root, "result");
    String code = result == null ? null : text(result, "status");
    if (code == null || code.isEmpty()) throw unreadable(uri, "no status in the answer", null);
    if (!code.equals("0") && !code.startsWith("WARN")) {
      String message = text(result, "message");
      String text = "J-STAGE answered " + code + " for journal code " + cdjournal
          + (message == null || message.isEmpty() || message.equals(code) ? "" : ": " + message);
      if (code.equals(NO_HITS)) throw new JStageError(uri, code, text);
      throw new IllegalStateException(text);
    }
    List<JStageEntry> entries = new ArrayList<>();
    for (Element e : children(root, "entry")) entries.add(entry(e));
    return new JStagePage(entries, total(root));
  }

  private static JStageEntry entry(Element e) {
    Element title = child(e, "article_title");
    Element link = child(e, "article_link");
    Element author = child(e, "author");
    String linkEn = link == null ? null : text(link, "en");
    String linkJa = link == null ? null : text(link, "ja");
    List<String> authors = names(author, "en");
    if (authors.isEmpty()) authors = names(author, "ja");
    return new JStageEntry(title(title, "en"), title(title, "ja"), linkEn != null ? linkEn : linkJa, text(e, "doi"),
        text(e, "volume"), text(e, "number"), text(e, "startingPage"), text(e, "endingPage"), text(e, "pubyear"),
        authors, text(e, "cdjournal"));
  }

  private static @Nullable String title(@Nullable Element parent, String lang) {
    String t = parent == null ? null : text(parent, lang);
    return t == null ? null : TitleText.clean(t);
  }

  private static List<String> names(@Nullable Element author, String lang) {
    List<String> out = new ArrayList<>();
    Element l = author == null ? null : child(author, lang);
    if (l == null) return out;
    for (Element n : children(l, "name")) {
      String name = TitleText.clean(n.getTextContent());
      if (name != null && !name.isBlank()) out.add(name);
    }
    return out;
  }

  private static long total(Element root) {
    String t = text(root, "totalResults");
    if (t == null) return 0;
    try {
      return Long.parseLong(t);
    } catch (NumberFormatException e) {
      return 0;
    }
  }

  private static HttpProblem unreadable(URI uri, @Nullable String why, @Nullable Throwable cause) {
    return new HttpProblem(uri, 200, false, "Unreadable J-STAGE response from " + uri + ": " + why, cause);
  }

  /** The first child element with this local name, or null. */
  private static @Nullable Element child(Element parent, String name) {
    for (Node n = parent.getFirstChild(); n != null; n = n.getNextSibling()) {
      if (n instanceof Element e && name.equals(localName(e))) return e;
    }
    return null;
  }

  private static List<Element> children(Element parent, String name) {
    List<Element> out = new ArrayList<>();
    for (Node n = parent.getFirstChild(); n != null; n = n.getNextSibling()) {
      if (n instanceof Element e && name.equals(localName(e))) out.add(e);
    }
    return out;
  }

  private static String localName(Element e) {
    String n = e.getLocalName() != null ? e.getLocalName() : e.getTagName();
    int colon = n.indexOf(':');
    return colon < 0 ? n : n.substring(colon + 1);
  }

  /** The stripped text of the first child with this name, null when it is missing or empty. */
  private static @Nullable String text(Element parent, String name) {
    Element c = child(parent, name);
    if (c == null) return null;
    String t = c.getTextContent().strip();
    return t.isEmpty() ? null : t;
  }
}

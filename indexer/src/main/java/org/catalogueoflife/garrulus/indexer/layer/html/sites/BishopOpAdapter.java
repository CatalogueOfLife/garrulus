package org.catalogueoflife.garrulus.indexer.layer.html.sites;

import java.io.IOException;
import java.net.URI;
import java.time.Duration;
import java.time.Period;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.catalogueoflife.garrulus.indexer.layer.html.Entry;
import org.catalogueoflife.garrulus.indexer.layer.html.Expectations;
import org.catalogueoflife.garrulus.indexer.layer.html.IssueEntries;
import org.catalogueoflife.garrulus.indexer.layer.html.IssueRef;
import org.catalogueoflife.garrulus.indexer.layer.html.SiteAdapter;
import org.catalogueoflife.garrulus.indexer.layer.html.SiteContext;
import org.catalogueoflife.garrulus.indexer.layer.html.kit.Dates;
import org.catalogueoflife.garrulus.indexer.layer.html.kit.Fields;
import org.catalogueoflife.garrulus.indexer.layer.html.kit.Groups;
import org.catalogueoflife.garrulus.indexer.layer.html.kit.Markup;
import org.catalogueoflife.garrulus.store.ident.WebUrls;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Component;

/**
 * Bishop Museum Occasional Papers (hbs.bishopmuseum.org, a static page): {@code /PUBS-ONLINE/bmop.html} lists every
 * volume since 1898, oldest first, and is the listing and the only issue at once. Its entries are text segments, not
 * elements: each {@code <p>} that holds a {@code pdf/op...} link is split at {@code <br>}, and a segment is read with a
 * regex. Only segments that carry a "[published online date]" of a year the layer keeps are candidates: the older
 * formats (a ". " instead of the dash, no online date) are neither entries nor failures. There are no abstracts,
 * DOIs or article pages, so an entry is found again by its PDF. The page is a static file with a strong ETag, so it
 * is the one adapter that reads its listing conditionally: a 304 means nothing changed.
 */
@Component
public class BishopOpAdapter implements SiteAdapter {

  private static final String LISTING = "/PUBS-ONLINE/bmop.html";
  /** The PDF links are relative to the listing's folder. */
  private static final String FOLDER = "/PUBS-ONLINE/";
  private static final String PDF_LINK = "a[href^=pdf/op]";
  private static final Pattern PUBLISHED = Pattern.compile("(?i)\\[\\s*published online\\s+[^\\]]*?(\\d{4})\\s*\\]");
  private static final Pattern VOLUME = Pattern.compile("Volume\\s+(\\d+)");
  /** The research's segment regex, run on the segment's text with its italics marked. */
  private static final Pattern SEGMENT = Pattern.compile("^(?:Volume\\s+(?<volume>\\d+)\\.\\s*)?-?\\s*(?<title>.+?)\\s*[\\u2014\\u2013]+\\s*"
      + "(?<authors>.+?)\\s+Pp?\\.\\s*(?<pages>[\\dxivlc]+(?:\\s*[-\\u2013]\\s*[\\dxivlc]+)?)\\.?.*?\\[\\s*pdf\\s*\\]\\s*"
      + "(?:\\[published online (?<date>\\d{1,2} \\w+ \\d{4})\\])?");
  /** A last initial ends in a full stop that belongs to the name. */
  private static final Pattern ENDS_IN_INITIAL = Pattern.compile(".*\\b\\p{Lu}\\.$");

  @Override
  public String id() {
    return "bishop-op";
  }

  @Override
  public URI defaultBase() {
    return URI.create("http://hbs.bishopmuseum.org");
  }

  @Override
  public Duration revisit() {
    return Duration.ofDays(7);
  }

  @Override
  public int reread() {
    return 1;
  }

  @Override
  public Expectations expect() {
    return new Expectations(1, 0.9, 1.0, 0.9, null, Period.ofMonths(12));
  }

  /** The one pseudo-issue; reading the page as the listing is what lets its ETag turn an unchanged visit into a 304. */
  @Override
  public List<IssueRef> issues(SiteContext ctx) throws IOException {
    URI url = ctx.base().resolve(LISTING);
    ctx.listing(url);
    return List.of(new IssueRef("all", url, "Occasional Papers", null));
  }

  @Override
  public IssueEntries entries(SiteContext ctx, IssueRef issue) throws IOException {
    Document doc = ctx.page(issue.url());
    List<Entry> entries = new ArrayList<>();
    List<String> unparsed = new ArrayList<>();
    for (Element p : doc.select("p:has(" + PDF_LINK + ")")) {
      String pVolume = paragraphVolume(p);
      for (Element segment : Groups.segments(p)) {
        Element link = segment.selectFirst(PDF_LINK);
        if (link == null) continue;
        Matcher published = PUBLISHED.matcher(Markup.text(segment));
        if (!published.find() || Integer.parseInt(published.group(1)) < ctx.firstYear()) continue;
        URI pdf = pdfUrl(ctx.base(), link.attr("href"));
        if (pdf == null) continue;

        Matcher m = SEGMENT.matcher(Markup.italics(segment));
        if (!m.find()) {
          unparsed.add(WebUrls.normalise(pdf.toString()));
          continue;
        }
        String volume = m.group("volume") != null ? m.group("volume") : pVolume;
        entries.add(new Entry(title(m.group("title")), Fields.authors(authors(m.group("authors"))), volume, null,
            Fields.pages(m.group("pages")), m.group("date") == null ? null : Dates.parse(m.group("date")), null, null,
            null, pdf, null));
      }
    }
    return new IssueEntries(entries, unparsed);
  }

  /** The {@code <strong>Volume N</strong>} of a paragraph: the volume of its papers. */
  private static @Nullable String paragraphVolume(Element p) {
    for (Element s : p.select("strong")) {
      Matcher m = VOLUME.matcher(Markup.text(s));
      if (m.find()) return m.group(1);
    }
    return null;
  }

  /** The PDF on the context's base, in the listing's folder. */
  private static @Nullable URI pdfUrl(URI base, String href) {
    try {
      URI h = URI.create(href.strip());
      String path = h.getRawPath();
      if (path == null || path.isEmpty()) return null;
      return base.resolve(path.startsWith("/") ? path : FOLDER + path);
    } catch (IllegalArgumentException e) {
      return null;
    }
  }

  /** The title without the full stop that closes it before the dash. */
  private static String title(String s) {
    String t = s.strip();
    return t.endsWith(".") ? t.substring(0, t.length() - 1).strip() : t;
  }

  /** The byline as plain text (the regex ran on the escaped, italics-marked form), without the full stop that ends it. */
  private static String authors(String s) {
    String t = s.replaceAll("</?i>", "").replace("&lt;", "<").replace("&gt;", ">").replace("&amp;", "&").strip();
    return t.endsWith(".") && !ENDS_IN_INITIAL.matcher(t).matches() ? t.substring(0, t.length() - 1).strip() : t;
  }
}

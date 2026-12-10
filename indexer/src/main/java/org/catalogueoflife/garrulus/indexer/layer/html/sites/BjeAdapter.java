package org.catalogueoflife.garrulus.indexer.layer.html.sites;

import java.io.IOException;
import java.net.URI;
import java.time.Duration;
import java.time.Period;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.catalogueoflife.garrulus.indexer.layer.html.Entry;
import org.catalogueoflife.garrulus.indexer.layer.html.Expectations;
import org.catalogueoflife.garrulus.indexer.layer.html.IssueEntries;
import org.catalogueoflife.garrulus.indexer.layer.html.IssueRef;
import org.catalogueoflife.garrulus.indexer.layer.html.SiteAdapter;
import org.catalogueoflife.garrulus.indexer.layer.html.SiteContext;
import org.catalogueoflife.garrulus.indexer.layer.html.kit.Fields;
import org.catalogueoflife.garrulus.indexer.layer.html.kit.Groups;
import org.catalogueoflife.garrulus.indexer.layer.html.kit.Markup;
import org.catalogueoflife.garrulus.indexer.layer.html.kit.PartialDate;
import org.catalogueoflife.garrulus.store.ident.WebUrls;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Component;

/**
 * Belgian Journal of Entomology (srbe-kbve.be, Drupal 7): one page per year, linked from the site menu, newest article
 * first. In the page's body each article is a pair of {@code h3} siblings with empty {@code h3} and {@code p}
 * elements between: "BJE 2026 vol. 165 - Authors", then the title with its page count "(17pp)" and the PDF link. There
 * are no abstracts, DOIs or article pages. The site gives no usable validators and the current year grows, so the menu
 * and the year pages are read as pages (never a 304).
 */
@Component
public class BjeAdapter implements SiteAdapter {

  /** A year page link of the menu; the range page "1999-2008" is no year page. */
  private static final Pattern YEAR_LINK = Pattern.compile("^/cm/belgian-journal-entomology-(\\d{4})/?$");
  private static final Pattern HEADER = Pattern.compile("^BJE (\\d{4}) vol\\. (\\d+) - (.+)$");
  private static final Pattern PAGE_COUNT = Pattern.compile("\\(\\s*\\d+\\s*pp?\\.?\\s*\\)");
  private static final String PDF = "a[href$=.pdf]";

  @Override
  public String id() {
    return "bje";
  }

  @Override
  public URI defaultBase() {
    return URI.create("https://www.srbe-kbve.be");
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
    return new Expectations(1, 1.0, 1.0, 0.9, null, Period.ofMonths(6));
  }

  /** The year pages of the menu on the home page, newest year first. */
  @Override
  public List<IssueRef> issues(SiteContext ctx) throws IOException {
    Document doc = ctx.page(ctx.base().resolve("/"));
    Map<Integer, IssueRef> byYear = new TreeMap<>(Comparator.reverseOrder());
    for (Element a : doc.select("a[href^=/cm/belgian-journal-entomology-]")) {
      Matcher m = YEAR_LINK.matcher(a.attr("href").strip());
      if (!m.matches()) continue;
      int year = Integer.parseInt(m.group(1));
      if (year < ctx.firstYear()) continue;
      String label = Markup.text(a);
      byYear.putIfAbsent(year, new IssueRef(Integer.toString(year), ctx.base().resolve("/cm/belgian-journal-entomology-" + year),
          label.isEmpty() ? Integer.toString(year) : label, new PartialDate(year, null, null)));
    }
    return new ArrayList<>(byYear.values());
  }

  @Override
  public IssueEntries entries(SiteContext ctx, IssueRef issue) throws IOException {
    Document doc = ctx.page(issue.url());
    Element body = doc.selectFirst("div.field-name-body div.field-item");
    List<Entry> entries = new ArrayList<>();
    List<String> unparsed = new ArrayList<>();
    if (body == null) return new IssueEntries(entries, unparsed);

    Set<Element> owned = new HashSet<>(); // the title headings that belong to a header
    for (List<Element> group : Groups.siblings(body, BjeAdapter::isHeader)) {
      Matcher header = HEADER.matcher(Markup.text(group.get(0)));
      if (!header.matches()) continue;
      Element titleH3 = null;
      for (Element e : group.subList(1, group.size())) {
        if (e.normalName().equals("h3") && e.selectFirst(PDF) != null) {
          titleH3 = e;
          break;
        }
      }
      URI pdf = titleH3 == null ? null : pdfUrl(ctx.base(), titleH3.selectFirst(PDF).attr("href"));
      String title = titleH3 == null ? "" : title(titleH3);
      if (pdf == null || title.isEmpty()) {
        unparsed.add("heading:" + Markup.text(group.get(0)));
        continue;
      }
      owned.add(titleH3);
      entries.add(new Entry(title, Fields.authors(header.group(3)), header.group(2), null, null,
          new PartialDate(Integer.parseInt(header.group(1)), null, null), null, null, null, pdf, null));
    }

    // a PDF heading no header owns: an article whose header the regex cannot read, or a second PDF under one header
    for (Element h3 : body.select("h3:has(" + PDF + ")")) {
      if (owned.contains(h3) || isHeader(h3)) continue;
      URI pdf = pdfUrl(ctx.base(), h3.selectFirst(PDF).attr("href"));
      unparsed.add(pdf == null ? "heading:" + Markup.text(h3) : WebUrls.normalise(pdf.toString()));
    }
    return new IssueEntries(entries, unparsed);
  }

  private static boolean isHeader(Element e) {
    return e.normalName().equals("h3") && HEADER.matcher(Markup.text(e)).matches();
  }

  /** The heading's title: its italics kept, the PDF link and the page count removed; a title inside the link is used. */
  private static String title(Element h3) {
    Element copy = h3.clone();
    for (Element a : copy.select(PDF)) a.remove();
    String title = clean(Markup.italics(copy));
    if (!title.isEmpty()) return title;
    return clean(Markup.italics(h3.selectFirst(PDF)));
  }

  private static String clean(String s) {
    return PAGE_COUNT.matcher(s).replaceAll(" ").replaceAll("\\s+", " ").replaceAll("^[\\s\\u2013\\u2014-]+|[\\s\\u2013\\u2014-]+$", "");
  }

  /** The PDF on the context's base: the link's path and query, whatever host the page names. */
  private static @Nullable URI pdfUrl(URI base, String href) {
    try {
      URI h = URI.create(href.strip());
      String path = h.getRawPath();
      if (path == null || path.isEmpty()) return null;
      return base.resolve(h.getRawQuery() == null ? path : path + "?" + h.getRawQuery());
    } catch (IllegalArgumentException e) {
      return null;
    }
  }
}

package org.catalogueoflife.garrulus.indexer.layer.html.sites;

import java.io.IOException;
import java.net.URI;
import java.time.Duration;
import java.time.Period;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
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
import org.catalogueoflife.garrulus.indexer.layer.html.kit.Markup;
import org.catalogueoflife.garrulus.indexer.layer.html.kit.PartialDate;
import org.catalogueoflife.garrulus.store.ident.WebUrls;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Component;

/**
 * Acta Musei Moraviae, Scientiae Biologicae (ammbiol.com, TYPO3): the archive lists every issue as a tile, an issue
 * page has one list item per article with its title (some bilingual, "English [Czech]", kept verbatim), authors, PDF
 * and full abstract. The issue's volume, number and date come from the page's description. The newest issue grows
 * through its year, so the archive and the pages are read as pages (never a 304).
 */
@Component
public class AmmBiolAdapter implements SiteAdapter {

  private static final Pattern PRODUCT = Pattern.compile("tx_odcatalog_show(?:\\[|%5[Bb])product(?:]|%5[Dd])=(\\d+)");
  private static final Pattern VOLUME = Pattern.compile("Volume\\s+(\\d+)");
  private static final Pattern NUMBER = Pattern.compile("Number\\s+([^,\\s]+)");
  private static final Pattern PUBLISHED = Pattern.compile("Published\\s+on\\s+(.+)$");

  @Override
  public String id() {
    return "amm-biol";
  }

  @Override
  public URI defaultBase() {
    return URI.create("https://www.ammbiol.com");
  }

  @Override
  public Duration revisit() {
    return Duration.ofDays(14);
  }

  @Override
  public int reread() {
    return 1;
  }

  @Override
  public Expectations expect() {
    // no regex parses the entries; the rate is 0.9 so that one stray title-less item among ten does not break the route
    return new Expectations(3, 0.9, 0.9, 0.9, null, Period.ofMonths(12));
  }

  /** The tiles in the site's order, newest first. */
  @Override
  public List<IssueRef> issues(SiteContext ctx) throws IOException {
    Document doc = ctx.page(ctx.base().resolve("/contents-on-line/archive/"));
    Map<String, IssueRef> byKey = new LinkedHashMap<>();
    for (Element tile : doc.select("div.product-list div.product")) {
      Element a = tile.selectFirst("div.title a[href]");
      if (a == null) continue;
      URI href;
      try {
        href = URI.create(a.absUrl("href"));
      } catch (IllegalArgumentException e) {
        continue;
      }
      String key = key(href);
      if (key == null) continue;
      Element sub = tile.selectFirst("div.subtitle");
      String label = sub == null ? null : Markup.text(sub);
      if (label != null && label.isEmpty()) label = null;
      byKey.putIfAbsent(key, new IssueRef(key, onBase(ctx.base(), href), label, Dates.parse(label)));
    }
    return new ArrayList<>(byKey.values());
  }

  /** The product id of an archive link, else the slug (the last path segment) of a latest-issues link. */
  private static @Nullable String key(URI href) {
    Matcher m = PRODUCT.matcher(href.getRawQuery() == null ? "" : href.getRawQuery());
    if (m.find()) return m.group(1);
    String path = href.getRawPath() == null ? "" : href.getRawPath();
    String[] parts = path.split("/");
    for (int i = parts.length - 1; i >= 0; i--) {
      if (!parts[i].isBlank()) return parts[i];
    }
    return null;
  }

  /** The link's path and query on the context's base (the site's own host may differ in a test). */
  private static URI onBase(URI base, URI href) {
    String path = href.getRawPath() == null || href.getRawPath().isEmpty() ? "/" : href.getRawPath();
    return base.resolve(href.getRawQuery() == null ? path : path + "?" + href.getRawQuery());
  }

  @Override
  public IssueEntries entries(SiteContext ctx, IssueRef issue) throws IOException {
    Document doc = ctx.page(issue.url());
    String volume = null;
    String number = null;
    PartialDate date = issue.date();
    Element h6 = doc.selectFirst("div.description h6");
    if (h6 != null) {
      String text = Markup.text(h6);
      Matcher m = VOLUME.matcher(text);
      if (m.find()) volume = m.group(1);
      m = NUMBER.matcher(text);
      if (m.find()) number = m.group(1).replaceAll("[\\u2010-\\u2015\\u2212]", "-");
      m = PUBLISHED.matcher(text);
      PartialDate published = Dates.parse(m.find() ? m.group(1) : text);
      if (published != null) date = published;
    }

    List<Entry> entries = new ArrayList<>();
    List<String> unparsed = new ArrayList<>();
    int index = 0;
    for (Element li : doc.select("div.articles ul.list > li")) {
      index++;
      Element titleEl = li.selectFirst("h3");
      String title = titleEl == null ? "" : Markup.text(titleEl);
      Element pdfLink = li.selectFirst("div.files a[href$=.pdf]");
      String pdf = pdfLink == null ? "" : pdfLink.absUrl("href");
      if (title.isEmpty()) {
        String key = WebUrls.normalise(pdf);
        unparsed.add(key != null ? key : "li#" + index);
        continue;
      }
      Element authorsEl = li.selectFirst("h4");
      Element abs = li.selectFirst("div.full-text p.complete");
      String abstractHtml = abs == null ? "" : Markup.italics(abs);
      entries.add(new Entry(title, authorsEl == null ? List.of() : Fields.authors(Markup.text(authorsEl)), volume,
          number, null, date, abstractHtml.isEmpty() ? null : abstractHtml, null, null,
          pdf.isEmpty() ? null : URI.create(pdf), null));
    }
    return new IssueEntries(entries, unparsed);
  }
}

package org.catalogueoflife.garrulus.indexer.layer.html.sites;

import java.io.IOException;
import java.net.URI;
import java.time.Duration;
import java.time.Period;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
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
import org.catalogueoflife.garrulus.indexer.layer.html.kit.Links;
import org.catalogueoflife.garrulus.indexer.layer.html.kit.Markup;
import org.catalogueoflife.garrulus.indexer.layer.html.kit.PartialDate;
import org.catalogueoflife.garrulus.store.ident.WebUrls;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Component;

/**
 * Koleopterologische Rundschau (kr.coleoptera.at, Rails): {@code /volumes} lists the volumes, a volume page holds one
 * {@code article} per paper with a heading "AUTHORS: Title, pp. 1-19", the PDF and, when the site has it, the
 * abstract. The volume grows through the year, so the listing and the current volume are read as pages (never a 304).
 * Volume 96 is the year 2026.
 */
@Component
public class KrColeopteraAdapter implements SiteAdapter {

  /** The numeric id of a volume link, on any host. */
  private static final Pattern VOLUME_LINK = Pattern.compile("(?:^|/)volumes/(\\d+)/?(?:[?#].*)?$");
  /** The volume number in a tile's text or its cover file name. */
  private static final Pattern VOLUME_NUMBER = Pattern.compile("(?:Volume\\s+|KOR_)(\\d+)");
  private static final Pattern PAGE_VOLUME = Pattern.compile("^Volume\\s+(\\d+)\\b");
  /** Authors, title, pages; the page range may use the minus sign U+2212. */
  private static final Pattern HEADING = Pattern.compile(
      "^(?<authors>[^:]+?):\\s*(?<title>.+?),\\s*pp?\\.\\s*(?<pages>\\d+(?:\\s*[\\u2212\\u2013-]\\s*\\d+)?)\\s*$");
  private static final Pattern FRONT_MATTER = Pattern.compile("(?i)^front\\s+matter\\b.*");
  private static final String PDF = "a[href*=/rails/active_storage/blobs/redirect/]";
  /** Volume 1 was published in 1931. */
  private static final int YEAR_BASE = 1930;

  @Override
  public String id() {
    return "kr-coleoptera";
  }

  @Override
  public URI defaultBase() {
    return URI.create("https://kr.coleoptera.at");
  }

  @Override
  public Duration revisit() {
    return Duration.ofDays(7);
  }

  @Override
  public int reread() {
    return 2; // a paper added late to the issue before the newest is still found
  }

  @Override
  public Expectations expect() {
    return new Expectations(2, 0.9, 0.9, 0.9, null, Period.ofMonths(12));
  }

  @Override
  public List<IssueRef> issues(SiteContext ctx) throws IOException {
    Document doc = ctx.page(ctx.base().resolve("/volumes"));
    Map<Integer, IssueRef> byId = new TreeMap<>(Comparator.reverseOrder());
    for (Element a : doc.select("a[href*=/volumes/]")) {
      Matcher link = VOLUME_LINK.matcher(a.attr("href"));
      if (!link.find()) continue;
      int id = Integer.parseInt(link.group(1));
      Integer volume = volume(a);
      String text = a.text().strip();
      String label = !text.isEmpty() ? text : volume == null ? null : "Volume " + volume;
      PartialDate date = volume == null ? null : new PartialDate(YEAR_BASE + volume, null, null);
      byId.putIfAbsent(id, new IssueRef(Integer.toString(id), ctx.base().resolve("/volumes/" + id), label, date));
    }
    return new ArrayList<>(byId.values());
  }

  /** The tile's volume number: its text "Volume 96", else its cover image "KOR_96_Cover.jpg". */
  private static @Nullable Integer volume(Element tile) {
    Matcher m = VOLUME_NUMBER.matcher(tile.text());
    if (m.find()) return Integer.valueOf(m.group(1));
    Element img = tile.selectFirst("img[src]");
    if (img != null) {
      m = VOLUME_NUMBER.matcher(img.attr("src"));
      if (m.find()) return Integer.valueOf(m.group(1));
    }
    return null;
  }

  @Override
  public IssueEntries entries(SiteContext ctx, IssueRef issue) throws IOException {
    Document doc = ctx.page(issue.url());
    Integer volume = pageVolume(doc);
    if (volume == null && issue.date() != null) volume = issue.date().year() - YEAR_BASE;
    PartialDate date = volume == null ? null : new PartialDate(YEAR_BASE + volume, null, null);

    List<Entry> entries = new ArrayList<>();
    List<String> unparsed = new ArrayList<>();
    int index = 0;
    for (Element article : doc.select("ul > li > article")) {
      index++;
      Element headingEl = article.selectFirst("div.font-bold");
      String heading = headingEl == null ? "" : Markup.text(headingEl);
      URI pdf = Links.absolute(article.selectFirst(PDF), "href");
      if (FRONT_MATTER.matcher(heading).matches()) continue;
      Matcher m = HEADING.matcher(heading);
      if (!m.matches()) {
        unparsed.add(candidateKey(pdf, heading, index));
        continue;
      }
      Element abs = article.selectFirst("div.trix-content");
      String abstractHtml = abs == null ? "" : Markup.italics(abs);
      entries.add(new Entry(m.group("title").strip(), Fields.authors(m.group("authors")),
          volume == null ? null : volume.toString(), null, Fields.pages(m.group("pages")), date,
          abstractHtml.isEmpty() ? null : abstractHtml, null, null, pdf, null));
    }
    return new IssueEntries(entries, unparsed);
  }

  private static @Nullable Integer pageVolume(Document doc) {
    for (Element h : doc.select("h1, h2")) {
      Matcher m = PAGE_VOLUME.matcher(Markup.text(h));
      if (m.find()) return Integer.valueOf(m.group(1));
    }
    return null;
  }

  /** The same key {@link Entry#key()} gives a parsed entry with this PDF, else the heading. */
  private static String candidateKey(@Nullable URI pdf, String heading, int index) {
    String key = WebUrls.normalise(pdf == null ? null : pdf.toString());
    if (key != null) return key;
    return heading.isEmpty() ? "article#" + index : "heading:" + heading;
  }
}

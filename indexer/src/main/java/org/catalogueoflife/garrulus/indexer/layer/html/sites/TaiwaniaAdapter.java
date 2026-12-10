package org.catalogueoflife.garrulus.indexer.layer.html.sites;

import java.io.IOException;
import java.net.URI;
import java.time.Duration;
import java.time.Period;
import java.util.ArrayList;
import java.util.Comparator;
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
import org.catalogueoflife.garrulus.indexer.layer.html.kit.InlineJson;
import org.catalogueoflife.garrulus.indexer.layer.html.kit.Links;
import org.catalogueoflife.garrulus.indexer.layer.html.kit.Markup;
import org.catalogueoflife.garrulus.indexer.layer.html.kit.PartialDate;
import org.catalogueoflife.garrulus.indexer.layer.html.kit.Ris;
import org.catalogueoflife.garrulus.store.ident.IdScheme;
import org.catalogueoflife.garrulus.store.ident.Identifier;
import org.catalogueoflife.garrulus.store.ident.WebUrls;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;

/**
 * Taiwania (taiwania.ntu.edu.tw, a custom IIS site with Airiti DOIs): {@code /allissues} builds its list in JavaScript
 * from an inline literal {@code issues={"2026":[{"year":2026,"vol":71,"issue":"1",...}]}}, and its only static link is
 * the current issue. An issue page lists the articles as a flat run of paragraphs; the adapter takes only the article
 * ids and file names from the download links and reads the structured RIS export of each article (served as text/html
 * but plain RIS). The newest issue grows month by month, so the list is read as a page (never a 304). The two newest
 * issues are read on every visit (their articles overlap by months), and an article the route holds is not asked for
 * its RIS again ({@link SiteContext#known}), so a daily visit asks RIS only of new articles.
 */
@Component
public class TaiwaniaAdapter implements SiteAdapter {

  private static final Pattern ISSUES = Pattern.compile("issues=(\\{.*?\\});", Pattern.DOTALL);
  private static final Pattern ISSUE_LINK = Pattern.compile("/issue/(\\d+)/(\\d+)(?:[/?#].*)?$");
  /** An article's PDF link: file name and id. */
  private static final Pattern DOWNLOAD = Pattern.compile("(/download/(tai\\.[^/]+\\.pdf)/(\\d+)/issue)\\b");
  private static final String DOI_PREFIX = "10.6165/";

  /** An issue before it is a reference: the volume and issue number order it, the year is optional. */
  private record Issue(int volume, String number, @Nullable Integer year) {
    String key() {
      return volume + "/" + number;
    }

    /** The issue number as a number for ordering; a number without digits sorts first. */
    int numeric() {
      Matcher m = Pattern.compile("^\\d+").matcher(number);
      return m.find() ? Integer.parseInt(m.group()) : 0;
    }
  }

  @Override
  public String id() {
    return "taiwania";
  }

  @Override
  public URI defaultBase() {
    return URI.create("https://taiwania.ntu.edu.tw");
  }

  @Override
  public Duration revisit() {
    return Duration.ofDays(1);
  }

  @Override
  public int reread() {
    return 2;
  }

  @Override
  public Expectations expect() {
    return new Expectations(3, 0.9, 1.0, 0.95, Pattern.compile("^10\\.6165/tai\\.\\d{4}\\.\\d+\\.\\d+$"),
        Period.ofMonths(4));
  }

  /** The issues of the inline JSON plus the static links the page shows, newest first by (volume, issue). */
  @Override
  public List<IssueRef> issues(SiteContext ctx) throws IOException {
    Document doc = ctx.page(ctx.base().resolve("/allissues"));
    Map<String, Issue> byKey = new LinkedHashMap<>();
    JsonNode json = InlineJson.find(doc.html(), ISSUES);
    if (json != null && json.isObject()) {
      for (JsonNode year : json) {
        for (JsonNode n : year) {
          int volume = n.path("vol").asInt(-1);
          String number = n.path("issue").asString("").strip();
          if (volume < 0 || number.isEmpty()) continue;
          int y = n.path("year").asInt(0);
          Issue issue = new Issue(volume, number, y > 0 ? y : null);
          byKey.putIfAbsent(issue.key(), issue);
        }
      }
    }
    for (Element a : doc.select("a[href^=/issue/]")) {
      Matcher m = ISSUE_LINK.matcher(a.attr("href"));
      if (!m.find()) continue;
      Issue issue = new Issue(Integer.parseInt(m.group(1)), m.group(2), null);
      byKey.putIfAbsent(issue.key(), issue);
    }
    List<IssueRef> out = new ArrayList<>();
    byKey.values().stream()
        .sorted(Comparator.comparingInt(Issue::volume).thenComparingInt(Issue::numeric).reversed())
        .forEach(i -> {
          URI url = Links.resolve(ctx.base(), "/issue/" + i.volume() + "/" + i.number());
          if (url != null) {
            out.add(new IssueRef(i.key(), url, "Vol. " + i.volume() + " No. " + i.number(),
                i.year() == null ? null : new PartialDate(i.year(), null, null)));
          }
        });
    return out;
  }

  @Override
  public IssueEntries entries(SiteContext ctx, IssueRef issue) throws IOException {
    Document doc = ctx.page(issue.url());
    // article id to its PDF path and file name, in page order; the same article is linked more than once
    Map<String, String[]> articles = new LinkedHashMap<>();
    for (Element a : doc.select("a[href^=/download/tai.]")) {
      Matcher m = DOWNLOAD.matcher(a.attr("href"));
      if (m.find()) articles.putIfAbsent(m.group(3), new String[] {m.group(1), m.group(2)});
    }

    List<Entry> entries = new ArrayList<>();
    List<String> unparsed = new ArrayList<>();
    for (Map.Entry<String, String[]> article : articles.entrySet()) {
      if (ctx.known(doiKey(article.getValue()[1]))) continue; // stored before: its RIS is not asked again
      String id = article.getKey();
      URI articleUrl = Links.resolve(ctx.base(), "/abstract/" + id);
      URI pdfUrl = Links.resolve(ctx.base(), article.getValue()[0]);
      URI risUrl = Links.resolve(ctx.base(), "/citation/ris/" + article.getValue()[1] + "/" + id);
      if (articleUrl == null) continue; // the id is digits: never
      Entry entry = pdfUrl == null || risUrl == null ? null : fromRis(ctx.text(risUrl), articleUrl, pdfUrl);
      if (entry != null) {
        entries.add(entry);
      } else {
        String key = WebUrls.normalise(articleUrl.toString());
        unparsed.add(key != null ? key : articleUrl.toString());
      }
    }
    return new IssueEntries(entries, unparsed);
  }

  /**
   * The key the article's entry gets: its DOI, which is the PDF's file name ({@code tai.2025.70.585.pdf} is
   * {@code 10.6165/tai.2025.70.585}, as the key pattern requires). An article whose RIS gives another DOI is only
   * asked again.
   */
  private static String doiKey(String file) {
    Identifier doi = IdScheme.id(IdScheme.DOI, DOI_PREFIX + file.substring(0, file.length() - ".pdf".length()));
    return doi == null ? file : doi.value();
  }

  /** The entry of a RIS record, or null when it lacks the title, the authors or the DOI. */
  private static @Nullable Entry fromRis(String text, URI articleUrl, URI pdfUrl) {
    List<Map<String, List<String>>> records = Ris.parse(text);
    if (records.isEmpty()) return null;
    Map<String, List<String>> r = records.get(0);
    String title = plain(first(r, "TI"));
    String doi = first(r, "DO");
    List<String> authors = r.getOrDefault("AU", List.of()).stream().map(String::strip).filter(s -> !s.isEmpty()).toList();
    if (title == null || title.isEmpty() || authors.isEmpty() || doi == null || doi.isEmpty()) return null;

    String ab = first(r, "AB");
    String abstractHtml = ab == null ? "" : Markup.italics(Jsoup.parseBodyFragment(ab).body());
    PartialDate date = Dates.parse(first(r, "DA"));
    if (date == null) date = Dates.parse(first(r, "PY"));
    String sp = first(r, "SP");
    String ep = first(r, "EP");
    String pages = Fields.pages(sp == null ? null : ep == null || ep.isEmpty() ? sp : sp + "-" + ep);
    return new Entry(title, authors, first(r, "VL"), first(r, "IS"), pages, date,
        abstractHtml.isEmpty() ? null : abstractHtml, doi, articleUrl, pdfUrl, null);
  }

  private static @Nullable String first(Map<String, List<String>> r, String tag) {
    List<String> values = r.get(tag);
    if (values == null || values.isEmpty()) return null;
    String v = values.get(0).strip();
    return v.isEmpty() ? null : v;
  }

  /** A RIS field's text with its markup (italics) removed. */
  private static @Nullable String plain(@Nullable String s) {
    return s == null ? null : Markup.text(Jsoup.parseBodyFragment(s).body());
  }
}

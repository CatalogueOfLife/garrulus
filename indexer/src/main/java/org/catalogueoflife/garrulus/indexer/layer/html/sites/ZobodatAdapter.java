package org.catalogueoflife.garrulus.indexer.layer.html.sites;

import java.io.IOException;
import java.net.URI;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.catalogueoflife.garrulus.finder.api.FinderJson;
import org.catalogueoflife.garrulus.indexer.http.challenge.AnubisSolver;
import org.catalogueoflife.garrulus.indexer.layer.html.AdapterSwitchedOff;
import org.catalogueoflife.garrulus.indexer.layer.html.Entry;
import org.catalogueoflife.garrulus.indexer.layer.html.Expectations;
import org.catalogueoflife.garrulus.indexer.layer.html.IssueEntries;
import org.catalogueoflife.garrulus.indexer.layer.html.IssueRef;
import org.catalogueoflife.garrulus.indexer.layer.html.SiteAdapter;
import org.catalogueoflife.garrulus.indexer.layer.html.SiteContext;
import org.catalogueoflife.garrulus.indexer.layer.html.kit.PartialDate;
import org.catalogueoflife.garrulus.indexer.zobodat.ZobodatPages;
import org.catalogueoflife.garrulus.indexer.zobodat.ZobodatPages.Article;
import org.catalogueoflife.garrulus.indexer.zobodat.ZobodatPages.SeriesPage;
import org.catalogueoflife.garrulus.indexer.zobodat.ZobodatPages.Volume;
import org.catalogueoflife.garrulus.indexer.zobodat.ZobodatProperties;
import org.catalogueoflife.garrulus.store.ident.IdScheme;
import org.catalogueoflife.garrulus.store.route.SourceRoute;
import org.jspecify.annotations.Nullable;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;

/**
 * One series of ZOBODAT (zobodat.at, {@code docs/archive/specs/2026-12-18-zobodat-route-design.md}, section 5): the
 * route config is {@code {"adapter":"zobodat","series":N}}, made by the weekly {@code ZOBODAT_SERIES} job. The series
 * page ({@code publikation_series.php?id=N}) is the listing and its volumes the issues, newest first, 100 to a page: the
 * next page is read only while the page's last volume is not before {@code garrulus.first-year}. A volume page
 * ({@code publikation_volumes.php?id=V}) holds all its articles, so an article page is never fetched; a volume page that
 * is paginated is followed to its end. Parsing is {@link ZobodatPages}.
 *
 * <p>An entry's key is its ZOBODAT article id ({@link IdScheme#ZOBODAT}, the work's strong identifier), the article page
 * its landing link and the PDF its candidate; ZOBODAT gives no DOI and no abstract. The volume is the label the series
 * page gives it. An article of a year before the first year is skipped; a citation line that cannot be read is
 * {@code unparsed} as {@code article:<id>}.
 *
 * <p>The adapter reads the series page again for its title (the citation lines end with it): a cached page in a visit.
 * It refuses to read while {@code garrulus.zobodat.enabled} is off ({@link AdapterSwitchedOff}, which the layer treats
 * as a deferral, not as breakage). The HTML cron does not visit these routes: the series job queues a {@code LIVE}
 * visit when a volume of a followed journal is new, so the adapter is always due ({@link #revisit}) and has no cadence
 * (no quiet notice). A volume with no article is no failure (an empty volume exists); {@code VERIFY_ROUTE} still
 * wants entries of the newest volume that has some. A page that is an Anubis page is an {@link IOException} (a refusal,
 * not an empty volume). An entry's issue is the number after the underscore of a {@code <vol>_<no>} label ({@code 38_2}
 * is issue 2), so the volume and page rule of {@code WorkUpsert} can tell two issues of a volume apart.
 */
@Component
public class ZobodatAdapter implements SiteAdapter {

  public static final String ID = "zobodat";
  /** A series of 5000 volumes or a volume of 50 pages is a site gone wrong. */
  static final int MAX_PAGES = 50;

  private static final Pattern ID_PARAM = Pattern.compile("[?&]id=(\\d{1,9})(?!\\d)");
  private static final Pattern ARTICLE_ID = Pattern.compile("\\d{1,9}");

  private final ZobodatProperties props;

  public ZobodatAdapter(ZobodatProperties props) {
    this.props = props;
  }

  /** True for a route of this adapter (layer {@code HTML}, config {@code "adapter":"zobodat"}); false for a config that is no JSON. */
  public static boolean isRoute(String layer, String config) {
    if (!"HTML".equals(layer) || config == null) return false;
    try {
      return ID.equals(FinderJson.mapper().readTree(config).path("adapter").asString(""));
    } catch (RuntimeException e) {
      return false;
    }
  }

  public static boolean isRoute(SourceRoute route) {
    return isRoute(route.layer(), route.config());
  }

  @Override
  public String id() {
    return ID;
  }

  @Override
  public URI defaultBase() {
    return URI.create(props.baseUrl().strip());
  }

  /** Always due: a visit is queued by the series job only when a volume is new. */
  @Override
  public Duration revisit() {
    return Duration.ZERO;
  }

  /** The volumes a LIVE visit reads again: the new volume and the one before it (a late article of it is found too). */
  public static final int REREAD = 2;

  /** The new volume and the one before it: a late article of the previous volume is found too. */
  @Override
  public int reread() {
    return REREAD;
  }

  @Override
  public Expectations expect() {
    // no fill checks (an article may have no author or PDF; the id is its link), no cadence (no quiet notice)
    return new Expectations(0, 0, 0, 0.9, ARTICLE_ID, null);
  }

  @Override
  public List<IssueRef> issues(SiteContext ctx) throws IOException {
    requireOn();
    int series = series(ctx);
    URI site = site(ctx);
    URI url = seriesUrl(site, series);
    List<IssueRef> out = new ArrayList<>();
    Set<URI> seen = new HashSet<>();
    for (int n = 0; url != null && n < MAX_PAGES && seen.add(url); n++) {
      SeriesPage page = ZobodatPages.series(page(ctx, url), url);
      for (Volume v : page.volumes()) {
        if (before(v.year(), ctx)) continue;
        out.add(new IssueRef(Integer.toString(v.id()), site.resolve("publikation_volumes.php?id=" + v.id()), v.label(),
            v.year() == null ? null : new PartialDate(v.year(), null, null)));
      }
      Volume last = page.volumes().isEmpty() ? null : page.volumes().getLast();
      if (last != null && before(last.year(), ctx)) break; // newest first: the pages that follow are older
      url = page.next();
    }
    return out;
  }

  @Override
  public IssueEntries entries(SiteContext ctx, IssueRef issue) throws IOException {
    requireOn();
    URI site = site(ctx);
    URI seriesUrl = seriesUrl(site, series(ctx));
    String seriesTitle = ZobodatPages.series(page(ctx, seriesUrl), seriesUrl).title();
    if (seriesTitle.isBlank()) throw new IOException("the ZOBODAT series page of the route has no title");
    String label = issue.label() == null ? "" : issue.label();

    Map<Integer, Article> articles = new LinkedHashMap<>();
    Set<String> unparsed = new LinkedHashSet<>();
    Set<URI> seen = new HashSet<>();
    URI url = issue.url();
    for (int n = 0; url != null && n < MAX_PAGES && seen.add(url); n++) {
      Document doc = page(ctx, url);
      Set<Integer> parsed = new HashSet<>();
      for (Article a : ZobodatPages.articles(doc, seriesTitle, label, site)) {
        parsed.add(a.id());
        articles.putIfAbsent(a.id(), a);
      }
      for (Element link : doc.select("li.result a[href^=publikation_articles.php]")) {
        Matcher m = ID_PARAM.matcher(link.attr("href"));
        if (m.find() && !parsed.contains(Integer.valueOf(m.group(1)))) unparsed.add("article:" + m.group(1));
      }
      url = ZobodatPages.next(doc, url);
    }
    unparsed.removeIf(k -> articles.containsKey(Integer.valueOf(k.substring("article:".length()))));

    Integer volumeYear = issue.date() == null ? null : issue.date().year();
    List<Entry> entries = new ArrayList<>();
    for (Article a : articles.values()) {
      if (before(a.year(), ctx)) continue;
      Integer year = a.year() != null ? a.year() : volumeYear;
      entries.add(new Entry(a.title(), a.authors(), issue.label(), issueOf(issue.label()), a.pages(),
          year == null ? null : new PartialDate(year, null, null), null, null,
          site.resolve("publikation_articles.php?id=" + a.id()), a.pdf(), null,
          List.of(IdScheme.id(IdScheme.ZOBODAT, Integer.toString(a.id())))));
    }
    return new IssueEntries(entries, List.copyOf(unparsed));
  }

  private static final Pattern VOLUME_ISSUE = Pattern.compile("^\\s*\\d+_(\\d+)");

  /**
   * The issue of a {@code <vol>_<no>} label ({@code 38_2} is issue 2), else null: the volume and page rule of {@code
   * WorkUpsert} then tells two issues of one volume apart, as their page numbers often start again at 1.
   */
  static @Nullable String issueOf(@Nullable String label) {
    if (label == null) return null;
    Matcher m = VOLUME_ISSUE.matcher(label);
    return m.find() ? m.group(1).replaceFirst("^0+(?=\\d)", "") : null;
  }

  /**
   * A page of the site. An Anubis page (its challenge, or its deny or error page: a refusal that came back as content) is
   * an I/O failure, never a page without articles: a volume read while the site refuses is not stored as read and empty.
   */
  private static Document page(SiteContext ctx, URI url) throws IOException {
    Document doc = ctx.page(url);
    if (AnubisSolver.isChallengePage(doc.outerHtml())) {
      throw new IOException("ZOBODAT answered an Anubis page instead of " + url);
    }
    return doc;
  }

  private void requireOn() {
    if (!props.enabled()) {
      throw new AdapterSwitchedOff("the ZOBODAT adapter is switched off (garrulus.zobodat.enabled is false)");
    }
  }

  private static boolean before(Integer year, SiteContext ctx) {
    return year != null && year < ctx.firstYear();
  }

  /** The site with a slash at the end, so that a relative reference keeps a path the base may have. */
  private static URI site(SiteContext ctx) {
    String b = ctx.base().toString();
    return b.endsWith("/") ? ctx.base() : URI.create(b + "/");
  }

  private static URI seriesUrl(URI site, int series) {
    return site.resolve("publikation_series.php?id=" + series);
  }

  private static int series(SiteContext ctx) {
    JsonNode n = ctx.config().path("series");
    if (!n.isNumber() || !n.canConvertToInt() || n.asInt(0) <= 0) {
      throw new IllegalArgumentException("the route config needs \"series\", the ZOBODAT series id (a number)");
    }
    return n.asInt(0);
  }
}

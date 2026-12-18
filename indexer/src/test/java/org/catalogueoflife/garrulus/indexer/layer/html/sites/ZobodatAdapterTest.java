package org.catalogueoflife.garrulus.indexer.layer.html.sites;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.net.URI;
import java.time.Duration;
import java.util.List;
import org.catalogueoflife.garrulus.indexer.layer.html.AdapterSwitchedOff;
import org.catalogueoflife.garrulus.indexer.layer.html.Entry;
import org.catalogueoflife.garrulus.indexer.layer.html.FakeSiteContext;
import org.catalogueoflife.garrulus.indexer.layer.html.IssueEntries;
import org.catalogueoflife.garrulus.indexer.layer.html.IssueRef;
import org.catalogueoflife.garrulus.indexer.zobodat.ZobodatProperties;
import org.catalogueoflife.garrulus.store.ident.IdScheme;
import org.catalogueoflife.garrulus.store.ident.Identifier;
import org.junit.jupiter.api.Test;

/** The adapter against the hand-made fixtures of {@code src/test/resources/zobodat}: no request goes to zobodat.at. */
class ZobodatAdapterTest {

  private static final String SITE = "https://zobodat.example.test/";
  private final ZobodatAdapter adapter = new ZobodatAdapter(new ZobodatProperties(true));

  private static FakeSiteContext site(String series, int firstYear) {
    return new FakeSiteContext(SITE, "{\"adapter\":\"zobodat\",\"series\":" + series + "}", firstYear)
        .serve("/publikation_series.php?id=21619", "zobodat/series-seidenspinner.html")
        .serve("/publikation_series.php?id=2853", "zobodat/series-carinthia.html")
        .serve("/publikation_series.php?id=2853&volumes_p=2", "zobodat/series-carinthia-p2.html")
        .serve("/publikation_volumes.php?id=77477", "zobodat/volume-seidenspinner.html")
        .serve("/publikation_volumes.php?id=76828", "zobodat/volume-lbb.html");
  }

  @Test
  void identity() {
    assertThat(adapter.id()).isEqualTo("zobodat");
    assertThat(adapter.defaultBase()).isEqualTo(URI.create("https://www.zobodat.at/"));
    assertThat(new ZobodatAdapter(new ZobodatProperties(true, "http://localhost:9/", "-")).defaultBase())
        .isEqualTo(URI.create("http://localhost:9/"));
    // always due: the weekly series job queues a visit only when a volume is new
    assertThat(adapter.revisit()).isEqualTo(Duration.ZERO);
    assertThat(adapter.reread()).isEqualTo(2);
    var x = adapter.expect();
    assertThat(x.minEntries()).isZero();
    assertThat(x.parseRate()).isEqualTo(0.9);
    assertThat(x.keyPattern().matcher("555025").matches()).isTrue();
    assertThat(x.cadence()).isNull(); // no quiet notice: the series job is the signal
  }

  @Test
  void issuesFromSeriesPage() throws Exception {
    FakeSiteContext ctx = site("21619", 2000);
    List<IssueRef> issues = adapter.issues(ctx);
    assertThat(issues).extracting(IssueRef::key).containsExactly("77477", "73929");
    assertThat(issues).extracting(IssueRef::label).containsExactly("24_5", "13");
    assertThat(issues).extracting(i -> i.date().year()).containsExactly(2026, 2015);
    assertThat(issues.get(0).url()).isEqualTo(URI.create(SITE + "publikation_volumes.php?id=77477"));
    assertThat(ctx.fetched()).containsExactly(URI.create(SITE + "publikation_series.php?id=21619"));
    assertThat(ctx.listed()).isEmpty(); // the series page grows with its volumes: never a 304
  }

  @Test
  void issuesFollowNextPageWhileVolumesAreNotOld() throws Exception {
    FakeSiteContext ctx = site("2853", 2000);
    List<IssueRef> issues = adapter.issues(ctx);
    // the second page holds the volume of 1892: before the first year, so not an issue
    assertThat(issues).extracting(IssueRef::key).containsExactly("76828", "76827");
    assertThat(ctx.fetched()).containsExactly(URI.create(SITE + "publikation_series.php?id=2853"),
        URI.create(SITE + "publikation_series.php?id=2853&volumes_p=2"));
  }

  @Test
  void issuesStopBeforeFirstYear() throws Exception {
    // the last volume of page 1 is of 2025, before 2026: page 2 is not asked for (the fake would throw)
    FakeSiteContext ctx = site("2853", 2026);
    assertThat(adapter.issues(ctx)).extracting(IssueRef::key).containsExactly("76828");
    assertThat(ctx.fetched()).containsExactly(URI.create(SITE + "publikation_series.php?id=2853"));

    // a series whose old volumes are on its first page
    assertThat(adapter.issues(site("21619", 2020))).extracting(IssueRef::key).containsExactly("77477");
  }

  @Test
  void entriesCarryZobodatId() throws Exception {
    FakeSiteContext ctx = site("21619", 2000);
    IssueRef issue = adapter.issues(ctx).getFirst();
    IssueEntries read = adapter.entries(ctx, issue);
    assertThat(read.unparsed()).isEmpty();
    assertThat(read.entries()).hasSize(3);

    Entry a = read.entries().get(0);
    assertThat(a.title()).isEqualTo("Süd-Kalimantan – entomologische und andere Beobachtungen. South Kalimantan – "
        + "entomological and other observations");
    assertThat(a.authors()).containsExactly("Ulrich Paukstadt", "Laela Hayati Paukstadt");
    assertThat(a.volume()).isEqualTo("24_5");
    assertThat(a.issue()).isEqualTo("5"); // the number after the underscore
    assertThat(a.pages()).isEqualTo("43 - 64");
    assertThat(a.date().year()).isEqualTo(2026);
    assertThat(a.doi()).isNull();
    assertThat(a.abstractHtml()).isNull();
    assertThat(a.articleUrl()).isEqualTo(URI.create(SITE + "publikation_articles.php?id=555025"));
    assertThat(a.pdfUrl()).isEqualTo(URI.create(SITE + "pdf/Beitr-Kenntnis-wilden-Seidenspinner_24_2_0043-0064.pdf"));
    assertThat(a.identifiers()).containsExactly(new Identifier(IdScheme.ZOBODAT.code(), "555025"));
    assertThat(a.key()).isEqualTo("555025");
    // the series page (the title the citations end with) is read once more, a cached page in a real visit
    assertThat(ctx.fetched()).contains(URI.create(SITE + "publikation_volumes.php?id=77477"));
  }

  @Test
  void issueOfLabel() {
    assertThat(ZobodatAdapter.issueOf("38_2")).isEqualTo("2");
    assertThat(ZobodatAdapter.issueOf("24_05")).isEqualTo("5");
    assertThat(ZobodatAdapter.issueOf("13")).isNull();
    assertThat(ZobodatAdapter.issueOf("1892")).isNull();
    assertThat(ZobodatAdapter.issueOf("Suppl_3")).isNull();
    assertThat(ZobodatAdapter.issueOf(null)).isNull();
  }

  @Test
  void entriesBeforeFirstYearSkipped() throws Exception {
    FakeSiteContext all = site("21619", 2000);
    assertThat(adapter.entries(all, adapter.issues(all).getFirst()).entries()).hasSize(3);
    // the citations are of 2026
    FakeSiteContext late = site("21619", 2027);
    IssueRef issue = new IssueRef("77477", URI.create(SITE + "publikation_volumes.php?id=77477"), "24_5", null);
    assertThat(adapter.entries(late, issue).entries()).isEmpty();
  }

  @Test
  void unparsableEntriesAreReportedByTheirId() throws Exception {
    // one citation line is readable, two are not (no year, no series and label at the end)
    FakeSiteContext ctx = site("21619", 2000)
        .serve("/publikation_volumes.php?id=77477", "zobodat/volume-unparsable.html");
    IssueRef issue = new IssueRef("77477", URI.create(SITE + "publikation_volumes.php?id=77477"), "24_5", null);
    IssueEntries read = adapter.entries(ctx, issue);
    assertThat(read.entries()).extracting(Entry::key).containsExactly("9501");
    assertThat(read.unparsed()).containsExactly("article:9502", "article:9503");
  }

  @Test
  void volumePagesFollowedToTheEnd() throws Exception {
    FakeSiteContext ctx = site("21619", 2000)
        .serve("/publikation_volumes.php?id=77477", "zobodat/volume-paged-1.html")
        .serve("/publikation_volumes.php?id=77477&articles_p=2", "zobodat/volume-paged-2.html");
    IssueRef issue = adapter.issues(ctx).getFirst();
    IssueEntries read = adapter.entries(ctx, issue);
    assertThat(read.entries()).extracting(Entry::key).containsExactly("9001", "9002", "9003");
    assertThat(read.unparsed()).isEmpty();
  }

  @Test
  void aNextLinkBackToAPageReadIsNotFollowed() throws Exception {
    // page 2 is page 1 again, whose next link leads to page 2: every page once, every article once
    FakeSiteContext ctx = site("21619", 2000)
        .serve("/publikation_volumes.php?id=77477", "zobodat/volume-paged-1.html")
        .serve("/publikation_volumes.php?id=77477&articles_p=2", "zobodat/volume-paged-1.html");
    IssueEntries read = adapter.entries(ctx, adapter.issues(ctx).getFirst());
    assertThat(read.entries()).extracting(Entry::key).containsExactly("9001", "9002");
    assertThat(ctx.fetched().stream().filter(u -> u.toString().contains("volumes.php")).count()).isEqualTo(2);
  }

  /**
   * While the site refuses (its Anubis challenge not answered), a page that comes back as Anubis's page is a failure, never
   * a volume without articles that would be stored as read.
   */
  @Test
  void anAnubisPageIsAFailureNotAnEmptyVolume() {
    IssueRef issue = new IssueRef("77477", URI.create(SITE + "publikation_volumes.php?id=77477"), "24_5", null);
    FakeSiteContext volume = site("21619", 2000)
        .serve("/publikation_volumes.php?id=77477", "anubis/v1.29.0-challenge.html");
    assertThatThrownBy(() -> adapter.entries(volume, issue)).isInstanceOf(java.io.IOException.class)
        .hasMessageContaining("Anubis");
    FakeSiteContext series = site("21619", 2000)
        .serve("/publikation_series.php?id=21619", "anubis/v1.29.0-challenge.html");
    assertThatThrownBy(() -> adapter.issues(series)).isInstanceOf(java.io.IOException.class);
    assertThatThrownBy(() -> adapter.entries(series, issue)).isInstanceOf(java.io.IOException.class);
  }

  @Test
  void switchOffRefuses() {
    ZobodatAdapter off = new ZobodatAdapter(ZobodatProperties.OFF);
    FakeSiteContext ctx = site("21619", 2000);
    IssueRef issue = new IssueRef("77477", URI.create(SITE + "publikation_volumes.php?id=77477"), "24_5", null);
    assertThatThrownBy(() -> off.issues(ctx)).isInstanceOf(IllegalStateException.class)
        .isInstanceOf(AdapterSwitchedOff.class);
    assertThatThrownBy(() -> off.entries(ctx, issue)).isInstanceOf(IllegalStateException.class)
        .isInstanceOf(AdapterSwitchedOff.class);
    assertThat(ctx.fetched()).isEmpty();
  }

  @Test
  void seriesIsRequired() {
    FakeSiteContext none = new FakeSiteContext(SITE, "{\"adapter\":\"zobodat\"}", 2000);
    assertThatThrownBy(() -> adapter.issues(none)).isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("series");
    FakeSiteContext text = new FakeSiteContext(SITE, "{\"series\":\"abc\"}", 2000);
    assertThatThrownBy(() -> adapter.issues(text)).isInstanceOf(IllegalArgumentException.class);
  }

  @Test
  void isZobodatRoute() {
    assertThat(ZobodatAdapter.isRoute("HTML", "{\"adapter\":\"zobodat\",\"series\":5}")).isTrue();
    assertThat(ZobodatAdapter.isRoute("HTML", "{\"adapter\":\"bje\"}")).isFalse();
    assertThat(ZobodatAdapter.isRoute("HTML", "{}")).isFalse();
    assertThat(ZobodatAdapter.isRoute("OAI", "{\"adapter\":\"zobodat\"}")).isFalse();
    assertThat(ZobodatAdapter.isRoute("HTML", "not json")).isFalse();
  }
}

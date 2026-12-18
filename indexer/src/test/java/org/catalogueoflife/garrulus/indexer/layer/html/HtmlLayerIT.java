package org.catalogueoflife.garrulus.indexer.layer.html;

import static com.github.tomakehurst.wiremock.client.WireMock.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.github.tomakehurst.wiremock.junit5.WireMockRuntimeInfo;
import com.github.tomakehurst.wiremock.junit5.WireMockTest;
import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.Period;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.catalogueoflife.garrulus.indexer.AbstractPostgresIT;
import org.catalogueoflife.garrulus.indexer.TestHttpClients;
import org.catalogueoflife.garrulus.indexer.harvest.HarvestOutage;
import org.catalogueoflife.garrulus.indexer.http.CrawlPolicy;
import org.catalogueoflife.garrulus.indexer.http.PoliteHttp;
import org.catalogueoflife.garrulus.indexer.http.TrustedAuthorities;
import org.catalogueoflife.garrulus.indexer.layer.HarvestedWork;
import org.catalogueoflife.garrulus.indexer.layer.LayerHarvestHandler;
import org.catalogueoflife.garrulus.indexer.layer.LayerMode;
import org.catalogueoflife.garrulus.indexer.layer.LayerWriter;
import org.catalogueoflife.garrulus.indexer.layer.html.kit.PartialDate;
import org.catalogueoflife.garrulus.indexer.layer.html.sites.AmmBiolAdapter;
import org.catalogueoflife.garrulus.indexer.layer.html.sites.BishopOpAdapter;
import org.catalogueoflife.garrulus.indexer.layer.html.sites.BjeAdapter;
import org.catalogueoflife.garrulus.indexer.layer.html.sites.KrColeopteraAdapter;
import org.catalogueoflife.garrulus.indexer.layer.html.sites.TaiwaniaAdapter;
import org.catalogueoflife.garrulus.indexer.route.RouteLifecycle;
import org.catalogueoflife.garrulus.indexer.task.ServiceOutageException;
import org.catalogueoflife.garrulus.store.crawl.CrawlHostMapper;
import org.catalogueoflife.garrulus.store.harvest.HarvestRunMapper;
import org.catalogueoflife.garrulus.store.ident.IdScheme;
import org.catalogueoflife.garrulus.store.html.HtmlIssue;
import org.catalogueoflife.garrulus.store.html.HtmlRoute;
import org.catalogueoflife.garrulus.store.html.HtmlStateMapper;
import org.catalogueoflife.garrulus.store.net.PublicHost;
import org.catalogueoflife.garrulus.store.notice.AdminNoticeMapper;
import org.catalogueoflife.garrulus.store.route.SourceRoute;
import org.catalogueoflife.garrulus.store.route.SourceRouteMapper;
import org.catalogueoflife.garrulus.store.source.SourceMapper;
import org.catalogueoflife.garrulus.store.task.Task;
import org.catalogueoflife.garrulus.store.task.TaskPriority;
import org.catalogueoflife.garrulus.store.task.TaskQueue;
import org.catalogueoflife.garrulus.store.work.Layer;
import org.catalogueoflife.garrulus.store.work.Work;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.env.MockEnvironment;

/**
 * The HTML layer's visits against a synthetic two-level site served by WireMock: a listing of issues
 * ({@code /issues.html}) and one page per issue ({@code /issue/<key>.html}) with one {@code div.entry} per article. All
 * titles, authors and abstracts are invented. The adapter that reads it ({@link TestSite}) lives here only: the
 * application itself ships no adapter yet.
 */
@WireMockTest
class HtmlLayerIT extends AbstractPostgresIT {

  private static final String ABSTRACT = "We describe <i>Examplea nowherensis</i> sp. nov., an invented beetle from an "
      + "imaginary valley, and compare it with its made-up relatives using measurements and a table of characters.";
  private static final Instant START = Instant.parse("2026-12-10T08:00:00Z");

  @Autowired LayerWriter writer;
  @Autowired TaskQueue queue;
  @Autowired HarvestRunMapper runs;
  @Autowired SourceRouteMapper routes;
  @Autowired SourceMapper sources;
  @Autowired HarvestOutage outage;
  @Autowired JdbcTemplate jdbc;
  @Autowired RouteLifecycle lifecycle;
  @Autowired CrawlHostMapper crawlHosts;
  @Autowired HtmlStateMapper state;
  @Autowired AdminNoticeMapper notices;
  @Autowired SiteAdapters contextAdapters;
  @Autowired HarvestHtmlHandler contextHandler;

  final MovableClock clock = new MovableClock(START);
  long sourceId;
  long routeId;

  @BeforeEach
  void clean() {
    jdbc.update("DELETE FROM task");
    jdbc.update("DELETE FROM harvest_run");
    jdbc.update("DELETE FROM admin_notice");
    jdbc.update("DELETE FROM work");
    jdbc.update("DELETE FROM html_issue");
    jdbc.update("DELETE FROM html_route");
    jdbc.update("DELETE FROM source_route");
    jdbc.update("DELETE FROM crawl_host");
    jdbc.update("DELETE FROM source");
    sourceId = jdbc.queryForObject("INSERT INTO source (issn_l, title, tier, origin, onboarded_at) "
        + "VALUES ('1175-5326', 'Examplea Taxonomica', 'FOLLOWED', 'MANUAL', now()) RETURNING id", Long.class);
  }

  // ---- the synthetic site and its adapter ----

  /** Reads the synthetic site: {@code a.issue} links on the listing, {@code div.entry} per article on an issue page. */
  static final class TestSite implements SiteAdapter {

    private final int reread;
    private final int minEntries;

    TestSite() {
      this(1, 1);
    }

    TestSite(int reread, int minEntries) {
      this.reread = reread;
      this.minEntries = minEntries;
    }

    @Override
    public String id() {
      return "test-site";
    }

    @Override
    public URI defaultBase() {
      return URI.create("https://example.invalid/");
    }

    @Override
    public Duration revisit() {
      return Duration.ofDays(7);
    }

    @Override
    public int reread() {
      return reread;
    }

    @Override
    public Expectations expect() {
      return new Expectations(minEntries, 0.9, 0, 0.95, null, Period.ofMonths(2));
    }

    @Override
    public List<IssueRef> issues(SiteContext ctx) throws IOException {
      if (ctx.config().path("cumulative").asBoolean(false)) { // one page holds every article: a pseudo-issue
        URI all = ctx.base().resolve("all.html");
        ctx.listing(all);
        return List.of(new IssueRef("all", all, "all", null));
      }
      Document doc = ctx.listing(ctx.base().resolve("issues.html"));
      List<IssueRef> out = new ArrayList<>();
      for (Element a : doc.select("a.issue")) {
        out.add(new IssueRef(a.attr("data-key"), URI.create(a.absUrl("href")), a.text(), date(a.attr("data-date"))));
      }
      return out;
    }

    @Override
    public IssueEntries entries(SiteContext ctx, IssueRef issue) throws IOException {
      Document doc = ctx.page(issue.url());
      List<Entry> entries = new ArrayList<>();
      for (Element e : doc.select("div.entry")) {
        Element title = e.selectFirst(".title");
        Element authors = e.selectFirst(".authors");
        Element doi = e.selectFirst(".doi");
        Element article = e.selectFirst("a.article");
        Element pdf = e.selectFirst("a.pdf");
        Element abs = e.selectFirst(".abstract");
        entries.add(new Entry(title == null ? null : title.html(),
            authors == null ? List.of() : Arrays.stream(authors.text().split(";")).map(String::strip).toList(), "12",
            issue.key(), null, issue.date(), abs == null ? null : abs.html(), doi == null ? null : doi.text(),
            article == null ? null : URI.create(article.absUrl("href")), pdf == null ? null : URI.create(pdf.absUrl("href")),
            null));
      }
      List<String> unparsed = doc.select("div.broken").eachAttr("data-key");
      return new IssueEntries(entries, unparsed);
    }

    private static PartialDate date(String s) {
      if (s == null || s.isBlank()) return null;
      String[] p = s.split("-");
      return new PartialDate(Integer.parseInt(p[0]), p.length > 1 ? Integer.valueOf(p[1]) : null,
          p.length > 2 ? Integer.valueOf(p[2]) : null);
    }
  }

  static final class MovableClock extends Clock {
    private Instant now;

    MovableClock(Instant now) {
      this.now = now;
    }

    void plus(Duration d) {
      now = now.plus(d);
    }

    void set(Instant i) {
      now = i;
    }

    @Override
    public Instant instant() {
      return now;
    }

    @Override
    public ZoneId getZone() {
      return ZoneOffset.UTC;
    }

    @Override
    public Clock withZone(ZoneId zone) {
      return this;
    }
  }

  private static String issue(String key, String date) {
    return "<li><a class=\"issue\" data-key=\"" + key + "\" data-date=\"" + (date == null ? "" : date)
        + "\" href=\"/issue/" + key + ".html\">Vol. 12, No. " + key + "</a></li>";
  }

  private static String listing(String... issues) {
    return "<!DOCTYPE html><html><head><title>Issues</title></head><body><h1>Archive</h1><ul>"
        + String.join("", issues) + "</ul></body></html>";
  }

  private static String entry(String id, String doi, String abs) {
    return "<div class=\"entry\"><h3 class=\"title\">On <i>Examplea</i> species number " + id
        + " from an imaginary valley</h3><p class=\"authors\">Ann Example; Bert Sample</p>"
        + "<a class=\"article\" href=\"/article/" + id + "\">Article</a><a class=\"pdf\" href=\"/pdf/" + id
        + ".pdf\">PDF</a>" + (doi == null ? "" : "<span class=\"doi\">" + doi + "</span>")
        + (abs == null ? "" : "<div class=\"abstract\"><p>" + abs + "</p></div>") + "</div>";
  }

  private static String issuePage(String... entries) {
    return "<!DOCTYPE html><html><head><title>Issue</title></head><body>" + String.join("", entries)
        + "</body></html>";
  }

  /** The page after a redesign: the articles are there, in markup the adapter does not know. */
  private static String redesigned() {
    return "<!DOCTYPE html><html><body><section class=\"paper\"><h2>On a moved beetle</h2></section></body></html>";
  }

  private static void serve(String path, String html) {
    stubFor(get(urlPathEqualTo(path)).willReturn(aResponse().withHeader("Content-Type", "text/html; charset=utf-8")
        .withBody(html)));
  }

  private void route(WireMockRuntimeInfo w, String status, String extra) {
    route(w.getHttpBaseUrl() + "/", status, "test-site", extra);
  }

  private void route(String base, String status, String adapter, String extra) {
    routeId = jdbc.queryForObject("INSERT INTO source_route (source_id, layer, config, status, origin) VALUES "
        + "(?, 'HTML', ?::jsonb, ?, 'ADMIN') RETURNING id", Long.class, sourceId,
        "{\"adapter\":\"" + adapter + "\",\"base\":\"" + base + "\"" + extra + "}", status);
  }

  private PoliteHttp plain() {
    return new PoliteHttp(TestHttpClients.production(), Map.of("localhost", Duration.ZERO), PoliteHttp.userAgent(),
        Clock.systemUTC(), d -> { });
  }

  /** Production's policy: robots.txt and opt-outs obeyed; 127.0.0.1 plays a public journal site. */
  private PoliteHttp crawling() {
    return new PoliteHttp(TestHttpClients.production(), Map.of(), PoliteHttp.userAgent(), Clock.systemUTC(), d -> { },
        PoliteHttp.DEFAULT_MAX_RESPONSE_BYTES, new PublicHost(PublicHost.DNS, Set.of("127.0.0.1")),
        TrustedAuthorities.NONE, new CrawlPolicy(crawlHosts, Clock.systemUTC(), Duration.ZERO, Map.of()));
  }

  private HtmlLayer layer(PoliteHttp http, int budget) {
    return layer(http, budget, new TestSite());
  }

  private HtmlLayer layer(PoliteHttp http, int budget, SiteAdapter adapter) {
    return new HtmlLayer(http, routes, sources, state, notices, new SiteAdapters(List.of(adapter)), clock, budget,
        2000);
  }

  private HarvestHtmlHandler handler(PoliteHttp http, int budget, MockEnvironment env) {
    return handler(layer(http, budget), env);
  }

  private HarvestHtmlHandler handler(HtmlLayer layer, MockEnvironment env) {
    return new HarvestHtmlHandler(writer, queue, runs, routes, sources, outage, clock, env, layer, lifecycle);
  }

  /** A handler for one adapter, with the default budget. */
  private HarvestHtmlHandler handler(SiteAdapter adapter) {
    return handler(layer(plain(), 50, adapter), new MockEnvironment());
  }

  private HarvestHtmlHandler handler() {
    return handler(plain(), 50, new MockEnvironment());
  }

  /** Runs a job to its end; returns the number of pages (tasks) it took. */
  private int run(HarvestHtmlHandler h, LayerMode mode, LocalDate from) throws Exception {
    queue.enqueue(h.type(), LayerHarvestHandler.firstPayload("r" + routeId, routeId, List.of(sourceId), from, null,
        mode), TaskPriority.LIVE, "html-test-" + System.nanoTime());
    int pages = 0;
    for (List<Task> t = queue.claim(Set.of(h.type()), "test", 1); !t.isEmpty();
        t = queue.claim(Set.of(h.type()), "test", 1)) {
      h.handle(t.getFirst());
      queue.complete(t.getFirst().id(), t.getFirst().attempts());
      pages++;
    }
    return pages;
  }

  /** Onboarding and backfill from 2026-11-01. */
  private int run(HarvestHtmlHandler h, LayerMode mode) throws Exception {
    return run(h, mode, LocalDate.of(2026, 11, 1));
  }

  /** A LIVE job whose window (used while the route holds no issue) reaches every dated fixture issue. */
  private int run(HarvestHtmlHandler h) throws Exception {
    return run(h, LayerMode.LIVE, LocalDate.of(2025, 1, 1));
  }

  private int count(String sql, Object... args) {
    return jdbc.queryForObject(sql, Integer.class, args);
  }

  private static int requests(String path) {
    return findAll(getRequestedFor(urlPathEqualTo(path))).size();
  }

  // ---- tests ----

  @Test
  void contextStartsWithTheRealAdapters() {
    // the application's own adapters are found by id, and none of them clashes with the tests' "test-site"
    assertThat(contextAdapters.ids()).contains("kr-coleoptera", "amm-biol", "taiwania", "bishop-op", "bje", "zobodat").doesNotContain("test-site");
    assertThat(contextAdapters.get("kr-coleoptera")).isInstanceOf(KrColeopteraAdapter.class);
    assertThat(contextAdapters.get("amm-biol")).isInstanceOf(AmmBiolAdapter.class);
    assertThat(contextAdapters.get("taiwania")).isInstanceOf(TaiwaniaAdapter.class);
    assertThat(contextAdapters.get("bishop-op")).isInstanceOf(BishopOpAdapter.class);
    assertThat(contextAdapters.get("bje")).isInstanceOf(BjeAdapter.class);
    assertThat(contextAdapters.get("zobodat")).isInstanceOf(org.catalogueoflife.garrulus.indexer.layer.html.sites.ZobodatAdapter.class);
    assertThat(contextHandler.type()).isEqualTo("HARVEST_HTML");
  }

  @Test
  void firstVisitStoresEntriesWithPdfCandidates(WireMockRuntimeInfo w) throws Exception {
    route(w, "ACTIVE", "");
    stubFor(get(urlPathEqualTo("/issues.html")).willReturn(aResponse().withHeader("Content-Type", "text/html")
        .withHeader("ETag", "\"v1\"").withBody(listing(issue("2", "2026-11-15"), issue("1", "2026-06-01")))));
    serve("/issue/2.html", issuePage(entry("21", "10.5555/ex.21", ABSTRACT), entry("22", null, null)));
    serve("/issue/1.html", issuePage(entry("11", "10.5555/ex.11", null), entry("12", null, ABSTRACT)));
    run(handler());

    assertThat(count("SELECT count(*) FROM work WHERE source_id = ?", sourceId)).isEqualTo(4);
    assertThat(count("SELECT count(*) FROM work_sighting WHERE layer = 'HTML'")).isEqualTo(4);
    assertThat(jdbc.queryForList("SELECT value FROM work_identifier WHERE scheme = 'URL' ORDER BY value", String.class))
        .hasSize(4).allMatch(u -> u.contains("/article/"));
    assertThat(jdbc.queryForList("SELECT url FROM work_pdf_link WHERE origin = 'HTML' ORDER BY url", String.class))
        .hasSize(4).allMatch(u -> u.endsWith(".pdf"));
    assertThat(jdbc.queryForObject("SELECT title FROM work WHERE doi = '10.5555/ex.21'", String.class))
        .isEqualTo("On Examplea species number 21 from an imaginary valley");
    assertThat(jdbc.queryForObject("SELECT abstract_jats_source FROM work WHERE doi = '10.5555/ex.21'", String.class))
        .isEqualTo("HTML");
    assertThat(jdbc.queryForObject("SELECT abstract_jats FROM work WHERE doi = '10.5555/ex.21'", String.class))
        .contains("<jats:italic>Examplea nowherensis</jats:italic>");

    List<HtmlIssue> issues = state.issues(routeId);
    assertThat(issues).extracting(HtmlIssue::issueKey).containsExactly("1", "2");
    assertThat(issues).allSatisfy(i -> {
      assertThat(i.entries()).hasSize(2);
      assertThat(i.lastRead()).isEqualTo(START);
    });
    HtmlRoute r = state.route(routeId);
    assertThat(r.listingCount()).isEqualTo(2);
    assertThat(r.lastVisit()).isEqualTo(START);
    assertThat(r.lastNewIssue()).isEqualTo(START);
    assertThat(r.failedVisits()).isZero();
    assertThat(routes.get(routeId).lastError()).isNull();
    assertThat(routes.get(routeId).lastOk()).isNotNull();
    assertThat(routes.httpState(routeId).etag()).isEqualTo("\"v1\"");
    assertThat(runs.recent(1).getFirst().state()).isEqualTo("DONE");
    assertThat(runs.recent(1).getFirst().calls()).isEqualTo(3);
  }

  @Test
  void secondVisitWritesNothingUnchanged(WireMockRuntimeInfo w) throws Exception {
    route(w, "ACTIVE", "");
    serve("/issues.html", listing(issue("2", "2026-11-15"), issue("1", "2026-06-01")));
    serve("/issue/2.html", issuePage(entry("21", "10.5555/ex.21", ABSTRACT)));
    serve("/issue/1.html", issuePage(entry("11", "10.5555/ex.11", ABSTRACT)));
    HarvestHtmlHandler h = handler();
    run(h);
    java.sql.Timestamp modified = jdbc.queryForObject("SELECT max(modified) FROM work", java.sql.Timestamp.class);

    clock.plus(Duration.ofDays(8));
    run(h);

    assertThat(requests("/issue/2.html")).isEqualTo(2); // the newest is read again (reread 1)
    assertThat(requests("/issue/1.html")).isEqualTo(1);
    assertThat(runs.recent(1).getFirst().worksSeen()).isZero();
    assertThat(jdbc.queryForObject("SELECT max(modified) FROM work", java.sql.Timestamp.class)).isEqualTo(modified);
    assertThat(count("SELECT count(*) FROM work")).isEqualTo(2);
    assertThat(state.route(routeId).lastNewIssue()).isEqualTo(START); // no new issue came
    assertThat(state.route(routeId).lastVisit()).isEqualTo(START.plus(Duration.ofDays(8)));
  }

  @Test
  void duplicateKeysStoredOnceAndChangedEntryRewritten(WireMockRuntimeInfo w) throws Exception {
    route(w, "ACTIVE", "");
    serve("/issues.html", listing(issue("1", "2026-11-15")));
    // the same article twice (a list repeated in a sidebar), and one without abstract yet
    serve("/issue/1.html", issuePage(entry("11", "10.5555/ex.11", ABSTRACT), entry("12", "10.5555/ex.12", null),
        entry("11", "10.5555/ex.11", ABSTRACT)));
    HarvestHtmlHandler h = handler();
    run(h);
    assertThat(count("SELECT count(*) FROM work")).isEqualTo(2);
    assertThat(runs.recent(1).getFirst().worksSeen()).isEqualTo(2);
    assertThat(state.issue(routeId, "1").entries()).hasSize(2);

    // the site adds the abstract later
    serve("/issue/1.html", issuePage(entry("11", "10.5555/ex.11", ABSTRACT), entry("12", "10.5555/ex.12", ABSTRACT),
        entry("11", "10.5555/ex.11", ABSTRACT)));
    clock.plus(Duration.ofDays(8));
    run(h);

    assertThat(runs.recent(1).getFirst().worksSeen()).isEqualTo(1); // only the changed one
    assertThat(count("SELECT count(*) FROM work")).isEqualTo(2);
    assertThat(jdbc.queryForObject("SELECT abstract_jats FROM work WHERE doi = '10.5555/ex.12'", String.class))
        .contains("imaginary valley");
  }

  @Test
  void notModifiedListingReadsNothing(WireMockRuntimeInfo w) throws Exception {
    route(w, "ACTIVE", "");
    stubFor(get(urlPathEqualTo("/issues.html")).atPriority(5).willReturn(aResponse()
        .withHeader("Content-Type", "text/html").withHeader("ETag", "\"v1\"")
        .withHeader("Last-Modified", "Tue, 08 Dec 2026 10:00:00 GMT").withBody(listing(issue("1", "2026-11-15")))));
    stubFor(get(urlPathEqualTo("/issues.html")).atPriority(1).withHeader("If-None-Match", equalTo("\"v1\""))
        .willReturn(aResponse().withStatus(304)));
    serve("/issue/1.html", issuePage(entry("11", "10.5555/ex.11", ABSTRACT)));
    HarvestHtmlHandler h = handler();
    run(h);
    // as if the visit before had failed once
    jdbc.update("UPDATE html_route SET failed_visits = 1 WHERE route_id = ?", routeId);
    routes.setError(routeId, "1: 0 entries (expected at least 1)");

    clock.plus(Duration.ofDays(8));
    run(h);

    verify(1, getRequestedFor(urlPathEqualTo("/issues.html")).withHeader("If-None-Match", equalTo("\"v1\""))
        .withHeader("If-Modified-Since", equalTo("Tue, 08 Dec 2026 10:00:00 GMT")));
    assertThat(requests("/issue/1.html")).isEqualTo(1); // no issue read on the 304
    HtmlRoute r = state.route(routeId);
    assertThat(r.failedVisits()).isEqualTo(1);
    assertThat(r.lastVisit()).isEqualTo(START.plus(Duration.ofDays(8)));
    assertThat(routes.get(routeId).lastError()).isNull(); // marked ok
    assertThat(routes.get(routeId).status()).isEqualTo("ACTIVE");
    assertThat(runs.recent(1).getFirst().state()).isEqualTo("DONE");
    assertThat(routes.httpState(routeId).etag()).isEqualTo("\"v1\"");
  }

  @Test
  void redesignBreaksRouteOnSecondVisit(WireMockRuntimeInfo w) throws Exception {
    route(w, "ACTIVE", "");
    serve("/issues.html", listing(issue("1", "2026-11-15")));
    serve("/issue/1.html", issuePage(entry("11", "10.5555/ex.11", ABSTRACT)));
    HarvestHtmlHandler h = handler(new TestSite(2, 1));
    run(h);

    // a new issue in the new design; the issue before it is read again and is redesigned too. The newest one may still
    // be growing, so its 0 entries are no failure; the issue before it is held to the minimum
    serve("/issues.html", listing(issue("2", "2026-12-01"), issue("1", "2026-11-15")));
    serve("/issue/2.html", redesigned());
    serve("/issue/1.html", redesigned());
    clock.plus(Duration.ofDays(8));
    run(h);
    assertThat(state.issue(routeId, "1").entries()).containsOnlyKeys("10.5555/ex.11"); // nothing of it stored
    assertThat(state.route(routeId).failedVisits()).isEqualTo(1);
    assertThat(routes.get(routeId).lastError()).contains("0 entries");
    assertThat(routes.get(routeId).status()).isEqualTo("ACTIVE");
    assertThat(routes.httpState(routeId).etag()).isNull();
    assertThat(count("SELECT count(*) FROM admin_notice")).isZero();

    // the site is fine again: the count resets
    serve("/issue/2.html", issuePage(entry("21", "10.5555/ex.21", ABSTRACT)));
    serve("/issue/1.html", issuePage(entry("11", "10.5555/ex.11", ABSTRACT)));
    clock.plus(Duration.ofDays(8));
    run(h);
    assertThat(state.route(routeId).failedVisits()).isZero();
    assertThat(routes.get(routeId).lastError()).isNull();
    assertThat(state.issue(routeId, "2").entries()).containsOnlyKeys("10.5555/ex.21");

    // two failed visits in a row: BROKEN, one notice
    serve("/issues.html", listing(issue("3", "2026-12-20"), issue("2", "2026-12-01"), issue("1", "2026-11-15")));
    serve("/issue/3.html", redesigned());
    serve("/issue/2.html", redesigned());
    clock.plus(Duration.ofDays(8));
    run(h);
    assertThat(routes.get(routeId).status()).isEqualTo("ACTIVE");
    clock.plus(Duration.ofDays(8));
    run(h);

    SourceRoute r = routes.get(routeId);
    assertThat(r.status()).isEqualTo("BROKEN");
    assertThat(r.lastError()).contains("0 entries");
    assertThat(state.route(routeId).failedVisits()).isEqualTo(2);
    List<Map<String, Object>> rows = jdbc.queryForList("SELECT kind, dedup_key, subject, body FROM admin_notice");
    assertThat(rows).hasSize(1);
    assertThat(rows.getFirst().get("kind")).isEqualTo("HTML_ADAPTER_BROKEN");
    assertThat(rows.getFirst().get("dedup_key")).isEqualTo("html-broken:" + routeId + ":"
        + LocalDate.ofInstant(clock.instant(), ZoneOffset.UTC));
    assertThat(rows.getFirst().get("subject"))
        .isEqualTo("Garrulus: HTML adapter test-site of \"Examplea Taxonomica\" is broken");
    assertThat((String) rows.getFirst().get("body")).contains("route " + routeId).contains("0 entries")
        .contains("check the site, adjust the adapter, then verify the route again");
  }

  @Test
  void liveAfterOnboardingReadsOnlyNewerIssues(WireMockRuntimeInfo w) throws Exception {
    jdbc.update("UPDATE source SET openalex_id = 'S4242' WHERE id = ?", sourceId); // no route backfill
    route(w, "VERIFIED", "");
    serve("/issues.html", listing(issue("b", "2026-11-10"), issue("a", "2026-10-01")));
    for (String k : List.of("c", "b", "a")) serve("/issue/" + k + ".html", issuePage(entry(k, "10.5555/ex." + k, null)));
    HarvestHtmlHandler h = handler();
    run(h, LayerMode.ONBOARDING); // from 2026-11-01: reads b only
    assertThat(requests("/issue/a.html")).isZero();
    Instant onboarded = state.route(routeId).lastNewIssue();
    assertThat(onboarded).isEqualTo(START);

    clock.plus(Duration.ofDays(8));
    run(h); // nothing new above b: a (older, never held) is history, not new
    assertThat(requests("/issue/a.html")).isZero();
    assertThat(requests("/issue/b.html")).isEqualTo(2); // the newest, read again
    assertThat(state.route(routeId).lastNewIssue()).isEqualTo(onboarded);

    serve("/issues.html", listing(issue("c", "2026-12-15"), issue("b", "2026-11-10"), issue("a", "2026-10-01")));
    clock.plus(Duration.ofDays(8));
    run(h);
    assertThat(requests("/issue/c.html")).isEqualTo(1);
    assertThat(requests("/issue/a.html")).isZero();
    assertThat(state.route(routeId).lastNewIssue()).isEqualTo(clock.instant());
  }

  @Test
  void liveWithNoStateReadsWindowOnly(WireMockRuntimeInfo w) throws Exception {
    route(w, "ACTIVE", ""); // made ACTIVE without an onboarding pass
    serve("/issues.html", listing(issue("current", null), issue("b", "2026-11-10"), issue("a", "2026-10-01"),
        issue("old", "2001")));
    for (String k : List.of("current", "b", "a", "old")) {
      serve("/issue/" + k + ".html", issuePage(entry(k, "10.5555/ex." + k, null)));
    }
    run(handler(), LayerMode.LIVE, LocalDate.of(2026, 11, 1));

    assertThat(requests("/issue/current.html")).isEqualTo(1);
    assertThat(requests("/issue/b.html")).isEqualTo(1);
    assertThat(requests("/issue/a.html")).isZero();
    assertThat(requests("/issue/old.html")).isZero();
    assertThat(state.issues(routeId)).extracting(HtmlIssue::issueKey).containsExactlyInAnyOrder("current", "b");
  }

  @Test
  void dueOnTheDayEvenIfLastVisitWasLaterInTheDay() {
    Duration day = Duration.ofDays(1);
    Instant now = Instant.parse("2026-12-10T07:00:00Z");
    assertThat(HtmlLayer.due(Instant.parse("2026-12-09T07:20:00Z"), day, now)).isTrue();
    assertThat(HtmlLayer.due(Instant.parse("2026-12-10T06:00:00Z"), day, now)).isFalse(); // same day
    assertThat(HtmlLayer.due(Instant.parse("2026-12-03T07:20:00Z"), Duration.ofDays(7), now)).isTrue();
    assertThat(HtmlLayer.due(Instant.parse("2026-12-04T00:00:00Z"), Duration.ofDays(7), now)).isFalse();
    assertThat(HtmlLayer.due(null, day, now)).isTrue();
  }

  @Test
  void liveVisitNotDueFetchesNothing(WireMockRuntimeInfo w) throws Exception {
    route(w, "ACTIVE", "");
    serve("/issues.html", listing(issue("1", "2026-11-15")));
    serve("/issue/1.html", redesigned());
    HarvestHtmlHandler h = handler();
    run(h); // a failed visit
    String error = routes.get(routeId).lastError();
    assertThat(error).contains("0 entries");

    clock.plus(Duration.ofDays(6)); // revisit is 7 days
    run(h);

    assertThat(requests("/issues.html")).isEqualTo(1);
    assertThat(runs.recent(1).getFirst().state()).isEqualTo("DONE");
    assertThat(runs.recent(1).getFirst().calls()).isZero();
    assertThat(state.route(routeId).lastVisit()).isEqualTo(START);
    assertThat(state.route(routeId).failedVisits()).isEqualTo(1);
    assertThat(routes.get(routeId).lastError()).isEqualTo(error); // what the last visit found stays
  }

  @Test
  void pageBudgetContinuesAtNextIssue(WireMockRuntimeInfo w) throws Exception {
    route(w, "ACTIVE", "");
    serve("/issues.html", listing(issue("5", "2026-11-15"), issue("4", "2026-09-15"), issue("3", "2026-06-15"),
        issue("2", "2026-03-15"), issue("1", "2025-12-15")));
    for (int i = 1; i <= 5; i++) serve("/issue/" + i + ".html", issuePage(entry(i + "1", "10.5555/ex." + i, null)));
    int pages = run(handler(plain(), 3, new MockEnvironment()));

    assertThat(pages).isEqualTo(2);
    for (int i = 1; i <= 5; i++) assertThat(requests("/issue/" + i + ".html")).as("issue " + i).isEqualTo(1);
    assertThat(requests("/issues.html")).isEqualTo(2); // read again by the continuation
    assertThat(state.issues(routeId)).hasSize(5);
    assertThat(count("SELECT count(*) FROM work")).isEqualTo(5);
    assertThat(state.route(routeId).lastNewIssue()).isEqualTo(START);
    assertThat(runs.recent(1).getFirst().state()).isEqualTo("DONE");
  }

  @Test
  void backfillReadsOldIssuesFromFirstYear(WireMockRuntimeInfo w) throws Exception {
    route(w, "ACTIVE", "");
    serve("/issues.html", listing(issue("2026", "2026-11-15"), issue("special", null), issue("2001", "2001"),
        issue("1998", "1998-05")));
    for (String k : List.of("2026", "special", "2001", "1998")) {
      serve("/issue/" + k + ".html", issuePage(entry(k, "10.5555/ex." + k, null)));
    }
    state.upsertIssue(new HtmlIssue(routeId, "2026", "Vol. 12, No. 2026", "x", START, START,
        Map.of("10.5555/ex.2026", "h"), List.of()));
    run(handler(), LayerMode.BACKFILL);

    assertThat(requests("/issue/2026.html")).isZero(); // known
    assertThat(requests("/issue/special.html")).isEqualTo(1); // undated
    assertThat(requests("/issue/2001.html")).isEqualTo(1);
    assertThat(requests("/issue/1998.html")).isZero(); // before garrulus.first-year
    assertThat(state.issues(routeId)).extracting(HtmlIssue::issueKey).containsExactlyInAnyOrder("2026", "special",
        "2001");
    assertThat(state.route(routeId)).isNull(); // a backfill is no visit of the live site
    assertThat(routes.get(routeId).backfilledAt()).isNotNull();
  }

  @Test
  void onboardingReadsWindowAndNewest(WireMockRuntimeInfo w) throws Exception {
    route(w, "VERIFIED", "");
    serve("/issues.html", listing(issue("current", null), issue("b", "2026-11-10"), issue("m", "2026-11"),
        issue("a", "2026-10-01"), issue("y", "2025")));
    for (String k : List.of("current", "b", "m", "a", "y")) {
      serve("/issue/" + k + ".html", issuePage(entry(k, "10.5555/ex." + k, null)));
    }
    // a journal OpenAlex has: its onboarding pass queues no route backfill, which would read the older issues
    jdbc.update("UPDATE source SET openalex_id = 'S4242' WHERE id = ?", sourceId);
    run(handler(), LayerMode.ONBOARDING); // from 2026-11-01

    assertThat(requests("/issue/current.html")).isEqualTo(1); // the newest, undated
    assertThat(requests("/issue/b.html")).isEqualTo(1);
    assertThat(requests("/issue/m.html")).isEqualTo(1); // November 2026 reaches into the window
    assertThat(requests("/issue/a.html")).isZero();
    assertThat(requests("/issue/y.html")).isZero();
    assertThat(routes.get(routeId).status()).isEqualTo("ACTIVE");
    assertThat(state.route(routeId).lastVisit()).isEqualTo(START);
  }

  @Test
  void quietSiteWritesOneNoticeAMonth(WireMockRuntimeInfo w) throws Exception {
    route(w, "ACTIVE", "");
    serve("/issues.html", listing(issue("1", "2026-01-01")));
    serve("/issue/1.html", issuePage(entry("11", "10.5555/ex.11", null)));
    HarvestHtmlHandler h = handler();
    clock.set(Instant.parse("2026-01-01T07:00:00Z"));
    run(h);
    assertThat(count("SELECT count(*) FROM admin_notice")).isZero();

    clock.set(Instant.parse("2026-03-20T07:00:00Z")); // 78 days: within 1.5 x 2 months
    run(h);
    assertThat(count("SELECT count(*) FROM admin_notice")).isZero();

    clock.set(Instant.parse("2026-04-11T07:00:00Z")); // 100 days
    run(h);
    clock.set(Instant.parse("2026-04-20T07:00:00Z"));
    run(h);
    assertThat(jdbc.queryForList("SELECT dedup_key FROM admin_notice WHERE kind = 'HTML_ADAPTER_QUIET'", String.class))
        .containsExactly("html-quiet:" + routeId + ":2026-04");

    clock.set(Instant.parse("2026-05-02T07:00:00Z"));
    run(h);
    assertThat(jdbc.queryForList("SELECT dedup_key FROM admin_notice ORDER BY dedup_key", String.class))
        .containsExactly("html-quiet:" + routeId + ":2026-04", "html-quiet:" + routeId + ":2026-05");
    assertThat(routes.get(routeId).status()).isEqualTo("ACTIVE"); // a notice only
  }

  @Test
  void robotsDisallowMarksRouteBroken(WireMockRuntimeInfo w) throws Exception {
    route("http://127.0.0.1:" + w.getHttpPort() + "/", "ACTIVE", "test-site", "");
    serve("/issues.html", listing(issue("1", "2026-11-15")));
    serve("/issue/1.html", issuePage(entry("11", "10.5555/ex.11", null)));
    stubFor(get("/robots.txt").willReturn(ok("User-agent: *\nDisallow: /issue/\n").withHeader("Content-Type",
        "text/plain")));
    run(handler(crawling(), 50, new MockEnvironment()));

    SourceRoute r = routes.get(routeId);
    assertThat(r.status()).isEqualTo("BROKEN");
    assertThat(r.lastError()).contains("robots.txt");
    assertThat(requests("/issue/1.html")).isZero();
    assertThat(count("SELECT count(*) FROM work")).isZero();
  }

  /** An adapter whose site switch is off: it refuses to read, as ZOBODAT's does while {@code garrulus.zobodat.enabled} is false. */
  private static SiteAdapter switchedOff(boolean atEntries) {
    return new SiteAdapter() {
      final TestSite site = new TestSite();

      @Override public String id() { return "test-site"; }
      @Override public URI defaultBase() { return site.defaultBase(); }
      @Override public Duration revisit() { return Duration.ZERO; }
      @Override public int reread() { return 1; }
      @Override public Expectations expect() { return site.expect(); }

      @Override
      public List<IssueRef> issues(SiteContext ctx) throws IOException {
        if (!atEntries) throw new AdapterSwitchedOff("the test site is switched off");
        return site.issues(ctx);
      }

      @Override
      public IssueEntries entries(SiteContext ctx, IssueRef issue) {
        throw new AdapterSwitchedOff("the test site is switched off");
      }
    };
  }

  @Test
  void aSwitchedOffAdapterDefersTheJobAndBreaksNothing(WireMockRuntimeInfo w) throws Exception {
    route(w, "ACTIVE", "");
    serve("/issues.html", listing(issue("2", "2026-11-15")));
    serve("/issue/2.html", issuePage(entry("21", "10.5555/ex.21", ABSTRACT)));
    for (boolean atEntries : new boolean[] {false, true}) {
      HarvestHtmlHandler h = handler(switchedOff(atEntries));
      for (LayerMode mode : new LayerMode[] {LayerMode.LIVE, LayerMode.ONBOARDING, LayerMode.BACKFILL}) {
        queue.enqueue(h.type(), LayerHarvestHandler.firstPayload("r" + routeId, routeId, List.of(sourceId),
            LocalDate.of(2026, 11, 1), null, mode), TaskPriority.LIVE, "html-off-" + atEntries + mode);
        Task t = queue.claim(Set.of(h.type()), "test", 1).getFirst();
        // an outage: the dispatcher defers it without using an attempt; the route is not touched
        assertThatThrownBy(() -> h.handle(t)).isInstanceOf(ServiceOutageException.class)
            .hasMessageContaining("test-site");
        queue.complete(t.id(), t.attempts());
        SourceRoute r = routes.get(routeId);
        assertThat(r.status()).isEqualTo("ACTIVE");
        assertThat(r.lastError()).isNull();
        assertThat(r.backfilledAt()).isNull();
        assertThat(r.onboardedAt()).isNull();
        assertThat(state.route(routeId)).isNull(); // no visit, no failed visit, nothing toward BROKEN
      }
    }
    assertThat(count("SELECT count(*) FROM admin_notice")).isZero();
    assertThat(count("SELECT count(*) FROM work")).isZero();
    assertThat(runs.recent(10)).allSatisfy(run -> assertThat(run.state()).isEqualTo("DEFERRED"));
  }

  @Test
  void unknownAdapterFails(WireMockRuntimeInfo w) throws Exception {
    route(w.getHttpBaseUrl() + "/", "ACTIVE", "nope", "");
    MockEnvironment env = new MockEnvironment().withProperty("garrulus.indexer.max-attempts", "2");
    HarvestHtmlHandler h = handler(plain(), 50, env);
    queue.enqueue(h.type(), LayerHarvestHandler.firstPayload("r" + routeId, routeId, List.of(sourceId),
        LocalDate.of(2026, 11, 1), null, LayerMode.LIVE), TaskPriority.LIVE, "html-test-unknown");
    Task t = queue.claim(Set.of(h.type()), "test", 1).getFirst();

    assertThatThrownBy(() -> h.handle(t)).isInstanceOf(IllegalStateException.class)
        .hasMessage("unknown adapter: nope");
    assertThat(routes.get(routeId).status()).isEqualTo("ACTIVE");
    assertThat(routes.get(routeId).lastError()).contains("unknown adapter: nope");
    assertThat(runs.recent(1).getFirst().state()).isEqualTo("FAILED");

    // the last attempt makes the route BROKEN
    Task last = new Task(t.id(), t.type(), t.payload(), t.priority(), t.state(), 2, t.runAfter(), t.lockedBy(),
        t.lockedAt(), t.lastError(), t.dedupKey(), t.created());
    assertThatThrownBy(() -> h.handle(last)).isInstanceOf(IllegalStateException.class);
    assertThat(routes.get(routeId).status()).isEqualTo("BROKEN");
    assertThat(findAll(anyRequestedFor(anyUrl()))).isEmpty();
  }

  @Test
  void cumulativePageIsFetchedOnce(WireMockRuntimeInfo w) throws Exception {
    route(w, "ACTIVE", ",\"cumulative\":true");
    serve("/all.html", issuePage(entry("11", "10.5555/ex.11", null), entry("12", "10.5555/ex.12", null)));
    run(handler());

    assertThat(requests("/all.html")).isEqualTo(1); // the listing's document serves the pseudo-issue
    assertThat(count("SELECT count(*) FROM work")).isEqualTo(2);
    assertThat(runs.recent(1).getFirst().calls()).isEqualTo(1);
  }

  @Test
  void verifyIsDry(WireMockRuntimeInfo w) throws Exception {
    route(w, "PENDING", "");
    stubFor(get(urlPathEqualTo("/issues.html")).willReturn(aResponse().withHeader("Content-Type", "text/html")
        .withHeader("ETag", "\"v1\"").withBody(listing(issue("2", "2026-11-15"), issue("1", "2026-06-01")))));
    serve("/issue/2.html", issuePage(entry("21", "10.5555/ex.21", ABSTRACT)));
    serve("/issue/1.html", issuePage(entry("11", "10.5555/ex.11", ABSTRACT)));
    HtmlLayer layer = layer(plain(), 50);

    assertThat(layer.verify(routes.get(routeId))).isNull();
    assertThat(requests("/issue/2.html")).isEqualTo(1); // the newest issue only
    assertThat(requests("/issue/1.html")).isZero();
    assertThat(state.route(routeId)).isNull();
    assertThat(state.issues(routeId)).isEmpty();
    assertThat(count("SELECT count(*) FROM work")).isZero();
    assertThat(routes.httpState(routeId).etag()).isNull();
    assertThat(routes.get(routeId).status()).isEqualTo("PENDING");

    // the newest issue may still be growing: below the minimum, the issue before it is checked instead
    serve("/issue/2.html", redesigned());
    assertThat(layer.verify(routes.get(routeId))).isNull();
    assertThat(requests("/issue/1.html")).isEqualTo(1);
    serve("/issue/1.html", redesigned());
    assertThat(layer.verify(routes.get(routeId))).isEqualTo("issue 1: 0 entries (expected at least 1)");

    route(w.getHttpBaseUrl() + "/", "PENDING", "nope", ",\"x\":1");
    assertThat(layer.verify(routes.get(routeId))).isEqualTo("unknown adapter: nope");
  }

  @Test
  void bjeEntryJoinsItsBlrWork(WireMockRuntimeInfo w) throws Exception {
    // BLR delivered the article first, five months late as the research found, with its DOI and CC0; the BJE site's
    // entry has no DOI, the same title (italics aside), year and first author, so it is the same work
    Work blr = new Work(null, null, "10.5555/bje.165.1", sourceId,
        "Revision of the genus Exemplaria in the imaginary valley (Coleoptera: Carabidae)",
        LocalDate.of(2026, 5, 20), (short) 2026, "165", null, null, "[{\"name\":\"Aline Exemple\"}]", "article", null,
        null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null,
        null, null);
    writer.store(new HarvestedWork(blr, Layer.BLR, List.of(IdScheme.id(IdScheme.DOI, "10.5555/bje.165.1"),
        IdScheme.id(IdScheme.BLR, "99165001"))), LayerMode.LIVE, TaskPriority.LIVE);
    assertThat(count("SELECT count(*) FROM work")).isEqualTo(1);

    route(w.getHttpBaseUrl() + "/", "ACTIVE", "bje", "");
    serve("/", new String(getClass().getClassLoader().getResourceAsStream("html/bje/menu.html").readAllBytes(),
        StandardCharsets.UTF_8));
    String year = new String(getClass().getClassLoader().getResourceAsStream("html/bje/year-2026.html").readAllBytes(),
        StandardCharsets.UTF_8);
    serve("/cm/belgian-journal-entomology-2026", year);
    serve("/cm/belgian-journal-entomology-2025", new String(getClass().getClassLoader()
        .getResourceAsStream("html/bje/year-2025.html").readAllBytes(), StandardCharsets.UTF_8));
    // the two newest year pages are read (2024 is history); the 2025 page has one article
    run(handler(new BjeAdapter()), LayerMode.LIVE, LocalDate.of(2026, 1, 1));

    // the entry of vol. 165 joined the BLR work; the other three articles are new
    assertThat(requests("/cm/belgian-journal-entomology-2024")).isZero();
    assertThat(routes.get(routeId).lastError()).isNull();
    assertThat(count("SELECT count(*) FROM work")).isEqualTo(4);
    assertThat(count("SELECT count(*) FROM work WHERE doi = '10.5555/bje.165.1'")).isEqualTo(1);
    assertThat(jdbc.queryForList("SELECT s.layer FROM work_sighting s JOIN work w ON w.id = s.work_id "
        + "WHERE w.doi = '10.5555/bje.165.1' ORDER BY s.layer", String.class)).containsExactly("BLR", "HTML");
    assertThat(jdbc.queryForList("SELECT l.url FROM work_pdf_link l JOIN work w ON w.id = l.work_id "
        + "WHERE w.doi = '10.5555/bje.165.1' AND l.origin = 'HTML'", String.class))
        .hasSize(1).allMatch(u -> u.endsWith("/BJE%202026/BJE_165_Exemple.pdf"));
    assertThat(jdbc.queryForList("SELECT i.scheme FROM work_identifier i JOIN work w ON w.id = i.work_id "
        + "WHERE w.doi = '10.5555/bje.165.1' ORDER BY i.scheme", String.class)).containsExactly("BLR", "DOI", "URL");
    assertThat(count("SELECT count(*) FROM work_sighting WHERE layer = 'HTML'")).isEqualTo(4);
  }

  @Test
  void newEntryInKnownIssueCountsAsFresh(WireMockRuntimeInfo w) throws Exception {
    route(w, "ACTIVE", "");
    serve("/issues.html", listing(issue("1", "2026-11-15")));
    serve("/issue/1.html", issuePage(entry("11", "10.5555/ex.11", ABSTRACT)));
    HarvestHtmlHandler h = handler();
    run(h);
    assertThat(state.route(routeId).lastNewIssue()).isEqualTo(START);

    // the same issue gains an article: the site still publishes (a cumulative page, a year page)
    serve("/issue/1.html", issuePage(entry("11", "10.5555/ex.11", ABSTRACT), entry("12", "10.5555/ex.12", ABSTRACT)));
    clock.plus(Duration.ofDays(8));
    run(h);

    assertThat(count("SELECT count(*) FROM work")).isEqualTo(2);
    assertThat(state.route(routeId).lastNewIssue()).isEqualTo(clock.instant());
  }

  @Test
  void rereadWithoutNewEntriesIsNotFresh(WireMockRuntimeInfo w) throws Exception {
    route(w, "ACTIVE", "");
    serve("/issues.html", listing(issue("1", "2026-11-15")));
    serve("/issue/1.html", issuePage(entry("11", "10.5555/ex.11", ABSTRACT), entry("12", "10.5555/ex.12", null)));
    HarvestHtmlHandler h = handler();
    run(h);

    // an abstract added to a known entry is a change, not a new article
    serve("/issue/1.html", issuePage(entry("11", "10.5555/ex.11", ABSTRACT), entry("12", "10.5555/ex.12", ABSTRACT)));
    clock.plus(Duration.ofDays(8));
    run(h);
    assertThat(runs.recent(1).getFirst().worksSeen()).isEqualTo(1);
    assertThat(state.route(routeId).lastNewIssue()).isEqualTo(START);

    clock.plus(Duration.ofDays(8));
    run(h); // the same entries again
    assertThat(state.route(routeId).lastNewIssue()).isEqualTo(START);
    assertThat(state.route(routeId).lastVisit()).isEqualTo(clock.instant());
  }

  // ---- the newest issue may still be growing ----

  @Test
  void newestIssueBelowTheMinimumIsStored(WireMockRuntimeInfo w) throws Exception {
    route(w, "ACTIVE", "");
    serve("/issues.html", listing(issue("2", "2026-12-01"), issue("1", "2026-06-01")));
    // a new volume with its first paper: fewer than the minimum of three, but it is the newest and may still grow
    serve("/issue/2.html", issuePage(entry("21", "10.5555/ex.21", ABSTRACT)));
    serve("/issue/1.html", issuePage(entry("11", "10.5555/ex.11", null), entry("12", "10.5555/ex.12", null),
        entry("13", "10.5555/ex.13", null)));
    run(handler(new TestSite(2, 3)));

    assertThat(count("SELECT count(*) FROM work")).isEqualTo(4);
    assertThat(state.issue(routeId, "2").entries()).containsOnlyKeys("10.5555/ex.21");
    assertThat(state.route(routeId).failedVisits()).isZero();
    assertThat(routes.get(routeId).lastError()).isNull();
  }

  @Test
  void olderIssueBelowTheMinimumFails(WireMockRuntimeInfo w) throws Exception {
    route(w, "ACTIVE", "");
    serve("/issues.html", listing(issue("2", "2026-12-01"), issue("1", "2026-06-01")));
    serve("/issue/2.html", issuePage(entry("21", "10.5555/ex.21", null), entry("22", "10.5555/ex.22", null),
        entry("23", "10.5555/ex.23", null)));
    serve("/issue/1.html", issuePage(entry("11", "10.5555/ex.11", null), entry("12", "10.5555/ex.12", null)));
    run(handler(new TestSite(2, 3)));

    assertThat(state.issue(routeId, "1")).isNull();
    assertThat(state.issue(routeId, "2").entries()).hasSize(3);
    assertThat(count("SELECT count(*) FROM work")).isEqualTo(3);
    assertThat(state.route(routeId).failedVisits()).isEqualTo(1);
    assertThat(routes.get(routeId).lastError()).isEqualTo("issue 1: 2 entries (expected at least 3)");
  }

  @Test
  void verifyChecksTheNextIssueWhenTheNewestIsBelowTheMinimum(WireMockRuntimeInfo w) throws Exception {
    route(w, "PENDING", "");
    serve("/issues.html", listing(issue("2", "2026-12-01"), issue("1", "2026-06-01")));
    serve("/issue/2.html", issuePage(entry("21", "10.5555/ex.21", ABSTRACT)));
    serve("/issue/1.html", issuePage(entry("11", "10.5555/ex.11", null), entry("12", "10.5555/ex.12", null),
        entry("13", "10.5555/ex.13", null)));
    HtmlLayer layer = layer(plain(), 50, new TestSite(2, 3));

    assertThat(layer.verify(routes.get(routeId))).isNull();
    assertThat(requests("/issue/1.html")).isEqualTo(1);

    serve("/issue/1.html", issuePage(entry("11", "10.5555/ex.11", null), entry("12", "10.5555/ex.12", null)));
    assertThat(layer.verify(routes.get(routeId))).isEqualTo("issue 1: 2 entries (expected at least 3)");

    // an issue that is full enough is the one checked
    serve("/issue/2.html", issuePage(entry("21", "10.5555/ex.21", null), entry("22", "10.5555/ex.22", null),
        entry("23", "10.5555/ex.23", null)));
    assertThat(layer.verify(routes.get(routeId))).isNull();
    assertThat(requests("/issue/1.html")).isEqualTo(2);
  }

  // ---- a failure inside one issue ----

  @Test
  void issuePageNotFoundFailsThatIssueOnly(WireMockRuntimeInfo w) throws Exception {
    route(w, "ACTIVE", "");
    serve("/issues.html", listing(issue("2", "2026-12-01"), issue("1", "2026-06-01")));
    serve("/issue/2.html", issuePage(entry("21", "10.5555/ex.21", ABSTRACT)));
    stubFor(get(urlPathEqualTo("/issue/1.html")).willReturn(aResponse().withStatus(404)));
    HarvestHtmlHandler h = handler(new TestSite(2, 1));
    run(h); // no exception: the job ends normally

    assertThat(requests("/issue/1.html")).isEqualTo(1); // not retried
    assertThat(state.issue(routeId, "1")).isNull();
    assertThat(state.issue(routeId, "2").entries()).containsOnlyKeys("10.5555/ex.21"); // the other issue is stored
    assertThat(count("SELECT count(*) FROM work")).isEqualTo(1);
    assertThat(state.route(routeId).failedVisits()).isEqualTo(1);
    assertThat(routes.get(routeId).lastError()).startsWith("issue 1: HTTP 404 from ").endsWith("/issue/1.html");
    assertThat(routes.get(routeId).status()).isEqualTo("ACTIVE");
    assertThat(runs.recent(1).getFirst().state()).isEqualTo("DONE");
    assertThat(count("SELECT count(*) FROM admin_notice")).isZero();

    clock.plus(Duration.ofDays(8));
    run(h);
    assertThat(routes.get(routeId).status()).isEqualTo("BROKEN");
    assertThat(routes.get(routeId).lastError()).startsWith("issue 1: HTTP 404 from ");
    assertThat(jdbc.queryForList("SELECT kind FROM admin_notice", String.class)).containsExactly("HTML_ADAPTER_BROKEN");
    assertThat(jdbc.queryForObject("SELECT body FROM admin_notice", String.class)).contains("HTTP 404");
  }

  @Test
  void linkThatIsNoUrlFailsThatIssueOnly(WireMockRuntimeInfo w) throws Exception {
    route(w, "ACTIVE", "");
    serve("/issues.html", listing(issue("2", "2026-12-01"), issue("1", "2026-06-01")));
    serve("/issue/2.html", issuePage(entry("21", "10.5555/ex.21", ABSTRACT)));
    // the test site's adapter takes links as they are (no kit helper): a space is no URL
    serve("/issue/1.html", issuePage(entry("1 1", "10.5555/ex.11", ABSTRACT)));
    run(handler(new TestSite(2, 1)));

    assertThat(state.issue(routeId, "1")).isNull();
    assertThat(state.issue(routeId, "2")).isNotNull();
    assertThat(routes.get(routeId).lastError()).startsWith("issue 1: a link that is no URL: ");
    assertThat(state.route(routeId).failedVisits()).isEqualTo(1);
  }

  @Test
  void backfillNotesAndSkipsAnIssueNotFound(WireMockRuntimeInfo w) throws Exception {
    route(w, "ACTIVE", "");
    serve("/issues.html", listing(issue("3", "2026-11-15"), issue("2", "2020"), issue("1", "2010")));
    serve("/issue/3.html", issuePage(entry("3", "10.5555/ex.3", null)));
    stubFor(get(urlPathEqualTo("/issue/2.html")).willReturn(aResponse().withStatus(404)));
    serve("/issue/1.html", issuePage(entry("1", "10.5555/ex.1", null)));
    state.upsertIssue(new HtmlIssue(routeId, "3", "Vol. 12, No. 3", "x", START, START,
        Map.of("10.5555/ex.3", "h"), List.of()));
    run(handler(), LayerMode.BACKFILL);

    assertThat(requests("/issue/2.html")).isEqualTo(1);
    assertThat(state.issue(routeId, "2")).isNull();
    assertThat(state.issue(routeId, "1")).isNotNull(); // the history after it is read
    assertThat(routes.get(routeId).lastError()).startsWith("issue 2: HTTP 404 from ");
    assertThat(routes.get(routeId).status()).isEqualTo("ACTIVE");
    assertThat(routes.get(routeId).backfilledAt()).isNotNull();
    assertThat(state.route(routeId)).isNull();
  }

  // ---- Taiwania: RIS per article ----

  /** Taiwania's /allissues: the issues in its inline literal, "71/4" style keys. */
  private static String taiwaniaIssues(String... keys) {
    StringBuilder json = new StringBuilder();
    for (String k : keys) {
      String[] p = k.split("/");
      if (!json.isEmpty()) json.append(',');
      json.append("{\"year\":2026,\"vol\":").append(p[0]).append(",\"issue\":\"").append(p[1]).append("\"}");
    }
    return "<!DOCTYPE html><html><head><script>var issues={\"2026\":[" + json + "]};</script></head><body>"
        + "<p>Current issue: <a href=\"/issue/" + keys[0] + "\">Current</a></p></body></html>";
  }

  /** An issue page with the download link of each article id. */
  private static String taiwaniaIssue(int... ids) {
    StringBuilder b = new StringBuilder("<!DOCTYPE html><html><body><div id=\"browse-art\">");
    for (int id : ids) {
      b.append("<p><a href=\"/abstract/").append(id).append("\">On <i>Fictiella</i> number ").append(id)
          .append("</a></p><p><a href=\"/download/tai.2026.71.").append(id).append(".pdf/").append(id)
          .append("/issue\">PDF</a></p>");
    }
    return b.append("</div></body></html>").toString();
  }

  private static String risPath(int id) {
    return "/citation/ris/tai.2026.71." + id + ".pdf/" + id;
  }

  /** The RIS of an invented article, served as text/html as the site does. */
  private static void serveRis(int id) {
    serve(risPath(id), "TY  - JOUR\nTI  - On <i>Fictiella</i> species number " + id + " from the Invented Range\n"
        + "AU  - Exemplar, Ming-Hua\nDA  - 2026/03/01\nVL  - 71\nSP  - " + id + "\nEP  - " + (id + 5)
        + "\nDO  - 10.6165/tai.2026.71." + id + "\nER  - \n");
  }

  @Test
  void taiwaniaRisNotFoundFailsThatIssueOnly(WireMockRuntimeInfo w) throws Exception {
    route(w.getHttpBaseUrl() + "/", "ACTIVE", "taiwania", "");
    serve("/allissues", taiwaniaIssues("71/4", "71/3"));
    serve("/issue/71/4", taiwaniaIssue(1, 2));
    serveRis(1);
    stubFor(get(urlPathEqualTo(risPath(2))).willReturn(aResponse().withStatus(404)));
    serve("/issue/71/3", taiwaniaIssue(3, 4, 5));
    for (int id = 3; id <= 5; id++) serveRis(id);
    HarvestHtmlHandler h = handler(new TaiwaniaAdapter());
    run(h, LayerMode.LIVE, LocalDate.of(2026, 1, 1)); // no exception

    assertThat(requests(risPath(2))).isEqualTo(1); // not retried
    assertThat(state.issue(routeId, "71/4")).isNull();
    assertThat(state.issue(routeId, "71/3").entries()).hasSize(3);
    assertThat(count("SELECT count(*) FROM work")).isEqualTo(3);
    assertThat(state.route(routeId).failedVisits()).isEqualTo(1);
    assertThat(routes.get(routeId).lastError()).startsWith("issue 71/4: HTTP 404 from ").endsWith(risPath(2));

    clock.plus(Duration.ofDays(1));
    run(h);
    assertThat(routes.get(routeId).status()).isEqualTo("BROKEN");
    assertThat(jdbc.queryForList("SELECT kind FROM admin_notice", String.class)).containsExactly("HTML_ADAPTER_BROKEN");
  }

  // ---- links the kit encodes ----

  /** A KR volume page with one invented article per number. */
  private static String krVolume(int volume, int... numbers) {
    StringBuilder b = new StringBuilder("<!DOCTYPE html><html><body><h1>Volume " + volume + "</h1><ul>");
    for (int n : numbers) {
      b.append("<li><article><div class=\"font-bold\">B. SAMPLE: A new species of Fictus number ").append(n)
          .append(", pp. ").append(n * 10).append("-").append(n * 10 + 9).append("</div><a class=\"btn\" href=\"")
          .append("/rails/active_storage/blobs/redirect/eyJ").append(volume).append("x").append(n).append("/BD_")
          .append(volume).append("_").append(n).append(".pdf?disposition=inline\">PDF</a></article></li>");
    }
    return b.append("</ul></body></html>").toString();
  }

  @Test
  void hrefWithSpaceResolves(WireMockRuntimeInfo w) throws Exception {
    route(w.getHttpBaseUrl() + "/", "ACTIVE", "kr-coleoptera", "");
    serve("/volumes", new String(getClass().getClassLoader().getResourceAsStream("html/kr-coleoptera/volumes.html")
        .readAllBytes(), StandardCharsets.UTF_8));
    serve("/volumes/38", "<!DOCTYPE html><html><body><h1>Volume 96</h1><ul>"
        + "<li><article><div class=\"font-bold\">A. EXEMPLAR: On a beetle from the Synthetic Highlands, pp. 1-19</div>"
        + "<a class=\"btn\" href=\"/rails/active_storage/blobs/redirect/eyJ4In0/BD 96 01 [Exemplar].pdf?disposition=inline\">"
        + "PDF</a></article></li></ul></body></html>");
    serve("/volumes/37", krVolume(95, 1, 2));
    run(handler(new KrColeopteraAdapter()), LayerMode.LIVE, LocalDate.of(2026, 1, 1));

    String pdf = w.getHttpBaseUrl()
        + "/rails/active_storage/blobs/redirect/eyJ4In0/BD%2096%2001%20%5BExemplar%5D.pdf?disposition=inline";
    assertThat(jdbc.queryForList("SELECT url FROM work_pdf_link WHERE origin = 'HTML'", String.class)).contains(pdf);
    assertThat(state.issue(routeId, "38").entries()).hasSize(1);
    assertThat(routes.get(routeId).lastError()).isNull();
  }

  // ---- the issue before the newest is read again ----

  @Test
  void taiwaniaReadsRisOfNewArticlesOnly(WireMockRuntimeInfo w) throws Exception {
    route(w.getHttpBaseUrl() + "/", "ACTIVE", "taiwania", "");
    serve("/allissues", taiwaniaIssues("71/4", "71/3"));
    serve("/issue/71/4", taiwaniaIssue(1, 2));
    serve("/issue/71/3", taiwaniaIssue(3, 4, 5));
    for (int id = 1; id <= 6; id++) serveRis(id);
    HarvestHtmlHandler h = handler(new TaiwaniaAdapter());
    run(h, LayerMode.LIVE, LocalDate.of(2026, 1, 1));
    assertThat(count("SELECT count(*) FROM work")).isEqualTo(5);

    // a day later the newest issue has a third article; both issues are read again, the RIS only of the new one
    serve("/issue/71/4", taiwaniaIssue(1, 2, 6));
    clock.plus(Duration.ofDays(1));
    run(h);

    assertThat(requests("/issue/71/4")).isEqualTo(2);
    assertThat(requests("/issue/71/3")).isEqualTo(2);
    for (int id = 1; id <= 6; id++) assertThat(requests(risPath(id))).as("RIS " + id).isEqualTo(1);
    assertThat(count("SELECT count(*) FROM work")).isEqualTo(6);
    // the articles not read again stay in the issue's state, so a later visit knows them too
    assertThat(state.issue(routeId, "71/4").entries()).containsOnlyKeys("10.6165/tai.2026.71.1",
        "10.6165/tai.2026.71.2", "10.6165/tai.2026.71.6");
    assertThat(state.issue(routeId, "71/3").entries()).hasSize(3);
    assertThat(state.route(routeId).failedVisits()).isZero();
    assertThat(routes.get(routeId).lastError()).isNull();
  }

  @Test
  void krRereadsThePreviousVolume(WireMockRuntimeInfo w) throws Exception {
    route(w.getHttpBaseUrl() + "/", "ACTIVE", "kr-coleoptera", "");
    serve("/volumes", new String(getClass().getClassLoader().getResourceAsStream("html/kr-coleoptera/volumes.html")
        .readAllBytes(), StandardCharsets.UTF_8));
    // the route holds volume 95 (id 37) with its first two papers; volume 96 (id 38) is new, and 95 got a third paper
    state.upsertIssue(new HtmlIssue(routeId, "37", "Volume 95", "x", START, START, Map.of(), List.of()));
    serve("/volumes/38", krVolume(96, 1, 2));
    serve("/volumes/37", krVolume(95, 1, 2, 3));
    run(handler(new KrColeopteraAdapter()));

    assertThat(requests("/volumes/38")).isEqualTo(1);
    assertThat(requests("/volumes/37")).isEqualTo(1);
    assertThat(requests("/volumes/12")).isZero(); // history
    assertThat(state.issue(routeId, "37").entries()).hasSize(3);
    assertThat(jdbc.queryForList("SELECT title FROM work ORDER BY title", String.class))
        .contains("A new species of Fictus number 3");
  }
}

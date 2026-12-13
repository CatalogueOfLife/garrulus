package org.catalogueoflife.garrulus.indexer.lookup;

import static com.github.tomakehurst.wiremock.client.WireMock.*;
import static org.assertj.core.api.Assertions.assertThat;

import com.github.tomakehurst.wiremock.junit5.WireMockRuntimeInfo;
import com.github.tomakehurst.wiremock.junit5.WireMockTest;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.catalogueoflife.garrulus.finder.api.FinderJson;
import org.catalogueoflife.garrulus.indexer.AbstractPostgresIT;
import org.catalogueoflife.garrulus.indexer.TestHttpClients;
import org.catalogueoflife.garrulus.indexer.http.CrawlPolicy;
import org.catalogueoflife.garrulus.indexer.http.PoliteHttp;
import org.catalogueoflife.garrulus.indexer.http.TrustedAuthorities;
import org.catalogueoflife.garrulus.indexer.layer.feed.FeedCheck;
import org.catalogueoflife.garrulus.indexer.layer.feed.FeedTemplates;
import org.catalogueoflife.garrulus.indexer.registry.JournalPage;
import org.catalogueoflife.garrulus.store.crawl.CrawlHostMapper;
import org.catalogueoflife.garrulus.store.ident.WorkIdentifierMapper;
import org.catalogueoflife.garrulus.store.lookup.SiteLookup;
import org.catalogueoflife.garrulus.store.lookup.SiteLookupMapper;
import org.catalogueoflife.garrulus.store.net.PublicHost;
import org.catalogueoflife.garrulus.store.registry.IssnLinkMapper;
import org.catalogueoflife.garrulus.store.route.SourceRouteMapper;
import org.catalogueoflife.garrulus.store.source.SourceMapper;
import org.catalogueoflife.garrulus.store.task.Task;
import org.catalogueoflife.garrulus.store.task.TaskPriority;
import org.catalogueoflife.garrulus.store.task.TaskState;
import org.catalogueoflife.garrulus.store.work.WorkMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.databind.JsonNode;

/** The site lookup against a WireMock site on 127.0.0.1, which plays a public journal site (robots.txt obeyed). */
@WireMockTest
class SiteLookupIT extends AbstractPostgresIT {

  private static final String GW = "/gateway/plugin/WebFeedGatewayPlugin/";
  private static final FeedTemplates TEMPLATES =
      FeedTemplates.parse("*\t{ojs}/gateway/plugin/WebFeedGatewayPlugin/rss\t\tOJS gateway\n");
  private static final String ABSTRACT = "We describe an invented species of beetle from an invented valley, with notes "
      + "on its habitat, its diet and the colour of its wing covers, compared with two invented relatives.";

  @Autowired JdbcTemplate jdbc;
  @Autowired SourceMapper sources;
  @Autowired IssnLinkMapper issnLinks;
  @Autowired SourceRouteMapper routes;
  @Autowired WorkMapper works;
  @Autowired WorkIdentifierMapper identifiers;
  @Autowired CrawlHostMapper crawlHosts;
  @Autowired SiteLookupMapper lookups;
  @Autowired LookupSiteHandler wiredHandler;
  @Autowired Clock clock;

  /** Before and after: the sources with works this IT writes must not reach ITs that keep such sources. */
  @BeforeEach
  @AfterEach
  void clean() {
    sleeps.clear();
    jdbc.update("DELETE FROM task");
    jdbc.update("DELETE FROM site_lookup");
    jdbc.update("DELETE FROM work");
    jdbc.update("DELETE FROM source_route");
    jdbc.update("DELETE FROM crawl_host");
    jdbc.update("UPDATE source SET continued_by = NULL");
    jdbc.update("DELETE FROM source");
  }

  // ---- wiring ----

  /** The waits PoliteHttp asked for (spacing, retries): a lookup must not wait for Retry-After. */
  private final List<Duration> sleeps = new java.util.concurrent.CopyOnWriteArrayList<>();

  /** Production's policy: robots.txt and opt-outs obeyed; nothing is trusted. */
  private PoliteHttp crawling() {
    return new PoliteHttp(TestHttpClients.production(), Map.of(), PoliteHttp.userAgent(), clock, sleeps::add,
        PoliteHttp.DEFAULT_MAX_RESPONSE_BYTES, new PublicHost(PublicHost.DNS, Set.of("127.0.0.1", "localhost")),
        TrustedAuthorities.NONE, new CrawlPolicy(crawlHosts, clock, Duration.ZERO, Map.of()));
  }

  private SiteLookupService service(Clock deadlineClock, ExcludedHosts excluded) {
    PoliteHttp http = crawling();
    JournalPage page = new JournalPage(http, new PublicHost(PublicHost.DNS, Set.of("127.0.0.1", "localhost")));
    return new SiteLookupService(http, page, TEMPLATES, new JournalMatcher(sources, issnLinks, routes, works),
        new FeedCheck(works, identifiers), routes, excluded, deadlineClock);
  }

  private SiteLookupService service() {
    return service(Clock.systemUTC(), ExcludedHosts.of("zobodat.at"));
  }

  private LookupReport lookup(String url) {
    return service().run(url, Instant.now().plusSeconds(90));
  }

  private LookupSiteHandler handler() {
    return new LookupSiteHandler(lookups, service(), clock, Duration.ofSeconds(90));
  }

  private static Task task(long lookupId) {
    return new Task(0, LookupSiteHandler.TYPE, "{\"lookupId\":" + lookupId + "}", TaskPriority.LIVE,
        TaskState.RUNNING, 1, null, null, null, null, null, null);
  }

  private long journal(String title, String tier, String homepage, String... issns) {
    return jdbc.queryForObject("INSERT INTO source (title, tier, origin, active, issns, homepage) "
        + "VALUES (?, ?, 'MANUAL', true, ?::text[], ?) RETURNING id", Long.class, title, tier,
        "{" + String.join(",", issns) + "}", homepage);
  }

  private void work(long sourceId, String title, String doi) {
    jdbc.update("INSERT INTO work (source_id, title, doi, origin) VALUES (?, ?, ?, 'LIVE')", sourceId, title, doi);
  }

  private static void html(String path, String body) {
    stubFor(get(urlPathEqualTo(path)).willReturn(ok(body).withHeader("Content-Type", "text/html; charset=utf-8")));
  }

  private static void feed(String path, String type, String body) {
    stubFor(get(urlPathEqualTo(path)).willReturn(ok(body).withHeader("Content-Type", type)));
  }

  private static String base(WireMockRuntimeInfo w) {
    return "http://127.0.0.1:" + w.getHttpPort();
  }

  // ---- fixtures (synthetic) ----

  private static String ojsPage(String journal) {
    return "<html><head><meta name=\"generator\" content=\"Open Journal Systems 3.3.0.8\">"
        + "<meta property=\"og:site_name\" content=\"Bulletin of Examples\"><title>Bulletin of Examples</title>"
        + "<link rel=\"alternate\" type=\"application/atom+xml\" href=\"" + journal + GW + "atom\">"
        + "<link rel=\"alternate\" type=\"application/rdf+xml\" href=\"" + journal + GW + "rss\">"
        + "</head><body><h1>Bulletin of Examples</h1><p>ISSN 1234-5679</p></body></html>";
  }

  private static String rss1(String journal, int n) {
    StringBuilder b = new StringBuilder("<?xml version=\"1.0\" encoding=\"utf-8\"?><rdf:RDF "
        + "xmlns:rdf=\"http://www.w3.org/1999/02/22-rdf-syntax-ns#\" xmlns=\"http://purl.org/rss/1.0/\" "
        + "xmlns:dc=\"http://purl.org/dc/elements/1.1/\" xmlns:prism=\"http://prismstandard.org/namespaces/basic/2.0/\">"
        + "<channel rdf:about=\"" + journal + GW + "rss\"><title>Bulletin of Examples</title><link>" + journal
        + "</link><description>Recent articles</description></channel>");
    for (int i = 1; i <= n; i++) {
      b.append("<item rdf:about=\"").append(journal).append("/article/view/").append(i).append("\"><title>Invented ")
          .append("beetle number ").append(i).append(" from an invented valley</title><link>").append(journal)
          .append("/article/view/").append(i).append("</link><description>").append(ABSTRACT)
          .append("</description><dc:date>2026-11-2").append(i).append("</dc:date><prism:doi>10.9999/bex.").append(i)
          .append("</prism:doi></item>");
    }
    return b.append("</rdf:RDF>").toString();
  }

  private static String atom(String journal, int n) {
    StringBuilder b = new StringBuilder("<?xml version=\"1.0\" encoding=\"utf-8\"?><feed "
        + "xmlns=\"http://www.w3.org/2005/Atom\"><title>Bulletin of Examples</title><id>" + journal + "</id>"
        + "<link rel=\"alternate\" href=\"" + journal + "\"/><updated>2026-11-25T00:00:00Z</updated>");
    for (int i = 1; i <= n; i++) {
      b.append("<entry><title>Invented beetle number ").append(i).append(" from an invented valley</title><id>")
          .append(journal).append("/article/view/").append(i).append("</id><link href=\"").append(journal)
          .append("/article/view/").append(i).append("\"/><summary>").append(ABSTRACT)
          .append("</summary><updated>2026-11-2").append(i).append("T00:00:00Z</updated></entry>");
    }
    return b.append("</feed>").toString();
  }

  /** RSS 2.0 of n invented items with DOIs 10.9999/inv.1 to n and the given channel link. */
  private static String rss2(String channelLink, int n, boolean dois) {
    StringBuilder b = new StringBuilder("<?xml version=\"1.0\"?><rss version=\"2.0\"><channel><title>News</title>"
        + "<link>" + channelLink + "</link>");
    for (int i = 1; i <= n; i++) {
      b.append("<item><title>Invented article number ").append(i).append(" of the examplary journal</title>")
          .append("<link>").append(channelLink).append("/a/").append(i).append("</link>");
      if (dois) b.append("<guid>https://doi.org/10.9999/inv.").append(i).append("</guid>");
      b.append("</item>");
    }
    return b.append("</channel></rss>").toString();
  }

  private static String plainPage(String title, String head) {
    return "<html><head><title>" + title + "</title>" + head + "</head><body><p>Welcome</p></body></html>";
  }

  private static String feedLink(String href) {
    return "<link rel=\"alternate\" type=\"application/rss+xml\" href=\"" + href + "\">";
  }

  // ---- tests ----

  @Test
  void ojsSiteReportsJournalFeedsAndOai(WireMockRuntimeInfo w) {
    String journal = base(w) + "/index.php/bex";
    html("/index.php/bex/index", ojsPage(journal));
    feed("/index.php/bex" + GW + "rss", "application/rdf+xml", rss1(journal, 2));
    feed("/index.php/bex" + GW + "atom", "application/atom+xml", atom(journal, 2));
    stubFor(get("/robots.txt").willReturn(ok("User-agent: *\nAllow: /\n").withHeader("Content-Type", "text/plain")));
    long bex = journal("Bulletin of Examples", "FOLLOWED", null, "1234-5679");

    long id = lookups.create(journal + "/index", journal + "/index", null);
    handler().handle(task(id));
    SiteLookup row = lookups.get(id);
    assertThat(row.state()).isEqualTo("DONE");
    assertThat(row.reason()).isNull();
    assertThat(row.started()).isNotNull();
    assertThat(row.finished()).isNotNull();
    JsonNode r = FinderJson.mapper().readTree(row.resultJson());

    assertThat(r.path("page").path("finalUrl").asString()).isEqualTo(journal + "/index");
    assertThat(r.path("page").path("kind").asString()).isEqualTo("OJS");
    assertThat(r.path("page").path("title").asString()).isEqualTo("Bulletin of Examples");
    assertThat(r.path("page").path("issns").get(0).asString()).isEqualTo("1234-5679");

    JsonNode match = r.path("matches").get(0);
    assertThat(r.path("matches")).hasSize(1);
    assertThat(match.path("sourceId").asLong()).isEqualTo(bex);
    assertThat(match.path("tier").asString()).isEqualTo("FOLLOWED");
    assertThat(match.path("publicationStatus").asString()).isEqualTo("ACTIVE");
    assertThat(match.path("reasons").toString()).contains("\"issn\"", "\"title\"");
    assertThat(match.path("hasFeedRoute").asBoolean()).isFalse();

    JsonNode feeds = r.path("feeds");
    assertThat(feeds).hasSize(2);
    JsonNode rss = feeds.get(0);
    assertThat(rss.path("url").asString()).isEqualTo(journal + GW + "rss");
    assertThat(rss.path("origin").asString()).isEqualTo("page");
    assertThat(rss.path("format").asString()).isEqualTo("RSS 1.0");
    assertThat(rss.path("items").asInt()).isEqualTo(2);
    assertThat(rss.path("doiShare").asDouble()).isEqualTo(1.0);
    assertThat(rss.path("abstractShare").asDouble()).isEqualTo(1.0);
    assertThat(rss.path("newest").asString()).isEqualTo("2026-11-22");
    assertThat(rss.path("belongs").path(String.valueOf(bex)).asString()).isEqualTo("YES");
    assertThat(rss.path("recommended").asBoolean()).isTrue();
    JsonNode at = feeds.get(1);
    assertThat(at.path("format").asString()).isEqualTo("Atom");
    assertThat(at.path("doiShare").asDouble()).isEqualTo(0.0);
    assertThat(at.path("recommended").asBoolean()).isFalse();

    assertThat(r.path("otherRoutes")).hasSize(1);
    assertThat(r.path("otherRoutes").get(0).path("layer").asString()).isEqualTo("OAI");
    assertThat(r.path("otherRoutes").get(0).path("config").path("base").asString()).isEqualTo(journal + "/oai");
    assertThat(r.path("notChecked")).isEmpty();
    assertThat(r.has("failed")).isFalse();
  }

  @Test
  void matchShowsItsFeedRoutes(WireMockRuntimeInfo w) {
    String journal = base(w) + "/index.php/bex";
    html("/index.php/bex/index", ojsPage(journal));
    feed("/index.php/bex" + GW + "rss", "application/rdf+xml", rss1(journal, 2));
    long bex = journal("Bulletin of Examples", "FOLLOWED", null, "1234-5679");
    jdbc.update("INSERT INTO source_route (source_id, layer, config, status, origin) VALUES (?, 'FEED', ?::jsonb, "
        + "'ACTIVE', 'ADMIN')", bex, "{\"url\":\"" + journal + GW + "rss\"}");
    LookupReport r = lookup(journal + "/index");
    LookupReport.MatchView m = r.matches().getFirst();
    assertThat(m.reasons()).contains("issn", "route-url");
    assertThat(m.hasFeedRoute()).isTrue();
    assertThat(m.routeUrls()).containsExactly(journal + GW + "rss");
  }


  @Test
  void noKnownJournalStillChecksFeeds(WireMockRuntimeInfo w) {
    html("/", plainPage("Society news", feedLink("/news.xml")));
    feed("/news.xml", "application/rss+xml", rss2(base(w), 3, false));
    LookupReport r = lookup(base(w) + "/");
    assertThat(r.failed()).isNull();
    assertThat(r.matches()).isEmpty();
    assertThat(r.feeds()).hasSize(1);
    LookupReport.FeedView f = r.feeds().getFirst();
    assertThat(f.url()).isEqualTo(base(w) + "/news.xml");
    assertThat(f.format()).isEqualTo("RSS 2.0");
    assertThat(f.items()).isEqualTo(3);
    assertThat(f.belongs()).isEmpty();
    assertThat(f.problem()).isNull();
    assertThat(f.recommended()).isTrue();
  }

  @Test
  void sharedPlatformHostMatchesByPath(WireMockRuntimeInfo w) {
    long a = journal("Journal A", "FOLLOWED", base(w) + "/journal/a");
    long b = journal("Journal B", "FOLLOWED", base(w) + "/journal/b/");
    journal("Journal C", "FOLLOWED", base(w) + "/journal/c");
    journal("Journal BB", "FOLLOWED", base(w) + "/journal/bb");
    html("/journal/b/issue/current", plainPage("Current issue", ""));
    LookupReport r = lookup(base(w) + "/journal/b/issue/current");
    assertThat(r.matches()).extracting(LookupReport.MatchView::sourceId).containsExactly(b);
    assertThat(r.matches().getFirst().reasons()).containsExactly("homepage-path");
    assertThat(r.matches().getFirst().tier()).isEqualTo("FOLLOWED");
    assertThat(a).isNotEqualTo(b);
  }

  @Test
  void feedDoisMatchJournal(WireMockRuntimeInfo w) {
    long zeta = journal("Zeta", "FOLLOWED", null, "2345-6787");
    for (int i = 1; i <= 3; i++) work(zeta, "Invented article number " + i + " of the examplary journal", "10.9999/inv." + i);
    html("/", plainPage("A publisher", feedLink("/feed.xml")));
    feed("/feed.xml", "application/rss+xml", rss2(base(w), 4, true));
    LookupReport r = lookup(base(w) + "/");
    assertThat(r.matches()).hasSize(1);
    LookupReport.MatchView m = r.matches().getFirst();
    assertThat(m.sourceId()).isEqualTo(zeta);
    assertThat(m.reasons()).containsExactly("feed-dois");
    assertThat(m.doiHits()).isEqualTo(3);
    assertThat(r.feeds().getFirst().belongs()).containsEntry(zeta, FeedCheck.Belongs.YES);
    assertThat(r.feeds().getFirst().doiShare()).isEqualTo(1.0);
    assertThat(r.feeds().getFirst().recommended()).isTrue();
  }

  @Test
  void addressIsAFeed(WireMockRuntimeInfo w) {
    feed("/feed.xml", "application/rss+xml", rss2(base(w) + "/home", 2, false));
    html("/home", plainPage("Home", "<meta name=\"citation_issn\" content=\"1234-5679\">" + feedLink("/feed.xml")));
    LookupReport r = lookup(base(w) + "/feed.xml");
    assertThat(r.failed()).isNull();
    assertThat(r.page().finalUrl()).isEqualTo(base(w) + "/home");
    assertThat(r.page().issns()).containsExactly("1234-5679");
    assertThat(r.feeds()).hasSize(1);
    assertThat(r.feeds().getFirst().url()).isEqualTo(base(w) + "/feed.xml");
    assertThat(r.feeds().getFirst().origin()).isEqualTo("address");
    assertThat(r.feeds().getFirst().items()).isEqualTo(2);
  }

  @Test
  void anAddressThatIsNoPageAndNoFeedFails(WireMockRuntimeInfo w) {
    stubFor(get(urlPathEqualTo("/doc.pdf")).willReturn(ok("%PDF-1.4 ...").withHeader("Content-Type", "application/pdf")));
    LookupReport r = lookup(base(w) + "/doc.pdf");
    assertThat(r.failed()).isEqualTo(LookupReport.NOT_A_PAGE);
  }

  private void robots(String body) {
    stubFor(get("/robots.txt").willReturn(ok(body).withHeader("Content-Type", "text/plain")));
  }

  private SiteLookup handled(String url) {
    long id = lookups.create(url, url, null);
    handler().handle(task(id));
    return lookups.get(id);
  }

  @Test
  void robotsDisallowFails(WireMockRuntimeInfo w) {
    html("/", plainPage("Closed", ""));
    robots("User-agent: *\nDisallow: /\n");
    SiteLookup row = handled(base(w) + "/");
    assertThat(row.state()).isEqualTo("FAILED");
    assertThat(row.reason()).isEqualTo("robots.txt disallows this page");
    verify(0, getRequestedFor(urlPathEqualTo("/")));
  }

  @Test
  void searchOptOutFails(WireMockRuntimeInfo w) {
    html("/", plainPage("Opted out", ""));
    robots("User-agent: *\nContent-Signal: search=no\nAllow: /\n");
    SiteLookup row = handled(base(w) + "/");
    assertThat(row.state()).isEqualTo("FAILED");
    assertThat(row.reason()).isEqualTo("the site asks not to be searched (search=no)");
  }

  @Test
  void robotsUnavailableFailsAndIsNeverDeferred(WireMockRuntimeInfo w) {
    html("/", plainPage("Down", ""));
    stubFor(get("/robots.txt").willReturn(aResponse().withStatus(503)));
    SiteLookup row = handled(base(w) + "/");
    assertThat(row.state()).isEqualTo("FAILED");
    assertThat(row.reason()).isEqualTo("site unavailable, try again later");
  }

  @Test
  void aFeedTheCrawlRulesRefuseGetsItsProblem(WireMockRuntimeInfo w) {
    html("/", plainPage("Home", feedLink("/private/feed.xml") + feedLink("/missing.xml")));
    feed("/private/feed.xml", "application/rss+xml", rss2(base(w), 2, false));
    robots("User-agent: *\nDisallow: /private/\n");
    LookupReport r = lookup(base(w) + "/");
    assertThat(r.failed()).isNull();
    assertThat(r.feeds()).extracting(LookupReport.FeedView::problem)
        .containsExactly("robots.txt disallows this feed", "HTTP 404 from the feed " + base(w) + "/missing.xml");
    assertThat(r.feeds()).noneMatch(LookupReport.FeedView::recommended);
    verify(0, getRequestedFor(urlPathEqualTo("/private/feed.xml")));
  }

  @Test
  void excludedHostFails(WireMockRuntimeInfo w) {
    html("/", plainPage("Home", ""));
    LookupReport r = service(Clock.systemUTC(), ExcludedHosts.of("127.0.0.1")).run(base(w) + "/",
        Instant.now().plusSeconds(90));
    assertThat(r.failed()).isEqualTo("excluded host");
    verify(0, anyRequestedFor(anyUrl()));
  }

  @Test
  void aRedirectToAnExcludedHostFails(WireMockRuntimeInfo w) {
    stubFor(get(urlPathEqualTo("/old")).willReturn(aResponse().withStatus(301)
        .withHeader("Location", "http://localhost:" + w.getHttpPort() + "/new")));
    html("/new", plainPage("New", ""));
    LookupReport r = service(Clock.systemUTC(), ExcludedHosts.of("localhost")).run(base(w) + "/old",
        Instant.now().plusSeconds(90));
    assertThat(r.failed()).isEqualTo("excluded host");
    verify(0, getRequestedFor(urlPathEqualTo("/new")));
  }

  @Test
  void redirectedAddressReportsFinalUrl(WireMockRuntimeInfo w) {
    stubFor(get(urlPathEqualTo("/old")).willReturn(aResponse().withStatus(301).withHeader("Location", "/new")));
    html("/new", plainPage("New", "<meta name=\"citation_journal_title\" content=\"Moved Journal\">"));
    LookupReport r = lookup(base(w) + "/old");
    assertThat(r.failed()).isNull();
    assertThat(r.page().finalUrl()).isEqualTo(base(w) + "/new");
    assertThat(r.page().title()).isEqualTo("Moved Journal");
  }

  /** Every reading moves the clock on by a step: the lookup reads it once before each fetch. */
  private static final class SteppingClock extends Clock {
    private Instant now;
    private final Duration step;

    SteppingClock(Instant start, Duration step) {
      this.now = start;
      this.step = step;
    }

    @Override
    public synchronized Instant instant() {
      now = now.plus(step);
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

  @Test
  void deadlineLeavesRestNotChecked(WireMockRuntimeInfo w) {
    html("/", plainPage("Many feeds", feedLink("/f1.xml") + feedLink("/f2.xml") + feedLink("/f3.xml")));
    for (String f : List.of("/f1.xml", "/f2.xml", "/f3.xml")) feed(f, "application/rss+xml", rss2(base(w), 1, false));
    Instant start = Instant.parse("2026-12-09T10:00:00Z");
    // readings: the page at +10 s, f1 at +20 s, f2 at +30 s (past the deadline): f2 and f3 are left
    SiteLookupService s = service(new SteppingClock(start, Duration.ofSeconds(10)), ExcludedHosts.of("zobodat.at"));
    LookupReport r = s.run(base(w) + "/", start.plusSeconds(25));
    assertThat(r.failed()).isNull();
    assertThat(r.notChecked()).containsExactly(base(w) + "/f2.xml", base(w) + "/f3.xml");
    assertThat(r.feeds()).extracting(LookupReport.FeedView::problem)
        .containsExactly(null, LookupReport.NOT_CHECKED, LookupReport.NOT_CHECKED);
    assertThat(r.feeds().getFirst().items()).isEqualTo(1);
    verify(1, getRequestedFor(urlPathEqualTo("/f1.xml")));
    verify(0, getRequestedFor(urlPathEqualTo("/f2.xml")));
    verify(0, getRequestedFor(urlPathEqualTo("/f3.xml")));
  }

  private Map<String, Long> registryCounts() {
    Map<String, Long> out = new java.util.LinkedHashMap<>();
    for (String t : List.of("source", "source_signal", "source_route", "work")) {
      out.put(t, jdbc.queryForObject("SELECT count(*) FROM " + t, Long.class));
    }
    return out;
  }

  @Test
  void writesNothingToRegistry(WireMockRuntimeInfo w) {
    String journal = base(w) + "/index.php/bex";
    html("/index.php/bex/index", ojsPage(journal));
    feed("/index.php/bex" + GW + "rss", "application/rdf+xml", rss1(journal, 2));
    feed("/index.php/bex" + GW + "atom", "application/atom+xml", atom(journal, 2));
    long bex = journal("Bulletin of Examples", "CANDIDATE", null, "1234-5679");
    work(bex, "Some older article", "10.9999/old.1");
    Map<String, Long> before = registryCounts();
    SiteLookup row = handled(journal + "/index");
    assertThat(row.state()).isEqualTo("DONE");
    assertThat(registryCounts()).isEqualTo(before);
    assertThat(jdbc.queryForObject("SELECT count(*) FROM task", Long.class)).isZero();
  }

  @Test
  void aRerunOverwritesTheReport(WireMockRuntimeInfo w) {
    html("/", plainPage("Home", ""));
    long id = lookups.create(base(w) + "/", base(w) + "/", null);
    robots("User-agent: *\nDisallow: /\n");
    handler().handle(task(id));
    assertThat(lookups.get(id).state()).isEqualTo("FAILED");
    jdbc.update("DELETE FROM crawl_host");
    robots("User-agent: *\nAllow: /\n");
    handler().handle(task(id));
    assertThat(lookups.get(id).state()).isEqualTo("DONE");
    assertThat(lookups.get(id).reason()).isNull();
  }

  @Test
  void purgeDeletesOlderThanSevenDays() {
    long old = lookups.create("https://old.example.org/", "https://old.example.org", null);
    long recent = lookups.create("https://new.example.org/", "https://new.example.org", null);
    jdbc.update("UPDATE site_lookup SET created = now() - interval '8 days' WHERE id = ?", old);
    jdbc.update("UPDATE site_lookup SET created = now() - interval '6 days' WHERE id = ?", recent);
    wiredHandler.purge();
    assertThat(jdbc.queryForList("SELECT id FROM site_lookup", Long.class)).containsExactly(recent);
  }

  // ---- fix round 1 ----

  @Test
  void aNoEvidenceFeedIsRecommendedForAJournalWithoutWorks(WireMockRuntimeInfo w) {
    long fresh = journal("Annals of Nowhere", "FOLLOWED", null, "1234-5679");
    html("/", plainPage("Welcome", "<meta name=\"citation_issn\" content=\"1234-5679\">" + feedLink("/news.xml")));
    feed("/news.xml", "application/rss+xml", rss2(base(w), 3, false));
    LookupReport r = lookup(base(w) + "/");
    assertThat(r.matches().getFirst().sourceId()).isEqualTo(fresh);
    LookupReport.FeedView f = r.feeds().getFirst();
    assertThat(f.belongs()).containsEntry(fresh, FeedCheck.Belongs.NO_EVIDENCE);
    // VERIFY_ROUTE passes it (nothing to compare with yet): so does the recommendation
    assertThat(f.recommended()).isTrue();
  }

  @Test
  void aNoEvidenceFeedIsNotRecommendedForAJournalWithWorks(WireMockRuntimeInfo w) {
    long old = journal("Annals of Nowhere", "FOLLOWED", null, "1234-5679");
    work(old, "A paper that is in no feed at all", "10.9999/nowhere.1");
    html("/", plainPage("Welcome", "<meta name=\"citation_issn\" content=\"1234-5679\">" + feedLink("/news.xml")));
    feed("/news.xml", "application/rss+xml", rss2(base(w), 3, false));
    LookupReport r = lookup(base(w) + "/");
    LookupReport.FeedView f = r.feeds().getFirst();
    assertThat(f.belongs()).containsEntry(old, FeedCheck.Belongs.NO_EVIDENCE);
    assertThat(f.recommended()).isFalse();
  }

  @Test
  void aFeedRedirectedIntoAnExcludedHostIsNotFollowed(WireMockRuntimeInfo w) {
    html("/", plainPage("Home", feedLink("/moved.xml")));
    stubFor(get(urlPathEqualTo("/moved.xml")).willReturn(aResponse().withStatus(301)
        .withHeader("Location", "http://localhost:" + w.getHttpPort() + "/feed.xml")));
    feed("/feed.xml", "application/rss+xml", rss2(base(w), 2, false));
    LookupReport r = service(Clock.systemUTC(), ExcludedHosts.of("localhost")).run(base(w) + "/",
        Instant.now().plusSeconds(90));
    assertThat(r.failed()).isNull();
    assertThat(r.feeds()).extracting(LookupReport.FeedView::problem).containsExactly(LookupReport.EXCLUDED_HOST);
    verify(1, getRequestedFor(urlPathEqualTo("/moved.xml")));
    verify(0, getRequestedFor(urlPathEqualTo("/feed.xml")));
    verify(0, getRequestedFor(urlPathEqualTo("/robots.txt")).withHeader("Host", containing("localhost")));
  }

  @Test
  void aThrottledFeedIsReportedWithoutRetryOrWait(WireMockRuntimeInfo w) {
    html("/", plainPage("Home", feedLink("/busy.xml")));
    stubFor(get(urlPathEqualTo("/busy.xml")).willReturn(aResponse().withStatus(503).withHeader("Retry-After", "120")));
    long start = System.nanoTime();
    LookupReport r = lookup(base(w) + "/");
    assertThat(Duration.ofNanos(System.nanoTime() - start)).isLessThan(Duration.ofSeconds(10));
    assertThat(r.failed()).isNull();
    assertThat(r.feeds()).extracting(LookupReport.FeedView::problem).containsExactly(LookupReport.SITE_UNAVAILABLE);
    verify(1, getRequestedFor(urlPathEqualTo("/busy.xml")));
    assertThat(sleeps).noneMatch(d -> d.compareTo(Duration.ofSeconds(1)) >= 0);
  }

  // ---- final fixes ----

  /** RSS 2.0 of a publisher: two items of each of two journals, by ISSN and journal name. */
  private static String publisherFeed(String channelLink) {
    StringBuilder b = new StringBuilder("<?xml version=\"1.0\"?><rss version=\"2.0\" "
        + "xmlns:prism=\"http://prismstandard.org/namespaces/basic/2.0/\"><channel><title>Publisher news</title><link>"
        + channelLink + "</link>");
    String[][] journals = {{"2345-6787", "Zeta"}, {"1234-5679", "Annals of Elsewhere"}};
    int n = 0;
    for (String[] j : journals) {
      for (int i = 1; i <= 2; i++) {
        n++;
        b.append("<item><title>Invented article number ").append(n).append(" of a publisher</title><link>")
            .append(channelLink).append("/a/").append(n).append("</link><guid>https://doi.org/10.9999/pub.").append(n)
            .append("</guid><prism:issn>").append(j[0]).append("</prism:issn><prism:publicationName>").append(j[1])
            .append("</prism:publicationName></item>");
      }
    }
    return b.append("</channel></rss>").toString();
  }

  @Test
  void aPublisherFeedIsNeverRecommended(WireMockRuntimeInfo w) {
    long zeta = journal("Zeta", "FOLLOWED", null, "2345-6787");
    html("/", plainPage("Zeta", "<meta name=\"citation_issn\" content=\"2345-6787\">" + feedLink("/all.xml")));
    feed("/all.xml", "application/rss+xml", publisherFeed(base(w)));
    LookupReport r = lookup(base(w) + "/");
    assertThat(r.matches().getFirst().sourceId()).isEqualTo(zeta);
    LookupReport.FeedView f = r.feeds().getFirst();
    assertThat(f.belongs()).containsEntry(zeta, FeedCheck.Belongs.YES);
    assertThat(f.multiJournal()).isTrue();
    assertThat(f.recommended()).isFalse();
  }
}

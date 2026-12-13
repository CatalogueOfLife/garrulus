package org.catalogueoflife.garrulus.indexer.lookup;

import static com.github.tomakehurst.wiremock.client.WireMock.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.github.tomakehurst.wiremock.junit5.WireMockRuntimeInfo;
import com.github.tomakehurst.wiremock.junit5.WireMockTest;
import java.time.Clock;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.catalogueoflife.garrulus.finder.api.FinderJson;
import org.catalogueoflife.garrulus.indexer.AbstractPostgresIT;
import org.catalogueoflife.garrulus.indexer.TestHttpClients;
import org.catalogueoflife.garrulus.indexer.harvest.HarvestOutage;
import org.catalogueoflife.garrulus.indexer.http.CrawlPolicy;
import org.catalogueoflife.garrulus.indexer.http.PoliteHttp;
import org.catalogueoflife.garrulus.indexer.http.TrustedAuthorities;
import org.catalogueoflife.garrulus.indexer.layer.feed.FeedCheck;
import org.catalogueoflife.garrulus.indexer.layer.feed.FeedTemplates;
import org.catalogueoflife.garrulus.indexer.registry.JournalPage;
import org.catalogueoflife.garrulus.indexer.task.ServiceOutageException;
import org.catalogueoflife.garrulus.store.crawl.CrawlHostMapper;
import org.catalogueoflife.garrulus.store.feed.FeedDiscovery;
import org.catalogueoflife.garrulus.store.feed.FeedDiscoveryMapper;
import org.catalogueoflife.garrulus.store.ident.WorkIdentifierMapper;
import org.catalogueoflife.garrulus.store.net.PublicHost;
import org.catalogueoflife.garrulus.store.registry.IssnLinkMapper;
import org.catalogueoflife.garrulus.store.route.SourceRoute;
import org.catalogueoflife.garrulus.store.route.SourceRouteMapper;
import org.catalogueoflife.garrulus.store.source.SourceMapper;
import org.catalogueoflife.garrulus.store.task.Task;
import org.catalogueoflife.garrulus.store.task.TaskPriority;
import org.catalogueoflife.garrulus.store.task.TaskQueue;
import org.catalogueoflife.garrulus.store.task.TaskState;
import org.catalogueoflife.garrulus.store.work.WorkMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.databind.JsonNode;

/** Feed discovery for one followed journal against a WireMock site on 127.0.0.1 that plays a public journal site. */
@WireMockTest
class DiscoverFeedsIT extends AbstractPostgresIT {

  private static final String GW = "/gateway/plugin/WebFeedGatewayPlugin/";
  private static final String ABSTRACT = "We describe an invented species of beetle from an invented valley, with notes "
      + "on its habitat, its diet and the colour of its wing covers, compared with two invented relatives.";

  @Autowired JdbcTemplate jdbc;
  @Autowired SourceMapper sources;
  @Autowired IssnLinkMapper issnLinks;
  @Autowired SourceRouteMapper routes;
  @Autowired WorkMapper works;
  @Autowired WorkIdentifierMapper identifiers;
  @Autowired CrawlHostMapper crawlHosts;
  @Autowired FeedDiscoveryMapper discoveries;
  @Autowired HarvestOutage outage;
  @Autowired TaskQueue queue;
  @Autowired Clock clock;

  /** Before and after: the sources with works this IT writes must not reach ITs that keep such sources. */
  @BeforeEach
  @AfterEach
  void clean() {
    jdbc.update("DELETE FROM task");
    jdbc.update("DELETE FROM work");
    jdbc.update("DELETE FROM source_feed_discovery");
    jdbc.update("DELETE FROM source_route");
    jdbc.update("DELETE FROM crawl_host");
    jdbc.update("UPDATE source SET continued_by = NULL");
    jdbc.update("DELETE FROM source");
  }

  // ---- wiring ----

  /** Production's policy: robots.txt and opt-outs obeyed; nothing is trusted; waits are recorded, not slept. */
  private PoliteHttp crawling() {
    return new PoliteHttp(TestHttpClients.production(), Map.of(), PoliteHttp.userAgent(), clock, d -> {},
        PoliteHttp.DEFAULT_MAX_RESPONSE_BYTES, new PublicHost(PublicHost.DNS, Set.of("127.0.0.1", "localhost")),
        TrustedAuthorities.NONE, new CrawlPolicy(crawlHosts, clock, Duration.ZERO, Map.of()));
  }

  private DiscoverFeedsHandler handler(boolean enabled, FeedTemplates templates, ExcludedHosts excluded) {
    PoliteHttp http = crawling();
    JournalPage page = new JournalPage(http, new PublicHost(PublicHost.DNS, Set.of("127.0.0.1", "localhost")));
    SiteLookupService service = new SiteLookupService(http, page, templates,
        new JournalMatcher(sources, issnLinks, routes, works), new FeedCheck(works, identifiers), routes, excluded,
        Clock.systemUTC());
    return new DiscoverFeedsHandler(sources, routes, discoveries, service, outage, clock, enabled);
  }

  private DiscoverFeedsHandler handler(boolean enabled) {
    return handler(enabled, FeedTemplates.parse(""), ExcludedHosts.of("zobodat.at"));
  }

  private DiscoverFeedsHandler handler() {
    return handler(false);
  }

  private static Task task(long sourceId, boolean auto) {
    return new Task(0, DiscoverFeedsHandler.TYPE, "{\"sourceId\":" + sourceId + ",\"auto\":" + auto + "}",
        TaskPriority.BACKFILL, TaskState.RUNNING, 1, null, null, null, null, null, null);
  }

  private void discover(long sourceId) {
    handler().handle(task(sourceId, false));
  }

  private long journal(String title, String tier, String homepage, boolean onboarded, String... issns) {
    return jdbc.queryForObject("INSERT INTO source (title, tier, origin, active, issns, homepage, onboarded_at) "
        + "VALUES (?, ?, 'MANUAL', true, ?::text[], ?, CASE WHEN ? THEN now() END) RETURNING id", Long.class, title,
        tier, "{" + String.join(",", issns) + "}", homepage, onboarded);
  }

  private void work(long sourceId, String title, String doi) {
    jdbc.update("INSERT INTO work (source_id, title, doi, origin) VALUES (?, ?, ?, 'LIVE')", sourceId, title, doi);
  }

  private void route(long sourceId, String url, String status) {
    jdbc.update("INSERT INTO source_route (source_id, layer, config, status, origin) VALUES (?, 'FEED', ?::jsonb, ?, "
        + "'ADMIN')", sourceId, "{\"url\":\"" + url + "\"}", status);
  }

  private List<SourceRoute> feedRoutes(long sourceId) {
    return routes.forSource(sourceId).stream().filter(r -> r.layer().equals("FEED")).toList();
  }

  private static String url(SourceRoute r) {
    return FinderJson.mapper().readTree(r.config()).path("url").asString();
  }

  private JsonNode candidates(FeedDiscovery d) {
    return FinderJson.mapper().readTree(d.candidatesJson());
  }

  private static void html(String path, String body) {
    stubFor(get(urlPathEqualTo(path)).willReturn(ok(body).withHeader("Content-Type", "text/html; charset=utf-8")));
  }

  private static void feed(String path, String body) {
    stubFor(get(urlPathEqualTo(path)).willReturn(ok(body).withHeader("Content-Type", "application/rss+xml")));
  }

  private static void robots(String body) {
    stubFor(get("/robots.txt").willReturn(ok(body).withHeader("Content-Type", "text/plain")));
  }

  private static String base(WireMockRuntimeInfo w) {
    return "http://127.0.0.1:" + w.getHttpPort();
  }

  // ---- fixtures (synthetic) ----

  private static String ojsPage(String journal) {
    return "<html><head><meta name=\"generator\" content=\"Open Journal Systems 3.3.0.8\">"
        + "<title>Bulletin of Examples</title>"
        + "<link rel=\"alternate\" type=\"application/atom+xml\" href=\"" + journal + GW + "atom\">"
        + "<link rel=\"alternate\" type=\"application/rdf+xml\" href=\"" + journal + GW + "rss\">"
        + "</head><body><h1>Bulletin of Examples</h1><p>ISSN 1234-5679</p></body></html>";
  }

  private static String title(int i) {
    return "Invented beetle number " + i + " from an invented valley";
  }

  /** RSS 1.0 titled "Bulletin of Examples", n items with DOIs 10.9999/bex.1 to n and abstracts. */
  private static String rss1(String journal, int n) {
    StringBuilder b = new StringBuilder("<?xml version=\"1.0\" encoding=\"utf-8\"?><rdf:RDF "
        + "xmlns:rdf=\"http://www.w3.org/1999/02/22-rdf-syntax-ns#\" xmlns=\"http://purl.org/rss/1.0/\" "
        + "xmlns:dc=\"http://purl.org/dc/elements/1.1/\" xmlns:prism=\"http://prismstandard.org/namespaces/basic/2.0/\">"
        + "<channel rdf:about=\"" + journal + GW + "rss\"><title>Bulletin of Examples</title><link>" + journal
        + "</link><description>Recent articles</description></channel>");
    for (int i = 1; i <= n; i++) {
      b.append("<item rdf:about=\"").append(journal).append("/article/view/").append(i).append("\"><title>")
          .append(title(i)).append("</title><link>").append(journal).append("/article/view/").append(i)
          .append("</link><description>").append(ABSTRACT).append("</description><dc:date>2026-11-2").append(i)
          .append("</dc:date><prism:doi>10.9999/bex.").append(i).append("</prism:doi></item>");
    }
    return b.append("</rdf:RDF>").toString();
  }

  /** Atom titled "Bulletin of Examples", the same n items without DOIs. */
  private static String atom(String journal, int n) {
    StringBuilder b = new StringBuilder("<?xml version=\"1.0\" encoding=\"utf-8\"?><feed "
        + "xmlns=\"http://www.w3.org/2005/Atom\"><title>Bulletin of Examples</title><id>" + journal + "</id>"
        + "<link rel=\"alternate\" href=\"" + journal + "\"/><updated>2026-11-25T00:00:00Z</updated>");
    for (int i = 1; i <= n; i++) {
      b.append("<entry><title>").append(title(i)).append("</title><id>").append(journal).append("/article/view/")
          .append(i).append("</id><link href=\"").append(journal).append("/article/view/").append(i)
          .append("\"/><summary>").append(ABSTRACT).append("</summary><updated>2026-11-2").append(i)
          .append("T00:00:00Z</updated></entry>");
    }
    return b.append("</feed>").toString();
  }

  /** RSS 2.0 titled "News": n society news items, no DOIs, no ISSNs, no journal names. */
  private static String news(String site, int n) {
    StringBuilder b = new StringBuilder("<?xml version=\"1.0\"?><rss version=\"2.0\"><channel><title>News</title>"
        + "<link>" + site + "</link>");
    for (int i = 1; i <= n; i++) {
      b.append("<item><title>Society meeting number ").append(i).append(" in the invented town hall</title>")
          .append("<link>").append(site).append("/news/").append(i).append("</link></item>");
    }
    return b.append("</channel></rss>").toString();
  }

  private static String plainPage(String title, String head) {
    return "<html><head><title>" + title + "</title>" + head + "</head><body><p>Welcome</p></body></html>";
  }

  private static String feedLink(String href) {
    return "<link rel=\"alternate\" type=\"application/rss+xml\" href=\"" + href + "\">";
  }

  /** An OJS journal site with an Atom and an RSS 1.0 feed of 5 items; RSS 1.0 carries the DOIs. */
  private static void ojsSite(WireMockRuntimeInfo w) {
    String journal = base(w) + "/index.php/bex";
    html("/index.php/bex", ojsPage(journal));
    feed("/index.php/bex" + GW + "atom", atom(journal, 5));
    feed("/index.php/bex" + GW + "rss", rss1(journal, 5));
  }

  // ---- tests ----

  @Test
  void feedWithEvidenceBecomesActiveRouteForOnboardedJournal(WireMockRuntimeInfo w) {
    ojsSite(w);
    long id = journal("Bulletin of Examples", "FOLLOWED", base(w) + "/index.php/bex", true, "1234-5679");
    for (int i = 1; i <= 5; i++) work(id, title(i), "10.9999/bex." + i);
    discover(id);

    List<SourceRoute> added = feedRoutes(id);
    assertThat(added).hasSize(1);
    SourceRoute r = added.getFirst();
    // both feeds belong (item rule); the one with DOIs wins
    assertThat(url(r)).isEqualTo(base(w) + "/index.php/bex" + GW + "rss");
    assertThat(FinderJson.mapper().readTree(r.config()).size()).isEqualTo(1); // {"url": …} exactly
    assertThat(r.status()).isEqualTo("ACTIVE");
    assertThat(r.origin()).isEqualTo("DISCOVERED");
    assertThat(r.verifiedAt()).isNotNull();

    FeedDiscovery d = discoveries.get(id);
    assertThat(d.outcome()).isEqualTo("ROUTE_ADDED");
    JsonNode c = candidates(d);
    assertThat(c.isArray()).isTrue();
    assertThat(c).hasSize(2);
    assertThat(c.get(0).path("belongs").path(String.valueOf(id)).asString()).isEqualTo("YES");
  }

  @Test
  void unonboardedJournalGetsVerifiedRoute(WireMockRuntimeInfo w) {
    ojsSite(w);
    // no works: the feed's title is the journal's (positive evidence)
    long id = journal("Bulletin of Examples", "FOLLOWED", base(w) + "/index.php/bex", false, "1234-5679");
    discover(id);
    List<SourceRoute> added = feedRoutes(id);
    assertThat(added).hasSize(1);
    assertThat(added.getFirst().status()).isEqualTo("VERIFIED");
    assertThat(added.getFirst().origin()).isEqualTo("DISCOVERED");
    assertThat(added.getFirst().verifiedAt()).isNotNull();
    assertThat(discoveries.get(id).outcome()).isEqualTo("ROUTE_ADDED");
  }

  @Test
  void noEvidenceIsUnconfirmedWithoutRoute(WireMockRuntimeInfo w) {
    html("/", plainPage("Welcome", feedLink("/news.xml")));
    feed("/news.xml", news(base(w), 4));
    long id = journal("Annals of Nowhere", "FOLLOWED", base(w) + "/", false, "1234-5679");
    discover(id);
    assertThat(feedRoutes(id)).isEmpty();
    FeedDiscovery d = discoveries.get(id);
    assertThat(d.outcome()).isEqualTo("UNCONFIRMED");
    JsonNode c = candidates(d);
    assertThat(c).hasSize(1);
    assertThat(c.get(0).path("url").asString()).isEqualTo(base(w) + "/news.xml");
    assertThat(c.get(0).path("belongs").path(String.valueOf(id)).asString()).isEqualTo("NO_EVIDENCE");
  }

  @Test
  void wordpressNewsFeedIsNotAdded(WireMockRuntimeInfo w) {
    html("/", plainPage("Society of Examples", "<meta name=\"generator\" content=\"WordPress 6.4.2\">"
        + feedLink(base(w) + "/feed/")));
    feed("/feed/", news(base(w), 6));
    long id = journal("Annals of Nowhere", "FOLLOWED", base(w) + "/", true, "1234-5679");
    for (int i = 1; i <= 5; i++) work(id, "A paper on invented moths number " + i, "10.9999/now." + i);
    discover(id);
    assertThat(feedRoutes(id)).isEmpty();
    FeedDiscovery d = discoveries.get(id);
    assertThat(d.outcome()).isEqualTo("NONE_BELONGS");
    assertThat(candidates(d).get(0).path("belongs").path(String.valueOf(id)).asString()).isEqualTo("NO");
  }

  @Test
  void existingRouteOfAnyStatusIsNeverReAdded(WireMockRuntimeInfo w) {
    ojsSite(w);
    String rss = base(w) + "/index.php/bex" + GW + "rss";
    long paused = journal("Bulletin of Examples", "FOLLOWED", base(w) + "/index.php/bex", true, "1234-5679");
    route(paused, rss, "PAUSED");
    long broken = journal("Bulletin of Examples", "FOLLOWED", base(w) + "/index.php/bex", true, "1234-5679");
    // the same URL in another written form (trailing slash): the normal form decides
    route(broken, rss + "/", "BROKEN");

    discover(paused);
    discover(broken);

    // neither that URL again, nor a second feed route (the Atom feed also belongs)
    assertThat(feedRoutes(paused)).singleElement().satisfies(r -> assertThat(r.status()).isEqualTo("PAUSED"));
    assertThat(feedRoutes(broken)).singleElement().satisfies(r -> assertThat(r.status()).isEqualTo("BROKEN"));
    assertThat(discoveries.get(paused).outcome()).isEqualTo("UNCONFIRMED");
    assertThat(discoveries.get(broken).outcome()).isEqualTo("UNCONFIRMED");
    assertThat(candidates(discoveries.get(paused))).hasSize(2);
  }

  @Test
  void autoTaskWithSwitchOffFetchesNothing(WireMockRuntimeInfo w) {
    ojsSite(w);
    long id = journal("Bulletin of Examples", "FOLLOWED", base(w) + "/index.php/bex", true, "1234-5679");
    handler(false).handle(task(id, true));
    verify(0, anyRequestedFor(anyUrl()));
    assertThat(discoveries.get(id)).isNull();
    assertThat(feedRoutes(id)).isEmpty();

    // switched on, the same task runs
    handler(true).handle(task(id, true));
    assertThat(discoveries.get(id).outcome()).isEqualTo("ROUTE_ADDED");
  }

  @Test
  void manualTaskRunsWithSwitchOff(WireMockRuntimeInfo w) {
    ojsSite(w);
    long id = journal("Bulletin of Examples", "FOLLOWED", base(w) + "/index.php/bex", true, "1234-5679");
    handler(false).handle(task(id, false));
    assertThat(discoveries.get(id).outcome()).isEqualTo("ROUTE_ADDED");
    assertThat(feedRoutes(id)).hasSize(1);
  }

  @Test
  void uncheckedTemplateNotUsed(WireMockRuntimeInfo w) {
    feed("/issn/1234-5679/rss", rss1(base(w) + "/j", 3));
    long id = journal("Bulletin of Examples", "FOLLOWED", null, true, "1234-5679");
    String row = "127.0.0.1\t" + base(w) + "/issn/{issn}/rss\t";

    handler(false, FeedTemplates.parse(row + "\tby ISSN\n"), ExcludedHosts.of("zobodat.at")).handle(task(id, false));
    verify(0, anyRequestedFor(anyUrl()));
    assertThat(discoveries.get(id).outcome()).isEqualTo("NO_HOMEPAGE");
    assertThat(feedRoutes(id)).isEmpty();

    // the same row checked: its host is the homepage's, so the journal is found by its ISSN
    jdbc.update("UPDATE source SET homepage = ? WHERE id = ?", base(w) + "/j", id);
    handler(false, FeedTemplates.parse(row + "2026-12-01\tby ISSN\n"), ExcludedHosts.of("zobodat.at"))
        .handle(task(id, false));
    assertThat(discoveries.get(id).outcome()).isEqualTo("ROUTE_ADDED");
    assertThat(feedRoutes(id)).singleElement().satisfies(r -> assertThat(url(r))
        .isEqualTo(base(w) + "/issn/1234-5679/rss"));
  }

  @Test
  void aJournalWithoutHomepageGetsNoFixedHostTemplate(WireMockRuntimeInfo w) {
    // R15: a checked Wiley-style row by ISSN is not asked for a journal without a homepage
    feed("/issn/1234-5679/rss", rss1(base(w) + "/j", 3));
    long id = journal("Bulletin of Examples", "FOLLOWED", null, true, "1234-5679");
    String row = "127.0.0.1\t" + base(w) + "/issn/{issn}/rss\t2026-12-01\tby ISSN\n";
    handler(false, FeedTemplates.parse(row), ExcludedHosts.of("zobodat.at")).handle(task(id, false));
    verify(0, anyRequestedFor(anyUrl()));
    assertThat(discoveries.get(id).outcome()).isEqualTo("NO_HOMEPAGE");
    assertThat(feedRoutes(id)).isEmpty();
    // a homepage on another host: the row's host does not match, nothing is asked there either
    jdbc.update("UPDATE source SET homepage = ? WHERE id = ?", "http://localhost:" + w.getHttpPort() + "/j", id);
    handler(false, FeedTemplates.parse(row), ExcludedHosts.of("zobodat.at")).handle(task(id, false));
    verify(0, anyRequestedFor(urlPathEqualTo("/issn/1234-5679/rss")));
    assertThat(feedRoutes(id)).isEmpty();
  }

  @Test
  void homepageRefusedIsRefused(WireMockRuntimeInfo w) {
    ojsSite(w);
    robots("User-agent: *\nDisallow: /index.php/\n");
    long id = journal("Bulletin of Examples", "FOLLOWED", base(w) + "/index.php/bex", true, "1234-5679");
    discover(id);
    assertThat(discoveries.get(id).outcome()).isEqualTo("REFUSED");
    assertThat(feedRoutes(id)).isEmpty();
    verify(0, getRequestedFor(urlPathMatching("/index\\.php/.*")));

    robots("User-agent: *\nContent-Signal: search=no\nAllow: /\n");
    jdbc.update("DELETE FROM crawl_host");
    discover(id);
    assertThat(discoveries.get(id).outcome()).isEqualTo("REFUSED");
    assertThat(feedRoutes(id)).isEmpty();
  }

  @Test
  void excludedHostNeverFetched(WireMockRuntimeInfo w) {
    ojsSite(w);
    long id = journal("Bulletin of Examples", "FOLLOWED", base(w) + "/index.php/bex", true, "1234-5679");
    // a checked template on the same host is not fetched either
    String row = "127.0.0.1\t" + base(w) + "/issn/{issn}/rss\t2026-12-01\tby ISSN\n";
    handler(false, FeedTemplates.parse(row), ExcludedHosts.of("127.0.0.1")).handle(task(id, false));
    verify(0, anyRequestedFor(anyUrl()));
    assertThat(discoveries.get(id).outcome()).isEqualTo("REFUSED");
    assertThat(feedRoutes(id)).isEmpty();
  }

  @Test
  void journalsDiscoveryIsNotForAreSkippedWithoutFetch(WireMockRuntimeInfo w) {
    ojsSite(w);
    String home = base(w) + "/index.php/bex";
    long candidate = journal("Bulletin of Examples", "CANDIDATE", home, false, "1234-5679");
    long inactive = journal("Bulletin of Examples", "FOLLOWED", home, true, "1234-5679");
    jdbc.update("UPDATE source SET active = false WHERE id = ?", inactive);
    long ceased = journal("Bulletin of Examples", "FOLLOWED", home, true, "1234-5679");
    jdbc.update("UPDATE source SET publication_status = 'CEASED', ceased_reason = 'STOPPED' WHERE id = ?", ceased);
    long hasFeed = journal("Bulletin of Examples", "FOLLOWED", home, true, "1234-5679");
    route(hasFeed, home + GW + "atom", "VERIFIED");
    for (long id : List.of(candidate, inactive, ceased, hasFeed)) {
      discover(id);
      assertThat(discoveries.get(id)).isNull();
    }
    discover(424242L); // gone (folded)
    verify(0, anyRequestedFor(anyUrl()));
    assertThat(feedRoutes(hasFeed)).hasSize(1);
  }

  @Test
  void homepageOutageDefersWithoutOutcome(WireMockRuntimeInfo w) {
    stubFor(get(urlPathEqualTo("/index.php/bex")).willReturn(aResponse().withStatus(503)));
    long id = journal("Bulletin of Examples", "FOLLOWED", base(w) + "/index.php/bex", true, "1234-5679");
    assertThatThrownBy(() -> discover(id)).isInstanceOf(ServiceOutageException.class);
    assertThat(discoveries.get(id)).isNull();

    // robots.txt that cannot be read is an outage too
    html("/index.php/bex", ojsPage(base(w) + "/index.php/bex"));
    jdbc.update("DELETE FROM crawl_host");
    stubFor(get("/robots.txt").willReturn(aResponse().withStatus(503)));
    assertThatThrownBy(() -> discover(id)).isInstanceOf(ServiceOutageException.class);
    assertThat(discoveries.get(id)).isNull();
  }

  @Test
  void aFeedThatIsDownIsRecordedAndTheOutcomeStands(WireMockRuntimeInfo w) {
    html("/", plainPage("Welcome", feedLink("/feed.xml")));
    stubFor(get(urlPathEqualTo("/feed.xml")).willReturn(aResponse().withStatus(503)));
    long id = journal("Annals of Nowhere", "FOLLOWED", base(w) + "/", true, "1234-5679");
    discover(id);
    FeedDiscovery d = discoveries.get(id);
    assertThat(d.outcome()).isEqualTo("NO_FEED");
    assertThat(candidates(d).get(0).path("problem").asString()).isEqualTo(LookupReport.SITE_UNAVAILABLE);
  }

  @Test
  void sweepEnqueuesBatchesAndContinues() {
    long a = journal("A", "FOLLOWED", null, true);
    long b = journal("B", "FOLLOWED", null, false);
    long c = journal("C", "FOLLOWED", null, true);
    journal("D", "CANDIDATE", null, false);
    long withFeed = journal("E", "FOLLOWED", null, true);
    route(withFeed, "https://e.example.org/feed", "ACTIVE");
    DiscoverFeedsAllHandler sweep = new DiscoverFeedsAllHandler(discoveries, queue);

    sweep.handle(new Task(0, DiscoverFeedsAllHandler.TYPE, "{\"afterId\":0,\"batch\":2}", TaskPriority.BACKFILL,
        TaskState.RUNNING, 1, null, null, null, null, null, null));
    assertThat(discoverTasks()).containsExactly(manual(a), manual(b));
    for (Map<String, Object> t : jdbc.queryForList("SELECT payload::text AS p, priority FROM task WHERE type = ?",
        DiscoverFeedsHandler.TYPE)) {
      assertThat(FinderJson.mapper().readTree((String) t.get("p")).path("auto").asBoolean(true)).isFalse();
      assertThat(((Number) t.get("priority")).intValue()).isEqualTo(TaskPriority.BACKFILL.code());
    }
    Map<String, Object> next = jdbc.queryForMap("SELECT payload::text AS p, priority FROM task WHERE type = ?",
        DiscoverFeedsAllHandler.TYPE);
    JsonNode p = FinderJson.mapper().readTree((String) next.get("p"));
    assertThat(p.path("afterId").asLong()).isEqualTo(b);
    assertThat(p.path("batch").asInt()).isEqualTo(2);
    assertThat(((Number) next.get("priority")).intValue()).isEqualTo(TaskPriority.BACKFILL.code());

    jdbc.update("DELETE FROM task WHERE type = ?", DiscoverFeedsAllHandler.TYPE);
    sweep.handle(new Task(0, DiscoverFeedsAllHandler.TYPE, p.toString(), TaskPriority.BACKFILL, TaskState.RUNNING, 1,
        null, null, null, null, null, null));
    assertThat(discoverTasks()).containsExactly(manual(a), manual(b), manual(c));
    // the last batch was short: the sweep ends
    assertThat(jdbc.queryForObject("SELECT count(*) FROM task WHERE type = ?", Long.class,
        DiscoverFeedsAllHandler.TYPE)).isZero();
  }

  @Test
  void sweepQueuedAtReprocessKeepsThatPriority() {
    long a = journal("A", "FOLLOWED", null, true);
    long b = journal("B", "FOLLOWED", null, true);
    new DiscoverFeedsAllHandler(discoveries, queue).handle(new Task(0, DiscoverFeedsAllHandler.TYPE,
        "{\"afterId\":0,\"batch\":1}", TaskPriority.REPROCESS, TaskState.RUNNING, 1, null, null, null, null, null, null));
    assertThat(discoverTasks()).containsExactly(manual(a));
    assertThat(jdbc.queryForList("SELECT DISTINCT priority FROM task WHERE type IN (?, ?)", Integer.class,
        DiscoverFeedsHandler.TYPE, DiscoverFeedsAllHandler.TYPE)).containsExactly(TaskPriority.REPROCESS.code());
    assertThat(b).isNotEqualTo(a);
  }

  private static String manual(long id) {
    return "discover-feeds:" + id + ":manual";
  }

  @Test
  void sweepIsNeverSwallowedByAQueuedAutomaticTask() {
    long a = journal("A", "FOLLOWED", null, true);
    // a promotion in web while discovery was switched off: an automatic task waits in the queue
    long auto = DiscoverFeedsHandler.enqueue(queue, a, true, TaskPriority.BACKFILL);
    new DiscoverFeedsAllHandler(discoveries, queue).handle(new Task(0, DiscoverFeedsAllHandler.TYPE,
        "{\"afterId\":0,\"batch\":200}", TaskPriority.BACKFILL, TaskState.RUNNING, 1, null, null, null, null, null,
        null));
    assertThat(discoverTasks()).containsExactly("discover-feeds:" + a, manual(a));
    assertThat(jdbc.queryForObject("SELECT payload->>'auto' FROM task WHERE type = ? AND id <> ?", String.class,
        DiscoverFeedsHandler.TYPE, auto)).isEqualTo("false");
  }

  @Test
  void aHomepageDownForThreeDaysEndsNoFeed(WireMockRuntimeInfo w) {
    stubFor(get(urlPathEqualTo("/index.php/bex")).willReturn(aResponse().withStatus(503)));
    long id = journal("Bulletin of Examples", "FOLLOWED", base(w) + "/index.php/bex", true, "1234-5679");
    Task young = new Task(0, DiscoverFeedsHandler.TYPE, "{\"sourceId\":" + id + ",\"auto\":false}",
        TaskPriority.BACKFILL, TaskState.RUNNING, 1, null, null, null, null, null,
        clock.instant().minus(Duration.ofDays(2)));
    assertThatThrownBy(() -> handler().handle(young)).isInstanceOf(ServiceOutageException.class);
    assertThat(discoveries.get(id)).isNull();

    Task old = new Task(0, DiscoverFeedsHandler.TYPE, "{\"sourceId\":" + id + ",\"auto\":false}",
        TaskPriority.BACKFILL, TaskState.RUNNING, 1, null, null, null, null, null,
        clock.instant().minus(Duration.ofDays(4)));
    handler().handle(old);
    assertThat(discoveries.get(id).outcome()).isEqualTo("NO_FEED");
    assertThat(feedRoutes(id)).isEmpty();
  }

  @Test
  void aFeedRouteAddedDuringTheFetchesIsRespected(WireMockRuntimeInfo w) {
    ojsSite(w);
    long id = journal("Bulletin of Examples", "FOLLOWED", base(w) + "/index.php/bex", true, "1234-5679");
    // the second read of the journal's routes (just before the insert) finds the route an admin added meanwhile
    SourceRouteMapper racing = org.mockito.Mockito.mock(SourceRouteMapper.class,
        org.mockito.AdditionalAnswers.delegatesTo(routes));
    java.util.concurrent.atomic.AtomicInteger reads = new java.util.concurrent.atomic.AtomicInteger();
    org.mockito.Mockito.doAnswer(i -> {
      if (reads.incrementAndGet() == 2) route(id, "https://elsewhere.example.org/feed", "PENDING");
      return routes.forSource(id);
    }).when(racing).forSource(id);
    PoliteHttp http = crawling();
    JournalPage page = new JournalPage(http, new PublicHost(PublicHost.DNS, Set.of("127.0.0.1", "localhost")));
    SiteLookupService service = new SiteLookupService(http, page, FeedTemplates.parse(""),
        new JournalMatcher(sources, issnLinks, routes, works), new FeedCheck(works, identifiers), routes,
        ExcludedHosts.of("zobodat.at"), Clock.systemUTC());
    new DiscoverFeedsHandler(sources, racing, discoveries, service, outage, clock, false).handle(task(id, false));

    assertThat(reads.get()).isEqualTo(2);
    assertThat(feedRoutes(id)).singleElement().satisfies(r -> assertThat(r.origin()).isEqualTo("ADMIN"));
    assertThat(discoveries.get(id).outcome()).isEqualTo("UNCONFIRMED");
  }

  private List<String> discoverTasks() {
    return jdbc.queryForList("SELECT dedup_key FROM task WHERE type = ? ORDER BY id",
        String.class, DiscoverFeedsHandler.TYPE);
  }

  @Test
  void discoverFeedsEndsDoneForAMergedJournal() {
    long survivor = journal("Survivor", "FOLLOWED", "https://survivor.example.org/", true, "1111-1119");
    long gone = org.catalogueoflife.garrulus.indexer.source.MergedSourceFixture.mergedInto(jdbc, survivor);
    discover(gone);
    assertThat(discoveries.get(gone)).isNull();
    assertThat(feedRoutes(survivor)).isEmpty();
  }
}

package org.catalogueoflife.garrulus.indexer.layer.feed;

import static com.github.tomakehurst.wiremock.client.WireMock.*;
import static org.assertj.core.api.Assertions.assertThat;

import com.github.tomakehurst.wiremock.junit5.WireMockRuntimeInfo;
import com.github.tomakehurst.wiremock.junit5.WireMockTest;
import java.io.IOException;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.catalogueoflife.garrulus.indexer.AbstractPostgresIT;
import org.catalogueoflife.garrulus.indexer.TestHttpClients;
import org.catalogueoflife.garrulus.indexer.content.LicencePolicy;
import org.catalogueoflife.garrulus.indexer.harvest.HarvestOutage;
import org.catalogueoflife.garrulus.indexer.http.CrawlPolicy;
import org.catalogueoflife.garrulus.indexer.http.PoliteHttp;
import org.catalogueoflife.garrulus.indexer.http.TrustedAuthorities;
import org.catalogueoflife.garrulus.indexer.layer.LayerHarvestHandler;
import org.catalogueoflife.garrulus.indexer.layer.LayerMode;
import org.catalogueoflife.garrulus.indexer.layer.LayerWriter;
import org.catalogueoflife.garrulus.indexer.route.RouteLifecycle;
import org.catalogueoflife.garrulus.store.content.TextLookupMapper;
import org.catalogueoflife.garrulus.store.crawl.CrawlHostMapper;
import org.catalogueoflife.garrulus.store.harvest.HarvestRunMapper;
import org.catalogueoflife.garrulus.store.ident.WorkIdentifierMapper;
import org.catalogueoflife.garrulus.store.layer.LayerUnmatchedTitleMapper;
import org.catalogueoflife.garrulus.store.net.PublicHost;
import org.catalogueoflife.garrulus.store.route.SourceRoute;
import org.catalogueoflife.garrulus.store.route.SourceRouteMapper;
import org.catalogueoflife.garrulus.store.source.SourceMapper;
import org.catalogueoflife.garrulus.store.task.Task;
import org.catalogueoflife.garrulus.store.task.TaskPriority;
import org.catalogueoflife.garrulus.store.task.TaskQueue;
import org.catalogueoflife.garrulus.store.work.WorkMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.env.MockEnvironment;

@WireMockTest
class FeedLayerIT extends AbstractPostgresIT {

  private static final String ABSTRACT = "We describe a made-up beetle from an imaginary valley and compare it with its "
      + "invented relatives, adding measurements, a table of characters and notes on the habitat of the species.";

  @Autowired LayerWriter writer;
  @Autowired TaskQueue queue;
  @Autowired HarvestRunMapper runs;
  @Autowired SourceRouteMapper routes;
  @Autowired SourceMapper sources;
  @Autowired WorkIdentifierMapper identifiers;
  @Autowired WorkMapper works;
  @Autowired TextLookupMapper lookups;
  @Autowired LicencePolicy licences;
  @Autowired HarvestOutage outage;
  @Autowired Clock clock;
  @Autowired JdbcTemplate jdbc;
  @Autowired RouteLifecycle lifecycle;
  @Autowired CrawlHostMapper crawlHosts;
  @Autowired LayerUnmatchedTitleMapper unmatched;

  long sourceId;
  long routeId;

  @BeforeEach
  void clean() {
    jdbc.update("DELETE FROM task");
    jdbc.update("DELETE FROM harvest_run");
    jdbc.update("DELETE FROM work");
    jdbc.update("DELETE FROM source_route");
    jdbc.update("DELETE FROM layer_unmatched_title");
    jdbc.update("DELETE FROM crawl_host");
    jdbc.update("DELETE FROM source");
    sourceId = source(true);
  }

  private long source(boolean onboarded) {
    return jdbc.queryForObject("INSERT INTO source (issn_l, title, tier, origin, onboarded_at) "
        + "VALUES ('1175-5326', 'Examplea Taxonomica', 'FOLLOWED', 'MANUAL', CASE WHEN ? THEN now() END) RETURNING id",
        Long.class, onboarded);
  }

  private void route(WireMockRuntimeInfo w, String status, String extra) {
    routeId = jdbc.queryForObject("INSERT INTO source_route (source_id, layer, config, status, origin) VALUES "
        + "(?, 'FEED', ?::jsonb, ?, 'ADMIN') RETURNING id", Long.class, sourceId,
        "{\"url\":\"" + w.getHttpBaseUrl() + "/feed.xml\"" + extra + "}", status);
  }

  private PoliteHttp plain() {
    return new PoliteHttp(TestHttpClients.production(), Map.of("localhost", Duration.ZERO), PoliteHttp.userAgent(),
        Clock.systemUTC(), d -> { });
  }

  /** Production's policy: robots.txt and opt-outs obeyed; 127.0.0.1 plays a public journal site. */
  private PoliteHttp crawling() {
    return new PoliteHttp(TestHttpClients.production(), Map.of(), PoliteHttp.userAgent(), clock, d -> { },
        PoliteHttp.DEFAULT_MAX_RESPONSE_BYTES, new PublicHost(PublicHost.DNS, Set.of("127.0.0.1")),
        TrustedAuthorities.NONE, new CrawlPolicy(crawlHosts, clock, Duration.ZERO, Map.of()));
  }

  private HarvestFeedHandler handler(PoliteHttp http, int pageBudget) {
    FeedLayer layer = new FeedLayer(http, routes, identifiers, works, lookups, licences, sources, unmatched, clock,
        pageBudget, 2000);
    return new HarvestFeedHandler(writer, queue, runs, routes, sources, outage, clock, new MockEnvironment(), layer,
        lifecycle);
  }

  private HarvestFeedHandler handler() {
    return handler(plain(), 50);
  }

  private void run(HarvestFeedHandler h, LayerMode mode) throws Exception {
    LocalDate from = LocalDate.of(2026, 11, 1);
    queue.enqueue(h.type(), LayerHarvestHandler.firstPayload("r" + routeId, routeId, List.of(sourceId), from, null,
        mode), TaskPriority.LIVE, "feed-test-" + System.nanoTime());
    for (List<Task> t = queue.claim(Set.of(h.type()), "test", 1); !t.isEmpty();
        t = queue.claim(Set.of(h.type()), "test", 1)) {
      h.handle(t.getFirst());
      queue.complete(t.getFirst().id(), t.getFirst().attempts());
    }
  }

  private void run(HarvestFeedHandler h) throws Exception {
    run(h, LayerMode.LIVE);
  }

  // ---- fixtures: invented feeds ----

  private static String rss(String... items) {
    return "<?xml version=\"1.0\" encoding=\"UTF-8\"?><rss version=\"2.0\" "
        + "xmlns:dc=\"http://purl.org/dc/elements/1.1/\" "
        + "xmlns:prism=\"http://prismstandard.org/namespaces/basic/2.0/\"><channel><title>Examplea Taxonomica</title>"
        + String.join("", items) + "</channel></rss>";
  }

  private static String item(String title, String link, String doi, String description, String date) {
    return "<item><title>" + title + "</title>" + (link == null ? "" : "<link>" + link + "</link>")
        + (description == null ? "" : "<description>" + description + "</description>")
        + (doi == null ? "" : "<prism:doi>" + doi + "</prism:doi>")
        + (date == null ? "" : "<dc:date>" + date + "</dc:date>") + "</item>";
  }

  private static String page(String doi, String date, String abs, String pdf) {
    return "<!DOCTYPE html><html><head><meta charset=\"utf-8\">"
        + (doi == null ? "" : "<meta name=\"citation_doi\" content=\"" + doi + "\">")
        + (date == null ? "" : "<meta name=\"citation_publication_date\" content=\"" + date + "\">")
        + (abs == null ? "" : "<meta name=\"citation_abstract\" content=\"&lt;p&gt;" + abs + "&lt;/p&gt;\">")
        + (pdf == null ? "" : "<meta name=\"citation_pdf_url\" content=\"" + pdf + "\">")
        + "</head><body>text</body></html>";
  }

  private static byte[] fixture(String name) throws IOException {
    try (var in = FeedLayerIT.class.getResourceAsStream("/feed/" + name)) {
      return in.readAllBytes();
    }
  }

  private void serveFeed(String body) {
    stubFor(get(urlPathEqualTo("/feed.xml")).willReturn(aResponse().withHeader("Content-Type", "application/rss+xml")
        .withBody(body)));
  }

  /** A work the other layers brought in; {@code abs} is its plain abstract (null for none). */
  private long work(String doi, String title, String abs, String url) {
    long id = jdbc.queryForObject("INSERT INTO work (doi, source_id, title, publication_date, year, origin, abstract) "
        + "VALUES (?, ?, ?, '2026-12-01', 2026, 'LIVE', ?) RETURNING id", Long.class, doi, sourceId, title, abs);
    if (doi != null) {
      jdbc.update("INSERT INTO work_identifier (work_id, scheme, value, first_layer) VALUES (?, 'DOI', ?, 'CROSSREF')",
          id, doi);
    }
    if (url != null) {
      jdbc.update("INSERT INTO work_identifier (work_id, scheme, value, first_layer) VALUES (?, 'URL', ?, 'OAI')", id,
          url);
    }
    return id;
  }

  private int count(String sql, Object... args) {
    return jdbc.queryForObject(sql, Integer.class, args);
  }

  // ---- tests ----

  @Test
  void firstRunStoresItemsWithAbstracts(WireMockRuntimeInfo w) throws Exception {
    route(w, "ACTIVE", "");
    stubFor(get(urlPathEqualTo("/feed.xml")).willReturn(aResponse().withHeader("Content-Type", "application/rdf+xml")
        .withHeader("ETag", "\"v1\"").withBody(fixture("ojs-rss1.xml"))));
    run(handler());

    assertThat(jdbc.queryForList("SELECT doi FROM work WHERE source_id = ? ORDER BY doi", String.class, sourceId))
        .containsExactly("10.5555/ez.12.3.1", "10.5555/ez.12.3.2"); // the editorial is skipped
    assertThat(jdbc.queryForObject("SELECT abstract_jats_source FROM work WHERE doi = '10.5555/ez.12.3.1'",
        String.class)).isEqualTo("FEED");
    assertThat(jdbc.queryForObject("SELECT abstract_jats FROM work WHERE doi = '10.5555/ez.12.3.1'", String.class))
        .contains("<jats:italic>Examplea nowherensis</jats:italic>");
    assertThat(count("SELECT count(*) FROM work_sighting WHERE layer = 'FEED'")).isEqualTo(2);
    assertThat(count("SELECT count(*) FROM work_identifier WHERE scheme = 'URL'")).isEqualTo(2);
    assertThat(runs.recent(1).getFirst().state()).isEqualTo("DONE");
    SourceRoute r = routes.get(routeId);
    assertThat(r.lastOk()).isNotNull();
    assertThat(routes.httpState(routeId).etag()).isEqualTo("\"v1\"");
    verify(0, getRequestedFor(urlPathMatching("/article/.*")));
  }

  @Test
  void secondRunSendsEtagAnd304ChangesNothing(WireMockRuntimeInfo w) throws Exception {
    route(w, "ACTIVE", "");
    stubFor(get(urlPathEqualTo("/feed.xml")).atPriority(5).willReturn(aResponse()
        .withHeader("Content-Type", "application/rdf+xml").withHeader("ETag", "\"v1\"")
        .withHeader("Last-Modified", "Tue, 08 Dec 2026 10:00:00 GMT").withBody(fixture("ojs-rss1.xml"))));
    stubFor(get(urlPathEqualTo("/feed.xml")).atPriority(1).withHeader("If-None-Match", equalTo("\"v1\""))
        .willReturn(aResponse().withStatus(304)));
    HarvestFeedHandler h = handler();
    run(h);
    java.time.Instant modified = jdbc.queryForObject("SELECT max(modified) FROM work", java.sql.Timestamp.class)
        .toInstant();
    int sightings = count("SELECT count(*) FROM work_sighting");
    run(h);

    verify(1, getRequestedFor(urlPathEqualTo("/feed.xml")).withHeader("If-None-Match", equalTo("\"v1\""))
        .withHeader("If-Modified-Since", equalTo("Tue, 08 Dec 2026 10:00:00 GMT")));
    assertThat(count("SELECT count(*) FROM work")).isEqualTo(2);
    assertThat(count("SELECT count(*) FROM work_sighting")).isEqualTo(sightings);
    assertThat(jdbc.queryForObject("SELECT max(modified) FROM work", java.sql.Timestamp.class).toInstant())
        .isEqualTo(modified);
    assertThat(runs.recent(1).getFirst().state()).isEqualTo("DONE");
    assertThat(routes.httpState(routeId).etag()).isEqualTo("\"v1\""); // kept
  }

  @Test
  void onboardingSendsNoConditionalHeadersAndActivatesTheRoute(WireMockRuntimeInfo w) throws Exception {
    sourceId = source(false); // not onboarded: the feed's first read onboards a journal without an OpenAlex id
    route(w, "VERIFIED", "");
    routes.setHttpState(routeId, "\"old\"", null);
    serveFeed(new String(fixture("ojs-rss1.xml")));
    run(handler(), LayerMode.ONBOARDING);

    verify(1, getRequestedFor(urlPathEqualTo("/feed.xml")).withoutHeader("If-None-Match"));
    assertThat(count("SELECT count(*) FROM work WHERE source_id = ?", sourceId)).isEqualTo(2);
    SourceRoute r = routes.get(routeId);
    assertThat(r.status()).isEqualTo("ACTIVE");
    assertThat(r.onboardedAt()).isNotNull();
    assertThat(sources.get(sourceId).onboardedAt()).isNotNull();
  }

  @Test
  void knownWorkWithoutAbstractGetsFeedAbstract(WireMockRuntimeInfo w) throws Exception {
    route(w, "ACTIVE", "");
    long id = work("10.5555/ez.12.3.1", "Notes on Examplea fictus and a new congener", null, null);
    serveFeed(new String(fixture("ojs-rss1.xml")));
    run(handler());

    assertThat(count("SELECT count(*) FROM work WHERE doi = '10.5555/ez.12.3.1'")).isEqualTo(1);
    assertThat(jdbc.queryForObject("SELECT abstract_jats FROM work WHERE id = ?", String.class, id))
        .contains("Examplea nowherensis");
    assertThat(jdbc.queryForObject("SELECT abstract_jats_source FROM work WHERE id = ?", String.class, id))
        .isEqualTo("FEED");
    assertThat(count("SELECT count(*) FROM work_sighting WHERE work_id = ? AND layer = 'FEED'", id)).isEqualTo(1);
  }

  @Test
  void knownWorkWithAbstractOnlySighted(WireMockRuntimeInfo w) throws Exception {
    route(w, "ACTIVE", "");
    long id = work("10.5555/ez.12.3.1", "Notes on Examplea fictus and a new congener", ABSTRACT, null);
    serveFeed(new String(fixture("ojs-rss1.xml")));
    run(handler());

    assertThat(jdbc.queryForObject("SELECT abstract FROM work WHERE id = ?", String.class, id)).isEqualTo(ABSTRACT);
    assertThat(jdbc.queryForObject("SELECT abstract_jats FROM work WHERE id = ?", String.class, id)).isNull();
    assertThat(count("SELECT count(*) FROM work_sighting WHERE work_id = ? AND layer = 'FEED'", id)).isEqualTo(1);
    verify(0, getRequestedFor(urlPathMatching("/article/.*")));
  }

  @Test
  void knownWorkIsFoundByItsUrlToo(WireMockRuntimeInfo w) throws Exception {
    route(w, "ACTIVE", "");
    String url = w.getHttpBaseUrl() + "/article/7";
    long id = work(null, "A study of the imaginary Zorbia", ABSTRACT, url);
    stubFor(get(urlPathEqualTo("/article/7")).willReturn(ok(page("10.7777/inv.7", "2026-12-01", null, null))));
    serveFeed(rss(item("A study of the imaginary Zorbia", url, null, null, "2026-12-02")));
    run(handler());

    assertThat(count("SELECT count(*) FROM work")).isEqualTo(1);
    assertThat(count("SELECT count(*) FROM work_sighting WHERE work_id = ? AND layer = 'FEED'", id)).isEqualTo(1);
    // a known work with an abstract and no DOI is not worth a page: the abstract is there
    verify(0, getRequestedFor(urlPathMatching("/article/.*")));
  }

  @Test
  void doiLessItemReadsArticlePage(WireMockRuntimeInfo w) throws Exception {
    route(w, "ACTIVE", "");
    String link = w.getHttpBaseUrl() + "/article/17";
    stubFor(get(urlPathEqualTo("/article/17")).willReturn(ok(page("https://doi.org/10.9999/JIE.2024.017", "2026/12/03",
        ABSTRACT, "/article/download/17/9"))));
    serveFeed(rss(item("Two invented beetles from an imaginary valley", link, null, null, "2026-12-08")));
    run(handler());

    verify(1, getRequestedFor(urlPathEqualTo("/article/17")));
    var row = jdbc.queryForMap("SELECT doi, publication_date::text AS d, abstract_jats, abstract_jats_source, "
        + "best_oa_url, license FROM work");
    assertThat(row.get("doi")).isEqualTo("10.9999/jie.2024.017");
    assertThat(row.get("d")).isEqualTo("2026-12-03"); // the page's own date
    assertThat((String) row.get("abstract_jats")).contains("imaginary valley");
    assertThat(row.get("abstract_jats_source")).isEqualTo("FEED");
    assertThat(row.get("best_oa_url")).isNull(); // no open licence: no PDF link
    assertThat(count("SELECT count(*) FROM work_identifier WHERE scheme = 'DOI'")).isEqualTo(1);
    assertThat(count("SELECT count(*) FROM work_identifier WHERE scheme = 'URL'")).isEqualTo(1);
    // and the page is not asked again for the work it found a DOI for
    run(handler());
    verify(1, getRequestedFor(urlPathEqualTo("/article/17")));
  }

  @Test
  void pdfLinkOfAnOpenLicenceBecomesBestOaUrl(WireMockRuntimeInfo w) throws Exception {
    route(w, "ACTIVE", "");
    String link = w.getHttpBaseUrl() + "/article/18";
    stubFor(get(urlPathEqualTo("/article/18")).willReturn(ok(page("10.9999/jie.2024.018", null, null,
        "/article/download/18/9"))));
    serveFeed("<?xml version=\"1.0\"?><rss version=\"2.0\" xmlns:dc=\"http://purl.org/dc/elements/1.1/\"><channel>"
        + "<title>T</title><item><title>An open beetle paper from the imaginary valley</title><link>" + link
        + "</link><dc:rights>https://creativecommons.org/licenses/by/4.0/</dc:rights><dc:date>2026-12-08</dc:date>"
        + "</item></channel></rss>");
    run(handler());

    var row = jdbc.queryForMap("SELECT best_oa_url, license FROM work");
    assertThat(row.get("license")).isEqualTo("cc-by");
    assertThat(row.get("best_oa_url")).isEqualTo(w.getHttpBaseUrl() + "/article/download/18/9");
  }

  @Test
  void feedPdfLinkAndPagePdfAreCandidatesWhateverTheLicence(WireMockRuntimeInfo w) throws Exception {
    route(w, "ACTIVE", "");
    String link = w.getHttpBaseUrl() + "/article/20";
    stubFor(get(urlPathEqualTo("/article/20")).willReturn(ok(page("10.9999/jie.2024.020", null, null,
        "/article/download/20/9"))));
    serveFeed("<?xml version=\"1.0\"?><rss version=\"2.0\"><channel><title>T</title><item>"
        + "<title>A closed beetle paper from the imaginary valley</title><link>" + link + "</link>"
        + "<enclosure url=\"" + w.getHttpBaseUrl() + "/files/20.pdf\" type=\"application/pdf\"/>"
        + "</item></channel></rss>");
    run(handler());

    // no open licence: best_oa_url stays empty, the links are candidates all the same
    assertThat(jdbc.queryForObject("SELECT best_oa_url FROM work", String.class)).isNull();
    assertThat(jdbc.queryForList("SELECT url || ' ' || origin || ' ' || coalesce(licence, '-') || ' ' || repository "
        + "FROM work_pdf_link ORDER BY url", String.class)).containsExactly(
        w.getHttpBaseUrl() + "/article/download/20/9 PAGE - false", w.getHttpBaseUrl() + "/files/20.pdf FEED - false");
  }

  @Test
  void pageOffForTheRouteReadsNothing(WireMockRuntimeInfo w) throws Exception {
    route(w, "ACTIVE", ",\"pages\":false");
    String link = w.getHttpBaseUrl() + "/article/19";
    serveFeed(rss(item("A beetle paper without any page reads", link, null, null, "2026-12-08")));
    run(handler());

    assertThat(count("SELECT count(*) FROM work")).isEqualTo(1);
    verify(0, getRequestedFor(urlPathMatching("/article/.*")));
  }

  private static String word(int n) {
    StringBuilder sb = new StringBuilder("Zq");
    for (char c : Integer.toString(n, 26).toCharArray()) sb.append((char) (c <= '9' ? 'a' + (c - '0') : 'a' + 10 + (c - 'a')));
    return sb.toString();
  }

  @Test
  void pageBudgetLimitsRequestsAndSecondRunAddsNoDuplicates(WireMockRuntimeInfo w) throws Exception {
    route(w, "ACTIVE", "");
    StringBuilder items = new StringBuilder();
    for (int n = 1; n <= 100; n++) {
      String link = w.getHttpBaseUrl() + "/article/" + n;
      items.append(item("Studies of the genus " + word(n) + " from the imaginary valley", link, null, null,
          "2026-12-08"));
      stubFor(get(urlPathEqualTo("/article/" + n)).willReturn(ok(page("10.7777/inv." + n, null, ABSTRACT, null))));
    }
    // the feed has validators and answers 304 to them: a poll that left pages unread must not send them
    stubFor(get(urlPathEqualTo("/feed.xml")).atPriority(5).willReturn(aResponse()
        .withHeader("Content-Type", "application/rss+xml").withHeader("ETag", "\"v1\"")
        .withBody(rss(items.toString()))));
    stubFor(get(urlPathEqualTo("/feed.xml")).atPriority(1).withHeader("If-None-Match", equalTo("\"v1\""))
        .willReturn(aResponse().withStatus(304)));
    HarvestFeedHandler h = handler(plain(), 50);
    run(h);

    verify(50, getRequestedFor(urlPathMatching("/article/.*")));
    assertThat(routes.httpState(routeId).etag()).isNull(); // 50 items still want their page
    assertThat(count("SELECT count(*) FROM work")).isEqualTo(100);
    assertThat(count("SELECT count(*) FROM work WHERE doi IS NOT NULL")).isEqualTo(50);

    run(h); // the feed is unchanged: the 50 items stored from the feed alone are enriched, nothing is doubled
    verify(100, getRequestedFor(urlPathMatching("/article/.*")));
    assertThat(count("SELECT count(*) FROM work")).isEqualTo(100);
    assertThat(count("SELECT count(*) FROM work WHERE doi IS NOT NULL")).isEqualTo(100);
    assertThat(count("SELECT count(*) FROM work_identifier WHERE scheme = 'URL'")).isEqualTo(100);

    assertThat(routes.httpState(routeId).etag()).isEqualTo("\"v1\""); // nothing is left to read

    run(h); // everything has its DOI now: the feed is answered 304
    verify(100, getRequestedFor(urlPathMatching("/article/.*")));
    verify(1, getRequestedFor(urlPathEqualTo("/feed.xml")).withHeader("If-None-Match", equalTo("\"v1\"")));
    assertThat(count("SELECT count(*) FROM work")).isEqualTo(100);
  }

  @Test
  void aPageThatGaveNothingIsNotAskedAgain(WireMockRuntimeInfo w) throws Exception {
    route(w, "ACTIVE", "");
    String link = w.getHttpBaseUrl() + "/article/20";
    stubFor(get(urlPathEqualTo("/article/20")).willReturn(ok(page(null, null, null, null))));
    serveFeed(rss(item("A beetle paper whose page says nothing", link, null, null, "2026-12-08")));
    HarvestFeedHandler h = handler();
    run(h);
    run(h);

    verify(1, getRequestedFor(urlPathEqualTo("/article/20")));
    assertThat(count("SELECT count(*) FROM work")).isEqualTo(1);
    assertThat(count("SELECT count(*) FROM text_lookup WHERE service = 'FEED_PAGE'")).isEqualTo(1);
  }

  @Test
  void sharedLinkStoredWithoutUrl(WireMockRuntimeInfo w) throws Exception {
    route(w, "ACTIVE", "");
    String issue = w.getHttpBaseUrl() + "/issue/12/3";
    serveFeed(rss(
        item("First paper about the imaginary Qorbia", issue, "10.5555/shared.1", ABSTRACT, "2026-12-08"),
        item("Second paper about the invented Wurzia", issue, "10.5555/shared.2", ABSTRACT, "2026-12-08"),
        item("Third paper with its own page about Plimbia", w.getHttpBaseUrl() + "/article/3", "10.5555/shared.3",
            ABSTRACT, "2026-12-08")));
    run(handler());

    assertThat(count("SELECT count(*) FROM work")).isEqualTo(3);
    assertThat(jdbc.queryForList("SELECT value FROM work_identifier WHERE scheme = 'URL'", String.class))
        .containsExactly(w.getHttpBaseUrl() + "/article/3");
    verify(0, getRequestedFor(urlPathMatching("/issue/.*")));
  }

  @Test
  void sharedLinkWithoutDoiIsSkippedAndReported(WireMockRuntimeInfo w) throws Exception {
    route(w, "ACTIVE", "");
    String issue = w.getHttpBaseUrl() + "/issue/12/3";
    stubFor(get(urlPathEqualTo("/feed.xml")).atPriority(5).willReturn(aResponse().withHeader("ETag", "\"v1\"")
        .withBody(rss(item("First paper about the imaginary Qorbia", issue, null, ABSTRACT, "2026-12-08"),
            item("Second paper about the invented Wurzia", issue, null, ABSTRACT, "2026-12-08")))));
    stubFor(get(urlPathEqualTo("/feed.xml")).atPriority(1).withHeader("If-None-Match", equalTo("\"v1\""))
        .willReturn(aResponse().withStatus(304)));
    HarvestFeedHandler h = handler();
    run(h);

    assertThat(count("SELECT count(*) FROM work")).isEqualTo(0); // nothing identifies them
    assertThat(runs.recent(1).getFirst().state()).isEqualTo("DONE");
    assertThat(routes.get(routeId).lastError()).isEqualTo("2 items share one link and have no DOI: not stored");
    run(h); // 304: the message stays
    assertThat(routes.get(routeId).lastError()).isEqualTo("2 items share one link and have no DOI: not stored");
    // a feed without such items clears it
    stubFor(get(urlPathEqualTo("/feed.xml")).atPriority(1).willReturn(aResponse().withBody(rss(
        item("First paper about the imaginary Qorbia", issue + "/1", null, ABSTRACT, "2026-12-08")))));
    run(h);
    assertThat(routes.get(routeId).lastError()).isNull();
    assertThat(count("SELECT count(*) FROM work")).isEqualTo(1);
  }

  @Test
  void sharedDoiIsDroppedFromItsItems(WireMockRuntimeInfo w) throws Exception {
    route(w, "ACTIVE", "");
    serveFeed(rss(
        item("Announcement of the new issue with a paper on Qorbia", w.getHttpBaseUrl() + "/post/1",
            "10.5555/cited.1", null, "2026-12-08"),
        item("Another post about the same cited paper on Qorbia", w.getHttpBaseUrl() + "/post/2", "10.5555/cited.1",
            null, "2026-12-08"),
        item("A paper with its own DOI about the invented Wurzia", w.getHttpBaseUrl() + "/post/3",
            "10.5555/own.1", ABSTRACT, "2026-12-08")));
    run(handler(plain(), 0));

    assertThat(jdbc.queryForList("SELECT doi FROM work WHERE doi IS NOT NULL", String.class))
        .containsExactly("10.5555/own.1");
    assertThat(count("SELECT count(*) FROM work")).isEqualTo(3);
    assertThat(count("SELECT count(*) FROM work_identifier WHERE value = '10.5555/cited.1'")).isEqualTo(0);
  }

  @Test
  void itemsBeforeTheFirstYearAreSkippedAndDatelessOnesKept(WireMockRuntimeInfo w) throws Exception {
    route(w, "ACTIVE", "");
    serveFeed(rss(
        item("An old paper about the imaginary Qorbia", w.getHttpBaseUrl() + "/article/old", "10.5555/old.1", ABSTRACT,
            "1998-05-01"),
        item("A paper without a date about the invented Wurzia", w.getHttpBaseUrl() + "/article/nodate",
            "10.5555/nodate.1", ABSTRACT, null)));
    run(handler());

    assertThat(jdbc.queryForList("SELECT doi FROM work", String.class)).containsExactly("10.5555/nodate.1");
  }

  @Test
  void htmlAnswerMarksRouteBroken(WireMockRuntimeInfo w) throws Exception {
    route(w, "ACTIVE", "");
    stubFor(get(urlPathEqualTo("/feed.xml")).willReturn(aResponse().withHeader("Content-Type", "text/html")
        .withBody(fixture("html-error-page.html"))));
    run(handler());

    SourceRoute r = routes.get(routeId);
    assertThat(r.status()).isEqualTo("BROKEN");
    assertThat(r.lastError()).contains("Not an RSS feed");
    assertThat(count("SELECT count(*) FROM work")).isEqualTo(0);
  }

  @Test
  void emptyFeedSetsLastErrorWithoutChangingStatus(WireMockRuntimeInfo w) throws Exception {
    route(w, "ACTIVE", "");
    stubFor(get(urlPathEqualTo("/feed.xml")).atPriority(5).willReturn(aResponse().withHeader("ETag", "\"e1\"")
        .withBody(rss())));
    stubFor(get(urlPathEqualTo("/feed.xml")).atPriority(1).withHeader("If-None-Match", equalTo("\"e1\""))
        .willReturn(aResponse().withStatus(304)));
    HarvestFeedHandler h = handler();
    run(h);

    SourceRoute r = routes.get(routeId);
    assertThat(r.status()).isEqualTo("ACTIVE");
    assertThat(r.lastError()).isEqualTo("feed has no items");
    assertThat(r.lastOk()).isNotNull();
    assertThat(runs.recent(1).getFirst().state()).isEqualTo("DONE");

    run(h); // the 304 keeps what the last answer said
    verify(1, getRequestedFor(urlPathEqualTo("/feed.xml")).withHeader("If-None-Match", equalTo("\"e1\"")));
    assertThat(routes.get(routeId).lastError()).isEqualTo("feed has no items");
    // a feed with items clears it
    stubFor(get(urlPathEqualTo("/feed.xml")).atPriority(1).willReturn(aResponse().withBody(new String(
        fixture("ojs-rss1.xml")))));
    run(h);
    assertThat(routes.get(routeId).lastError()).isNull();
  }

  @Test
  void backfillIsNoOp(WireMockRuntimeInfo w) throws Exception {
    route(w, "ACTIVE", "");
    serveFeed(new String(fixture("ojs-rss1.xml")));
    run(handler(), LayerMode.BACKFILL);

    verify(0, getRequestedFor(urlPathEqualTo("/feed.xml")));
    assertThat(count("SELECT count(*) FROM work")).isEqualTo(0);
    assertThat(routes.get(routeId).backfilledAt()).isNotNull();
    assertThat(runs.recent(1).getFirst().state()).isEqualTo("DONE");
  }

  @Test
  void robotsDisallowOfTheFeedMarksRouteBroken(WireMockRuntimeInfo w) throws Exception {
    routeId = jdbc.queryForObject("INSERT INTO source_route (source_id, layer, config, status, origin) VALUES "
        + "(?, 'FEED', ?::jsonb, 'ACTIVE', 'ADMIN') RETURNING id", Long.class, sourceId,
        "{\"url\":\"http://127.0.0.1:" + w.getHttpPort() + "/feed.xml\"}");
    serveFeed(new String(fixture("ojs-rss1.xml")));
    stubFor(get("/robots.txt").willReturn(ok("User-agent: *\nDisallow: /feed.xml\n").withHeader("Content-Type",
        "text/plain")));
    run(handler(crawling(), 50));

    SourceRoute r = routes.get(routeId);
    assertThat(r.status()).isEqualTo("BROKEN");
    assertThat(r.lastError()).contains("robots.txt");
    verify(0, getRequestedFor(urlPathEqualTo("/feed.xml")));
  }

  @Test
  void searchOptOutOfTheFeedIsRecorded(WireMockRuntimeInfo w) throws Exception {
    routeId = jdbc.queryForObject("INSERT INTO source_route (source_id, layer, config, status, origin) VALUES "
        + "(?, 'FEED', ?::jsonb, 'ACTIVE', 'ADMIN') RETURNING id", Long.class, sourceId,
        "{\"url\":\"http://127.0.0.1:" + w.getHttpPort() + "/feed.xml\"}");
    serveFeed(new String(fixture("ojs-rss1.xml")));
    stubFor(get("/robots.txt").willReturn(ok("User-agent: *\nContent-Signal: search=no\nAllow: /\n")
        .withHeader("Content-Type", "text/plain")));
    run(handler(crawling(), 50));

    SourceRoute r = routes.get(routeId);
    assertThat(r.status()).isEqualTo("BROKEN");
    assertThat(r.optOut()).isEqualTo("search=no");
  }

  @Test
  void robotsUnavailableDefersWithoutBreakingTheRoute(WireMockRuntimeInfo w) throws Exception {
    routeId = jdbc.queryForObject("INSERT INTO source_route (source_id, layer, config, status, origin) VALUES "
        + "(?, 'FEED', ?::jsonb, 'ACTIVE', 'ADMIN') RETURNING id", Long.class, sourceId,
        "{\"url\":\"http://127.0.0.1:" + w.getHttpPort() + "/feed.xml\"}");
    serveFeed(new String(fixture("ojs-rss1.xml")));
    stubFor(get("/robots.txt").willReturn(aResponse().withStatus(503)));
    HarvestFeedHandler h = handler(crawling(), 50);
    queue.enqueue(h.type(), LayerHarvestHandler.firstPayload("r" + routeId, routeId, List.of(sourceId),
        LocalDate.of(2026, 11, 1), null, LayerMode.LIVE), TaskPriority.LIVE, "feed-robots-503");
    Task t = queue.claim(Set.of(h.type()), "test", 1).getFirst();
    try {
      h.handle(t);
    } catch (RuntimeException expected) {
      // deferred as an outage: the dispatcher reschedules the task without using an attempt
    }
    assertThat(routes.get(routeId).status()).isEqualTo("ACTIVE");
    assertThat(count("SELECT count(*) FROM work")).isEqualTo(0);
  }

  @Test
  void articlePageRefusedByRobotsStoresTheItemFromTheFeedAlone(WireMockRuntimeInfo w) throws Exception {
    String base = "http://127.0.0.1:" + w.getHttpPort();
    routeId = jdbc.queryForObject("INSERT INTO source_route (source_id, layer, config, status, origin) VALUES "
        + "(?, 'FEED', ?::jsonb, 'ACTIVE', 'ADMIN') RETURNING id", Long.class, sourceId,
        "{\"url\":\"" + base + "/feed.xml\"}");
    stubFor(get("/robots.txt").willReturn(ok("User-agent: *\nDisallow: /article/\n").withHeader("Content-Type",
        "text/plain")));
    stubFor(get(urlPathEqualTo("/article/21")).willReturn(ok(page("10.9999/jie.2024.021", null, null, null))));
    serveFeed(rss(item("A beetle paper behind a robots rule", base + "/article/21", null, ABSTRACT, "2026-12-08")));
    run(handler(crawling(), 50));

    assertThat(routes.get(routeId).status()).isEqualTo("ACTIVE");
    assertThat(count("SELECT count(*) FROM work")).isEqualTo(1);
    assertThat(jdbc.queryForObject("SELECT doi FROM work", String.class)).isNull();
    verify(0, getRequestedFor(urlPathEqualTo("/article/21")));
  }

  @Test
  void pageDateIsNotUndoneByTheNextFeedRead(WireMockRuntimeInfo w) throws Exception {
    route(w, "ACTIVE", "");
    String link = w.getHttpBaseUrl() + "/article/30";
    stubFor(get(urlPathEqualTo("/article/30")).willReturn(ok(page("10.9999/jie.2024.030", "2026-12-03", ABSTRACT,
        null))));
    serveFeed(rss(item("A beetle paper whose feed date is later than its page", link, null, null, "2026-12-08")));
    HarvestFeedHandler h = handler();
    run(h);
    assertThat(jdbc.queryForObject("SELECT publication_date::text FROM work", String.class)).isEqualTo("2026-12-03");
    run(h); // the feed says 2026-12-08 again: a work that has a date keeps it
    assertThat(jdbc.queryForObject("SELECT publication_date::text FROM work", String.class)).isEqualTo("2026-12-03");
    assertThat(count("SELECT count(*) FROM work")).isEqualTo(1);
  }

  @Test
  void aKnownWorkWithoutDateTakesTheFeedDate(WireMockRuntimeInfo w) throws Exception {
    route(w, "ACTIVE", "");
    long id = jdbc.queryForObject("INSERT INTO work (doi, source_id, title, origin) VALUES "
        + "('10.5555/ez.12.3.1', ?, 'Notes on Examplea fictus and a new congener', 'LIVE') RETURNING id", Long.class,
        sourceId);
    jdbc.update("INSERT INTO work_identifier (work_id, scheme, value, first_layer) VALUES (?, 'DOI', "
        + "'10.5555/ez.12.3.1', 'CROSSREF')", id);
    serveFeed(new String(fixture("ojs-rss1.xml")));
    run(handler());
    assertThat(jdbc.queryForObject("SELECT publication_date::text FROM work WHERE id = ?", String.class, id))
        .isEqualTo("2026-12-09");
  }

  @Test
  void aPageDoiTwoItemsShareIsDropped(WireMockRuntimeInfo w) throws Exception {
    route(w, "ACTIVE", "");
    for (int n : new int[] {41, 42}) {
      stubFor(get(urlPathEqualTo("/article/" + n)).willReturn(ok(page("10.5555/issue.12", null, ABSTRACT, null))));
    }
    serveFeed(rss(item("A beetle paper about the imaginary Qorbia", w.getHttpBaseUrl() + "/article/41", null, null,
        "2026-12-08"), item("A second paper about the invented Wurzia", w.getHttpBaseUrl() + "/article/42", null,
            null, "2026-12-08")));
    run(handler());

    assertThat(count("SELECT count(*) FROM work")).isEqualTo(2);
    assertThat(count("SELECT count(*) FROM work WHERE doi IS NOT NULL")).isEqualTo(0);
    assertThat(count("SELECT count(*) FROM work_identifier WHERE scheme = 'DOI'")).isEqualTo(0);
  }

  @Test
  void aPageDoiAnotherItemCarriesIsDropped(WireMockRuntimeInfo w) throws Exception {
    route(w, "ACTIVE", "");
    stubFor(get(urlPathEqualTo("/article/43")).willReturn(ok(page("10.5555/own.43", null, null, null))));
    stubFor(get(urlPathEqualTo("/article/44")).willReturn(ok(page("10.5555/own.43", null, null, null))));
    serveFeed(rss(
        item("A beetle paper about the imaginary Qorbia", w.getHttpBaseUrl() + "/article/43", "10.5555/own.43",
            ABSTRACT, "2026-12-08"),
        item("A second paper about the invented Wurzia", w.getHttpBaseUrl() + "/article/44", null, null,
            "2026-12-08")));
    run(handler());

    assertThat(count("SELECT count(*) FROM work")).isEqualTo(2);
    assertThat(jdbc.queryForList("SELECT doi FROM work WHERE doi IS NOT NULL", String.class))
        .containsExactly("10.5555/own.43");
  }

  @Test
  void aPageDoiHeldByAnotherArticleOfTheJournalIsDropped(WireMockRuntimeInfo w) throws Exception {
    route(w, "ACTIVE", "");
    work("10.5555/issue.13", "The whole issue thirteen of the imaginary journal", ABSTRACT, null);
    stubFor(get(urlPathEqualTo("/article/45")).willReturn(ok(page("10.5555/issue.13", null, ABSTRACT, null))));
    serveFeed(rss(item("A beetle paper about the imaginary Qorbia", w.getHttpBaseUrl() + "/article/45", null, null,
        "2026-12-08")));
    run(handler());

    assertThat(count("SELECT count(*) FROM work")).isEqualTo(2); // it did not merge into the issue's work
    assertThat(count("SELECT count(*) FROM work WHERE doi = '10.5555/issue.13'")).isEqualTo(1);
  }

  @Test
  void aPageDoiHeldByAWorkWithAShortTitleIsDropped(WireMockRuntimeInfo w) throws Exception {
    route(w, "ACTIVE", "");
    work("10.5555/issue.14", "Whole issue fourteen", ABSTRACT, null); // both titles have no key (under 4 words)
    stubFor(get(urlPathEqualTo("/article/47")).willReturn(ok(page("10.5555/issue.14", null, ABSTRACT, null))));
    serveFeed(rss(item("Notes on beetles", w.getHttpBaseUrl() + "/article/47", null, null, "2026-12-08")));
    run(handler(plain(), 50));

    assertThat(count("SELECT count(*) FROM work")).isEqualTo(2); // no merge into the issue's work
    assertThat(count("SELECT count(*) FROM work WHERE doi = '10.5555/issue.14'")).isEqualTo(1);
  }

  @Test
  void aPageDoiOfTheSameArticleStoredByAnotherLayerIsKept(WireMockRuntimeInfo w) throws Exception {
    route(w, "ACTIVE", "");
    work("10.5555/same.1", "A beetle paper about the imaginary Qorbia", null, null);
    stubFor(get(urlPathEqualTo("/article/46")).willReturn(ok(page("10.5555/same.1", null, ABSTRACT, null))));
    serveFeed(rss(item("A beetle paper about the imaginary Qorbia", w.getHttpBaseUrl() + "/article/46", null, null,
        "2026-12-08")));
    run(handler());

    assertThat(count("SELECT count(*) FROM work")).isEqualTo(1); // same title: the DOI joins the two
    assertThat(jdbc.queryForObject("SELECT count(*) FROM work_identifier WHERE scheme = 'URL'", Integer.class))
        .isEqualTo(1);
  }

  @Test
  void aRetryablePageFailureEndsThePageReadsOfTheRun(WireMockRuntimeInfo w) throws Exception {
    route(w, "ACTIVE", "");
    stubFor(get(urlPathEqualTo("/article/51")).willReturn(aResponse().withStatus(503)));
    stubFor(get(urlPathEqualTo("/article/52")).willReturn(ok(page("10.5555/own.52", null, ABSTRACT, null))));
    stubFor(get(urlPathEqualTo("/feed.xml")).willReturn(aResponse().withHeader("Content-Type", "application/rss+xml")
        .withHeader("ETag", "\"v1\"").withBody(rss(
            item("A beetle paper about the imaginary Qorbia", w.getHttpBaseUrl() + "/article/51", null, null,
                "2026-12-08"),
            item("A second paper about the invented Wurzia", w.getHttpBaseUrl() + "/article/52", null, null,
                "2026-12-08")))));
    run(handler());

    // the site is down: one page read, not one per item
    verify(0, getRequestedFor(urlPathEqualTo("/article/52")));
    assertThat(findAll(getRequestedFor(urlPathEqualTo("/article/51")))).isNotEmpty();
    assertThat(count("SELECT count(*) FROM work")).isEqualTo(2); // both stored from the feed alone
    assertThat(count("SELECT count(*) FROM text_lookup WHERE service = 'FEED_PAGE'")).isZero(); // an outage: not remembered
    assertThat(routes.httpState(routeId).etag()).isNull(); // the next poll reads the feed again
  }

  @Test
  void aPageAbstractTwoPagesShareIsDropped(WireMockRuntimeInfo w) throws Exception {
    route(w, "ACTIVE", "");
    String tagline = "The journal of imaginary beetles publishes papers on invented species from every corner of a "
        + "made-up world, with keys, checklists and notes on their habitats, since the year of its founding.";
    stubFor(get(urlPathEqualTo("/article/61")).willReturn(ok(page("10.5555/own.61", null, tagline, null))));
    stubFor(get(urlPathEqualTo("/article/62")).willReturn(ok(page("10.5555/own.62", null, tagline, null))));
    stubFor(get(urlPathEqualTo("/article/63")).willReturn(ok(page("10.5555/own.63", null, ABSTRACT, null))));
    serveFeed(rss(
        item("A beetle paper about the imaginary Qorbia", w.getHttpBaseUrl() + "/article/61", null, null, "2026-12-08"),
        item("A second paper about the invented Wurzia", w.getHttpBaseUrl() + "/article/62", null, null, "2026-12-08"),
        item("A third paper about the made-up Plinkia", w.getHttpBaseUrl() + "/article/63", null, null,
            "2026-12-08")));
    run(handler());

    assertThat(count("SELECT count(*) FROM work WHERE doi IS NOT NULL")).isEqualTo(3);
    // the site's tagline on every page is no article's abstract; the third page's own abstract is
    assertThat(jdbc.queryForList("SELECT doi FROM work WHERE abstract_jats IS NOT NULL", String.class))
        .containsExactly("10.5555/own.63");
  }

  @Test
  void aRetitledDoiLessItemStaysOneWork(WireMockRuntimeInfo w) throws Exception {
    route(w, "ACTIVE", ",\"pages\":false");
    String link = w.getHttpBaseUrl() + "/article/71";
    HarvestFeedHandler h = handler();
    serveFeed(rss(item("A beetle paper about the imaginary Qorbia", link, null, ABSTRACT, "2026-12-08")));
    run(h);
    // the journal fixes a typo, then adds a subtitle: each changed feed is read again
    serveFeed(rss(item("A beetle paper about the imaginary Qorbea", link, null, ABSTRACT, "2026-12-08")));
    run(h);
    serveFeed(rss(item("A beetle paper about the imaginary Qorbia: a second look", link, null, ABSTRACT,
        "2026-12-08")));
    run(h);

    assertThat(count("SELECT count(*) FROM work")).isEqualTo(1);
    assertThat(count("SELECT count(*) FROM work_identifier WHERE scheme = 'URL'")).isEqualTo(1);
  }

  // ---- publisher feeds (scope multi, a route without a journal) ----

  private long journal(String title, String issn, String tier, boolean onboarded) {
    return jdbc.queryForObject("INSERT INTO source (issn_l, issns, title, tier, origin, onboarded_at) "
        + "VALUES (?, ARRAY[?]::text[], ?, ?, 'MANUAL', CASE WHEN ? THEN now() END) RETURNING id", Long.class, issn,
        issn, title, tier, onboarded);
  }

  /** The followed Examplea Taxonomica (the test's own journal), Beta Zoologica, and the not followed Gamma Candidate. */
  private long[] publisherJournals() {
    jdbc.update("UPDATE source SET issns = ARRAY['1175-5326']::text[] WHERE id = ?", sourceId);
    long beta = journal("Beta Zoologica", "0140-6736", "FOLLOWED", true);
    long gamma = journal("Gamma Candidate", "0028-0836", "CANDIDATE", false);
    return new long[] {sourceId, beta, gamma};
  }

  private void publisherRoute(WireMockRuntimeInfo w, String status) {
    routeId = jdbc.queryForObject("INSERT INTO source_route (source_id, layer, config, status, origin) VALUES "
        + "(NULL, 'FEED', ?::jsonb, ?, 'ADMIN') RETURNING id", Long.class,
        "{\"url\":\"" + w.getHttpBaseUrl() + "/feed.xml\",\"scope\":\"multi\"}", status);
  }

  private void runPublisher(HarvestFeedHandler h, LayerMode mode) throws Exception {
    LocalDate from = LocalDate.of(2026, 11, 1);
    queue.enqueue(h.type(), LayerHarvestHandler.firstPayload("r" + routeId, routeId, List.of(), from, null, mode),
        TaskPriority.LIVE, "feed-pub-test-" + System.nanoTime());
    for (List<Task> t = queue.claim(Set.of(h.type()), "test", 1); !t.isEmpty();
        t = queue.claim(Set.of(h.type()), "test", 1)) {
      h.handle(t.getFirst());
      queue.complete(t.getFirst().id(), t.getFirst().attempts());
    }
  }

  private static String pubItem(String title, String link, String doi, String issn, String journal) {
    return "<item><title>" + title + "</title><link>" + link + "</link>"
        + (doi == null ? "" : "<prism:doi>" + doi + "</prism:doi>")
        + (issn == null ? "" : "<prism:issn>" + issn + "</prism:issn>")
        + (journal == null ? "" : "<prism:publicationName>" + journal + "</prism:publicationName>")
        + "<dc:date>2026-12-08</dc:date></item>";
  }

  @Test
  void publisherFeedStoresOnlyFollowedJournalsItems(WireMockRuntimeInfo w) throws Exception {
    long[] j = publisherJournals();
    publisherRoute(w, "ACTIVE");
    serveFeed(new String(fixture("publisher-rss2.xml")));
    run0(handler());

    assertThat(jdbc.queryForList("SELECT doi || ' ' || source_id FROM work ORDER BY doi", String.class))
        .containsExactly("10.5555/pub.a.1 " + j[0], "10.5555/pub.a.2 " + j[0], "10.5555/pub.b.1 " + j[1]);
    assertThat(count("SELECT count(*) FROM work_sighting WHERE layer = 'FEED'")).isEqualTo(3);
    assertThat(count("SELECT count(*) FROM work_sighting WHERE layer = 'FEED' AND source_id = ?", j[1])).isEqualTo(1);
    // the known journal that is not followed is no discovery signal; the unknown one and the nameless item: the
    // unknown one only
    assertThat(jdbc.queryForList("SELECT item_key FROM layer_unmatched_title", String.class))
        .containsExactly("10.5555/pub.d.1");
    assertThat(runs.recent(1).getFirst().state()).isEqualTo("DONE");
    // the item of the journal that is not followed keeps no work; its journal is not touched
    assertThat(count("SELECT count(*) FROM work WHERE source_id = ?", j[2])).isZero();
  }

  /** The route's journal-less run with the standard handler; no source ids in the payload. */
  private void run0(HarvestFeedHandler h) throws Exception {
    runPublisher(h, LayerMode.LIVE);
  }

  @Test
  void unknownJournalItemsRecordedOnce(WireMockRuntimeInfo w) throws Exception {
    publisherJournals();
    publisherRoute(w, "ACTIVE");
    String body = rss(
        pubItem("The invented fungi of the Delta marshes", w.getHttpBaseUrl() + "/delta/1", "10.5555/pub.d.1",
            "1234-5679", "Delta Unknown Journal"),
        pubItem("Another delta paper", w.getHttpBaseUrl() + "/delta/2?utm_source=x", null, "1234-5679",
            "Delta Unknown Journal"),
        pubItem("An ISSN only paper", w.getHttpBaseUrl() + "/epsilon/1", "10.5555/pub.e.1", "0003-4185", null),
        pubItem("A paper of a journal of a citation", w.getHttpBaseUrl() + "/zeta/1", "10.5555/pub.z.1", null,
            "Zeta Journal 12 (3): 45-67"));
    serveFeed(body);
    HarvestFeedHandler h = handler(plain(), 0); // no page reads: the second delta item stays unread
    run0(h);
    run0(h); // the next poll: a 200 with the same items

    var rows = jdbc.queryForList("SELECT item_key, title_key, journal, issn FROM layer_unmatched_title ORDER BY item_key");
    assertThat(rows).hasSize(4);
    assertThat(rows.get(0).get("item_key")).isEqualTo("10.5555/pub.d.1");
    assertThat(rows.get(0)).containsEntry("title_key", "delta unknown journal").containsEntry("journal",
        "Delta Unknown Journal").containsEntry("issn", "1234-5679");
    assertThat(rows.get(1).get("item_key")).isEqualTo("10.5555/pub.e.1"); // ISSN only: the ISSN is its key and name
    assertThat(rows.get(1)).containsEntry("title_key", "0003-4185").containsEntry("journal", "0003-4185")
        .containsEntry("issn", "0003-4185");
    assertThat(rows.get(2).get("item_key")).isEqualTo("10.5555/pub.z.1");
    assertThat(rows.get(2)).containsEntry("title_key", "zeta journal").containsEntry("journal", "Zeta Journal");
    // the DOI-less item is keyed by its normalised URL (tracking parameter and scheme case removed)
    assertThat((String) rows.get(3).get("item_key")).startsWith("http").endsWith("/delta/2").doesNotContain("utm_");
    assertThat(count("SELECT count(*) FROM work")).isZero();
  }

  @Test
  void publisherFeedPageReadsUseTheRunsBudget(WireMockRuntimeInfo w) throws Exception {
    long[] j = publisherJournals();
    publisherRoute(w, "ACTIVE");
    String[][] items = {{"a1", "1175-5326", "Examplea Taxonomica"}, {"a2", "1175-5326", "Examplea Taxonomica"},
        {"a3", "1175-5326", "Examplea Taxonomica"}, {"b1", "0140-6736", "Beta Zoologica"},
        {"b2", "0140-6736", "Beta Zoologica"}, {"c1", "0028-0836", "Gamma Candidate"}};
    StringBuilder sb = new StringBuilder();
    for (String[] it : items) {
      String link = w.getHttpBaseUrl() + "/article/" + it[0];
      sb.append(pubItem("Studies of the genus " + it[0].toUpperCase() + " from the imaginary valley", link, null,
          it[1], it[2]));
      stubFor(get(urlPathEqualTo("/article/" + it[0])).willReturn(ok(page("10.7777/" + it[0], null, ABSTRACT, null))));
    }
    serveFeed(rss(sb.toString()));
    run0(handler(plain(), 3)); // one budget for the whole feed, not one per journal

    verify(3, getRequestedFor(urlPathMatching("/article/.*")));
    verify(0, getRequestedFor(urlPathEqualTo("/article/c1"))); // the journal that is not followed is never read
    assertThat(count("SELECT count(*) FROM work")).isEqualTo(5);
    assertThat(count("SELECT count(*) FROM work WHERE doi IS NOT NULL")).isEqualTo(3);
    assertThat(count("SELECT count(*) FROM work WHERE source_id = ?", j[0])).isEqualTo(3);
    assertThat(count("SELECT count(*) FROM work WHERE source_id = ?", j[1])).isEqualTo(2);
    assertThat(routes.httpState(routeId).etag()).isNull(); // two items still want their page
    run0(handler(plain(), 3)); // the rest on the next poll, nothing doubled
    assertThat(count("SELECT count(*) FROM work")).isEqualTo(5);
    assertThat(count("SELECT count(*) FROM work WHERE doi IS NOT NULL")).isEqualTo(5);
    assertThat(count("SELECT count(*) FROM text_lookup WHERE service = 'FEED_PAGE'")).isEqualTo(5);
  }

  @Test
  void publisherFeedRunMarksTheRouteOkOnly(WireMockRuntimeInfo w) throws Exception {
    publisherJournals();
    publisherRoute(w, "VERIFIED");
    serveFeed(new String(fixture("publisher-rss2.xml")));
    runPublisher(handler(), LayerMode.LIVE);
    runPublisher(handler(), LayerMode.ONBOARDING);

    SourceRoute r = routes.get(routeId);
    assertThat(r.lastOk()).isNotNull();
    assertThat(r.backfilledAt()).isNull();
    assertThat(r.status()).isEqualTo("VERIFIED"); // neither run, the onboarding one included, activates a publisher feed
    assertThat(count("SELECT count(*) FROM task WHERE type IN ('ONBOARD_SOURCE','ROUTE_BACKFILL','PROBE_EUROPEPMC',"
        + "'HARVEST_CROSSREF_HISTORY')")).isZero();
    assertThat(runs.recent(2)).allMatch(run -> "DONE".equals(run.state()));
  }

  @Test
  void aJournalRouteWithScopeMultiIsBroken(WireMockRuntimeInfo w) throws Exception {
    route(w, "ACTIVE", ",\"scope\":\"multi\"");
    serveFeed(new String(fixture("publisher-rss2.xml")));
    run(handler());

    assertThat(routes.get(routeId).status()).isEqualTo("BROKEN");
    assertThat(routes.get(routeId).lastError()).isEqualTo("a publisher feed belongs to no journal");
    assertThat(count("SELECT count(*) FROM work")).isZero();
  }

  @Test
  void aPublisherFeedAnswers304WithoutPlacing(WireMockRuntimeInfo w) throws Exception {
    publisherJournals();
    publisherRoute(w, "ACTIVE");
    stubFor(get(urlPathEqualTo("/feed.xml")).atPriority(5).willReturn(aResponse()
        .withHeader("Content-Type", "application/rss+xml").withHeader("ETag", "\"p1\"")
        .withBody(new String(fixture("publisher-rss2.xml")))));
    stubFor(get(urlPathEqualTo("/feed.xml")).atPriority(1).withHeader("If-None-Match", equalTo("\"p1\""))
        .willReturn(aResponse().withStatus(304)));
    HarvestFeedHandler h = handler();
    run0(h);
    assertThat(routes.httpState(routeId).etag()).isEqualTo("\"p1\"");
    int works = count("SELECT count(*) FROM work");
    run0(h);
    verify(1, getRequestedFor(urlPathEqualTo("/feed.xml")).withHeader("If-None-Match", equalTo("\"p1\"")));
    assertThat(count("SELECT count(*) FROM work")).isEqualTo(works);
    assertThat(count("SELECT count(*) FROM layer_unmatched_title")).isEqualTo(1);
  }
}

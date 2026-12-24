package org.catalogueoflife.garrulus.indexer.layer.jstage;

import static com.github.tomakehurst.wiremock.client.WireMock.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.github.tomakehurst.wiremock.client.WireMock;
import com.github.tomakehurst.wiremock.junit5.WireMockRuntimeInfo;
import com.github.tomakehurst.wiremock.junit5.WireMockTest;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.catalogueoflife.garrulus.indexer.AbstractPostgresIT;
import org.catalogueoflife.garrulus.indexer.TestHttpClients;
import org.catalogueoflife.garrulus.indexer.harvest.HarvestOutage;
import org.catalogueoflife.garrulus.indexer.http.CrawlPolicy;
import org.catalogueoflife.garrulus.indexer.http.PoliteHttp;
import org.catalogueoflife.garrulus.indexer.http.TrustedAuthorities;
import org.catalogueoflife.garrulus.indexer.layer.LayerHarvestHandler;
import org.catalogueoflife.garrulus.indexer.layer.LayerJob;
import org.catalogueoflife.garrulus.indexer.layer.LayerMode;
import org.catalogueoflife.garrulus.indexer.layer.LayerWriter;
import org.catalogueoflife.garrulus.indexer.layer.oai.OaiLayer;
import org.catalogueoflife.garrulus.indexer.route.RouteLifecycle;
import org.catalogueoflife.garrulus.indexer.route.VerifyRouteHandler;
import org.catalogueoflife.garrulus.indexer.task.NonRetryableTaskException;
import org.catalogueoflife.garrulus.store.content.TextLookupMapper;
import org.catalogueoflife.garrulus.store.crawl.CrawlHostMapper;
import org.catalogueoflife.garrulus.store.harvest.HarvestRunMapper;
import org.catalogueoflife.garrulus.store.ident.WorkIdentifierMapper;
import org.catalogueoflife.garrulus.store.net.PublicHost;
import org.catalogueoflife.garrulus.store.route.SourceRouteMapper;
import org.catalogueoflife.garrulus.store.source.SourceMapper;
import org.catalogueoflife.garrulus.store.task.Task;
import org.catalogueoflife.garrulus.store.task.TaskPriority;
import org.catalogueoflife.garrulus.store.task.TaskQueue;
import org.catalogueoflife.garrulus.store.task.TaskState;
import org.catalogueoflife.garrulus.store.work.Layer;
import org.catalogueoflife.garrulus.store.work.WorkMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.env.MockEnvironment;

/**
 * The API is the test server as {@code localhost} (a configured service: trusted, no robots.txt); the article pages
 * are the same server as {@code 127.0.0.1}, a public journal site under the crawling policy.
 */
@WireMockTest
class JStageLayerIT extends AbstractPostgresIT {

  private static final String ABSTRACT = "A made-up weevil from an imaginary valley is recorded from the island for the "
      + "first time. The female is described and figured, and its habitat, host plants and the invented measurements of "
      + "the specimens are given in a short table.";
  private static final String P1 = "/article/jjsystent/30/1/30_1/_article";
  private static final String P2 = "/article/venus/60/1/60_KJ00000001/_article";
  private static final String P3 = "/article/edaphologia/78/0/78_10/_article";

  @Autowired LayerWriter writer;
  @Autowired TaskQueue queue;
  @Autowired HarvestRunMapper runs;
  @Autowired SourceRouteMapper routes;
  @Autowired SourceMapper sources;
  @Autowired WorkMapper works;
  @Autowired WorkIdentifierMapper identifiers;
  @Autowired org.catalogueoflife.garrulus.indexer.layer.html.HtmlLayer htmlLayer;
  @Autowired org.catalogueoflife.garrulus.store.html.HtmlStateMapper htmlState;
  @Autowired TextLookupMapper lookups;
  @Autowired HarvestOutage outage;
  @Autowired Clock clock;
  @Autowired JdbcTemplate jdbc;
  @Autowired RouteLifecycle lifecycle;
  @Autowired OaiLayer oaiLayer;
  @Autowired CrawlHostMapper crawlHosts;

  long sourceId;
  long routeId;

  @BeforeEach
  void clean() {
    jdbc.update("DELETE FROM task");
    jdbc.update("DELETE FROM harvest_run");
    jdbc.update("DELETE FROM work");
    jdbc.update("DELETE FROM source_route");
    jdbc.update("DELETE FROM crawl_host");
    jdbc.update("DELETE FROM source");
    sourceId = jdbc.queryForObject("INSERT INTO source (issn_l, title, tier, origin, onboarded_at, active) "
        + "VALUES ('1341-1160', 'Japanese Journal of systematic Entomology', 'FOLLOWED', 'MANUAL', now(), true) "
        + "RETURNING id", Long.class);
  }

  private void route(String config) {
    routeId = jdbc.queryForObject("INSERT INTO source_route (source_id, layer, config, status, origin) VALUES "
        + "(?, 'JSTAGE', ?::jsonb, 'ACTIVE', 'ADMIN') RETURNING id", Long.class, sourceId, config);
  }

  private PoliteHttp http(WireMockRuntimeInfo w) {
    return new PoliteHttp(TestHttpClients.production(), Map.of(), PoliteHttp.userAgent(), clock, d -> { },
        PoliteHttp.DEFAULT_MAX_RESPONSE_BYTES, new PublicHost(PublicHost.DNS, Set.of("127.0.0.1", "localhost")),
        TrustedAuthorities.of(List.of(w.getHttpBaseUrl())), new CrawlPolicy(crawlHosts, clock, Duration.ZERO, Map.of()));
  }

  private JStageLayer layer(WireMockRuntimeInfo w, int budget) {
    return new JStageLayer(http(w), routes, identifiers, works, lookups, clock, w.getHttpBaseUrl(),
        "http://127.0.0.1:" + w.getHttpPort(), budget, 2000);
  }

  private HarvestJStageHandler handler(WireMockRuntimeInfo w, int budget) {
    return new HarvestJStageHandler(writer, queue, runs, routes, sources, outage, clock, new MockEnvironment(),
        layer(w, budget), lifecycle);
  }

  private void run(HarvestJStageHandler h) throws Exception {
    run(h, LayerMode.LIVE);
  }

  private void run(HarvestJStageHandler h, LayerMode mode) throws Exception {
    LocalDate from = LocalDate.of(2026, 11, 1);
    queue.enqueue(h.type(), LayerHarvestHandler.firstPayload("r" + routeId, routeId, List.of(sourceId), from, null,
        mode), TaskPriority.LIVE, "jstage-test-" + System.nanoTime());
    for (List<Task> t = queue.claim(Set.of(h.type()), "test", 1); !t.isEmpty();
        t = queue.claim(Set.of(h.type()), "test", 1)) {
      h.handle(t.getFirst());
      queue.complete(t.getFirst().id(), t.getFirst().attempts());
    }
  }

  private static void serveApi(String body) {
    stubFor(get(urlPathEqualTo("/searchapi/do")).willReturn(aResponse().withHeader("Content-Type", "application/xml")
        .withBody(body)));
  }

  private static String page(String abs, String language) {
    return "<!DOCTYPE html><html><head><meta charset=\"utf-8\">"
        + (language == null ? "" : "<meta name=\"citation_language\" content=\"" + language + "\" />")
        + (abs == null ? "" : "<meta name=\"abstract\" content=\"" + abs + "\" />")
        + "<meta name=\"citation_pdf_url\" content=\"https://www.jstage.jst.go.jp/article/x/_pdf\" />"
        + "</head><body>text</body></html>";
  }

  private long count(String sql) {
    return jdbc.queryForObject(sql, Long.class);
  }

  @Test
  void routeStoresEntriesAndReadsPages(WireMockRuntimeInfo w) throws Exception {
    route("{\"cdjournal\":\"jjsystent\"}");
    serveApi(JStageClientTest.fixture("js-entries.xml"));
    stubFor(get("/robots.txt").willReturn(ok(JStageClientTest.fixture("js-robots.txt")).withHeader("Content-Type",
        "text/plain")));
    stubFor(get(urlPathEqualTo(P1)).willReturn(ok(JStageClientTest.fixture("js-article-head.html"))
        .withHeader("Content-Type", "text/html")));
    stubFor(get(urlPathEqualTo(P2)).willReturn(ok(page(null, "en")).withHeader("Content-Type", "text/html")));
    stubFor(get(urlPathEqualTo(P3)).willReturn(aResponse().withStatus(404)));
    run(handler(w, 50));

    // a LIVE job asks for the year before its window too: December issues go online in January
    verify(1, getRequestedFor(urlPathEqualTo("/searchapi/do")).withQueryParam("cdjournal", equalTo("jjsystent"))
        .withQueryParam("pubyearfrom", equalTo("2025")).withQueryParam("start", equalTo("1"))
        .withQueryParam("count", equalTo("100")));
    // one read per entry, and never a PDF (robots.txt disallows them and nothing links them)
    verify(1, getRequestedFor(urlPathEqualTo(P1)));
    verify(1, getRequestedFor(urlPathEqualTo(P2)));
    verify(1, getRequestedFor(urlPathEqualTo(P3)));
    verify(0, getRequestedFor(urlPathMatching(".*_pdf.*")));

    assertThat(count("SELECT count(*) FROM work WHERE source_id = " + sourceId)).isEqualTo(3);
    Map<String, Object> row = jdbc.queryForMap("SELECT title, year, publication_date::text AS d, abstract_jats_source, "
        + "meta_layer, language, best_oa_url, license FROM work WHERE doi = '10.69343/jjsystent.30.1_1'");
    assertThat(row).containsEntry("year", 2024).containsEntry("d", "2024-07-15")
        .containsEntry("abstract_jats_source", "JSTAGE").containsEntry("meta_layer", "JSTAGE")
        .containsEntry("language", "en").containsEntry("best_oa_url", null).containsEntry("license", null);
    assertThat(jdbc.queryForObject("SELECT abstract_jats FROM work WHERE doi = '10.69343/jjsystent.30.1_1'",
        String.class)).contains("A made-up weevil from an imaginary valley");
    assertThat(jdbc.queryForList("SELECT scheme || ':' || value FROM work_identifier WHERE scheme = 'JSTAGE' "
        + "ORDER BY value", String.class)).containsExactly("JSTAGE:edaphologia/78/0/78_10",
        "JSTAGE:jjsystent/30/1/30_1", "JSTAGE:venus/60/1/60_KJ00000001");
    assertThat(count("SELECT count(*) FROM work_identifier WHERE scheme = 'URL'")).isEqualTo(3);
    // the Japanese title of the venus article is a version of it, a parallel one (its page declares English)
    assertThat(jdbc.queryForObject("SELECT count(*) FROM work_text WHERE lang = 'ja' AND field = 'TITLE' "
        + "AND kind = 'PARALLEL'", Long.class)).isEqualTo(1);
    // each page read is remembered: found for the first, not for the page without an abstract or the missing one
    assertThat(jdbc.queryForList("SELECT w.doi || ':' || t.found FROM text_lookup t JOIN work w ON w.id = t.work_id "
        + "WHERE t.service = 'JSTAGE_PAGE' ORDER BY w.doi", String.class)).containsExactly(
        "10.18941/venusjjm.60.1_1:false", "10.20695/edaphologia.78.0_10:false", "10.69343/jjsystent.30.1_1:true");
    assertThat(runs.recent(1).getFirst().state()).isEqualTo("DONE");
    assertThat(routes.get(routeId).lastOk()).isNotNull();
  }

  @Test
  void pageBudgetLimitsReads(WireMockRuntimeInfo w) throws Exception {
    route("{\"cdjournal\":\"jjsystent\"}");
    serveApi(JStageClientTest.fixture("js-entries.xml"));
    for (String p : List.of(P1, P2, P3)) stubFor(get(urlPathEqualTo(p)).willReturn(ok(page(null, "en"))
        .withHeader("Content-Type", "text/html")));
    HarvestJStageHandler h = handler(w, 2);
    run(h);

    verify(1, getRequestedFor(urlPathEqualTo(P1)));
    verify(1, getRequestedFor(urlPathEqualTo(P2)));
    verify(0, getRequestedFor(urlPathEqualTo(P3)));
    assertThat(count("SELECT count(*) FROM work")).isEqualTo(3); // the third is stored from the API alone
    assertThat(count("SELECT count(*) FROM text_lookup WHERE service = 'JSTAGE_PAGE'")).isEqualTo(2);

    run(h); // the same answer again: the third is read, the first two (looked at within 180 days) are not
    verify(1, getRequestedFor(urlPathEqualTo(P1)));
    verify(1, getRequestedFor(urlPathEqualTo(P2)));
    verify(1, getRequestedFor(urlPathEqualTo(P3)));
    assertThat(count("SELECT count(*) FROM work")).isEqualTo(3);
    assertThat(count("SELECT count(*) FROM text_lookup WHERE service = 'JSTAGE_PAGE'")).isEqualTo(3);

    run(h); // nothing is left to read
    verify(1, getRequestedFor(urlPathEqualTo(P3)));
    verify(3, getRequestedFor(urlPathEqualTo("/searchapi/do")));
  }

  /** A feed of {@code n} entries of one journal, {@code first}.. as of the page at {@code start}, total {@code total}. */
  private static String apiPage(int total, int start, int from, int to) {
    StringBuilder sb = new StringBuilder("<?xml version=\"1.0\" encoding=\"UTF-8\"?><feed xmlns=\"http://www.w3.org/2005/Atom\" "
        + "xmlns:prism=\"http://prismstandard.org/namespaces/basic/2.0/\" "
        + "xmlns:opensearch=\"http://a9.com/-/spec/opensearch/1.1/\"><result><status>0</status><message/></result>"
        + "<opensearch:totalResults>" + total + "</opensearch:totalResults><opensearch:startIndex>" + start
        + "</opensearch:startIndex>");
    for (int n = from; n <= to; n++) {
      String link = "https://www.jstage.jst.go.jp/article/jjsystent/31/1/31_" + n + "/_article";
      sb.append("<entry><article_title><en>Imaginary studies of the invented genus Qorbia, part ").append(n)
          .append("</en><ja/></article_title><article_link><en>").append(link).append("</en><ja>").append(link)
          .append("/-char/ja/</ja></article_link><author><en><name>A. Author</name></en><ja/></author>"
              + "<cdjournal>jjsystent</cdjournal><prism:volume>31</prism:volume><prism:number>1</prism:number>"
              + "<prism:startingPage>").append(n).append("</prism:startingPage><prism:endingPage>").append(n)
          .append("</prism:endingPage><pubyear>2026</pubyear><prism:doi>10.69343/jjsystent.31.1_").append(n)
          .append("</prism:doi></entry>");
    }
    return sb.append("</feed>").toString();
  }

  @Test
  void anAbstractTwoPagesShareIsDropped(WireMockRuntimeInfo w) throws Exception {
    route("{\"cdjournal\":\"jjsystent\"}");
    serveApi(JStageClientTest.fixture("js-entries.xml"));
    stubFor(get(urlPathEqualTo(P1)).willReturn(ok(page(ABSTRACT, "en")).withHeader("Content-Type", "text/html")));
    stubFor(get(urlPathEqualTo(P2)).willReturn(ok(page(ABSTRACT, "en")).withHeader("Content-Type", "text/html")));
    stubFor(get(urlPathEqualTo(P3)).willReturn(ok(page(ABSTRACT + " Another one.", "ja"))
        .withHeader("Content-Type", "text/html")));
    run(handler(w, 50));

    assertThat(count("SELECT count(*) FROM work")).isEqualTo(3);
    assertThat(count("SELECT count(*) FROM work WHERE abstract_jats IS NOT NULL")).isEqualTo(1);
    assertThat(jdbc.queryForObject("SELECT doi FROM work WHERE abstract_jats IS NOT NULL", String.class))
        .isEqualTo("10.20695/edaphologia.78.0_10");
  }

  @Test
  void aPageOutageEndsThePageReadsAcrossThePagesOfTheJob(WireMockRuntimeInfo w) throws Exception {
    route("{\"cdjournal\":\"jjsystent\"}");
    stubFor(get(urlPathEqualTo("/searchapi/do")).withQueryParam("start", equalTo("1")).willReturn(aResponse()
        .withBody(apiPage(130, 1, 1, 100))));
    stubFor(get(urlPathEqualTo("/searchapi/do")).withQueryParam("start", equalTo("101")).willReturn(aResponse()
        .withBody(apiPage(130, 101, 101, 130))));
    stubFor(get(urlPathMatching("/article/jjsystent/31/1/.*")).willReturn(aResponse().withStatus(503)));
    run(handler(w, 500));

    assertThat(count("SELECT count(*) FROM work")).isEqualTo(130);
    verify(2, getRequestedFor(urlPathEqualTo("/searchapi/do")));
    // the first page's first read met the outage: no other article page of either API page is asked for
    assertThat(findAll(getRequestedFor(urlPathMatching("/article/jjsystent/31/1/.*"))).size()).isLessThan(5);
    assertThat(count("SELECT count(*) FROM text_lookup WHERE service = 'JSTAGE_PAGE'")).isZero();
  }

  @Test
  void pageBudgetIsOnePerJobAcrossItsPages(WireMockRuntimeInfo w) throws Exception {
    route("{\"cdjournal\":\"jjsystent\"}");
    stubFor(get(urlPathEqualTo("/searchapi/do")).withQueryParam("start", equalTo("1")).willReturn(aResponse()
        .withBody(apiPage(130, 1, 1, 100))));
    stubFor(get(urlPathEqualTo("/searchapi/do")).withQueryParam("start", equalTo("101")).willReturn(aResponse()
        .withBody(apiPage(130, 101, 101, 130))));
    for (int n = 1; n <= 130; n++) { // every article has its own abstract: a shared one is a site's tagline
      stubFor(get(urlPathEqualTo("/article/jjsystent/31/1/31_" + n + "/_article")).willReturn(
          ok(page(ABSTRACT + " Specimen number " + n + ".", "en")).withHeader("Content-Type", "text/html")));
    }
    run(handler(w, 105));

    assertThat(count("SELECT count(*) FROM work")).isEqualTo(130);
    verify(2, getRequestedFor(urlPathEqualTo("/searchapi/do")));
    verify(105, getRequestedFor(urlPathMatching("/article/jjsystent/31/1/.*"))); // 100 on page 1, 5 on page 2
    assertThat(count("SELECT count(*) FROM work WHERE abstract_jats IS NOT NULL")).isEqualTo(105);
    // the reads of the first page were remembered once its works were stored, not only at the end of the job
    assertThat(count("SELECT count(*) FROM text_lookup WHERE service = 'JSTAGE_PAGE'")).isEqualTo(105);
    assertThat(runs.recent(1).getFirst().state()).isEqualTo("DONE");
  }

  private void serveVenusAsJapanese() throws Exception {
    serveApi(JStageClientTest.fixture("js-entries.xml"));
    stubFor(get(urlPathEqualTo(P1)).willReturn(ok(page(null, "en")).withHeader("Content-Type", "text/html")));
    stubFor(get(urlPathEqualTo(P2)).willReturn(ok(page(null, "ja")).withHeader("Content-Type", "text/html")));
    stubFor(get(urlPathEqualTo(P3)).willReturn(ok(page(null, "ja")).withHeader("Content-Type", "text/html")));
  }

  private List<String> venusJapaneseTitles() {
    return jdbc.queryForList("SELECT t.kind FROM work_text t JOIN work w ON w.id = t.work_id "
        + "WHERE w.doi = '10.18941/venusjjm.60.1_1' AND t.field = 'TITLE' AND t.lang = 'ja'", String.class);
  }

  @Test
  void aJapaneseTitleIsOneRowWhenAPageReadJobIsFollowedByAnApiOnlyJob(WireMockRuntimeInfo w) throws Exception {
    route("{\"cdjournal\":\"jjsystent\"}");
    serveVenusAsJapanese();
    run(handler(w, 50)); // the page declares ja: the Japanese title is the ORIGINAL
    assertThat(venusJapaneseTitles()).containsExactly("ORIGINAL");
    jdbc.update("DELETE FROM text_lookup");
    run(handler(w, 0)); // the API alone again: its Japanese title would be a PARALLEL one
    assertThat(venusJapaneseTitles()).containsExactly("ORIGINAL");
  }

  @Test
  void aJapaneseTitleIsOneRowWhenAnApiOnlyJobIsFollowedByAPageReadJob(WireMockRuntimeInfo w) throws Exception {
    route("{\"cdjournal\":\"jjsystent\"}");
    serveVenusAsJapanese();
    run(handler(w, 0));
    assertThat(venusJapaneseTitles()).containsExactly("PARALLEL");
    run(handler(w, 50));
    assertThat(venusJapaneseTitles()).containsExactly("ORIGINAL");
  }

  @Test
  void aBackfillReadsEveryPageOfAnApiPageOverTheBudget(WireMockRuntimeInfo w) throws Exception {
    route("{\"cdjournal\":\"jjsystent\"}");
    stubFor(get(urlPathEqualTo("/searchapi/do")).withQueryParam("start", equalTo("1")).willReturn(aResponse()
        .withBody(apiPage(130, 1, 1, 100))));
    stubFor(get(urlPathEqualTo("/searchapi/do")).withQueryParam("start", equalTo("101")).willReturn(aResponse()
        .withBody(apiPage(130, 101, 101, 130))));
    for (int n = 1; n <= 130; n++) {
      stubFor(get(urlPathEqualTo("/article/jjsystent/31/1/31_" + n + "/_article")).willReturn(
          ok(page(ABSTRACT + " Specimen number " + n + ".", "en")).withHeader("Content-Type", "text/html")));
    }
    run(handler(w, 5), LayerMode.BACKFILL); // a budget of 5 per job would read 5 pages in all

    assertThat(count("SELECT count(*) FROM work")).isEqualTo(130);
    verify(2, getRequestedFor(urlPathEqualTo("/searchapi/do")));
    verify(130, getRequestedFor(urlPathMatching("/article/jjsystent/31/1/.*")));
    assertThat(count("SELECT count(*) FROM work WHERE abstract_jats IS NOT NULL")).isEqualTo(130);
    assertThat(runs.recent(1).getFirst().state()).isEqualTo("DONE");
  }

  @Test
  void aBackfillStillStopsItsPageReadsAfterAnOutage(WireMockRuntimeInfo w) throws Exception {
    route("{\"cdjournal\":\"jjsystent\"}");
    stubFor(get(urlPathEqualTo("/searchapi/do")).withQueryParam("start", equalTo("1")).willReturn(aResponse()
        .withBody(apiPage(130, 1, 1, 100))));
    stubFor(get(urlPathEqualTo("/searchapi/do")).withQueryParam("start", equalTo("101")).willReturn(aResponse()
        .withBody(apiPage(130, 101, 101, 130))));
    stubFor(get(urlPathMatching("/article/jjsystent/31/1/.*")).willReturn(aResponse().withStatus(503)));
    run(handler(w, 5), LayerMode.BACKFILL);

    assertThat(count("SELECT count(*) FROM work")).isEqualTo(130);
    assertThat(findAll(getRequestedFor(urlPathMatching("/article/jjsystent/31/1/.*"))).size()).isLessThan(5);
  }

  @Test
  void knownWorkWithAbstractReadsNoPage(WireMockRuntimeInfo w) throws Exception {
    route("{\"cdjournal\":\"jjsystent\"}");
    long id = jdbc.queryForObject("INSERT INTO work (doi, source_id, title, year, origin, abstract) VALUES "
        + "('10.69343/jjsystent.30.1_1', ?, 'A New Record of Carponinus castaneus Notsu, 2013', 2024, 'LIVE', "
        + "'An abstract Crossref had.') RETURNING id", Long.class, sourceId);
    jdbc.update("INSERT INTO work_identifier (work_id, scheme, value, first_layer) VALUES "
        + "(?, 'DOI', '10.69343/jjsystent.30.1_1', 'CROSSREF')", id);
    serveApi(JStageClientTest.fixture("js-entries.xml"));
    for (String p : List.of(P1, P2, P3)) stubFor(get(urlPathEqualTo(p)).willReturn(ok(page(ABSTRACT, "en"))
        .withHeader("Content-Type", "text/html")));
    run(handler(w, 50));

    verify(0, getRequestedFor(urlPathEqualTo(P1))); // the work has its abstract
    verify(1, getRequestedFor(urlPathEqualTo(P2)));
    verify(1, getRequestedFor(urlPathEqualTo(P3)));
    assertThat(count("SELECT count(*) FROM work")).isEqualTo(3); // the known one is joined by its DOI, not doubled
    assertThat(jdbc.queryForObject("SELECT abstract FROM work WHERE id = ?", String.class, id))
        .isEqualTo("An abstract Crossref had.");
    // and the J-STAGE sighting joined it: it now has its J-STAGE id
    assertThat(count("SELECT count(*) FROM work_identifier WHERE work_id = " + id + " AND scheme = 'JSTAGE'"))
        .isEqualTo(1);
  }

  @Test
  void aKnownWorkWithoutAnAbstractGetsOneFromItsPage(WireMockRuntimeInfo w) throws Exception {
    route("{\"cdjournal\":\"jjsystent\"}");
    long id = jdbc.queryForObject("INSERT INTO work (doi, source_id, title, year, origin) VALUES "
        + "('10.69343/jjsystent.30.1_1', ?, 'A New Record of Carponinus castaneus Notsu, 2013', 2024, 'LIVE') "
        + "RETURNING id", Long.class, sourceId);
    jdbc.update("INSERT INTO work_identifier (work_id, scheme, value, first_layer) VALUES "
        + "(?, 'DOI', '10.69343/jjsystent.30.1_1', 'CROSSREF')", id);
    serveApi(JStageClientTest.fixture("js-entries.xml"));
    stubFor(get(urlPathEqualTo(P1)).willReturn(ok(page(ABSTRACT, "en")).withHeader("Content-Type", "text/html")));
    stubFor(get(urlPathEqualTo(P2)).willReturn(ok(page(null, "en")).withHeader("Content-Type", "text/html")));
    stubFor(get(urlPathEqualTo(P3)).willReturn(ok(page(null, "ja")).withHeader("Content-Type", "text/html")));
    run(handler(w, 50));

    verify(1, getRequestedFor(urlPathEqualTo(P1)));
    assertThat(jdbc.queryForObject("SELECT abstract_jats_source FROM work WHERE id = ?", String.class, id))
        .isEqualTo("JSTAGE");
    assertThat(jdbc.queryForObject("SELECT found FROM text_lookup WHERE work_id = ? AND service = 'JSTAGE_PAGE'",
        Boolean.class, id)).isTrue();
  }

  @Test
  void refusedPageStoresTheEntryFromTheApiAlone(WireMockRuntimeInfo w) throws Exception {
    route("{\"cdjournal\":\"jjsystent\"}");
    serveApi(JStageClientTest.fixture("js-entries.xml"));
    stubFor(get("/robots.txt").willReturn(ok("User-agent: *\nDisallow: /article/\n").withHeader("Content-Type",
        "text/plain")));
    stubFor(get(urlPathEqualTo(P1)).willReturn(ok(page(ABSTRACT, "en"))));
    run(handler(w, 50));

    assertThat(routes.get(routeId).status()).isEqualTo("ACTIVE"); // a page the policy refuses never breaks the route
    assertThat(count("SELECT count(*) FROM work")).isEqualTo(3);
    assertThat(count("SELECT count(*) FROM work WHERE abstract_jats IS NOT NULL")).isZero();
    verify(0, getRequestedFor(urlPathMatching("/article/.*")));
    assertThat(runs.recent(1).getFirst().state()).isEqualTo("DONE");
  }

  @Test
  void aPageOutageEndsThePageReadsOfTheRun(WireMockRuntimeInfo w) throws Exception {
    route("{\"cdjournal\":\"jjsystent\"}");
    serveApi(JStageClientTest.fixture("js-entries.xml"));
    stubFor(get(urlPathEqualTo(P1)).willReturn(aResponse().withStatus(503)));
    stubFor(get(urlPathEqualTo(P2)).willReturn(ok(page(ABSTRACT, "en"))));
    run(handler(w, 50));

    verify(0, getRequestedFor(urlPathEqualTo(P2))); // the site is down: not one request per entry
    assertThat(findAll(getRequestedFor(urlPathEqualTo(P1)))).isNotEmpty();
    assertThat(count("SELECT count(*) FROM work")).isEqualTo(3);
    assertThat(count("SELECT count(*) FROM text_lookup WHERE service = 'JSTAGE_PAGE'")).isZero(); // read again next run
  }

  @Test
  void entriesBeforeTheFirstYearAndAfterTheJobsEndAreNotStored(WireMockRuntimeInfo w) throws Exception {
    route("{\"cdjournal\":\"jjsystent\"}");
    serveApi(JStageClientTest.fixture("js-entries.xml").replace("<pubyear>2005</pubyear>",
        "<pubyear>1967</pubyear>")); // 2024, 2001 and 1967
    for (String p : List.of(P1, P2, P3)) stubFor(get(urlPathEqualTo(p)).willReturn(ok(page(null, "en"))));
    JStageLayer layer = new JStageLayer(http(w), routes, identifiers, works, lookups, clock, w.getHttpBaseUrl(),
        "http://127.0.0.1:" + w.getHttpPort(), 50, 2000);
    LayerJob job = new LayerJob(Layer.JSTAGE, "r" + routeId, routeId, List.of(sourceId), LocalDate.of(1990, 1, 1),
        LocalDate.of(2023, 12, 31), LayerMode.BACKFILL, 1);
    var page = layer.page(job, null);

    // pubyearfrom is the job's year, but never before garrulus.first-year
    verify(1, getRequestedFor(urlPathEqualTo("/searchapi/do")).withQueryParam("pubyearfrom", equalTo("2000")));
    assertThat(page.works()).extracting(hw -> hw.work().year()).containsExactly((short) 2001);
    assertThat(page.skipped()).isEqualTo(2);
    verify(0, getRequestedFor(urlPathEqualTo(P1))); // after the job's end: no page read for it
    verify(0, getRequestedFor(urlPathEqualTo(P3))); // before the first year too
    verify(1, getRequestedFor(urlPathEqualTo(P2)));
  }

  private VerifyRouteHandler verifier(WireMockRuntimeInfo w) {
    return new VerifyRouteHandler(http(w), routes, sources, oaiLayer, outage, queue, clock, new MockEnvironment(), works, identifiers,
        htmlLayer, htmlState, w.getHttpBaseUrl(), w.getHttpBaseUrl(), w.getHttpBaseUrl(), w.getHttpBaseUrl());
  }

  private void verifyRoute(WireMockRuntimeInfo w) {
    verifier(w).handle(new Task(0, VerifyRouteHandler.TYPE, "{\"routeId\":" + routeId + "}", TaskPriority.LIVE,
        TaskState.RUNNING, 1, null, null, null, null, null, null));
  }

  /** ERR_001 for any request that has a year, the entries for the all-years one. */
  private static void serveYearlessJournal(String entries, String err) {
    stubFor(get(urlPathEqualTo("/searchapi/do")).atPriority(2).willReturn(aResponse()
        .withHeader("Content-Type", "application/xml").withBody(err)));
    stubFor(get(urlPathEqualTo("/searchapi/do")).atPriority(1).withQueryParam("pubyearfrom", absent())
        .willReturn(aResponse().withHeader("Content-Type", "application/xml").withBody(entries)));
  }

  @Test
  void unknownCdjournalFailsVerification(WireMockRuntimeInfo w) throws Exception {
    route("{\"cdjournal\":\"bnmnsa\"}");
    serveApi(JStageClientTest.fixture("js-err001.xml"));
    verifyRoute(w);

    assertThat(routes.get(routeId).status()).isEqualTo("BROKEN");
    assertThat(routes.get(routeId).lastError()).isEqualTo("unknown J-STAGE journal code bnmnsa");
    // and a harvest of it fails for good instead of storing an empty page: the year page, then the all-years probe
    WireMock.reset();
    serveApi(JStageClientTest.fixture("js-err001.xml"));
    jdbc.update("UPDATE source_route SET status = 'ACTIVE' WHERE id = ?", routeId);
    HarvestJStageHandler h = handler(w, 50);
    assertThatThrownBy(() -> run(h)).isInstanceOf(NonRetryableTaskException.class)
        .hasMessage("unknown J-STAGE journal code bnmnsa");
    verify(2, getRequestedFor(urlPathEqualTo("/searchapi/do")));
    verify(1, getRequestedFor(urlPathEqualTo("/searchapi/do")).withQueryParam("pubyearfrom", absent())
        .withQueryParam("count", equalTo("1")));
    assertThat(routes.get(routeId).status()).isEqualTo("BROKEN");
    assertThat(count("SELECT count(*) FROM work")).isZero();
  }

  @Test
  void aKnownJournalWithoutEntriesThisYearEndsDoneAndStaysActive(WireMockRuntimeInfo w) throws Exception {
    route("{\"cdjournal\":\"jjsystent\"}");
    serveYearlessJournal(JStageClientTest.fixture("js-entries.xml"), JStageClientTest.fixture("js-err001.xml"));
    run(handler(w, 50));

    // the year page (ERR_001) and the probe over all years: no more
    verify(2, getRequestedFor(urlPathEqualTo("/searchapi/do")));
    verify(1, getRequestedFor(urlPathEqualTo("/searchapi/do")).withQueryParam("pubyearfrom", equalTo("2025")));
    verify(0, getRequestedFor(urlPathMatching("/article/.*")));
    assertThat(routes.get(routeId).status()).isEqualTo("ACTIVE");
    assertThat(routes.get(routeId).lastError()).isNull();
    assertThat(count("SELECT count(*) FROM work")).isZero();
    assertThat(runs.recent(1).getFirst().state()).isEqualTo("DONE");
  }

  @Test
  void anotherErrorStatusIsAnOrdinaryFailure(WireMockRuntimeInfo w) throws Exception {
    route("{\"cdjournal\":\"jjsystent\"}");
    serveApi(JStageClientTest.fixture("js-err001.xml").replace("ERR_001", "ERR_014"));
    HarvestJStageHandler h = handler(w, 50);
    assertThatThrownBy(() -> run(h)).isNotInstanceOf(NonRetryableTaskException.class)
        .isInstanceOf(IllegalStateException.class).hasMessageContaining("ERR_014");
    verify(1, getRequestedFor(urlPathEqualTo("/searchapi/do"))); // no probe
    assertThat(routes.get(routeId).status()).isEqualTo("ACTIVE");
  }

  @Test
  void aKnownEnglishWorkWithBothTitlesIsNotMadeJapanese(WireMockRuntimeInfo w) throws Exception {
    route("{\"cdjournal\":\"jjsystent\"}");
    long id = jdbc.queryForObject("INSERT INTO work (doi, source_id, title, year, origin, abstract) VALUES "
        + "('10.18941/venusjjm.60.1_1', ?, 'Reallocation of Teinostoma (Calceolata) pusillum to the Genus Neritilia "
        + "(Neritopsina : Neritiliidae)', 2001, 'LIVE', 'An abstract Crossref had.') RETURNING id", Long.class, sourceId);
    jdbc.update("INSERT INTO work_identifier (work_id, scheme, value, first_layer) VALUES "
        + "(?, 'DOI', '10.18941/venusjjm.60.1_1', 'CROSSREF')", id);
    serveApi(JStageClientTest.fixture("js-entries.xml"));
    for (String p : List.of(P1, P3)) stubFor(get(urlPathEqualTo(p)).willReturn(ok(page(null, "en"))
        .withHeader("Content-Type", "text/html")));
    run(handler(w, 50));

    verify(0, getRequestedFor(urlPathEqualTo(P2))); // it has an abstract: its page (and language) is not read
    assertThat(jdbc.queryForList("SELECT kind FROM work_text WHERE work_id = ? AND field = 'TITLE' AND lang = 'ja'",
        String.class, id)).containsExactly("PARALLEL");
    String language = jdbc.queryForObject("SELECT language FROM work WHERE id = ?", String.class, id);
    assertThat(language).isNotEqualTo("ja");
  }

  @Test
  void aRouteNeedsAValidJournalCode(WireMockRuntimeInfo w) {
    route("{\"cdjournal\":\"Venus&x=1\"}");
    LayerJob job = new LayerJob(Layer.JSTAGE, "r" + routeId, routeId, List.of(sourceId), LocalDate.of(2026, 1, 1), null,
        LayerMode.LIVE, 1);
    assertThatThrownBy(() -> layer(w, 50).page(job, null)).isInstanceOf(NonRetryableTaskException.class)
        .hasMessageContaining("journal code");
    verifyRoute(w);
    assertThat(routes.get(routeId).status()).isEqualTo("BROKEN");
    verify(0, getRequestedFor(anyUrl()));
  }

  @Test
  void aVerifiedRouteIsVerifiedAndKeepsTheRollout(WireMockRuntimeInfo w) throws Exception {
    route("{\"cdjournal\":\"jjsystent\"}");
    jdbc.update("UPDATE source_route SET status = 'PENDING' WHERE id = ?", routeId);
    serveApi(JStageClientTest.fixture("js-entries.xml"));
    verifyRoute(w);
    assertThat(routes.get(routeId).lastError()).isNull();
    assertThat(routes.get(routeId).status()).isEqualTo("VERIFIED");
    verify(1, getRequestedFor(urlPathEqualTo("/searchapi/do")).withQueryParam("cdjournal", equalTo("jjsystent"))
        .withQueryParam("pubyearfrom", absent()).withQueryParam("count", equalTo("1")));
  }
}

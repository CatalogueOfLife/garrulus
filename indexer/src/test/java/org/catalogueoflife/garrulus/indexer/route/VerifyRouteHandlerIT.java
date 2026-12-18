package org.catalogueoflife.garrulus.indexer.route;

import static com.github.tomakehurst.wiremock.client.WireMock.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.github.tomakehurst.wiremock.junit5.WireMockRuntimeInfo;
import com.github.tomakehurst.wiremock.junit5.WireMockTest;
import java.io.IOException;
import java.net.URI;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import org.catalogueoflife.garrulus.indexer.AbstractPostgresIT;
import org.catalogueoflife.garrulus.indexer.TestHttpClients;
import org.catalogueoflife.garrulus.indexer.http.CrawlPolicy;
import org.catalogueoflife.garrulus.indexer.http.PoliteHttp;
import org.catalogueoflife.garrulus.indexer.http.TrustedAuthorities;
import org.catalogueoflife.garrulus.store.crawl.CrawlHostMapper;
import org.catalogueoflife.garrulus.store.html.HtmlIssue;
import org.catalogueoflife.garrulus.store.html.HtmlRoute;
import org.catalogueoflife.garrulus.store.html.HtmlStateMapper;
import org.catalogueoflife.garrulus.store.notice.AdminNoticeMapper;
import org.catalogueoflife.garrulus.store.net.PublicHost;
import org.catalogueoflife.garrulus.store.work.WorkMapper;
import org.catalogueoflife.garrulus.store.ident.WorkIdentifierMapper;
import java.time.Duration;
import java.util.Map;
import java.util.Set;
import org.catalogueoflife.garrulus.indexer.harvest.HarvestOutage;
import org.catalogueoflife.garrulus.indexer.layer.europepmc.EuropePmcSearchClientTest;
import org.catalogueoflife.garrulus.indexer.layer.html.Entry;
import org.catalogueoflife.garrulus.indexer.layer.html.Expectations;
import org.catalogueoflife.garrulus.indexer.layer.html.HtmlLayer;
import org.catalogueoflife.garrulus.indexer.layer.html.IssueEntries;
import org.catalogueoflife.garrulus.indexer.layer.html.IssueRef;
import org.catalogueoflife.garrulus.indexer.layer.html.SiteAdapter;
import org.catalogueoflife.garrulus.indexer.layer.html.SiteAdapters;
import org.catalogueoflife.garrulus.indexer.layer.html.SiteContext;
import org.catalogueoflife.garrulus.indexer.layer.magtech.MagtechClientTest;
import org.catalogueoflife.garrulus.indexer.layer.oai.OaiLayer;
import org.catalogueoflife.garrulus.indexer.layer.oai.OaiPmhClientTest;
import org.catalogueoflife.garrulus.indexer.task.ServiceOutageException;
import org.catalogueoflife.garrulus.store.route.SourceRoute;
import org.catalogueoflife.garrulus.store.route.SourceRouteMapper;
import org.catalogueoflife.garrulus.store.source.SourceMapper;
import org.catalogueoflife.garrulus.store.task.Task;
import org.catalogueoflife.garrulus.store.task.TaskPriority;
import org.catalogueoflife.garrulus.store.task.TaskState;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.env.MockEnvironment;

@WireMockTest
class VerifyRouteHandlerIT extends AbstractPostgresIT {

  private static final String LIST_SETS = """
      <?xml version="1.0"?>
      <OAI-PMH xmlns="http://www.openarchives.org/OAI/2.0/">
        <responseDate>2026-11-19T14:11:12Z</responseDate>
        <request verb="ListSets">https://zookeys.pensoft.net/oai.php</request>
        <ListSets>
          <set><setSpec>bdj</setSpec><setName>Biodiversity Data Journal</setName></set>
          <set><setSpec>zookeys</setSpec><setName>ZooKeys</setName></set>
        </ListSets>
      </OAI-PMH>
      """;

  @Autowired SourceRouteMapper routes;
  @Autowired org.catalogueoflife.garrulus.store.task.TaskQueue queue;
  @Autowired SourceMapper sources;
  @Autowired HarvestOutage outage;
  @Autowired Clock clock;
  @Autowired JdbcTemplate jdbc;
  @Autowired WorkMapper works;
  @Autowired WorkIdentifierMapper identifiers;
  @Autowired CrawlHostMapper crawlHosts;
  @Autowired HtmlStateMapper htmlState;
  @Autowired AdminNoticeMapper notices;

  long onboarded;

  @BeforeEach
  void clean() {
    jdbc.update("DELETE FROM task");
    jdbc.update("DELETE FROM source_route");
    jdbc.update("DELETE FROM work");
    jdbc.update("DELETE FROM crawl_host");
    jdbc.update("DELETE FROM source");
    onboarded = source("S100", true);
  }

  private long source(String openalexId, boolean isOnboarded) {
    return jdbc.queryForObject("INSERT INTO source (openalex_id, issn_l, issns, title, tier, origin, active, onboarded_at) "
        + "VALUES (?, '1313-2989', '{1313-2989,1313-2970}', 'ZooKeys', 'FOLLOWED', 'MANUAL', true, "
        + "CASE WHEN ? THEN now() END) RETURNING id", Long.class, openalexId, isOnboarded);
  }

  private long route(long sourceId, String layer, String config) {
    return jdbc.queryForObject("INSERT INTO source_route (source_id, layer, config, status, origin) VALUES "
        + "(?, ?, ?::jsonb, 'PENDING', 'ADMIN') RETURNING id", Long.class, sourceId, layer, config);
  }

  private VerifyRouteHandler handler(WireMockRuntimeInfo w) {
    var http = EuropePmcSearchClientTest.http();
    return handler(w, http);
  }

  private VerifyRouteHandler handler(WireMockRuntimeInfo w, PoliteHttp http) {
    return handler(w, http, new MockEnvironment());
  }

  private VerifyRouteHandler handler(WireMockRuntimeInfo w, PoliteHttp http, MockEnvironment layers) {
    return handler(w, http, layers, new TestSite());
  }

  private VerifyRouteHandler handler(WireMockRuntimeInfo w, PoliteHttp http, MockEnvironment layers,
      SiteAdapter adapter) {
    MockEnvironment env = new MockEnvironment().withProperty("garrulus.http.min-interval.localhost", "0s");
    return new VerifyRouteHandler(http, routes, sources, new OaiLayer(http, routes, sources, env, clock), outage, queue, clock,
        layers, works, identifiers, new HtmlLayer(http, routes, sources, htmlState, notices,
            new SiteAdapters(List.of(adapter)), clock, 50, 2000), htmlState, w.getHttpBaseUrl(),
        w.getHttpBaseUrl(), w.getHttpBaseUrl(), w.getHttpBaseUrl());
  }

  /** Production's policy: robots.txt and opt-outs obeyed; 127.0.0.1 plays a public journal site, nothing is trusted. */
  private PoliteHttp crawling() {
    return new PoliteHttp(TestHttpClients.production(), Map.of(), PoliteHttp.userAgent(), clock, d -> { },
        PoliteHttp.DEFAULT_MAX_RESPONSE_BYTES, new PublicHost(PublicHost.DNS, Set.of("127.0.0.1")),
        TrustedAuthorities.NONE, new CrawlPolicy(crawlHosts, clock, Duration.ZERO, Map.of()));
  }

  private static Task task(long routeId) {
    return new Task(0, VerifyRouteHandler.TYPE, "{\"routeId\":" + routeId + "}", TaskPriority.LIVE,
        TaskState.RUNNING, 1, null, null, null, null, null, null);
  }

  private String oai(WireMockRuntimeInfo w, String set) {
    return "{\"base\":\"" + w.getHttpBaseUrl() + "/oai\",\"set\":" + (set == null ? "null" : "\"" + set + "\"")
        + ",\"prefix\":\"oai_dc\"}";
  }

  private void stubOai() throws Exception {
    stubFor(get(urlPathEqualTo("/oai")).withQueryParam("verb", equalTo("Identify")).willReturn(aResponse()
        .withHeader("Content-Type", "text/xml").withBody(OaiPmhClientTest.fixture("identify.xml"))));
    stubFor(get(urlPathEqualTo("/oai")).withQueryParam("verb", equalTo("ListSets")).willReturn(aResponse()
        .withHeader("Content-Type", "text/xml").withBody(LIST_SETS)));
  }

  private static String zenodoFixture(String name) throws java.io.IOException {
    try (var in = VerifyRouteHandlerIT.class.getResourceAsStream("/zenodo/" + name)) {
      return new String(in.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
    }
  }

  private void stubZenodo(String path, int total) {
    stubFor(get(urlPathEqualTo(path)).willReturn(aResponse().withHeader("Content-Type",
        "application/vnd.inveniordm.v1+json").withBody("{\"hits\":{\"hits\":[],\"total\":" + total + "}}")));
  }

  @Test
  void zenodoCommunityWithArticlesIsVerified(WireMockRuntimeInfo w) {
    stubZenodo("/api/communities/zoonova/records", 53);
    long id = route(onboarded, "ZENODO", "{\"community\":\"zoonova\"}");
    handler(w).handle(task(id));
    assertThat(routes.get(id).status()).isEqualTo("VERIFIED"); // the default rule: the rollout onboards it
    verify(getRequestedFor(urlPathEqualTo("/api/communities/zoonova/records")).withQueryParam("size", equalTo("1")));
  }

  @Test
  void zenodoJournalTitleWithArticlesOfThatJournalIsVerified(WireMockRuntimeInfo w) throws Exception {
    stubFor(get(urlPathEqualTo("/api/records")).willReturn(aResponse().withBody(
        zenodoFixture("rdm-z5-faunitaxys-articles.json"))));
    long id = route(onboarded, "ZENODO", "{\"journalTitle\":\"Faunitaxys\"}");
    handler(w).handle(task(id));
    assertThat(routes.get(id).lastError()).isNull();
    assertThat(routes.get(id).verifiedAt()).isNotNull();
    verify(getRequestedFor(urlPathEqualTo("/api/records")).withQueryParam("type", equalTo("publication"))
        .withQueryParam("subtype", equalTo("article")).withQueryParam("size", equalTo("25"))
        .withQueryParam("q", equalTo("custom_fields.journal\\:journal.title:\"Faunitaxys\"")));
  }

  @Test
  void zenodoTitleRouteWhoseHitsAreAnotherJournalIsBroken(WireMockRuntimeInfo w) throws Exception {
    // the title query is a phrase match: Faunitaxys records answer a query for a journal that merely contains it
    stubFor(get(urlPathEqualTo("/api/records")).willReturn(aResponse().withBody(
        zenodoFixture("rdm-z5-faunitaxys-articles.json"))));
    long id = route(onboarded, "ZENODO", "{\"journalTitle\":\"International Faunitaxys\"}");
    handler(w).handle(task(id));
    assertThat(routes.get(id).status()).isEqualTo("BROKEN");
    assertThat(routes.get(id).lastError()).isEqualTo("no articles of this journal on Zenodo");
  }

  @Test
  void zenodoInvalidCommunityIsBrokenWithoutARequest(WireMockRuntimeInfo w) {
    long id = route(onboarded, "ZENODO", "{\"community\":\"../records\"}");
    handler(w).handle(task(id));
    assertThat(routes.get(id).status()).isEqualTo("BROKEN");
    assertThat(routes.get(id).lastError()).isEqualTo("invalid Zenodo community ../records");
    verify(0, getRequestedFor(anyUrl()));
  }

  @Test
  void zenodoRouteNeedsACommunityOrATitle(WireMockRuntimeInfo w) {
    long id = route(onboarded, "ZENODO", "{}");
    handler(w).handle(task(id));
    assertThat(routes.get(id).status()).isEqualTo("BROKEN");
    assertThat(routes.get(id).lastError()).isEqualTo("community or journalTitle is needed in the route config");
    verify(0, getRequestedFor(anyUrl()));
  }

  @Test
  void zenodoRouteWithoutArticlesIsBroken(WireMockRuntimeInfo w) {
    stubZenodo("/api/records", 0);
    long id = route(onboarded, "ZENODO", "{\"journalTitle\":\"No such journal\"}");
    handler(w).handle(task(id));
    assertThat(routes.get(id).status()).isEqualTo("BROKEN");
    assertThat(routes.get(id).lastError()).isEqualTo("no articles of this journal on Zenodo");
    stubZenodo("/api/communities/empty/records", 0);
    long community = route(onboarded, "ZENODO",
        "{\"community\":\"empty\"}");
    handler(w).handle(task(community));
    assertThat(routes.get(community).lastError()).isEqualTo("Zenodo has no article records for this route");
  }

  @Test
  void zenodoUnknownCommunityIsBroken(WireMockRuntimeInfo w) {
    stubFor(get(urlPathEqualTo("/api/communities/nope/records")).willReturn(aResponse().withStatus(404)
        .withBody("{\"status\":404,\"message\":\"The persistent identifier does not exist.\"}")));
    long id = route(onboarded, "ZENODO", "{\"community\":\"nope\"}");
    handler(w).handle(task(id));
    assertThat(routes.get(id).status()).isEqualTo("BROKEN");
    assertThat(routes.get(id).lastError()).isEqualTo("Zenodo community nope does not exist");
  }

  @Test
  void zenodoThrottlingDefersTheVerification(WireMockRuntimeInfo w) {
    stubFor(get(urlPathEqualTo("/api/records")).willReturn(aResponse().withStatus(429)));
    long id = route(onboarded, "ZENODO", "{\"journalTitle\":\"Faunitaxys\"}");
    assertThatThrownBy(() -> handler(w).handle(task(id))).isInstanceOf(ServiceOutageException.class);
    assertThat(routes.get(id).status()).isEqualTo("PENDING");
  }

  private void stubDataCite(int records) {
    StringBuilder data = new StringBuilder();
    for (int i = 0; i < records; i++) {
      data.append(i > 0 ? "," : "").append("{\"id\":\"10.48716/x").append(i).append("\",\"attributes\":{\"doi\":"
          + "\"10.48716/x").append(i).append("\",\"titles\":[{\"title\":\"Title ").append(i).append("\"}],"
          + "\"publicationYear\":2026,\"types\":{\"resourceTypeGeneral\":\"JournalArticle\"}}}");
    }
    stubFor(get(urlPathEqualTo("/dois")).willReturn(aResponse().withHeader("Content-Type", "application/vnd.api+json")
        .withBody("{\"data\":[" + data + "],\"meta\":{\"total\":" + records + "},\"links\":{}}")));
  }

  @Test
  void dataCitePrefixWithArticlesIsVerified(WireMockRuntimeInfo w) {
    stubDataCite(1);
    long id = route(onboarded, "DATACITE", "{\"prefix\":\"10.48716\"}");
    handler(w).handle(task(id));
    assertThat(routes.get(id).status()).isEqualTo("VERIFIED"); // the default rule: the rollout onboards it
    verify(getRequestedFor(urlPathEqualTo("/dois")).withQueryParam("prefix", equalTo("10.48716"))
        .withQueryParam("page[cursor]", equalTo("1")));
  }

  @Test
  void dataCiteClientRouteIsVerifiedByClientId(WireMockRuntimeInfo w) {
    stubDataCite(1);
    long id = route(onboarded, "DATACITE", "{\"client\":\"shf.croaa\"}");
    handler(w).handle(task(id));
    assertThat(routes.get(id).lastError()).isNull();
    verify(getRequestedFor(urlPathEqualTo("/dois")).withQueryParam("client-id", equalTo("shf.croaa")));
  }

  @Test
  void dataCiteEmptyPrefixIsBroken(WireMockRuntimeInfo w) {
    stubDataCite(0);
    long id = route(onboarded, "DATACITE", "{\"prefix\":\"10.99999\"}");
    handler(w).handle(task(id));
    assertThat(routes.get(id).status()).isEqualTo("BROKEN");
    assertThat(routes.get(id).lastError()).isEqualTo("DataCite has no matching records for this route");
  }

  @Test
  void dataCiteInvalidPrefixIsBroken(WireMockRuntimeInfo w) {
    long id = route(onboarded, "DATACITE", "{\"prefix\":\"10.1/..\"}");
    handler(w).handle(task(id));
    assertThat(routes.get(id).status()).isEqualTo("BROKEN");
    verify(0, getRequestedFor(anyUrl()));
  }

  @Test
  void dataCiteThrottlingDefersTheVerification(WireMockRuntimeInfo w) {
    stubFor(get(urlPathEqualTo("/dois")).willReturn(aResponse().withStatus(429)));
    long id = route(onboarded, "DATACITE", "{\"prefix\":\"10.48716\"}");
    assertThatThrownBy(() -> handler(w).handle(task(id))).isInstanceOf(ServiceOutageException.class);
    assertThat(routes.get(id).status()).isEqualTo("PENDING");
  }

  private void stubJStage(String fixture) throws Exception {
    try (var in = VerifyRouteHandlerIT.class.getResourceAsStream("/jstage/" + fixture)) {
      stubFor(get(urlPathEqualTo("/searchapi/do")).willReturn(aResponse().withHeader("Content-Type", "application/xml")
          .withBody(new String(in.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8))));
    }
  }

  @Test
  void jstageJournalWithArticlesIsVerified(WireMockRuntimeInfo w) throws Exception {
    stubJStage("js-entries.xml");
    long id = route(onboarded, "JSTAGE", "{\"cdjournal\":\"jjsystent\"}");
    handler(w).handle(task(id));
    assertThat(routes.get(id).status()).isEqualTo("VERIFIED"); // the default rule: the rollout onboards it
    assertThat(routes.get(id).lastError()).isNull();
    // over all years, one entry is enough
    verify(getRequestedFor(urlPathEqualTo("/searchapi/do")).withQueryParam("cdjournal", equalTo("jjsystent"))
        .withQueryParam("pubyearfrom", absent()).withQueryParam("count", equalTo("1")));
  }

  @Test
  void aSwitchedOffLayerVerifiesNothingAndLeavesTheRoute(WireMockRuntimeInfo w) throws Exception {
    stubJStage("js-entries.xml");
    long id = route(onboarded, "JSTAGE", "{\"cdjournal\":\"jjsystent\"}");
    var off = new MockEnvironment().withProperty("garrulus.layers.jstage.enabled", "false");
    handler(w, EuropePmcSearchClientTest.http(), off).handle(task(id)); // ends normally: the task is DONE
    assertThat(routes.get(id).status()).isEqualTo("PENDING");
    assertThat(routes.get(id).lastError()).isNull();
    assertThat(routes.get(id).verifiedAt()).isNull();
    verify(0, anyRequestedFor(anyUrl()));
    // switched on again, "Verify again" verifies it
    handler(w).handle(task(id));
    assertThat(routes.get(id).status()).isEqualTo("VERIFIED");
  }

  @Test
  void jstageErrorAnswerIsBrokenWithItsMessage(WireMockRuntimeInfo w) throws Exception {
    stubJStage("js-err001.xml");
    long id = route(onboarded, "JSTAGE", "{\"cdjournal\":\"jprotozool\"}");
    handler(w).handle(task(id));
    assertThat(routes.get(id).status()).isEqualTo("BROKEN");
    assertThat(routes.get(id).lastError()).isEqualTo("unknown J-STAGE journal code jprotozool");
  }

  @Test
  void jstageRouteNeedsAValidJournalCode(WireMockRuntimeInfo w) {
    long missing = route(onboarded, "JSTAGE", "{}");
    long bad = route(onboarded, "JSTAGE", "{\"cdjournal\":\"Venus/x\"}");
    handler(w).handle(task(missing));
    handler(w).handle(task(bad));
    assertThat(routes.get(missing).status()).isEqualTo("BROKEN");
    assertThat(routes.get(missing).lastError()).isEqualTo("cdjournal is needed in the route config");
    assertThat(routes.get(bad).lastError()).isEqualTo("invalid J-STAGE journal code Venus/x");
    verify(0, getRequestedFor(anyUrl()));
  }

  @Test
  void jstageThrottlingDefersTheVerification(WireMockRuntimeInfo w) {
    stubFor(get(urlPathEqualTo("/searchapi/do")).willReturn(aResponse().withStatus(429)));
    long id = route(onboarded, "JSTAGE", "{\"cdjournal\":\"venus\"}");
    assertThatThrownBy(() -> handler(w).handle(task(id))).isInstanceOf(ServiceOutageException.class);
    assertThat(routes.get(id).status()).isEqualTo("PENDING");
  }

  @Test
  void verifiesOaiRouteWithItsSet(WireMockRuntimeInfo w) throws Exception {
    stubOai();
    long id = route(onboarded, "OAI", oai(w, "zookeys"));
    handler(w).handle(task(id));
    SourceRoute r = routes.get(id);
    assertThat(r.status()).isEqualTo("VERIFIED");
    assertThat(r.verifiedAt()).isNotNull();
    assertThat(r.lastError()).isNull();
  }

  /** AJOL: hundreds of sets over many ListSets pages, one of which comes back empty; the set's own records answer. */
  @Test
  void aSetWithRecordsIsVerifiedWithoutListSets(WireMockRuntimeInfo w) throws Exception {
    stubFor(get(urlPathEqualTo("/oai")).withQueryParam("verb", equalTo("Identify")).willReturn(aResponse()
        .withHeader("Content-Type", "text/xml").withBody(OaiPmhClientTest.fixture("identify.xml"))));
    stubFor(get(urlPathEqualTo("/oai")).withQueryParam("verb", equalTo("ListIdentifiers"))
        .withQueryParam("set", equalTo("ostrich")).withQueryParam("metadataPrefix", equalTo("oai_dc"))
        .willReturn(aResponse().withHeader("Content-Type", "text/xml").withBody("""
            <OAI-PMH xmlns="http://www.openarchives.org/OAI/2.0/"><ListIdentifiers>
            <header><identifier>oai:ajol.info:article/1</identifier><datestamp>2026-01-01</datestamp></header>
            <resumptionToken>t</resumptionToken></ListIdentifiers></OAI-PMH>""")));
    stubFor(get(urlPathEqualTo("/oai")).withQueryParam("verb", equalTo("ListSets")).willReturn(aResponse()
        .withHeader("Content-Type", "text/xml").withBody("")));
    long id = route(onboarded, "OAI", oai(w, "ostrich"));
    handler(w).handle(task(id));
    assertThat(routes.get(id).status()).isEqualTo("VERIFIED");
    assertThat(routes.get(id).lastError()).isNull();
    verify(0, getRequestedFor(urlPathEqualTo("/oai")).withQueryParam("verb", equalTo("ListSets")));
  }

  /** An empty or unknown set has no record: ListSets decides, so an empty set that is offered still passes. */
  @Test
  void aSetWithoutRecordsIsLookedUpInListSets(WireMockRuntimeInfo w) throws Exception {
    stubOai();
    stubFor(get(urlPathEqualTo("/oai")).withQueryParam("verb", equalTo("ListIdentifiers")).willReturn(aResponse()
        .withHeader("Content-Type", "text/xml").withBody("<OAI-PMH xmlns=\"http://www.openarchives.org/OAI/2.0/\">"
            + "<error code=\"noRecordsMatch\"/></OAI-PMH>")));
    long offered = route(onboarded, "OAI", oai(w, "zookeys"));
    handler(w).handle(task(offered));
    assertThat(routes.get(offered).status()).isEqualTo("VERIFIED");
    long missing = route(source("S202", true), "OAI", oai(w, "phytokeys"));
    handler(w).handle(task(missing));
    assertThat(routes.get(missing).status()).isEqualTo("BROKEN");
    assertThat(routes.get(missing).lastError()).startsWith("set phytokeys is not offered by");
  }

  @Test
  void invalidSourceFilterFailsVerification(WireMockRuntimeInfo w) throws Exception {
    stubOai();
    long bad = route(onboarded, "OAI", "{\"base\":\"" + w.getHttpBaseUrl()
        + "/oai\",\"prefix\":\"oai_dc\",\"sourceFilter\":\"((\"}");
    long good = route(onboarded, "OAI", "{\"base\":\"" + w.getHttpBaseUrl()
        + "/oai\",\"prefix\":\"oai_dc\",\"sourceFilter\":\"^Gorteria\\\\b\"}");
    VerifyRouteHandler h = handler(w);
    h.handle(task(bad));
    h.handle(task(good));
    assertThat(routes.get(bad).status()).isEqualTo("BROKEN");
    assertThat(routes.get(bad).lastError()).isEqualTo("sourceFilter is not a valid regular expression");
    assertThat(routes.get(good).status()).isEqualTo("VERIFIED");
  }

  @Test
  void sourceFilterWithJatsPrefixFailsVerification(WireMockRuntimeInfo w) throws Exception {
    stubOai();
    long id = route(onboarded, "OAI", "{\"base\":\"" + w.getHttpBaseUrl()
        + "/oai\",\"prefix\":\"jats\",\"sourceFilter\":\"^Gorteria\"}");
    handler(w).handle(task(id));
    assertThat(routes.get(id).status()).isEqualTo("BROKEN");
    assertThat(routes.get(id).lastError()).isEqualTo("sourceFilter needs prefix oai_dc");
  }

  @Test
  void aCandidatesFoundRoutesWaitForPromotion(WireMockRuntimeInfo w) throws Exception {
    stubOai();
    long candidate = jdbc.queryForObject("INSERT INTO source (issn_l, title, tier, origin, active) "
        + "VALUES ('1234-5679', 'Registered', 'CANDIDATE', 'REGISTERED', true) RETURNING id", Long.class);
    for (String origin : List.of("REGISTERED", "DISCOVERED")) {
      long id = jdbc.queryForObject("INSERT INTO source_route (source_id, layer, config, status, origin) VALUES "
          + "(?, 'OAI', ?::jsonb, 'PENDING', ?) RETURNING id", Long.class, candidate, oai(w, origin), origin);
      handler(w).handle(task(id));
      assertThat(routes.get(id).status()).isEqualTo("PENDING");
      assertThat(routes.get(id).verifiedAt()).isNull();
    }
    verify(0, anyRequestedFor(anyUrl()));
    // promoted: verified
    jdbc.update("UPDATE source SET tier = 'FOLLOWED' WHERE id = ?", candidate);
    long id = routes.forSource(candidate).getFirst().id();
    handler(w).handle(task(id));
    verify(moreThanOrExactly(1), anyRequestedFor(anyUrl()));
    assertThat(routes.get(id).status()).isNotEqualTo("PENDING");
  }

  @Test
  void routeOfSourceNotYetOnboardedGoesActive(WireMockRuntimeInfo w) throws Exception {
    stubOai();
    long id = route(source("S101", false), "OAI", oai(w, null));
    handler(w).handle(task(id));
    assertThat(routes.get(id).status()).isEqualTo("ACTIVE");
    verify(0, getRequestedFor(urlPathEqualTo("/oai")).withQueryParam("verb", equalTo("ListSets")));
  }

  @Test
  void routeOfSourceWithoutOpenalexIdAwaitsItsOwnOnboardingPass(WireMockRuntimeInfo w) throws Exception {
    stubOai();
    long noOpenalex = jdbc.queryForObject("INSERT INTO source (issn_l, title, tier, origin, active) "
        + "VALUES ('1234-5679', 'Long tail', 'FOLLOWED', 'MANUAL', true) RETURNING id", Long.class);
    long id = route(noOpenalex, "OAI", oai(w, null));
    handler(w).handle(task(id));
    assertThat(routes.get(id).status()).isEqualTo("VERIFIED");
  }

  private List<String> onboardKeys() {
    return jdbc.queryForList("SELECT dedup_key FROM task WHERE type = 'ONBOARD_SOURCE' ORDER BY id", String.class);
  }

  @Test
  void aJournalWithoutOpenalexIdThatLosesItsLastRouteIsOnboardedAgain(WireMockRuntimeInfo w) throws Exception {
    stubOai();
    long lone = jdbc.queryForObject("INSERT INTO source (issn_l, issns, title, tier, origin, active) "
        + "VALUES ('1234-5679', '{1234-5679}', 'Long tail', 'FOLLOWED', 'MANUAL', true) RETURNING id", Long.class);
    long loneRoute = route(lone, "OAI", oai(w, "phytokeys")); // the set is missing: BROKEN
    long two = jdbc.queryForObject("INSERT INTO source (issn_l, issns, title, tier, origin, active) "
        + "VALUES ('1313-2989', '{1313-2989}', 'Two routes', 'FOLLOWED', 'MANUAL', true) RETURNING id", Long.class);
    long twoBroken = route(two, "OAI", oai(w, "phytokeys"));
    route(two, "MAGTECH", "{\"site\":\"" + w.getHttpBaseUrl() + "\",\"issn\":\"1005-0094\"}"); // still PENDING

    VerifyRouteHandler h = handler(w);
    h.handle(task(loneRoute));
    h.handle(task(twoBroken));
    h.handle(task(route(onboarded, "OAI", oai(w, "phytokeys")))); // onboarded already: nothing to do

    assertThat(routes.get(loneRoute).status()).isEqualTo("BROKEN");
    // onboarding waited for the route; it now goes the Crossref way instead of waiting for the monthly seeding
    assertThat(onboardKeys()).containsExactly("onboard:" + lone);
  }

  @Test
  void verifyMarksBrokenWithReason(WireMockRuntimeInfo w) throws Exception {
    stubOai();
    long missingSet = route(onboarded, "OAI", oai(w, "phytokeys"));
    stubFor(get(urlPathEqualTo("/EN/rss_dqml_1005-0094.xml")).willReturn(aResponse()
        .withHeader("Content-Type", "text/html").withBody(MagtechClientTest.fixture("html-404-page.html"))));
    long notAFeed = route(onboarded, "MAGTECH", "{\"site\":\"" + w.getHttpBaseUrl() + "\",\"issn\":\"1005-0094\"}");
    stubFor(get(urlPathEqualTo("/rest/search")).willReturn(aResponse()
        .withBody(EuropePmcSearchClientTest.fixture("search-core-empty.json"))));
    long notIndexed = route(onboarded, "EUROPEPMC", "{\"issns\":[\"0000-0000\"]}");
    long noBase = route(onboarded, "OAI", "{\"set\":\"x\"}");
    long unknownLayer = route(onboarded, "BLR", "{}");

    VerifyRouteHandler h = handler(w);
    for (long id : new long[] {missingSet, notAFeed, notIndexed, noBase, unknownLayer}) h.handle(task(id));

    assertThat(routes.get(missingSet).status()).isEqualTo("BROKEN");
    assertThat(routes.get(missingSet).lastError()).contains("set phytokeys");
    assertThat(routes.get(missingSet).verifiedAt()).isNull();
    assertThat(routes.get(notAFeed).status()).isEqualTo("BROKEN");
    assertThat(routes.get(notAFeed).lastError()).contains("rss_dqml_1005-0094.xml");
    assertThat(routes.get(notIndexed).status()).isEqualTo("BROKEN");
    assertThat(routes.get(notIndexed).lastError()).contains("0000-0000");
    assertThat(routes.get(noBase).status()).isEqualTo("BROKEN");
    assertThat(routes.get(noBase).lastError()).contains("base");
    assertThat(routes.get(unknownLayer).status()).isEqualTo("BROKEN");
    assertThat(routes.get(unknownLayer).lastError()).contains("BLR");
  }

  @Test
  void magtechAndEuropePmcPass(WireMockRuntimeInfo w) throws Exception {
    stubFor(get(urlPathEqualTo("/EN/rss_dqml_1005-0094.xml")).willReturn(aResponse()
        .withHeader("Content-Type", "text/xml").withBody(MagtechClientTest.fixture("biodiv-sci-dqml.xml"))));
    long magtech = route(onboarded, "MAGTECH", "{\"site\":\"" + w.getHttpBaseUrl() + "\",\"issn\":\"1005-0094\"}");
    stubFor(get(urlPathEqualTo("/rest/search")).willReturn(aResponse()
        .withBody(EuropePmcSearchClientTest.fixture("search-core-issn.json"))));
    long epmc = route(onboarded, "EUROPEPMC", "{\"issns\":[\"1313-2989\"]}");
    VerifyRouteHandler h = handler(w);
    h.handle(task(magtech));
    h.handle(task(epmc));
    assertThat(routes.get(magtech).status()).isEqualTo("VERIFIED");
    assertThat(routes.get(epmc).status()).isEqualTo("VERIFIED");
  }

  @Test
  void brokenRouteThatWasOnboardedResumesActive(WireMockRuntimeInfo w) throws Exception {
    stubOai();
    long id = route(onboarded, "OAI", oai(w, "zookeys"));
    jdbc.update("UPDATE source_route SET status = 'BROKEN', last_error = 'HTTP 500', onboarded_at = now() WHERE id = ?",
        id);
    handler(w).handle(task(id));
    assertThat(routes.get(id).status()).isEqualTo("ACTIVE");
    assertThat(routes.get(id).lastError()).isNull();
  }

  @Test
  void outageDefersWithoutMarkingTheRoute(WireMockRuntimeInfo w) {
    stubFor(get(urlPathEqualTo("/oai")).willReturn(aResponse().withStatus(503)));
    long id = route(onboarded, "OAI", oai(w, "zookeys"));
    assertThatThrownBy(() -> handler(w).handle(task(id))).isInstanceOf(ServiceOutageException.class);
    assertThat(routes.get(id).status()).isEqualTo("PENDING");
  }

  @Test
  void aCeasedJournalsRouteIsNotVerified(WireMockRuntimeInfo w) throws Exception {
    stubOai();
    long id = route(onboarded, "OAI", oai(w, null));
    jdbc.update("UPDATE source SET publication_status = 'CEASED', ceased_reason = 'STOPPED' WHERE id = ?", onboarded);
    handler(w).handle(task(id));
    verify(0, anyRequestedFor(anyUrl()));
    assertThat(routes.get(id).status()).isEqualTo("PENDING");
    assertThat(routes.get(id).verifiedAt()).isNull();
  }

  // ---- FEED ----

  private static String fixture(String name) throws Exception {
    try (var in = VerifyRouteHandlerIT.class.getResourceAsStream("/feed/" + name)) {
      return new String(in.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
    }
  }

  private void serveFeed(String body) {
    stubFor(get(urlPathEqualTo("/feed.xml")).willReturn(aResponse().withHeader("Content-Type", "application/rss+xml")
        .withBody(body)));
  }

  private long feedRoute(WireMockRuntimeInfo w, long sourceId) {
    return route(sourceId, "FEED", "{\"url\":\"" + w.getHttpBaseUrl() + "/feed.xml\"}");
  }

  private long work(long sourceId, String title, String doi) {
    return jdbc.queryForObject("INSERT INTO work (source_id, title, doi, origin) VALUES (?, ?, ?, 'LIVE') RETURNING id",
        Long.class, sourceId, title, doi);
  }

  private long unonboarded() {
    return jdbc.queryForObject("INSERT INTO source (issn_l, issns, title, tier, origin, active) "
        + "VALUES ('1313-2989', '{1313-2989}', 'Long tail', 'FOLLOWED', 'MANUAL', true) RETURNING id", Long.class);
  }

  /** A feed of n invented items with DOIs 10.9999/inv.1 to n. */
  private static String invented(int n) {
    StringBuilder b = new StringBuilder("<?xml version=\"1.0\"?><rss version=\"2.0\"><channel><title>Invented</title>");
    for (int i = 1; i <= n; i++) {
      b.append("<item><title>Invented article number ").append(i).append(" of the examplary journal</title>")
          .append("<link>https://journal.example.org/a/").append(i).append("</link>")
          .append("<guid>https://doi.org/10.9999/inv.").append(i).append("</guid></item>");
    }
    return b.append("</channel></rss>").toString();
  }

  @Test
  void feedVerifiedAndActiveForOnboardedJournal(WireMockRuntimeInfo w) throws Exception {
    serveFeed(fixture("pensoft-rss2.xml"));
    // the journal has works, one of them is an item of the feed (found by its title)
    work(onboarded, "A new species of Plagiopholis Boulenger, 1893 (Serpentes, Pseudoxenodontidae) from southern "
        + "Yunnan, China", null);
    work(onboarded, "An unrelated paper about the weather in an invented valley", null);
    long id = feedRoute(w, onboarded);
    handler(w).handle(task(id));
    SourceRoute r = routes.get(id);
    assertThat(r.status()).isEqualTo("ACTIVE");
    assertThat(r.verifiedAt()).isNotNull();
    assertThat(r.lastError()).isNull();
  }

  @Test
  void feedOfUnonboardedJournalIsVerified(WireMockRuntimeInfo w) throws Exception {
    serveFeed(fixture("pensoft-rss2.xml"));
    // no works yet: nothing to compare with; and an OpenAlex id does not make a feed ACTIVE before the onboarding pass
    long s = jdbc.queryForObject("INSERT INTO source (openalex_id, issn_l, issns, title, tier, origin, active) "
        + "VALUES ('S777', '1234-5679', '{1234-5679}', 'Other', 'FOLLOWED', 'MANUAL', true) RETURNING id", Long.class);
    long id = feedRoute(w, s);
    handler(w).handle(task(id));
    assertThat(routes.get(id).status()).isEqualTo("VERIFIED");
    assertThat(routes.get(id).verifiedAt()).isNotNull();
  }

  @Test
  void newsFeedOfJournalWithWorksIsBroken(WireMockRuntimeInfo w) throws Exception {
    serveFeed(fixture("wordpress-rss2.xml"));
    work(onboarded, "A new species of Plagiopholis Boulenger, 1893 (Serpentes, Pseudoxenodontidae) from southern "
        + "Yunnan, China", "10.3897/zookeys.1.1");
    long id = feedRoute(w, onboarded);
    handler(w).handle(task(id));
    assertThat(routes.get(id).status()).isEqualTo("BROKEN");
    assertThat(routes.get(id).lastError()).isEqualTo("items do not belong to this journal");
    assertThat(routes.get(id).verifiedAt()).isNull();
  }

  /** The feed of an issue Crossref and OpenAlex have not reached: no item is a work, all are newer than the works. */
  @Test
  void aFeedAheadOfTheWorksPassesOnItsTitle(WireMockRuntimeInfo w) throws Exception {
    for (int i = 0; i < 5; i++) {
      long id = work(onboarded, "An older paper of the journal, number " + i, null);
      jdbc.update("UPDATE work SET publication_date = DATE '2026-06-30' WHERE id = ?", id);
    }
    StringBuilder b = new StringBuilder("<?xml version=\"1.0\"?><rss version=\"2.0\"><channel><title>%s</title>");
    for (int i = 1; i <= 3; i++) {
      b.append("<item><title>A paper of the newest issue, number ").append(i).append("</title>")
          .append("<link>https://journal.example.org/new/").append(i).append("</link>")
          .append("<pubDate>Thu, 0").append(i).append(" Oct 2026 09:00:00 GMT</pubDate></item>");
    }
    String feed = b.append("</channel></rss>").toString();
    serveFeed(feed.formatted("ZooKeys"));
    long id = feedRoute(w, onboarded);
    handler(w).handle(task(id));
    assertThat(routes.get(id).status()).isEqualTo("ACTIVE");

    // the same items under another title: nothing says they are the journal's
    serveFeed(feed.formatted("Invented"));
    jdbc.update("UPDATE source_route SET status = 'PENDING' WHERE id = ?", id);
    handler(w).handle(task(id));
    assertThat(routes.get(id).status()).isEqualTo("BROKEN");
    assertThat(routes.get(id).lastError()).isEqualTo("items do not belong to this journal");
  }

  @Test
  void feedItemsAreMatchedByDoiAndByUrlToo(WireMockRuntimeInfo w) throws Exception {
    serveFeed(invented(3));
    long a = work(onboarded, "Something else entirely", "10.9999/inv.2");
    long id = feedRoute(w, onboarded);
    handler(w).handle(task(id));
    assertThat(routes.get(id).status()).isEqualTo("ACTIVE");

    jdbc.update("DELETE FROM work WHERE id = ?", a);
    jdbc.update("UPDATE source_route SET status = 'PENDING' WHERE id = ?", id);
    long b = work(onboarded, "Another title not in the feed at all today", null);
    identifiers.insertAll(b, List.of(new org.catalogueoflife.garrulus.store.ident.Identifier("URL",
        "https://journal.example.org/a/3")), "OAI");
    handler(w).handle(task(id));
    assertThat(routes.get(id).status()).isEqualTo("ACTIVE");
  }

  @Test
  void aFeedOfAnotherJournalFailsEvenForAJournalWithFewOrNoWorks(WireMockRuntimeInfo w) throws Exception {
    String foreign = "<?xml version=\"1.0\"?><rss version=\"2.0\" xmlns:prism=\"http://prismstandard.org/namespaces/1.2/basic/\">"
        + "<channel><title>Publisher feed</title><item><title>An invented article about nothing</title>"
        + "<link>https://publisher.example.org/a/1</link><prism:issn>1111-1119</prism:issn></item></channel></rss>";
    serveFeed(foreign);
    // no works at all: the feed's ISSN is not the journal's (R3: no works does not mean any feed passes)
    long id = feedRoute(w, onboarded);
    handler(w).handle(task(id));
    assertThat(routes.get(id).status()).isEqualTo("BROKEN");
    assertThat(routes.get(id).lastError()).isEqualTo("items do not belong to this journal");
    // two works: the item rule finds nothing, the evidence rule says no
    work(onboarded, "Something else entirely", null);
    work(onboarded, "Something else again", null);
    jdbc.update("UPDATE source_route SET status = 'PENDING' WHERE id = ?", id);
    handler(w).handle(task(id));
    assertThat(routes.get(id).status()).isEqualTo("BROKEN");
    // the journal's own ISSN is positive evidence, with no works to match
    jdbc.update("DELETE FROM work");
    serveFeed(foreign.replace("1111-1119", "1313-2989"));
    jdbc.update("UPDATE source_route SET status = 'PENDING' WHERE id = ?", id);
    handler(w).handle(task(id));
    assertThat(routes.get(id).status()).isEqualTo("ACTIVE");
  }

  @Test
  void aJournalWithWorksPassesOnItsOwnIssnInTheItemsWithoutAWorkMatch(WireMockRuntimeInfo w) throws Exception {
    work(onboarded, "Something else entirely", null);
    work(onboarded, "Something else again", null);
    serveFeed("<?xml version=\"1.0\"?><rss version=\"2.0\" xmlns:prism=\"http://prismstandard.org/namespaces/1.2/basic/\">"
        + "<channel><title>Publisher feed</title><item><title>An invented article about nothing</title>"
        + "<link>https://publisher.example.org/a/1</link><prism:issn>1313-2970</prism:issn></item></channel></rss>");
    long id = feedRoute(w, onboarded);
    handler(w).handle(task(id));
    assertThat(routes.get(id).status()).isEqualTo("ACTIVE");
    assertThat(routes.get(id).lastError()).isNull();
  }

  @Test
  void aShortFeedNeedsAThirdOfItsItemsAndALongOneOneOfTheFirstTwenty(WireMockRuntimeInfo w) throws Exception {
    work(onboarded, "Something else entirely", "10.9999/inv.1");
    // 6 items, 1 match: ceil(6/3) = 2 are needed
    serveFeed(invented(6));
    long id = feedRoute(w, onboarded);
    handler(w).handle(task(id));
    assertThat(routes.get(id).status()).isEqualTo("BROKEN");
    work(onboarded, "Something else again", "10.9999/inv.5");
    handler(w).handle(task(id));
    assertThat(routes.get(id).status()).isEqualTo("ACTIVE");
    // 30 items: one match among the first 20 is enough, one at item 21 or later is not
    serveFeed(invented(30));
    jdbc.update("UPDATE source_route SET status = 'PENDING' WHERE id = ?", id);
    handler(w).handle(task(id));
    assertThat(routes.get(id).status()).isEqualTo("ACTIVE");
    jdbc.update("DELETE FROM work");
    work(onboarded, "Something else once more", "10.9999/inv.21");
    jdbc.update("UPDATE source_route SET status = 'PENDING' WHERE id = ?", id);
    handler(w).handle(task(id));
    assertThat(routes.get(id).status()).isEqualTo("BROKEN");
  }

  @Test
  void aFeedThatIsNotAFeedOrIsEmptyOrTooBigOrOfAnotherScopeIsBroken(WireMockRuntimeInfo w) throws Exception {
    long id = feedRoute(w, onboarded);
    serveFeed(fixture("html-error-page.html"));
    handler(w).handle(task(id));
    assertThat(routes.get(id).status()).isEqualTo("BROKEN");
    assertThat(routes.get(id).lastError()).contains("feed.xml");

    serveFeed("<?xml version=\"1.0\"?><rss version=\"2.0\"><channel><title>Empty</title></channel></rss>");
    handler(w).handle(task(id));
    assertThat(routes.get(id).lastError()).isEqualTo("the feed has no items");

    serveFeed(invented(1) + " ".repeat(21 * 1024 * 1024));
    handler(w).handle(task(id));
    assertThat(routes.get(id).lastError()).contains("feed larger than 20 MB");

    serveFeed(invented(2));
    long scoped = route(onboarded, "FEED", "{\"url\":\"" + w.getHttpBaseUrl() + "/feed.xml\",\"scope\":\"publisher\"}");
    handler(w).handle(task(scoped));
    assertThat(routes.get(scoped).status()).isEqualTo("BROKEN");
    assertThat(routes.get(scoped).lastError()).isEqualTo("unknown feed scope: publisher");
    long noUrl = route(onboarded, "FEED", "{}");
    handler(w).handle(task(noUrl));
    assertThat(routes.get(noUrl).lastError()).contains("url");
  }

  @Test
  void aFeedWhoseHostIsNotPublicIsBroken(WireMockRuntimeInfo w) throws Exception {
    serveFeed(invented(2));
    long id = feedRoute(w, onboarded);
    // nothing trusted and no public address allowed: localhost is a local host
    var http = new PoliteHttp(TestHttpClients.production(), Map.of(), PoliteHttp.userAgent(), clock, d -> { },
        PoliteHttp.DEFAULT_MAX_RESPONSE_BYTES, new PublicHost(PublicHost.DNS), TrustedAuthorities.NONE,
        new CrawlPolicy(crawlHosts, clock, Duration.ZERO, Map.of()));
    handler(w, http).handle(task(id));
    assertThat(routes.get(id).status()).isEqualTo("BROKEN");
    assertThat(routes.get(id).lastError()).contains("not a public host");
    verify(0, anyRequestedFor(anyUrl()));
  }

  @Test
  void robotsDisallowMarksBrokenWithReason(WireMockRuntimeInfo w) throws Exception {
    serveFeed(invented(2));
    stubFor(get("/robots.txt").willReturn(ok("User-agent: *\nDisallow: /feed.xml\n").withHeader("Content-Type", "text/plain")));
    long id = route(onboarded, "FEED", "{\"url\":\"http://127.0.0.1:" + w.getHttpPort() + "/feed.xml\"}");
    handler(w, crawling()).handle(task(id));
    SourceRoute r = routes.get(id);
    assertThat(r.status()).isEqualTo("BROKEN");
    assertThat(r.lastError()).contains("robots.txt");
    assertThat(r.optOut()).isNull();
    verify(0, getRequestedFor(urlPathEqualTo("/feed.xml")));
  }

  @Test
  void searchOptOutMarksBrokenAndIsRecorded(WireMockRuntimeInfo w) throws Exception {
    serveFeed(invented(2));
    stubFor(get("/robots.txt").willReturn(ok("User-agent: *\nContent-Signal: search=no, ai-train=no\nAllow: /\n")
        .withHeader("Content-Type", "text/plain")));
    long id = route(onboarded, "FEED", "{\"url\":\"http://127.0.0.1:" + w.getHttpPort() + "/feed.xml\"}");
    handler(w, crawling()).handle(task(id));
    SourceRoute r = routes.get(id);
    assertThat(r.status()).isEqualTo("BROKEN");
    assertThat(r.lastError()).contains("search");
    assertThat(r.optOut()).isEqualTo("search=no");
    verify(0, getRequestedFor(urlPathEqualTo("/feed.xml")));
  }

  @Test
  void robotsUnavailableDefersTheTaskLikeAnOutage(WireMockRuntimeInfo w) throws Exception {
    serveFeed(invented(2));
    stubFor(get("/robots.txt").willReturn(aResponse().withStatus(503)));
    long id = route(onboarded, "FEED", "{\"url\":\"http://127.0.0.1:" + w.getHttpPort() + "/feed.xml\"}");
    assertThatThrownBy(() -> handler(w, crawling()).handle(task(id))).isInstanceOf(ServiceOutageException.class);
    SourceRoute r = routes.get(id);
    assertThat(r.status()).isEqualTo("PENDING");
    assertThat(r.lastError()).isNull();
    assertThat(r.optOut()).isNull();
  }

  @Test
  void aPassingVerificationClearsTheOptOut(WireMockRuntimeInfo w) throws Exception {
    serveFeed(invented(2));
    // the site withdrew its search=no: the route is checked again and passes
    stubFor(get("/robots.txt").willReturn(ok("User-agent: *\nAllow: /\n").withHeader("Content-Type", "text/plain")));
    long id = route(onboarded, "FEED", "{\"url\":\"http://127.0.0.1:" + w.getHttpPort() + "/feed.xml\"}");
    routes.setStatus(id, "BROKEN", "search=no");
    routes.setOptOut(id, "search=no");
    handler(w, crawling()).handle(task(id));
    SourceRoute r = routes.get(id);
    assertThat(r.status()).isEqualTo("ACTIVE");
    assertThat(r.lastError()).isNull();
    assertThat(r.optOut()).isNull();
  }

  // ---- final fixes ----

  /** RSS 2.0 with two items of each of two journals, the first by the journal's own ISSN. */
  private static String publisherFeed() {
    StringBuilder b = new StringBuilder("<?xml version=\"1.0\"?><rss version=\"2.0\" "
        + "xmlns:prism=\"http://prismstandard.org/namespaces/basic/2.0/\"><channel><title>Publisher feed</title>");
    String[] issns = {"1313-2989", "1111-1119"};
    int n = 0;
    for (String issn : issns) {
      for (int i = 1; i <= 2; i++) {
        n++;
        b.append("<item><title>An invented article number ").append(n).append("</title><link>")
            .append("https://publisher.example.org/a/").append(n).append("</link><prism:issn>").append(issn)
            .append("</prism:issn></item>");
      }
    }
    return b.append("</channel></rss>").toString();
  }

  @Test
  void aPublisherFeedOfSeveralJournalsIsBroken(WireMockRuntimeInfo w) {
    serveFeed(publisherFeed());
    long id = feedRoute(w, onboarded);
    handler(w).handle(task(id));
    assertThat(routes.get(id).status()).isEqualTo("BROKEN");
    assertThat(routes.get(id).lastError()).isEqualTo("a publisher feed of several journals");
  }

  private long feedRoute(WireMockRuntimeInfo w, long sourceId, String origin) {
    return jdbc.queryForObject("INSERT INTO source_route (source_id, layer, config, status, origin) VALUES "
        + "(?, 'FEED', ?::jsonb, 'PENDING', ?) RETURNING id", Long.class, sourceId,
        "{\"url\":\"" + w.getHttpBaseUrl() + "/feed.xml\"}", origin);
  }

  @Test
  void aFoundFeedRoutePassesOnlyOnPositiveEvidence(WireMockRuntimeInfo w) {
    // no works and no evidence: an ADMIN route passes (R4), a registered or discovered one does not (R13)
    serveFeed(invented(3));
    long admin = feedRoute(w, onboarded, "ADMIN");
    handler(w).handle(task(admin));
    assertThat(routes.get(admin).status()).isEqualTo("ACTIVE");
    for (String origin : List.of("REGISTERED", "DISCOVERED")) {
      jdbc.update("DELETE FROM source_route"); // one route per journal and config
      long id = feedRoute(w, onboarded, origin);
      handler(w).handle(task(id));
      assertThat(routes.get(id).status()).as(origin).isEqualTo("BROKEN");
      assertThat(routes.get(id).lastError()).as(origin).isEqualTo("items do not belong to this journal");
    }
    // the journal's own ISSN in the items: YES passes for every origin
    serveFeed("<?xml version=\"1.0\"?><rss version=\"2.0\" xmlns:prism=\"http://prismstandard.org/namespaces/1.2/basic/\">"
        + "<channel><title>Invented</title><item><title>An invented article about nothing</title>"
        + "<link>https://journal.example.org/a/1</link><prism:issn>1313-2989</prism:issn></item></channel></rss>");
    for (String origin : List.of("REGISTERED", "DISCOVERED")) {
      jdbc.update("DELETE FROM source_route");
      long id = feedRoute(w, onboarded, origin);
      handler(w).handle(task(id));
      assertThat(routes.get(id).status()).as(origin).isEqualTo("ACTIVE");
    }
  }

  // ---- publisher feeds (scope multi, no journal) ----

  private long publisherRoute(String url) {
    return routes.insertPublisherFeed("{\"url\":\"" + url + "\",\"scope\":\"multi\"}", "ADMIN");
  }

  private long queued(String type) {
    return jdbc.queryForObject("SELECT count(*) FROM task WHERE type = ?", Long.class, type);
  }

  @Test
  void publisherFeedWithAFollowedJournalsItemIsActive(WireMockRuntimeInfo w) {
    // the feed holds ZooKeys' items (its ISSN, followed) and another journal's (unknown): one placed item is enough
    serveFeed(publisherFeed());
    long id = publisherRoute(w.getHttpBaseUrl() + "/feed.xml");
    handler(w).handle(task(id));
    SourceRoute r = routes.get(id);
    assertThat(r.status()).isEqualTo("ACTIVE");
    assertThat(r.verifiedAt()).isNotNull();
    assertThat(r.lastError()).isNull();
    // no journal to onboard and no history to read
    assertThat(queued("ONBOARD_SOURCE")).isZero();
    assertThat(queued("ROUTE_BACKFILL")).isZero();
    assertThat(queued("HARVEST_FEED")).isZero();
  }

  @Test
  void publisherFeedOfUnfollowedJournalsIsBroken(WireMockRuntimeInfo w) {
    serveFeed(publisherFeed());
    jdbc.update("UPDATE source SET tier = 'CANDIDATE'"); // its journal is known, not followed
    long id = publisherRoute(w.getHttpBaseUrl() + "/feed.xml");
    handler(w).handle(task(id));
    assertThat(routes.get(id).status()).isEqualTo("BROKEN");
    assertThat(routes.get(id).lastError()).isEqualTo("no item belongs to a followed journal");
    assertThat(routes.get(id).verifiedAt()).isNull();
  }

  @Test
  void publisherFeedChecksOnlyTheFirstTwentyItems(WireMockRuntimeInfo w) {
    StringBuilder b = new StringBuilder("<?xml version=\"1.0\"?><rss version=\"2.0\" "
        + "xmlns:prism=\"http://prismstandard.org/namespaces/basic/2.0/\"><channel><title>Publisher feed</title>");
    for (int i = 1; i <= 21; i++) {
      b.append("<item><title>An invented article number ").append(i).append("</title><link>https://p.example.org/a/")
          .append(i).append("</link><prism:issn>").append(i == 21 ? "1313-2989" : "1111-1119").append("</prism:issn></item>");
    }
    serveFeed(b.append("</channel></rss>").toString());
    long id = publisherRoute(w.getHttpBaseUrl() + "/feed.xml");
    handler(w).handle(task(id));
    assertThat(routes.get(id).status()).isEqualTo("BROKEN"); // the followed item is the 21st
  }

  @Test
  void aPublisherFeedThatIsNotAFeedOrIsEmptyIsBroken(WireMockRuntimeInfo w) throws Exception {
    long id = publisherRoute(w.getHttpBaseUrl() + "/feed.xml");
    serveFeed(fixture("html-error-page.html"));
    handler(w).handle(task(id));
    assertThat(routes.get(id).status()).isEqualTo("BROKEN");
    serveFeed("<?xml version=\"1.0\"?><rss version=\"2.0\"><channel><title>Empty</title></channel></rss>");
    handler(w).handle(task(id));
    assertThat(routes.get(id).lastError()).isEqualTo("the feed has no items");
  }

  @Test
  void multiScopeOnAJournalsRouteIsBroken(WireMockRuntimeInfo w) {
    serveFeed(publisherFeed());
    long id = route(onboarded, "FEED", "{\"url\":\"" + w.getHttpBaseUrl() + "/feed.xml\",\"scope\":\"multi\"}");
    handler(w).handle(task(id));
    assertThat(routes.get(id).status()).isEqualTo("BROKEN");
    assertThat(routes.get(id).lastError()).isEqualTo("a publisher feed belongs to no journal");
    verify(0, getRequestedFor(urlPathEqualTo("/feed.xml")));
  }

  @Test
  void publisherFeedRobotsDisallowIsBroken(WireMockRuntimeInfo w) {
    serveFeed(publisherFeed());
    stubFor(get("/robots.txt").willReturn(ok("User-agent: *\nDisallow: /feed.xml\n").withHeader("Content-Type", "text/plain")));
    long id = publisherRoute("http://127.0.0.1:" + w.getHttpPort() + "/feed.xml");
    handler(w, crawling()).handle(task(id));
    SourceRoute r = routes.get(id);
    assertThat(r.status()).isEqualTo("BROKEN");
    assertThat(r.lastError()).contains("robots.txt");
    verify(0, getRequestedFor(urlPathEqualTo("/feed.xml")));
  }

  @Test
  void publisherFeedSearchOptOutIsRecordedAndRobotsUnavailableDefers(WireMockRuntimeInfo w) {
    serveFeed(publisherFeed());
    stubFor(get("/robots.txt").willReturn(ok("User-agent: *\nContent-Signal: search=no\nAllow: /\n")
        .withHeader("Content-Type", "text/plain")));
    long id = publisherRoute("http://127.0.0.1:" + w.getHttpPort() + "/feed.xml");
    handler(w, crawling()).handle(task(id));
    assertThat(routes.get(id).status()).isEqualTo("BROKEN");
    assertThat(routes.get(id).optOut()).isEqualTo("search=no");

    jdbc.update("DELETE FROM crawl_host");
    stubFor(get("/robots.txt").willReturn(aResponse().withStatus(503)));
    jdbc.update("UPDATE source_route SET status = 'PENDING', opt_out = NULL WHERE id = ?", id);
    assertThatThrownBy(() -> handler(w, crawling()).handle(task(id))).isInstanceOf(ServiceOutageException.class);
    assertThat(routes.get(id).status()).isEqualTo("PENDING");
  }

  @Test
  void aSwitchedOffFeedLayerLeavesAPublisherFeedAlone(WireMockRuntimeInfo w) {
    serveFeed(publisherFeed());
    long id = publisherRoute(w.getHttpBaseUrl() + "/feed.xml");
    MockEnvironment off = new MockEnvironment().withProperty("garrulus.layers.feed.enabled", "false");
    handler(w, EuropePmcSearchClientTest.http(), off).handle(task(id));
    assertThat(routes.get(id).status()).isEqualTo("PENDING");
    verify(0, anyRequestedFor(anyUrl()));
  }

  @Test
  void verifyRouteEndsDoneForARouteTheMergeDropped(WireMockRuntimeInfo w) throws Exception {
    long gone = route(onboarded, "OAI", oai(w, null));
    jdbc.update("DELETE FROM source_route WHERE id = ?", gone); // a duplicate route of the survivor is not moved
    handler(w).handle(task(gone)); // no exception: the task ends DONE, nothing is requested
    assertThat(routes.forSource(onboarded)).isEmpty();
  }

  // ---- HTML routes: a synthetic site (issues.html, issue/<key>.html) read by a test-only adapter ----

  /** Lists {@code a.issue} links and reads one {@code div.entry} per article; a test-only adapter stands in for the real ones (their own tests read fixtures). */
  static final class TestSite implements SiteAdapter {
    @Override public String id() { return "test-site"; }
    @Override public URI defaultBase() { return URI.create("https://example.invalid/"); }
    @Override public Duration revisit() { return Duration.ofDays(7); }
    @Override public int reread() { return 1; }
    @Override public Expectations expect() { return new Expectations(1, 0.9, 0, 0.95, null, java.time.Period.ofMonths(2)); }

    @Override
    public List<IssueRef> issues(SiteContext ctx) throws IOException {
      var doc = ctx.listing(ctx.base().resolve("issues.html"));
      List<IssueRef> out = new ArrayList<>();
      for (var a : doc.select("a.issue")) {
        out.add(new IssueRef(a.attr("data-key"), URI.create(a.absUrl("href")), a.text(), null));
      }
      return out;
    }

    @Override
    public IssueEntries entries(SiteContext ctx, IssueRef issue) throws IOException {
      var doc = ctx.page(issue.url());
      List<Entry> entries = new ArrayList<>();
      for (var e : doc.select("div.entry")) {
        entries.add(new Entry(e.selectFirst(".title").html(), List.of("Ann Example"), "12", issue.key(), null, null,
            null, e.selectFirst(".doi").text(), null, null, null));
      }
      return new IssueEntries(entries, List.of());
    }
  }

  private static void serveSite(String... issueKeys) {
    StringBuilder listing = new StringBuilder("<html><body><ul>");
    for (String k : issueKeys) {
      listing.append("<li><a class=\"issue\" data-key=\"").append(k).append("\" href=\"/issue/").append(k)
          .append(".html\">No. ").append(k).append("</a></li>");
    }
    stubFor(get(urlPathEqualTo("/issues.html")).willReturn(aResponse().withHeader("Content-Type", "text/html")
        .withBody(listing + "</ul></body></html>")));
  }

  private static void serveIssue(String key, int entries) {
    StringBuilder b = new StringBuilder("<html><body>");
    for (int i = 1; i <= entries; i++) {
      b.append("<div class=\"entry\"><h3 class=\"title\">On <i>Examplea</i> number ").append(i)
          .append("</h3><span class=\"doi\">10.5555/ex.").append(key).append('.').append(i).append("</span></div>");
    }
    stubFor(get(urlPathEqualTo("/issue/" + key + ".html")).willReturn(aResponse()
        .withHeader("Content-Type", "text/html").withBody(b + "</body></html>")));
  }

  private long htmlRoute(WireMockRuntimeInfo w, String adapter) {
    return route(onboarded, "HTML", "{\"adapter\":\"" + adapter + "\",\"base\":\"" + w.getHttpBaseUrl() + "/\"}");
  }

  @Test
  void htmlRoutePassesWithEntries(WireMockRuntimeInfo w) throws Exception {
    serveSite("2", "1");
    serveIssue("2", 3);
    long id = htmlRoute(w, "test-site");
    handler(w).handle(task(id));
    SourceRoute r = routes.get(id);
    assertThat(r.lastError()).isNull();
    assertThat(r.status()).isEqualTo("VERIFIED"); // the default rule: the rollout's pass onboards the journal
    assertThat(r.verifiedAt()).isNotNull();
    // only the newest issue was read
    verify(1, getRequestedFor(urlPathEqualTo("/issue/2.html")));
    verify(0, getRequestedFor(urlPathEqualTo("/issue/1.html")));
  }

  // ---- ZOBODAT routes: the real adapter against the hand-made fixtures, served by WireMock ----

  private static void serveZobodat() throws IOException {
    stubFor(get(urlPathEqualTo("/publikation_series.php")).withQueryParam("id", equalTo("21619"))
        .willReturn(aResponse().withHeader("Content-Type", "text/html; charset=utf-8").withBody(zobodatFixture("series-seidenspinner.html"))));
    stubFor(get(urlPathEqualTo("/publikation_volumes.php")).withQueryParam("id", equalTo("77477"))
        .willReturn(aResponse().withHeader("Content-Type", "text/html; charset=utf-8").withBody(zobodatFixture("volume-seidenspinner.html"))));
  }

  private static String zobodatFixture(String name) throws IOException {
    try (var in = VerifyRouteHandlerIT.class.getResourceAsStream("/zobodat/" + name)) {
      return new String(in.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
    }
  }

  private long zobodatRoute(WireMockRuntimeInfo w, long sourceId) {
    return route(sourceId, "HTML", "{\"adapter\":\"zobodat\",\"series\":21619,\"base\":\"" + w.getHttpBaseUrl() + "/\"}");
  }

  @Test
  void zobodatRouteVerifiesAgainstTheSeriesPage(WireMockRuntimeInfo w) throws Exception {
    serveZobodat();
    long id = zobodatRoute(w, onboarded);
    var adapter = new org.catalogueoflife.garrulus.indexer.layer.html.sites.ZobodatAdapter(
        new org.catalogueoflife.garrulus.indexer.zobodat.ZobodatProperties(true));
    handler(w, EuropePmcSearchClientTest.http(), new MockEnvironment(), adapter).handle(task(id));
    SourceRoute r = routes.get(id);
    assertThat(r.lastError()).isNull();
    assertThat(r.status()).isEqualTo("VERIFIED");
    verify(1, getRequestedFor(urlPathEqualTo("/publikation_series.php")));
    verify(1, getRequestedFor(urlPathEqualTo("/publikation_volumes.php"))); // the newest volume only
  }

  @Test
  void zobodatRouteOfAJournalOpenAlexHasStillGetsItsOnboardingPass(WireMockRuntimeInfo w) throws Exception {
    serveZobodat();
    long fresh = source("S101", false); // OpenAlex has it, not onboarded: another layer's route would be ACTIVE at once
    long other = route(fresh, "HTML", "{\"adapter\":\"test-site\",\"base\":\"" + w.getHttpBaseUrl() + "/\"}");
    serveSite("2");
    serveIssue("2", 3);
    handler(w).handle(task(other));
    assertThat(routes.get(other).status()).isEqualTo("ACTIVE");

    long id = zobodatRoute(w, fresh);
    var adapter = new org.catalogueoflife.garrulus.indexer.layer.html.sites.ZobodatAdapter(
        new org.catalogueoflife.garrulus.indexer.zobodat.ZobodatProperties(true));
    handler(w, EuropePmcSearchClientTest.http(), new MockEnvironment(), adapter).handle(task(id));
    // VERIFIED: the rollout's onboarding pass follows, and its end queues the route's backfill from the first year
    assertThat(routes.get(id).status()).isEqualTo("VERIFIED");
  }

  @Test
  void candidateZobodatRouteVerified(WireMockRuntimeInfo w) throws Exception {
    serveZobodat();
    long candidate = jdbc.queryForObject("INSERT INTO source (title, tier, origin, active) "
        + "VALUES ('Beitraege zur Kenntnis der wilden Seidenspinner', 'CANDIDATE', 'ZOBODAT', true) RETURNING id",
        Long.class);
    long id = zobodatRoute(w, candidate); // origin ADMIN here; the series job's is SEED, never a "found" origin
    jdbc.update("UPDATE source_route SET origin = 'SEED' WHERE id = ?", id);
    var adapter = new org.catalogueoflife.garrulus.indexer.layer.html.sites.ZobodatAdapter(
        new org.catalogueoflife.garrulus.indexer.zobodat.ZobodatProperties(true));
    try {
      handler(w, EuropePmcSearchClientTest.http(), new MockEnvironment(), adapter).handle(task(id));
      SourceRoute r = routes.get(id);
      assertThat(r.lastError()).isNull();
      assertThat(r.status()).isEqualTo("VERIFIED"); // so that its sampling reads it
      assertThat(r.verifiedAt()).isNotNull();
      verify(1, getRequestedFor(urlPathEqualTo("/publikation_series.php")));
      verify(1, getRequestedFor(urlPathEqualTo("/publikation_volumes.php")));
      // but a candidate's route is not harvested: the rollout takes the routes of followed journals only
      assertThat(routes.listRollout(100)).extracting(SourceRoute::id).doesNotContain(id);
      jdbc.update("UPDATE source SET tier = 'FOLLOWED' WHERE id = ?", candidate);
      assertThat(routes.listRollout(100)).extracting(SourceRoute::id).contains(id); // promoted: the rollout takes it
    } finally {
      jdbc.update("DELETE FROM source_route WHERE source_id = ?", candidate); // other ITs count candidates
      jdbc.update("DELETE FROM source WHERE id = ?", candidate);
    }
  }

  @Test
  void zobodatSwitchOffLeavesTheRouteAsItIsAndDefersTheTask(WireMockRuntimeInfo w) throws Exception {
    serveZobodat();
    long id = zobodatRoute(w, onboarded);
    var off = new org.catalogueoflife.garrulus.indexer.layer.html.sites.ZobodatAdapter(
        org.catalogueoflife.garrulus.indexer.zobodat.ZobodatProperties.OFF);
    assertThatThrownBy(() -> handler(w, EuropePmcSearchClientTest.http(), new MockEnvironment(), off).handle(task(id)))
        .isInstanceOf(org.catalogueoflife.garrulus.indexer.task.ServiceOutageException.class);
    SourceRoute r = routes.get(id);
    assertThat(r.status()).isEqualTo("PENDING");
    assertThat(r.lastError()).isNull();
    verify(0, anyRequestedFor(anyUrl()));
  }

  @Test
  void unknownAdapterFailsVerification(WireMockRuntimeInfo w) throws Exception {
    long id = htmlRoute(w, "no-such-site");
    handler(w).handle(task(id));
    SourceRoute r = routes.get(id);
    assertThat(r.status()).isEqualTo("BROKEN");
    assertThat(r.lastError()).isEqualTo("unknown adapter: no-such-site");
    verify(0, anyRequestedFor(anyUrl()));
  }

  @Test
  void emptyIssueFailsVerification(WireMockRuntimeInfo w) throws Exception {
    serveSite("2");
    serveIssue("2", 0);
    long id = htmlRoute(w, "test-site");
    handler(w).handle(task(id));
    SourceRoute r = routes.get(id);
    assertThat(r.status()).isEqualTo("BROKEN");
    assertThat(r.lastError()).startsWith("issue 2: ").contains("0 entries");
  }

  @Test
  void emptyListingFailsVerification(WireMockRuntimeInfo w) throws Exception {
    serveSite();
    long id = htmlRoute(w, "test-site");
    handler(w).handle(task(id));
    assertThat(routes.get(id).status()).isEqualTo("BROKEN");
    assertThat(routes.get(id).lastError()).isEqualTo("listing: no issues listed");
  }

  @Test
  void verificationStoresNothing(WireMockRuntimeInfo w) throws Exception {
    serveSite("2", "1");
    serveIssue("2", 3);
    long id = htmlRoute(w, "test-site");
    handler(w).handle(task(id));
    assertThat(routes.get(id).status()).isEqualTo("VERIFIED");
    assertThat(jdbc.queryForObject("SELECT count(*) FROM work", Integer.class)).isZero();
    assertThat(jdbc.queryForObject("SELECT count(*) FROM html_issue", Integer.class)).isZero();
    assertThat(jdbc.queryForObject("SELECT count(*) FROM html_route", Integer.class)).isZero();
    assertThat(routes.httpState(id)).satisfies(h -> assertThat(h.etag()).isNull());
  }

  @Test
  void passingVerifyResetsHtmlRouteState(WireMockRuntimeInfo w) throws Exception {
    serveSite("2", "1");
    serveIssue("2", 3);
    long id = htmlRoute(w, "test-site");
    Instant visit = Instant.parse("2026-12-01T08:00:00Z");
    Instant newIssue = Instant.parse("2026-11-20T08:00:00Z");
    // a listing that once held 40 issues, and a route BROKEN by two failed visits since
    htmlState.upsertRoute(new HtmlRoute(id, 40, visit, newIssue, 2));
    routes.setStatus(id, "BROKEN", "listing: 2 issues listed, was 40");
    handler(w).handle(task(id));
    SourceRoute r = routes.get(id);
    assertThat(r.status()).isEqualTo("VERIFIED");
    assertThat(r.lastError()).isNull();
    assertThat(htmlState.route(id)).isEqualTo(new HtmlRoute(id, null, visit, newIssue, 0));
  }

  @Test
  void failingVerifyKeepsHtmlRouteState(WireMockRuntimeInfo w) throws Exception {
    serveSite("2");
    serveIssue("2", 0);
    long id = htmlRoute(w, "test-site");
    Instant visit = Instant.parse("2026-12-01T08:00:00Z");
    htmlState.upsertRoute(new HtmlRoute(id, 40, visit, null, 1));
    handler(w).handle(task(id));
    assertThat(routes.get(id).status()).isEqualTo("BROKEN");
    assertThat(htmlState.route(id)).isEqualTo(new HtmlRoute(id, 40, visit, null, 1));
  }

  @Test
  void htmlRobotsDisallowMarksBroken(WireMockRuntimeInfo w) throws Exception {
    serveSite("2");
    serveIssue("2", 3);
    stubFor(get("/robots.txt").willReturn(ok("User-agent: *\nDisallow: /issues.html\n").withHeader("Content-Type", "text/plain")));
    long id = route(onboarded, "HTML", "{\"adapter\":\"test-site\",\"base\":\"http://127.0.0.1:" + w.getHttpPort() + "/\"}");
    handler(w, crawling()).handle(task(id));
    SourceRoute r = routes.get(id);
    assertThat(r.status()).isEqualTo("BROKEN");
    assertThat(r.lastError()).contains("robots.txt");
    verify(0, getRequestedFor(urlPathEqualTo("/issues.html")));
  }

  @Test
  void htmlSearchOptOutIsRecorded(WireMockRuntimeInfo w) throws Exception {
    serveSite("2");
    serveIssue("2", 3);
    stubFor(get("/robots.txt").willReturn(ok("User-agent: *\nContent-Signal: search=no\nAllow: /\n")
        .withHeader("Content-Type", "text/plain")));
    long id = route(onboarded, "HTML", "{\"adapter\":\"test-site\",\"base\":\"http://127.0.0.1:" + w.getHttpPort() + "/\"}");
    handler(w, crawling()).handle(task(id));
    assertThat(routes.get(id).status()).isEqualTo("BROKEN");
    assertThat(routes.get(id).optOut()).isEqualTo("search=no");
  }

  @Test
  void htmlRobotsUnavailableDefersTheTask(WireMockRuntimeInfo w) throws Exception {
    serveSite("2");
    stubFor(get("/robots.txt").willReturn(aResponse().withStatus(503)));
    long id = route(onboarded, "HTML", "{\"adapter\":\"test-site\",\"base\":\"http://127.0.0.1:" + w.getHttpPort() + "/\"}");
    assertThatThrownBy(() -> handler(w, crawling()).handle(task(id))).isInstanceOf(ServiceOutageException.class);
    assertThat(routes.get(id).status()).isEqualTo("PENDING");
  }

  @Test
  void htmlServerErrorDefersTheTask(WireMockRuntimeInfo w) throws Exception {
    stubFor(get(urlPathEqualTo("/issues.html")).willReturn(aResponse().withStatus(503)));
    long id = htmlRoute(w, "test-site");
    assertThatThrownBy(() -> handler(w).handle(task(id))).isInstanceOf(ServiceOutageException.class);
    assertThat(routes.get(id).status()).isEqualTo("PENDING");
  }

  @Test
  void htmlNotFoundIsBrokenWithTheReason(WireMockRuntimeInfo w) throws Exception {
    stubFor(get(urlPathEqualTo("/issues.html")).willReturn(aResponse().withStatus(404)));
    long id = htmlRoute(w, "test-site");
    handler(w).handle(task(id));
    assertThat(routes.get(id).status()).isEqualTo("BROKEN");
    assertThat(routes.get(id).lastError()).contains("404");
  }
}

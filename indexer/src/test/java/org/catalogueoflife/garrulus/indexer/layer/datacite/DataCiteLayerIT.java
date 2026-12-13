package org.catalogueoflife.garrulus.indexer.layer.datacite;

import static com.github.tomakehurst.wiremock.client.WireMock.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.github.tomakehurst.wiremock.junit5.WireMockRuntimeInfo;
import com.github.tomakehurst.wiremock.junit5.WireMockTest;
import java.io.IOException;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.catalogueoflife.garrulus.finder.api.FinderJson;
import org.catalogueoflife.garrulus.indexer.AbstractPostgresIT;
import org.catalogueoflife.garrulus.indexer.TestHttpClients;
import org.catalogueoflife.garrulus.indexer.harvest.HarvestOutage;
import org.catalogueoflife.garrulus.indexer.http.PoliteHttp;
import org.catalogueoflife.garrulus.indexer.layer.LayerHarvestHandler;
import org.catalogueoflife.garrulus.indexer.layer.LayerJob;
import org.catalogueoflife.garrulus.indexer.layer.LayerMode;
import org.catalogueoflife.garrulus.indexer.layer.LayerWriter;
import org.catalogueoflife.garrulus.indexer.layer.oai.OaiLayer;
import org.catalogueoflife.garrulus.indexer.route.RouteLifecycle;
import org.catalogueoflife.garrulus.indexer.route.VerifyRouteHandler;
import org.catalogueoflife.garrulus.indexer.task.NonRetryableTaskException;
import org.catalogueoflife.garrulus.store.harvest.HarvestRunMapper;
import org.catalogueoflife.garrulus.store.ident.WorkIdentifierMapper;
import org.catalogueoflife.garrulus.store.route.SourceRoute;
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
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;

@WireMockTest
class DataCiteLayerIT extends AbstractPostgresIT {

  private static final String JSON_API = "application/vnd.api+json";
  /** The cursor the first page offers (opaque to us). */
  private static final String CURSOR2 = "MTY1MTc3NTU2OTAwMCwxMC41NzgwMC9mYXVuaXRheHlzLTEwKDI0KQ";

  @Autowired LayerWriter writer;
  @Autowired TaskQueue queue;
  @Autowired HarvestRunMapper runs;
  @Autowired SourceRouteMapper routes;
  @Autowired SourceMapper sources;
  @Autowired WorkMapper works;
  @Autowired WorkIdentifierMapper identifiers;
  @Autowired org.catalogueoflife.garrulus.indexer.layer.html.HtmlLayer htmlLayer;
  @Autowired org.catalogueoflife.garrulus.store.html.HtmlStateMapper htmlState;
  @Autowired HarvestOutage outage;
  @Autowired Clock clock;
  @Autowired JdbcTemplate jdbc;
  @Autowired RouteLifecycle lifecycle;
  @Autowired OaiLayer oaiLayer;

  long sourceId;
  long routeId;

  @BeforeEach
  void clean() {
    jdbc.update("DELETE FROM task");
    jdbc.update("DELETE FROM harvest_run");
    jdbc.update("DELETE FROM work");
    jdbc.update("DELETE FROM source_route");
    jdbc.update("DELETE FROM source");
    sourceId = jdbc.queryForObject("INSERT INTO source (issn_l, title, tier, origin, onboarded_at, active) "
        + "VALUES ('0750-8069', 'Faunitaxys', 'FOLLOWED', 'MANUAL', now(), true) RETURNING id", Long.class);
  }

  private static PoliteHttp http() {
    return new PoliteHttp(TestHttpClients.production(), Map.of("localhost", Duration.ZERO), PoliteHttp.userAgent(),
        Clock.systemUTC(), d -> { });
  }

  private void route(String config) {
    routeId = jdbc.queryForObject("INSERT INTO source_route (source_id, layer, config, status, origin) VALUES "
        + "(?, 'DATACITE', ?::jsonb, 'ACTIVE', 'ADMIN') RETURNING id", Long.class, sourceId, config);
  }

  private DataCiteLayer layer(WireMockRuntimeInfo w) {
    return new DataCiteLayer(http(), routes, w.getHttpBaseUrl());
  }

  private HarvestDataCiteHandler handler(WireMockRuntimeInfo w) {
    return new HarvestDataCiteHandler(writer, queue, runs, routes, sources, outage, clock, new MockEnvironment(),
        layer(w), lifecycle);
  }

  private void run(HarvestDataCiteHandler h) throws Exception {
    LocalDate from = LocalDate.of(2026, 11, 1);
    queue.enqueue(h.type(), LayerHarvestHandler.firstPayload("r" + routeId, routeId, List.of(sourceId), from, null,
        LayerMode.LIVE), TaskPriority.LIVE, "datacite-test-" + System.nanoTime());
    for (List<Task> t = queue.claim(Set.of(h.type()), "test", 1); !t.isEmpty();
        t = queue.claim(Set.of(h.type()), "test", 1)) {
      h.handle(t.getFirst());
      queue.complete(t.getFirst().id(), t.getFirst().attempts());
    }
  }

  /** A fixture whose {@code links.next} (if any) points at the test server, with {@code next} as its cursor. */
  private static String withNext(WireMockRuntimeInfo w, String fixture, String cursor) throws IOException {
    JsonNode root = FinderJson.mapper().readTree(DataCiteRecordsTest.fixture(fixture));
    ObjectNode links = (ObjectNode) root.path("links");
    if (cursor == null) links.remove("next");
    else links.put("next", w.getHttpBaseUrl() + "/dois?page%5Bcursor%5D=" + cursor + "&page%5Bsize%5D=200&prefix=10.57800");
    return FinderJson.mapper().writeValueAsString(root);
  }

  private static void stubDois(String body, String cursor) {
    var m = get(urlPathEqualTo("/dois")).withQueryParam("page[cursor]", equalTo(cursor));
    stubFor(m.willReturn(aResponse().withHeader("Content-Type", JSON_API).withBody(body)));
  }

  @Test
  void prefixRouteFollowsCursorPages(WireMockRuntimeInfo w) throws Exception {
    route("{\"prefix\":\"10.57800\"}");
    stubDois(withNext(w, "dc-faunitaxys.json", CURSOR2), "1");
    stubDois(withNext(w, "dc-bullshf.json", null), CURSOR2);
    run(handler(w));

    verify(1, getRequestedFor(urlPathEqualTo("/dois")).withHeader("Accept", equalTo(JSON_API))
        .withQueryParam("prefix", equalTo("10.57800"))
        .withQueryParam("query", equalTo("updated:[2026-11-01T00:00:00Z TO *]"))
        .withQueryParam("page[cursor]", equalTo("1"))
        .withQueryParam("page[size]", equalTo("200")));
    // the cursor link drops the filter: the second request carries it again
    verify(1, getRequestedFor(urlPathEqualTo("/dois"))
        .withQueryParam("prefix", equalTo("10.57800"))
        .withQueryParam("query", equalTo("updated:[2026-11-01T00:00:00Z TO *]"))
        .withQueryParam("page[cursor]", equalTo(CURSOR2))
        .withQueryParam("page[size]", equalTo("200")));
    assertThat(jdbc.queryForList("SELECT doi FROM work WHERE source_id = ? ORDER BY doi", String.class, sourceId))
        .containsExactly("10.48716/bullshf.189-15", "10.57800/faunitaxys-10(18)", "10.57800/faunitaxys-10(24)");
    Map<String, Object> row = jdbc.queryForMap("SELECT year, license, abstract_jats_source, meta_layer, language "
        + "FROM work WHERE doi = '10.57800/faunitaxys-10(18)'");
    assertThat(row).containsEntry("year", 2022).containsEntry("license", "cc-by-nc-nd")
        .containsEntry("abstract_jats_source", "DATACITE").containsEntry("meta_layer", "DATACITE")
        .containsEntry("language", "en");
    // the French title and abstract are kept as parallel versions
    assertThat(jdbc.queryForObject("SELECT count(*) FROM work_text WHERE kind = 'PARALLEL' AND lang = 'fr'",
        Long.class)).isEqualTo(4);
    // a DataCite work carries its DOI only
    assertThat(jdbc.queryForList("SELECT DISTINCT scheme FROM work_identifier", String.class)).containsExactly("DOI");
    assertThat(runs.recent(1).getFirst().state()).isEqualTo("DONE");
    assertThat(routes.get(routeId).lastOk()).isNotNull();
  }

  @Test
  void clientRouteUsesClientIdAndTheRoutesQuery(WireMockRuntimeInfo w) throws Exception {
    route("{\"client\":\"shf.croaa\",\"query\":\"publisher:Herp*\"}");
    stubDois(withNext(w, "dc-bullshf.json", null), "1");
    run(handler(w));

    verify(1, getRequestedFor(urlPathEqualTo("/dois")).withQueryParam("client-id", equalTo("shf.croaa"))
        .withQueryParam("query", equalTo("updated:[2026-11-01T00:00:00Z TO *] AND (publisher:Herp*)")));
    verify(0, getRequestedFor(urlPathEqualTo("/dois")).withQueryParam("prefix", matching(".*")));
    assertThat(jdbc.queryForObject("SELECT count(*) FROM work", Long.class)).isEqualTo(1);
  }

  @Test
  void theWindowEndsWhereTheJobEnds(WireMockRuntimeInfo w) throws Exception {
    route("{\"prefix\":\"10.48716\"}");
    stubDois(withNext(w, "dc-bullshf.json", null), "1");
    LayerJob job = new LayerJob(Layer.DATACITE, "r" + routeId, routeId, List.of(sourceId), LocalDate.of(2026, 1, 1),
        LocalDate.of(2026, 6, 30), LayerMode.BACKFILL, 1);
    assertThat(layer(w).page(job, null).works()).hasSize(1);
    verify(1, getRequestedFor(urlPathEqualTo("/dois")).withQueryParam("query",
        equalTo("updated:[2026-01-01T00:00:00Z TO 2026-06-30T23:59:59Z]")));
  }

  private static String cursor(long ms, String doi) {
    return java.util.Base64.getUrlEncoder().withoutPadding()
        .encodeToString((ms + "," + doi).getBytes(java.nio.charset.StandardCharsets.UTF_8));
  }

  private void assertEndedLikeANormalEnd(int requests) {
    assertThat(runs.recent(1).getFirst().state()).isEqualTo("DONE");
    assertThat(routes.get(routeId).lastOk()).isNotNull(); // lastPage ran
    assertThat(jdbc.queryForObject("SELECT count(*) FROM task WHERE state IN ('QUEUED', 'RUNNING') "
        + "AND type = 'HARVEST_DATACITE'", Long.class)).isZero();
    verify(requests, getRequestedFor(urlPathEqualTo("/dois")));
  }

  @Test
  void aRepeatedCursorEndsTheJob(WireMockRuntimeInfo w) throws Exception {
    route("{\"prefix\":\"10.57800\"}");
    stubDois(withNext(w, "dc-faunitaxys.json", CURSOR2), "1");
    stubDois(withNext(w, "dc-bullshf.json", CURSOR2), CURSOR2); // the same cursor again
    run(handler(w));

    assertEndedLikeANormalEnd(2);
    assertThat(jdbc.queryForObject("SELECT count(*) FROM work", Long.class)).isEqualTo(3);
  }

  @Test
  void aCursorThatGoesBackEndsTheJob(WireMockRuntimeInfo w) throws Exception {
    route("{\"prefix\":\"10.57800\"}");
    String a = cursor(1651775569000L, "10.57800/a");
    String b = cursor(1651775569000L, "10.57800/b");
    String earlier = cursor(1651775568999L, "10.57800/z");
    stubDois(withNext(w, "dc-faunitaxys.json", b), "1"); // an undecodable cursor is followed
    stubDois(withNext(w, "dc-bullshf.json", a), b); // a < b in the same millisecond: back
    run(handler(w));
    assertEndedLikeANormalEnd(2);

    // an earlier millisecond goes back too, a later one (or the same with a greater DOI) goes on
    assertThat(DataCiteLayer.advances(b, earlier)).isFalse();
    assertThat(DataCiteLayer.advances(a, b)).isTrue();
    assertThat(DataCiteLayer.advances(a, cursor(1651775569001L, "10.57800/0"))).isTrue();
    assertThat(DataCiteLayer.advances(b, b)).isFalse();
    assertThat(DataCiteLayer.advances("1", CURSOR2)).isTrue();
    assertThat(DataCiteLayer.advances(CURSOR2, "opaque")).isTrue(); // one that does not decode is followed
  }

  @Test
  void anEmptyPageWithANextLinkEndsTheJob(WireMockRuntimeInfo w) throws Exception {
    route("{\"prefix\":\"10.57800\"}");
    JsonNode root = FinderJson.mapper().readTree(withNext(w, "dc-faunitaxys.json", CURSOR2));
    ((ObjectNode) root).putArray("data");
    stubDois(FinderJson.mapper().writeValueAsString(root), "1");
    run(handler(w));

    assertEndedLikeANormalEnd(1);
    assertThat(jdbc.queryForObject("SELECT count(*) FROM work", Long.class)).isZero();
  }

  @Test
  void urlHostMustBeAHostName(WireMockRuntimeInfo w) {
    for (String bad : List.of("https://klapalekiana.cz", "klapalekiana.cz/cz", "localhost", "Klapalekiana.cz", "a b.cz")) {
      assertThat(DataCiteLayer.problem(FinderJson.mapper().readTree("{\"prefix\":\"10.83318\",\"urlHost\":\"" + bad
          + "\"}"))).as(bad).isEqualTo("urlHost must be a host name such as klapalekiana.cz");
    }
    assertThat(DataCiteLayer.problem(FinderJson.mapper().readTree(
        "{\"prefix\":\"10.83318\",\"urlHost\":\"klapalekiana.cz\"}"))).isNull();
    route("{\"prefix\":\"10.83318\",\"urlHost\":\"https://klapalekiana.cz\"}");
    verifyRoute(w);
    assertThat(routes.get(routeId).lastError()).isEqualTo("urlHost must be a host name such as klapalekiana.cz");
    verify(0, getRequestedFor(anyUrl()));
  }

  @Test
  void foreignNextLinkRefused(WireMockRuntimeInfo w) throws Exception {
    route("{\"prefix\":\"10.57800\"}");
    JsonNode root = FinderJson.mapper().readTree(DataCiteRecordsTest.fixture("dc-faunitaxys.json"));
    ((ObjectNode) root.path("links")).put("next", "http://evil.example.invalid/dois?page%5Bcursor%5D=" + CURSOR2);
    stubDois(FinderJson.mapper().writeValueAsString(root), "1");

    assertThatThrownBy(() -> run(handler(w))).isInstanceOf(NonRetryableTaskException.class)
        .hasMessageContaining("another host");
    assertThat(routes.get(routeId).status()).isEqualTo("BROKEN");
    assertThat(jdbc.queryForObject("SELECT count(*) FROM work", Long.class)).isZero();
    verify(1, getRequestedFor(urlPathEqualTo("/dois")));
  }

  @Test
  void aNextLinkWithoutCursorIsRefused(WireMockRuntimeInfo w) throws Exception {
    route("{\"prefix\":\"10.57800\"}");
    JsonNode root = FinderJson.mapper().readTree(DataCiteRecordsTest.fixture("dc-faunitaxys.json"));
    ((ObjectNode) root.path("links")).put("next", w.getHttpBaseUrl() + "/dois?page%5Bnumber%5D=2&prefix=10.57800");
    stubDois(FinderJson.mapper().writeValueAsString(root), "1");
    assertThatThrownBy(() -> run(handler(w))).isInstanceOf(NonRetryableTaskException.class)
        .hasMessageContaining("cursor");
  }

  @Test
  void urlHostRouteStoresOnlyItsJournal(WireMockRuntimeInfo w) throws Exception {
    route("{\"prefix\":\"10.83318\",\"urlHost\":\"klapalekiana.cz\"}");
    JsonNode root = FinderJson.mapper().readTree(DataCiteRecordsTest.fixture("dc-klapalekiana.json"));
    ((ObjectNode) root.path("data").get(1).path("attributes")).put("url", "https://example.org/other-journal/1");
    ((ObjectNode) root.path("links")).remove("next");
    stubDois(FinderJson.mapper().writeValueAsString(root), "1");
    run(handler(w));

    assertThat(jdbc.queryForList("SELECT doi FROM work", String.class)).containsExactly("10.83318/gwvy-hp22");
    assertThat(runs.recent(1).getFirst().state()).isEqualTo("DONE");
  }

  @Test
  void typesOfTheRouteAreRespected(WireMockRuntimeInfo w) throws Exception {
    route("{\"prefix\":\"10.48716\",\"types\":[\"Dataset\"]}");
    stubDois(withNext(w, "dc-bullshf.json", null), "1");
    run(handler(w));
    assertThat(jdbc.queryForObject("SELECT count(*) FROM work", Long.class)).isZero();
  }

  @Test
  void aRouteNeedsOneOfPrefixAndClient(WireMockRuntimeInfo w) {
    route("{\"prefix\":\"10.1234\",\"client\":\"a.b\"}");
    LayerJob job = new LayerJob(Layer.DATACITE, "r" + routeId, routeId, List.of(sourceId), LocalDate.of(2026, 1, 1),
        null, LayerMode.LIVE, 1);
    assertThatThrownBy(() -> layer(w).page(job, null)).isInstanceOf(NonRetryableTaskException.class)
        .hasMessageContaining("only one of prefix and client");
    verify(0, getRequestedFor(anyUrl()));
  }

  private VerifyRouteHandler verifier(WireMockRuntimeInfo w) {
    return new VerifyRouteHandler(http(), routes, sources, oaiLayer, outage, queue, clock, new MockEnvironment(), works, identifiers,
        htmlLayer, htmlState, w.getHttpBaseUrl(), w.getHttpBaseUrl(), w.getHttpBaseUrl(),
        w.getHttpBaseUrl());
  }

  private void verifyRoute(WireMockRuntimeInfo w) {
    verifier(w).handle(new Task(0, VerifyRouteHandler.TYPE, "{\"routeId\":" + routeId + "}", TaskPriority.LIVE,
        TaskState.RUNNING, 1, null, null, null, null, null, null));
  }

  @Test
  void emptyPrefixFailsVerification(WireMockRuntimeInfo w) throws Exception {
    route("{\"prefix\":\"10.99999\"}");
    stubFor(get(urlPathEqualTo("/dois")).willReturn(aResponse().withHeader("Content-Type", JSON_API)
        .withBody(DataCiteRecordsTest.fixture("dc-empty.json"))));
    verifyRoute(w);

    SourceRoute r = routes.get(routeId);
    assertThat(r.status()).isEqualTo("BROKEN");
    assertThat(r.lastError()).isEqualTo("DataCite has no matching records for this route");
    verify(1, getRequestedFor(urlPathEqualTo("/dois")).withQueryParam("prefix", equalTo("10.99999")));
  }

  @Test
  void aPrefixWithArticlesIsVerified(WireMockRuntimeInfo w) throws Exception {
    route("{\"prefix\":\"10.57800\"}");
    stubFor(get(urlPathEqualTo("/dois")).willReturn(aResponse().withHeader("Content-Type", JSON_API)
        .withBody(withNext(w, "dc-faunitaxys.json", null))));
    verifyRoute(w);

    SourceRoute r = routes.get(routeId);
    assertThat(r.lastError()).isNull();
    assertThat(r.verifiedAt()).isNotNull();
    assertThat(r.status()).isEqualTo("ACTIVE"); // an ACTIVE route keeps its status
  }

  @Test
  void verificationDoesNotCountUnmappedLicences(WireMockRuntimeInfo w) throws Exception {
    route("{\"prefix\":\"10.57800\"}");
    var doc = (tools.jackson.databind.node.ObjectNode) org.catalogueoflife.garrulus.finder.api.FinderJson.mapper()
        .readTree(withNext(w, "dc-faunitaxys.json", null));
    for (var rec : doc.path("data")) {
      ((tools.jackson.databind.node.ObjectNode) rec.path("attributes")).putArray("rightsList").addObject()
          .put("rightsUri", "https://example.org/unmapped-terms");
    }
    org.catalogueoflife.garrulus.indexer.licence.LicenceMisses.reset();
    stubFor(get(urlPathEqualTo("/dois")).willReturn(aResponse().withHeader("Content-Type", JSON_API)
        .withBody(doc.toString())));
    verifyRoute(w);
    assertThat(routes.get(routeId).lastError()).isNull();
    assertThat(org.catalogueoflife.garrulus.indexer.licence.LicenceMissesAccess.drainValues()).isEmpty();
    // the same records in a harvest do count them
    for (var rec : doc.path("data")) {
      org.catalogueoflife.garrulus.indexer.layer.datacite.DataCiteRecords.toHarvested(rec, 1L,
          org.catalogueoflife.garrulus.indexer.layer.datacite.DataCiteRecords.DEFAULT_TYPES, null);
    }
    assertThat(org.catalogueoflife.garrulus.indexer.licence.LicenceMissesAccess.drainValues())
        .anyMatch(v -> v.startsWith("DATACITE https://example.org/unmapped-terms"));
  }

  @Test
  void aPrefixWhoseRecordsAreAllOfAnotherHostFailsVerification(WireMockRuntimeInfo w) throws Exception {
    route("{\"prefix\":\"10.83318\",\"urlHost\":\"other-journal.cz\"}");
    stubFor(get(urlPathEqualTo("/dois")).willReturn(aResponse().withHeader("Content-Type", JSON_API)
        .withBody(withNext(w, "dc-klapalekiana.json", null))));
    verifyRoute(w);
    assertThat(routes.get(routeId).lastError()).isEqualTo("DataCite has no matching records for this route");
  }

  @Test
  void aRouteWithoutPrefixOrClientFailsVerification(WireMockRuntimeInfo w) {
    route("{}");
    verifyRoute(w);
    assertThat(routes.get(routeId).lastError()).isEqualTo("prefix or client is needed in the route config");
    verify(0, getRequestedFor(anyUrl()));
  }
}

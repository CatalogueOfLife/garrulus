package org.catalogueoflife.garrulus.indexer.layer.zenodo;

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
import org.catalogueoflife.garrulus.indexer.layer.HarvestedWork;
import org.catalogueoflife.garrulus.indexer.layer.LayerHarvestHandler;
import org.catalogueoflife.garrulus.indexer.layer.LayerJob;
import org.catalogueoflife.garrulus.indexer.layer.LayerMode;
import org.catalogueoflife.garrulus.indexer.layer.LayerWriter;
import org.catalogueoflife.garrulus.indexer.layer.oai.OaiLayer;
import org.catalogueoflife.garrulus.indexer.route.RouteLifecycle;
import org.catalogueoflife.garrulus.indexer.route.VerifyRouteHandler;
import org.catalogueoflife.garrulus.indexer.task.NonRetryableTaskException;
import org.catalogueoflife.garrulus.store.harvest.HarvestRunMapper;
import org.catalogueoflife.garrulus.store.ident.IdScheme;
import org.catalogueoflife.garrulus.store.ident.WorkIdentifierMapper;
import org.catalogueoflife.garrulus.store.route.SourceRoute;
import org.catalogueoflife.garrulus.store.route.SourceRouteMapper;
import org.catalogueoflife.garrulus.store.source.SourceMapper;
import org.catalogueoflife.garrulus.store.task.Task;
import org.catalogueoflife.garrulus.store.task.TaskPriority;
import org.catalogueoflife.garrulus.store.task.TaskQueue;
import org.catalogueoflife.garrulus.store.task.TaskState;
import org.catalogueoflife.garrulus.store.work.Layer;
import org.catalogueoflife.garrulus.store.work.Work;
import org.catalogueoflife.garrulus.store.work.WorkMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.env.MockEnvironment;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

@WireMockTest
class ZenodoLayerIT extends AbstractPostgresIT {

  private static final String RDM = "application/vnd.inveniordm.v1+json";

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
        + "VALUES ('1759-0116', 'ZooNova', 'FOLLOWED', 'MANUAL', now(), true) RETURNING id", Long.class);
  }

  private static PoliteHttp http() {
    return new PoliteHttp(TestHttpClients.production(), Map.of("localhost", Duration.ZERO), PoliteHttp.userAgent(),
        Clock.systemUTC(), d -> { });
  }

  private void route(String config) {
    routeId = jdbc.queryForObject("INSERT INTO source_route (source_id, layer, config, status, origin) VALUES "
        + "(?, 'ZENODO', ?::jsonb, 'ACTIVE', 'ADMIN') RETURNING id", Long.class, sourceId, config);
  }

  private ZenodoLayer layer(WireMockRuntimeInfo w) {
    return new ZenodoLayer(http(), routes, w.getHttpBaseUrl());
  }

  private HarvestZenodoHandler handler(WireMockRuntimeInfo w) {
    return new HarvestZenodoHandler(writer, queue, runs, routes, sources, outage, clock, new MockEnvironment(),
        layer(w), lifecycle);
  }

  private void run(HarvestZenodoHandler h) throws Exception {
    LocalDate from = LocalDate.of(2026, 11, 1);
    queue.enqueue(h.type(), LayerHarvestHandler.firstPayload("r" + routeId, routeId, List.of(sourceId), from, null,
        LayerMode.LIVE), TaskPriority.LIVE, "zenodo-test-" + System.nanoTime());
    for (List<Task> t = queue.claim(Set.of(h.type()), "test", 1); !t.isEmpty();
        t = queue.claim(Set.of(h.type()), "test", 1)) {
      h.handle(t.getFirst());
      queue.complete(t.getFirst().id(), t.getFirst().attempts());
    }
  }

  private static void stubJson(String path, String body) {
    stubFor(get(urlPathEqualTo(path)).willReturn(aResponse().withHeader("Content-Type", RDM).withBody(body)));
  }

  /** {@code n} article records (copies of the zoonova record, each with its own id and DOI), as page {@code next}. */
  private static String page(int n, int firstId, boolean next) throws IOException {
    JsonNode page = FinderJson.mapper().readTree(ZenodoRecordsTest.fixture("rdm-z2-zoonova.json"));
    JsonNode tpl = page.path("hits").path("hits").get(0);
    ArrayNode hits = FinderJson.mapper().createArrayNode();
    for (int i = 0; i < n; i++) {
      ObjectNode r = (ObjectNode) tpl.deepCopy();
      String id = String.valueOf(firstId + i);
      r.put("id", id);
      ((ObjectNode) r.path("pids").path("doi")).put("identifier", "10.5281/zenodo." + id);
      ((ObjectNode) r.path("metadata")).put("title", "Article number " + id + " of the ZooNova test journal");
      hits.add(r);
    }
    ObjectNode root = FinderJson.mapper().createObjectNode();
    root.putObject("hits").set("hits", hits);
    if (next) root.putObject("links").put("next", "https://zenodo.org/api/records?page=2");
    return FinderJson.mapper().writeValueAsString(root);
  }

  /** Records of the zoonova template with the given journal titles (null: no journal title), as one last page. */
  private static String pageOfJournals(int firstId, String... journalTitles) throws IOException {
    JsonNode page = FinderJson.mapper().readTree(page(journalTitles.length, firstId, false));
    for (int i = 0; i < journalTitles.length; i++) {
      ObjectNode cf = (ObjectNode) page.path("hits").path("hits").get(i).path("custom_fields");
      if (journalTitles[i] == null) cf.remove("journal:journal");
      else ((ObjectNode) cf.path("journal:journal")).put("title", journalTitles[i]);
    }
    return FinderJson.mapper().writeValueAsString(page);
  }

  @Test
  void communityRouteStoresArticlesWithAbstracts(WireMockRuntimeInfo w) throws Exception {
    route("{\"community\":\"zoonova\"}");
    stubJson("/api/communities/zoonova/records", ZenodoRecordsTest.fixture("rdm-z2-zoonova.json"));
    run(handler(w));

    verify(1, getRequestedFor(urlPathEqualTo("/api/communities/zoonova/records"))
        .withHeader("Accept", equalTo(RDM))
        .withQueryParam("type", equalTo("publication"))
        .withQueryParam("subtype", equalTo("article"))
        .withQueryParam("sort", equalTo("newest"))
        .withQueryParam("size", equalTo("25"))
        .withQueryParam("page", equalTo("1"))
        .withQueryParam("q", equalTo("created:[2026-11-01 TO *]")));
    assertThat(jdbc.queryForObject("SELECT count(*) FROM work WHERE source_id = ?", Long.class, sourceId)).isEqualTo(1);
    Map<String, Object> row = jdbc.queryForMap("SELECT doi, issue, pages, license, abstract_jats_source, meta_layer "
        + "FROM work WHERE source_id = ?", sourceId);
    assertThat(row).containsEntry("doi", "10.5281/zenodo.23604359").containsEntry("issue", "55")
        .containsEntry("pages", "1-5").containsEntry("license", "cc-by")
        .containsEntry("abstract_jats_source", "ZENODO").containsEntry("meta_layer", "ZENODO");
    assertThat(jdbc.queryForObject("SELECT abstract_jats FROM work WHERE source_id = ?", String.class, sourceId))
        .contains("<jats:italic>Rhipidia (Rhipidia) domestica</jats:italic>");
    assertThat(jdbc.queryForList("SELECT value FROM work_identifier WHERE scheme = 'ZENODO'", String.class))
        .containsExactly("23604359");
    assertThat(runs.recent(1).getFirst().state()).isEqualTo("DONE");
    assertThat(routes.get(routeId).lastOk()).isNotNull();
  }

  @Test
  void journalTitleRouteQueriesTheTitle(WireMockRuntimeInfo w) throws Exception {
    route("{\"journalTitle\":\"Faunitaxys\"}");
    stubJson("/api/records", ZenodoRecordsTest.fixture("rdm-z5-faunitaxys-articles.json"));
    run(handler(w));

    verify(1, getRequestedFor(urlPathEqualTo("/api/records"))
        .withHeader("Accept", equalTo(RDM))
        .withQueryParam("type", equalTo("publication"))
        .withQueryParam("subtype", equalTo("article"))
        .withQueryParam("q", equalTo("created:[2026-11-01 TO *] AND custom_fields.journal\\:journal.title:\"Faunitaxys\"")));
    verify(0, getRequestedFor(urlPathMatching("/api/communities/.*")));
    assertThat(jdbc.queryForList("SELECT doi FROM work ORDER BY doi", String.class))
        .containsExactly("10.57800/faunitaxys-10(49)", "10.57800/faunitaxys-10(60)");
    // Plazi's citation line is no abstract
    assertThat(jdbc.queryForObject("SELECT count(*) FROM work WHERE abstract_jats IS NOT NULL", Long.class)).isZero();
  }

  @Test
  void communityAndTitleAreCombined(WireMockRuntimeInfo w) throws Exception {
    route("{\"community\":\"biosyslit\",\"journalTitle\":\"Basteria \\\"new\\\"\"}");
    stubJson("/api/communities/biosyslit/records", ZenodoRecordsTest.fixture("rdm-z5-faunitaxys-articles.json"));
    run(handler(w));

    verify(1, getRequestedFor(urlPathEqualTo("/api/communities/biosyslit/records"))
        .withQueryParam("q", equalTo("created:[2026-11-01 TO *] AND custom_fields.journal\\:journal.title:"
            + "\"Basteria \\\"new\\\"\"")));
  }

  @Test
  void knownBlrWorkJoinsByDoi(WireMockRuntimeInfo w) throws Exception {
    route("{\"journalTitle\":\"Faunitaxys\"}");
    Work blr = new Work(null, null, "10.57800/faunitaxys-10(60)", sourceId, "New species of Tillinae from Africa",
        LocalDate.of(2022, 12, 31), (short) 2022, null, null, null, null, "article", null, null, null, null, null,
        null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null);
    writer.store(new HarvestedWork(blr, Layer.BLR, List.of(IdScheme.id(IdScheme.DOI, "10.57800/faunitaxys-10(60)"),
        IdScheme.id(IdScheme.BLR, "18864008"))), LayerMode.LIVE, TaskPriority.LIVE);
    stubJson("/api/records", ZenodoRecordsTest.fixture("rdm-z5-faunitaxys-articles.json"));
    run(handler(w));

    assertThat(jdbc.queryForObject("SELECT count(*) FROM work WHERE doi = '10.57800/faunitaxys-10(60)'", Long.class))
        .isEqualTo(1);
    assertThat(jdbc.queryForList("SELECT i.scheme FROM work_identifier i JOIN work w ON w.id = i.work_id "
        + "WHERE w.doi = '10.57800/faunitaxys-10(60)' ORDER BY i.scheme", String.class))
        .containsExactly("BLR", "DOI", "ZENODO");
    assertThat(jdbc.queryForList("SELECT s.layer FROM work_sighting s JOIN work w ON w.id = s.work_id "
        + "WHERE w.doi = '10.57800/faunitaxys-10(60)' ORDER BY s.layer", String.class))
        .containsExactly("BLR", "ZENODO");
  }

  @Test
  void unknownCommunityFailsVerificationAndNeverHarvestsAll(WireMockRuntimeInfo w) throws Exception {
    route("{\"community\":\"zzz-no-such-community\"}");
    stubFor(get(urlPathEqualTo("/api/communities/zzz-no-such-community/records")).willReturn(aResponse()
        .withStatus(404).withHeader("Content-Type", "application/json")
        .withBody(ZenodoRecordsTest.fixture("community-z8-404.json"))));
    // an answer for the all-of-Zenodo query that an ignored communities= parameter would get
    stubJson("/api/records", ZenodoRecordsTest.fixture("rdm-z2-zoonova.json"));

    var http = http();
    var verifier = new VerifyRouteHandler(http, routes, sources, oaiLayer, outage, queue, clock, new MockEnvironment(), works, identifiers,
        htmlLayer, htmlState, w.getHttpBaseUrl(), w.getHttpBaseUrl(), w.getHttpBaseUrl(),
        w.getHttpBaseUrl());
    verifier.handle(new Task(0, VerifyRouteHandler.TYPE, "{\"routeId\":" + routeId + "}", TaskPriority.LIVE,
        TaskState.RUNNING, 1, null, null, null, null, null, null));
    SourceRoute r = routes.get(routeId);
    assertThat(r.status()).isEqualTo("BROKEN");
    assertThat(r.lastError()).isEqualTo("Zenodo community zzz-no-such-community does not exist");

    // a harvest page of that route fails at once and marks the route BROKEN
    routes.setStatus(routeId, "ACTIVE", null);
    assertThatThrownBy(() -> run(handler(w))).isInstanceOf(NonRetryableTaskException.class)
        .hasMessageContaining("Zenodo community zzz-no-such-community does not exist");
    assertThat(routes.get(routeId).status()).isEqualTo("BROKEN");
    assertThat(jdbc.queryForObject("SELECT count(*) FROM work", Long.class)).isZero();
    verify(0, getRequestedFor(urlPathEqualTo("/api/records")));
  }

  @Test
  void pagesUntilZenodoOffersNoNext(WireMockRuntimeInfo w) throws Exception {
    route("{\"community\":\"zoonova\"}");
    stubFor(get(urlPathEqualTo("/api/communities/zoonova/records")).withQueryParam("page", equalTo("1"))
        .willReturn(aResponse().withBody(page(25, 1000, true))));
    stubFor(get(urlPathEqualTo("/api/communities/zoonova/records")).withQueryParam("page", equalTo("2"))
        .willReturn(aResponse().withBody(page(3, 2000, false))));
    run(handler(w));

    verify(2, getRequestedFor(urlPathEqualTo("/api/communities/zoonova/records")));
    assertThat(jdbc.queryForObject("SELECT count(*) FROM work WHERE source_id = ?", Long.class, sourceId))
        .isEqualTo(28);
    assertThat(runs.recent(1).getFirst().state()).isEqualTo("DONE");
  }

  /** {@code n} records of the zoonova template created on the given days (cycled), as a page with a next link. */
  private static String pageCreated(int n, int firstId, String... days) throws IOException {
    JsonNode page = FinderJson.mapper().readTree(page(n, firstId, true));
    for (int i = 0; i < n; i++) {
      ((ObjectNode) page.path("hits").path("hits").get(i)).put("created", days[i % days.length] + "T08:00:00+00:00");
    }
    return FinderJson.mapper().writeValueAsString(page);
  }

  @Test
  void aWindowOverTheSplitPointIsCutByDateAndContinues(WireMockRuntimeInfo w) throws Exception {
    route("{\"community\":\"zoonova\"}");
    String path = "/api/communities/zoonova/records";
    // page 360 = 9000 records read: the oldest day read is 2026-09-30
    stubFor(get(urlPathEqualTo(path)).withQueryParam("page", equalTo("360"))
        .willReturn(aResponse().withBody(pageCreated(25, 3000, "2026-10-02", "2026-09-30"))));
    stubFor(get(urlPathEqualTo(path)).withQueryParam("page", equalTo("1"))
        .withQueryParam("q", equalTo("created:[2000-01-01 TO 2026-09-30]"))
        .willReturn(aResponse().withBody(page(3, 5000, false))));
    ZenodoLayer layer = layer(w);
    LayerJob job = new LayerJob(Layer.ZENODO, "r" + routeId, routeId, List.of(sourceId), LocalDate.of(2000, 1, 1),
        null, LayerMode.BACKFILL, 1);

    var first = layer.page(job, "360");
    assertThat(first.nextPosition()).isEqualTo("1@2026-09-30"); // not the end of the job, not page 361
    var second = layer.page(job, first.nextPosition());
    assertThat(second.works()).hasSize(3);
    assertThat(second.nextPosition()).isNull();
    verify(1, getRequestedFor(urlPathEqualTo(path)).withQueryParam("q",
        equalTo("created:[2000-01-01 TO 2026-09-30]")));
    verify(0, getRequestedFor(urlPathEqualTo(path)).withQueryParam("page", equalTo("361")));
  }

  @Test
  void aCutWindowKeepsCuttingBelowItsTopDayAndStopsBeforeFrom(WireMockRuntimeInfo w) throws Exception {
    route("{\"community\":\"zoonova\"}");
    String path = "/api/communities/zoonova/records";
    // the whole page is on the top day itself: the cut goes one day lower
    stubFor(get(urlPathEqualTo(path)).withQueryParam("page", equalTo("360"))
        .willReturn(aResponse().withBody(pageCreated(25, 3000, "2026-09-30"))));
    ZenodoLayer layer = layer(w);
    LayerJob job = new LayerJob(Layer.ZENODO, "r" + routeId, routeId, List.of(sourceId), LocalDate.of(2000, 1, 1),
        null, LayerMode.BACKFILL, 1);
    assertThat(layer.page(job, "360@2026-09-30").nextPosition()).isEqualTo("1@2026-09-29");

    // a cut below the window's start ends the job
    LayerJob recent = new LayerJob(Layer.ZENODO, "r" + routeId, routeId, List.of(sourceId),
        LocalDate.of(2026, 9, 30), null, LayerMode.LIVE, 1);
    assertThat(layer.page(recent, "360@2026-09-30").nextPosition()).isNull();
  }

  @Test
  void aTitleRouteKeepsOnlyItsOwnJournal(WireMockRuntimeInfo w) throws Exception {
    route("{\"journalTitle\":\"Journal of Biodiversity and Conservation\"}");
    stubJson("/api/records", pageOfJournals(7000, "Journal of Biodiversity and Conservation",
        "International Journal of Biodiversity and Conservation", null,
        "JOURNAL OF BIODIVERSITY AND CONSERVATION, SUPPLEMENT"));
    run(handler(w));

    assertThat(jdbc.queryForList("SELECT i.value FROM work_identifier i WHERE i.scheme = 'ZENODO' ORDER BY i.value",
        String.class)).containsExactly("7000", "7003");
    assertThat(jdbc.queryForObject("SELECT count(*) FROM work", Long.class)).isEqualTo(2);
  }

  @Test
  void aTitleRouteKeepsTheSuffixedTitleOfItsJournal(WireMockRuntimeInfo w) throws Exception {
    route("{\"journalTitle\":\"Annals of the Upper Silesian Museum in Bytom\"}");
    stubJson("/api/records", pageOfJournals(8000, "ANNALS OF THE UPPER SILESIAN MUSEUM IN BYTOM, ENTOMOLOGY"));
    run(handler(w));
    assertThat(jdbc.queryForObject("SELECT count(*) FROM work", Long.class)).isEqualTo(1);
  }

  @Test
  void aCommunityRouteWithoutATitleKeepsEveryRecordOfTheCommunity(WireMockRuntimeInfo w) throws Exception {
    route("{\"community\":\"zoonova\"}");
    stubJson("/api/communities/zoonova/records", pageOfJournals(9000, "ZooNova", null, "Another journal"));
    run(handler(w));
    assertThat(jdbc.queryForObject("SELECT count(*) FROM work", Long.class)).isEqualTo(3);
  }

  @Test
  void aCommunityRouteWithATitleFiltersToo(WireMockRuntimeInfo w) throws Exception {
    route("{\"community\":\"zoonova\",\"journalTitle\":\"ZooNova\"}");
    stubJson("/api/communities/zoonova/records", pageOfJournals(9500, "ZooNova", null, "Another journal"));
    run(handler(w));
    assertThat(jdbc.queryForObject("SELECT count(*) FROM work", Long.class)).isEqualTo(1);
  }

  @Test
  void aCommunityThatIsNoSlugNeverReachesZenodo(WireMockRuntimeInfo w) throws Exception {
    route("{\"community\":\"../records\"}");
    assertThatThrownBy(() -> run(handler(w))).isInstanceOf(NonRetryableTaskException.class)
        .hasMessageContaining("invalid Zenodo community");
    assertThat(routes.get(routeId).status()).isEqualTo("BROKEN");
    verify(0, getRequestedFor(anyUrl()));
  }

  @Test
  void throttlingDefersTheJobAndLeavesTheRoute(WireMockRuntimeInfo w) throws Exception {
    route("{\"community\":\"zoonova\"}");
    stubFor(get(urlPathEqualTo("/api/communities/zoonova/records")).willReturn(aResponse().withStatus(429)));
    run(handler(w));

    assertThat(routes.get(routeId).status()).isEqualTo("ACTIVE");
    assertThat(runs.recent(1).getFirst().state()).isEqualTo("DEFERRED");
  }
}

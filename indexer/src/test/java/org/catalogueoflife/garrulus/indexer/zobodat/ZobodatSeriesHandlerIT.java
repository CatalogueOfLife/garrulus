package org.catalogueoflife.garrulus.indexer.zobodat;

import static com.github.tomakehurst.wiremock.client.WireMock.*;
import static org.assertj.core.api.Assertions.assertThat;

import com.github.tomakehurst.wiremock.junit5.WireMockRuntimeInfo;
import com.github.tomakehurst.wiremock.junit5.WireMockTest;
import java.io.IOException;
import java.time.Clock;
import java.util.List;
import java.util.Map;
import org.catalogueoflife.garrulus.indexer.AbstractPostgresIT;
import org.catalogueoflife.garrulus.indexer.layer.europepmc.EuropePmcSearchClientTest;
import org.catalogueoflife.garrulus.indexer.registry.IdentityLocks;
import org.catalogueoflife.garrulus.indexer.registry.SourceIdentity;
import org.catalogueoflife.garrulus.store.collection.Collection;
import org.catalogueoflife.garrulus.store.collection.CollectionMapper;
import org.catalogueoflife.garrulus.store.route.SourceRoute;
import org.catalogueoflife.garrulus.store.route.SourceRouteMapper;
import org.catalogueoflife.garrulus.store.source.AdminSourceFlags;
import org.catalogueoflife.garrulus.store.source.Source;
import org.catalogueoflife.garrulus.store.source.SourceMapper;
import org.catalogueoflife.garrulus.store.task.Task;
import org.catalogueoflife.garrulus.store.task.TaskMapper;
import org.catalogueoflife.garrulus.store.task.TaskPriority;
import org.catalogueoflife.garrulus.store.task.TaskQueue;
import org.catalogueoflife.garrulus.store.task.TaskState;
import org.catalogueoflife.garrulus.store.zobodat.ZobodatSeries;
import org.catalogueoflife.garrulus.store.zobodat.ZobodatSeriesMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * The series job against WireMock serving the hand-made fixtures of {@code src/test/resources/zobodat}: no request is
 * ever made to zobodat.at. The index lists Hamburg (21115, last volume 1894), Carinthia II (2853, ISSN 0374-6771, two
 * pages of volumes) and the Seidenspinner (21619).
 */
@WireMockTest
class ZobodatSeriesHandlerIT extends AbstractPostgresIT {

  static final String HAMBURG = "Abhandlungen aus dem Gebiete der Naturwissenschaften Hamburg";
  static final String SEIDEN = "Beiträge zur Kenntnis der wilden Seidenspinner";

  @Autowired ZobodatSeriesMapper series;
  @Autowired SourceMapper sources;
  @Autowired SourceIdentity identity;
  @Autowired IdentityLocks locks;
  @Autowired SourceRouteMapper routes;
  @Autowired CollectionMapper collections;
  @Autowired TaskQueue queue;
  @Autowired TaskMapper tasks;
  @Autowired TransactionTemplate tx;
  @Autowired Clock clock;
  @Autowired JdbcTemplate jdbc;

  @BeforeEach
  void clean() {
    jdbc.update("DELETE FROM task");
    jdbc.update("DELETE FROM zobodat_series");
    jdbc.update("DELETE FROM collection");
    jdbc.update("DELETE FROM source_route");
    jdbc.update("DELETE FROM work"); // other ITs leave works that refer to a source (shared database, any class order)
    jdbc.update("DELETE FROM source");
  }

  private static String fixture(String name) throws IOException {
    try (var in = ZobodatSeriesHandlerIT.class.getResourceAsStream("/zobodat/" + name)) {
      return new String(in.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
    }
  }

  private static void page(String path, String id, String volumesPage, String file) throws IOException {
    var m = get(urlPathEqualTo(path)).withQueryParam("id", equalTo(id));
    m = volumesPage == null ? m.withQueryParam("volumes_p", absent()) : m.withQueryParam("volumes_p", equalTo(volumesPage));
    stubFor(m.willReturn(aResponse().withHeader("Content-Type", "text/html; charset=utf-8").withBody(fixture(file))));
  }

  /** The index of the three series and their pages. */
  private static void stubSite() throws IOException {
    stubFor(get(urlPathEqualTo("/publikation_series.php")).withQueryParam("id", absent())
        .willReturn(aResponse().withHeader("Content-Type", "text/html; charset=utf-8").withBody(fixture("series-index.html"))));
    page("/publikation_series.php", "21115", null, "series-hamburg.html");
    page("/publikation_series.php", "2853", null, "series-carinthia.html");
    page("/publikation_series.php", "2853", "2", "series-carinthia-p2.html");
    page("/publikation_series.php", "21619", null, "series-seidenspinner.html");
  }

  private ZobodatSeriesHandler handler(WireMockRuntimeInfo w, boolean on) {
    return handler(w, on, queue);
  }

  private ZobodatSeriesHandler handler(WireMockRuntimeInfo w, boolean on, TaskQueue q) {
    return new ZobodatSeriesHandler(new ZobodatProperties(on, w.getHttpBaseUrl() + "/", "-"),
        EuropePmcSearchClientTest.http(), series, sources, identity, locks, routes, collections, q, tasks, tx, clock,
        2000, 5);
  }

  private static Task task(String payload, int attempts, java.time.Instant created) {
    return new Task(0, ZobodatSeriesHandler.TYPE, payload, TaskPriority.BACKGROUND, TaskState.RUNNING, attempts, null,
        null, null, null, null, created);
  }

  private static Task task(String payload) {
    return new Task(0, ZobodatSeriesHandler.TYPE, payload, TaskPriority.BACKGROUND, TaskState.RUNNING, 1, null, null,
        null, null, null, null);
  }

  /** Runs the chain: the start task, then every task a task queued, until none is left. Returns the tasks run. */
  private int run(ZobodatSeriesHandler h) throws Exception {
    String payload = ZobodatSeriesHandler.startPayload();
    int n = 0;
    while (payload != null && n < 20) {
      h.handle(task(payload));
      n++;
      List<Map<String, Object>> next = jdbc.queryForList(
          "SELECT id, payload::text AS p FROM task WHERE type = 'ZOBODAT_SERIES' AND state = 'QUEUED' ORDER BY id");
      payload = null;
      if (!next.isEmpty()) {
        payload = (String) next.getFirst().get("p");
        jdbc.update("DELETE FROM task WHERE id = ?", next.getFirst().get("id"));
      }
    }
    return n;
  }

  private long journal(String title, String tier, String... issns) {
    return jdbc.queryForObject("INSERT INTO source (issn_l, issns, title, tier, origin, active) VALUES (?, ?, ?, ?, 'MANUAL', true) "
        + "RETURNING id", Long.class, issns.length == 0 ? null : issns[0], issns, title, tier);
  }

  private Source created(String title) {
    List<Source> all = jdbc.queryForList("SELECT id FROM source WHERE origin = 'ZOBODAT' AND title = ?", Long.class, title)
        .stream().map(sources::get).toList();
    assertThat(all).as("journals created for " + title).hasSize(1);
    return all.getFirst();
  }

  private long count(String sql) {
    return jdbc.queryForObject(sql, Long.class);
  }

  @Test
  void switchOffNoRequests(WireMockRuntimeInfo w) throws Exception {
    stubSite();
    ZobodatSeriesHandler h = handler(w, false);
    assertThat(h.enabled()).isFalse();
    h.handle(task(ZobodatSeriesHandler.startPayload()));
    verify(0, getRequestedFor(anyUrl()));
    assertThat(count("SELECT count(*) FROM zobodat_series")).isZero();
    assertThat(count("SELECT count(*) FROM task")).isZero();
    // the cron queues nothing either: switch off, or the harvest switch off
    MockEnvironment harvestOn = new MockEnvironment().withProperty("garrulus.harvest.enabled", "true");
    assertThat(new ZobodatScheduler(new ZobodatProperties(false), queue, tasks, harvestOn).enqueue()).isFalse();
    assertThat(new ZobodatScheduler(new ZobodatProperties(true), queue, tasks, new MockEnvironment()).enqueue()).isFalse();
    assertThat(count("SELECT count(*) FROM task")).isZero();
    assertThat(new ZobodatScheduler(new ZobodatProperties(true), queue, tasks, harvestOn).enqueue()).isTrue();
    Task started = tasks.get(jdbc.queryForObject("SELECT id FROM task", Long.class));
    assertThat(started.priority()).isEqualTo(TaskPriority.BACKGROUND);
    assertThat(started.dedupKey()).isEqualTo(ZobodatSeriesHandler.START_KEY);
    assertThat(started.payload()).isEqualToIgnoringWhitespace("{\"cursor\":null}");
    // a run that is still queued is not started again
    assertThat(new ZobodatScheduler(new ZobodatProperties(true), queue, tasks, harvestOn).enqueue()).isFalse();
  }

  @Test
  void newSeriesCreatesCandidate(WireMockRuntimeInfo w) throws Exception {
    stubSite();
    run(handler(w, true));
    Source s = created(SEIDEN);
    assertThat(s.tier()).isEqualTo("CANDIDATE");
    assertThat(s.publicationStatus()).isEqualTo("ACTIVE");
    assertThat(s.active()).isTrue();
    assertThat(s.issns()).isEmpty();
    ZobodatSeries row = series.get(21619);
    assertThat(row.sourceId()).isEqualTo(s.id());
    assertThat(row.outcome()).isEqualTo("NEW");
    assertThat(row.newestYear()).isEqualTo(2026);
    assertThat(row.oldestYear()).isEqualTo(2015);
    assertThat(row.volumes()).contains("\"id\": 77477").contains("\"label\": \"24_5\"");
    assertThat(row.readAt()).isNotNull();
    // ISSN and homepage of the header go to the journal
    Source c = created("Carinthia II");
    assertThat(c.issns()).containsExactly("0374-6771");
    assertThat(c.homepage()).isEqualTo("http://www.naturwissenschaft-ktn.at");
  }

  @Test
  void oldSeriesCreatedCeased(WireMockRuntimeInfo w) throws Exception {
    stubSite();
    run(handler(w, true));
    Source s = created(HAMBURG);
    assertThat(s.publicationStatus()).isEqualTo("CEASED");
    assertThat(s.ceasedReason()).isEqualTo("UNKNOWN");
    assertThat(s.lastIssueYear()).isEqualTo(1894);
    assertThat(s.statusSetBy()).isNull();
    assertThat(s.tier()).isEqualTo("CANDIDATE");
    assertThat(routes.forSource(s.id())).isEmpty(); // no volume since 2000: no route
  }

  @Test
  void issnMapsExistingJournal(WireMockRuntimeInfo w) throws Exception {
    stubSite();
    long id = journal("Carinthia 2", "FOLLOWED", "0374-6771");
    run(handler(w, true));
    assertThat(series.get(2853).sourceId()).isEqualTo(id);
    assertThat(series.get(2853).outcome()).isEqualTo("ISSN");
    Source s = sources.get(id);
    assertThat(s.tier()).isEqualTo("FOLLOWED"); // never re-tiered
    assertThat(s.publicationStatus()).isEqualTo("ACTIVE");
    assertThat(s.title()).isEqualTo("Carinthia 2");
    assertThat(count("SELECT count(*) FROM source WHERE title = 'Carinthia II'")).isZero();
    assertThat(routes.forSource(id)).extracting(SourceRoute::config).singleElement().asString().contains("2853");
  }

  @Test
  void titleKeyMapsUniqueOnly(WireMockRuntimeInfo w) throws Exception {
    stubSite();
    long one = journal("BEITRÄGE zur Kenntnis der wilden Seidenspinner", "CANDIDATE");
    long carinthia1 = journal("Carinthia II", "CANDIDATE");
    long carinthia2 = journal("carinthia ii.", "CANDIDATE");
    run(handler(w, true));
    // the Seidenspinner key matches one journal: mapped to it
    assertThat(series.get(21619).sourceId()).isEqualTo(one);
    assertThat(series.get(21619).outcome()).isEqualTo("TITLE");
    // the key of Carinthia II matches two (and the series' ISSN none): a journal is created
    ZobodatSeries c = series.get(2853);
    assertThat(c.outcome()).isEqualTo("NEW");
    assertThat(c.sourceId()).isNotIn(carinthia1, carinthia2);
    assertThat(sources.get(c.sourceId()).origin()).isEqualTo("ZOBODAT");
  }

  @Test
  void noVolumesNoJournal(WireMockRuntimeInfo w) throws Exception {
    stubSite();
    page("/publikation_series.php", "21115", null, "series-weevils.html");
    run(handler(w, true));
    ZobodatSeries row = series.get(21115);
    assertThat(row.outcome()).isEqualTo("NO_VOLUMES");
    assertThat(row.sourceId()).isNull();
    assertThat(row.issns()).containsExactly("1615-3472");
    assertThat(row.newestYear()).isNull();
    assertThat(count("SELECT count(*) FROM source WHERE 'ZOBODAT' = origin AND '1615-3472' = ANY(issns)")).isZero();
    assertThat(count("SELECT count(*) FROM source")).isEqualTo(2); // Carinthia II and the Seidenspinner
  }

  @Test
  void membersOfZobodatCollection(WireMockRuntimeInfo w) throws Exception {
    stubSite();
    run(handler(w, true));
    Collection c = collections.bySlug("zobodat");
    assertThat(c).isNotNull();
    assertThat(c.kind()).isEqualTo("CURATED");
    assertThat(c.title()).isEqualTo("ZOBODAT");
    assertThat(c.homepage()).isEqualTo("https://www.zobodat.at/");
    assertThat(c.description()).contains("ZOBODAT");
    assertThat(collections.memberIds(c.id())).containsExactlyInAnyOrder(created(HAMBURG).id(), created("Carinthia II").id(),
        created(SEIDEN).id());
    assertThat(collections.memberOrigin(c.id(), created(SEIDEN).id())).isEqualTo("ZOBODAT");
  }

  @Test
  void adminsCollectionEditsAndExclusionsStay(WireMockRuntimeInfo w) throws Exception {
    stubSite();
    long id = collections.insert(new Collection(0, "zobodat", "CURATED", null, "Zobodat (ours)", "Our text", null, true));
    long excluded = journal("Carinthia II", "CANDIDATE", "0374-6771");
    collections.exclude(id, excluded);
    run(handler(w, true));
    Collection c = collections.bySlug("zobodat");
    assertThat(c.title()).isEqualTo("Zobodat (ours)");
    assertThat(c.description()).isEqualTo("Our text");
    assertThat(series.get(2853).sourceId()).isEqualTo(excluded); // still mapped
    assertThat(collections.memberIds(id)).doesNotContain(excluded).hasSize(2);
  }

  @Test
  void routeCreatedPending(WireMockRuntimeInfo w) throws Exception {
    stubSite();
    ZobodatSeriesHandler h = handler(w, true);
    run(h);
    run(h); // a second run adds nothing
    for (int seriesId : new int[] {21619, 2853}) {
      List<SourceRoute> rs = routes.forSource(series.get(seriesId).sourceId());
      assertThat(rs).hasSize(1);
      SourceRoute r = rs.getFirst();
      assertThat(r.layer()).isEqualTo("HTML");
      assertThat(r.status()).isEqualTo("PENDING");
      assertThat(r.origin()).isEqualTo("SEED");
      assertThat(jdbc.queryForObject("SELECT config->>'adapter' || ':' || (config->>'series') FROM source_route WHERE id = ?",
          String.class, r.id())).isEqualTo("zobodat:" + seriesId);
    }
    assertThat(count("SELECT count(*) FROM source_route")).isEqualTo(2);
    assertThat(count("SELECT count(*) FROM source")).isEqualTo(3);
  }

  @Test
  void routeOfAFollowedJournalIsVerifiedAtOnce(WireMockRuntimeInfo w) throws Exception {
    stubSite();
    long followed = journal("Carinthia 2", "FOLLOWED", "0374-6771");
    ZobodatSeriesHandler h = handler(w, true);
    run(h);
    long route = routes.forSource(followed).getFirst().id();
    // the journal is followed: its new PENDING route would otherwise wait for an admin or the monthly re-seed
    List<Map<String, Object>> verify = jdbc.queryForList(
        "SELECT payload::text AS p, priority FROM task WHERE type = 'VERIFY_ROUTE' AND dedup_key = ?", "verify-route:" + route);
    assertThat(verify).hasSize(1);
    assertThat(((Number) verify.getFirst().get("priority")).intValue()).isEqualTo(TaskPriority.BACKGROUND.code());
    // the candidates' new routes are verified too, so that their sampling can read them; a second run queues nothing new
    assertThat(count("SELECT count(*) FROM task WHERE type = 'VERIFY_ROUTE'")).isEqualTo(2);
    run(h);
    assertThat(count("SELECT count(*) FROM task WHERE type = 'VERIFY_ROUTE'")).isEqualTo(2);
  }

  @Test
  void routeOfACandidateIsVerifiedAtOnceToBeSampled(WireMockRuntimeInfo w) throws Exception {
    stubSite();
    run(handler(w, true));
    for (int seriesId : new int[] {21619, 2853}) {
      long sourceId = series.get(seriesId).sourceId();
      assertThat(jdbc.queryForObject("SELECT tier FROM source WHERE id = ?", String.class, sourceId))
          .isEqualTo("CANDIDATE");
      long route = routes.forSource(sourceId).getFirst().id();
      List<Map<String, Object>> verify = jdbc.queryForList(
          "SELECT priority FROM task WHERE type = 'VERIFY_ROUTE' AND dedup_key = ?", "verify-route:" + route);
      assertThat(verify).hasSize(1);
      assertThat(((Number) verify.getFirst().get("priority")).intValue()).isEqualTo(TaskPriority.BACKGROUND.code());
      assertThat(routes.get(route).status()).isEqualTo("PENDING"); // the task verifies it, this job only queues
    }
  }

  @Test
  void newVolumeQueuesLiveHarvest(WireMockRuntimeInfo w) throws Exception {
    stubSite();
    ZobodatSeriesHandler h = handler(w, true);
    run(h);
    long followed = series.get(21619).sourceId();
    long route = routes.forSource(followed).getFirst().id();
    long other = series.get(2853).sourceId(); // stays a candidate with an ACTIVE route
    jdbc.update("UPDATE source SET tier = 'FOLLOWED' WHERE id = ?", followed);
    jdbc.update("UPDATE source_route SET status = 'ACTIVE' WHERE source_id IN (?, ?)", followed, other);
    assertThat(count("SELECT count(*) FROM task WHERE type = 'HARVEST_HTML'")).isZero(); // the first read queued nothing

    // the Seidenspinner gains a volume, Carinthia II does too (page 1 gets a new volume id)
    page("/publikation_series.php", "21619", null, "series-seidenspinner-new.html");
    page("/publikation_series.php", "2853", null, "series-carinthia.html");
    run(h);
    List<Map<String, Object>> harvests = jdbc.queryForList("SELECT id, payload::text AS p, dedup_key FROM task WHERE type = 'HARVEST_HTML'");
    assertThat(harvests).hasSize(1);
    assertThat(tasks.get(((Number) harvests.getFirst().get("id")).longValue()).priority()).isEqualTo(TaskPriority.LIVE);
    assertThat((String) harvests.getFirst().get("p")).contains("\"routeId\": " + route).contains("\"mode\": \"LIVE\"");
    assertThat((String) harvests.getFirst().get("dedup_key")).startsWith("harvest:html:r" + route + ":LIVE:");

    // a third run, nothing new: nothing more is queued
    jdbc.update("DELETE FROM task");
    run(h);
    assertThat(count("SELECT count(*) FROM task WHERE type = 'HARVEST_HTML'")).isZero();
  }

  @Test
  void newVolumeOfACandidateQueuesNothing(WireMockRuntimeInfo w) throws Exception {
    stubSite();
    ZobodatSeriesHandler h = handler(w, true);
    run(h);
    jdbc.update("UPDATE source_route SET status = 'ACTIVE'"); // candidates: routes active but not followed
    page("/publikation_series.php", "21619", null, "series-seidenspinner-new.html");
    run(h);
    assertThat(count("SELECT count(*) FROM task WHERE type = 'HARVEST_HTML'")).isZero();
    assertThat(count("SELECT count(*) FROM zobodat_series WHERE last_changed > first_seen AND series_id = 21619")).isEqualTo(1);
  }

  @Test
  void existingOldGetsCeaseProposal(WireMockRuntimeInfo w) throws Exception {
    stubSite();
    long old = journal(HAMBURG, "FOLLOWED");
    long current = journal("Carinthia II", "CANDIDATE", "0374-6771");
    run(handler(w, true));
    assertThat(series.get(21115).sourceId()).isEqualTo(old);
    assertThat(series.get(21115).ceaseProposed()).isTrue();
    Source s = sources.get(old);
    assertThat(s.publicationStatus()).isEqualTo("ACTIVE"); // proposed, never applied
    assertThat(s.tier()).isEqualTo("FOLLOWED");
    assertThat(s.lastIssueYear()).isNull();
    assertThat(sources.adminFlags(List.of(old, current))).extracting(AdminSourceFlags::proposal).containsExactly("CEASE", null);
    assertThat(sources.proposalCounts()).containsEntry("CEASE", 1L);
    // an admin ceasing it ends the proposal
    sources.setPublicationStatus(old, "CEASED", "UNKNOWN", 1894, null);
    assertThat(sources.adminFlags(List.of(old))).extracting(AdminSourceFlags::proposal).containsExactly((String) null);
  }

  @Test
  void secondPageReadOnlyUntilBefore2000(WireMockRuntimeInfo w) throws Exception {
    stubSite();
    run(handler(w, true));
    // Carinthia II: page 1 ends in 2025, so page 2 (1892) is read
    verify(1, getRequestedFor(urlPathEqualTo("/publikation_series.php")).withQueryParam("id", equalTo("2853"))
        .withQueryParam("volumes_p", equalTo("2")));
    assertThat(series.get(2853).oldestYear()).isEqualTo(1892);
    assertThat(series.get(2853).newestYear()).isEqualTo(2026);
    // Hamburg: page 1 already ends in 1891: its next link is not followed
    verify(0, getRequestedFor(urlPathEqualTo("/publikation_series.php")).withQueryParam("id", equalTo("21115"))
        .withQueryParam("volumes_p", equalTo("2")));
    assertThat(series.get(21115).oldestYear()).isEqualTo(1891);
    // the index once, every series page once: 1 + 3 + 1 requests
    verify(5, getRequestedFor(anyUrl()));
  }

  @Test
  void mergeMovesSeries(WireMockRuntimeInfo w) throws Exception {
    stubSite();
    run(handler(w, true));
    long from = series.get(21619).sourceId();
    long to = journal("Survivor", "CANDIDATE");
    tx.executeWithoutResult(s -> {
      sources.addRedirect(from, to);
      sources.moveToHolder(from, to);
    });
    assertThat(series.get(21619).sourceId()).isEqualTo(to);
    assertThat(series.forSource(to)).extracting(ZobodatSeries::seriesId).containsExactly(21619);
    assertThat(series.forSource(from)).isEmpty();
    // deleting a journal detaches its series instead of failing
    jdbc.update("DELETE FROM source WHERE id = ?", to);
    assertThat(series.get(21619).sourceId()).isNull();
  }

  @Test
  void seriesGoneFromTheIndexIsNotRead(WireMockRuntimeInfo w) throws Exception {
    stubSite();
    ZobodatSeriesHandler h = handler(w, true);
    run(h);
    resetAllRequests();
    // the index no longer lists Carinthia II
    stubFor(get(urlPathEqualTo("/publikation_series.php")).withQueryParam("id", absent()).willReturn(aResponse()
        .withBody(fixture("series-index.html").replaceAll("<li class='result odd'>.*?</li>", ""))));
    long carinthia = series.get(2853).sourceId();
    run(h);
    verify(0, getRequestedFor(urlPathEqualTo("/publikation_series.php")).withQueryParam("id", equalTo("2853")));
    assertThat(series.get(2853)).isNotNull();
    assertThat(series.get(2853).sourceId()).isEqualTo(carinthia);
    assertThat(series.get(2853).lastSeen()).isBefore(series.get(21619).lastSeen());
  }

  @Test
  void aSeriesThatIsGoneIsNoted(WireMockRuntimeInfo w) throws Exception {
    stubSite();
    stubFor(get(urlPathEqualTo("/publikation_series.php")).withQueryParam("id", equalTo("21115")).willReturn(aResponse().withStatus(404)));
    assertThat(run(handler(w, true))).isEqualTo(5); // the run goes on
    assertThat(series.get(21115).outcome()).isEqualTo("GONE");
    assertThat(series.get(21115).sourceId()).isNull();
    assertThat(series.get(21619).outcome()).isEqualTo("NEW");
  }

  // ---- fix round 1

  /** The creation time of the start task: a minute ago, as the database stamps the reads after it. */
  private final java.time.Instant T0 = java.time.Instant.now().minusSeconds(60).truncatedTo(java.time.temporal.ChronoUnit.MICROS);

  private int requests(String id) {
    return findAll(getRequestedFor(urlPathEqualTo("/publikation_series.php")).withQueryParam("id", equalTo(id))).size();
  }

  /** Runs the chain from the payload of the queued task (the start task already handled by the test). */
  private void runQueued(ZobodatSeriesHandler h) throws Exception {
    for (int i = 0; i < 20; i++) {
      List<Map<String, Object>> next = jdbc.queryForList(
          "SELECT id, payload::text AS p FROM task WHERE type = 'ZOBODAT_SERIES' AND state = 'QUEUED' ORDER BY id");
      if (next.isEmpty()) return;
      jdbc.update("DELETE FROM task WHERE id = ?", next.getFirst().get("id"));
      h.handle(task((String) next.getFirst().get("p")));
    }
  }

  @Test
  void aFailingSeriesDoesNotStopTheRun(WireMockRuntimeInfo w) throws Exception {
    stubSite();
    // the walk goes by series id: Carinthia II (2853) first, then Hamburg (21115), then the Seidenspinner (21619)
    stubFor(get(urlPathEqualTo("/publikation_series.php")).withQueryParam("id", equalTo("2853")).willReturn(aResponse().withStatus(500)));
    ZobodatSeriesHandler h = handler(w, true);
    h.handle(task(ZobodatSeriesHandler.startPayload(), 1, T0));
    String first = jdbc.queryForObject("SELECT payload::text FROM task WHERE type = 'ZOBODAT_SERIES'", String.class);
    jdbc.update("DELETE FROM task");
    // Carinthia II answers 500: a failure of the task while attempts are left, nothing queued
    org.assertj.core.api.Assertions.assertThatThrownBy(() -> h.handle(task(first, 4, null)));
    assertThat(count("SELECT count(*) FROM task")).isZero();
    assertThat(series.get(2853).error()).isNull();
    // on the last attempt it is noted on the series and the walk goes on
    h.handle(task(first, 5, null));
    assertThat(series.get(2853).error()).contains("500");
    assertThat(series.get(2853).sourceId()).isNull();
    runQueued(h);
    assertThat(series.get(21115).sourceId()).isNotNull();
    assertThat(series.get(21619).sourceId()).isNotNull();
    assertThat(series.get(21619).error()).isNull();
  }

  @Test
  void aStartTaskDeliveredTwiceYieldsOneChain(WireMockRuntimeInfo w) throws Exception {
    stubSite();
    ZobodatSeriesHandler h = handler(w, true);
    h.handle(task(ZobodatSeriesHandler.startPayload(), 1, T0));
    h.handle(task(ZobodatSeriesHandler.startPayload(), 2, T0)); // delivered again while the first walk task is queued
    assertThat(count("SELECT count(*) FROM task WHERE type = 'ZOBODAT_SERIES'")).isEqualTo(1);
    runQueued(h);
    h.handle(task(ZobodatSeriesHandler.startPayload(), 3, T0)); // and again after the whole run is done
    assertThat(count("SELECT count(*) FROM task WHERE type = 'ZOBODAT_SERIES'")).isZero(); // the chain is done
    verify(1, getRequestedFor(urlPathEqualTo("/publikation_series.php")).withQueryParam("id", absent()));
    assertThat(requests("21115")).isEqualTo(1);
    assertThat(requests("2853")).isEqualTo(2); // its two pages of volumes
    assertThat(requests("21619")).isEqualTo(1);
  }

  @Test
  void aStartDuringAWalkDoesNothing(WireMockRuntimeInfo w) throws Exception {
    stubSite();
    ZobodatSeriesHandler h = handler(w, true);
    h.handle(task(ZobodatSeriesHandler.startPayload(), 1, T0)); // a walk task is queued
    resetAllRequests();
    // the admin starts another run, queued like a start: it is live next to the walk task
    queue.enqueue(ZobodatSeriesHandler.TYPE, ZobodatSeriesHandler.startPayload(), TaskPriority.BACKGROUND, "admin-start");
    h.handle(task(ZobodatSeriesHandler.startPayload(), 1, T0.plusSeconds(60)));
    verify(0, getRequestedFor(anyUrl()));
    assertThat(count("SELECT count(*) FROM task WHERE type = 'ZOBODAT_SERIES'")).isEqualTo(2);
  }

  @Test
  void aWalkTaskDeliveredTwiceReadsItsSeriesOnce(WireMockRuntimeInfo w) throws Exception {
    stubSite();
    ZobodatSeriesHandler h = handler(w, true);
    h.handle(task(ZobodatSeriesHandler.startPayload(), 1, T0));
    String first = jdbc.queryForObject("SELECT payload::text FROM task WHERE type = 'ZOBODAT_SERIES'", String.class);
    jdbc.update("DELETE FROM task");
    h.handle(task(first, 1, null)); // Carinthia II
    jdbc.update("UPDATE task SET state = 'DONE'"); // its successor ran and finished meanwhile
    h.handle(task(first, 2, null)); // the same task again
    assertThat(requests("2853")).isEqualTo(2); // its two pages, once
    assertThat(count("SELECT count(*) FROM task WHERE state = 'QUEUED'")).isEqualTo(1); // only the successor, again
  }

  /** The Seidenspinner is followed with an ACTIVE route; its page then gains the volume the fixture adds. */
  private ZobodatSeriesHandler followedSeidenspinner(WireMockRuntimeInfo w, TaskQueue q) throws Exception {
    stubSite();
    ZobodatSeriesHandler h = handler(w, true, q);
    run(h);
    long id = series.get(21619).sourceId();
    jdbc.update("UPDATE source SET tier = 'FOLLOWED' WHERE id = ?", id);
    jdbc.update("UPDATE source_route SET status = 'ACTIVE' WHERE source_id = ?", id);
    jdbc.update("DELETE FROM task");
    return h;
  }

  @Test
  void enqueueFailureKeepsTheNewVolumeSignal(WireMockRuntimeInfo w) throws Exception {
    java.util.concurrent.atomic.AtomicBoolean fail = new java.util.concurrent.atomic.AtomicBoolean(true);
    TaskQueue flaky = new TaskQueue(tasks) {
      @Override
      public long enqueue(String type, String payloadJson, TaskPriority priority, String dedupKey) {
        if (type.equals("HARVEST_HTML") && fail.get()) throw new IllegalStateException("queue down");
        return super.enqueue(type, payloadJson, priority, dedupKey);
      }
    };
    ZobodatSeriesHandler h = followedSeidenspinner(w, flaky);
    String volumesBefore = series.get(21619).volumes();
    page("/publikation_series.php", "21619", null, "series-seidenspinner-new.html");
    org.assertj.core.api.Assertions.assertThatThrownBy(() -> run(h)).hasMessageContaining("queue down");
    assertThat(series.get(21619).volumes()).isEqualTo(volumesBefore); // rolled back with the failed enqueue
    assertThat(count("SELECT count(*) FROM task WHERE type = 'HARVEST_HTML'")).isZero();
    fail.set(false);
    jdbc.update("DELETE FROM task");
    run(h); // the retry sees the volume as new again
    assertThat(count("SELECT count(*) FROM task WHERE type = 'HARVEST_HTML'")).isEqualTo(1);
  }

  @Test
  void anOldVolumeIsNoNews(WireMockRuntimeInfo w) throws Exception {
    ZobodatSeriesHandler h = followedSeidenspinner(w, queue);
    String page = fixture("series-seidenspinner.html").replace("</ul>",
        "<li class='result result-list odd'><div class='content'><div class='title'>1950 (1950): Old volume</div>"
            + "<a href='publikation_volumes.php?id=9001'>x</a></div></li></ul>");
    stubFor(get(urlPathEqualTo("/publikation_series.php")).withQueryParam("id", equalTo("21619"))
        .willReturn(aResponse().withBody(page)));
    run(h);
    assertThat(series.get(21619).volumes()).contains("\"id\": 9001");
    assertThat(count("SELECT count(*) FROM task WHERE type = 'HARVEST_HTML'")).isZero();
  }

  // ---- final fix wave

  /**
   * A series page with neither a title nor volumes (a refusal or an error page served as 200) is a failure: the stored
   * volumes and ISSNs stay, and the next good read finds no volume "gained".
   */
  @Test
  void aPageWithoutTitleAndVolumesIsAFailureNotData(WireMockRuntimeInfo w) throws Exception {
    ZobodatSeriesHandler h = followedSeidenspinner(w, queue);
    long carinthia = series.get(2853).sourceId();
    jdbc.update("UPDATE source SET tier = 'FOLLOWED' WHERE id = ?", carinthia);
    jdbc.update("UPDATE source_route SET status = 'ACTIVE' WHERE source_id = ?", carinthia);
    ZobodatSeries before = series.get(2853);
    var refusal = stubFor(get(urlPathEqualTo("/publikation_series.php")).withQueryParam("id", equalTo("2853"))
        .withQueryParam("volumes_p", absent()).atPriority(1)
        .willReturn(aResponse().withHeader("Content-Type", "text/html").withBody("<html><body>Please wait</body></html>")));
    // a later run: it starts after the setup's reads (read_at is the database's now()), or the walk would take the
    // series as read in this run already and never fetch the refusal
    java.time.Instant later = jdbc.queryForObject("SELECT max(read_at) FROM zobodat_series", java.sql.Timestamp.class)
        .toInstant().plusSeconds(1).truncatedTo(java.time.temporal.ChronoUnit.MICROS);
    h.handle(task(ZobodatSeriesHandler.startPayload(), 1, later));
    String first = jdbc.queryForObject("SELECT payload::text FROM task WHERE type = 'ZOBODAT_SERIES'", String.class);
    jdbc.update("DELETE FROM task");
    org.assertj.core.api.Assertions.assertThatThrownBy(() -> h.handle(task(first, 1, null)))
        .hasMessageContaining("neither a title nor volumes");
    h.handle(task(first, 5, null)); // the last attempt: noted, the walk goes on
    ZobodatSeries after = series.get(2853);
    assertThat(after.error()).contains("neither a title nor volumes");
    assertThat(after.volumes()).isEqualTo(before.volumes());
    assertThat(after.issns()).containsExactly("0374-6771");
    assertThat(after.sourceId()).isEqualTo(carinthia);

    // the page is back: nothing is new, so no harvest is queued
    removeStub(refusal);
    jdbc.update("DELETE FROM task");
    run(h);
    assertThat(series.get(2853).error()).isNull();
    assertThat(count("SELECT count(*) FROM task WHERE type = 'HARVEST_HTML'")).isZero();
  }

  /** A series whose volumes were never stored (its read failed, read_at set all the same) gains nothing on its first read. */
  @Test
  void aSeriesNeverReadGainsNoVolume(WireMockRuntimeInfo w) throws Exception {
    ZobodatSeriesHandler h = followedSeidenspinner(w, queue);
    // as a failed or GONE read leaves it: read_at set, no volumes stored
    jdbc.update("UPDATE zobodat_series SET volumes = '[]', read_at = now() - interval '1 day' WHERE series_id = 21619");
    page("/publikation_series.php", "21619", null, "series-seidenspinner-new.html");
    run(h);
    assertThat(series.get(21619).volumes()).contains("\"id\"");
    assertThat(count("SELECT count(*) FROM task WHERE type = 'HARVEST_HTML'")).isZero();
  }

  /**
   * A volume since the first year that ZOBODAT digitised late, listed below the newest two: a LIVE visit would not read it,
   * so the route's BACKFILL is queued (BACKGROUND, a dated key), which reads exactly the volumes the route does not hold.
   */
  @Test
  void aLateVolumeBelowTheNewestQueuesTheBackfill(WireMockRuntimeInfo w) throws Exception {
    ZobodatSeriesHandler h = followedSeidenspinner(w, queue);
    long route = routes.forSource(series.get(21619).sourceId()).getFirst().id();
    String page = fixture("series-seidenspinner.html").replace("</ul>",
        "<li class='result result-list odd'><div class='content'><div class='title'>13_2 (2005): Digitised late</div>"
            + "<a href='publikation_volumes.php?id=9002'>x</a></div></li></ul>");
    stubFor(get(urlPathEqualTo("/publikation_series.php")).withQueryParam("id", equalTo("21619"))
        .willReturn(aResponse().withHeader("Content-Type", "text/html; charset=utf-8").withBody(page)));
    run(h);
    List<Map<String, Object>> harvests = jdbc.queryForList(
        "SELECT id, payload::text AS p, dedup_key FROM task WHERE type = 'HARVEST_HTML'");
    assertThat(harvests).hasSize(1); // no LIVE visit: the newest volumes are known
    Map<String, Object> t = harvests.getFirst();
    assertThat((String) t.get("p")).contains("\"routeId\": " + route).contains("\"mode\": \"BACKFILL\"")
        .contains("\"from\": \"2000-01-01\"");
    assertThat((String) t.get("dedup_key"))
        .isEqualTo("route-backfill:" + route + ":" + java.time.LocalDate.now(clock.withZone(java.time.ZoneOffset.UTC)));
    assertThat(tasks.get(((Number) t.get("id")).longValue()).priority()).isEqualTo(TaskPriority.BACKGROUND);

    // read again with nothing new: nothing more is queued
    jdbc.update("DELETE FROM task");
    run(h);
    assertThat(count("SELECT count(*) FROM task WHERE type = 'HARVEST_HTML'")).isZero();
  }

  /** The ISSNs find the journal the series is mapped to among others: the mapping stays. */
  @Test
  void aRemapPrefersTheCurrentJournal(WireMockRuntimeInfo w) throws Exception {
    stubSite();
    // ids above the Long cache (-128..127), as in production: an id comparison by reference would fail here
    jdbc.queryForObject("SELECT setval(pg_get_serial_sequence('source', 'id'), GREATEST(1000, (SELECT coalesce(max(id), 0) FROM source)))", Long.class);
    long lower = journal("Some other Carinthia", "CANDIDATE", "1111-1111"); // the lower id
    long current = journal("Carinthia II", "CANDIDATE"); // no ISSN: found by its title
    ZobodatSeriesHandler h = handler(w, true);
    run(h);
    assertThat(series.get(2853).sourceId()).isEqualTo(current);
    assertThat(series.get(2853).outcome()).isEqualTo("TITLE");
    jdbc.update("UPDATE source SET issns = '{0374-6771}' WHERE id IN (?, ?)", lower, current);
    run(h);
    assertThat(series.get(2853).sourceId()).isEqualTo(current);
    assertThat(routes.forSource(current)).hasSize(1);
    assertThat(routes.forSource(lower)).isEmpty();
  }

  /**
   * The ISSNs now find another journal: the series moves there with its route (status and id kept, no second route), and
   * the old journal leaves the collection.
   */
  @Test
  void aRemapMovesTheRouteAndTheMembership(WireMockRuntimeInfo w) throws Exception {
    stubSite();
    long old = journal("Carinthia II", "CANDIDATE"); // no ISSN: found by its title
    ZobodatSeriesHandler h = handler(w, true);
    run(h);
    assertThat(series.get(2853).sourceId()).isEqualTo(old);
    SourceRoute route = routes.forSource(old).getFirst();
    jdbc.update("UPDATE source_route SET status = 'ACTIVE' WHERE id = ?", route.id());
    long collection = collections.bySlug("zobodat").id();
    assertThat(collections.memberIds(collection)).contains(old);

    long issn = journal("Carinthia. II", "FOLLOWED", "0374-6771");
    run(h);
    assertThat(series.get(2853).sourceId()).isEqualTo(issn);
    assertThat(series.get(2853).outcome()).isEqualTo("ISSN");
    assertThat(routes.forSource(old)).isEmpty();
    assertThat(routes.forSource(issn)).singleElement().satisfies(r -> {
      assertThat(r.id()).isEqualTo(route.id());
      assertThat(r.status()).isEqualTo("ACTIVE");
    });
    assertThat(collections.memberIds(collection)).contains(issn).doesNotContain(old);
  }

  @Test
  void aDetachedSeriesStaysDetachedAndIsNotRead(WireMockRuntimeInfo w) throws Exception {
    stubSite();
    ZobodatSeriesHandler h = handler(w, true);
    run(h);
    long journal = series.get(2853).sourceId();
    assertThat(series.get(2853).adminSet()).isFalse();
    // what PUT /api/admin/sources/{id}/zobodat-series DETACH does
    long collection = collections.bySlug("zobodat").id();
    tx.executeWithoutResult(s -> {
      series.detach(2853);
      routes.pauseZobodatRoute(2853, journal, "the series was detached by an admin");
      collections.removeMember(collection, journal);
      collections.exclude(collection, journal);
    });
    assertThat(series.get(2853).adminSet()).isTrue();
    assertThat(routes.forSource(journal)).singleElement().extracting(SourceRoute::status).isEqualTo("PAUSED");
    long journals = count("SELECT count(*) FROM source");

    run(h);
    run(h);
    ZobodatSeries z = series.get(2853);
    assertThat(z.sourceId()).isNull();
    assertThat(z.outcome()).isNull();
    assertThat(z.adminSet()).isTrue();
    assertThat(count("SELECT count(*) FROM source")).isEqualTo(journals); // no journal created again
    assertThat(routes.forSource(journal)).singleElement().extracting(SourceRoute::status).isEqualTo("PAUSED");
    assertThat(count("SELECT count(*) FROM source_route")).isEqualTo(2);
    assertThat(collections.memberIds(collection)).doesNotContain(journal);
    // never read again: its page (and the second page) was asked once, in the first run
    verify(1, getRequestedFor(urlPathEqualTo("/publikation_series.php")).withQueryParam("id", equalTo("2853"))
        .withQueryParam("volumes_p", absent()));
    // the other series are read in every run
    verify(3, getRequestedFor(urlPathEqualTo("/publikation_series.php")).withQueryParam("id", equalTo("21619")));

    // reset: the next run maps it by its rules again
    series.resetAdminSet(2853);
    run(h);
    assertThat(series.get(2853).sourceId()).isNotNull();
    assertThat(series.get(2853).adminSet()).isFalse();
  }

  @Test
  void aMovedSeriesStaysOnItsTargetWhateverTheIssnSays(WireMockRuntimeInfo w) throws Exception {
    stubSite();
    long issnJournal = journal("Carinthia 2", "FOLLOWED", "0374-6771");
    long target = journal("Target", "FOLLOWED");
    ZobodatSeriesHandler h = handler(w, true);
    run(h);
    assertThat(series.get(2853).sourceId()).isEqualTo(issnJournal);
    assertThat(series.get(2853).outcome()).isEqualTo("ISSN");
    // what PUT /api/admin/sources/{id}/zobodat-series MOVE does
    tx.executeWithoutResult(s -> {
      series.moveByAdmin(2853, target);
      routes.moveZobodatRoute(2853, issnJournal, target);
    });

    run(h);
    ZobodatSeries z = series.get(2853);
    assertThat(z.sourceId()).isEqualTo(target); // the ISSN still points at the other journal
    assertThat(z.outcome()).isEqualTo("SERIES");
    assertThat(z.adminSet()).isTrue();
    assertThat(routes.forSource(issnJournal)).isEmpty();
    assertThat(routes.forSource(target)).singleElement().extracting(SourceRoute::config).asString().contains("2853");
    assertThat(collections.memberIds(collections.bySlug("zobodat").id())).contains(target);
    // a moved series is still read: its next run saw its volumes
    assertThat(z.readAt()).isNotNull();

    // RESET gives it back to the rules: the ISSN wins again, and the route and the membership move back along
    series.resetAdminSet(2853);
    run(h);
    assertThat(series.get(2853).sourceId()).isEqualTo(issnJournal);
    assertThat(routes.forSource(target)).isEmpty();
    assertThat(routes.forSource(issnJournal)).singleElement().extracting(SourceRoute::config).asString().contains("2853");
    assertThat(collections.memberIds(collections.bySlug("zobodat").id())).contains(issnJournal).doesNotContain(target);
  }
}

package org.catalogueoflife.garrulus.indexer.registry.discovery;

import static com.github.tomakehurst.wiremock.client.WireMock.*;
import static org.assertj.core.api.Assertions.assertThat;

import com.github.tomakehurst.wiremock.junit5.WireMockRuntimeInfo;
import com.github.tomakehurst.wiremock.junit5.WireMockTest;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import org.catalogueoflife.garrulus.indexer.AbstractPostgresIT;
import org.catalogueoflife.garrulus.indexer.crossref.CrossrefClient;
import org.catalogueoflife.garrulus.indexer.harvest.HarvestOutage;
import org.catalogueoflife.garrulus.indexer.http.PoliteHttp;
import org.catalogueoflife.garrulus.indexer.layer.europepmc.EuropePmcSearchClientTest;
import org.catalogueoflife.garrulus.indexer.registry.CandidateRegistry;
import org.catalogueoflife.garrulus.store.layer.LayerUnmatchedTitleMapper;
import org.catalogueoflife.garrulus.store.registry.DiscoveryTitleMapper;
import org.catalogueoflife.garrulus.store.task.Task;
import org.catalogueoflife.garrulus.store.task.TaskPriority;
import org.catalogueoflife.garrulus.store.task.TaskQueue;
import org.catalogueoflife.garrulus.store.task.TaskState;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.env.MockEnvironment;

/** Discovery from publisher feeds: the journals of {@code layer_unmatched_title}, items counted once each. */
@WireMockTest
class FeedDiscoveryIT extends AbstractPostgresIT {

  static final Clock CLOCK = Clock.fixed(Instant.parse("2026-12-10T00:00:00Z"), ZoneOffset.UTC);

  @Autowired CandidateRegistry registry;
  @Autowired DiscoveryTitleMapper titles;
  @Autowired LayerUnmatchedTitleMapper unmatched;
  @Autowired HarvestOutage outage;
  @Autowired TaskQueue queue;
  @Autowired JdbcTemplate jdbc;

  @BeforeEach
  void clean() {
    jdbc.update("DELETE FROM task");
    jdbc.update("DELETE FROM source_route");
    jdbc.update("DELETE FROM source_signal");
    jdbc.update("DELETE FROM source_classification_raw");
    jdbc.update("DELETE FROM issn_link");
    jdbc.update("DELETE FROM discovery_title");
    jdbc.update("DELETE FROM layer_unmatched_title");
    jdbc.update("DELETE FROM source s WHERE NOT EXISTS (SELECT 1 FROM work w WHERE w.source_id = s.id)");
  }

  DiscoverSourcesHandler handler(WireMockRuntimeInfo w) {
    PoliteHttp http = EuropePmcSearchClientTest.http();
    TitleResolver resolver = new TitleResolver(titles, new CrossrefClient(http, null, w.getHttpBaseUrl() + "/crossref"),
        registry, CLOCK);
    var d = new FeedDiscovery(unmatched, registry, titles, resolver, CLOCK, 2);
    return new DiscoverSourcesHandler(List.of(d), queue, outage, new MockEnvironment());
  }

  static Task task(String payload) {
    return new Task(1L, DiscoverSourcesHandler.TYPE, payload, TaskPriority.BACKFILL, TaskState.RUNNING, 1, Instant.now(),
        null, null, null, null, Instant.now());
  }

  void item(String key, String titleKey, String journal, String issn, String firstSeen) {
    jdbc.update("INSERT INTO layer_unmatched_title (layer, item_key, title_key, journal, issn, first_seen) "
        + "VALUES ('FEED', ?, ?, ?, ?, ?::timestamptz)", key, titleKey, journal, issn, firstSeen);
  }

  void run(WireMockRuntimeInfo w) throws Exception {
    handler(w).handle(task(DiscoverSourcesHandler.start("FEED")));
  }

  @Test
  void issnGroupOfferedAtOnce(WireMockRuntimeInfo w) throws Exception {
    item("10.1/a", "zootaxa", "Zootaxa", "1175-5326", "2026-11-01T00:00:00Z");
    item("10.1/b", "zootaxa", "Zootaxa", "1175-5326", "2026-12-01T10:00:00Z");
    run(w);

    Map<String, Object> s = jdbc.queryForMap("SELECT title, origin, issns, tier FROM source WHERE origin = 'FEED'");
    assertThat(s.get("title")).isEqualTo("Zootaxa");
    assertThat(s.get("tier")).isEqualTo("CANDIDATE");
    assertThat(s.get("issns").toString()).contains("1175-5326");
    Map<String, Object> sig = jdbc.queryForMap("SELECT signal_key, detail->>'items' AS items, "
        + "detail->>'lastSeen' AS last_seen, detail->>'example' AS example FROM source_signal WHERE origin = 'FEED'");
    assertThat(sig.get("signal_key")).isEqualTo("");
    assertThat(sig.get("items")).isEqualTo("2");
    assertThat(sig.get("last_seen").toString()).startsWith("2026-12-01");
    assertThat(sig.get("example")).isEqualTo("10.1/a");
    assertThat(jdbc.queryForObject("SELECT count(*) FROM discovery_title", Long.class)).isZero();
    assertThat(jdbc.queryForObject("SELECT count(*) FROM task WHERE type = 'DISCOVER_SOURCES'", Long.class)).isZero();
  }

  @Test
  void issnOnlyGroupIsOfferedByItsIssn(WireMockRuntimeInfo w) throws Exception {
    // an item with an ISSN but no journal name: the title key and the name are the ISSN itself
    item("10.1/a", "1175-5326", "1175-5326", "1175-5326", "2026-11-01T00:00:00Z");
    item("10.1/b", "1175-5326", "1175-5326", "1175-5326", "2026-12-01T00:00:00Z");
    run(w);
    assertThat(jdbc.queryForObject("SELECT title FROM source WHERE origin = 'FEED'", String.class)).isEqualTo("1175-5326");
    assertThat(jdbc.queryForObject("SELECT count(*) FROM discovery_title", Long.class)).isZero();
  }

  @Test
  void singleItemIsNoSignal(WireMockRuntimeInfo w) throws Exception {
    item("10.1/a", "zootaxa", "Zootaxa", "1175-5326", "2026-11-01T00:00:00Z");
    item("10.1/c", "acarologia", "Acarologia", null, "2026-11-01T00:00:00Z");
    run(w);
    assertThat(jdbc.queryForObject("SELECT count(*) FROM source", Long.class)).isZero();
    assertThat(jdbc.queryForObject("SELECT count(*) FROM discovery_title", Long.class)).isZero();
    assertThat(jdbc.queryForObject("SELECT count(*) FROM task WHERE type = 'DISCOVER_SOURCES'", Long.class)).isZero();
  }

  @Test
  void titleGroupGoesToCrossrefResolution(WireMockRuntimeInfo w) throws Exception {
    item("10.1/a", "acarologia", "Acarologia", null, "2026-11-01T00:00:00Z");
    item("10.1/b", "acarologia", "Acarologia", null, "2026-12-01T00:00:00Z");
    stubFor(get(urlPathEqualTo("/crossref/journals")).willReturn(okJson(
        "{\"message\":{\"items\":[{\"title\":\"Acarologia\",\"ISSN\":[\"0044-586X\",\"2107-7207\"]}]}}")));
    var h = handler(w);
    h.handle(task(DiscoverSourcesHandler.start("FEED")));

    Map<String, Object> row = jdbc.queryForMap("SELECT title, refs, detail->>'items' AS items, "
        + "detail->>'lastSeen' AS last_seen, detail->>'example' AS example FROM discovery_title WHERE origin = 'FEED' "
        + "AND title_key = 'acarologia'");
    assertThat(row.get("title")).isEqualTo("Acarologia");
    assertThat(row.get("refs")).isEqualTo(2);
    assertThat(row.get("items")).isEqualTo("2");
    assertThat(row.get("last_seen").toString()).startsWith("2026-12-01");
    assertThat(jdbc.queryForObject("SELECT count(*) FROM task WHERE type = 'DISCOVER_SOURCES' AND payload::text LIKE "
        + "'%resolve%'", Long.class)).isEqualTo(1);
    assertThat(jdbc.queryForObject("SELECT count(*) FROM source", Long.class)).isZero();

    h.handle(task("{\"origin\":\"FEED\",\"resolve\":true}"));
    Map<String, Object> s = jdbc.queryForMap("SELECT title, issns FROM source WHERE origin = 'FEED'");
    assertThat(s.get("title")).isEqualTo("Acarologia");
    assertThat(s.get("issns").toString()).contains("0044-586X").contains("2107-7207");
    assertThat(jdbc.queryForObject("SELECT detail->>'items' FROM source_signal WHERE origin = 'FEED'", String.class))
        .isEqualTo("2");
  }

  @Test
  void titleRowsThatLeftTheGroupsAreDeleted(WireMockRuntimeInfo w) throws Exception {
    jdbc.update("INSERT INTO discovery_title (origin, title_key, title, refs) VALUES ('FEED', 'gone', 'Gone', 5)");
    jdbc.update("INSERT INTO discovery_title (origin, title_key, title, refs) VALUES ('PLAZI', 'gone', 'Gone', 5)");
    item("10.1/a", "acarologia", "Acarologia", null, "2026-11-01T00:00:00Z");
    item("10.1/b", "acarologia", "Acarologia", null, "2026-12-01T00:00:00Z");
    run(w);
    assertThat(jdbc.queryForList("SELECT title_key FROM discovery_title WHERE origin = 'FEED'", String.class))
        .containsExactly("acarologia");
    assertThat(jdbc.queryForObject("SELECT count(*) FROM discovery_title WHERE origin = 'PLAZI'", Long.class)).isEqualTo(1);
  }

  @Test
  void knownFollowedJournalOnlyGetsTheSignal(WireMockRuntimeInfo w) throws Exception {
    long id = jdbc.queryForObject("INSERT INTO source (title, issns, origin, tier, tier_set_by) "
        + "VALUES ('Zootaxa', '{1175-5326}', 'SEED_TOPIC', 'FOLLOWED', 'SEED') RETURNING id", Long.class);
    jdbc.update("INSERT INTO issn_link (issn, issn_l) VALUES ('1175-5326', '1175-5326') ON CONFLICT DO NOTHING");
    item("10.1/a", "zootaxa", "Zootaxa", "1175-5326", "2026-11-01T00:00:00Z");
    item("10.1/b", "zootaxa", "Zootaxa", "1175-5326", "2026-12-01T00:00:00Z");
    run(w);
    assertThat(jdbc.queryForObject("SELECT count(*) FROM source", Long.class)).isEqualTo(1);
    assertThat(jdbc.queryForObject("SELECT tier FROM source WHERE id = ?", String.class, id)).isEqualTo("FOLLOWED");
    assertThat(jdbc.queryForObject("SELECT count(*) FROM source_signal WHERE source_id = ? AND origin = 'FEED'",
        Long.class, id)).isEqualTo(1);
  }

  @Test
  void oldRowsPurgedAndNotCounted(WireMockRuntimeInfo w) throws Exception {
    // 13 months before 2026-12-10 is 2025-11-10
    item("10.1/old1", "zootaxa", "Zootaxa", "1175-5326", "2025-11-01T00:00:00Z");
    item("10.1/old2", "zootaxa", "Zootaxa", "1175-5326", "2025-10-01T00:00:00Z");
    // 12 to 13 months old: kept, but outside the 12-month window of the signal
    item("10.1/mid", "zootaxa", "Zootaxa", "1175-5326", "2025-11-20T00:00:00Z");
    item("10.1/new", "zootaxa", "Zootaxa", "1175-5326", "2026-12-01T00:00:00Z");
    run(w);
    assertThat(jdbc.queryForList("SELECT item_key FROM layer_unmatched_title ORDER BY item_key", String.class))
        .containsExactly("10.1/mid", "10.1/new");
    // one item in the window: no signal
    assertThat(jdbc.queryForObject("SELECT count(*) FROM source", Long.class)).isZero();
  }
}

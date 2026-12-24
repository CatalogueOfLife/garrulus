package org.catalogueoflife.garrulus.indexer.harvest;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.okJson;
import static com.github.tomakehurst.wiremock.client.WireMock.stubFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static org.assertj.core.api.Assertions.assertThat;

import com.github.tomakehurst.wiremock.junit5.WireMockTest;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import org.catalogueoflife.garrulus.indexer.AbstractPostgresIT;
import org.catalogueoflife.garrulus.store.task.Task;
import org.catalogueoflife.garrulus.store.task.TaskPriority;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

@WireMockTest(httpPort = 18998)
class OpenAlexRecheckHandlerIT extends AbstractPostgresIT {

  private static final String DOI = "10.3897/zookeys.100.1545";

  @DynamicPropertySource
  static void props(DynamicPropertyRegistry r) {
    r.add("garrulus.openalex.base-url", () -> "http://localhost:18998");
    r.add("garrulus.openalex.api-key", () -> "k");
    r.add("garrulus.http.min-interval.localhost", () -> "0s");
    r.add("garrulus.content.tei-recheck-per-day", () -> "1");
  }

  @Autowired OpenAlexRecheckHandler recheck;
  @Autowired JdbcTemplate jdbc;

  @BeforeEach
  void clean() {
    jdbc.update("DELETE FROM task");
    jdbc.update("DELETE FROM api_usage");
    jdbc.update("DELETE FROM work");
    jdbc.update("DELETE FROM source");
  }

  private long source() {
    return jdbc.queryForObject("INSERT INTO source (openalex_id, title, tier, origin, onboarded_at, level) "
        + "VALUES ('S199213172', 'ZooKeys', 'FOLLOWED', 'MANUAL', now(), 'TAXONOMIC') RETURNING id", Long.class);
  }

  private long work(long sourceId, String state, String textLevel) {
    return work(DOI, sourceId, state, textLevel);
  }

  private long work(String doi, long sourceId, String state, String textLevel) {
    return jdbc.queryForObject("INSERT INTO work (doi, source_id, title, abstract, origin, state, text_level, first_seen_at) "
        + "VALUES (?, ?, 'Aus bus', 'An abstract.', 'LIVE', ?, ?, now() - interval '3 days') RETURNING id", Long.class,
        doi, sourceId, state, textLevel);
  }

  private static String openAlex(boolean tei) {
    return openAlex(DOI, "W77", tei);
  }

  private static String openAlex(String doi, String id, boolean tei) {
    return "{\"id\":\"https://openalex.org/" + id + "\",\"doi\":\"https://doi.org/" + doi + "\",\"title\":\"Aus bus\","
        + "\"publication_date\":\"2011-05-20\",\"primary_location\":{\"source\":{\"id\":\"https://openalex.org/S199213172\"}},"
        + "\"has_content\":{\"grobid_xml\":" + tei + "}}";
  }

  private void run() {
    recheck.handle(new Task(1, "OPENALEX_RECHECK", "{}", TaskPriority.LIVE, null, 1, Instant.now(), null, null, null,
        "openalex-recheck", null));
  }

  private List<Map<String, Object>> contentTasks() {
    return jdbc.queryForList("SELECT payload::text AS payload, dedup_key, priority, run_after FROM task WHERE type = 'RESOLVE_CONTENT'");
  }

  /** OpenAlex files the work under a source that is an alias of the journal (merged into it): the kept journal's. */
  @Test
  void aWorkOfAnAliasSourceIsFiledUnderTheKeptJournal() {
    long kept = jdbc.queryForObject("INSERT INTO source (openalex_id, title, tier, origin, onboarded_at) "
        + "VALUES ('S555', 'Kept', 'FOLLOWED', 'MANUAL', now()) RETURNING id", Long.class);
    jdbc.update("INSERT INTO source_openalex_alias (openalex_id, source_id) VALUES ('S199213172', ?)", kept);
    long id = jdbc.queryForObject("INSERT INTO work (doi, title, abstract, origin, state, text_level, first_seen_at) "
        + "VALUES (?, 'Aus bus', 'An abstract.', 'LIVE', 'CONTENT_RESOLVED', 'ABSTRACT_ONLY', now() - interval '3 days') "
        + "RETURNING id", Long.class, DOI);
    stubFor(get(urlPathEqualTo("/works/doi:" + DOI)).willReturn(okJson(openAlex(false))));

    run();

    assertThat(jdbc.queryForObject("SELECT source_id FROM work WHERE id = ?", Long.class, id)).isEqualTo(kept);
  }

  /** A work resolved before OpenAlex had TEI is resolved again with all routes (the TEI one is the paid one). */
  @Test
  void teiOnResolvedWorkReresolves() {
    long id = work(source(), "CONTENT_RESOLVED", "ABSTRACT_ONLY");
    stubFor(get(urlPathEqualTo("/works/doi:" + DOI)).willReturn(okJson(openAlex(true))));

    run();

    var tasks = contentTasks();
    assertThat(tasks).hasSize(1);
    assertThat(tasks.getFirst().get("dedup_key")).isEqualTo("content:" + id + ":tei");
    String payload = tasks.getFirst().get("payload").toString().replace(" ", "");
    assertThat(payload).contains("\"workId\":" + id).contains("\"tei\":true").doesNotContain("freeOnly");
    assertThat(jdbc.queryForObject("SELECT openalex_has_tei FROM work WHERE id = ?", Boolean.class, id)).isTrue();
    assertThat(((Number) tasks.getFirst().get("priority")).intValue()).isEqualTo(TaskPriority.REPROCESS.code());
  }

  /** The full text kept under Crossref's licence follows the one OpenAlex gives. */
  @Test
  void aChangedLicenceIsApplied() {
    long id = work(source(), "INDEXED", "FULLTEXT");
    jdbc.update("UPDATE work SET license = 'cc-by', access_layer = 'CROSSREF' WHERE id = ?", id);
    stubFor(get(urlPathEqualTo("/works/doi:" + DOI)).willReturn(okJson(openAlex(false).replace(
        "\"primary_location\":{", "\"primary_location\":{\"license\":\"cc-by-nc\","))));

    run();

    assertThat(jdbc.queryForObject("SELECT license FROM work WHERE id = ?", String.class, id)).isEqualTo("cc-by-nc");
    assertThat(jdbc.queryForObject("SELECT payload::text FROM task WHERE type = 'LICENCE_APPLY'", String.class)
        .replace(" ", "")).isEqualTo("{\"workIds\":[" + id + "],\"withhold\":false}");
  }

  /** Only a work the TEI route would take: followed taxonomic source, not BACKFILL, a key (the OpenAlex id comes with the record). */
  @Test
  void teiForAWorkTheRouteWouldNotTakeEnqueuesNothing() {
    long broad = jdbc.queryForObject("INSERT INTO source (openalex_id, title, tier, origin, onboarded_at, level) "
        + "VALUES ('S199213172', 'ZooKeys', 'FOLLOWED', 'MANUAL', now(), 'SPECIES') RETURNING id", Long.class);
    work(broad, "CONTENT_RESOLVED", "ABSTRACT_ONLY");
    stubFor(get(urlPathEqualTo("/works/doi:" + DOI)).willReturn(okJson(openAlex(true))));
    run();
    assertThat(contentTasks()).isEmpty();

    jdbc.update("DELETE FROM work");
    jdbc.update("UPDATE source SET level = 'TAXONOMIC'");
    long id = work(broad, "CONTENT_RESOLVED", "ABSTRACT_ONLY");
    jdbc.update("UPDATE work SET origin = 'BACKFILL' WHERE id = ?", id);
    run();
    assertThat(contentTasks()).isEmpty();
  }

  /** A day takes at most the cap (1 here); the next work waits for the next day instead of being dropped. */
  @Test
  void teiRechecksAreCappedPerDay() {
    long src = source();
    String doi2 = "10.3897/zookeys.100.1546";
    work("10.3897/zookeys.100.1545", src, "CONTENT_RESOLVED", "ABSTRACT_ONLY");
    work(doi2, src, "CONTENT_RESOLVED", "ABSTRACT_ONLY");
    stubFor(get(urlPathEqualTo("/works/doi:" + DOI)).willReturn(okJson(openAlex(DOI, "W77", true))));
    stubFor(get(urlPathEqualTo("/works/doi:" + doi2)).willReturn(okJson(openAlex(doi2, "W78", true))));

    run();

    var tasks = contentTasks();
    assertThat(tasks).hasSize(2);
    // the first re-resolve is due now; the one over the cap waits for the first later UTC day with room, at 00:10
    // (TeiRecheck): a fixed time of day, whatever the hour the test runs at
    Instant tomorrow = LocalDate.now(ZoneOffset.UTC).plusDays(1).atTime(LocalTime.of(0, 10)).toInstant(ZoneOffset.UTC);
    var runAfters = tasks.stream().map(t -> ((java.sql.Timestamp) t.get("run_after")).toInstant()).toList();
    assertThat(runAfters).filteredOn(at -> at.equals(tomorrow)).hasSize(1);
    assertThat(runAfters).filteredOn(at -> !at.isAfter(Instant.now())).hasSize(1); // the other is due now
  }

  @Test
  void noTeiTaskWithoutTeiOrWithFullTextOrBeforeTheFirstResolve() {
    long src = source();
    work(src, "CONTENT_RESOLVED", "ABSTRACT_ONLY");
    stubFor(get(urlPathEqualTo("/works/doi:" + DOI)).willReturn(okJson(openAlex(false))));
    run();
    assertThat(contentTasks()).isEmpty(); // OpenAlex has no TEI

    jdbc.update("DELETE FROM work");
    work(src, "INDEXED", "FULLTEXT");
    stubFor(get(urlPathEqualTo("/works/doi:" + DOI)).willReturn(okJson(openAlex(true))));
    run();
    assertThat(contentTasks()).isEmpty(); // the work has its full text already

    jdbc.update("DELETE FROM work");
    work(src, "DISCOVERED", null);
    run();
    assertThat(contentTasks().stream().filter(t -> t.get("dedup_key").toString().endsWith(":tei"))).isEmpty(); // first resolve follows
  }

  @Test
  void aTeiThatWasThereBeforeIsNotRequeued() {
    long id = work(source(), "CONTENT_RESOLVED", "ABSTRACT_ONLY");
    jdbc.update("UPDATE work SET openalex_has_tei = true WHERE id = ?", id);
    stubFor(get(urlPathEqualTo("/works/doi:" + DOI)).willReturn(okJson(openAlex(true))));
    run();
    assertThat(contentTasks()).isEmpty();
  }
}

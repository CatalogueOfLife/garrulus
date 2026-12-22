package org.catalogueoflife.garrulus.indexer.registry;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.containing;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static org.assertj.core.api.Assertions.assertThat;

import com.github.tomakehurst.wiremock.WireMockServer;
import com.github.tomakehurst.wiremock.core.WireMockConfiguration;
import java.time.Instant;
import org.catalogueoflife.garrulus.indexer.AbstractPostgresIT;
import org.catalogueoflife.garrulus.store.task.Task;
import org.catalogueoflife.garrulus.store.task.TaskPriority;
import org.catalogueoflife.garrulus.store.task.TaskState;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/** FILL_HOMEPAGES against stubbed OpenAlex and Wikidata: OpenAlex first, then Wikidata, then the routes. */
class FillHomepagesHandlerIT extends AbstractPostgresIT {

  static final WireMockServer API = new WireMockServer(WireMockConfiguration.options().dynamicPort());

  static {
    API.start();
  }

  @DynamicPropertySource
  static void props(DynamicPropertyRegistry r) {
    r.add("garrulus.openalex.base-url", API::baseUrl);
    r.add("garrulus.links.wikidata.base-url", () -> API.baseUrl() + "/sparql");
  }

  @AfterAll
  static void stop() {
    API.stop();
  }

  @Autowired FillHomepagesHandler handler;
  @Autowired JdbcTemplate jdbc;

  @BeforeEach
  void reset() {
    jdbc.update("DELETE FROM source_route");
    jdbc.update("DELETE FROM work"); // other ITs leave works that refer to a source (shared database, any class order)
    jdbc.update("DELETE FROM source");
    jdbc.update("DELETE FROM task WHERE type = 'FILL_HOMEPAGES'");
    API.resetAll();
  }

  long source(String title, String tier, String openalexId, String... issns) {
    return jdbc.queryForObject("INSERT INTO source (title, tier, origin, openalex_id, issns) VALUES (?, ?, 'MANUAL', ?, ?) "
        + "RETURNING id", Long.class, title, tier, openalexId, issns);
  }

  String homepage(long id) {
    return jdbc.queryForObject("SELECT homepage FROM source WHERE id = ?", String.class, id);
  }

  static Task task(String payload) {
    return new Task(1L, "FILL_HOMEPAGES", payload, TaskPriority.BACKFILL, TaskState.RUNNING, 1, Instant.now(), null, null,
        null, null, Instant.now());
  }

  @Test
  void openAlexThenWikidataThenRoutesForEveryTier() throws Exception {
    long zootaxa = source("Zootaxa", "FOLLOWED", "S1", "1175-5326");
    long noOaHomepage = source("Bulletin", "CANDIDATE", "S2", "1234-5679");
    long noOaId = source("Baltic Journal of Coleopterology", "CANDIDATE", null, "1407-8619");
    long viaRoute = source("Belgian Journal", "EXCLUDED", null);
    jdbc.update("INSERT INTO source_route (source_id, layer, config, status, origin) VALUES "
        + "(?, 'OAI', '{\"base\":\"https://journals.example.org/index.php/bje/oai\"}'::jsonb, 'ACTIVE', 'ADMIN')", viaRoute);
    long admin = source("Emptied by an admin", "FOLLOWED", "S3");
    jdbc.update("UPDATE source SET homepage_set_by = 'ADMIN' WHERE id = ?", admin);
    long known = source("Known", "FOLLOWED", "S4");
    jdbc.update("UPDATE source SET homepage = 'https://known.example.org/' WHERE id = ?", known);

    API.stubFor(get(urlPathEqualTo("/sources")).willReturn(aResponse().withHeader("Content-Type", "application/json")
        .withBody("{\"results\":[{\"id\":\"https://openalex.org/S1\",\"homepage_url\":\"http://www.mapress.com/zootaxa/\"},"
            + "{\"id\":\"https://openalex.org/S2\",\"homepage_url\":null}]}")));
    String row = "{\"issn\":{\"value\":\"%s\"},\"item\":{\"value\":\"http://www.wikidata.org/entity/%s\"},"
        + "\"site\":{\"value\":\"%s\"}}";
    API.stubFor(get(urlPathEqualTo("/sparql")).willReturn(aResponse().withHeader("Content-Type", "application/json")
        .withBody("{\"results\":{\"bindings\":[" + row.formatted("1234-5679", "Q2", "https://bulletin.example.org/") + ","
            + row.formatted("1407-8619", "Q3", "https://bjc.sggw.edu.pl/") + "]}}")));

    handler.handle(task("{}"));

    assertThat(homepage(zootaxa)).isEqualTo("http://www.mapress.com/zootaxa/");
    assertThat(homepage(noOaHomepage)).isEqualTo("https://bulletin.example.org/");
    assertThat(homepage(noOaId)).isEqualTo("https://bjc.sggw.edu.pl/");
    assertThat(homepage(viaRoute)).isEqualTo("https://journals.example.org/index.php/bje");
    assertThat(homepage(admin)).isNull();
    assertThat(homepage(known)).isEqualTo("https://known.example.org/");
    // OpenAlex only for the journals it has an id of and that need one; Wikidata only for those OpenAlex left
    API.verify(1, getRequestedFor(urlPathEqualTo("/sources")).withQueryParam("filter", containing("ids.openalex:S1|S2"))
        .withQueryParam("select", containing("homepage_url")));
    API.verify(1, getRequestedFor(urlPathEqualTo("/sparql")).withQueryParam("query", containing("\"1234-5679\" \"1407-8619\"")));
    assertThat(jdbc.queryForObject("SELECT count(*) FROM task WHERE type = 'FILL_HOMEPAGES'", Integer.class)).isZero();
  }

  @Test
  void aFullBatchContinuesAndARefusingWikidataIsSkipped() throws Exception {
    long a = source("Journal A", "CANDIDATE", null, "1234-5679");
    source("Journal B", "CANDIDATE", null, "1175-5326");
    API.stubFor(get(urlPathEqualTo("/sparql")).willReturn(aResponse().withStatus(400)));

    handler.handle(task("{\"batch\":1}"));

    assertThat(homepage(a)).isNull();
    assertThat(jdbc.queryForObject("SELECT payload::text FROM task WHERE type = 'FILL_HOMEPAGES' AND dedup_key = ?",
        String.class, "fill-homepages:" + a)).contains("\"afterId\": " + a).contains("\"batch\": 1");
  }
}

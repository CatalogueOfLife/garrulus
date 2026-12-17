package org.catalogueoflife.garrulus.indexer.licence;

import static com.github.tomakehurst.wiremock.client.WireMock.*;
import static org.assertj.core.api.Assertions.assertThat;

import com.github.tomakehurst.wiremock.junit5.WireMockRuntimeInfo;
import com.github.tomakehurst.wiremock.junit5.WireMockTest;
import java.time.Clock;
import java.util.List;
import java.util.Map;
import org.catalogueoflife.garrulus.indexer.AbstractPostgresIT;
import org.catalogueoflife.garrulus.indexer.content.LicencePolicy;
import org.catalogueoflife.garrulus.indexer.crossref.CrossrefClient;
import org.catalogueoflife.garrulus.indexer.layer.europepmc.EuropePmcSearchClientTest;
import org.catalogueoflife.garrulus.store.licence.WorkLicenceMapper;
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

/** The Crossref licence backfill against a WireMock Crossref. */
@WireMockTest
class LicenceBackfillHandlerIT extends AbstractPostgresIT {

  private static final String PAGE = "https://backfill.elpub.ru/jour/about/editorialPolicies#openAccessPolicy";

  @Autowired WorkMapper works;
  @Autowired LicenceValues licenceValues;
  @Autowired WorkLicenceMapper workLicences;
  @Autowired TaskQueue queue;
  @Autowired JdbcTemplate jdbc;
  @Autowired Clock clock;

  @BeforeEach
  void clean() {
    jdbc.update("DELETE FROM task");
    jdbc.update("DELETE FROM work_licence");
    jdbc.update("DELETE FROM work");
    LicencePolicy.setPages(Map.of("backfill.elpub.ru/jour/about/editorialpolicies",
        new LicencePolicy.PageState("boai", false)));
  }

  @AfterEach
  void noPages() {
    LicencePolicy.setPages(Map.of());
  }

  private long work(String doi, String licence, String accessLayer) {
    return jdbc.queryForObject("INSERT INTO work (doi, title, origin, state, license, access_layer) "
        + "VALUES (?, 'T', 'LIVE', 'INDEXED', ?, ?) RETURNING id", Long.class, doi, licence, accessLayer);
  }

  private LicenceBackfillHandler handler(WireMockRuntimeInfo w) {
    return new LicenceBackfillHandler(works, new CrossrefClient(EuropePmcSearchClientTest.http(), null,
        w.getHttpBaseUrl()), licenceValues, workLicences, queue);
  }

  private void run(WireMockRuntimeInfo w, long afterId) throws Exception {
    handler(w).handle(new Task(0, LicenceBackfillHandler.TYPE, "{\"afterId\":" + afterId + ",\"batch\":100}",
        TaskPriority.BACKGROUND, TaskState.RUNNING, 1, null, null, null, null, null, null));
  }

  private static String item(String doi, String... urls) {
    StringBuilder l = new StringBuilder();
    for (String u : urls) l.append(l.isEmpty() ? "" : ",").append("{\"URL\":\"").append(u).append("\"}");
    return "{\"DOI\":\"" + doi + "\",\"license\":[" + l + "]}";
  }

  @Test
  void storesCrossrefValuesAndAppliesWhereTheLicenceChanges(WireMockRuntimeInfo w) throws Exception {
    long a = work("10.5555/lb1", null, null);
    long b = work("10.5555/lb2", "cc-by", "OPENALEX");
    long c = work("10.5555/lb3", null, null);
    long d = work(null, null, null);
    stubFor(get(urlPathEqualTo("/works")).withQueryParam("select", equalTo("DOI,license")).willReturn(okJson(
        "{\"message\":{\"items\":[" + item("10.5555/LB1", PAGE) + ","
            + item("10.5555/lb2", "http://creativecommons.org/licenses/by/4.0/") + ","
            + item("10.5555/lb3", "https://www.elsevier.com/tdm/userlicense/1.0/") + "]}}")));
    run(w, 0);
    assertThat(jdbc.queryForList("SELECT DISTINCT work_id FROM work_licence WHERE layer = 'CROSSREF' ORDER BY 1",
        Long.class)).containsExactly(a, b, c);
    List<String> applies = jdbc.queryForList("SELECT payload::text FROM task WHERE type = 'LICENCE_APPLY'",
        String.class);
    assertThat(applies).singleElement().satisfies(p -> assertThat(p).contains("[" + a + "]"));
    assertThat(jdbc.queryForObject("SELECT payload->>'afterId' FROM task WHERE type = 'LICENCE_BACKFILL'",
        String.class)).isEqualTo(String.valueOf(d));
    verify(1, getRequestedFor(urlPathEqualTo("/works")));
  }

  @Test
  void anEmptyBatchEndsTheBackfill(WireMockRuntimeInfo w) throws Exception {
    long a = work("10.5555/lb9", null, null);
    run(w, a);
    assertThat(jdbc.queryForObject("SELECT count(*) FROM task", Integer.class)).isZero();
  }
}

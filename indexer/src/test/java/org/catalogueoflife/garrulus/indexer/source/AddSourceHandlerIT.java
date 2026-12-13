package org.catalogueoflife.garrulus.indexer.source;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;
import org.catalogueoflife.garrulus.indexer.AbstractPostgresIT;
import org.catalogueoflife.garrulus.store.task.Task;
import org.catalogueoflife.garrulus.store.task.TaskPriority;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

/** {@code ADD_SOURCE} of a journal without ISSN and OpenAlex id: title, homepage and optionally a route. */
class AddSourceHandlerIT extends AbstractPostgresIT {

  @Autowired AddSourceHandler add;
  @Autowired JdbcTemplate jdbc;

  @BeforeEach
  void clean() {
    jdbc.update("DELETE FROM task");
    jdbc.update("DELETE FROM source_route");
    jdbc.update("DELETE FROM work"); // other ITs of this context leave works behind
    jdbc.update("DELETE FROM source");
  }

  private static Task task(String payload) {
    return new Task(1, "ADD_SOURCE", payload, TaskPriority.LIVE, null, 1, null, null, null, null, null, null);
  }

  private static final String OAI = "{\"layer\":\"OAI\",\"config\":{\"base\":\"https://www.mapress.com/oai\"}}";

  @Test
  void handlerCreatesJournalAndPendingRouteAndVerifies() {
    add.handle(task("{\"title\":\"Zoo Taxa\",\"homepage\":\"https://www.mapress.com/zt/\",\"tier\":\"FOLLOWED\",\"route\":"
        + OAI + "}"));

    Map<String, Object> s = jdbc.queryForMap("SELECT * FROM source");
    assertThat(s).containsEntry("title", "Zoo Taxa").containsEntry("title_set_by", "ADMIN")
        .containsEntry("homepage", "https://www.mapress.com/zt/").containsEntry("homepage_set_by", "ADMIN")
        .containsEntry("tier", "FOLLOWED").containsEntry("tier_set_by", "ADMIN").containsEntry("origin", "MANUAL")
        .containsEntry("active", true).containsEntry("publication_status", "ACTIVE");
    assertThat(s.get("openalex_id")).isNull();
    assertThat(s.get("issn_l")).isNull();
    assertThat(s.get("candidate_score")).isNull();
    long id = ((Number) s.get("id")).longValue();
    assertThat(jdbc.queryForList("SELECT origin FROM source_signal WHERE source_id = ? AND signal_key = 'admin'",
        String.class, id)).containsExactly("MANUAL");

    Map<String, Object> route = jdbc.queryForMap("SELECT id, layer, status, origin, config::text AS c FROM source_route "
        + "WHERE source_id = ?", id);
    assertThat(route).containsEntry("layer", "OAI").containsEntry("status", "PENDING").containsEntry("origin", "ADMIN");
    assertThat((String) route.get("c")).contains("https://www.mapress.com/oai");
    // a followed journal's route is verified at once; no identification (no keys), no Crossref onboarding pass
    assertThat(jdbc.queryForList("SELECT dedup_key FROM task WHERE type = 'VERIFY_ROUTE'", String.class))
        .containsExactly("verify-route:" + route.get("id"));
    assertThat(jdbc.queryForObject("SELECT count(*) FROM task WHERE type IN ('IDENTIFY_SOURCE','ONBOARD_SOURCE')",
        Long.class)).isZero();
  }

  @Test
  void candidateRouteStaysPendingWithoutVerification() {
    add.handle(task("{\"title\":\"Zoores\",\"homepage\":\"https://www.zoores.ac.cn/\",\"tier\":\"CANDIDATE\",\"route\":"
        + OAI + "}"));
    assertThat(jdbc.queryForObject("SELECT tier FROM source", String.class)).isEqualTo("CANDIDATE");
    assertThat(jdbc.queryForObject("SELECT status FROM source_route", String.class)).isEqualTo("PENDING");
    assertThat(jdbc.queryForObject("SELECT count(*) FROM task", Long.class)).isZero();
  }

  @Test
  void journalWithoutARoute() {
    add.handle(task("{\"title\":\"Zoores\",\"homepage\":\"https://www.zoores.ac.cn/\",\"tier\":\"FOLLOWED\",\"route\":null}"));
    assertThat(jdbc.queryForObject("SELECT count(*) FROM source", Long.class)).isEqualTo(1);
    assertThat(jdbc.queryForObject("SELECT count(*) FROM source_route", Long.class)).isZero();
    assertThat(jdbc.queryForObject("SELECT count(*) FROM task", Long.class)).isZero();
  }

  @Test
  void aDuplicateIsLeftAlone() {
    jdbc.update("INSERT INTO source (title, homepage, origin) VALUES ('Zoo Taxa', 'http://mapress.com/zt', 'MANUAL')");
    add.handle(task("{\"title\":\"ZOO TAXA\",\"homepage\":\"https://www.mapress.com/other\",\"tier\":\"FOLLOWED\",\"route\":"
        + OAI + "}"));
    assertThat(jdbc.queryForObject("SELECT count(*) FROM source", Long.class)).isEqualTo(1);
    assertThat(jdbc.queryForObject("SELECT count(*) FROM source_route", Long.class)).isZero();
    assertThat(jdbc.queryForObject("SELECT count(*) FROM task", Long.class)).isZero();
    // a second run of the same task is the same
    add.handle(task("{\"title\":\"Zoo Taxa\",\"homepage\":\"http://mapress.com/zt\",\"tier\":\"FOLLOWED\"}"));
    assertThat(jdbc.queryForObject("SELECT count(*) FROM source", Long.class)).isEqualTo(1);
  }

  @Test
  void aSecondRunOfTheSameTaskAddsNothing() {
    String p = "{\"title\":\"Zoo Taxa\",\"homepage\":\"https://www.mapress.com/zt/\",\"tier\":\"FOLLOWED\",\"route\":" + OAI + "}";
    add.handle(task(p));
    add.handle(task(p));
    assertThat(jdbc.queryForObject("SELECT count(*) FROM source", Long.class)).isEqualTo(1);
    assertThat(jdbc.queryForObject("SELECT count(*) FROM source_route", Long.class)).isEqualTo(1);
  }

  @Test
  void badPayloadFails() {
    for (String p : List.of("{\"title\":\"X\",\"homepage\":\"https://a.example.org/\",\"tier\":\"EXCLUDED\"}",
        "{\"title\":\" \",\"homepage\":\"https://a.example.org/\",\"tier\":\"FOLLOWED\"}",
        "{\"title\":\"X\",\"homepage\":\"\",\"tier\":\"FOLLOWED\"}")) {
      org.assertj.core.api.Assertions.assertThatThrownBy(() -> add.handle(task(p)))
          .isInstanceOf(IllegalArgumentException.class);
    }
  }
}

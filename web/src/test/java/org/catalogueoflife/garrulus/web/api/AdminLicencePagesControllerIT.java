package org.catalogueoflife.garrulus.web.api;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.http.HttpResponse;
import org.catalogueoflife.garrulus.web.AbstractPostgresIT;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

@org.springframework.context.annotation.Import(AdminLookupControllerIT.Resolver.class)
class AdminLicencePagesControllerIT extends AbstractPostgresIT {

  static final ObjectMapper JSON = new ObjectMapper();
  static final String DEPOSITED = "https://www.mapress.com/jour/about/editorialPolicies#openAccessPolicy";
  static final String KEY = "www.mapress.com/jour/about/editorialpolicies";

  @LocalServerPort int port;
  @Autowired JdbcTemplate jdbc;

  @BeforeEach
  void clean() {
    jdbc.update("DELETE FROM task");
    jdbc.update("DELETE FROM licence_page_read");
    jdbc.update("DELETE FROM licence_page_event WHERE page_key = ?", KEY);
    jdbc.update("DELETE FROM licence_page WHERE page_key = ?", KEY);
    jdbc.update("DELETE FROM licence_unmapped WHERE value = ?", DEPOSITED);
  }

  HttpResponse<String> call(String method, String path, @Nullable String body) throws Exception {
    return AdminLookupControllerIT.call(port, method, path, body, "test-token");
  }

  private long read() throws Exception {
    HttpResponse<String> r = call("POST", "/api/admin/licence-pages/reads", "{\"url\":\"" + DEPOSITED + "\"}");
    assertThat(r.statusCode()).isEqualTo(202);
    return JSON.readTree(r.body()).path("id").asLong();
  }

  private void done(long readId) {
    jdbc.update("UPDATE licence_page_read SET state = 'DONE', final_url = url, policy_text = 'Open access policy: CC BY',"
        + " policy_hash = 'h1', finished = now() WHERE id = ?", readId);
  }

  private long tasks(String type) {
    return jdbc.queryForObject("SELECT count(*) FROM task WHERE type = ?", Long.class, type);
  }

  @Test
  void withoutTheTokenItIs401() throws Exception {
    assertThat(AdminLookupControllerIT.call(port, "GET", "/api/admin/licence-pages", null, null).statusCode())
        .isEqualTo(401);
    assertThat(AdminLookupControllerIT.call(port, "GET", "/api/admin/licence-pages", null, "wrong").statusCode())
        .isEqualTo(401);
  }

  @Test
  void aReadIsQueued() throws Exception {
    long id = read();
    var task = jdbc.queryForMap("SELECT type, payload::text AS p, dedup_key, priority FROM task");
    assertThat(task).containsEntry("type", "LICENCE_PAGE_READ").containsEntry("dedup_key", "licence-page-read:" + id);
    assertThat(JSON.readTree((String) task.get("p")).path("readId").asLong()).isEqualTo(id);
    JsonNode got = JSON.readTree(call("GET", "/api/admin/licence-pages/reads/" + id, null).body());
    assertThat(got.path("state").asString()).isEqualTo("QUEUED");
    assertThat(got.path("url").asString()).isEqualTo(DEPOSITED);
    assertThat(call("POST", "/api/admin/licence-pages/reads", "{\"url\":\"ftp://x.example/\"}").statusCode())
        .isEqualTo(400);
    assertThat(call("GET", "/api/admin/licence-pages/reads/999999", null).statusCode()).isEqualTo(404);
  }

  @Test
  void mappingNeedsAFinishedReadAndACode() throws Exception {
    long id = read();
    String put = "{\"code\":\"boai\",\"readId\":" + id + "}";
    assertThat(call("PUT", "/api/admin/licence-pages", put).statusCode()).isEqualTo(400);
    done(id);
    assertThat(call("PUT", "/api/admin/licence-pages", "{\"code\":\"mit\",\"readId\":" + id + "}").statusCode())
        .isEqualTo(400);
    assertThat(jdbc.queryForObject("SELECT count(*) FROM licence_page WHERE page_key = ?", Long.class, KEY)).isZero();
  }

  @Test
  void aSecondChangeWhileTheFirstIsReadGetsItsOwnReinterpret() throws Exception {
    long id = read();
    done(id);
    jdbc.update("DELETE FROM task");
    assertThat(call("PUT", "/api/admin/licence-pages", "{\"code\":\"boai\",\"readId\":" + id + "}").statusCode())
        .isEqualTo(200);
    // the indexer has claimed it (it read the pages before the next change)
    jdbc.update("UPDATE task SET state = 'RUNNING' WHERE type = 'LICENCE_REINTERPRET'");
    assertThat(call("DELETE", "/api/admin/licence-pages?page=" + KEY, null).statusCode()).isEqualTo(204);
    assertThat(jdbc.queryForObject("SELECT count(*) FROM task WHERE type = 'LICENCE_REINTERPRET' AND state = 'QUEUED'",
        Long.class)).isEqualTo(1);
  }

  @Test
  void aPageIsMappedConfirmedAndRemoved() throws Exception {
    jdbc.update("INSERT INTO licence_unmapped (origin, value, seen) VALUES ('CROSSREF', ?, 3)", DEPOSITED);
    long id = read();
    done(id);
    jdbc.update("DELETE FROM task");
    HttpResponse<String> r = call("PUT", "/api/admin/licence-pages",
        "{\"code\":\"boai\",\"readId\":" + id + ",\"note\":\"BOAI wording\"}");
    assertThat(r.statusCode()).isEqualTo(200);
    JsonNode page = JSON.readTree(r.body());
    assertThat(page.path("pageKey").asString()).isEqualTo(KEY);
    assertThat(page.path("code").asString()).isEqualTo("boai");
    assertThat(page.path("state").asString()).isEqualTo("ACTIVE");
    assertThat(page.path("policyHash").asString()).isEqualTo("h1");
    assertThat(page.path("confirmedBy").asString()).isEqualTo("token");
    assertThat(jdbc.queryForObject("SELECT count(*) FROM licence_unmapped WHERE value = ?", Long.class, DEPOSITED))
        .isZero();
    assertThat(tasks("LICENCE_REINTERPRET")).isEqualTo(1);
    assertThat(jdbc.queryForObject("SELECT payload->>'page' FROM task WHERE type = 'LICENCE_REINTERPRET'",
        String.class)).isEqualTo(KEY);

    // recode with the same read
    assertThat(call("PUT", "/api/admin/licence-pages", "{\"page\":\"" + KEY + "\",\"code\":\"cc-by\",\"readId\":"
        + id + "}").statusCode()).isEqualTo(200);

    // confirm needs a check's text
    assertThat(call("POST", "/api/admin/licence-pages/confirm", "{\"page\":\"" + KEY + "\"}").statusCode())
        .isEqualTo(409);
    jdbc.update("UPDATE licence_page SET state = 'SUSPENDED', suspended_at = now(), last_check_outcome = 'CHANGED', "
        + "last_check_text = 'Open access policy: CC BY 4.0', last_check_hash = 'h2' WHERE page_key = ?", KEY);
    JsonNode confirmed = JSON.readTree(call("POST", "/api/admin/licence-pages/confirm", "{\"page\":\"" + KEY + "\"}")
        .body());
    assertThat(confirmed.path("state").asString()).isEqualTo("ACTIVE");
    assertThat(confirmed.path("policyHash").asString()).isEqualTo("h2");

    JsonNode list = JSON.readTree(call("GET", "/api/admin/licence-pages", null).body());
    assertThat(list.findValuesAsString("pageKey")).contains(KEY);

    assertThat(call("DELETE", "/api/admin/licence-pages?page=" + KEY, null).statusCode()).isEqualTo(204);
    assertThat(jdbc.queryForObject("SELECT count(*) FROM licence_page WHERE page_key = ?", Long.class, KEY)).isZero();
    JsonNode events = JSON.readTree(call("GET", "/api/admin/licence-pages/events?page=" + KEY, null).body());
    assertThat(events.findValuesAsString("action")).containsExactly("CREATED", "RECODED", "CONFIRMED", "REMOVED");
    assertThat(tasks("LICENCE_REINTERPRET")).isGreaterThanOrEqualTo(1);
    assertThat(call("DELETE", "/api/admin/licence-pages?page=" + KEY, null).statusCode()).isEqualTo(404);
  }
}

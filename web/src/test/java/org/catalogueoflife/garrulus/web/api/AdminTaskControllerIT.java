package org.catalogueoflife.garrulus.web.api;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.List;
import java.util.Map;
import org.catalogueoflife.garrulus.web.AbstractPostgresIT;
import org.catalogueoflife.garrulus.web.WebApplication;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;

class AdminTaskControllerIT extends AbstractPostgresIT {

  static final String BODY = "{\"type\":\"PING\",\"payload\":{},\"priority\":\"LIVE\",\"dedupKey\":null}";

  @LocalServerPort int port;
  @Autowired JdbcTemplate jdbc;

  static HttpResponse<String> post(int port, String token) throws Exception {
    HttpRequest.Builder b =
        HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api/admin/tasks"))
            .header("Content-Type", "application/json")
            .POST(HttpRequest.BodyPublishers.ofString(BODY));
    if (token != null) {
      b.header("X-Admin-Token", token);
    }
    return HttpClient.newHttpClient().send(b.build(), HttpResponse.BodyHandlers.ofString());
  }

  /** Raw HTTP so that the request target stays exactly as written (HttpClient would normalise it). */
  static String rawPost(int port, String target, String token) throws Exception {
    try (java.net.Socket sock = new java.net.Socket("localhost", port)) {
      String req =
          "POST " + target + " HTTP/1.1\r\nHost: localhost\r\nContent-Type: application/json\r\n"
              + (token == null ? "" : "X-Admin-Token: " + token + "\r\n")
              + "Content-Length: " + BODY.length() + "\r\nConnection: close\r\n\r\n" + BODY;
      sock.getOutputStream().write(req.getBytes(java.nio.charset.StandardCharsets.UTF_8));
      return new String(sock.getInputStream().readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
    }
  }

  @Test
  void oddPathsCannotBypassTheToken() throws Exception {
    long before = jdbc.queryForObject("select count(*) from task", Long.class);
    for (String target :
        List.of(
            "/api/%61dmin/tasks",
            "/api//admin/tasks",
            "/api/./admin/tasks",
            "/api/admin/./tasks",
            "/api/admin//tasks",
            "/api/admin/tasks/",
            "/api/admin/tasks;x=1",
            "/api/%41dmin/tasks")) {
      String status = rawPost(port, target, null).lines().findFirst().orElse("");
      assertThat(status).as(target).doesNotContain(" 202").matches("HTTP/1.1 (401|404|400|403).*");
    }
    assertThat(jdbc.queryForObject("select count(*) from task", Long.class)).isEqualTo(before);
  }

  @Test
  void ping() throws Exception {
    HttpResponse<String> r =
        HttpClient.newHttpClient()
            .send(
                HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api/ping")).build(),
                HttpResponse.BodyHandlers.ofString());
    assertThat(r.statusCode()).isEqualTo(200);
    assertThat(r.body()).isEqualTo("pong");
  }

  @Test
  void enqueuesWithValidToken() throws Exception {
    HttpResponse<String> r = post(port, "test-token");
    assertThat(r.statusCode()).isEqualTo(202);
    assertThat(r.body()).matches("\\{\\s*\"id\"\\s*:\\s*\\d+\\s*}");
    long id = Long.parseLong(r.body().replaceAll("\\D", ""));
    List<Map<String, Object>> rows = jdbc.queryForList("select state, type from task where id = ?", id);
    assertThat(rows).hasSize(1);
    assertThat(rows.get(0)).containsEntry("state", "QUEUED").containsEntry("type", "PING");
  }

  static HttpResponse<String> get(int port, String query, String token) throws Exception {
    HttpRequest.Builder b = HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api/admin/tasks" + query));
    if (token != null) b.header("X-Admin-Token", token);
    return HttpClient.newHttpClient().send(b.build(), HttpResponse.BodyHandlers.ofString());
  }

  @Test
  void listsDeadTasksWithTheirErrorsGrouped() throws Exception {
    jdbc.update("DELETE FROM task");
    jdbc.update("INSERT INTO task (type, payload, priority, state, attempts, last_error, finished) VALUES "
        + "('FIND_NAMES', '{\"workId\":1}', 1, 'DEAD', 5, 'java.io.IOException: HTTP 500 for work 1', now() - interval '2 hours'), "
        + "('FIND_NAMES', '{\"workId\":2}', 1, 'DEAD', 5, 'java.io.IOException: HTTP 500 for work 22', now() - interval '1 hour'), "
        + "('FIND_NAMES', '{\"workId\":3}', 1, 'DEAD', 5, 'java.lang.IllegalStateException: no text', now()), "
        + "('MATCH_NAMES', '{\"workId\":4}', 1, 'DEAD', 5, 'java.io.IOException: HTTP 500 for work 4', now()), "
        + "('FIND_NAMES', '{\"workId\":5}', 1, 'QUEUED', 1, 'java.io.IOException: HTTP 500 for work 5', NULL)");
    var json = new tools.jackson.databind.ObjectMapper();

    HttpResponse<String> r = get(port, "?type=FIND_NAMES", "test-token");
    assertThat(r.statusCode()).isEqualTo(200);
    var page = json.readTree(r.body());
    assertThat(page.path("total").asLong()).isEqualTo(3);
    assertThat(page.path("items").valueStream().map(n -> n.at("/payload/workId").asInt()).toList())
        .containsExactly(3, 2, 1); // newest first
    assertThat(page.at("/items/0/lastError").asString()).isEqualTo("java.lang.IllegalStateException: no text");
    assertThat(page.at("/items/0/state").asString()).isEqualTo("DEAD");
    assertThat(page.at("/errors/0/error").asString()).isEqualTo("java.io.IOException: HTTP # for work #");
    assertThat(page.at("/errors/0/n").asLong()).isEqualTo(2);
    assertThat(page.path("errors")).hasSize(2);

    String key = java.net.URLEncoder.encode("java.io.IOException: HTTP # for work #",
        java.nio.charset.StandardCharsets.UTF_8);
    var one = json.readTree(get(port, "?error=" + key + "&limit=1", "test-token").body());
    assertThat(one.path("total").asLong()).isEqualTo(3); // all types
    assertThat(one.path("items")).hasSize(1);
    assertThat(json.readTree(get(port, "?state=QUEUED", "test-token").body()).path("total").asLong()).isEqualTo(1);

    assertThat(get(port, "?state=LOST", "test-token").statusCode()).isEqualTo(400);
    assertThat(get(port, "?limit=0", "test-token").statusCode()).isEqualTo(400);
    assertThat(get(port, "", "nope").statusCode()).isEqualTo(401);
    jdbc.update("DELETE FROM task");
  }

  private long insert(String type, int priority, String state, String key, String runAfter) {
    return jdbc.queryForObject("INSERT INTO task (type, payload, priority, state, attempts, dedup_key, last_error, "
        + "run_after, finished) VALUES (?, '{\"workId\":1}', ?, ?, 5, ?, 'HTTP 500', now() + ?::interval, "
        + "CASE WHEN ? IN ('DONE','DEAD') THEN now() END) RETURNING id", Long.class, type, priority, state, key,
        runAfter, state);
  }

  private static List<Long> ids(tools.jackson.databind.JsonNode page) {
    return page.path("items").valueStream().map(n -> n.path("id").asLong()).toList();
  }

  @Test
  void filtersByPriorityAndDue() throws Exception {
    jdbc.update("DELETE FROM task");
    long due = insert("FIND_NAMES", 3, "QUEUED", "a", "-1 hour");
    long waiting = insert("FIND_NAMES", 3, "QUEUED", "b", "1 hour");
    long live = insert("FIND_NAMES", 0, "QUEUED", "c", "-1 hour");
    long done = insert("FIND_NAMES", 3, "DONE", "d", "-1 hour");
    var json = new tools.jackson.databind.ObjectMapper();

    var page = json.readTree(get(port, "?state=QUEUED&type=FIND_NAMES&priority=BACKFILL&due=true", "test-token").body());
    assertThat(ids(page)).containsExactly(due);
    assertThat(page.path("total").asLong()).isEqualTo(1);
    assertThat(page.at("/errors/0/n").asLong()).isEqualTo(1);
    assertThat(ids(json.readTree(get(port, "?state=QUEUED&priority=BACKFILL", "test-token").body())))
        .containsExactly(waiting, due);
    assertThat(ids(json.readTree(get(port, "?state=QUEUED&due=true", "test-token").body()))).containsExactly(live, due);
    page = json.readTree(get(port, "?state=DONE", "test-token").body());
    assertThat(ids(page)).containsExactly(done);
    assertThat(page.path("errors")).isEmpty(); // the errors of earlier tries of finished tasks are not grouped
    assertThat(get(port, "?priority=SOON", "test-token").statusCode()).isEqualTo(400);
    jdbc.update("DELETE FROM task");
  }

  @Test
  void countsUpToTenThousand() throws Exception {
    jdbc.update("DELETE FROM task");
    jdbc.update("INSERT INTO task (type, priority, state, finished) SELECT 'PING', 0, 'DONE', now() FROM generate_series(1, 10000)");
    var json = new tools.jackson.databind.ObjectMapper();
    var page = json.readTree(get(port, "?state=DONE", "test-token").body());
    assertThat(page.path("total").asLong()).isEqualTo(10_000);
    assertThat(page.path("totalCapped").asBoolean()).isFalse();

    insert("PING", 0, "DONE", null, "0 hours");
    page = json.readTree(get(port, "?state=DONE", "test-token").body());
    assertThat(page.path("total").asLong()).isEqualTo(10_000);
    assertThat(page.path("totalCapped").asBoolean()).isTrue();
    jdbc.update("DELETE FROM task");
  }

  static HttpResponse<String> requeue(int port, long id, String token) throws Exception {
    return HttpClient.newHttpClient().send(HttpRequest.newBuilder(URI.create("http://localhost:" + port
        + "/api/admin/tasks/" + id + "/requeue")).header("X-Admin-Token", token)
        .POST(HttpRequest.BodyPublishers.noBody()).build(), HttpResponse.BodyHandlers.ofString());
  }

  @Test
  void requeuesADeadTask() throws Exception {
    jdbc.update("DELETE FROM task");
    long dead = insert("FIND_NAMES", 3, "DEAD", "find:1", "-1 day");
    assertThat(requeue(port, dead, "nope").statusCode()).isEqualTo(401);

    HttpResponse<String> r = requeue(port, dead, "test-token");
    assertThat(r.statusCode()).isEqualTo(200);
    var t = new tools.jackson.databind.ObjectMapper().readTree(r.body());
    assertThat(t.path("id").asLong()).isEqualTo(dead);
    assertThat(t.path("state").asString()).isEqualTo("QUEUED");
    assertThat(t.path("priority").asString()).isEqualTo("BACKFILL");
    assertThat(t.path("attempts").asInt()).isZero();
    assertThat(t.path("lastError").asString()).isEqualTo("HTTP 500");
    assertThat(t.path("finished").isNull()).isTrue();
    assertThat(jdbc.queryForObject("SELECT run_after BETWEEN now() - interval '1 minute' AND now() FROM task "
        + "WHERE id = ?", Boolean.class, dead)).isTrue();

    assertThat(requeue(port, dead, "test-token").statusCode()).isEqualTo(409); // QUEUED now
    long second = insert("FIND_NAMES", 3, "DEAD", "find:1", "-1 day");
    assertThat(requeue(port, second, "test-token").statusCode()).isEqualTo(409); // its key is queued
    assertThat(jdbc.queryForObject("SELECT state FROM task WHERE id = ?", String.class, second)).isEqualTo("DEAD");
    assertThat(requeue(port, Long.MAX_VALUE, "test-token").statusCode()).isEqualTo(404);
    jdbc.update("DELETE FROM task");
  }

  @Test
  void rejectsWrongToken() throws Exception {
    assertThat(post(port, "nope").statusCode()).isEqualTo(401);
    // without the header a write is a session write, which needs XSRF first (ADR-0006, amendment M6b)
    assertThat(post(port, null).statusCode()).isEqualTo(403);
  }

  @Nested
  @SpringBootTest(
      classes = WebApplication.class,
      webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
      properties = {"garrulus.admin.token=", "garrulus.admin.orcids="})
  class WithoutToken {
    @LocalServerPort int port;

    @Test
    void adminEndpointHiddenWithoutToken() throws Exception {
      assertThat(post(port, "anything").statusCode()).isEqualTo(404);
      assertThat(post(port, "").statusCode()).isEqualTo(404);
    }
  }
}

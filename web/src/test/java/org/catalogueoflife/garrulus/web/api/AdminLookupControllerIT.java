package org.catalogueoflife.garrulus.web.api;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import org.catalogueoflife.garrulus.web.AbstractPostgresIT;
import org.catalogueoflife.garrulus.web.WebApplication;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

@org.springframework.context.annotation.Import(AdminLookupControllerIT.Resolver.class)
class AdminLookupControllerIT extends AbstractPostgresIT {

  /** No DNS in the tests: the address's name resolves through the fake resolver. */
  @org.springframework.boot.test.context.TestConfiguration
  static class Resolver {
    @org.springframework.context.annotation.Bean
    org.catalogueoflife.garrulus.store.net.PublicHost.Resolver hostResolver() {
      return RouteConfigCheckTest.FAKE;
    }
  }

  static final ObjectMapper JSON = new ObjectMapper();
  static final String URL = "https://www.mapress.com/zt/";

  @LocalServerPort int port;
  @Autowired JdbcTemplate jdbc;

  @BeforeEach
  void clean() {
    jdbc.update("DELETE FROM task");
    jdbc.update("DELETE FROM site_lookup");
  }

  static HttpResponse<String> call(int port, String method, String path, @Nullable String body,
      @Nullable String token) throws Exception {
    HttpRequest.Builder b = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
        .header("Content-Type", "application/json")
        .method(method, body == null ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofString(body));
    if (token != null) b.header("X-Admin-Token", token);
    return HttpClient.newHttpClient().send(b.build(), HttpResponse.BodyHandlers.ofString());
  }

  HttpResponse<String> call(String method, String path, @Nullable String body) throws Exception {
    return call(port, method, path, body, "test-token");
  }

  long create(String url, boolean force) throws Exception {
    HttpResponse<String> r = call("POST", "/api/admin/lookups", "{\"url\":\"" + url + "\",\"force\":" + force + "}");
    assertThat(r.statusCode()).isEqualTo(202);
    return JSON.readTree(r.body()).path("id").asLong();
  }

  @Test
  void createQueuesLookupSiteTask() throws Exception {
    long id = create(URL, false);
    var row = jdbc.queryForMap("SELECT url, url_norm, requested_by, state FROM site_lookup WHERE id = ?", id);
    assertThat(row).containsEntry("url", URL).containsEntry("state", "QUEUED");
    assertThat(row.get("url_norm")).isEqualTo("https://www.mapress.com/zt");
    assertThat(row.get("requested_by")).isNull(); // the token has no account
    var task = jdbc.queryForMap("SELECT type, payload::text AS p, dedup_key, priority FROM task");
    assertThat(task).containsEntry("type", "LOOKUP_SITE").containsEntry("dedup_key", "lookup-site:" + id);
    assertThat(JSON.readTree((String) task.get("p")).path("lookupId").asLong()).isEqualTo(id);
    assertThat(((Number) task.get("priority")).intValue()).isEqualTo(org.catalogueoflife.garrulus.store.task.TaskPriority.LIVE.code());
  }

  @Test
  void privateAddressIs400() throws Exception {
    for (String url : new String[] {"http://intranet.example.org/", "http://127.0.0.1/", "http://10.1.2.3/x",
        "file:///etc/passwd", "ftp://www.mapress.com/", "not a url", "", "http://unknown.example.org/"}) {
      HttpResponse<String> r = call("POST", "/api/admin/lookups", "{\"url\":\"" + url + "\"}");
      assertThat(r.statusCode()).as(url).isEqualTo(400);
      assertThat(JSON.readTree(r.body()).path("error").asString()).as(url).startsWith("url ");
    }
    HttpResponse<String> priv = call("POST", "/api/admin/lookups", "{\"url\":\"http://10.1.2.3/x\"}");
    assertThat(JSON.readTree(priv.body()).path("error").asString()).isNotEqualTo("url ").hasSizeGreaterThan(8);
    assertThat(call("POST", "/api/admin/lookups", "{}").statusCode()).isEqualTo(400);
    assertThat(jdbc.queryForObject("SELECT count(*) FROM site_lookup", Long.class)).isZero();
    assertThat(jdbc.queryForObject("SELECT count(*) FROM task", Long.class)).isZero();
  }

  @Test
  void sameUrlWithinAnHourReusesLookup() throws Exception {
    long first = create(URL, false);
    // the same address normalised alike: another spelling, trailing slash, fragment
    assertThat(create("HTTPS://www.mapress.com/zt#top", false)).isEqualTo(first);
    assertThat(jdbc.queryForObject("SELECT count(*) FROM site_lookup", Long.class)).isEqualTo(1);
    assertThat(jdbc.queryForObject("SELECT count(*) FROM task", Long.class)).isEqualTo(1);

    long forced = create(URL, true);
    assertThat(forced).isNotEqualTo(first);
    assertThat(jdbc.queryForObject("SELECT count(*) FROM task WHERE dedup_key = ?", Long.class,
        "lookup-site:" + forced)).isEqualTo(1);

    // one older than an hour is looked up again
    jdbc.update("UPDATE site_lookup SET created = now() - interval '2 hours'");
    long again = create(URL, false);
    assertThat(again).isNotIn(first, forced);
  }

  @Test
  void getReturnsResultAsJson() throws Exception {
    long id = create(URL, false);
    JsonNode queued = JSON.readTree(call("GET", "/api/admin/lookups/" + id, null).body());
    assertThat(queued.path("state").asString()).isEqualTo("QUEUED");
    assertThat(queued.path("url").asString()).isEqualTo(URL);
    assertThat(queued.path("result").isNull()).isTrue();

    jdbc.update("UPDATE site_lookup SET state = 'DONE', finished = now(), "
        + "result = '{\"page\":{\"finalUrl\":\"https://www.mapress.com/zt/\",\"issns\":[],\"kind\":\"OJS\"},"
        + "\"matches\":[{\"sourceId\":7,\"title\":\"Zootaxa\"}]}'::jsonb WHERE id = ?", id);
    JsonNode done = JSON.readTree(call("GET", "/api/admin/lookups/" + id, null).body());
    assertThat(done.path("id").asLong()).isEqualTo(id);
    assertThat(done.path("state").asString()).isEqualTo("DONE");
    assertThat(done.path("finished").isString()).isTrue();
    assertThat(done.path("result").isObject()).isTrue();
    assertThat(done.path("result").path("matches").get(0).path("title").asString()).isEqualTo("Zootaxa");

    jdbc.update("UPDATE site_lookup SET state = 'FAILED', reason = 'robots.txt disallows this page', result = NULL "
        + "WHERE id = ?", id);
    JsonNode failed = JSON.readTree(call("GET", "/api/admin/lookups/" + id, null).body());
    assertThat(failed.path("reason").asString()).isEqualTo("robots.txt disallows this page");

    assertThat(call("GET", "/api/admin/lookups/999999", null).statusCode()).isEqualTo(404);
  }

  @Test
  void listNewestFirst() throws Exception {
    long a = create("https://www.mapress.com/a", false);
    long b = create("https://www.mapress.com/b", false);
    long c = create("https://www.mapress.com/c", false);
    jdbc.update("UPDATE site_lookup SET state = 'DONE', result = '{\"matches\":[{\"title\":\"Zootaxa\"}]}'::jsonb "
        + "WHERE id = ?", b);
    JsonNode list = JSON.readTree(call("GET", "/api/admin/lookups?limit=2", null).body());
    assertThat(list).hasSize(2);
    assertThat(list.get(0).path("id").asLong()).isEqualTo(c);
    assertThat(list.get(1).path("id").asLong()).isEqualTo(b);
    assertThat(list.get(1).path("bestMatch").asString()).isEqualTo("Zootaxa");
    assertThat(list.get(0).path("bestMatch").isNull()).isTrue();
    assertThat(list.get(0).has("result")).isFalse();
    assertThat(JSON.readTree(call("GET", "/api/admin/lookups", null).body())).hasSize(3);
    assertThat(a).isLessThan(b);
    assertThat(call("GET", "/api/admin/lookups?limit=0", null).statusCode()).isEqualTo(400);
    assertThat(call("GET", "/api/admin/lookups?limit=101", null).statusCode()).isEqualTo(400);
  }

  @Test
  void wrongOrMissingTokenIsRefused() throws Exception {
    assertThat(call(port, "GET", "/api/admin/lookups", null, "wrong").statusCode()).isEqualTo(401);
    assertThat(call(port, "GET", "/api/admin/lookups", null, null).statusCode()).isEqualTo(401);
    assertThat(call(port, "POST", "/api/admin/lookups", "{\"url\":\"" + URL + "\"}", "wrong").statusCode())
        .isEqualTo(401);
    assertThat(jdbc.queryForObject("SELECT count(*) FROM site_lookup", Long.class)).isZero();
  }

  @Nested
  @SpringBootTest(
      classes = WebApplication.class,
      webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
      properties = {"garrulus.admin.token=", "garrulus.admin.orcids="})
  class WithoutAdminAccess {
    @LocalServerPort int port;

    @Test
    void notAdminIs404() throws Exception {
      assertThat(call(port, "GET", "/api/admin/lookups", null, "anything").statusCode()).isEqualTo(404);
      assertThat(call(port, "GET", "/api/admin/lookups/1", null, null).statusCode()).isEqualTo(404);
      assertThat(call(port, "POST", "/api/admin/lookups", "{\"url\":\"" + URL + "\"}", "anything").statusCode())
          .isEqualTo(404);
    }
  }
}

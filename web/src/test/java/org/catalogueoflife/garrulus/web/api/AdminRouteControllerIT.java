package org.catalogueoflife.garrulus.web.api;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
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

@org.springframework.context.annotation.Import(AdminRouteControllerIT.Resolver.class)
class AdminRouteControllerIT extends AbstractPostgresIT {

  /** No DNS in the tests: the route URLs' names resolve through the fake resolver. */
  @org.springframework.boot.test.context.TestConfiguration
  static class Resolver {
    @org.springframework.context.annotation.Bean
    org.catalogueoflife.garrulus.store.net.PublicHost.Resolver hostResolver() {
      return RouteConfigCheckTest.FAKE;
    }
  }

  static final ObjectMapper JSON = new ObjectMapper();

  @LocalServerPort int port;
  @Autowired JdbcTemplate jdbc;

  long source;

  @BeforeEach
  void clean() {
    jdbc.update("DELETE FROM task");
    jdbc.update("DELETE FROM source_route");
    jdbc.update("DELETE FROM work"); // other ITs of this context leave works behind
    jdbc.update("DELETE FROM source");
    source = jdbc.queryForObject("INSERT INTO source (openalex_id, title, tier, origin, active) "
        + "VALUES ('S1', 'Zootaxa', 'FOLLOWED', 'MANUAL', true) RETURNING id", Long.class);
  }

  HttpResponse<String> call(String method, String path, @Nullable String body, @Nullable String token)
      throws Exception {
    HttpRequest.Builder b = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
        .header("Content-Type", "application/json")
        .method(method, body == null ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofString(body));
    if (token != null) b.header("X-Admin-Token", token);
    return HttpClient.newHttpClient().send(b.build(), HttpResponse.BodyHandlers.ofString());
  }

  private static final String OAI = "{\"layer\":\"OAI\",\"config\":{\"base\":\"https://www.mapress.com/zt/oai\","
      + "\"set\":null,\"prefix\":\"oai_dc\"}}";

  @Test
  void adminPostQueuesVerification() throws Exception {
    HttpResponse<String> r = call("POST", "/api/admin/sources/" + source + "/routes", OAI, "test-token");
    assertThat(r.statusCode()).isEqualTo(202);
    long id = JSON.readTree(r.body()).path("id").asLong();
    var route = jdbc.queryForMap("SELECT source_id, layer, config::text AS config, status, origin FROM source_route "
        + "WHERE id = ?", id);
    assertThat(route).containsEntry("source_id", source).containsEntry("layer", "OAI")
        .containsEntry("status", "PENDING").containsEntry("origin", "ADMIN");
    assertThat((String) route.get("config")).contains("mapress.com/zt/oai");
    var task = jdbc.queryForMap("SELECT type, payload::text AS p, dedup_key FROM task");
    assertThat(task).containsEntry("type", "VERIFY_ROUTE").containsEntry("dedup_key", "verify-route:" + id);
    assertThat(JSON.readTree((String) task.get("p")).path("routeId").asLong()).isEqualTo(id);

    // the same route again is a conflict, not a second row
    assertThat(call("POST", "/api/admin/sources/" + source + "/routes", OAI, "test-token").statusCode())
        .isEqualTo(409);
    assertThat(jdbc.queryForObject("SELECT count(*) FROM source_route", Long.class)).isEqualTo(1);

    JsonNode list = JSON.readTree(call("GET", "/api/admin/sources/" + source + "/routes", null, "test-token").body());
    assertThat(list).hasSize(1);
    assertThat(list.get(0).path("id").asLong()).isEqualTo(id);
    assertThat(list.get(0).path("status").asString()).isEqualTo("PENDING");
    assertThat(list.get(0).path("config").path("base").asString()).isEqualTo("https://www.mapress.com/zt/oai");
  }

  @Test
  void patchPausesAndResumes() throws Exception {
    long id = JSON.readTree(call("POST", "/api/admin/sources/" + source + "/routes", OAI, "test-token").body())
        .path("id").asLong();
    String path = "/api/admin/sources/" + source + "/routes/" + id;
    HttpResponse<String> r = call("PATCH", path, "{\"status\":\"PAUSED\"}", "test-token");
    assertThat(r.statusCode()).isEqualTo(200);
    assertThat(JSON.readTree(r.body()).path("status").asString()).isEqualTo("PAUSED");
    assertThat(call("PATCH", path, "{\"status\":\"ACTIVE\"}", "test-token").statusCode()).isEqualTo(200);
    assertThat(jdbc.queryForObject("SELECT status FROM source_route WHERE id = ?", String.class, id))
        .isEqualTo("ACTIVE");
    assertThat(call("PATCH", path, "{\"status\":\"BROKEN\"}", "test-token").statusCode()).isEqualTo(400);
    long other = jdbc.queryForObject("INSERT INTO source (openalex_id, title, tier, origin, active) "
        + "VALUES ('S2', 'Other', 'FOLLOWED', 'MANUAL', true) RETURNING id", Long.class);
    assertThat(call("PATCH", "/api/admin/sources/" + other + "/routes/" + id, "{\"status\":\"PAUSED\"}",
        "test-token").statusCode()).isEqualTo(404);
  }

  @Test
  void badRequestsAndAuth() throws Exception {
    String base = "/api/admin/sources/" + source + "/routes";
    assertThat(call("POST", base, "{\"layer\":\"BLR\",\"config\":{}}", "test-token").statusCode()).isEqualTo(400);
    assertThat(call("POST", base, "{\"layer\":\"OAI\",\"config\":\"x\"}", "test-token").statusCode()).isEqualTo(400);
    assertThat(call("POST", base, "{\"layer\":\"OAI\"}", "test-token").statusCode()).isEqualTo(400);
    // the indexer fetches what the config names: http(s) only, no loopback, link-local or private hosts
    assertThat(call("POST", base, "{\"layer\":\"OAI\",\"config\":{\"base\":\"http://169.254.169.254/oai\"}}",
        "test-token").statusCode()).isEqualTo(400);
    assertThat(call("POST", base, "{\"layer\":\"MAGTECH\",\"config\":{\"site\":\"file:///etc\",\"issn\":\"x\"}}",
        "test-token").statusCode()).isEqualTo(400);
    assertThat(call("POST", base, "{\"layer\":\"OAI\",\"config\":{\"base\":\"http://127.1/oai\"}}",
        "test-token").statusCode()).isEqualTo(400);
    assertThat(call("POST", base, "{\"layer\":\"OAI\",\"config\":{\"base\":\"http://10.1/oai\"}}",
        "test-token").statusCode()).isEqualTo(400);
    assertThat(call("POST", "/api/admin/sources/999999/routes", OAI, "test-token").statusCode()).isEqualTo(404);
    assertThat(call("GET", "/api/admin/sources/999999/routes", null, "test-token").statusCode()).isEqualTo(404);
    assertThat(call("GET", base, null, null).statusCode()).isEqualTo(401);
    assertThat(call("POST", base, OAI, "wrong").statusCode()).isEqualTo(401);
    assertThat(jdbc.queryForObject("SELECT count(*) FROM source_route", Long.class)).isZero();
    assertThat(jdbc.queryForObject("SELECT count(*) FROM task", Long.class)).isZero();
  }

  long route(long sourceId, String layer, String status, String config) {
    return jdbc.queryForObject("INSERT INTO source_route (source_id, layer, config, status, origin, last_error) VALUES "
        + "(?, ?, ?::jsonb, ?, 'SEED', CASE WHEN ? = 'BROKEN' THEN 'Identify failed' END) RETURNING id", Long.class,
        sourceId, layer, config, status, status);
  }

  @Test
  void allRoutesListedNewestFirstWithTheirJournal() throws Exception {
    long lbb = jdbc.queryForObject("INSERT INTO source (title, issns, tier, origin, active) "
        + "VALUES ('Linzer biologische Beiträge', '{0253-116X}', 'FOLLOWED', 'MANUAL', true) RETURNING id", Long.class);
    long zt = route(source, "OAI", "ACTIVE", "{\"base\":\"https://www.mapress.com/zt/oai\"}");
    long broken = route(source, "MAGTECH", "BROKEN", "{\"site\":\"https://j.example.org\",\"issn\":\"1234-5678\"}");
    long jku = route(lbb, "OAI", "PENDING", "{\"base\":\"https://epub.jku.at/oai\",\"set\":\"obvulilbb\"}");

    JsonNode page = JSON.readTree(call("GET", "/api/admin/routes", null, "test-token").body());
    assertThat(page.path("total").asInt()).isEqualTo(3);
    JsonNode first = page.path("items").get(0);
    assertThat(first.path("id").asLong()).isEqualTo(jku);
    assertThat(first.path("sourceId").asLong()).isEqualTo(lbb);
    assertThat(first.path("sourceTitle").asString()).isEqualTo("Linzer biologische Beiträge");
    assertThat(first.path("sourceTier").asString()).isEqualTo("FOLLOWED");
    assertThat(first.path("sourcePublicationStatus").asString()).isEqualTo("ACTIVE");
    assertThat(first.path("config").path("set").asString()).isEqualTo("obvulilbb");
    assertThat(first.path("status").asString()).isEqualTo("PENDING");

    record Case(String query, long... ids) {}
    for (Case c : new Case[] {
        new Case("?status=BROKEN", broken), new Case("?layer=OAI", jku, zt), new Case("?q=linzer", jku),
        new Case("?q=mapress", zt), new Case("?q=zootaxa", broken, zt), new Case("?limit=1&offset=1", broken)}) {
      JsonNode items = JSON.readTree(call("GET", "/api/admin/routes" + c.query(), null, "test-token").body())
          .path("items");
      assertThat(items.valueStream().map(i -> i.path("id").asLong()).toList()).as(c.query())
          .containsExactly(java.util.Arrays.stream(c.ids()).boxed().toArray(Long[]::new));
    }
    assertThat(JSON.readTree(call("GET", "/api/admin/routes?status=BROKEN", null, "test-token").body())
        .path("items").get(0).path("lastError").asString()).isEqualTo("Identify failed");
    assertThat(call("GET", "/api/admin/routes?status=GONE", null, "test-token").statusCode()).isEqualTo(400);
    assertThat(call("GET", "/api/admin/routes?layer=BLR", null, "test-token").statusCode()).isEqualTo(400);
    assertThat(call("GET", "/api/admin/routes?limit=501", null, "test-token").statusCode()).isEqualTo(400);
    assertThat(call("GET", "/api/admin/routes", null, null).statusCode()).isEqualTo(401);
  }

  @Test
  void verifyQueuesTheCheckAgainOnce() throws Exception {
    long broken = route(source, "OAI", "BROKEN", "{\"base\":\"https://www.mapress.com/zt/oai\"}");
    String path = "/api/admin/sources/" + source + "/routes/" + broken + "/verify";
    HttpResponse<String> r = call("POST", path, null, "test-token");
    assertThat(r.statusCode()).isEqualTo(202);
    var task = jdbc.queryForMap("SELECT type, payload::text AS p, dedup_key, priority FROM task");
    assertThat(task).containsEntry("type", "VERIFY_ROUTE").containsEntry("dedup_key", "verify-route:" + broken);
    assertThat(((Number) task.get("priority")).intValue()).isZero(); // LIVE
    assertThat(JSON.readTree((String) task.get("p")).path("routeId").asLong()).isEqualTo(broken);
    // a second click while the check is queued adds nothing
    assertThat(call("POST", path, null, "test-token").statusCode()).isEqualTo(202);
    assertThat(jdbc.queryForObject("SELECT count(*) FROM task", Long.class)).isEqualTo(1);
    // a check queued in the background (the ZOBODAT job, seeding) is raised to LIVE, not left behind the backlog
    jdbc.update("UPDATE task SET priority = 2");
    assertThat(call("POST", path, null, "test-token").statusCode()).isEqualTo(202);
    assertThat(jdbc.queryForObject("SELECT priority FROM task", Integer.class)).isZero();
    assertThat(jdbc.queryForObject("SELECT count(*) FROM task", Long.class)).isEqualTo(1);
    // the route must belong to the journal named
    long other = jdbc.queryForObject("INSERT INTO source (openalex_id, title, tier, origin, active) "
        + "VALUES ('S2', 'Other', 'FOLLOWED', 'MANUAL', true) RETURNING id", Long.class);
    assertThat(call("POST", "/api/admin/sources/" + other + "/routes/" + broken + "/verify", null, "test-token")
        .statusCode()).isEqualTo(404);
    assertThat(call("POST", path, null, "wrong").statusCode()).isEqualTo(401);
  }

  @Test
  void adminAddsFeedRoute() throws Exception {
    HttpResponse<String> r = call("POST", "/api/admin/sources/" + source + "/routes",
        "{\"layer\":\"FEED\",\"config\":{\"url\":\"https://www.mapress.com/zt/feed\"}}", "test-token");
    assertThat(r.statusCode()).isEqualTo(202);
    long id = JSON.readTree(r.body()).path("id").asLong();
    assertThat(jdbc.queryForObject("SELECT layer || '/' || status FROM source_route WHERE id = ?", String.class, id))
        .isEqualTo("FEED/PENDING");
    assertThat(jdbc.queryForObject("SELECT count(*) FROM task WHERE type = 'VERIFY_ROUTE'", Long.class)).isEqualTo(1);
    // the opt-out the indexer recorded is shown in the journal's list and in the list of all routes
    jdbc.update("UPDATE source_route SET opt_out = 'search=no' WHERE id = ?", id);
    JsonNode list = JSON.readTree(call("GET", "/api/admin/sources/" + source + "/routes", null, "test-token").body());
    assertThat(list.get(0).path("optOut").asString()).isEqualTo("search=no");
    JsonNode all = JSON.readTree(call("GET", "/api/admin/routes?layer=FEED", null, "test-token").body());
    assertThat(all.path("items").get(0).path("optOut").asString()).isEqualTo("search=no");
  }

  @Test
  void unknownScopeRefused() throws Exception {
    HttpResponse<String> r = call("POST", "/api/admin/sources/" + source + "/routes",
        "{\"layer\":\"FEED\",\"config\":{\"url\":\"https://www.mapress.com/zt/feed\",\"scope\":\"publisher\"}}",
        "test-token");
    assertThat(r.statusCode()).isEqualTo(400);
    assertThat(jdbc.queryForObject("SELECT count(*) FROM source_route", Long.class)).isZero();
  }

  private static final String PUB = "https://www.mapress.com/all/feed";
  private static final String PUB_BODY = "{\"layer\":\"FEED\",\"config\":{\"url\":\"" + PUB + "\",\"scope\":\"multi\"}}";

  @Test
  void addPublisherFeedQueuesVerify() throws Exception {
    HttpResponse<String> r = call("POST", "/api/admin/routes", PUB_BODY, "test-token");
    assertThat(r.statusCode()).isEqualTo(202);
    long id = JSON.readTree(r.body()).path("id").asLong();
    var route = jdbc.queryForMap("SELECT source_id, layer, config::text AS config, status, origin FROM source_route "
        + "WHERE id = ?", id);
    assertThat(route).containsEntry("source_id", null).containsEntry("layer", "FEED")
        .containsEntry("status", "PENDING").containsEntry("origin", "ADMIN");
    assertThat(JSON.readTree((String) route.get("config")).path("scope").asString()).isEqualTo("multi");
    var task = jdbc.queryForMap("SELECT type, payload::text AS p, dedup_key, priority FROM task");
    assertThat(task).containsEntry("type", "VERIFY_ROUTE").containsEntry("dedup_key", "verify-route:" + id);
    assertThat(((Number) task.get("priority")).intValue()).isZero(); // LIVE
    assertThat(JSON.readTree((String) task.get("p")).path("routeId").asLong()).isEqualTo(id);

    // the same URL again: 409 naming the route, no second row
    HttpResponse<String> again = call("POST", "/api/admin/routes", PUB_BODY, "test-token");
    assertThat(again.statusCode()).isEqualTo(409);
    JsonNode body = JSON.readTree(again.body());
    assertThat(body.path("routeId").asLong()).isEqualTo(id);
    assertThat(body.path("sourceId").isNull()).isTrue();
    assertThat(jdbc.queryForObject("SELECT count(*) FROM source_route", Long.class)).isEqualTo(1);

    // not another layer, not another scope, not a bad URL, not without the token
    assertThat(call("POST", "/api/admin/routes", "{\"layer\":\"OAI\",\"config\":{\"base\":\"" + PUB + "\",\"scope\":\"multi\"}}",
        "test-token").statusCode()).isEqualTo(400);
    assertThat(call("POST", "/api/admin/routes", "{\"layer\":\"FEED\",\"config\":{\"url\":\"https://www.mapress.com/x\"}}",
        "test-token").statusCode()).isEqualTo(400);
    assertThat(call("POST", "/api/admin/routes", "{\"layer\":\"FEED\",\"config\":{\"url\":\"https://www.mapress.com/x\",\"scope\":\"journal\"}}",
        "test-token").statusCode()).isEqualTo(400);
    assertThat(call("POST", "/api/admin/routes", "{\"layer\":\"FEED\",\"config\":{\"url\":\"http://localhost/x\",\"scope\":\"multi\"}}",
        "test-token").statusCode()).isEqualTo(400);
    assertThat(call("POST", "/api/admin/routes", "{\"layer\":\"FEED\"}", "test-token").statusCode()).isEqualTo(400);
    assertThat(call("POST", "/api/admin/routes", PUB_BODY, "wrong").statusCode()).isEqualTo(401);
    assertThat(jdbc.queryForObject("SELECT count(*) FROM source_route", Long.class)).isEqualTo(1);
  }

  @Test
  void paddedScopeAndUrlAreStoredStripped() throws Exception {
    HttpResponse<String> r = call("POST", "/api/admin/routes",
        "{\"layer\":\"FEED\",\"config\":{\"url\":\"  " + PUB + " \",\"scope\":\" multi \",\"pages\":false}}",
        "test-token");
    assertThat(r.statusCode()).isEqualTo(202);
    long id = JSON.readTree(r.body()).path("id").asLong();
    JsonNode config = JSON.readTree(jdbc.queryForObject("SELECT config::text FROM source_route WHERE id = ?",
        String.class, id));
    assertThat(config.path("url").asString()).isEqualTo(PUB);
    assertThat(config.path("scope").asString()).isEqualTo("multi");
    assertThat(config.path("pages").asBoolean(true)).isFalse(); // other keys as given
    // a padded duplicate is the same URL: 409 naming the route, no second row
    HttpResponse<String> again = call("POST", "/api/admin/routes",
        "{\"layer\":\"FEED\",\"config\":{\"url\":\" " + PUB + "  \",\"scope\":\"multi\"}}", "test-token");
    assertThat(again.statusCode()).isEqualTo(409);
    assertThat(JSON.readTree(again.body()).path("routeId").asLong()).isEqualTo(id);
    // and a padded URL a journal feed holds
    HttpResponse<String> held = call("POST", "/api/admin/sources/" + source + "/routes",
        "{\"layer\":\"FEED\",\"config\":{\"url\":\" " + PUB + " \"}}", "test-token");
    assertThat(held.statusCode()).isEqualTo(409);
    assertThat(jdbc.queryForObject("SELECT count(*) FROM source_route", Long.class)).isEqualTo(1);
  }

  @Test
  void paddedUrlOfAJournalFeedIsStoredStripped() throws Exception {
    HttpResponse<String> r = call("POST", "/api/admin/sources/" + source + "/routes",
        "{\"layer\":\"FEED\",\"config\":{\"url\":\"  https://www.mapress.com/zt/feed \",\"scope\":\" journal \"}}",
        "test-token");
    assertThat(r.statusCode()).isEqualTo(202);
    JsonNode config = JSON.readTree(jdbc.queryForObject("SELECT config::text FROM source_route", String.class));
    assertThat(config.path("url").asString()).isEqualTo("https://www.mapress.com/zt/feed");
    assertThat(config.path("scope").asString()).isEqualTo("journal");
    // a padded duplicate of a journal feed is 409
    assertThat(call("POST", "/api/admin/routes",
        "{\"layer\":\"FEED\",\"config\":{\"url\":\"https://www.mapress.com/zt/feed \",\"scope\":\"multi\"}}",
        "test-token").statusCode()).isEqualTo(409);
  }

  @Test
  void publisherFeedUrlOfAJournalRouteIs409() throws Exception {
    long journalFeed = route(source, "FEED", "ACTIVE", "{\"url\":\"" + PUB + "\"}");
    HttpResponse<String> r = call("POST", "/api/admin/routes", PUB_BODY, "test-token");
    assertThat(r.statusCode()).isEqualTo(409);
    JsonNode body = JSON.readTree(r.body());
    assertThat(body.path("routeId").asLong()).isEqualTo(journalFeed);
    assertThat(body.path("sourceId").asLong()).isEqualTo(source);
    assertThat(body.path("sourceTitle").asString()).isEqualTo("Zootaxa");
    assertThat(jdbc.queryForObject("SELECT count(*) FROM source_route", Long.class)).isEqualTo(1);
    assertThat(jdbc.queryForObject("SELECT count(*) FROM task", Long.class)).isZero();
  }

  @Test
  void journalRouteUrlOfAPublisherFeedIs409() throws Exception {
    long pub = JSON.readTree(call("POST", "/api/admin/routes", PUB_BODY, "test-token").body()).path("id").asLong();
    HttpResponse<String> r = call("POST", "/api/admin/sources/" + source + "/routes",
        "{\"layer\":\"FEED\",\"config\":{\"url\":\"" + PUB + "\"}}", "test-token");
    assertThat(r.statusCode()).isEqualTo(409);
    JsonNode body = JSON.readTree(r.body());
    assertThat(body.path("routeId").asLong()).isEqualTo(pub);
    assertThat(body.path("sourceId").isNull()).isTrue();
    assertThat(jdbc.queryForObject("SELECT count(*) FROM source_route", Long.class)).isEqualTo(1);
    assertThat(jdbc.queryForObject("SELECT count(*) FROM task", Long.class)).isEqualTo(1); // the publisher feed's check
  }

  @Test
  void multiScopeOnJournalRoutesIs400() throws Exception {
    HttpResponse<String> r = call("POST", "/api/admin/sources/" + source + "/routes", PUB_BODY, "test-token");
    assertThat(r.statusCode()).isEqualTo(400);
    assertThat(jdbc.queryForObject("SELECT count(*) FROM source_route", Long.class)).isZero();
    // a blank scope is the journal's own, as the indexer reads it
    assertThat(call("POST", "/api/admin/sources/" + source + "/routes",
        "{\"layer\":\"FEED\",\"config\":{\"url\":\"https://www.mapress.com/zt/feed\",\"scope\":\"\"}}",
        "test-token").statusCode()).isEqualTo(202);
  }

  @Test
  void publisherFeedListedWithoutJournal() throws Exception {
    long pub = JSON.readTree(call("POST", "/api/admin/routes", PUB_BODY, "test-token").body()).path("id").asLong();
    long zt = route(source, "OAI", "ACTIVE", "{\"base\":\"https://www.mapress.com/zt/oai\"}");
    JsonNode page = JSON.readTree(call("GET", "/api/admin/routes", null, "test-token").body());
    assertThat(page.path("total").asInt()).isEqualTo(2);
    assertThat(page.path("items").get(0).path("id").asLong()).isEqualTo(zt); // newest first
    JsonNode first = page.path("items").get(1);
    assertThat(first.path("id").asLong()).isEqualTo(pub);
    assertThat(first.path("sourceId").isNull()).isTrue();
    assertThat(first.path("sourceTitle").isNull()).isTrue();
    assertThat(first.path("sourceActive").isNull()).isTrue();
    assertThat(first.path("config").path("scope").asString()).isEqualTo("multi");
    JsonNode feeds = JSON.readTree(call("GET", "/api/admin/routes?layer=FEED&q=mapress.com/all", null, "test-token").body());
    assertThat(feeds.path("total").asInt()).isEqualTo(1);
  }

  @Test
  void patchAndVerifyPublisherFeed() throws Exception {
    long pub = JSON.readTree(call("POST", "/api/admin/routes", PUB_BODY, "test-token").body()).path("id").asLong();
    String path = "/api/admin/routes/" + pub;
    HttpResponse<String> r = call("PATCH", path, "{\"status\":\"ACTIVE\"}", "test-token");
    assertThat(r.statusCode()).isEqualTo(200);
    assertThat(JSON.readTree(r.body()).path("status").asString()).isEqualTo("ACTIVE");
    assertThat(call("PATCH", path, "{\"status\":\"PAUSED\"}", "test-token").statusCode()).isEqualTo(200);
    assertThat(jdbc.queryForObject("SELECT status FROM source_route WHERE id = ?", String.class, pub))
        .isEqualTo("PAUSED");
    assertThat(call("PATCH", path, "{\"status\":\"BROKEN\"}", "test-token").statusCode()).isEqualTo(400);
    assertThat(call("PATCH", "/api/admin/routes/999999", "{\"status\":\"PAUSED\"}", "test-token").statusCode())
        .isEqualTo(404);
    assertThat(call("PATCH", path, "{\"status\":\"PAUSED\"}", "wrong").statusCode()).isEqualTo(401);

    // the check once more: the first one is still queued, so nothing is doubled
    assertThat(call("POST", path + "/verify", null, "test-token").statusCode()).isEqualTo(202);
    assertThat(jdbc.queryForObject("SELECT count(*) FROM task WHERE dedup_key = ?", Long.class, "verify-route:" + pub))
        .isEqualTo(1);
    assertThat(call("POST", "/api/admin/routes/999999/verify", null, "test-token").statusCode()).isEqualTo(404);
    assertThat(call("POST", path + "/verify", null, "wrong").statusCode()).isEqualTo(401);

    // the per-journal endpoints know no source-less route
    assertThat(call("PATCH", "/api/admin/sources/" + source + "/routes/" + pub, "{\"status\":\"ACTIVE\"}",
        "test-token").statusCode()).isEqualTo(404);
    assertThat(call("POST", "/api/admin/sources/" + source + "/routes/" + pub + "/verify", null, "test-token")
        .statusCode()).isEqualTo(404);

    // the route-id endpoints serve a journal's route too
    long zt = route(source, "OAI", "ACTIVE", "{\"base\":\"https://www.mapress.com/zt/oai\"}");
    assertThat(call("PATCH", "/api/admin/routes/" + zt, "{\"status\":\"PAUSED\"}", "test-token").statusCode())
        .isEqualTo(200);
    assertThat(call("POST", "/api/admin/routes/" + zt + "/verify", null, "test-token").statusCode()).isEqualTo(202);
  }

  @Test
  void adminAddsZenodoRoute() throws Exception {
    HttpResponse<String> r = call("POST", "/api/admin/sources/" + source + "/routes",
        "{\"layer\":\"ZENODO\",\"config\":{\"community\":\"zoonova\"}}", "test-token");
    assertThat(r.statusCode()).isEqualTo(202);
    long id = JSON.readTree(r.body()).path("id").asLong();
    assertThat(jdbc.queryForObject("SELECT layer || '/' || status FROM source_route WHERE id = ?", String.class, id))
        .isEqualTo("ZENODO/PENDING");
    assertThat(jdbc.queryForObject("SELECT count(*) FROM task WHERE type = 'VERIFY_ROUTE'", Long.class)).isEqualTo(1);
    JsonNode all = JSON.readTree(call("GET", "/api/admin/routes?layer=ZENODO", null, "test-token").body());
    assertThat(all.path("total").asInt()).isEqualTo(1);
  }

  @Test
  void adminAddsDataciteAndJstageRoutesAndRefusesBadOnes() throws Exception {
    String path = "/api/admin/sources/" + source + "/routes";
    assertThat(call("POST", path, "{\"layer\":\"DATACITE\",\"config\":{\"prefix\":\"10.48716\"}}", "test-token")
        .statusCode()).isEqualTo(202);
    assertThat(call("POST", path, "{\"layer\":\"JSTAGE\",\"config\":{\"cdjournal\":\"venus\"}}", "test-token")
        .statusCode()).isEqualTo(202);
    assertThat(call("POST", path, "{\"layer\":\"DATACITE\",\"config\":{\"prefix\":\"10.1\"}}", "test-token")
        .statusCode()).isEqualTo(400);
    assertThat(call("POST", path, "{\"layer\":\"JSTAGE\",\"config\":{}}", "test-token").statusCode()).isEqualTo(400);
    assertThat(jdbc.queryForObject("SELECT count(*) FROM source_route", Long.class)).isEqualTo(2);
  }

  @Test
  void adminAddsAnHtmlRouteAndRefusesBadOnes() throws Exception {
    String path = "/api/admin/sources/" + source + "/routes";
    assertThat(call("POST", path, "{\"layer\":\"HTML\",\"config\":{\"adapter\":\"zootaxa-web\"}}", "test-token")
        .statusCode()).isEqualTo(202);
    assertThat(call("POST", path, "{\"layer\":\"HTML\",\"config\":{}}", "test-token").statusCode()).isEqualTo(400);
    assertThat(call("POST", path, "{\"layer\":\"HTML\",\"config\":{\"adapter\":\"Bad Id\"}}", "test-token")
        .statusCode()).isEqualTo(400);
    assertThat(jdbc.queryForObject("SELECT count(*) FROM source_route WHERE layer = 'HTML'", Long.class)).isEqualTo(1);
  }

  // --- DELETE ---

  private long insertRoute(@Nullable Long sourceId, String layer, String config, String status) {
    return jdbc.queryForObject("INSERT INTO source_route (source_id, layer, config, status, origin) "
        + "VALUES (?, ?, ?::jsonb, ?, 'ADMIN') RETURNING id", Long.class, sourceId, layer, config, status);
  }

  private long routes() {
    return jdbc.queryForObject("SELECT count(*) FROM source_route", Long.class);
  }

  private long tasks() {
    return jdbc.queryForObject("SELECT count(*) FROM task", Long.class);
  }

  @Test
  void deleteRemovesTheRoute() throws Exception {
    long id = insertRoute(source, "OAI", "{\"base\":\"https://a.example.org/oai\"}", "ACTIVE");
    assertThat(call("DELETE", "/api/admin/sources/" + source + "/routes/" + id, null, "test-token").statusCode())
        .isEqualTo(204);
    assertThat(routes()).isZero();
    assertThat(tasks()).isZero();
  }

  @Test
  void deleteNeedsTheToken() throws Exception {
    long id = insertRoute(source, "OAI", "{\"base\":\"https://a.example.org/oai\"}", "ACTIVE");
    assertThat(call("DELETE", "/api/admin/sources/" + source + "/routes/" + id, null, "wrong").statusCode()).isEqualTo(401);
    assertThat(call("DELETE", "/api/admin/routes/" + id, null, "wrong").statusCode()).isEqualTo(401);
    // no header is a session write: XSRF refuses it before the handler
    assertThat(call("DELETE", "/api/admin/routes/" + id, null, null).statusCode()).isEqualTo(403);
    assertThat(routes()).isEqualTo(1);
  }

  @Test
  void deleteOfAnotherJournalsRouteIs404() throws Exception {
    long other = jdbc.queryForObject("INSERT INTO source (openalex_id, title, tier, origin, active) "
        + "VALUES ('S2', 'Phytotaxa', 'FOLLOWED', 'MANUAL', true) RETURNING id", Long.class);
    long id = insertRoute(other, "OAI", "{\"base\":\"https://b.example.org/oai\"}", "ACTIVE");
    assertThat(call("DELETE", "/api/admin/sources/" + source + "/routes/" + id, null, "test-token").statusCode())
        .isEqualTo(404);
    assertThat(routes()).isEqualTo(1);
    assertThat(call("DELETE", "/api/admin/sources/" + source + "/routes/" + (id + 1000), null, "test-token")
        .statusCode()).isEqualTo(404);
    assertThat(call("DELETE", "/api/admin/routes/" + (id + 1000), null, "test-token").statusCode()).isEqualTo(404);
  }

  @Test
  void deletePublisherFeedById() throws Exception {
    long id = insertRoute(null, "FEED", "{\"url\":\"https://p.example.org/feed\",\"scope\":\"multi\"}", "ACTIVE");
    assertThat(call("DELETE", "/api/admin/routes/" + id, null, "test-token").statusCode()).isEqualTo(204);
    assertThat(routes()).isZero();
    assertThat(tasks()).isZero();
  }

  @Test
  void deleteLastUsableRouteRequeuesOnboarding() throws Exception {
    jdbc.update("UPDATE source SET openalex_id = NULL, onboarded_at = NULL WHERE id = ?", source);
    long feed = insertRoute(source, "FEED", "{\"url\":\"https://a.example.org/feed\"}", "PENDING");
    insertRoute(source, "OAI", "{\"base\":\"https://a.example.org/oai\"}", "BROKEN");
    assertThat(call("DELETE", "/api/admin/routes/" + feed, null, "test-token").statusCode()).isEqualTo(204);
    var task = jdbc.queryForMap("SELECT type, payload::text AS p, dedup_key FROM task");
    assertThat(task).containsEntry("type", "ONBOARD_SOURCE").containsEntry("dedup_key", "onboard:" + source);
    assertThat(JSON.readTree((String) task.get("p")).path("sourceId").asLong()).isEqualTo(source);
  }

  @Test
  void deleteOfBrokenRouteRequeuesOnboardingWhenNoneIsUsable() throws Exception {
    jdbc.update("UPDATE source SET openalex_id = NULL, onboarded_at = NULL WHERE id = ?", source);
    long broken = insertRoute(source, "FEED", "{\"url\":\"https://a.example.org/feed\"}", "BROKEN");
    insertRoute(source, "OAI", "{\"base\":\"https://a.example.org/oai\"}", "BROKEN");
    assertThat(call("DELETE", "/api/admin/sources/" + source + "/routes/" + broken, null, "test-token").statusCode())
        .isEqualTo(204);
    assertThat(jdbc.queryForObject("SELECT type FROM task", String.class)).isEqualTo("ONBOARD_SOURCE");
  }

  @Test
  void deleteKeepsOnboardingAloneWhenAnotherRouteIsUsable() throws Exception {
    jdbc.update("UPDATE source SET openalex_id = NULL, onboarded_at = NULL WHERE id = ?", source);
    long feed = insertRoute(source, "FEED", "{\"url\":\"https://a.example.org/feed\"}", "PENDING");
    insertRoute(source, "OAI", "{\"base\":\"https://a.example.org/oai\"}", "ACTIVE");
    assertThat(call("DELETE", "/api/admin/routes/" + feed, null, "test-token").statusCode()).isEqualTo(204);
    assertThat(tasks()).isZero();
  }

  @Test
  void deleteOfOnboardedOrOpenAlexJournalQueuesNothing() throws Exception {
    long id = insertRoute(source, "OAI", "{\"base\":\"https://a.example.org/oai\"}", "ACTIVE");
    assertThat(call("DELETE", "/api/admin/routes/" + id, null, "test-token").statusCode()).isEqualTo(204);
    long onboarded = jdbc.queryForObject("INSERT INTO source (title, tier, origin, active, onboarded_at) "
        + "VALUES ('Onboarded', 'FOLLOWED', 'MANUAL', true, now()) RETURNING id", Long.class);
    long other = insertRoute(onboarded, "OAI", "{\"base\":\"https://c.example.org/oai\"}", "ACTIVE");
    assertThat(call("DELETE", "/api/admin/routes/" + other, null, "test-token").statusCode()).isEqualTo(204);
    assertThat(tasks()).isZero();
  }
}

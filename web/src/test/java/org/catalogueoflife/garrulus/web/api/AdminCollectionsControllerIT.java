package org.catalogueoflife.garrulus.web.api;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.http.HttpResponse;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import org.catalogueoflife.garrulus.web.AbstractPostgresIT;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

class AdminCollectionsControllerIT extends AbstractPostgresIT {

  static final ObjectMapper JSON = new ObjectMapper();

  @LocalServerPort int port;
  @Autowired JdbcTemplate jdbc;

  @BeforeEach
  void clean() {
    jdbc.update("DELETE FROM task");
    jdbc.update("DELETE FROM collection");
    jdbc.update("DELETE FROM work"); // other ITs leave works that refer to a source (shared database, any class order)
    jdbc.update("DELETE FROM source");
  }

  HttpResponse<String> call(String method, String path, @Nullable String body) throws Exception {
    return AdminLookupControllerIT.call(port, method, path, body, "test-token");
  }

  long source(String openalexId, String title) {
    return jdbc.queryForObject("INSERT INTO source (openalex_id, title, tier, origin, active, works_per_year) "
        + "VALUES (?, ?, 'FOLLOWED', 'MANUAL', true, 10) RETURNING id", Long.class, openalexId, title);
  }

  long domainCollection(String slug, String domain) {
    return jdbc.queryForObject("INSERT INTO collection (slug, kind, domain, title) VALUES (?, 'DOMAIN', ?, ?) RETURNING id",
        Long.class, slug, domain, domain);
  }

  long id(String slug) {
    return jdbc.queryForObject("SELECT id FROM collection WHERE slug = ?", Long.class, slug);
  }

  void create(String slug) throws Exception {
    assertThat(call("POST", "/api/admin/collections", "{\"slug\":\"" + slug + "\",\"title\":\"T " + slug + "\"}")
        .statusCode()).isEqualTo(201);
  }

  List<Long> members(String slug) {
    return jdbc.queryForList("SELECT source_id FROM collection_source WHERE collection_id = ? ORDER BY source_id",
        Long.class, id(slug));
  }

  List<Long> exclusions(String slug) {
    return jdbc.queryForList("SELECT source_id FROM collection_exclusion WHERE collection_id = ? ORDER BY source_id",
        Long.class, id(slug));
  }

  long rebuildTasks() {
    return jdbc.queryForObject("SELECT count(*) FROM task WHERE type = 'REBUILD_COLLECTIONS'", Long.class);
  }

  @Test
  void createCuratedAndList() throws Exception {
    HttpResponse<String> r = call("POST", "/api/admin/collections", "{\"slug\":\"zoo-mags\",\"title\":\"  Zoo   magazines \","
        + "\"description\":\"Journals about animals\",\"homepage\":\"https://example.org/zoo\"}");
    assertThat(r.statusCode()).isEqualTo(201);
    JsonNode c = JSON.readTree(r.body());
    assertThat(c.path("slug").asString()).isEqualTo("zoo-mags");
    assertThat(c.path("kind").asString()).isEqualTo("CURATED");
    assertThat(c.path("title").asString()).isEqualTo("Zoo magazines");
    long s = source("S1", "Zootaxa");
    assertThat(call("POST", "/api/admin/collections/zoo-mags/members/" + s, null).statusCode()).isEqualTo(204);

    JsonNode list = JSON.readTree(call("GET", "/api/admin/collections", null).body());
    assertThat(list).hasSize(1);
    assertThat(list.get(0).path("slug").asString()).isEqualTo("zoo-mags");
    assertThat(list.get(0).path("journals").asInt()).isEqualTo(1);

    JsonNode detail = JSON.readTree(call("GET", "/api/admin/collections/zoo-mags", null).body());
    assertThat(detail.path("description").asString()).isEqualTo("Journals about animals");
    assertThat(detail.path("homepage").asString()).isEqualTo("https://example.org/zoo");
    assertThat(detail.path("journalIds").get(0).asLong()).isEqualTo(s);
    assertThat(detail.path("rules")).isEmpty();
    assertThat(call("GET", "/api/admin/collections/nope", null).statusCode()).isEqualTo(404);
    domainCollection("springer-com", "springer.com");
    assertThat(JSON.readTree(call("GET", "/api/admin/collections?kind=DOMAIN", null).body())).hasSize(1);
    assertThat(call("GET", "/api/admin/collections?kind=X", null).statusCode()).isEqualTo(400);
  }

  @Test
  void slugInvalid400() throws Exception {
    for (String bad : List.of("Upper", "a--b", "-a", "a-", "has space", "x".repeat(41), "")) {
      assertThat(call("POST", "/api/admin/collections", "{\"slug\":\"" + bad + "\",\"title\":\"T\"}").statusCode())
          .as(bad).isEqualTo(400);
    }
    assertThat(call("POST", "/api/admin/collections", "{\"title\":\"T\"}").statusCode()).isEqualTo(400);
    assertThat(call("POST", "/api/admin/collections", "{\"slug\":\"ok\"}").statusCode()).isEqualTo(400);
    assertThat(call("POST", "/api/admin/collections", "{\"slug\":\"ok\",\"title\":\"T\",\"homepage\":\"ftp://x\"}")
        .statusCode()).isEqualTo(400);
    assertThat(call("POST", "/api/admin/collections", "{\"slug\":\"" + "x".repeat(40) + "\",\"title\":\"T\"}")
        .statusCode()).isEqualTo(201);
    assertThat(jdbc.queryForObject("SELECT count(*) FROM collection", Long.class)).isEqualTo(1);
  }

  @Test
  void slugTaken409() throws Exception {
    create("taken");
    assertThat(call("POST", "/api/admin/collections", "{\"slug\":\"taken\",\"title\":\"Again\"}").statusCode())
        .isEqualTo(409);
    domainCollection("springer-com", "springer.com");
    assertThat(call("POST", "/api/admin/collections", "{\"slug\":\"springer-com\",\"title\":\"Springer\"}")
        .statusCode()).isEqualTo(409);
    assertThat(jdbc.queryForObject("SELECT count(*) FROM collection", Long.class)).isEqualTo(2);
  }

  @Test
  void domainMembersReadOnly409() throws Exception {
    long c = domainCollection("springer-com", "springer.com");
    long s = source("S1", "Journal");
    jdbc.update("INSERT INTO collection_source (collection_id, source_id, origin) VALUES (?, ?, 'DOMAIN')", c, s);
    assertThat(call("POST", "/api/admin/collections/springer-com/members/" + s, null).statusCode()).isEqualTo(409);
    assertThat(call("DELETE", "/api/admin/collections/springer-com/members/" + s, null).statusCode()).isEqualTo(409);
    assertThat(call("PUT", "/api/admin/collections/springer-com/rules", "[\"springer.com\"]").statusCode())
        .isEqualTo(409);
    assertThat(members("springer-com")).containsExactly(s);
    assertThat(rebuildTasks()).isZero();
  }

  @Test
  void removeRuleMemberExcludes() throws Exception {
    create("pubs");
    long admin = source("S1", "By hand"), rule = source("S2", "By rule"), zob = source("S3", "By zobodat");
    long c = id("pubs");
    jdbc.update("INSERT INTO collection_source (collection_id, source_id, origin) VALUES (?, ?, 'ADMIN'), (?, ?, 'RULE'),"
        + " (?, ?, 'ZOBODAT')", c, admin, c, rule, c, zob);

    assertThat(call("DELETE", "/api/admin/collections/pubs/members/" + admin, null).statusCode()).isEqualTo(204);
    assertThat(exclusions("pubs")).isEmpty();
    assertThat(call("DELETE", "/api/admin/collections/pubs/members/" + rule, null).statusCode()).isEqualTo(204);
    assertThat(call("DELETE", "/api/admin/collections/pubs/members/" + zob, null).statusCode()).isEqualTo(204);
    assertThat(members("pubs")).isEmpty();
    assertThat(exclusions("pubs")).containsExactlyInAnyOrder(rule, zob);
    // not a member: 404
    assertThat(call("DELETE", "/api/admin/collections/pubs/members/" + admin, null).statusCode()).isEqualTo(404);
    // adding by hand lifts the exclusion again
    assertThat(call("POST", "/api/admin/collections/pubs/members/" + rule, null).statusCode()).isEqualTo(204);
    assertThat(members("pubs")).containsExactly(rule);
    assertThat(exclusions("pubs")).containsExactly(zob);
    assertThat(jdbc.queryForObject("SELECT origin FROM collection_source WHERE source_id = ?", String.class, rule))
        .isEqualTo("ADMIN");
    assertThat(call("POST", "/api/admin/collections/pubs/members/999999", null).statusCode()).isEqualTo(404);
    assertThat(call("POST", "/api/admin/collections/nope/members/" + rule, null).statusCode()).isEqualTo(404);
  }

  @Test
  void rulesSaveEnqueuesRebuild() throws Exception {
    create("pubs");
    HttpResponse<String> r = call("PUT", "/api/admin/collections/pubs/rules",
        "[\" WWW.Springer.com \", \"springer.com\", \"link.nature.com\"]");
    assertThat(r.statusCode()).isEqualTo(200);
    assertThat(JSON.readTree(r.body()).path("rules")).extracting(JsonNode::asString)
        .containsExactly("link.nature.com", "springer.com");
    assertThat(jdbc.queryForList("SELECT domain FROM collection_rule WHERE collection_id = ? ORDER BY domain",
        String.class, id("pubs"))).containsExactly("link.nature.com", "springer.com");
    var task = jdbc.queryForMap("SELECT payload::text AS p, priority, dedup_key FROM task WHERE type = 'REBUILD_COLLECTIONS'");
    assertThat(task.get("p").toString().replace(" ", "")).isEqualTo("{}");
    assertThat(((Number) task.get("priority")).intValue())
        .isEqualTo(org.catalogueoflife.garrulus.store.task.TaskPriority.BACKGROUND.code());
    assertThat(task.get("dedup_key")).isEqualTo("collections:rebuild:" + LocalDate.now(ZoneOffset.UTC));
    // a second save while the task waits does not queue another
    assertThat(call("PUT", "/api/admin/collections/pubs/rules", "[\"springer.com\"]").statusCode()).isEqualTo(200);
    assertThat(rebuildTasks()).isEqualTo(1);
    assertThat(jdbc.queryForList("SELECT domain FROM collection_rule", String.class)).containsExactly("springer.com");

    for (String bad : List.of("[\"not a host\"]", "[\"http://springer.com\"]", "[\"\"]", "[\"a..b\"]", "[\"-x.com\"]",
        "[\"springer\"]", "[\"a/b.com\"]", "[42]")) {
      assertThat(call("PUT", "/api/admin/collections/pubs/rules", bad).statusCode()).as(bad).isEqualTo(400);
    }
    assertThat(call("PUT", "/api/admin/collections/pubs/rules", "{}").statusCode()).isEqualTo(400);
    assertThat(jdbc.queryForList("SELECT domain FROM collection_rule", String.class)).containsExactly("springer.com");
    // clearing the rules is allowed
    assertThat(call("PUT", "/api/admin/collections/pubs/rules", "[]").statusCode()).isEqualTo(200);
    assertThat(jdbc.queryForObject("SELECT count(*) FROM collection_rule", Long.class)).isZero();
    assertThat(call("PUT", "/api/admin/collections/nope/rules", "[]").statusCode()).isEqualTo(404);
  }

  @Test
  void rebuildEndpointEnqueues() throws Exception {
    HttpResponse<String> r = call("POST", "/api/admin/collections/rebuild", null);
    assertThat(r.statusCode()).isEqualTo(202);
    assertThat(JSON.readTree(r.body()).path("id").asLong()).isPositive();
    assertThat(call("POST", "/api/admin/collections/rebuild", null).statusCode()).isEqualTo(202);
    assertThat(rebuildTasks()).isEqualTo(1);
    assertThat(jdbc.queryForObject("SELECT dedup_key FROM task WHERE type = 'REBUILD_COLLECTIONS'", String.class))
        .isEqualTo("collections:rebuild:" + LocalDate.now(ZoneOffset.UTC));
  }

  @Test
  void saveWhileRebuildRunsQueuesAnotherAfterIt() throws Exception {
    create("pubs");
    String today = "collections:rebuild:" + LocalDate.now(ZoneOffset.UTC);
    // a rebuild is running: it has read the old rules already, so the save needs a rebuild of its own
    assertThat(call("POST", "/api/admin/collections/rebuild", null).statusCode()).isEqualTo(202);
    jdbc.update("UPDATE task SET state = 'RUNNING' WHERE type = 'REBUILD_COLLECTIONS'");
    assertThat(call("PUT", "/api/admin/collections/pubs/rules", "[\"springer.com\"]").statusCode()).isEqualTo(200);
    assertThat(jdbc.queryForObject("SELECT count(*) FROM task WHERE type = 'REBUILD_COLLECTIONS' AND state = 'QUEUED'",
        Long.class)).isEqualTo(1);
    assertThat(rebuildTasks()).isEqualTo(2);
    // further saves and rebuild requests while that one waits collapse into it
    assertThat(call("PUT", "/api/admin/collections/pubs/rules", "[\"nature.com\"]").statusCode()).isEqualTo(200);
    assertThat(call("POST", "/api/admin/collections/rebuild", null).statusCode()).isEqualTo(202);
    assertThat(rebuildTasks()).isEqualTo(2);
    // the explicit rebuild behaves the same while a rebuild runs
    jdbc.update("DELETE FROM task");
    assertThat(call("POST", "/api/admin/collections/rebuild", null).statusCode()).isEqualTo(202);
    jdbc.update("UPDATE task SET state = 'RUNNING'");
    assertThat(call("POST", "/api/admin/collections/rebuild", null).statusCode()).isEqualTo(202);
    assertThat(jdbc.queryForObject("SELECT count(*) FROM task WHERE type = 'REBUILD_COLLECTIONS' AND state = 'QUEUED'",
        Long.class)).isEqualTo(1);
    assertThat(jdbc.queryForObject("SELECT dedup_key FROM task WHERE state = 'RUNNING'", String.class)).isEqualTo(today);
  }

  @Test
  void patchAndDelete() throws Exception {
    create("pubs");
    HttpResponse<String> r = call("PATCH", "/api/admin/collections/pubs",
        "{\"title\":\"Publishers\",\"description\":\"d\",\"homepage\":\"https://example.org\"}");
    assertThat(r.statusCode()).isEqualTo(200);
    assertThat(JSON.readTree(r.body()).path("title").asString()).isEqualTo("Publishers");
    assertThat(jdbc.queryForObject("SELECT title_set_by_admin FROM collection WHERE slug = 'pubs'", Boolean.class))
        .isFalse();
    // null empties description and homepage
    r = call("PATCH", "/api/admin/collections/pubs", "{\"description\":null,\"homepage\":null}");
    assertThat(r.statusCode()).isEqualTo(200);
    assertThat(JSON.readTree(r.body()).path("description").isNull()).isTrue();
    assertThat(call("PATCH", "/api/admin/collections/pubs", "{}").statusCode()).isEqualTo(400);
    assertThat(call("PATCH", "/api/admin/collections/pubs", "{\"title\":\" \"}").statusCode()).isEqualTo(400);
    assertThat(call("PATCH", "/api/admin/collections/pubs", "{\"slug\":\"other\"}").statusCode()).isEqualTo(400);
    assertThat(call("PATCH", "/api/admin/collections/nope", "{\"title\":\"x\"}").statusCode()).isEqualTo(404);

    // a domain collection: title and description, which the rebuild then keeps; no homepage
    domainCollection("springer-com", "springer.com");
    assertThat(call("PATCH", "/api/admin/collections/springer-com", "{\"homepage\":\"https://example.org\"}").statusCode())
        .isEqualTo(400);
    r = call("PATCH", "/api/admin/collections/springer-com", "{\"title\":\"Springer\",\"description\":\"Springer journals\"}");
    assertThat(r.statusCode()).isEqualTo(200);
    assertThat(JSON.readTree(r.body()).path("titleSetByAdmin").asBoolean()).isTrue();
    assertThat(jdbc.queryForObject("SELECT title_set_by_admin FROM collection WHERE slug = 'springer-com'", Boolean.class))
        .isTrue();

    assertThat(call("DELETE", "/api/admin/collections/pubs", null).statusCode()).isEqualTo(204);
    assertThat(call("DELETE", "/api/admin/collections/pubs", null).statusCode()).isEqualTo(404);
    assertThat(jdbc.queryForObject("SELECT count(*) FROM collection", Long.class)).isEqualTo(1);
  }

  /** A DOMAIN collection and the ZOBODAT job's collection would only be made again: their DELETE is a 409. */
  @Test
  void domainAndZobodatCollectionsAreNotDeleted() throws Exception {
    domainCollection("springer-com", "springer.com");
    HttpResponse<String> r = call("DELETE", "/api/admin/collections/springer-com", null);
    assertThat(r.statusCode()).isEqualTo(409);
    create("zobodat");
    long s = source("S1", "A series");
    jdbc.update("INSERT INTO collection_source (collection_id, source_id, origin) VALUES (?, ?, 'ZOBODAT')", id("zobodat"), s);
    r = call("DELETE", "/api/admin/collections/zobodat", null);
    assertThat(r.statusCode()).isEqualTo(409);
    assertThat(members("zobodat")).containsExactly(s);
    assertThat(jdbc.queryForObject("SELECT count(*) FROM collection", Long.class)).isEqualTo(2);
  }

  /** Adding by hand a journal the rule or the ZOBODAT job put there makes it the admin's member. */
  @Test
  void addingARuleOrZobodatMemberMakesItAdmin() throws Exception {
    create("pubs");
    long rule = source("S1", "By rule"), zob = source("S2", "By zobodat"), admin = source("S3", "By hand");
    long c = id("pubs");
    jdbc.update("INSERT INTO collection_source (collection_id, source_id, origin) VALUES (?, ?, 'RULE'), (?, ?, 'ZOBODAT'),"
        + " (?, ?, 'ADMIN')", c, rule, c, zob, c, admin);
    for (long s : List.of(rule, zob, admin)) {
      assertThat(call("POST", "/api/admin/collections/pubs/members/" + s, null).statusCode()).isEqualTo(204);
    }
    assertThat(jdbc.queryForList("SELECT DISTINCT origin FROM collection_source WHERE collection_id = ?", String.class, c))
        .containsExactly("ADMIN");
    assertThat(members("pubs")).containsExactly(rule, zob, admin);
    // removing it now is the removal of an admin's member: no exclusion
    assertThat(call("DELETE", "/api/admin/collections/pubs/members/" + zob, null).statusCode()).isEqualTo(204);
    assertThat(exclusions("pubs")).isEmpty();
  }

  @Test
  void bulkAddByFilter() throws Exception {
    create("pubs");
    long a = source("S1", "Bulkfind Alpha"), b = source("S2", "Bulkfind Beta"), c = source("S3", "Other");
    String body = "{\"collection\":\"pubs\",\"action\":\"ADD\",\"filter\":{\"q\":\"Bulkfind\"},\"expected\":2}";
    // the total the admin saw must hold
    HttpResponse<String> r = call("POST", "/api/admin/sources/bulk-collection",
        body.replace("\"expected\":2", "\"expected\":5"));
    assertThat(r.statusCode()).isEqualTo(409);
    assertThat(JSON.readTree(r.body()).path("total").asLong()).isEqualTo(2);
    assertThat(members("pubs")).isEmpty();

    r = call("POST", "/api/admin/sources/bulk-collection", body);
    assertThat(r.statusCode()).isEqualTo(200);
    assertThat(JSON.readTree(r.body()).path("changed").asInt()).isEqualTo(2);
    assertThat(members("pubs")).containsExactlyInAnyOrder(a, b);
    // again: nothing to change
    r = call("POST", "/api/admin/sources/bulk-collection", body);
    assertThat(JSON.readTree(r.body()).path("changed").asInt()).isZero();
    assertThat(JSON.readTree(r.body()).path("unchanged").asInt()).isEqualTo(2);

    // by ids, and removing; a rule member removed goes into the exclusions
    jdbc.update("UPDATE collection_source SET origin = 'RULE' WHERE source_id = ?", b);
    r = call("POST", "/api/admin/sources/bulk-collection",
        "{\"collection\":\"pubs\",\"action\":\"REMOVE\",\"ids\":[" + a + "," + b + "," + c + "]}");
    assertThat(r.statusCode()).isEqualTo(200);
    assertThat(JSON.readTree(r.body()).path("changed").asInt()).isEqualTo(2);
    assertThat(JSON.readTree(r.body()).path("unchanged").asInt()).isEqualTo(1);
    assertThat(members("pubs")).isEmpty();
    assertThat(exclusions("pubs")).containsExactly(b);

    // an unknown id is reported and the others go on
    r = call("POST", "/api/admin/sources/bulk-collection",
        "{\"collection\":\"pubs\",\"action\":\"ADD\",\"ids\":[" + c + ",999999]}");
    assertThat(JSON.readTree(r.body()).path("changed").asInt()).isEqualTo(1);
    assertThat(JSON.readTree(r.body()).path("failed")).hasSize(1);
    assertThat(members("pubs")).containsExactly(c);

    // checks
    for (String bad : List.of(
        "{\"collection\":\"pubs\",\"action\":\"X\",\"ids\":[1]}",
        "{\"collection\":\"pubs\",\"ids\":[1]}",
        "{\"action\":\"ADD\",\"ids\":[1]}",
        "{\"collection\":\"pubs\",\"action\":\"ADD\"}",
        "{\"collection\":\"pubs\",\"action\":\"ADD\",\"ids\":[1],\"filter\":{}}",
        "{\"collection\":\"pubs\",\"action\":\"ADD\",\"filter\":{\"q\":\"x\"}}",
        "{\"collection\":\"pubs\",\"action\":\"ADD\",\"filter\":{\"nope\":\"x\"},\"expected\":0}")) {
      assertThat(call("POST", "/api/admin/sources/bulk-collection", bad).statusCode()).as(bad).isEqualTo(400);
    }
    assertThat(call("POST", "/api/admin/sources/bulk-collection",
        "{\"collection\":\"nope\",\"action\":\"ADD\",\"ids\":[1]}").statusCode()).isEqualTo(404);
    domainCollection("springer-com", "springer.com");
    assertThat(call("POST", "/api/admin/sources/bulk-collection",
        "{\"collection\":\"springer-com\",\"action\":\"ADD\",\"ids\":[" + a + "]}").statusCode()).isEqualTo(409);
  }

  @Test
  void tokenRequired401() throws Exception {
    for (String[] c : new String[][] {{"GET", "/api/admin/collections"}, {"POST", "/api/admin/collections"},
        {"GET", "/api/admin/collections/x"}, {"PATCH", "/api/admin/collections/x"}, {"DELETE", "/api/admin/collections/x"},
        {"PUT", "/api/admin/collections/x/rules"}, {"POST", "/api/admin/collections/x/members/1"},
        {"DELETE", "/api/admin/collections/x/members/1"}, {"POST", "/api/admin/collections/rebuild"},
        {"POST", "/api/admin/sources/bulk-collection"}}) {
      String body = "GET".equals(c[0]) || "DELETE".equals(c[0]) ? null : c[1].endsWith("/rules") ? "[]" : "{}";
      // without the header it is a browser request: a write needs the XSRF token first (403), a read the session (401)
      assertThat(AdminLookupControllerIT.call(port, c[0], c[1], body, null).statusCode()).as(c[0] + c[1])
          .isEqualTo("GET".equals(c[0]) ? 401 : 403);
      assertThat(AdminLookupControllerIT.call(port, c[0], c[1], body, "wrong").statusCode()).as(c[0] + c[1])
          .isEqualTo(401);
    }
  }
}

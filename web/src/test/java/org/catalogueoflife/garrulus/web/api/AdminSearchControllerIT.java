package org.catalogueoflife.garrulus.web.api;

import static org.assertj.core.api.Assertions.assertThat;

import co.elastic.clients.elasticsearch.ElasticsearchClient;
import co.elastic.clients.json.jackson.Jackson3JsonpMapper;
import co.elastic.clients.transport.rest5_client.Rest5ClientTransport;
import co.elastic.clients.transport.rest5_client.low_level.Rest5Client;
import java.net.http.HttpResponse;
import java.time.Instant;
import java.util.Map;
import org.catalogueoflife.garrulus.search.SearchProperties;
import org.catalogueoflife.garrulus.search.SearchSchema;
import org.catalogueoflife.garrulus.search.admin.SearchIndices;
import org.catalogueoflife.garrulus.search.test.SearchFixtures;
import org.catalogueoflife.garrulus.web.WebApplication;
import org.catalogueoflife.garrulus.web.auth.AbstractAuthIT;
import org.catalogueoflife.garrulus.web.auth.Browser;
import org.catalogueoflife.garrulus.web.auth.TestSignIn;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.ApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.test.context.TestPropertySource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/** The search index status and rebuild endpoints of the admin Index tab. */
@TestPropertySource(properties = "garrulus.admin.orcids=https://orcid.org/" + AdminSearchControllerIT.LISTED)
class AdminSearchControllerIT extends AbstractAuthIT {

  static final String LISTED = "0000-0003-0000-0043";
  static final ObjectMapper JSON = new ObjectMapper();

  @Autowired ApplicationContext ctx;
  @Autowired SearchProperties props;

  static Map<String, String> token() {
    return Map.of("X-Admin-Token", "test-token");
  }

  @BeforeEach
  @AfterEach
  void clean() {
    SearchFixtures.reset(ctx);
    // every work: indexAll writes all listed works, and other ITs of this JVM leave theirs (run order varies)
    jdbc.update("DELETE FROM work");
    jdbc.update("DELETE FROM search_failure");
    jdbc.update("DELETE FROM search_index");
    jdbc.update("DELETE FROM search_outbox");
    jdbc.update("DELETE FROM task WHERE type = 'SEARCH_REBUILD'");
    jdbc.update("DELETE FROM app_user WHERE orcid = ?", LISTED);
  }

  JsonNode get() throws Exception {
    HttpResponse<String> r = browser().json("GET", "/api/admin/search", null, token());
    assertThat(r.statusCode()).isEqualTo(200);
    return JSON.readTree(r.body());
  }

  @Test
  void reportsTheLiveIndexTheLagTheFailuresAndTheNodes() throws Exception {
    SearchFixtures.indexAll(ctx); // creates an index behind the alias, no works yet
    String alias = SearchSchema.alias(props.index());
    var es = ctx.getBean("bulkClient", ElasticsearchClient.class);
    String name = es.indices().getAlias(g -> g.name(alias)).aliases().keySet().iterator().next();
    es.index(i -> i.index(name).id("1").document(Map.of("id", 1, "year", 2020)));
    es.indices().refresh(r -> r.index(name));

    jdbc.update("INSERT INTO search_index (name, schema_version, state, start_xid, start_seq, cursor_xid, cursor_seq,"
        + " built_until_id, docs, swapped_at, synced_at, last_error) VALUES (?, ?, 'LIVE', 5, 7, 12, 40, 99, 1,"
        + " now(), now(), 'boom')", name, SearchSchema.VERSION);
    jdbc.update("INSERT INTO search_failure (work_id, index_name, error) VALUES (77, ?, 'mapper_parsing_exception')", name);
    jdbc.update("INSERT INTO search_outbox (work_id, xid) VALUES (1, '13'::xid8), (2, '13'::xid8)");

    JsonNode j = get();
    assertThat(j.path("alias").asString()).isEqualTo(alias);
    assertThat(j.path("version").asInt()).isEqualTo(SearchSchema.VERSION);
    JsonNode live = j.path("live");
    assertThat(live.path("name").asString()).isEqualTo(name);
    assertThat(live.path("docs").asLong()).isEqualTo(1);
    assertThat(live.path("primaryBytes").asLong()).isPositive();
    assertThat(live.path("totalBytes").asLong()).isPositive();
    assertThat(live.path("cursor").path("xid").asLong()).isEqualTo(12);
    assertThat(live.path("cursor").path("seq").asLong()).isEqualTo(40);
    assertThat(live.path("created").isNull()).isFalse();
    assertThat(live.path("swappedAt").isNull()).isFalse();
    assertThat(live.path("syncedAt").isNull()).isFalse();
    assertThat(live.path("lastError").asString()).isEqualTo("boom");
    assertThat(j.path("building").isNull()).isTrue();
    assertThat(j.path("esError").isNull()).isTrue();
    assertThat(j.path("nodes")).isNotEmpty();
    JsonNode node = j.path("nodes").get(0);
    assertThat(node.path("node").asString()).isNotBlank();
    assertThat(node.path("totalBytes").asLong()).isPositive();
    assertThat(node.path("usedBytes").asLong()).isPositive();
    assertThat(node.path("availBytes").asLong()).isPositive();
    JsonNode f = j.path("failures").get(0);
    assertThat(f.path("workId").asLong()).isEqualTo(77);
    assertThat(f.path("index").asString()).isEqualTo(name);
    assertThat(f.path("error").asString()).isEqualTo("mapper_parsing_exception");
    assertThat(f.path("at").isNull()).isFalse();
  }

  @Test
  void aBuildShowsItsProgressAndTheHighestListedWork() throws Exception {
    long work = jdbc.queryForObject("INSERT INTO work (doi, origin, state) VALUES ('10.1/admin-search', 'LIVE', 'INDEXED') RETURNING id", Long.class);
    String building = SearchSchema.newIndexName(props.index(), Instant.now());
    jdbc.update("INSERT INTO search_index (name, schema_version, state, start_xid, start_seq, cursor_xid, cursor_seq,"
        + " built_until_id, docs) VALUES (?, ?, 'BUILDING', 0, 0, 0, 0, 12, 5)", building, SearchSchema.VERSION);
    JsonNode b = get().path("building");
    assertThat(b.path("name").asString()).isEqualTo(building);
    assertThat(b.path("builtUntilId").asLong()).isEqualTo(12);
    assertThat(b.path("docs").asLong()).isEqualTo(5);
    assertThat(b.path("maxListedId").asLong()).isGreaterThanOrEqualTo(work);
    assertThat(b.path("created").isNull()).isFalse();
    // no live row: the outbox is counted from the start and the live part is absent
    JsonNode j = get();
    assertThat(j.path("live").isNull()).isTrue();
  }

  @Test
  void theOutboxIsCountedAfterTheLiveCursor() throws Exception {
    jdbc.update("INSERT INTO search_outbox (work_id, xid) VALUES (1, '3'::xid8), (2, '3'::xid8), (3, '3'::xid8)");
    JsonNode none = get().path("outbox");
    assertThat(none.path("rows").asLong()).isEqualTo(3);
    assertThat(none.path("oldestSeconds").asLong()).isGreaterThanOrEqualTo(0);
    jdbc.update("INSERT INTO search_index (name, schema_version, state, start_xid, start_seq, cursor_xid, cursor_seq)"
        + " VALUES (?, ?, 'LIVE', 0, 0, 9223372036854775000, 9223372036854775000)", props.index() + "-v" + SearchSchema.VERSION + "-x",
        SearchSchema.VERSION);
    JsonNode caughtUp = get().path("outbox");
    assertThat(caughtUp.path("rows").asLong()).isZero();
    assertThat(caughtUp.path("oldestSeconds").asLong()).isZero();
  }

  @Test
  void failuresAreTheNewestFifty() throws Exception {
    for (int i = 1; i <= 60; i++) {
      jdbc.update("INSERT INTO search_failure (work_id, index_name, error, at) VALUES (?, 'garrulus-x', 'e', now() "
          + "+ make_interval(secs => ?))", i, i);
    }
    JsonNode f = get().path("failures");
    assertThat(f).hasSize(50);
    assertThat(f.get(0).path("workId").asLong()).isEqualTo(60);
  }

  @Test
  void rebuildQueuesOneTaskAndAnIdenticalPostAnswersItsId() throws Exception {
    HttpResponse<String> first = browser().json("POST", "/api/admin/search/rebuild", null, token());
    assertThat(first.statusCode()).isEqualTo(202);
    long id = JSON.readTree(first.body()).path("id").asLong();
    assertThat(id).isPositive();
    HttpResponse<String> second = browser().json("POST", "/api/admin/search/rebuild", null, token());
    assertThat(second.statusCode()).isEqualTo(202);
    assertThat(JSON.readTree(second.body()).path("id").asLong()).isEqualTo(id);
    assertThat(jdbc.queryForObject("SELECT count(*) FROM task WHERE type = 'SEARCH_REBUILD' AND state = 'QUEUED'",
        Long.class)).isEqualTo(1);
    assertThat(jdbc.queryForObject("SELECT payload::text FROM task WHERE id = ?", String.class, id)).isEqualTo("{}");
    assertThat(jdbc.queryForObject("SELECT dedup_key FROM task WHERE id = ?", String.class, id))
        .isEqualTo("search-rebuild:manual");
  }

  @Test
  void accessIsChecked() throws Exception {
    Browser b = browser();
    assertThat(b.json("GET", "/api/admin/search", null, Map.of()).statusCode()).isEqualTo(401);
    assertThat(b.json("GET", "/api/admin/search", null, Map.of("X-Admin-Token", "nope")).statusCode()).isEqualTo(401);
    assertThat(b.json("POST", "/api/admin/search/rebuild", null, Map.of("X-Admin-Token", "nope")).statusCode())
        .isEqualTo(401);
    Browser user = signedInAs(orcidUser(orcid()));
    assertThat(user.json("GET", "/api/admin/search", null, Map.of()).statusCode()).isEqualTo(403);
    assertThat(user.json("POST", "/api/admin/search/rebuild", null, Map.of("X-XSRF-TOKEN", user.xsrf()))
        .statusCode()).isEqualTo(403);
    assertThat(jdbc.queryForObject("SELECT count(*) FROM task WHERE type = 'SEARCH_REBUILD'", Long.class)).isZero();
  }

  @Test
  void aSessionWriteNeedsXsrf() throws Exception {
    Browser admin = signedInAsAdmin(orcidUser(LISTED));
    assertThat(admin.json("GET", "/api/admin/search", null, Map.of()).statusCode()).isEqualTo(200);
    assertThat(admin.json("POST", "/api/admin/search/rebuild", null, Map.of()).statusCode()).isEqualTo(403);
    assertThat(admin.json("POST", "/api/admin/search/rebuild", null, Map.of("X-XSRF-TOKEN", admin.xsrf()))
        .statusCode()).isEqualTo(202);
  }

  /** The search client cannot reach a server: the Postgres parts still answer and {@code esError} says why. */
  @Nested
  @SpringBootTest(classes = WebApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
      properties = {"garrulus.admin.token=test-token", "garrulus.digest.cron=-", "garrulus.admin.mail-cron=-",
          "garrulus.registrations.mail-cron=-", "garrulus.registrations.admin-note-cron=-"})
  @Import({TestSignIn.class, WithoutElasticsearch.DeadIndices.class})
  class WithoutElasticsearch {

    @LocalServerPort int deadPort;
    @Autowired JdbcTemplate jdbc;
    @Autowired SearchProperties props;

    @BeforeEach
    void clean() {
      jdbc.update("DELETE FROM search_index");
      jdbc.update("DELETE FROM search_outbox");
    }

    @TestConfiguration
    static class DeadIndices {
      @Bean
      @Primary
      SearchIndices deadIndices(SearchProperties props) {
        return new SearchIndices(new ElasticsearchClient(new Rest5ClientTransport(
            Rest5Client.builder(java.net.URI.create("http://127.0.0.1:1")).build(), new Jackson3JsonpMapper())),
            props.index());
      }
    }

    @Test
    void thePostgresPartsStillAnswer() throws Exception {
      jdbc.update("INSERT INTO search_outbox (work_id, xid) VALUES (1, '3'::xid8)");
      jdbc.update("INSERT INTO search_index (name, schema_version, state, start_xid, start_seq, cursor_xid, cursor_seq,"
          + " last_error) VALUES (?, ?, 'LIVE', 0, 0, 0, 0, 'old')", props.index() + "-v" + SearchSchema.VERSION + "-dead",
          SearchSchema.VERSION);
      HttpResponse<String> r = new Browser(deadPort).json("GET", "/api/admin/search", null, token());
      assertThat(r.statusCode()).isEqualTo(200);
      JsonNode j = JSON.readTree(r.body());
      assertThat(j.path("esError").asString()).isNotBlank().doesNotContain("127.0.0.1").doesNotContain("\n");
      assertThat(j.path("nodes").isNull()).isTrue();
      assertThat(j.path("outbox").path("rows").asLong()).isEqualTo(1);
      JsonNode live = j.path("live");
      assertThat(live.path("lastError").asString()).isEqualTo("old");
      assertThat(live.path("docs").isNull()).isTrue();
      assertThat(live.path("primaryBytes").isNull()).isTrue();
      assertThat(live.path("totalBytes").isNull()).isTrue();
      assertThat(live.path("created").isNull()).isFalse();
    }
  }

  /** Neither a token nor an admin ORCID iD configured: not mapped (404). */
  @Nested
  @SpringBootTest(classes = WebApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
      properties = {"garrulus.admin.token=", "garrulus.admin.orcids=", "garrulus.digest.cron=-",
          "garrulus.admin.mail-cron=-", "garrulus.registrations.mail-cron=-",
          "garrulus.registrations.admin-note-cron=-"})
  @Import(TestSignIn.class)
  @TestPropertySource(properties = "garrulus.admin.orcids=")
  class WithoutAdminAccess {

    @LocalServerPort int unmappedPort;

    @Test
    void isNotMapped() throws Exception {
      Browser b = new Browser(unmappedPort);
      assertThat(b.json("GET", "/api/admin/search", null, token()).statusCode()).isEqualTo(404);
      assertThat(b.json("POST", "/api/admin/search/rebuild", null, token()).statusCode()).isEqualTo(404);
    }
  }
}

package org.catalogueoflife.garrulus.web.api;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.http.HttpResponse;
import java.util.List;
import java.util.Map;
import org.catalogueoflife.garrulus.web.WebApplication;
import org.catalogueoflife.garrulus.web.auth.AbstractAuthIT;
import org.catalogueoflife.garrulus.web.auth.Browser;
import org.catalogueoflife.garrulus.web.auth.TestSignIn;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.TestPropertySource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * The service status endpoints of the admin Status page. The database is shared with the other ITs, so every test
 * works with its own rows (ids {@code zt-*}) and never assumes the table is empty.
 */
@TestPropertySource(properties = "garrulus.admin.orcids=https://orcid.org/" + AdminServicesControllerIT.LISTED)
class AdminServicesControllerIT extends AbstractAuthIT {

  static final String LISTED = "0000-0003-0000-0042";
  static final String TOKEN = "test-token";
  static final ObjectMapper JSON = new ObjectMapper();

  @BeforeEach
  void clean() {
    jdbc.update("DELETE FROM service_status WHERE id LIKE 'zt-%'");
    jdbc.update("DELETE FROM app_user WHERE orcid = ?", LISTED);
  }

  void insert(String id, String name, String state, boolean inRegister) {
    jdbc.update("INSERT INTO service_status (id, name, url, state, hold_seconds, in_register) VALUES (?, ?, 'https://example.org/', ?, 600, ?)",
        id, name, state, inRegister);
  }

  static Map<String, String> token() {
    return Map.of("X-Admin-Token", TOKEN);
  }

  @Test
  void listsDownFirst() throws Exception {
    insert("zt-1", "zt Beta", "UP", true);
    insert("zt-2", "zt alpha", "UNKNOWN", true);
    insert("zt-3", "zt Zulu", "DOWN", true);
    insert("zt-4", "zt Delta", "DOWN", true);
    jdbc.update("UPDATE service_status SET last_error = 'HTTP 503', hold_seconds = 600 WHERE id = 'zt-3'");

    HttpResponse<String> r = browser().json("GET", "/api/admin/services", null, token());
    assertThat(r.statusCode()).isEqualTo(200);
    JsonNode all = JSON.readTree(r.body());
    List<String> mine = all.valueStream().map(n -> n.path("id").asString()).filter(s -> s.startsWith("zt-")).toList();
    assertThat(mine).containsExactly("zt-4", "zt-3", "zt-2", "zt-1"); // DOWN by name, then the rest by name, any case
    // no row other than DOWN comes before a DOWN one, whatever else is in the table
    boolean seenOther = false;
    for (JsonNode n : all) {
      boolean down = "DOWN".equals(n.path("state").asString());
      assertThat(seenOther && down).as("DOWN after another state").isFalse();
      seenOther |= !down;
    }
    JsonNode zulu = all.valueStream().filter(n -> "zt-3".equals(n.path("id").asString())).findFirst().orElseThrow();
    assertThat(zulu.path("name").asString()).isEqualTo("zt Zulu");
    assertThat(zulu.path("lastError").asString()).isEqualTo("HTTP 503");
    assertThat(zulu.path("holdSeconds").asInt()).isEqualTo(600);
    assertThat(zulu.path("inRegister").asBoolean()).isTrue();
    assertThat(zulu.has("testRequestedAt")).isTrue();
  }

  @Test
  void testRequestIs202AndSetsTheRequest() throws Exception {
    insert("zt-5", "zt Five", "UP", true);
    HttpResponse<String> r = browser().json("POST", "/api/admin/services/zt-5/test", null, token());
    assertThat(r.statusCode()).isEqualTo(202);
    assertThat(JSON.readTree(r.body()).path("id").asString()).isEqualTo("zt-5");
    assertThat(jdbc.queryForObject("SELECT test_requested_at IS NOT NULL FROM service_status WHERE id = 'zt-5'",
        Boolean.class)).isTrue();
    // shown to the page as pending
    JsonNode row = JSON.readTree(browser().json("GET", "/api/admin/services", null, token()).body())
        .valueStream().filter(n -> "zt-5".equals(n.path("id").asString())).findFirst().orElseThrow();
    assertThat(row.path("testRequestedAt").isNull()).isFalse();
  }

  @Test
  void unknownOrUnregisteredIdIs404() throws Exception {
    insert("zt-6", "zt Gone", "UP", false);
    assertThat(browser().json("POST", "/api/admin/services/zt-nope/test", null, token()).statusCode()).isEqualTo(404);
    assertThat(browser().json("POST", "/api/admin/services/zt-6/test", null, token()).statusCode()).isEqualTo(404);
    assertThat(jdbc.queryForObject("SELECT test_requested_at IS NULL FROM service_status WHERE id = 'zt-6'",
        Boolean.class)).isTrue();
  }

  @Test
  void accessIsChecked() throws Exception {
    insert("zt-7", "zt Seven", "UP", true);
    Browser b = browser();
    assertThat(b.json("GET", "/api/admin/services", null, Map.of()).statusCode()).isEqualTo(401);
    assertThat(b.json("GET", "/api/admin/services", null, Map.of("X-Admin-Token", "nope")).statusCode()).isEqualTo(401);
    assertThat(b.json("POST", "/api/admin/services/zt-7/test", null, Map.of("X-Admin-Token", "nope")).statusCode())
        .isEqualTo(401);
    // a session without admin
    Browser user = signedInAs(orcidUser(orcid()));
    assertThat(user.json("GET", "/api/admin/services", null, Map.of()).statusCode()).isEqualTo(403);
    assertThat(user.json("POST", "/api/admin/services/zt-7/test", null, Map.of("X-XSRF-TOKEN", user.xsrf()))
        .statusCode()).isEqualTo(403);
    assertThat(jdbc.queryForObject("SELECT test_requested_at IS NULL FROM service_status WHERE id = 'zt-7'",
        Boolean.class)).isTrue();
  }

  @Test
  void aSessionWriteNeedsXsrf() throws Exception {
    insert("zt-8", "zt Eight", "UP", true);
    Browser admin = signedInAsAdmin(orcidUser(LISTED));
    assertThat(admin.json("GET", "/api/admin/services", null, Map.of()).statusCode()).isEqualTo(200);
    assertThat(admin.json("POST", "/api/admin/services/zt-8/test", null, Map.of()).statusCode()).isEqualTo(403);
    assertThat(jdbc.queryForObject("SELECT test_requested_at IS NULL FROM service_status WHERE id = 'zt-8'",
        Boolean.class)).isTrue();
    assertThat(admin.json("POST", "/api/admin/services/zt-8/test", null, Map.of("X-XSRF-TOKEN", admin.xsrf()))
        .statusCode()).isEqualTo(202);
    assertThat(jdbc.queryForObject("SELECT test_requested_at IS NOT NULL FROM service_status WHERE id = 'zt-8'",
        Boolean.class)).isTrue();
  }

  /** Neither a token nor an admin ORCID iD configured: like the other admin endpoints, not mapped (404). */
  @Nested
  @SpringBootTest(classes = WebApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
      properties = {"garrulus.admin.token=", "garrulus.admin.orcids=", "garrulus.digest.cron=-",
          "garrulus.admin.mail-cron=-", "garrulus.registrations.mail-cron=-",
          "garrulus.registrations.admin-note-cron=-"})
  @Import(TestSignIn.class)
  @TestPropertySource(properties = "garrulus.admin.orcids=") // the outer class's list is inherited otherwise
  class WithoutAdminAccess {

    @LocalServerPort int unmappedPort;

    @Test
    void withoutAdminTokenIs404LikeTheOtherAdminEndpoints() throws Exception {
      Browser b = new Browser(unmappedPort);
      assertThat(b.json("GET", "/api/admin/status", null, token()).statusCode()).isEqualTo(404);
      assertThat(b.json("GET", "/api/admin/services", null, token()).statusCode()).isEqualTo(404);
      assertThat(b.json("POST", "/api/admin/services/zt-9/test", null, token()).statusCode()).isEqualTo(404);
    }
  }
}

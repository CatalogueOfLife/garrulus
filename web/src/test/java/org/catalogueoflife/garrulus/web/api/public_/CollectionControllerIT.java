package org.catalogueoflife.garrulus.web.api.public_;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.List;
import org.catalogueoflife.garrulus.web.AbstractPostgresIT;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

class CollectionControllerIT extends AbstractPostgresIT {

  static final ObjectMapper JSON = new ObjectMapper();

  @LocalServerPort int port;
  @Autowired JdbcTemplate jdbc;

  @BeforeEach
  @AfterEach
  void clean() {
    jdbc.update("DELETE FROM collection"); // members go with it; other ITs delete sources
    jdbc.update("DELETE FROM work");
    jdbc.update("DELETE FROM source");
  }

  HttpResponse<String> get(String path) throws Exception {
    return HttpClient.newHttpClient().send(
        HttpRequest.newBuilder(URI.create("http://localhost:" + port + path)).GET().build(),
        HttpResponse.BodyHandlers.ofString());
  }

  long source(String title, String tier, boolean active) {
    return jdbc.queryForObject("INSERT INTO source (title, tier, origin, active) VALUES (?, ?, 'MANUAL', ?) RETURNING id",
        Long.class, title, tier, active);
  }

  long collection(String slug, String kind, String domain, String title) {
    return jdbc.queryForObject("INSERT INTO collection (slug, kind, domain, title, description, homepage) "
        + "VALUES (?, ?, ?, ?, 'About ' || ?, 'https://example.org/' || ?) RETURNING id", Long.class, slug, kind, domain,
        title, title, slug);
  }

  void member(long collection, long source) {
    jdbc.update("INSERT INTO collection_source (collection_id, source_id, origin) VALUES (?, ?, 'ADMIN')", collection, source);
  }

  @Test
  void listsCuratedWithPublicCount() throws Exception {
    long c = collection("zobodat", "CURATED", null, "ZOBODAT");
    member(c, source("Followed", "FOLLOWED", true));
    member(c, source("Candidate", "CANDIDATE", true));
    member(c, source("Inactive", "FOLLOWED", false));
    collection("empty", "CURATED", null, "Aaa Empty"); // a curated collection is listed without public journals
    JsonNode r = JSON.readTree(get("/api/collections").body());
    assertThat(r.valueStream().map(n -> n.path("slug").asString()).toList()).containsExactly("empty", "zobodat");
    JsonNode z = r.get(1);
    assertThat(z.path("journals").asInt()).isEqualTo(1);
    assertThat(z.path("kind").asString()).isEqualTo("CURATED");
    assertThat(z.path("domain").isNull()).isTrue();
    assertThat(z.path("title").asString()).isEqualTo("ZOBODAT");
    assertThat(z.path("description").asString()).isEqualTo("About ZOBODAT");
    assertThat(z.path("homepage").asString()).isEqualTo("https://example.org/zobodat");
    assertThat(r.get(0).path("journals").asInt()).isZero();
  }

  @Test
  void domainCollectionsAreListedOnlyWithPublicJournals() throws Exception {
    long withJ = collection("springer-com", "DOMAIN", "springer.com", "springer.com");
    member(withJ, source("S1", "FOLLOWED", true));
    long without = collection("nature-com", "DOMAIN", "nature.com", "nature.com");
    member(without, source("N1", "CANDIDATE", true));
    collection("curated", "CURATED", null, "Curated");
    assertThat(slugs("/api/collections")).containsExactly("curated", "springer-com");
    assertThat(slugs("/api/collections?kind=DOMAIN")).containsExactly("springer-com");
    assertThat(slugs("/api/collections?kind=CURATED")).containsExactly("curated");
    assertThat(JSON.readTree(get("/api/collections?kind=DOMAIN").body()).get(0).path("domain").asString())
        .isEqualTo("springer.com");
    assertThat(get("/api/collections?kind=domain").statusCode()).isEqualTo(400);
    assertThat(get("/api/collections?kind=OTHER").statusCode()).isEqualTo(400);
    // a domain collection without public journals still answers on its own address
    JsonNode d = JSON.readTree(get("/api/collections/nature-com").body());
    assertThat(d.path("journals").asInt()).isZero();
    assertThat(d.path("journalIds").isEmpty()).isTrue();
  }

  private List<String> slugs(String path) throws Exception {
    return JSON.readTree(get(path).body()).valueStream().map(n -> n.path("slug").asString()).toList();
  }

  @Test
  void unknownSlug404() throws Exception {
    assertThat(get("/api/collections/nope").statusCode()).isEqualTo(404);
    collection("zobodat", "CURATED", null, "ZOBODAT");
    assertThat(get("/api/collections/zobodat").statusCode()).isEqualTo(200);
    assertThat(get("/api/collections/ZOBODAT").statusCode()).isEqualTo(404); // slugs are compared as given
  }

  @Test
  void detailHasOnlyPublicJournalIds() throws Exception {
    long c = collection("zobodat", "CURATED", null, "ZOBODAT");
    long a = source("A", "FOLLOWED", true);
    long b = source("B", "FOLLOWED", true);
    member(c, b);
    member(c, a);
    member(c, source("Candidate", "CANDIDATE", true));
    member(c, source("Excluded", "EXCLUDED", true));
    JsonNode d = JSON.readTree(get("/api/collections/zobodat").body());
    assertThat(d.path("slug").asString()).isEqualTo("zobodat");
    assertThat(d.path("journals").asInt()).isEqualTo(2);
    assertThat(d.path("journalIds").valueStream().map(JsonNode::asLong).toList()).containsExactly(Math.min(a, b), Math.max(a, b));
  }

  @Test
  void sourcesFilterByCollectionShowsOnlyPublicJournals() throws Exception {
    long c = collection("zobodat", "CURATED", null, "ZOBODAT");
    long in = source("In", "FOLLOWED", true);
    source("Out", "FOLLOWED", true);
    member(c, in);
    member(c, source("Candidate", "CANDIDATE", true));
    JsonNode r = JSON.readTree(get("/api/sources?collection=zobodat").body());
    assertThat(r.path("total").asInt()).isEqualTo(1);
    assertThat(r.path("results").get(0).path("id").asLong()).isEqualTo(in);
    assertThat(JSON.readTree(get("/api/sources").body()).path("total").asInt()).isEqualTo(2);
    assertThat(get("/api/sources?collection=nope").statusCode()).isEqualTo(400);
  }
}

package org.catalogueoflife.garrulus.web.api.public_;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.List;
import org.catalogueoflife.garrulus.web.AbstractPostgresIT;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/** The taxon tree reads only the tables REBUILD_STATS fills; the tests write them directly. */
class TaxonTreeControllerIT extends AbstractPostgresIT {

  static final ObjectMapper JSON = new ObjectMapper();

  @LocalServerPort int port;
  @Autowired JdbcTemplate jdbc;

  @BeforeEach
  void clean() {
    jdbc.update("DELETE FROM taxon_node");
    jdbc.update("DELETE FROM taxon_stats");
    jdbc.update("DELETE FROM source_taxon_stats");
    jdbc.update("DELETE FROM work");
    jdbc.update("DELETE FROM source");
  }

  HttpResponse<String> get(String path) throws Exception {
    return HttpClient.newHttpClient().send(
        HttpRequest.newBuilder(URI.create("http://localhost:" + port + path)).GET().build(),
        HttpResponse.BodyHandlers.ofString());
  }

  JsonNode tree(String query) throws Exception {
    HttpResponse<String> r = get("/api/stats/taxa" + query);
    assertThat(r.statusCode()).as(r.body()).isEqualTo(200);
    return JSON.readTree(r.body());
  }

  void node(String id, String parent, String name, String rank, int... worksPerYear) {
    jdbc.update("INSERT INTO taxon_node (id, parent_id, name, rank) VALUES (?, ?, ?, ?)", id, parent, name, rank);
    for (int i = 0; i < worksPerYear.length; i++) {
      if (worksPerYear[i] > 0) {
        jdbc.update("INSERT INTO taxon_stats (taxon_id, year, works, main_subject_works) VALUES (?, ?, ?, 0)", id, 2024 + i,
            worksPerYear[i]);
      }
    }
  }

  static List<String> ids(JsonNode a) {
    return a.valueStream().map(n -> n.path("id").isNull() ? "null" : n.path("id").asString()).toList();
  }

  /** Animalia > Arthropoda > Arachnida > Araneae > {Araneidae, Salticidae}; counts for 2024 and 2025. */
  void spiders() {
    node("K", null, "Animalia", "kingdom", 5, 4);
    node("P", "K", "Arthropoda", "phylum", 5, 4);
    node("C", "P", "Arachnida", "class", 5, 4);
    node("O", "C", "Araneae", "order", 5, 4);
    node("F1", "O", "Araneidae", "family", 3, 1);
    node("F2", "O", "Salticidae", "family", 2, 3);
    node("G1", "F1", "Araneus", "genus", 3, 1);
  }

  @Test
  void opensAtTheLowestCommonRoot() throws Exception {
    spiders();
    JsonNode t = tree("");
    assertThat(ids(t.path("path"))).containsExactly("O");
    assertThat(t.path("path").get(0).path("works").asLong()).isEqualTo(9);
    assertThat(ids(t.path("children"))).containsExactly("F2", "F1");
    assertThat(t.path("children").get(0).path("name").asString()).isEqualTo("Salticidae");
    assertThat(t.path("children").get(0).path("rank").asString()).isEqualTo("family");
    assertThat(t.path("childrenTotal").asInt()).isEqualTo(2);
    // one year: Araneidae leads
    JsonNode y = tree("?yearFrom=2024&yearTo=2024");
    assertThat(ids(y.path("children"))).containsExactly("F1", "F2");
    assertThat(y.path("children").get(0).path("works").asLong()).isEqualTo(3);
  }

  @Test
  void focusShowsItsPathAndChildren() throws Exception {
    spiders();
    JsonNode t = tree("?taxon=F1");
    assertThat(ids(t.path("path"))).containsExactly("O", "F1");
    assertThat(ids(t.path("children"))).containsExactly("G1");
    JsonNode leaf = tree("?taxon=G1");
    assertThat(ids(leaf.path("path"))).containsExactly("O", "F1", "G1");
    assertThat(leaf.path("children").isEmpty()).isTrue();
    // a focus above the common root runs from the top; the answer names the root, which clears the focus
    JsonNode above = tree("?taxon=P");
    assertThat(ids(above.path("path"))).containsExactly("K", "P");
    assertThat(above.path("rootId").asString()).isEqualTo("O");
  }

  @Test
  void descentStopsWhenTheChildHoldsFewer() throws Exception {
    spiders();
    // a paper naming only Arachnida: Araneae no longer holds every paper of its parent
    jdbc.update("UPDATE taxon_stats SET works = works + 1 WHERE taxon_id IN ('K', 'P', 'C') AND year = 2024");
    JsonNode t = tree("");
    assertThat(ids(t.path("path"))).containsExactly("C");
    assertThat(ids(t.path("children"))).containsExactly("O");
  }

  @Test
  void severalKingdomsStartWithAll() throws Exception {
    spiders();
    node("PL", null, "Plantae", "kingdom", 1, 0);
    JsonNode t = tree("");
    assertThat(ids(t.path("path"))).containsExactly("null");
    assertThat(t.path("path").get(0).path("name").asString()).isEqualTo("All");
    assertThat(t.path("path").get(0).path("works").isNull()).isTrue();
    assertThat(t.path("rootId").isNull()).isTrue();
    assertThat(ids(t.path("children"))).containsExactly("K", "PL");
    assertThat(ids(tree("?taxon=O").path("path"))).containsExactly("null", "K", "P", "C", "O");
  }

  @Test
  void aJournalHasItsOwnTree() throws Exception {
    spiders();
    long src = jdbc.queryForObject("INSERT INTO source (title, origin) VALUES ('J', 'MANUAL') RETURNING id", Long.class);
    for (String[] r : new String[][] {{"K", "2"}, {"P", "2"}, {"C", "2"}, {"O", "2"}, {"F2", "2"}}) {
      jdbc.update("INSERT INTO source_taxon_stats (source_id, taxon_id, works) VALUES (?, ?, ?)", src, r[0],
          Integer.parseInt(r[1]));
    }
    JsonNode t = tree("?source=" + src);
    assertThat(ids(t.path("path"))).containsExactly("F2");
    assertThat(t.path("children").isEmpty()).isTrue();
    assertThat(get("/api/stats/taxa?source=" + src + "&yearFrom=2024").statusCode()).isEqualTo(400);
  }

  @Test
  void collectionSumsMembers() throws Exception {
    spiders();
    long a = jdbc.queryForObject("INSERT INTO source (title, origin) VALUES ('A', 'MANUAL') RETURNING id", Long.class);
    long b = jdbc.queryForObject("INSERT INTO source (title, origin) VALUES ('B', 'MANUAL') RETURNING id", Long.class);
    long other = jdbc.queryForObject("INSERT INTO source (title, origin) VALUES ('O', 'MANUAL') RETURNING id", Long.class);
    long c = jdbc.queryForObject("INSERT INTO collection (slug, title) VALUES ('zobodat', 'ZOBODAT') RETURNING id", Long.class);
    jdbc.update("INSERT INTO collection (slug, title) VALUES ('empty', 'Empty')");
    try {
      jdbc.update("INSERT INTO collection_source (collection_id, source_id, origin) VALUES (?, ?, 'ADMIN'), (?, ?, 'ADMIN')",
          c, a, c, b);
      for (String id : List.of("K", "P", "C", "O", "F2")) {
        jdbc.update("INSERT INTO source_taxon_stats (source_id, taxon_id, works) VALUES (?, ?, 2), (?, ?, 3), (?, ?, 7)",
            a, id, b, id, other, id);
      }
      JsonNode t = tree("?collection=zobodat");
      assertThat(ids(t.path("path"))).containsExactly("F2");
      assertThat(t.path("path").get(0).path("works").asLong()).isEqualTo(5);
      // with a journal too, both apply
      assertThat(tree("?collection=zobodat&source=" + a).path("path").get(0).path("works").asLong()).isEqualTo(2);
      assertThat(tree("?collection=zobodat&source=" + other).path("path").isEmpty()).isTrue();
      // an empty collection has an empty tree
      assertThat(tree("?collection=empty").path("path").isEmpty()).isTrue();
      assertThat(get("/api/stats/taxa?collection=nope").statusCode()).isEqualTo(400);
    } finally {
      jdbc.update("DELETE FROM collection");
    }
  }

  @Test
  void collectionWithYears400() throws Exception {
    jdbc.update("INSERT INTO collection (slug, title) VALUES ('zobodat', 'ZOBODAT')");
    try {
      assertThat(get("/api/stats/taxa?collection=zobodat&yearFrom=2024").statusCode()).isEqualTo(400);
      assertThat(get("/api/stats/taxa?collection=zobodat&yearTo=2024").statusCode()).isEqualTo(400);
    } finally {
      jdbc.update("DELETE FROM collection");
    }
  }

  @Test
  void hasActsCountsOnlyPapersWithAnActOnANameUnderEachTaxon() throws Exception {
    spiders();
    // acts only on Salticidae, in 2025: the tree opens down at it
    for (String id : List.of("K", "P", "C", "O", "F2")) {
      jdbc.update("UPDATE taxon_stats SET act_works = 2 WHERE taxon_id = ? AND year = 2025", id);
    }
    JsonNode t = tree("?hasActs=true");
    assertThat(ids(t.path("path"))).containsExactly("F2");
    assertThat(t.path("path").get(0).path("works").asLong()).isEqualTo(2);
    assertThat(tree("?hasActs=true&yearTo=2024").path("path").isEmpty()).isTrue();
    // the focus keeps its path, counted with acts
    JsonNode f = tree("?hasActs=true&taxon=F1");
    assertThat(ids(f.path("path"))).containsExactly("K", "P", "C", "O", "F1");
    assertThat(f.path("path").get(4).path("works").asLong()).isZero();
    long src = jdbc.queryForObject("INSERT INTO source (title, origin) VALUES ('J', 'MANUAL') RETURNING id", Long.class);
    jdbc.update("INSERT INTO source_taxon_stats (source_id, taxon_id, works, act_works) VALUES (?, 'K', 3, 1), (?, 'P', 3, 0)",
        src, src);
    assertThat(ids(tree("?hasActs=true&source=" + src).path("path"))).containsExactly("K");
    // the tree has no count of papers without acts
    assertThat(get("/api/stats/taxa?hasActs=false").statusCode()).isEqualTo(400);
  }

  @Test
  void unknownTaxonIs404AndNoTaxaIsEmpty() throws Exception {
    JsonNode empty = tree("");
    assertThat(empty.path("path").isEmpty()).isTrue();
    assertThat(empty.path("children").isEmpty()).isTrue();
    spiders();
    assertThat(get("/api/stats/taxa?taxon=NOPE").statusCode()).isEqualTo(404);
  }

  @Test
  void firstTwentyChildrenUnlessAll() throws Exception {
    spiders();
    for (int i = 0; i < 25; i++) {
      node("G" + (100 + i), "F2", "Genus" + (100 + i), "genus", 1, 0);
    }
    JsonNode t = tree("?taxon=F2");
    assertThat(t.path("children").size()).isEqualTo(20);
    assertThat(t.path("childrenTotal").asInt()).isEqualTo(25);
    assertThat(tree("?taxon=F2&all=true").path("children").size()).isEqualTo(25);
  }
}

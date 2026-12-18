package org.catalogueoflife.garrulus.web.api.public_;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import org.catalogueoflife.garrulus.finder.api.Block;
import org.catalogueoflife.garrulus.finder.api.BlockType;
import org.catalogueoflife.garrulus.finder.api.Document;
import org.catalogueoflife.garrulus.finder.api.FinderJson;
import org.catalogueoflife.garrulus.store.blob.BlobStore;
import org.catalogueoflife.garrulus.web.AbstractPostgresIT;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

@org.springframework.context.annotation.Import(WorkControllerIT.ExtraScheme.class)
class WorkControllerIT extends AbstractPostgresIT {

  static final ObjectMapper JSON = new ObjectMapper();
  static final Path BLOBS;

  static {
    try {
      BLOBS = Files.createTempDirectory("garrulus-web-blobs");
    } catch (java.io.IOException e) {
      throw new IllegalStateException(e);
    }
  }

  @DynamicPropertySource
  static void blobs(DynamicPropertyRegistry r) {
    r.add("garrulus.blobs.dir", BLOBS::toString);
  }

  /** An extra scheme bean, as a lookup module would define one. */
  @org.springframework.boot.test.context.TestConfiguration
  static class ExtraScheme {
    @org.springframework.context.annotation.Bean
    org.catalogueoflife.garrulus.store.ident.IdScheme testdb() {
      return org.catalogueoflife.garrulus.store.ident.IdScheme.define("TESTDB", "Test DB",
          java.util.EnumSet.of(org.catalogueoflife.garrulus.store.ident.IdScheme.Entity.WORK),
          raw -> raw.strip().isEmpty() ? null : raw.strip(),
          Map.of(org.catalogueoflife.garrulus.store.ident.IdScheme.Entity.WORK, "https://testdb.example/{v}"), 500, true);
    }
  }

  @LocalServerPort int port;
  @Autowired JdbcTemplate jdbc;
  @Autowired BlobStore blobs;

  @BeforeEach
  void clean() {
    jdbc.update("DELETE FROM work");
    jdbc.update("DELETE FROM name_match");
    jdbc.execute("TRUNCATE name_string CASCADE"); // also what other ITs left referring to it (shared database, run order differs by OS)
  }

  HttpResponse<String> get(String path) throws Exception {
    reindex(); // the fixtures of the test, as the indexer's sync would have written them
    return getStale(path);
  }

  /** A GET of what is in the index now, whatever the database says. */
  HttpResponse<String> getStale(String path) throws Exception {
    return HttpClient.newHttpClient().send(
        HttpRequest.newBuilder(URI.create("http://localhost:" + port + path)).GET().build(),
        HttpResponse.BodyHandlers.ofString());
  }

  long work(String doi, String title) {
    return jdbc.queryForObject(
        "INSERT INTO work (doi, title, abstract, publication_date, year, state, origin, text_level, authors, license) "
            + "VALUES (?, ?, 'An abstract', '2026-02-03', 2026, 'INDEXED', 'LIVE', 'FULLTEXT', "
            + "'[{\"name\":\"A One\",\"orcid\":null},{\"name\":\"B Two\"},{\"name\":\"C\"},{\"name\":\"D\"}]'::jsonb, 'CC-BY-4.0') "
            + "RETURNING id",
        Long.class, doi, title);
  }

  long nameString(String name) {
    return jdbc.queryForObject("INSERT INTO name_string (name, kind, rank) VALUES (?, 'SCIENTIFIC', 'species') RETURNING id",
        Long.class, name);
  }

  void content(long work, boolean retained, String docSha) {
    jdbc.update("INSERT INTO content (work_id, route, kind, license, retained, doc_sha256) "
        + "VALUES (?, 'PENSOFT', 'TAXPUB', 'CC-BY-4.0', ?, ?)", work, retained, docSha);
  }

  @Test
  void unknownCodeOrTaxgroupIs400() throws Exception {
    assertThat(get("/api/works?code=NOPE").statusCode()).isEqualTo(400);
    assertThat(get("/api/works?taxgroup=Unicorns").statusCode()).isEqualTo(400);
    assertThat(get("/api/works?facet=bogus").statusCode()).isEqualTo(400);
    assertThat(get("/api/works?code=ZOOLOGICAL&taxgroup=Insects").statusCode()).isEqualTo(200);
  }

  private long sourceOfLevel(String level) {
    return jdbc.queryForObject("INSERT INTO source (title, origin, level) VALUES (?, 'MANUAL', ?) RETURNING id", Long.class,
        "J " + level, level);
  }

  private long workOf(String doi, Long source) {
    long id = work(doi, "W " + doi);
    jdbc.update("UPDATE work SET source_id = ? WHERE id = ?", source, id);
    return id;
  }

  private List<Long> workIds(String query) throws Exception {
    return JSON.readTree(get("/api/works" + query).body()).path("results").valueStream().map(n -> n.path("id").asLong())
        .toList();
  }

  @Test
  void filtersWorksByExactLevel() throws Exception {
    jdbc.update("DELETE FROM source");
    long t = workOf("10.1/lt", sourceOfLevel("TAXONOMIC"));
    long sp = workOf("10.1/ls", sourceOfLevel("SPECIES"));
    long b = workOf("10.1/lb", sourceOfLevel("BROAD"));
    assertThat(workIds("?level=SPECIES")).containsExactly(sp);
    assertThat(workIds("?level=species")).containsExactly(sp);
    assertThat(workIds("?level=TAXONOMIC&level=SPECIES")).containsExactlyInAnyOrder(t, sp);
    assertThat(workIds("")).containsExactlyInAnyOrder(t, sp, b);
    JsonNode r = JSON.readTree(get("/api/works?facet=level").body());
    assertThat(r.path("facets").path("level").valueStream()
        .map(n -> n.path("value").asString() + "=" + n.path("count").asLong()).toList())
        .containsExactlyInAnyOrder("TAXONOMIC=1", "SPECIES=1", "BROAD=1");
  }

  @Test
  void collectionFilters() throws Exception {
    jdbc.update("DELETE FROM source");
    long in1 = workOf("10.1/ci1", sourceOfLevel("TAXONOMIC"));
    long in2 = workOf("10.1/ci2", sourceOfLevel("SPECIES"));
    long out = workOf("10.1/co", sourceOfLevel("BROAD"));
    long inSource = jdbc.queryForObject("SELECT source_id FROM work WHERE id = ?", Long.class, in1);
    long inSource2 = jdbc.queryForObject("SELECT source_id FROM work WHERE id = ?", Long.class, in2);
    long c = jdbc.queryForObject("INSERT INTO collection (slug, title) VALUES ('zobodat', 'ZOBODAT') RETURNING id", Long.class);
    try {
      jdbc.update("INSERT INTO collection_source (collection_id, source_id, origin) VALUES (?, ?, 'ADMIN'), (?, ?, 'ADMIN')",
          c, inSource, c, inSource2);
      assertThat(workIds("?collection=zobodat")).containsExactlyInAnyOrder(in1, in2);
      assertThat(workIds("?collection=zobodat&level=SPECIES")).containsExactly(in2);
      assertThat(workIds("?collection=zobodat&source=" + inSource)).containsExactly(in1);
      assertThat(workIds("?collection=")).containsExactlyInAnyOrder(in1, in2, out); // blank: no filter
      JsonNode r = JSON.readTree(get("/api/works?collection=zobodat&facet=level").body());
      assertThat(r.path("total").asInt()).isEqualTo(2);
      assertThat(r.path("facets").path("level").valueStream().map(n -> n.path("value").asString()).toList())
          .containsExactlyInAnyOrder("TAXONOMIC", "SPECIES");
    } finally {
      jdbc.update("DELETE FROM collection");
    }
  }

  /**
   * A collection whose only members are not public (a candidate without a listed work, as a candidate is not harvested):
   * an empty list, not an error.
   */
  @Test
  void collectionOfNonPublicJournalsListsNothing() throws Exception {
    jdbc.update("DELETE FROM source");
    workOf("10.1/cn1", sourceOfLevel("TAXONOMIC")); // a listed work outside the collection
    long candidateSource = sourceOfLevel(null);
    jdbc.update("UPDATE source SET tier = 'CANDIDATE', active = false WHERE id = ?", candidateSource);
    long c = jdbc.queryForObject("INSERT INTO collection (slug, title) VALUES ('hidden', 'Hidden') RETURNING id", Long.class);
    try {
      jdbc.update("INSERT INTO collection_source (collection_id, source_id, origin) VALUES (?, ?, 'ZOBODAT')", c,
          candidateSource);
      HttpResponse<String> r = get("/api/works?collection=hidden&facet=level");
      assertThat(r.statusCode()).isEqualTo(200);
      JsonNode body = JSON.readTree(r.body());
      assertThat(body.path("total").asInt()).isZero();
      assertThat(workIds("?collection=hidden")).isEmpty();
      // no member at all
      jdbc.update("DELETE FROM collection_source WHERE collection_id = ?", c);
      assertThat(get("/api/works?collection=hidden").statusCode()).isEqualTo(200);
      assertThat(workIds("?collection=hidden")).isEmpty();
    } finally {
      jdbc.update("DELETE FROM collection");
    }
  }

  @Test
  void unknownCollection400() throws Exception {
    HttpResponse<String> r = get("/api/works?collection=nope");
    assertThat(r.statusCode()).isEqualTo(400);
    assertThat(r.body()).contains("unknown collection nope");
    assertThat(get("/api/works?collection=NOPE").body()).contains("unknown collection NOPE");
  }

  @Test
  void unmeasuredJournalsWorksListedAndFoundByNone() throws Exception {
    jdbc.update("DELETE FROM source");
    long unmeasured = workOf("10.1/lu", sourceOfLevel(null));
    long none = workOf("10.1/ln", sourceOfLevel("NONE"));
    long t = workOf("10.1/lt2", sourceOfLevel("TAXONOMIC"));
    assertThat(workIds("")).containsExactlyInAnyOrder(unmeasured, none, t);
    assertThat(workIds("?level=none")).containsExactlyInAnyOrder(unmeasured, none);
    assertThat(workIds("?level=NONE&level=TAXONOMIC")).containsExactlyInAnyOrder(unmeasured, none, t);
    JsonNode r = JSON.readTree(get("/api/works?facet=level").body());
    assertThat(r.path("facets").path("level").valueStream()
        .map(n -> n.path("value").asString() + "=" + n.path("count").asLong()).toList())
        .containsExactlyInAnyOrder("=2", "TAXONOMIC=1");
  }

  @Test
  void unknownLevelIs400() throws Exception {
    assertThat(get("/api/works?level=CORE").statusCode()).isEqualTo(400);
    assertThat(get("/api/works?level=GENERAL").statusCode()).isEqualTo(400);
    assertThat(get("/api/works?level=SPECIES&level=GENERAL").statusCode()).isEqualTo(400);
    assertThat(get("/api/sources?level=CORE").statusCode()).isEqualTo(400);
    assertThat(get("/api/works?facet=journalType").statusCode()).isEqualTo(400);
  }

  @Test
  void aQueryOver500CharactersIs400() throws Exception {
    // a very long q would be refused by Elasticsearch (too many clauses): a bad request, not "search is unavailable"
    String words = "beetle ".repeat(72).strip(); // 503 characters
    var r = get("/api/works?q=" + java.net.URLEncoder.encode(words, java.nio.charset.StandardCharsets.UTF_8));
    assertThat(r.statusCode()).isEqualTo(400);
    JsonNode body = JSON.readTree(r.body());
    assertThat(body.path("status").asInt()).isEqualTo(400);
    assertThat(body.path("error").asString()).contains("q").contains("500");
    String max = "a".repeat(500);
    assertThat(get("/api/works?q=" + max).statusCode()).isEqualTo(200);
  }

  @Test
  void limitOver100Is400() throws Exception {
    assertThat(get("/api/works?limit=101").statusCode()).isEqualTo(400);
    assertThat(get("/api/works?limit=0").statusCode()).isEqualTo(400);
    assertThat(get("/api/works?offset=10001").statusCode()).isEqualTo(400);
    assertThat(get("/api/works?limit=100&offset=10000").statusCode()).isEqualTo(200);
  }

  @Test
  void searchReturnsSummariesAndFacets() throws Exception {
    long w = work("10.1/a", "Weevils");
    long ns = nameString("Abies alba");
    jdbc.update("INSERT INTO work_name (work_id, name_string_id, mention_count, body_count, in_title, in_abstract, "
        + "in_heading, only_reference, best_snippet, placement_method, usage_id, taxon_path, salience, main_subject) "
        + "VALUES (?, ?, 1, 1, true, false, false, false, 's', 'MATCH', 'U1', '{U1,R}', 0.9, true)", w, ns);
    jdbc.update("UPDATE work SET codes = '{ZOOLOGICAL}' WHERE id = ?", w);
    JsonNode r = JSON.readTree(get("/api/works?facet=code&facet=year&taxon=R").body());
    assertThat(r.path("total").asLong()).isEqualTo(1);
    assertThat(r.path("limit").asInt()).isEqualTo(20);
    JsonNode s = r.path("results").get(0);
    assertThat(s.path("id").asLong()).isEqualTo(w);
    assertThat(s.path("authorCount").asInt()).isEqualTo(4);
    assertThat(s.path("authors")).hasSize(3);
    assertThat(s.path("mainNames").get(0).path("name").asString()).isEqualTo("Abies alba");
    assertThat(s.path("mainNames").get(0).path("usageId").asString()).isEqualTo("U1");
    assertThat(r.path("facets").path("code").get(0).path("value").asString()).isEqualTo("ZOOLOGICAL");
    assertThat(r.path("facets").path("year").get(0).path("count").asLong()).isEqualTo(1);
  }

  @Test
  void searchSummaryCarriesRankActsPagesAndGroups() throws Exception {
    long w = work("10.1/rk", "Ranks");
    jdbc.update("UPDATE work SET volume='1297', issue='3', pages='311-337', taxgroups='{Eukaryotes,Plants}' WHERE id = ?", w);
    long ns = nameString("Abies alba");
    jdbc.update("INSERT INTO work_name (work_id, name_string_id, mention_count, body_count, in_title, in_abstract, "
        + "in_heading, only_reference, act_types, best_snippet, placement_method, usage_id, taxon_path, salience, "
        + "main_subject) VALUES (?, ?, 1, 1, true, false, false, false, '{SP_NOV}', 's', 'MATCH', 'U1', '{U1,R}', "
        + "0.9, true)", w, ns);
    jdbc.update("INSERT INTO xr_release (key, alias, current) VALUES (1, 'x', true) ON CONFLICT DO NOTHING");
    jdbc.update("INSERT INTO name_match (name_string_id, hint_key, release_key, match_type, usage_id, usage_rank) "
        + "VALUES (?, '', 1, 'EXACT', 'U1', 'species')", ns);
    JsonNode s = JSON.readTree(get("/api/works").body()).path("results").get(0);
    assertThat(s.path("volume").asString()).isEqualTo("1297");
    assertThat(s.path("issue").asString()).isEqualTo("3");
    assertThat(s.path("pages").asString()).isEqualTo("311-337");
    assertThat(s.path("taxgroups").toString()).isEqualTo("[\"Eukaryotes\",\"Plants\"]");
    JsonNode n = s.path("mainNames").get(0);
    assertThat(n.path("rank").asString()).isEqualTo("species");
    assertThat(n.path("kind").asString()).isEqualTo("SCIENTIFIC");
    assertThat(n.path("usageRank").asString()).isEqualTo("species");
    assertThat(n.path("actTypes").get(0).asString()).isEqualTo("SP_NOV");
  }

  @Test
  void theNewestFullTextRowIsServed() throws Exception {
    long w = work("10.1/routes", "Two routes");
    String sha = blobs.put(FinderJson.mapper().writeValueAsBytes(
        new Document("d", null, List.of(new Block("b1", BlockType.PARAGRAPH, 0, "Open text", List.of(), List.of())), Map.of())));
    jdbc.update("UPDATE work SET names_doc_sha = ? WHERE id = ?", sha, w);
    // an older closed route (lower id), then a later open one: the later one is the work's full text
    jdbc.update("INSERT INTO content (work_id, route, kind, license, retained, doc_sha256, fetched_at) "
        + "VALUES (?, 'PMC', 'JATS', 'other', false, 'closed', now() - interval '1 day')", w);
    jdbc.update("INSERT INTO content (work_id, route, kind, license, retained, doc_sha256, fetched_at) "
        + "VALUES (?, 'PENSOFT', 'TAXPUB', 'CC-BY-4.0', true, ?, now())", w, sha);
    jdbc.update("INSERT INTO content (work_id, route, kind, license, retained, doc_sha256, fetched_at) "
        + "VALUES (?, 'ABSTRACT', 'ABSTRACT', null, true, 'abs', now() + interval '1 minute')", w);
    JsonNode d = JSON.readTree(get("/api/works/" + w).body());
    assertThat(d.path("retained").asBoolean()).isTrue();
    assertThat(d.path("licence").asString()).isEqualTo("CC-BY-4.0");
    assertThat(d.path("text").get(0).path("text").asString()).isEqualTo("Open text");
  }

  @Test
  void closedWorkHasNoText() throws Exception {
    long w = work("10.1/closed", "Closed");
    // retained = false: the blob may exist (it must not be served) or not
    String sha = blobs.put(FinderJson.mapper().writeValueAsBytes(
        new Document("d", null, List.of(new Block("b1", BlockType.PARAGRAPH, 0, "Secret text", List.of(), List.of())), Map.of())));
    content(w, false, sha);
    JsonNode d = JSON.readTree(get("/api/works/" + w).body());
    assertThat(d.path("retained").asBoolean()).isFalse();
    assertThat(d.has("text")).isTrue();
    assertThat(d.path("text").isNull()).isTrue();
    assertThat(d.path("abstract").asString()).isEqualTo("An abstract");
    assertThat(get("/api/works/999999").statusCode()).isEqualTo(404);
    jdbc.update("UPDATE work SET state = 'DISCOVERED' WHERE id = ?", w);
    assertThat(get("/api/works/" + w).statusCode()).isEqualTo(404);
  }

  @Test
  void crossrefJatsAbstractWinsOverTheOpenAlexAbstract() throws Exception {
    long w = work("10.1/jats", "Crossref only");
    jdbc.update("UPDATE work SET abstract = NULL, abstract_jats = ? WHERE id = ?",
        "<jats:title>Abstract</jats:title><jats:p>Two species of <jats:italic>Kalanchoe</jats:italic>.</jats:p>"
            + "<jats:p>Second.</jats:p>", w);
    assertThat(JSON.readTree(get("/api/works/" + w).body()).path("abstract").asString())
        .isEqualTo("Two species of Kalanchoe.\n\nSecond.");
    // the JATS abstract wins, as in the finder; the OpenAlex one only stands in for a missing or empty JATS abstract
    jdbc.update("UPDATE work SET abstract = 'From OpenAlex' WHERE id = ?", w);
    assertThat(JSON.readTree(get("/api/works/" + w).body()).path("abstract").asString())
        .isEqualTo("Two species of Kalanchoe.\n\nSecond.");
    jdbc.update("UPDATE work SET abstract_jats = '<jats:p> </jats:p>' WHERE id = ?", w);
    assertThat(JSON.readTree(get("/api/works/" + w).body()).path("abstract").asString()).isEqualTo("From OpenAlex");
  }

  void mention(long work, long nameString, String block, String type, int start, String verbatim, String snippet) {
    jdbc.update("INSERT INTO mention (work_id, name_string_id, block_id, block_type, start_cp, end_cp, verbatim, "
        + "confidence, snippet) VALUES (?, ?, ?, ?, ?, ?, ?, 0.9, ?)",
        work, nameString, block, type, start, start + verbatim.codePointCount(0, verbatim.length()), verbatim, snippet);
  }

  void workName(long work, long nameString, float salience) {
    jdbc.update("INSERT INTO work_name (work_id, name_string_id, mention_count, body_count, in_title, in_abstract, "
        + "in_heading, only_reference, best_snippet, placement_method, salience, main_subject) "
        + "VALUES (?, ?, 1, 1, false, false, false, false, 'best', 'NONE', ?, false)", work, nameString, salience);
  }

  @Test
  void abstractMentionsAndBodySnippetsForAClosedWork() throws Exception {
    long w = work("10.1/abs", "Closed with abstract");
    jdbc.update("UPDATE work SET abstract = 'Abies alba and Picea abies sp. nov. grow here. Abies alba again.' WHERE id = ?", w);
    long abies = nameString("Abies alba");
    long picea = nameString("Picea abies");
    long pinus = nameString("Pinus nigra");
    workName(w, abies, 0.9f);
    workName(w, picea, 0.5f);
    workName(w, pinus, 0.2f);
    // the abstract in two blocks of the finder's document: b10 comes after b2
    mention(w, abies, "b10", "ABSTRACT", 0, "Abies alba", "x");
    mention(w, abies, "b2", "ABSTRACT", 0, "Abies alba", "x");
    mention(w, picea, "b2", "ABSTRACT", 15, "Picea abies", "x");
    jdbc.update("UPDATE mention SET act_type = 'SP_NOV' WHERE name_string_id = ?", picea);
    // body: a table cell before a paragraph, a reference only for Pinus
    mention(w, abies, "b20", "TABLE_CELL", 0, "Abies alba", "Abies alba 12");
    mention(w, abies, "b30", "PARAGRAPH", 4, "Abies alba", "The Abies alba stands were sampled.");
    mention(w, pinus, "b90", "REFERENCE", 0, "Pinus nigra", "Smith (2001) Pinus nigra.");

    JsonNode d = JSON.readTree(get("/api/works/" + w).body());
    JsonNode am = d.path("abstractMentions");
    assertThat(am).hasSize(3);
    assertThat(am.get(0).path("startCp").asInt()).isEqualTo(0);
    assertThat(am.get(0).path("nameId").asLong()).isEqualTo(abies);
    assertThat(am.get(1).path("startCp").asInt()).isEqualTo(15);
    assertThat(am.get(1).path("nameId").asLong()).isEqualTo(picea);
    assertThat(am.get(2).path("startCp").asInt()).isEqualTo(47);
    JsonNode acts = d.path("abstractActs");
    assertThat(acts).hasSize(1);
    assertThat(acts.get(0).path("startCp").asInt()).isEqualTo(27);
    assertThat(acts.get(0).path("endCp").asInt()).isEqualTo(35);
    assertThat(acts.get(0).path("actType").asString()).isEqualTo("SP_NOV");
    assertThat(acts.get(0).path("mentionId").asLong()).isEqualTo(am.get(1).path("id").asLong());

    JsonNode sn = d.path("snippets");
    assertThat(sn).hasSize(1);
    assertThat(sn.get(0).path("nameId").asLong()).isEqualTo(abies);
    assertThat(sn.get(0).path("blockType").asString()).isEqualTo("PARAGRAPH");
    assertThat(sn.get(0).path("text").asString()).isEqualTo("The Abies alba stands were sampled.");
    assertThat(sn.get(0).path("mentions").get(0).path("startCp").asInt()).isEqualTo(4);
    assertThat(sn.get(0).path("mentions").get(0).path("endCp").asInt()).isEqualTo(14);
  }

  @Test
  void searchCoversAnAbstractThatIsOnlyCrossrefJats() throws Exception {
    long w = work("10.1/fts", "Crossref only");
    jdbc.update("UPDATE work SET abstract = NULL, abstract_jats = ? WHERE id = ?",
        "<jats:title>Abstract</jats:title><jats:p>Named for <jats:italic>humbertii</jats:italic> under "
            + "CO<jats:sub>2</jats:sub> &amp; light.</jats:p><jats:p>Second</jats:p>", w);
    work("10.1/other", "Other");
    for (String q : List.of("humbertii", "CO2", "light second")) {
      JsonNode page = JSON.readTree(get("/api/works?q=" + java.net.URLEncoder.encode(q, java.nio.charset.StandardCharsets.UTF_8)).body());
      assertThat(page.path("total").asInt()).as(q).isEqualTo(1);
      assertThat(page.path("results").get(0).path("id").asLong()).as(q).isEqualTo(w);
    }
    // markup and entity names are not words of the abstract
    assertThat(JSON.readTree(get("/api/works?q=italic").body()).path("total").asInt()).isZero();
    assertThat(JSON.readTree(get("/api/works?q=amp").body()).path("total").asInt()).isZero();
  }

  @Test
  void titleMentionsServedForClosedWork() throws Exception {
    long w = work("10.1/closed", "Revision of Syntelia");
    long ns = nameString("Syntelia");
    jdbc.update("INSERT INTO mention (work_id, name_string_id, block_id, block_type, start_cp, end_cp, verbatim, "
        + "confidence, snippet) VALUES (?, ?, 't', 'TITLE', 12, 20, 'Syntelia', 0.9, 's')", w, ns);
    JsonNode s = JSON.readTree(get("/api/works").body()).path("results").get(0);
    JsonNode tm = s.path("titleMentions").get(0);
    assertThat(tm.path("startCp").asInt()).isEqualTo(12);
    assertThat(tm.path("endCp").asInt()).isEqualTo(20);
    assertThat(tm.path("nameId").asLong()).isEqualTo(ns);
    JsonNode d = JSON.readTree(get("/api/works/" + w).body());
    assertThat(d.path("titleMentions").get(0).path("startCp").asInt()).isEqualTo(12);
    assertThat(d.path("titleMentions").get(0).path("endCp").asInt()).isEqualTo(20);
    assertThat(d.path("titleMentions").get(0).path("nameId").asLong()).isEqualTo(ns);
    assertThat(d.path("text").isNull()).isTrue();
  }

  @Test
  void openWorkTextSpansMatchMentions() throws Exception {
    long w = work("10.1/open", "Open");
    String text = "Fig. 𝔄 shows Abies alba (L.) Mill. in the field";
    int start = text.codePointCount(0, text.indexOf("Abies"));
    int end = start + "Abies alba (L.) Mill.".codePointCount(0, "Abies alba (L.) Mill.".length());
    Document doc = new Document("d", "en", List.of(
        new Block("b0", BlockType.HEADING, 1, "Intro", List.of(), List.of("Intro")),
        new Block("b1", BlockType.PARAGRAPH, 0, text, List.of(), List.of("Intro"))), Map.of());
    String docSha = blobs.put(FinderJson.mapper().writeValueAsBytes(doc));
    content(w, true, docSha);
    jdbc.update("UPDATE work SET names_doc_sha = ? WHERE id = ?", docSha, w);
    long ns = nameString("Abies alba");
    jdbc.update("INSERT INTO mention (work_id, name_string_id, block_id, block_type, start_cp, end_cp, verbatim, "
        + "confidence, snippet) VALUES (?, ?, 'b1', 'PARAGRAPH', ?, ?, 'Abies alba (L.) Mill.', 0.9, 's')",
        w, ns, start, end);
    jdbc.update("INSERT INTO work_name (work_id, name_string_id, mention_count, body_count, in_title, in_abstract, "
        + "in_heading, only_reference, best_snippet, placement_method, usage_id, taxon_path, salience, main_subject) "
        + "VALUES (?, ?, 1, 1, false, false, false, false, 's', 'MATCH', 'U1', '{U1,R}', 0.9, true)", w, ns);
    jdbc.update("INSERT INTO classification_context (work_id, local_id, verbatim, ranks, scope, block_id) "
        + "VALUES (?, 'c1', 'Fam. Pinaceae', '{\"family\":\"Pinaceae\"}', 'BLOCK', 'b1')", w);
    jdbc.update("INSERT INTO xr_release (key, alias, current) VALUES (1, 'XR', true) ON CONFLICT DO NOTHING");
    jdbc.update("INSERT INTO name_match (name_string_id, hint_key, release_key, match_type, usage_id, usage_name, "
        + "usage_rank, usage_status, taxon_path, classification) VALUES (?, '', 1, 'EXACT', 'U1', 'Abies alba', 'species', "
        + "'accepted', '{U1,R}', '[{\"id\":\"R\",\"name\":\"Plantae\",\"rank\":\"kingdom\"},{\"id\":\"F\",\"name\":\"Pinaceae\",\"rank\":\"family\"}]')",
        ns);

    JsonNode d = JSON.readTree(get("/api/works/" + w).body());
    assertThat(d.path("retained").asBoolean()).isTrue();
    assertThat(d.path("licence").asString()).isEqualTo("CC-BY-4.0");
    JsonNode blocks = d.path("text");
    assertThat(blocks).hasSize(2);
    JsonNode b1 = blocks.get(1);
    assertThat(b1.path("id").asString()).isEqualTo("b1");
    assertThat(blocks.get(0).path("mentions")).isEmpty();
    JsonNode m = b1.path("mentions").get(0);
    int s = m.path("startCp").asInt();
    int e = m.path("endCp").asInt();
    String t = b1.path("text").asString();
    int bs = t.offsetByCodePoints(0, s);
    int be = t.offsetByCodePoints(0, e);
    assertThat(t.substring(bs, be)).isEqualTo(m.path("verbatim").asString()).isEqualTo("Abies alba (L.) Mill.");
    assertThat(m.path("nameId").asLong()).isEqualTo(ns);

    JsonNode n = d.path("names").get(0);
    assertThat(n.path("name").asString()).isEqualTo("Abies alba");
    assertThat(n.path("placementMethod").asString()).isEqualTo("MATCH");
    assertThat(n.path("classification")).hasSize(2);
    assertThat(n.path("classification").get(1).path("name").asString()).isEqualTo("Pinaceae");
    assertThat(d.path("contexts").get(0).path("verbatim").asString()).isEqualTo("Fam. Pinaceae");
    assertThat(d.path("authors")).hasSize(4);

    // the content now points at another document than the one the names were found in: no text, no stale spans
    jdbc.update("UPDATE work SET names_doc_sha = 'other' WHERE id = ?", w);
    JsonNode stale = JSON.readTree(get("/api/works/" + w).body());
    assertThat(stale.path("retained").asBoolean()).isTrue();
    assertThat(stale.path("text").isNull()).isTrue();
    assertThat(stale.path("names")).hasSize(1);
  }

  @Test
  void typeMismatchIs400WithBody() throws Exception {
    HttpResponse<String> r = get("/api/works?limit=abc");
    assertThat(r.statusCode()).isEqualTo(400);
    assertThat(JSON.readTree(r.body()).path("status").asInt()).isEqualTo(400);
  }

  private long sourceWithDiscipline(String title, String code) {
    return jdbc.queryForObject("INSERT INTO source (title, tier, origin, subfields, primary_subfield) "
        + "VALUES (?, 'FOLLOWED', 'MANUAL', ARRAY[?]::text[], ?) RETURNING id", Long.class, title, code, code);
  }

  private long workOf(String doi, long source) {
    long w = work(doi, "T " + doi);
    jdbc.update("UPDATE work SET source_id = ? WHERE id = ?", source, w);
    return w;
  }

  private java.util.List<String> dois(String query) throws Exception {
    JsonNode r = JSON.readTree(get("/api/works?" + query).body());
    java.util.List<String> out = new java.util.ArrayList<>();
    r.path("results").forEach(x -> out.add(x.path("doi").asString()));
    return out;
  }

  @Test
  void disciplineAliasFilters() throws Exception {
    long a = sourceWithDiscipline("JA", "1105");
    long b = sourceWithDiscipline("JB", "1109");
    workOf("10.9/da", a);
    workOf("10.9/db", b);
    assertThat(dois("discipline=1105")).containsExactly("10.9/da");
    assertThat(dois("subfield=1105")).containsExactly("10.9/da");
    assertThat(dois("subfield=1105&discipline=1105")).containsExactly("10.9/da");
  }

  @Test
  void retiredSubfieldStillFilters() throws Exception {
    long a = sourceWithDiscipline("JA", "1105");
    workOf("10.9/ra", a);
    jdbc.update("INSERT INTO discipline (code, label, replaced_by, sort_order) VALUES ('1199', 'Old', '1105', 99)");
    try {
      assertThat(dois("subfield=1199")).containsExactly("10.9/ra");
      assertThat(dois("discipline=1199")).containsExactly("10.9/ra");
    } finally {
      jdbc.update("DELETE FROM discipline WHERE code = '1199'");
    }
  }

  @Test
  void conflictingSubfieldAndDisciplineIs400() throws Exception {
    assertThat(get("/api/works?subfield=1105&discipline=1109").statusCode()).isEqualTo(400);
  }

  void ident(long work, String scheme, String value) {
    jdbc.update("INSERT INTO work_identifier (work_id, scheme, value, first_layer) VALUES (?, ?, ?, 'TEST')", work, scheme, value);
  }

  @Test
  void detailListsIdentifiersInOrder() throws Exception {
    long w = work("10.1/ids", "Ids");
    ident(w, "PLAZI", "A1B2C3D4E5F60718293A4B5C6D7E8F90");
    ident(w, "OAI", "oai:example.org:1");
    ident(w, "BLR", "1234567");
    ident(w, "BIODIVERSITY_PMC", "pmc/PMC10768028");
    ident(w, "PMCID", "PMC10768028");
    ident(w, "PMID", "38163000");
    ident(w, "OPENALEX", "W123");
    ident(w, "CROSSREF", "10.1/ids");
    ident(w, "DOI", "10.1/ids");
    JsonNode ids = JSON.readTree(get("/api/works/" + w).body()).path("identifiers");
    assertThat(ids.valueStream().map(n -> n.path("scheme").asString()).toList())
        .containsExactly("DOI", "CROSSREF", "OPENALEX", "PMID", "PMCID", "BIODIVERSITY_PMC", "BLR", "PLAZI");
    assertThat(ids.valueStream().map(n -> n.path("url").asString()).toList()).containsExactly(
        "https://doi.org/10.1/ids", "https://api.crossref.org/works/10.1/ids", "https://openalex.org/works/W123",
        "https://europepmc.org/article/MED/38163000", "https://europepmc.org/articles/PMC10768028",
        "https://biodiversitypmc.sibils.org/pmc/PMC10768028", "https://zenodo.org/records/1234567",
        "https://tb.plazi.org/GgServer/summary/A1B2C3D4E5F60718293A4B5C6D7E8F90");
    assertThat(ids.get(0).path("label").asString()).isEqualTo("DOI");
    assertThat(ids.get(0).path("value").asString()).isEqualTo("10.1/ids");
  }

  @Test
  void hasNamesSelectsWorksWithAScientificName() throws Exception {
    long named = work("10.1/named", "Named");
    long nameless = work("10.1/nameless", "Nameless");
    jdbc.update("UPDATE work SET has_names = true WHERE id = ?", named);
    JsonNode r = JSON.readTree(get("/api/works?hasNames=true&facet=hasNames").body());
    assertThat(r.path("total").asLong()).isEqualTo(1);
    assertThat(r.path("results").get(0).path("id").asLong()).isEqualTo(named);
    assertThat(r.path("facets").path("hasNames").get(0).path("value").asString()).isEqualTo("true");
    JsonNode none = JSON.readTree(get("/api/works?hasNames=false").body());
    assertThat(none.path("results").get(0).path("id").asLong()).isEqualTo(nameless);
    // without the parameter every listed work, named or not
    assertThat(JSON.readTree(get("/api/works").body()).path("total").asLong()).isEqualTo(2);
  }

  @Test
  void hasSpeciesSelectsWorksNamingASpecies() throws Exception {
    long species = work("10.1/species", "Species");
    long genus = work("10.1/genus", "Genus");
    long sp = jdbc.queryForObject("INSERT INTO name_string (name, kind) VALUES ('Aus bus', 'BINOMIAL') RETURNING id", Long.class);
    long ge = jdbc.queryForObject("INSERT INTO name_string (name, kind) VALUES ('Aus', 'UNINOMIAL') RETURNING id", Long.class);
    for (long[] wn : new long[][] {{species, sp}, {genus, ge}}) {
      jdbc.update("INSERT INTO work_name (work_id, name_string_id, mention_count, body_count, in_title, in_abstract, in_heading, "
          + "only_reference, best_snippet, placement_method, salience, main_subject) "
          + "VALUES (?, ?, 1, 0, true, false, false, false, 's', 'MATCH', 0.5, true)", wn[0], wn[1]);
    }
    JsonNode r = JSON.readTree(get("/api/works?hasSpecies=true").body());
    assertThat(r.path("total").asLong()).isEqualTo(1);
    assertThat(r.path("results").get(0).path("id").asLong()).isEqualTo(species);
    JsonNode none = JSON.readTree(get("/api/works?hasSpecies=false").body());
    assertThat(none.path("results").get(0).path("id").asLong()).isEqualTo(genus);
  }

  @Test
  void identifierSearchFindsByPmcid() throws Exception {
    long a = work("10.1/a", "A");
    long b = work("10.1/b", "B");
    ident(a, "PMCID", "PMC10768028");
    ident(b, "PMCID", "PMC1");
    JsonNode r = JSON.readTree(get("/api/works?identifier=PMCID:10768028").body());
    assertThat(r.path("total").asLong()).isEqualTo(1);
    assertThat(r.path("results").get(0).path("id").asLong()).isEqualTo(a);
    assertThat(JSON.readTree(get("/api/works?identifier=pmcid:PMC10768028&hasActs=false").body()).path("total").asLong())
        .isEqualTo(1);
    assertThat(JSON.readTree(get("/api/works?identifier=PMCID:PMC10768028&yearTo=2000").body()).path("total").asLong())
        .isZero();
    // unlisted works are never found
    jdbc.update("UPDATE work SET state = 'MATCHED' WHERE id = ?", a);
    assertThat(JSON.readTree(get("/api/works?identifier=PMCID:PMC10768028").body()).path("total").asLong()).isZero();
  }

  @Test
  void identifierSearchSplitsAtFirstColon() throws Exception {
    String sici = "10.1002/(SICI)1097-4571(199806)49:7<627::AID-ASI4>3.0.CO;2-X";
    long w = work(sici, "Review Focus 1");
    ident(w, "DOI", sici.toLowerCase());
    String q = java.net.URLEncoder.encode("DOI:" + sici, java.nio.charset.StandardCharsets.UTF_8);
    JsonNode r = JSON.readTree(get("/api/works?identifier=" + q).body());
    assertThat(r.path("total").asLong()).isEqualTo(1);
    assertThat(r.path("results").get(0).path("id").asLong()).isEqualTo(w);
  }

  @Test
  void unknownSchemeIs400() throws Exception {
    assertThat(get("/api/works?identifier=NOPE:1").statusCode()).isEqualTo(400);
    assertThat(get("/api/works?identifier=PMCID:abc").statusCode()).isEqualTo(400);
    assertThat(get("/api/works?identifier=nocolon").statusCode()).isEqualTo(400);
    assertThat(get("/api/works?identifier=ISSN:1234-5679").statusCode()).isEqualTo(400);
  }

  @Test
  void extraSchemeRowsAreListed() throws Exception {
    long w = work("10.1/x", "X");
    ident(w, "TESTDB", "42");
    ident(w, "UNREGISTERED", "7");
    JsonNode ids = JSON.readTree(get("/api/works/" + w).body()).path("identifiers");
    assertThat(ids.valueStream().filter(n -> n.path("scheme").asString().equals("TESTDB")).findFirst().orElseThrow()
        .path("url").asString()).isEqualTo("https://testdb.example/42");
    assertThat(JSON.readTree(get("/api/works?identifier=TESTDB:42").body()).path("total").asLong()).isEqualTo(1);
  }

  /** One work_name with explicit parts; taxon path is {U1, MI}. */
  long partsWork(String doi, boolean title, boolean abs, boolean heading, int body, boolean ref, boolean main) {
    long w = work(doi, "T " + doi);
    long ns = nameString("Name " + doi);
    jdbc.update("INSERT INTO work_name (work_id, name_string_id, mention_count, body_count, in_title, in_abstract, "
        + "in_heading, only_reference, best_snippet, placement_method, usage_id, taxon_path, salience, main_subject) "
        + "VALUES (?, ?, 1, ?, ?, ?, ?, ?, 's', 'MATCH', 'U1', '{U1,MI}', 0.9, ?)", w, ns, body, title, abs, heading, ref, main);
    return w;
  }

  List<String> sortedDois(String path) throws Exception {
    return JSON.readTree(get(path).body()).path("results").valueStream().map(n -> n.path("doi").asString()).sorted().toList();
  }

  @Test
  void taxonTitleOrAbstract() throws Exception {
    partsWork("10.9/body", false, false, false, 4, false, true);
    partsWork("10.9/abs", false, true, false, 0, false, true);
    partsWork("10.9/title", true, false, false, 0, false, true);
    assertThat(sortedDois("/api/works?taxon=MI&mentionedIn=TITLE&mentionedIn=ABSTRACT")).containsExactly("10.9/abs", "10.9/title");
    assertThat(sortedDois("/api/works?taxon=MI")).hasSize(3);
    // the facet: each part as its own filter, the request's mentionedIn ignored, all three parts in a fixed order
    JsonNode facet = JSON.readTree(get("/api/works?taxon=MI&mentionedIn=TITLE&facet=mentionedIn").body()).at("/facets/mentionedIn");
    assertThat(facet.valueStream().map(n -> n.path("value").asString() + "=" + n.path("count").asLong()).toList())
        .containsExactly("TITLE=1", "ABSTRACT=1", "BODY=1");
    assertThat(sortedDois("/api/works?name=" + jdbc.queryForObject("SELECT name_string_id FROM work_name wn JOIN work w ON w.id = wn.work_id WHERE w.doi = '10.9/title'", Long.class)
        + "&mentionedIn=ABSTRACT")).isEmpty();
  }

  @Test
  void bodyIncludesHeadings() throws Exception {
    partsWork("10.9/text", false, false, false, 2, false, true);
    partsWork("10.9/heading", false, false, true, 0, false, true);
    partsWork("10.9/none", true, false, false, 0, false, true);
    assertThat(sortedDois("/api/works?mentionedIn=BODY")).containsExactly("10.9/heading", "10.9/text");
  }

  @Test
  void referencesNeverCount() throws Exception {
    partsWork("10.9/ref", true, true, true, 3, true, false);
    assertThat(sortedDois("/api/works?mentionedIn=TITLE")).isEmpty();
    assertThat(sortedDois("/api/works?taxon=MI&mentionedIn=BODY")).isEmpty();
  }

  @Test
  void withMainSubjectOnly() throws Exception {
    partsWork("10.9/main", true, false, false, 0, false, true);
    partsWork("10.9/minor", true, false, false, 0, false, false);
    assertThat(sortedDois("/api/works?mentionedIn=TITLE")).containsExactly("10.9/main", "10.9/minor");
    assertThat(sortedDois("/api/works?mentionedIn=TITLE&mainSubjectOnly=true")).containsExactly("10.9/main");
  }

  @Test
  void badValueIs400() throws Exception {
    assertThat(get("/api/works?mentionedIn=TITEL").statusCode()).isEqualTo(400);
    assertThat(get("/api/works?mentionedIn=TITLE&mentionedIn=title").statusCode()).isEqualTo(400);
    assertThat(get("/api/works?mentionedIn=TITLE&mentionedIn=TITLE").statusCode()).isEqualTo(200);
  }

  @Test
  void nameDetailHasFlags() throws Exception {
    long w = partsWork("10.9/flags", true, false, true, 5, false, true);
    JsonNode n = JSON.readTree(get("/api/works/" + w).body()).path("names").get(0);
    assertThat(n.path("inTitle").asBoolean()).isTrue();
    assertThat(n.path("inAbstract").asBoolean()).isFalse();
    assertThat(n.path("inHeading").asBoolean()).isTrue();
    assertThat(n.path("bodyCount").asInt()).isEqualTo(5);
  }

  @Test
  void emptyMentionedInMeansAnywhere() throws Exception {
    partsWork("10.9/e", false, false, false, 1, false, true);
    assertThat(sortedDois("/api/works?mentionedIn=")).containsExactly("10.9/e");
  }

  long languageWork(String doi, String title, String language) {
    long id = work(doi, title);
    jdbc.update("UPDATE work SET language = ? WHERE id = ?", language, id);
    return id;
  }

  @Test
  void languageFilterAndFacet() throws Exception {
    languageWork("10.9/zh", "Zh", "zh");
    languageWork("10.9/ja", "Ja", "ja");
    languageWork("10.9/en", "En", "en");
    languageWork("10.9/none", "None", null);
    JsonNode r = JSON.readTree(get("/api/works?language=zh&language=ja&facet=language").body());
    assertThat(r.path("total").asInt()).isEqualTo(2);
    assertThat(r.at("/facets/language")).hasSize(2);
    JsonNode all = JSON.readTree(get("/api/works?facet=language").body());
    assertThat(all.path("total").asInt()).isEqualTo(4);
    assertThat(all.at("/facets/language")).hasSize(4);
    boolean undecided = false;
    for (JsonNode f : all.at("/facets/language")) {
      undecided |= f.path("value").asString().isEmpty() && f.path("count").asInt() == 1;
    }
    assertThat(undecided).isTrue();
    assertThat(JSON.readTree(get("/api/works?language=none").body()).path("total").asInt()).isEqualTo(1);
    assertThat(JSON.readTree(get("/api/works?language=zh").body()).at("/results/0/language").asString()).isEqualTo("zh");
  }

  @Test
  void taxgroupNoneSelectsWorksWithoutAGroupAndTheFacetCountsThem() throws Exception {
    long insects = partsWork("10.9/insects", true, false, false, 0, false, true);
    jdbc.update("UPDATE work SET taxgroups = '{Animals,Insects}' WHERE id = ?", insects);
    partsWork("10.9/title", true, false, false, 0, false, false);
    partsWork("10.9/body", false, false, false, 2, false, false);
    assertThat(sortedDois("/api/works?taxgroup=none")).containsExactly("10.9/body", "10.9/title");
    assertThat(sortedDois("/api/works?taxgroup=NONE")).containsExactly("10.9/body", "10.9/title");
    // no group of the main subjects, and a name in the title: the part is tested on any name, not on a group's
    assertThat(sortedDois("/api/works?taxgroup=none&mentionedIn=TITLE")).containsExactly("10.9/title");
    JsonNode facet = JSON.readTree(get("/api/works?facet=taxgroup").body()).at("/facets/taxgroup");
    assertThat(facet.valueStream().map(n -> n.path("value").asString() + "=" + n.path("count").asLong()).sorted().toList())
        .containsExactly("=2", "Animals=1", "Insects=1");
    JsonNode titleFacet = JSON.readTree(get("/api/works?taxgroup=none&mentionedIn=TITLE&facet=mentionedIn").body())
        .at("/facets/mentionedIn");
    assertThat(titleFacet.valueStream().map(n -> n.path("value").asString() + "=" + n.path("count").asLong()).toList())
        .containsExactly("TITLE=1", "ABSTRACT=0", "BODY=1");
  }

  @Test
  void languageAliasesNormalised() throws Exception {
    languageWork("10.9/zh", "Zh", "zh");
    languageWork("10.9/en", "En", "en");
    assertThat(JSON.readTree(get("/api/works?language=chi").body()).path("total").asInt()).isEqualTo(1);
    assertThat(JSON.readTree(get("/api/works?language=ZH").body()).path("total").asInt()).isEqualTo(1);
    assertThat(get("/api/works?language=xx-not-a-language").statusCode()).isEqualTo(400);
  }

  @Test
  void detailTitlesLabelled() throws Exception {
    long w = languageWork("10.9/d", "Machine title source", "zh");
    jdbc.update("UPDATE work SET language_source = 'DECLARED', title_lang = 'zh', abstract_lang = 'zh' WHERE id = ?", w);
    jdbc.update("INSERT INTO work_text (work_id, field, lang, kind, text, source) VALUES "
        + "(?, 'TITLE', 'zh', 'ORIGINAL', '原标题', 'MAGTECH')", w);
    jdbc.update("INSERT INTO work_text (work_id, field, lang, kind, text, source, model) VALUES "
        + "(?, 'TITLE', 'en', 'MACHINE', 'Original title', 'TRANSLATE', 'libretranslate-1.6')", w);
    jdbc.update("INSERT INTO work_text (work_id, field, lang, kind, text, source) VALUES "
        + "(?, 'ABSTRACT', 'en', 'PARALLEL', 'English abstract', 'MAGTECH')", w);
    JsonNode d = JSON.readTree(get("/api/works/" + w).body());
    assertThat(d.path("language").asString()).isEqualTo("zh");
    assertThat(d.path("languageSource").asString()).isEqualTo("DECLARED");
    assertThat(d.path("titleLang").asString()).isEqualTo("zh");
    assertThat(d.path("abstractLang").asString()).isEqualTo("zh");
    assertThat(d.path("titles")).hasSize(2);
    assertThat(d.at("/titles/0/kind").asString()).isEqualTo("ORIGINAL");
    assertThat(d.at("/titles/0/text").asString()).isEqualTo("原标题");
    assertThat(d.at("/titles/1/kind").asString()).isEqualTo("MACHINE");
    assertThat(d.at("/titles/1/model").asString()).isEqualTo("libretranslate-1.6");
    assertThat(d.at("/abstracts/0/kind").asString()).isEqualTo("PARALLEL");
    assertThat(d.at("/abstracts/0/lang").asString()).isEqualTo("en");
    JsonNode plain = JSON.readTree(get("/api/works/" + work("10.9/plain", "Plain")).body());
    assertThat(plain.path("titles")).isEmpty();
    assertThat(plain.path("abstracts")).isEmpty();
  }

  @Test
  void summaryCarriesEnglishTitle() throws Exception {
    long w = languageWork("10.9/s", "中文标题", "zh");
    jdbc.update("UPDATE work SET title_lang = 'zh', title_en = 'English title', title_en_kind = 'MACHINE' WHERE id = ?", w);
    JsonNode r = JSON.readTree(get("/api/works").body());
    assertThat(r.at("/results/0/language").asString()).isEqualTo("zh");
    assertThat(r.at("/results/0/titleLang").asString()).isEqualTo("zh");
    assertThat(r.at("/results/0/titleEn").asString()).isEqualTo("English title");
    assertThat(r.at("/results/0/titleEnKind").asString()).isEqualTo("MACHINE");
  }

  @Test
  void workDetailCarriesProvenance() throws Exception {
    long w = work("10.1/prov", "Provenance");
    jdbc.update("UPDATE work SET meta_layer = 'CROSSREF', abstract_source = 'SCIELO' WHERE id = ?", w);
    ident(w, "DOI", "10.1/prov");
    ident(w, "OPENALEX", "W77");
    jdbc.update("INSERT INTO work_sighting (work_id, layer, first_seen) VALUES (?, 'OPENALEX', '2026-03-02T10:00:00Z')", w);
    jdbc.update("INSERT INTO work_sighting (work_id, layer, first_seen) VALUES (?, 'CROSSREF', '2026-03-01T10:00:00Z')", w);
    jdbc.update("INSERT INTO content (work_id, route, kind, license, retained, source_url) "
        + "VALUES (?, 'PMC', 'JATS', 'CC-BY-4.0', false, 'https://secret.example/closed.xml')", w);
    var res = get("/api/works/" + w);
    JsonNode p = JSON.readTree(res.body()).path("provenance");
    assertThat(p.path("layers")).hasSize(2);
    assertThat(p.at("/layers/0/layer").asString()).isEqualTo("CROSSREF");
    assertThat(p.at("/layers/0/label").asString()).isEqualTo("Crossref");
    assertThat(p.at("/layers/0/firstSeen").asString()).startsWith("2026-03-01T10:00:00");
    assertThat(p.at("/layers/0/url").asString()).isEqualTo("https://api.crossref.org/works/10.1/prov");
    assertThat(p.at("/layers/0/roles").valueStream().map(JsonNode::asString).toList()).containsExactly("metadata");
    assertThat(p.at("/layers/1/layer").asString()).isEqualTo("OPENALEX");
    assertThat(p.at("/layers/1/url").asString()).isEqualTo("https://openalex.org/works/W77");
    assertThat(p.at("/layers/1/roles")).isEmpty();
    assertThat(p.path("abstract").asString()).isEqualTo("SciELO");
    assertThat(p.path("fulltext").asString()).isEqualTo("PMC");
    assertThat(res.body()).doesNotContain("secret.example");
  }

  @Test
  void workWithoutSightingsHasNoLayers() throws Exception {
    long w = work("10.1/legacy", "Legacy");
    JsonNode p = JSON.readTree(get("/api/works/" + w).body()).path("provenance");
    assertThat(p.path("layers")).isEmpty();
    assertThat(p.path("layers").isArray()).isTrue();
    assertThat(p.path("fulltext").isNull() || p.path("fulltext").isMissingNode()).isTrue();
  }

  private JsonNode provenance(long w) throws Exception {
    return JSON.readTree(get("/api/works/" + w).body()).path("provenance");
  }

  private List<String> roles(JsonNode p, String layer) {
    for (JsonNode l : p.path("layers")) {
      if (l.path("layer").asString().equals(layer)) {
        return l.path("roles").valueStream().map(JsonNode::asString).toList();
      }
    }
    throw new AssertionError("no line for " + layer);
  }

  @Test
  void abstractRoleFollowsTheJatsAbstractTheDetailShows() throws Exception {
    long w = work("10.1/jats", "Jats");
    jdbc.update("UPDATE work SET abstract_jats = '<jats:p>From Crossref</jats:p>', abstract_jats_source = 'CROSSREF', "
        + "abstract = 'From OpenAlex', abstract_source = 'OPENALEX_INVERTED' WHERE id = ?", w);
    jdbc.update("INSERT INTO work_sighting (work_id, layer) VALUES (?, 'CROSSREF'), (?, 'OPENALEX')", w, w);
    JsonNode detail = JSON.readTree(get("/api/works/" + w).body());
    assertThat(detail.path("abstract").asString()).isEqualTo("From Crossref");
    assertThat(roles(detail.path("provenance"), "CROSSREF")).containsExactly("abstract");
    assertThat(roles(detail.path("provenance"), "OPENALEX")).isEmpty();
  }

  @Test
  void abstractRoleFollowsThePlainSourceWhenAFeedJatsIsHidden() throws Exception {
    long w = work("10.1/feedjats", "Feed jats");
    jdbc.update("UPDATE work SET abstract_jats = '<jats:p>Teaser</jats:p>', abstract_jats_source = 'FEED', "
        + "abstract = 'From OpenAlex', abstract_source = 'OPENALEX_INVERTED' WHERE id = ?", w);
    jdbc.update("INSERT INTO work_sighting (work_id, layer) VALUES (?, 'FEED'), (?, 'OPENALEX')", w, w);
    JsonNode detail = JSON.readTree(get("/api/works/" + w).body());
    assertThat(detail.path("abstract").asString()).isEqualTo("From OpenAlex");
    assertThat(roles(detail.path("provenance"), "OPENALEX")).containsExactly("abstract");
    assertThat(roles(detail.path("provenance"), "FEED")).isEmpty();
  }

  @Test
  void noAbstractNoAbstractRole() throws Exception {
    long w = work("10.1/noabs", "No abstract");
    jdbc.update("UPDATE work SET abstract = '  ', abstract_source = 'OPENALEX_INVERTED', abstract_jats = NULL, "
        + "abstract_jats_source = NULL WHERE id = ?", w);
    jdbc.update("INSERT INTO work_sighting (work_id, layer) VALUES (?, 'OPENALEX')", w);
    JsonNode p = provenance(w);
    assertThat(roles(p, "OPENALEX")).isEmpty();
    assertThat(p.path("abstract").isNull()).isTrue();
  }

  @Test
  void pageSkipsAnIdPostgresNoLongerLists() throws Exception {
    long a = workDated("10.1/ska", "2026-03-03");
    long b = workDated("10.1/skb", "2026-03-02");
    long c = workDated("10.1/skc", "2026-03-01");
    reindex();
    // Postgres changes; the index does not hear of it
    jdbc.update("UPDATE work SET state = 'MATCHED' WHERE id = ?", b);
    HttpResponse<String> r = getStale("/api/works");
    assertThat(r.statusCode()).isEqualTo(200);
    JsonNode page = JSON.readTree(r.body());
    assertThat(page.path("total").asInt()).isEqualTo(3); // Elasticsearch's
    assertThat(page.path("results").valueStream().map(n -> n.path("id").asLong()).toList()).containsExactly(a, c);
  }

  private long workDated(String doi, String date) {
    long id = work(doi, "W " + doi);
    jdbc.update("UPDATE work SET publication_date = ?::date WHERE id = ?", date, id);
    return id;
  }
}

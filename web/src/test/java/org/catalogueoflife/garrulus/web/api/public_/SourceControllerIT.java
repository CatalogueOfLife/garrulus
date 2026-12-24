package org.catalogueoflife.garrulus.web.api.public_;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import org.catalogueoflife.garrulus.web.AbstractPostgresIT;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

class SourceControllerIT extends AbstractPostgresIT {

  static final ObjectMapper JSON = new ObjectMapper();

  @LocalServerPort int port;
  @Autowired JdbcTemplate jdbc;

  @BeforeEach
  void clean() {
    jdbc.update("DELETE FROM collection");
    jdbc.update("DELETE FROM work");
    jdbc.update("DELETE FROM source");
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

  long source(String title, String tier, boolean active, String level) {
    return jdbc.queryForObject("INSERT INTO source (title, tier, origin, active, level, subfields, taxgroups, "
        + "taxgroup_shares, codes, oa_model, country, works_per_year) VALUES (?, ?, 'MANUAL', ?, ?, '{Taxonomy}', "
        + "'{Insects}', '{\"Insects\":0.9}'::jsonb, '{ZOOLOGICAL}', 'DIAMOND', 'DE', 40) RETURNING id",
        Long.class, title, tier, active, level);
  }

  @Test
  void sourcesAreFoundByIssnAndLiterally() throws Exception {
    long zootaxa = source("Zootaxa", "FOLLOWED", true, "TAXONOMIC");
    source("PLOS ONE", "FOLLOWED", true, "BROAD");
    source("100% Beetles", "FOLLOWED", true, "BROAD");
    jdbc.update("UPDATE source SET issn_l = '1175-5326', issns = '{1175-5326,1175-533X}' WHERE id = ?", zootaxa);
    for (String q : new String[] {"1175-5326", "11755326", "1175-533x", "zoot"}) {
      JsonNode r = JSON.readTree(getStale("/api/sources?q=" + q).body());
      assertThat(r.path("total").asInt()).as(q).isEqualTo(1);
      assertThat(r.path("results").get(0).path("id").asLong()).as(q).isEqualTo(zootaxa);
    }
    // % is no wildcard
    assertThat(JSON.readTree(getStale("/api/sources?q=%25").body()).path("total").asInt()).isEqualTo(1);
    assertThat(JSON.readTree(getStale("/api/sources?q=_").body()).path("total").asInt()).isZero();
  }

  @Test
  void sourcesHidesCandidatesAndExcluded() throws Exception {
    long core = source("Zootaxa", "FOLLOWED", true, "TAXONOMIC");
    long broad = source("PLOS ONE", "FOLLOWED", true, "BROAD");
    long cand = source("Candidate J", "CANDIDATE", true, "TAXONOMIC");
    long excl = source("Excluded J", "EXCLUDED", true, "TAXONOMIC");
    long inactive = source("Inactive J", "FOLLOWED", false, "TAXONOMIC");
    JsonNode r = JSON.readTree(get("/api/sources").body());
    assertThat(r.path("total").asInt()).isEqualTo(2);
    assertThat(r.path("results").get(0).path("title").asString()).isEqualTo("PLOS ONE");
    assertThat(r.path("results").get(1).path("title").asString()).isEqualTo("Zootaxa");
    assertThat(r.path("results").get(1).path("taxgroups").get(0).asString()).isEqualTo("Insects");
    assertThat(JSON.readTree(get("/api/sources?tier=CANDIDATE").body()).path("total").asInt()).isEqualTo(2); // no tier parameter: ignored
    assertThat(JSON.readTree(get("/api/sources?level=broad").body()).path("total").asInt()).isEqualTo(1);
    assertThat(JSON.readTree(get("/api/sources?q=zoo").body()).path("total").asInt()).isEqualTo(1);
    assertThat(get("/api/sources/" + core).statusCode()).isEqualTo(200);
    assertThat(get("/api/sources/" + broad).statusCode()).isEqualTo(200);
    assertThat(get("/api/sources/" + cand).statusCode()).isEqualTo(404);
    assertThat(get("/api/sources/" + excl).statusCode()).isEqualTo(404);
    assertThat(get("/api/sources/" + inactive).statusCode()).isEqualTo(404);
  }

  @Test
  void sourceDetailListsItsCollectionsByTitle() throws Exception {
    long z = collection("zobodat", "ZOBODAT");
    long sp = collection("springer-com", "springer.com");
    collection("other", "Other");
    long in = source("In", "FOLLOWED", true, "TAXONOMIC");
    long out = source("Out", "FOLLOWED", true, "TAXONOMIC");
    jdbc.update("INSERT INTO collection_source (collection_id, source_id, origin) VALUES (?, ?, 'ADMIN'), (?, ?, 'ADMIN')", z, in, sp, in);
    JsonNode cs = JSON.readTree(get("/api/sources/" + in).body()).path("collections");
    assertThat(cs.valueStream().map(c -> c.path("slug").asString()).toList()).containsExactly("springer-com", "zobodat");
    assertThat(cs.get(1).path("title").asString()).isEqualTo("ZOBODAT");
    JsonNode none = JSON.readTree(get("/api/sources/" + out).body()).path("collections");
    assertThat(none.isArray()).isTrue();
    assertThat(none).isEmpty();
  }

  long collection(String slug, String title) {
    return jdbc.queryForObject("INSERT INTO collection (slug, kind, title) VALUES (?, 'CURATED', ?) RETURNING id", Long.class, slug, title);
  }

  @Test
  void sourceDetailHasCategorisationAndTenRecentWorks() throws Exception {
    long s = source("Zootaxa", "FOLLOWED", true, "TAXONOMIC");
    for (int i = 0; i < 12; i++) {
      jdbc.update("INSERT INTO work (doi, title, year, publication_date, state, origin, source_id, text_level) "
          + "VALUES (?, ?, 2024, ?::date, 'INDEXED', 'LIVE', ?, 'ABSTRACT_ONLY')",
          "10.1/" + i, "Work " + i, "2024-01-" + String.format("%02d", i + 1), s);
    }
    jdbc.update("INSERT INTO work (doi, title, year, state, origin, source_id) VALUES ('10.1/c', 'cand', 2024, 'MATCHED', 'LIVE', ?)", s);
    JsonNode r = JSON.readTree(get("/api/sources/" + s).body());
    assertThat(r.path("title").asString()).isEqualTo("Zootaxa");
    assertThat(r.path("level").asString()).isEqualTo("TAXONOMIC");
    assertThat(r.has("tier")).isFalse();
    assertThat(r.has("journalType")).isFalse();
    assertThat(r.path("oaModel").asString()).isEqualTo("DIAMOND");
    assertThat(r.path("taxgroupShares").path("Insects").asDouble()).isEqualTo(0.9);
    assertThat(r.path("worksPerYear").asInt()).isEqualTo(40);
    assertThat(r.path("years")).hasSize(1);
    assertThat(r.path("years").get(0).path("year").asInt()).isEqualTo(2024);
    assertThat(r.path("years").get(0).path("works").asInt()).isEqualTo(12);
    assertThat(r.path("recentWorks")).hasSize(10);
    assertThat(r.path("recentWorks").get(0).path("title").asString()).isEqualTo("Work 11");
  }

  @Test
  void sourceItemCarriesLevel() throws Exception {
    long t = source("Zootaxa", "FOLLOWED", true, "TAXONOMIC");
    long none = source("Nothing J", "FOLLOWED", true, "NONE");
    long unmeasured = source("Unmeasured J", "FOLLOWED", true, null);
    JsonNode list = JSON.readTree(get("/api/sources").body()).path("results");
    for (JsonNode n : list) {
      assertThat(n.has("tier")).isFalse();
      assertThat(n.has("journalType")).isFalse();
      assertThat(n.has("level")).isTrue();
      assertThat(n.path("level").isNull() || n.path("level").asString().equals("TAXONOMIC")).isTrue();
    }
    assertThat(JSON.readTree(get("/api/sources/" + none).body()).path("level").isNull()).isTrue();
    assertThat(JSON.readTree(get("/api/sources/" + unmeasured).body()).path("level").isNull()).isTrue();
    assertThat(JSON.readTree(get("/api/sources?level=taxonomic").body()).path("total").asInt()).isEqualTo(1);
    assertThat(JSON.readTree(get("/api/sources?level=none").body()).path("total").asInt()).isEqualTo(2);
    assertThat(JSON.readTree(get("/api/sources?level=SPECIES").body()).path("total").asInt()).isZero();
    assertThat(JSON.readTree(get("/api/sources/" + t).body()).path("level").asString()).isEqualTo("TAXONOMIC");
  }

  @Test
  void detailCarriesAnHttpHomepageOnly() throws Exception {
    long s = source("Zootaxa", "FOLLOWED", true, "TAXONOMIC");
    jdbc.update("UPDATE source SET homepage = 'https://www.mapress.com/zt' WHERE id = ?", s);
    assertThat(JSON.readTree(get("/api/sources/" + s).body()).path("homepage").asString()).isEqualTo("https://www.mapress.com/zt");
    for (String bad : new String[] {"javascript:alert(1)", "ftp://example.org/x", "www.example.org", "https://"}) {
      jdbc.update("UPDATE source SET homepage = ? WHERE id = ?", bad, s);
      assertThat(JSON.readTree(get("/api/sources/" + s).body()).path("homepage").isNull()).as(bad).isTrue();
    }
    jdbc.update("UPDATE source SET homepage = NULL WHERE id = ?", s);
    assertThat(JSON.readTree(get("/api/sources/" + s).body()).path("homepage").isNull()).isTrue();
  }

  @Test
  void ceasedFieldsAndFilter() throws Exception {
    long successor = source("New Journal", "FOLLOWED", true, "TAXONOMIC");
    long ceased = source("Old Journal", "FOLLOWED", true, "TAXONOMIC");
    jdbc.update("UPDATE source SET publication_status = 'CEASED', ceased_reason = 'TITLE_CHANGE', last_issue_year = 2019, "
        + "continued_by = ? WHERE id = ?", successor, ceased);
    JsonNode d = JSON.readTree(get("/api/sources/" + ceased).body());
    assertThat(d.path("publicationStatus").asString()).isEqualTo("CEASED");
    assertThat(d.path("ceasedReason").asString()).isEqualTo("TITLE_CHANGE");
    assertThat(d.path("lastIssueYear").asInt()).isEqualTo(2019);
    assertThat(d.path("continuedBy").path("id").asLong()).isEqualTo(successor);
    assertThat(d.path("continuedBy").path("title").asString()).isEqualTo("New Journal");
    JsonNode live = JSON.readTree(get("/api/sources/" + successor).body());
    assertThat(live.path("publicationStatus").asString()).isEqualTo("ACTIVE");
    assertThat(live.path("continuedBy").isNull()).isTrue();

    JsonNode all = JSON.readTree(get("/api/sources").body());
    assertThat(all.path("total").asInt()).isEqualTo(2);
    JsonNode only = JSON.readTree(get("/api/sources?publicationStatus=CEASED").body());
    assertThat(only.path("total").asInt()).isEqualTo(1);
    assertThat(only.path("results").get(0).path("title").asString()).isEqualTo("Old Journal");
    assertThat(only.path("results").get(0).path("lastIssueYear").asInt()).isEqualTo(2019);
    assertThat(JSON.readTree(get("/api/sources?publicationStatus=ACTIVE").body()).path("total").asInt()).isEqualTo(1);
    assertThat(get("/api/sources?publicationStatus=GONE").statusCode()).isEqualTo(400);

    // a successor that is not itself public is not named
    jdbc.update("UPDATE source SET tier = 'CANDIDATE' WHERE id = ?", successor);
    assertThat(JSON.readTree(get("/api/sources/" + ceased).body()).path("continuedBy").isNull()).isTrue();
  }

  @Test
  void ceasedWorksStayListed() throws Exception {
    long ceased = source("Old Journal", "FOLLOWED", true, "TAXONOMIC");
    jdbc.update("UPDATE source SET publication_status = 'CEASED', ceased_reason = 'STOPPED', last_issue_year = 2019 "
        + "WHERE id = ?", ceased);
    jdbc.update("INSERT INTO work (doi, title, year, publication_date, state, origin, source_id, text_level) "
        + "VALUES ('10.1/old', 'An old paper', 2019, '2019-05-01', 'INDEXED', 'LIVE', ?, 'ABSTRACT_ONLY')", ceased);
    JsonNode d = JSON.readTree(get("/api/sources/" + ceased).body());
    assertThat(d.path("recentWorks")).hasSize(1);
    assertThat(d.path("years").get(0).path("year").asInt()).isEqualTo(2019);
    JsonNode works = JSON.readTree(get("/api/works?source=" + ceased).body());
    assertThat(works.path("total").asInt()).isEqualTo(1);
  }

  @Test
  void journalIdentifiers() throws Exception {
    long s = source("Phytotaxa", "FOLLOWED", true, "TAXONOMIC");
    jdbc.update("UPDATE source SET issns = '{1179-3155,1179-3163}', issn_l = '1179-3155', openalex_id = 'S123' WHERE id = ?", s);
    jdbc.update("INSERT INTO source_identifier (source_id, scheme, value, origin) VALUES (?, 'IPNI_PUB', '20011462-1', 'T')", s);
    jdbc.update("INSERT INTO source_identifier (source_id, scheme, value, origin) VALUES (?, 'BPH', '999', 'T')", s);
    JsonNode ids = JSON.readTree(get("/api/sources/" + s).body()).path("identifiers");
    java.util.Map<String, String> urls = new java.util.LinkedHashMap<>();
    for (JsonNode n : ids) {
      urls.put(n.path("scheme").asString() + ":" + n.path("value").asString(), n.path("url").isNull() ? null : n.path("url").asString());
    }
    assertThat(urls).containsEntry("ISSN:1179-3155", "https://portal.issn.org/resource/ISSN/1179-3155")
        .containsEntry("ISSN:1179-3163", "https://portal.issn.org/resource/ISSN/1179-3163")
        .containsEntry("ISSN_L:1179-3155", "https://portal.issn.org/resource/ISSN/1179-3155")
        .containsEntry("OPENALEX:S123", "https://openalex.org/sources/S123")
        .containsEntry("IPNI_PUB:20011462-1", "https://www.ipni.org/p/20011462-1")
        .containsEntry("BPH:999", null);
    assertThat(ids.valueStream().map(n -> n.path("scheme").asString()).toList())
        .containsExactly("ISSN", "ISSN", "ISSN_L", "OPENALEX", "IPNI_PUB", "BPH");
  }

  @Test
  void detailLanguages() throws Exception {
    long s = source("Zootaxa", "FOLLOWED", true, "TAXONOMIC");
    long other = source("Other", "FOLLOWED", true, "TAXONOMIC");
    for (String[] w : new String[][] {{"a", "2024", "zh", "INDEXED"}, {"b", "2024", "zh", "INDEXED"},
        {"c", "2025", null, "INDEXED"}, {"d", "2025", "en", "NAMES_FOUND"}}) {
      jdbc.update("INSERT INTO work (doi, title, year, state, origin, language, source_id) VALUES (?, 't', ?, ?, 'LIVE', ?, ?)",
          "10.7/" + w[0], Integer.parseInt(w[1]), w[3], w[2], s);
    }
    jdbc.update("INSERT INTO work (doi, title, year, state, origin, language, source_id) VALUES ('10.7/o', 't', 2024, 'INDEXED', 'LIVE', 'fr', ?)", other);
    JsonNode d = JSON.readTree(get("/api/sources/" + s).body());
    assertThat(d.path("languages")).hasSize(2);
    assertThat(d.at("/languages/0/language").asString()).isEqualTo("zh");
    assertThat(d.at("/languages/0/year").asInt()).isEqualTo(2024);
    assertThat(d.at("/languages/0/works").asLong()).isEqualTo(2);
    assertThat(d.at("/languages/1/language").asString()).isEmpty();
    assertThat(d.at("/languages/1/year").asInt()).isEqualTo(2025);
  }

  @Test
  void removedSourceAnswersSurvivor() throws Exception {
    long survivor = source("Merged Journal", "FOLLOWED", true, "TAXONOMIC");
    long gone = 910_000_301L;
    jdbc.update("INSERT INTO source_redirect (from_id, to_id) VALUES (?, ?)", gone, survivor);
    jdbc.update("INSERT INTO work (doi, title, year, publication_date, state, origin, source_id, text_level) "
        + "VALUES ('10.1/merged', 'A merged paper', 2024, '2024-02-01', 'INDEXED', 'LIVE', ?, 'ABSTRACT_ONLY')", survivor);
    JsonNode viaOld = JSON.readTree(get("/api/sources/" + gone).body());
    JsonNode direct = JSON.readTree(get("/api/sources/" + survivor).body());
    assertThat(get("/api/sources/" + gone).statusCode()).isEqualTo(200);
    assertThat(viaOld.path("id").asLong()).isEqualTo(survivor);
    assertThat(viaOld).isEqualTo(direct);
    assertThat(viaOld.path("recentWorks")).hasSize(1);
    assertThat(JSON.readTree(get("/api/works?source=" + gone).body()).path("total").asInt()).isEqualTo(1);
    assertThat(JSON.readTree(get("/api/works?source=" + survivor).body()).path("total").asInt()).isEqualTo(1);
    assertThat(get("/api/sources/910000399").statusCode()).isEqualTo(404);
    // a survivor that is not public stays hidden behind the old id too
    jdbc.update("UPDATE source SET tier = 'CANDIDATE' WHERE id = ?", survivor);
    assertThat(get("/api/sources/" + gone).statusCode()).isEqualTo(404);
  }

  @Test
  void removedSourceChainAnswersLastSurvivor() throws Exception {
    long c = source("Chain End", "FOLLOWED", true, "TAXONOMIC");
    long a = 910_000_311L;
    long b = 910_000_312L;
    // the merge keeps the table flat: A was repointed to C when B was merged into C
    jdbc.update("INSERT INTO source_redirect (from_id, to_id) VALUES (?, ?), (?, ?)", a, c, b, c);
    jdbc.update("INSERT INTO work (doi, title, year, publication_date, state, origin, source_id, text_level) "
        + "VALUES ('10.1/chain', 'A chained paper', 2024, '2024-02-01', 'INDEXED', 'LIVE', ?, 'ABSTRACT_ONLY')", c);
    assertThat(JSON.readTree(get("/api/sources/" + a).body()).path("id").asLong()).isEqualTo(c);
    assertThat(JSON.readTree(get("/api/sources/" + b).body()).path("id").asLong()).isEqualTo(c);
    assertThat(JSON.readTree(get("/api/works?source=" + a).body()).path("total").asInt()).isEqualTo(1);
  }
}

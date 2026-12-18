package org.catalogueoflife.garrulus.web.api.public_;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import org.catalogueoflife.garrulus.web.AbstractPostgresIT;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;

/** Reads the test index.html of AbstractPostgresIT (garrulus.web.spa-index). */
class PagePreviewControllerIT extends AbstractPostgresIT {

  @LocalServerPort int port;
  @Autowired JdbcTemplate jdbc;

  HttpResponse<String> get(String path) throws Exception {
    return HttpClient.newHttpClient().send(
        HttpRequest.newBuilder(URI.create("http://localhost:" + port + path)).GET().build(),
        HttpResponse.BodyHandlers.ofString());
  }

  @Test
  void workPageCarriesItsOwnPreview() throws Exception {
    long s = jdbc.queryForObject("INSERT INTO source (title, tier, origin) VALUES ('Preview Journal', 'FOLLOWED', 'MANUAL') "
        + "RETURNING id", Long.class);
    long w = jdbc.queryForObject("INSERT INTO work (doi, title, abstract, year, state, origin, text_level, authors, source_id) "
        + "VALUES ('10.1/preview', 'A <i>Carabus</i> revision', 'We revise the genus.', 2026, 'INDEXED', 'LIVE', "
        + "'ABSTRACT_ONLY', '[{\"name\":\"A One\"},{\"name\":\"B Two\"}]'::jsonb, ?) RETURNING id", Long.class, s);
    try {
      HttpResponse<String> r = get("/work/" + w);
      assertThat(r.statusCode()).isEqualTo(200);
      assertThat(r.headers().firstValue("Content-Type")).hasValueSatisfying(t -> assertThat(t).startsWith("text/html"));
      assertThat(r.body()).contains("<title>Garrulus — A Carabus revision</title>")
          .contains("content=\"A One et al. · Preview Journal · 2026. We revise the genus.\"")
          .contains("<meta property=\"og:url\" content=\"http://localhost:5173/work/" + w + "\" />")
          .contains("<div id=\"root\"></div>");
    } finally {
      jdbc.update("DELETE FROM work WHERE id = ?", w);
      jdbc.update("DELETE FROM source WHERE id = ?", s);
    }
  }

  @Test
  void unknownIdIsTheSpaWith404() throws Exception {
    HttpResponse<String> r = get("/work/987654321");
    assertThat(r.statusCode()).isEqualTo(404);
    assertThat(r.body()).contains("<title>Garrulus</title>").doesNotContain("og:url");
    assertThat(get("/work/not-a-number").statusCode()).isEqualTo(404);
    assertThat(get("/taxon/bad%20id").statusCode()).isEqualTo(404);
  }

  @Test
  void taxonWithoutAMatchGetsANeutralPreview() throws Exception {
    HttpResponse<String> r = get("/taxon/ZZZ9");
    assertThat(r.statusCode()).isEqualTo(200);
    assertThat(r.body()).contains("<title>Garrulus — Taxon ZZZ9</title>");
  }

  @Test
  void removedSourcePageIsTheSurvivorsPreview() throws Exception {
    long s = jdbc.queryForObject("INSERT INTO source (title, tier, origin) VALUES ('Survivor Journal', 'FOLLOWED', 'MANUAL') "
        + "RETURNING id", Long.class);
    jdbc.update("INSERT INTO source_redirect (from_id, to_id) VALUES (910000501, ?)", s);
    try {
      HttpResponse<String> r = get("/source/910000501");
      assertThat(r.statusCode()).isEqualTo(200);
      assertThat(r.body()).contains("<title>Garrulus — Survivor Journal</title>")
          .contains("og:url\" content=\"http://localhost:5173/source/" + s + "\"");
      assertThat(get("/source/910000599").statusCode()).isEqualTo(404);
    } finally {
      jdbc.update("DELETE FROM source WHERE id = ?", s);
    }
  }

  @Test
  void collectionPageCarriesItsPreview() throws Exception {
    jdbc.update("INSERT INTO collection (slug, title, description) VALUES ('prev-zobodat', 'ZOBODAT', 'Series of ZOBODAT.')");
    try {
      HttpResponse<String> r = get("/collection/prev-zobodat");
      assertThat(r.statusCode()).isEqualTo(200);
      assertThat(r.body()).contains("<title>Garrulus — ZOBODAT</title>").contains("content=\"Series of ZOBODAT.\"")
          .contains("og:url\" content=\"http://localhost:5173/collection/prev-zobodat\"");
      assertThat(get("/collection/nope").statusCode()).isEqualTo(404);
    } finally {
      jdbc.update("DELETE FROM collection");
    }
  }
}

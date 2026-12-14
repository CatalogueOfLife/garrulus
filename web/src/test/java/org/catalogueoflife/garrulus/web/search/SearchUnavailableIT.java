package org.catalogueoflife.garrulus.web.search;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.time.Duration;
import java.util.List;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import org.catalogueoflife.garrulus.search.SearchProperties;
import org.catalogueoflife.garrulus.web.AbstractPostgresIT;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;

/** Elasticsearch unreachable (the discard port): every search answers 503, whatever does not search still works. */
@Import(SearchUnavailableIT.DeadElasticsearch.class)
class SearchUnavailableIT extends AbstractPostgresIT {

  /**
   * The search properties of this context point at the discard port. (A second {@code @DynamicPropertySource} would
   * not do: which of two registrations wins is not defined.)
   */
  @TestConfiguration
  static class DeadElasticsearch {
    @Bean
    @Primary
    SearchProperties deadSearchProperties() {
      return new SearchProperties(List.of("http://localhost:9"), INDEX_PREFIX, Duration.ofSeconds(2),
          Duration.ofSeconds(60), 1, Duration.ofSeconds(2), 1000, false);
    }
  }

  @LocalServerPort int port;
  @Autowired JdbcTemplate jdbc;

  HttpResponse<String> get(String path) throws Exception {
    return HttpClient.newHttpClient().send(
        HttpRequest.newBuilder(URI.create("http://localhost:" + port + path)).GET().build(),
        HttpResponse.BodyHandlers.ofString());
  }

  @Test
  void searchesAnswer503AndTheRestOfTheApiStaysUp() throws Exception {
    jdbc.update("DELETE FROM work");
    jdbc.update("DELETE FROM source");
    long source = jdbc.queryForObject("INSERT INTO source (title, tier, origin, active) "
        + "VALUES ('J', 'FOLLOWED', 'MANUAL', true) RETURNING id", Long.class);
    long work = jdbc.queryForObject("INSERT INTO work (doi, title, year, publication_date, state, origin, text_level) "
        + "VALUES ('10.1/unavail', 'T', 2024, '2024-01-01', 'INDEXED', 'LIVE', 'ABSTRACT_ONLY') RETURNING id", Long.class);

    HttpResponse<String> works = get("/api/works");
    assertThat(works.statusCode()).isEqualTo(503);
    assertThat(JSON.readTree(works.body())).isEqualTo(JSON.readTree("{\"status\":503,\"error\":\"search is unavailable\"}"));
    assertThat(get("/api/works?facet=year").statusCode()).isEqualTo(503);
    assertThat(get("/api/taxa/X/works").statusCode()).isEqualTo(503);
    assertThat(get("/api/sources/" + source).statusCode()).isEqualTo(503);
    assertThat(get("/feeds/taxgroup/Insects.atom").statusCode()).isEqualTo(503);
    assertThat(get("/feeds/source/" + source + ".atom").statusCode()).isEqualTo(503);

    // no search involved
    assertThat(get("/api/works/" + work).statusCode()).isEqualTo(200);
    assertThat(get("/api/sources").statusCode()).isEqualTo(200);
    assertThat(get("/api/works?code=NOPE").statusCode()).isEqualTo(400);
  }

  static final tools.jackson.databind.ObjectMapper JSON = new tools.jackson.databind.ObjectMapper();
}

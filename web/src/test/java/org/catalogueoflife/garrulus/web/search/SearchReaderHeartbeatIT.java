package org.catalogueoflife.garrulus.web.search;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.time.Instant;
import org.catalogueoflife.garrulus.search.SearchSchema;
import org.catalogueoflife.garrulus.web.AbstractPostgresIT;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

class SearchReaderHeartbeatIT extends AbstractPostgresIT {

  @Autowired SearchReaderHeartbeat heartbeat;
  @Autowired JdbcTemplate jdbc;

  @Test
  void beatReportsTheSchemaVersionAndNow() {
    jdbc.update("DELETE FROM search_reader");
    Instant before = Instant.now().minusSeconds(5);
    heartbeat.beat();
    assertThat(jdbc.queryForObject("SELECT count(*) FROM search_reader", Integer.class)).isEqualTo(1);
    assertThat(jdbc.queryForObject("SELECT version FROM search_reader", Integer.class)).isEqualTo(SearchSchema.VERSION);
    Instant seen = jdbc.queryForObject("SELECT seen_at FROM search_reader", java.sql.Timestamp.class).toInstant();
    assertThat(seen).isAfter(before).isBefore(Instant.now().plus(Duration.ofSeconds(5)));
  }
}

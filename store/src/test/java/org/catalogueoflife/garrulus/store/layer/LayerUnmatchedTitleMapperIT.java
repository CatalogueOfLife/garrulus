package org.catalogueoflife.garrulus.store.layer;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import org.catalogueoflife.garrulus.store.AbstractPostgresIT;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

class LayerUnmatchedTitleMapperIT extends AbstractPostgresIT {

  @Autowired LayerUnmatchedTitleMapper mapper;
  @Autowired JdbcTemplate jdbc;

  @BeforeEach
  void clean() {
    jdbc.update("DELETE FROM layer_unmatched_title");
  }

  @Test
  void unmatchedItemCountedOnce() {
    assertThat(mapper.record("FEED", "10.1/a", "zootaxa", "Zootaxa", "1175-5326")).isEqualTo(1);
    assertThat(mapper.record("FEED", "10.1/a", "zootaxa", "Zootaxa", "1175-5326")).isZero();
    var rows = mapper.byJournal("FEED", Instant.now().minusSeconds(3600));
    assertThat(rows).hasSize(1);
    assertThat(rows.get(0).items()).isEqualTo(1);
  }

  @Test
  void unmatchedGroupedByTitleKey() {
    mapper.record("FEED", "10.1/c", "zootaxa", "Zootaxa", null);
    mapper.record("FEED", "10.1/b", "zootaxa", "Zootaxa", "1175-5326");
    mapper.record("FEED", "10.1/a", "zootaxa", "ZOOTAXA", null);
    mapper.record("FEED", "10.1/z", "other", "Other Journal", null);
    mapper.record("OTHER", "10.1/y", "zootaxa", "Zootaxa", null);
    var rows = mapper.byJournal("FEED", Instant.now().minusSeconds(3600));
    assertThat(rows).extracting(UnmatchedTitle::titleKey).containsExactly("other", "zootaxa");
    UnmatchedTitle z = rows.get(1);
    assertThat(z.items()).isEqualTo(3);
    assertThat(z.issn()).isEqualTo("1175-5326");
    assertThat(z.journal()).isEqualTo("Zootaxa");
    assertThat(z.example()).isEqualTo("10.1/a");
    assertThat(z.lastSeen()).isNotNull();
    assertThat(rows.get(0).issn()).isNull();
  }

  @Test
  void sinceAndPurge() {
    mapper.record("FEED", "10.1/old", "old", "Old", null);
    jdbc.update("UPDATE layer_unmatched_title SET first_seen = now() - interval '10 days'");
    mapper.record("FEED", "10.1/new", "new", "New", null);
    assertThat(mapper.byJournal("FEED", Instant.now().minusSeconds(3600))).extracting(UnmatchedTitle::titleKey)
        .containsExactly("new");
    assertThat(mapper.purgeBefore("FEED", Instant.now().minusSeconds(86400))).isEqualTo(1);
    assertThat(mapper.byJournal("FEED", Instant.now().minusSeconds(86400L * 100))).hasSize(1);
  }
}

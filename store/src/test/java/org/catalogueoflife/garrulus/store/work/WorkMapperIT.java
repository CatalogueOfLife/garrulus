package org.catalogueoflife.garrulus.store.work;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import org.catalogueoflife.garrulus.store.AbstractPostgresIT;
import org.catalogueoflife.garrulus.store.source.Source;
import org.catalogueoflife.garrulus.store.source.SourceMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

class WorkMapperIT extends AbstractPostgresIT {

  @Autowired WorkMapper works;
  @Autowired SourceMapper sources;
  @Autowired JdbcTemplate jdbc;

  @BeforeEach
  void clean() {
    jdbc.update("DELETE FROM work");
    jdbc.update("DELETE FROM source");
  }

  private long source(String oa) {
    return sources.upsertSeed(new Source(null, oa, "1111-2222", List.of("1111-2222"), "T", "Pub", "host", true, true,
        "FOLLOWED", "SEED_TOPIC", "{}", true, List.of("sf"), "sf", null, List.of(), "{}", List.of(), "GOLD", "DE", null,
        null, 50, null, null, null, null, "SEED"));
  }

  private void work(Long sourceId, String doi) {
    jdbc.update("INSERT INTO work (origin, title, source_id, doi) VALUES ('LIVE', 't', ?, ?)", sourceId, doi);
  }

  @Test
  void countWorksUpTo() {
    long s = source("S-w-1");
    long other = source("S-w-2");
    for (int i = 0; i < 5; i++) {
      work(s, "10.1/c" + i);
    }
    work(other, "10.1/o");
    assertThat(works.countWorksUpTo(s, 100)).isEqualTo(5);
    assertThat(works.countWorksUpTo(s, 5)).isEqualTo(5);
    assertThat(works.countWorksUpTo(s, 3)).isEqualTo(3);
    assertThat(works.countWorksUpTo(other, 3)).isEqualTo(1);
    assertThat(works.countWorksUpTo(-1L, 3)).isZero();
  }

  @Test
  void sourcesByDois() {
    long a = source("S-w-3");
    long b = source("S-w-4");
    work(a, "10.1/a1");
    work(a, "10.1/a2");
    work(b, "10.1/b1");
    work(a, "10.1/a3");
    work(null, "10.1/nosource");
    List<Map<String, Object>> rows = works.sourcesByDois(List.of("10.1/a1", "10.1/a2", "10.1/b1", "10.1/nosource",
        "10.1/unknown"));
    Map<Long, Long> byId = rows.stream().collect(Collectors.toMap(r -> ((Number) r.get("source_id")).longValue(),
        r -> ((Number) r.get("n")).longValue()));
    assertThat(byId).containsOnlyKeys(a, b).containsEntry(a, 2L).containsEntry(b, 1L);
    assertThat(works.sourcesByDois(List.of())).isEmpty();
  }

  @Test
  void recentTitlesAreTheNewestPublished() {
    long s = source("S-w-5");
    // a current paper harvested first gets a low id; the backfill's old papers and an undated one come later
    jdbc.update("INSERT INTO work (origin, title, source_id, publication_date) VALUES ('LIVE', 'current', ?, ?)", s,
        java.sql.Date.valueOf("2026-09-17"));
    jdbc.update("INSERT INTO work (origin, title, source_id, publication_date) VALUES ('BACKFILL', 'old', ?, ?)", s,
        java.sql.Date.valueOf("2010-01-01"));
    jdbc.update("INSERT INTO work (origin, title, source_id) VALUES ('LIVE', 'undated', ?)", s);
    jdbc.update("INSERT INTO work (origin, title, source_id, publication_date) VALUES ('BACKFILL', 'older', ?, ?)", s,
        java.sql.Date.valueOf("2005-01-01"));
    assertThat(works.recentTitles(s, 2)).containsExactly("current", "old");
    assertThat(works.recentTitles(s, 10)).containsExactly("current", "old", "older", "undated");
  }
}

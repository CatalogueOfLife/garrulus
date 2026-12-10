package org.catalogueoflife.garrulus.indexer.registry;

import static org.assertj.core.api.Assertions.assertThat;

import org.catalogueoflife.garrulus.indexer.AbstractPostgresIT;
import org.catalogueoflife.garrulus.store.source.SourceMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;

class SourceFoldIT extends AbstractPostgresIT {

  @Autowired SourceFold fold;
  @Autowired SourceMapper sources;
  @Autowired TransactionTemplate tx;
  @Autowired JdbcTemplate jdbc;

  @BeforeEach
  void clean() {
    jdbc.update("DELETE FROM task");
    jdbc.update("DELETE FROM work");
    jdbc.update("DELETE FROM source_route");
    jdbc.update("DELETE FROM source_signal");
    jdbc.update("DELETE FROM source_redirect");
    jdbc.update("DELETE FROM issn_link");
    jdbc.update("UPDATE source SET continued_by = NULL");
    jdbc.update("DELETE FROM source");
  }

  private long source(String title, String tier, String issn) {
    return jdbc.queryForObject("INSERT INTO source (issns, title, tier, origin) VALUES (?::text[], ?, ?, 'DOAJ') "
        + "RETURNING id", Long.class, "{" + issn + "}", title, tier);
  }

  /** A journal merged into the candidate earlier leaves a redirect; the fold of that candidate keeps it alive. */
  @Test
  void redirectsOfAFoldedSurvivorFollowIt() {
    long holder = source("Holder", "CORE", "1175-5326");
    long candidate = source("Candidate", "CANDIDATE", "1175-5326");
    long merged = source("Merged earlier", "CANDIDATE", "1175-5334");
    sources.addRedirect(merged, candidate);
    sources.deleteMerged(merged);
    assertThat(sources.redirectOf(merged)).isEqualTo(candidate);

    Long survivor = tx.execute(st -> fold.foldPair(sources.get(holder), sources.get(candidate), "test"));

    assertThat(survivor).isEqualTo(holder);
    assertThat(sources.get(candidate)).isNull();
    assertThat(sources.redirectOf(merged)).isEqualTo(holder);
  }

  /** The id of a folded candidate resolves to the survivor, as a merged journal's does. */
  @Test
  void aFoldedCandidatesIdRedirectsToTheSurvivor() {
    long holder = source("Holder", "CORE", "1175-5326");
    long candidate = source("Candidate", "CANDIDATE", "1175-5326");

    tx.execute(st -> fold.foldPair(sources.get(holder), sources.get(candidate), "test"));

    assertThat(sources.get(candidate)).isNull();
    assertThat(sources.redirectOf(candidate)).isEqualTo(holder);
  }
}

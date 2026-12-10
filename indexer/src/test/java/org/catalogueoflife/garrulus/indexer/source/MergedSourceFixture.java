package org.catalogueoflife.garrulus.indexer.source;

import org.springframework.jdbc.core.JdbcTemplate;

/** A journal id that a merge removed: the row is deleted and the id redirects to the survivor (as MERGE_SOURCE leaves it). */
public final class MergedSourceFixture {

  private MergedSourceFixture() {
  }

  public static long mergedInto(JdbcTemplate jdbc, long survivor) {
    long gone = jdbc.queryForObject("INSERT INTO source (issn_l, title, tier, origin) VALUES "
        + "('9999-9992', 'Merged away', 'CANDIDATE', 'MANUAL') RETURNING id", Long.class);
    jdbc.update("DELETE FROM source WHERE id = ?", gone);
    jdbc.update("INSERT INTO source_redirect (from_id, to_id) VALUES (?, ?)", gone, survivor);
    return gone;
  }
}

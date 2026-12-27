package org.catalogueoflife.garrulus.store.content;

import java.time.Instant;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.jspecify.annotations.Nullable;

/** The short-lived answers of batched Europe PMC searches by DOI ({@code europepmc_probe}). */
@Mapper
public interface EuropePmcProbeMapper {

  /** A DOI of a queued RESOLVE_CONTENT task's work, and whether that work has an abstract. */
  record Upcoming(long workId, String doi, boolean hasAbstract) {
  }

  /** The answer for the key asked at or after {@code since}, else null. */
  @Nullable EuropePmcProbeRow get(@Param("key") String key, @Param("since") Instant since);

  /** Stores the answer, asked now (replaces an older one). */
  int upsert(EuropePmcProbeRow row);

  /** Deletes the answers asked before {@code before}. */
  int purgeBefore(@Param("before") Instant before);

  /**
   * The DOIs of the works of the next {@code scan} QUEUED tasks of {@code type} due by {@code horizon}, in claim order,
   * that have no answer asked at or after {@code since} (null: all of them); at most {@code limit}. Without the DOIs that
   * cannot stand in a quoted query term (a quote, backslash, white space or control character).
   */
  List<Upcoming> upcoming(@Param("type") String type, @Param("horizon") Instant horizon,
      @Param("since") @Nullable Instant since,
      @Param("scan") int scan, @Param("limit") int limit);
}

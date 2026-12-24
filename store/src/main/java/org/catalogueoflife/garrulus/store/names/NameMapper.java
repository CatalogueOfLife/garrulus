package org.catalogueoflife.garrulus.store.names;

import java.util.List;
import org.catalogueoflife.garrulus.store.index.NameString;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.jspecify.annotations.Nullable;

/** Read-only queries of the public name and taxon endpoints. Only INDEXED and NOTIFIED works are counted. */
@Mapper
public interface NameMapper {

  /**
   * Names starting with q in any case, then, from 4 characters on, names with trigram similarity above 0.3 to q.
   * Prefix hits come first; in both groups the names of most works of the last 5 years (nightly {@code name_ubiquity})
   * are taken and then ordered by their works, counted live, descending. Cancelled after 5 seconds with a
   * QueryTimeoutException.
   */
  List<NameHit> search(@Param("q") String q, @Param("limit") int limit);

  @Nullable NameString get(@Param("id") long id);

  /**
   * The match of the name on the current release, or null: of its name_match rows (one per hint set) the one of the
   * usage most of its MATCH/GENUS work_name rows point at, else the hintless one, else one with a usage.
   */
  @Nullable NameMatchRow currentMatch(@Param("id") long id);

  /** The name and rank of a COL usage as matched in the current release, or null when no name matched to it. */
  @Nullable UsageName usage(@Param("usageId") String usageId);

  /** A COL usage's name and rank. */
  record UsageName(String name, @Nullable String rank) {}

  /** Indexed works per year that mention the name, ascending, those without a year last; with the year's first work. */
  List<NameYear> years(@Param("id") long id);

  /** What the name page tells of the first work. */
  @Nullable FirstWork firstWork(@Param("workId") long workId);

  /** The rows of taxon_stats of the taxon, by year ascending. */
  List<TaxonYearStats> taxonStats(@Param("taxonId") String taxonId);
}

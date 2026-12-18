package org.catalogueoflife.garrulus.store.stats;

import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.jspecify.annotations.Nullable;

/**
 * Reads of the taxon tree: {@code taxon_node} with counts from {@code source_taxon_stats} (one journal or several
 * summed, all years) or else {@code taxon_stats} summed over the years in range (open ends allowed). Nothing is counted live. With {@code acts}
 * a node counts only the works with a nomenclatural act on a name under it (the works filter {@code hasActs} with a
 * taxon counts the same).
 */
@Mapper
public interface TaxonTreeMapper {

  /**
   * The children of {@code parent} (null: the top nodes) with works in scope, most works first, then by name.
   * {@code sources}: count the works of these journals over all years, summed (an empty list: none); null: all
   * journals, the years in range.
   */
  List<TaxonCount> children(@Param("parent") @Nullable String parent, @Param("sources") @Nullable List<Long> sources,
      @Param("yearFrom") @Nullable Integer yearFrom, @Param("yearTo") @Nullable Integer yearTo, @Param("acts") boolean acts);

  /** The taxon and its ancestors, top first, with their works in scope (null where none); empty for an unknown id. */
  List<TaxonCount> path(@Param("id") String id, @Param("sources") @Nullable List<Long> sources,
      @Param("yearFrom") @Nullable Integer yearFrom, @Param("yearTo") @Nullable Integer yearTo, @Param("acts") boolean acts);
}

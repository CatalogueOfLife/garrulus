package org.catalogueoflife.garrulus.store.source;

import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

/** Pairs of journals an admin marked as not duplicates ({@code source_distinct}, V19; stored as {@code a < b}). */
@Mapper
public interface SourceDistinctMapper {

  /** An unordered pair of journals, {@code a < b}. */
  record DistinctPair(long a, long b) {
  }

  /** Marks every pair among the journals (duplicates in the list and pairs already marked are ignored). Returns the number of new pairs. */
  int mark(@Param("ids") List<Long> ids);

  /** Removes every marked pair among the journals. Returns the number removed. */
  int unmark(@Param("ids") List<Long> ids);

  /** The marked pairs whose both journals are in the list, ordered. */
  List<DistinctPair> among(@Param("ids") List<Long> ids);

  /**
   * Repoints the pairs of {@code from} to {@code to} (a merge, a fold), normalising the order; a pair that would be
   * {@code (to, to)} or exists already is dropped. Returns the number of pairs written for {@code to}.
   */
  int moveAll(@Param("from") long from, @Param("to") long to);
}

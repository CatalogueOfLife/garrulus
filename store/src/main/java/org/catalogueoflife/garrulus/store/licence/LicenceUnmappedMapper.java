package org.catalogueoflife.garrulus.store.licence;

import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.jspecify.annotations.Nullable;

/** {@code licence_unmapped}: the licence values the indexer met and could not map. */
@Mapper
public interface LicenceUnmappedMapper {

  /**
   * Adds {@code seen} to the value's count (last_seen now). A new value is inserted only while its origin holds fewer
   * than {@code cap} values. Returns true when the value was new, false when it was counted or dropped.
   */
  boolean add(@Param("origin") String origin, @Param("value") String value, @Param("seen") long seen,
      @Param("example") @Nullable String example, @Param("cap") int cap);

  /**
   * The values of one origin (or all, null), most often seen first: those not ignored, or with {@code ignored} only the
   * ignored ones.
   */
  List<UnmappedLicence> list(@Param("origin") @Nullable String origin, @Param("ignored") boolean ignored,
      @Param("limit") int limit);

  /** Marks a value as ignored (now) or not; returns the rows changed (0 for an unknown value). */
  /** Deletes the rows whose value is a URL of this licence page ({@link LicenceKeys#pageKey}): the page is mapped. */
  int deleteByPage(@Param("pageKey") String pageKey);

  int setIgnored(@Param("origin") String origin, @Param("value") String value, @Param("ignored") boolean ignored);

  /** The value, or null. */
  @Nullable UnmappedLicence get(@Param("origin") String origin, @Param("value") String value);
}

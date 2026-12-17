package org.catalogueoflife.garrulus.store.content;

import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.jspecify.annotations.Nullable;

@Mapper
public interface ContentMapper {

  /** Inserts, or replaces the row of the same (work_id, route); fetched_at becomes now. Returns the row id. */
  long upsert(@Param("o") Content c);

  /**
   * Re-points the content rows of one work to another (a merge) unless the target has the route already; those stay
   * on the old work and go with it. Returns the rows moved.
   */
  int moveContents(@Param("fromWork") long fromWork, @Param("toWork") long toWork);

  List<Content> listByWork(@Param("workId") long workId);

  /** The retained rows whose raw or document blob is this one (a blob may be shared by several works). */
  int retainedRefs(@Param("sha256") String sha256);

  /** Sets the licence a row is governed by and whether its blobs are kept and served. */
  int setRetention(@Param("id") long id, @Param("license") @Nullable String license,
      @Param("retained") boolean retained);
}

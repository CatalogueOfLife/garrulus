package org.catalogueoflife.garrulus.store.lookup;

import java.time.Instant;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.jspecify.annotations.Nullable;

@Mapper
public interface SiteLookupMapper {

  /** Stores a QUEUED lookup and returns its id. */
  long create(@Param("url") String url, @Param("urlNorm") String urlNorm, @Param("requestedBy") @Nullable Long by);

  /** The newest lookup of the normalised address created at or after {@code since}, in any state but FAILED; or null. */
  @Nullable Long recent(@Param("urlNorm") String urlNorm, @Param("since") Instant since);

  @Nullable SiteLookup get(@Param("id") long id);

  /** The newest lookups, newest first. */
  List<SiteLookup> newest(@Param("limit") int limit);

  /** Marks the lookup RUNNING since {@code at}. Returns the rows changed. */
  int start(@Param("id") long id, @Param("at") Instant at);

  /** Ends the lookup in {@code state} (DONE or FAILED) with the reason and/or the report JSON. */
  int finish(@Param("id") long id, @Param("state") String state, @Param("reason") @Nullable String reason,
      @Param("resultJson") @Nullable String resultJson, @Param("at") Instant at);

  /** Deletes the lookups created before the cutoff and returns how many. */
  int purgeBefore(@Param("cutoff") Instant cutoff);
}

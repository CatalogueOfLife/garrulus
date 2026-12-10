package org.catalogueoflife.garrulus.store.crawl;

import java.time.Instant;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.jspecify.annotations.Nullable;

/** An origin's W3C TDMRep file ({@code /.well-known/tdmrep.json}) as last read, in {@code crawl_host}. */
@Mapper
public interface TdmRepMapper {

  /** One reading: the HTTP status (0 = none), the body of a 2xx answer, when it was read. */
  record TdmRepRow(int status, @Nullable String body, Instant fetched) {
  }

  /** The origin's last reading, null when it was never read. */
  @Nullable TdmRepRow get(@Param("hostKey") String hostKey);

  /** Stores a reading (inserting the origin when unknown); keeps the rest of the row. */
  int upsert(@Param("hostKey") String hostKey, @Param("status") int status, @Param("body") @Nullable String body,
      @Param("fetched") Instant fetched);
}

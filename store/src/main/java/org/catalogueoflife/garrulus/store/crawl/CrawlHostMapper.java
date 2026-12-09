package org.catalogueoflife.garrulus.store.crawl;

import java.time.Instant;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.jspecify.annotations.Nullable;

@Mapper
public interface CrawlHostMapper {

  /** The host's row, null when the crawler never recorded it. */
  @Nullable CrawlHost get(@Param("hostKey") String hostKey);

  /** Stores a fresh robots.txt answer (inserting the host or replacing the last one); keeps the TDM mark. */
  int upsertRobots(@Param("hostKey") String hostKey, @Param("status") int status, @Param("body") @Nullable String body,
      @Param("fetched") Instant fetched, @Param("contentSignal") @Nullable String contentSignal,
      @Param("searchRefused") boolean searchRefused);

  /** Records that the host reserved text and data mining (inserting the host when unknown). */
  int markTdmReserved(@Param("hostKey") String hostKey, @Param("at") Instant at);
}

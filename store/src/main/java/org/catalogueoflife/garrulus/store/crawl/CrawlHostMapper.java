package org.catalogueoflife.garrulus.store.crawl;

import java.time.Instant;
import java.util.List;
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

  /**
   * Counts a refused PDF fetch (403, 401, a block page) of the host, inserting the host when unknown. At {@code max}
   * refusals in a row the host is skipped until {@code skipUntil} and the count restarts. Returns the rows changed.
   */
  int pdfRefused(@Param("hostKey") String hostKey, @Param("max") int max, @Param("skipUntil") Instant skipUntil);

  /** A PDF came from the host: the refusal count restarts (a skip in force stays until it ends). */
  int pdfAccepted(@Param("hostKey") String hostKey);

  /** Until when PDFs of the host are skipped; null when they are not. */
  @Nullable Instant pdfSkipUntil(@Param("hostKey") String hostKey);

  /** The keys of the hosts that reserved text and data mining. */
  List<String> tdmReservedHosts();
}

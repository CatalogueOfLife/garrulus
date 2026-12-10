package org.catalogueoflife.garrulus.store.content;

import java.time.Instant;
import java.util.List;
import java.util.Set;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

/** The PDFs fetched for works ({@code work_pdf}). */
@Mapper
public interface WorkPdfMapper {

  /** Per store, the files (distinct sha256: a PDF several works share is one file) and their bytes. */
  record StoreSize(String store, long files, long bytes) {
  }

  /** Inserts the row; one the work has already (same sha256) is left as it is. Returns 1 when inserted, else 0. */
  int insert(@Param("p") WorkPdf p);

  List<WorkPdf> forWork(@Param("workId") long workId);

  /** How many works hold this sha256 in this store. */
  long countSha(@Param("sha256") String sha256, @Param("store") String store);

  /**
   * Rows whose store disagrees with the work's current licence: OPEN where the licence is not in {@code openLicences}
   * (a work without licence is closed), CLOSED where it is. At most {@code limit}.
   */
  List<WorkPdf> mismatchedStores(@Param("openLicences") Set<String> openLicences, @Param("limit") int limit);

  int setStore(@Param("workId") long workId, @Param("sha256") String sha256, @Param("store") String store);

  /** CLOSED rows whose URL is on one of the hosts (keys as the crawler writes them: {@code scheme://host[:port]}). */
  List<WorkPdf> closedOnHosts(@Param("hosts") List<String> hosts);

  /**
   * Work merge: moves the rows of {@code from} to {@code to}, except those whose sha256 {@code to} has already (those
   * go with the deleted work). Returns the rows moved.
   */
  int moveAll(@Param("from") long from, @Param("to") long to);

  int delete(@Param("workId") long workId, @Param("sha256") String sha256);

  List<StoreSize> sizes();

  /** Bytes fetched at or after {@code since}, both stores. */
  long bytesSince(@Param("since") Instant since);
}

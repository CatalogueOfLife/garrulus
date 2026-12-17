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
   * Rows whose store disagrees with the licences: a PDF belongs in the open tree only when both the licence it was
   * fetched under ({@code work_pdf.licence}, else the work's) and the work's current licence are in
   * {@code openLicences} (a work without licence is closed). OPEN rows where that fails, CLOSED rows where it holds. At
   * most {@code limit}.
   */
  default List<WorkPdf> mismatchedStores(Set<String> openLicences, int limit) {
    return mismatchedStores(openLicences, 0, "", limit);
  }

  /**
   * As {@link #mismatchedStores(Set, int)}, the rows after {@code (afterWorkId, afterSha256)} in work id and sha256
   * order: a row that stays mismatched (its file is missing) does not hold the next page back.
   */
  List<WorkPdf> mismatchedStores(@Param("openLicences") Set<String> openLicences,
      @Param("afterWorkId") long afterWorkId, @Param("afterSha256") String afterSha256, @Param("limit") int limit);

  int setStore(@Param("workId") long workId, @Param("sha256") String sha256, @Param("store") String store);

  /**
   * CLOSED rows whose URL, or the URL that served the PDF ({@code final_url}), is on one of the hosts: host names
   * (case-blind), whatever the scheme, port or user info of the URL. A TDM reservation holds for the whole host.
   */
  default List<WorkPdf> closedOnHosts(List<String> hosts) {
    return closedOnHostsPage(hosts, 0, "", Integer.MAX_VALUE);
  }

  /** {@link #closedOnHosts(List)} after {@code (afterWorkId, afterSha256)}, at most {@code limit}. */
  List<WorkPdf> closedOnHostsPage(@Param("hosts") List<String> hosts, @Param("afterWorkId") long afterWorkId,
      @Param("afterSha256") String afterSha256, @Param("limit") int limit);

  /** Ids above {@code afterId}, in order, of works that have at least one stored PDF. */
  List<Long> workIdsWithPdf(@Param("afterId") long afterId, @Param("limit") int limit);

  /** The works whose row holds this sha256 in this store. */
  List<Long> workIdsBySha(@Param("sha256") String sha256, @Param("store") String store);

  /**
   * Work merge: moves the rows of {@code from} to {@code to}, except those whose sha256 {@code to} has already (those
   * go with the deleted work). Returns the rows moved.
   */
  int moveAll(@Param("from") long from, @Param("to") long to);

  int delete(@Param("workId") long workId, @Param("sha256") String sha256);

  /**
   * The work's stored PDFs fetched from a candidate of this origin ({@code work_pdf_link} by URL) with licence
   * {@code from} (null matches null) take {@code to}.
   */
  int relicense(@Param("workId") long workId, @Param("origin") String origin,
      @Param("from") @org.jspecify.annotations.Nullable String from,
      @Param("to") @org.jspecify.annotations.Nullable String to);

  List<StoreSize> sizes();

  /** Bytes fetched at or after {@code since}, both stores; a file several works share counts once. */
  long bytesSince(@Param("since") Instant since);
}

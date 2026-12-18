package org.catalogueoflife.garrulus.store.content;

import java.time.Instant;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

/** Candidate PDF links per work ({@code work_pdf_link}). */
@Mapper
public interface PdfLinkMapper {

  /**
   * Stores the candidates (URLs normalised by the caller). A link the work has keeps its row, gets a missing licence
   * and is a repository link when either said so. Returns the rows inserted or changed.
   */
  default int addAll(long workId, List<PdfCandidate> candidates) {
    int n = 0;
    for (PdfCandidate c : candidates) n += add(workId, c);
    return n;
  }

  /**
   * One host's candidates since a time: {@code tried} (a recorded outcome other than {@code HOST_SKIPPED},
   * {@code TDM_RESERVED}, {@code EXCLUDED_HOST}, {@code CAPPED} and {@code BUSY}: the host was asked or its robots.txt
   * read), {@code ok} (outcome {@code OK}), {@code refused} (the site said no: {@code ROBOTS}, {@code SEARCH_OPT_OUT})
   * and {@code skipped} (not asked: {@code TDM_RESERVED}, {@code HOST_SKIPPED}, {@code EXCLUDED_HOST}).
   */
  record HostOutcome(String host, long tried, long ok, long refused, long skipped) {
  }

  /**
   * The hosts (lower-case host name of the candidate URL, no user info or port) with the most candidates tried at or
   * after {@code since}, at most {@code limit}, most tried first.
   */
  List<HostOutcome> hostOutcomes(@Param("since") Instant since, @Param("limit") int limit);

  int add(@Param("workId") long workId, @Param("c") PdfCandidate c);

  List<WorkPdfLink> forWork(@Param("workId") long workId);

  /** Records the outcome of a try and sets {@code last_try} to now. Returns the rows changed. */
  int setOutcome(@Param("workId") long workId, @Param("url") String url, @Param("outcome") String outcome);

  boolean hasCandidates(@Param("workId") long workId);

  /** Deletes one candidate of a work. Returns the rows deleted. */
  int delete(@Param("workId") long workId, @Param("url") String url);

  /** The work's candidates of this origin with licence {@code from} (null matches null) take {@code to}. */
  int relicense(@Param("workId") long workId, @Param("origin") String origin,
      @Param("from") @org.jspecify.annotations.Nullable String from,
      @Param("to") @org.jspecify.annotations.Nullable String to);

  /**
   * A work {@code PDF_PENDING} may queue: {@code due} when it has a candidate never tried, one {@code DOWN},
   * {@code CAPPED} or {@code BUSY} last tried before the retry time, or (only when {@code reopenZobodat}, the ZOBODAT
   * switch is on) an {@code EXCLUDED_HOST} one on zobodat.at or a subdomain; else it only has a stored PDF (whose TEI the caller checks on
   * disk). {@code backfill}: a work of origin {@code BACKFILL}.
   */
  record PendingWork(long id, boolean backfill, boolean due) {
  }

  /**
   * Works without full text that have a due candidate (see {@link PendingWork}) or a stored PDF, after the position
   * ({@code afterBackfill}, {@code afterId}) in the order: works not of origin {@code BACKFILL} first, then by id.
   */
  List<PendingWork> pendingWorks(@Param("afterBackfill") boolean afterBackfill, @Param("afterId") long afterId,
      @Param("retryBefore") Instant retryBefore, @Param("reopenZobodat") boolean reopenZobodat,
      @Param("limit") int limit);

  /**
   * Work merge: moves the links of {@code from} to {@code to}, except those whose URL {@code to} has already (those
   * go with the deleted work). Returns the rows moved.
   */
  int moveAll(@Param("from") long from, @Param("to") long to);
}

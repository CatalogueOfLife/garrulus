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
   * One host's candidates since a time: {@code tried} (any outcome not named below as forbidden or skipped, and not
   * {@code CAPPED} or {@code BUSY}), of these {@code ok} (outcome {@code OK}) and {@code down} ({@code DOWN}: errors, no
   * answer, or nothing sent because the site is paused); {@code forbidden} (never asked for, by the site's own rules:
   * {@code ROBOTS}, {@code SEARCH_OPT_OUT}, {@code TDM_RESERVED}) and {@code skipped} (not asked by us:
   * {@code HOST_SKIPPED} after refusals, {@code EXCLUDED_HOST}).
   */
  record HostOutcome(String host, long tried, long ok, long down, long forbidden, long skipped) {
  }

  /**
   * The hosts (lower-case host name of the candidate URL, no user info or port) with the most candidates tried,
   * forbidden or skipped at or after {@code since}, at most {@code limit}, most first.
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
   * A work whose PDF {@code PDF_PENDING} may have fetched. {@code backfill}: of origin {@code BACKFILL}; {@code queued}:
   * one of its PDF tasks is QUEUED or RUNNING already.
   */
  record PendingWork(long id, boolean backfill, boolean queued) {
  }

  /**
   * A page of the works with a candidate never tried, by id, after {@code afterId}: only works
   * {@code RESOLVE_CONTENT} has been through and found no full text of (never one it still has to look at: another route
   * may have the text). {@code fetchKey} and {@code readKey}, followed by the work's id, are the dedup keys of its tasks.
   */
  List<PendingWork> untriedWorks(@Param("afterId") long afterId, @Param("fetchKey") String fetchKey,
      @Param("readKey") String readKey, @Param("limit") int limit);

  /**
   * As {@link #untriedWorks}, those of origin {@code BACKFILL} or the others with a candidate {@code DOWN},
   * {@code CAPPED}, {@code BUSY} or {@code STORED} (downloaded, never read) last tried before {@code retryBefore}, or
   * (only when {@code reopenZobodat}, the ZOBODAT switch is on) an {@code EXCLUDED_HOST} one on zobodat.at or a
   * subdomain. The first {@code limit}, the longest untried first.
   */
  List<PendingWork> retryWorks(@Param("backfill") boolean backfill, @Param("retryBefore") Instant retryBefore,
      @Param("reopenZobodat") boolean reopenZobodat, @Param("fetchKey") String fetchKey,
      @Param("readKey") String readKey, @Param("limit") int limit);

  /**
   * Work merge: moves the links of {@code from} to {@code to}, except those whose URL {@code to} has already (those
   * go with the deleted work). Returns the rows moved.
   */
  int moveAll(@Param("from") long from, @Param("to") long to);
}

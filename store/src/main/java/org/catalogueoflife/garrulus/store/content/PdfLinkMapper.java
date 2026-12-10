package org.catalogueoflife.garrulus.store.content;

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

  int add(@Param("workId") long workId, @Param("c") PdfCandidate c);

  List<WorkPdfLink> forWork(@Param("workId") long workId);

  /** Records the outcome of a try and sets {@code last_try} to now. Returns the rows changed. */
  int setOutcome(@Param("workId") long workId, @Param("url") String url, @Param("outcome") String outcome);

  boolean hasCandidates(@Param("workId") long workId);

  /** Ids above {@code afterId}, in order, of works without full text that have a candidate never tried. */
  List<Long> workIdsWithUntriedCandidates(@Param("afterId") long afterId, @Param("limit") int limit);

  /**
   * Work merge: moves the links of {@code from} to {@code to}, except those whose URL {@code to} has already (those
   * go with the deleted work). Returns the rows moved.
   */
  int moveAll(@Param("from") long from, @Param("to") long to);
}

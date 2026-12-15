package org.catalogueoflife.garrulus.store.search;

import java.util.Collection;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

/**
 * Read-only queries of the public API over the index tables, by id: the rows of the works the Elasticsearch search
 * found, their names and mentions, and {@link #workMatches}, the SQL filter that the follow matching uses and that the
 * Elasticsearch search is tested against. Only INDEXED and NOTIFIED works are ever listed.
 */
@Mapper
public interface SearchMapper {

  /** The listed (INDEXED or NOTIFIED) works among the ids, as search rows, in no particular order. */
  List<WorkHit> byIds(@Param("ids") Collection<Long> workIds);

  /** The listed works among the ids as feed rows, in no particular order (no window). */
  List<FeedRow> feedByIds(@Param("ids") Collection<Long> workIds);

  /** At most 5 main-subject names per work, most salient first. */
  List<MainNameRow> mainNames(@Param("ids") Collection<Long> workIds);

  /** Mentions in the title block of each work, ordered by work, stored start, longest first. */
  List<TitleMentionRow> titleMentions(@Param("ids") Collection<Long> workIds);

  /** True when the work is listed and passes the filter: the search {@code from}/{@code where} restricted to the work. */
  boolean workMatches(@Param("workId") long workId, @Param("f") WorkFilter f);

  /** True for a work that is listed, i.e. INDEXED or NOTIFIED. */
  boolean isIndexed(@Param("workId") long workId);

  /**
   * Every work_name of the work with the name_match of the current release that its placement points at: the row of
   * the name itself with that usage id if there is one, otherwise any row (genus or context match) with that usage id.
   */
  List<WorkNameRow> workNames(@Param("workId") long workId);

  /** The sha of the document the finder saw when it found the names of the work (work.names_doc_sha), or null. */
  @org.jspecify.annotations.Nullable String namesDocSha(@Param("workId") long workId);
}

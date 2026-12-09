package org.catalogueoflife.garrulus.store.stats;

import java.time.Instant;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.jspecify.annotations.Nullable;

/** The indexer's outbound HTTP summaries ({@code http_stats}): written per period, read summed over a window. */
@Mapper
public interface HttpStatsMapper {

  /** The periods summed by {@link #summary}: how many, the first start and the last end (null without any). */
  record Window(long periods, @Nullable Instant start, @Nullable Instant end) {
  }

  int insert(@Param("start") Instant start, @Param("end") Instant end, @Param("r") HttpStatRow row);

  /** The rows of the periods ending after {@code since}, summed per kind and key (max_wait_ms the longest). */
  List<HttpStatRow> summary(@Param("since") Instant since);

  Window window(@Param("since") Instant since);

  int purgeBefore(@Param("before") Instant before);
}

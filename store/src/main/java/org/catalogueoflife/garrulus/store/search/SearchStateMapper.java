package org.catalogueoflife.garrulus.store.search;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.jspecify.annotations.Nullable;

/** The search outbox and the bookkeeping of the Elasticsearch indexes (V33). The documents themselves are not here. */
@Mapper
public interface SearchStateMapper {

  /** The newest outbox position, 0 for an empty outbox. */
  long lastSeq();

  /** Up to {@code limit} outbox rows after {@code seq}, oldest first; the same work may be in several of them. */
  List<OutboxRow> outboxAfter(@Param("seq") long seq, @Param("limit") int limit);

  long outboxCountAfter(@Param("seq") long seq);

  /** When the oldest row after {@code seq} was queued (the outbox lag is now minus this); null without rows. */
  @Nullable Instant oldestAfter(@Param("seq") long seq);

  /** Deletes the rows up to and including {@code belowOrEqual}. */
  int purgeOutbox(@Param("belowOrEqual") long belowOrEqual);

  /** A new BUILDING index whose outbox cursor starts at {@code startSeq}. */
  void insertIndex(@Param("name") String name, @Param("version") int version, @Param("startSeq") long startSeq,
      @Param("taskKey") @Nullable String taskKey);

  /** The LIVE index of the schema version. */
  @Nullable SearchIndexRow live(@Param("version") int version);

  /** The BUILDING index, if one is. */
  @Nullable SearchIndexRow building();

  List<SearchIndexRow> byState(@Param("state") String state);

  @Nullable SearchIndexRow byName(@Param("name") String name);

  /** Moves the outbox cursor of the index and notes the sync time. */
  void setCursor(@Param("name") String name, @Param("seq") long seq);

  void setProgress(@Param("name") String name, @Param("builtUntilId") long builtUntilId, @Param("docs") long docs,
      @Param("taskKey") @Nullable String taskKey);

  void setState(@Param("name") String name, @Param("state") String state, @Param("error") @Nullable String error);

  void markSwapped(@Param("name") String name);

  /** Sets or (null) clears the error of the last sync. */
  void setSyncError(@Param("name") String name, @Param("error") @Nullable String error);

  /** A web instance reading with this schema version says so now. */
  void seen(@Param("version") int version);

  List<SearchReaderRow> readers();

  /** Records the failure of the work, replacing an earlier one. */
  void recordFailure(@Param("workId") long workId, @Param("index") String index, @Param("error") String error);

  void clearFailures(@Param("workIds") Collection<Long> workIds);

  /** The newest failures first. */
  List<SearchFailureRow> failures(@Param("limit") int limit);
}

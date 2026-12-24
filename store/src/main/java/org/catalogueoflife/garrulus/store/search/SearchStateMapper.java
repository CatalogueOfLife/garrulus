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

  /**
   * The position before every row of a transaction still running now: rows of finished transactions are at or below
   * it, nothing that is not yet committed is. A build that starts from it misses no change.
   */
  OutboxPos safePosition();

  /**
   * Up to {@code limit} outbox rows after {@code after} in (xid, seq) order, only those of transactions that have
   * finished (xid below the xmin of the statement's snapshot), so nothing can appear below the position of the last
   * row returned. The same work may be in several rows. A long writing transaction holds the rows after it back.
   */
  List<OutboxRow> outboxAfter(@Param("after") OutboxPos after, @Param("limit") int limit);

  /** All rows after the position, committed or not (a lag figure). */
  long outboxCountAfter(@Param("after") OutboxPos after);

  /** When the oldest row after the position was queued (the outbox lag is now minus this); null without rows. */
  @Nullable Instant oldestAfter(@Param("after") OutboxPos after);

  /** Deletes the rows up to and including the position. */
  int purgeOutbox(@Param("upTo") OutboxPos upTo);

  /** The next transaction id of this database's cluster: every position ever read here is at or before it. */
  long nextXid();

  /**
   * Deletes the rows whose transaction id this cluster has not given out yet: they came with a restore from another
   * one, and no index would pass them until its own transaction ids got there. Returns the rows deleted.
   */
  int purgeForeignOutbox();

  /** A new BUILDING index whose build starts, and whose outbox cursor stands, at {@code start}. */
  void insertIndex(@Param("name") String name, @Param("version") int version, @Param("start") OutboxPos start,
      @Param("taskKey") @Nullable String taskKey);

  /** The LIVE index of the schema version. */
  @Nullable SearchIndexRow live(@Param("version") int version);

  /** The BUILDING index, if one is. */
  @Nullable SearchIndexRow building();

  List<SearchIndexRow> byState(@Param("state") String state);

  @Nullable SearchIndexRow byName(@Param("name") String name);

  /** Moves the outbox cursor of the index and notes the sync time. */
  void setCursor(@Param("name") String name, @Param("pos") OutboxPos pos);

  void setProgress(@Param("name") String name, @Param("builtUntilId") long builtUntilId, @Param("docs") long docs,
      @Param("taskKey") @Nullable String taskKey);

  void setState(@Param("name") String name, @Param("state") String state, @Param("error") @Nullable String error);

  /**
   * Sets a BUILDING index FAILED only while its task key is still {@code taskKey} (null matches null); returns the rows
   * changed, 0 when the build moved on since its row was read.
   */
  int failBuild(@Param("name") String name, @Param("taskKey") @Nullable String taskKey,
      @Param("error") String error);

  void markSwapped(@Param("name") String name);

  /** Sets or (null) clears the error of the last sync. */
  void setSyncError(@Param("name") String name, @Param("error") @Nullable String error);

  /** A web instance reading with this schema version says so now. */
  void seen(@Param("version") int version);

  List<SearchReaderRow> readers();

  /** Records the index's failure of the work, replacing an earlier one of the same index (another index's stays). */
  void recordFailure(@Param("workId") long workId, @Param("index") String index, @Param("error") String error);

  /**
   * Deletes the failures of these works recorded for this index: a work written to it is no failure of it any more,
   * whatever another index refused.
   */
  void clearFailures(@Param("index") String index, @Param("workIds") Collection<Long> workIds);

  /** Deletes every failure recorded for the index (it was retired or deleted); returns how many. */
  int deleteFailures(@Param("index") String index);

  /** The newest failures first. */
  List<SearchFailureRow> failures(@Param("limit") int limit);
}

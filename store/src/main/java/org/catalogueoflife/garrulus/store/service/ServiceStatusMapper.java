package org.catalogueoflife.garrulus.store.service;

import java.time.Instant;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.jspecify.annotations.Nullable;

@Mapper
public interface ServiceStatusMapper {

  /** Upserts the service: name, url and hold are replaced, {@code in_register} becomes true, the state is {@code UNKNOWN} on insert only. */
  void register(@Param("id") String id, @Param("name") String name, @Param("url") String url,
      @Param("holdSeconds") int holdSeconds);

  /** Flags every service not in {@code ids} as no longer registered; returns the rows changed. */
  int unregisterOthers(@Param("ids") List<String> ids);

  List<ServiceStatusRow> all();

  @Nullable ServiceStatusRow get(@Param("id") String id);

  /**
   * Writes a state change. {@code since} and {@code nextTry} are replaced as given ({@code nextTry} null clears it);
   * a null {@code lastFailureAt} or {@code lastError} keeps the stored value, which stays as history.
   */
  void transition(@Param("id") String id, @Param("state") String state, @Param("since") Instant since,
      @Param("lastFailureAt") @Nullable Instant lastFailureAt, @Param("lastError") @Nullable String lastError,
      @Param("nextTry") @Nullable Instant nextTry);

  /** Records a successful answer at {@code at}. */
  void touchOk(@Param("id") String id, @Param("at") Instant at);

  /** Asks the indexer to test the service now; only for a registered one. Returns the rows changed. */
  int requestTest(@Param("id") String id);

  /** The ids with a test requested, oldest request first. */
  List<String> testsRequested();

  /** Stores the outcome of a manual test and clears the request. */
  void testDone(@Param("id") String id, @Param("at") Instant at, @Param("result") String result);
}

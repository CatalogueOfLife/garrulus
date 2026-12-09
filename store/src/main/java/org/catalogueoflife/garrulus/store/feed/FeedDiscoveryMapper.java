package org.catalogueoflife.garrulus.store.feed;

import java.time.Instant;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.jspecify.annotations.Nullable;

@Mapper
public interface FeedDiscoveryMapper {

  /** Stores the outcome of a discovery run, replacing the journal's last one. Returns 1. */
  int upsert(@Param("sourceId") long sourceId, @Param("runAt") Instant runAt, @Param("outcome") String outcome,
      @Param("candidatesJson") String candidatesJson);

  @Nullable FeedDiscovery get(@Param("sourceId") long sourceId);

  /**
   * Followed journals (active, CORE or BROAD, not CEASED) with no FEED route in PENDING, VERIFIED or ACTIVE (a PAUSED
   * or BROKEN one does not count: discovery then refuses to add that URL again), with an id above {@code afterId}, in
   * id order.
   */
  List<Long> followedWithoutFeedRoute(@Param("afterId") long afterId, @Param("limit") int limit);

  /**
   * The same journals, only those with a discovery row to repeat: REFUSED ones last run before {@code refusedBefore},
   * the other outcomes but ROUTE_ADDED last run before {@code retryBefore}; oldest run first.
   */
  List<Long> dueForMonthly(@Param("retryBefore") Instant retryBefore, @Param("refusedBefore") Instant refusedBefore,
      @Param("limit") int limit);
}

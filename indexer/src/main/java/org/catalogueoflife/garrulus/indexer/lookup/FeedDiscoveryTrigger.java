package org.catalogueoflife.garrulus.indexer.lookup;

import org.catalogueoflife.garrulus.store.source.Source;
import org.catalogueoflife.garrulus.store.task.TaskPriority;
import org.catalogueoflife.garrulus.store.task.TaskQueue;
import org.jspecify.annotations.Nullable;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * The indexer's automatic triggers of feed discovery (a promotion by the seeding or {@code ADD_SOURCE}, the end of
 * {@code IDENTIFY_SOURCE}): only while {@code garrulus.discovery.feeds.enabled} is true (default false) and only for a
 * followed journal, an automatic {@code DISCOVER_FEEDS} ({@code auto} true) at BACKFILL, key
 * {@code discover-feeds:<id>}. Nothing calls it at startup.
 */
@Component
public class FeedDiscoveryTrigger {

  private final TaskQueue queue;
  private final boolean enabled;

  public FeedDiscoveryTrigger(TaskQueue queue, @Value("${garrulus.discovery.feeds.enabled:false}") boolean enabled) {
    this.queue = queue;
    this.enabled = enabled;
  }

  /** Queues discovery for a journal that just became followed, or was just identified; true when queued. */
  public boolean followed(@Nullable Source s) {
    if (!enabled || !DiscoverFeedsHandler.followed(s)) return false;
    DiscoverFeedsHandler.enqueue(queue, s.id(), true, TaskPriority.BACKGROUND);
    return true;
  }
}

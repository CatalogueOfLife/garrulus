package org.catalogueoflife.garrulus.indexer.lookup;

import java.util.List;
import org.catalogueoflife.garrulus.finder.api.FinderJson;
import org.catalogueoflife.garrulus.indexer.task.TaskHandler;
import org.catalogueoflife.garrulus.store.feed.FeedDiscoveryMapper;
import org.catalogueoflife.garrulus.store.task.Task;
import org.catalogueoflife.garrulus.store.task.TaskQueue;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;

/**
 * {@code DISCOVER_FEEDS_ALL}, payload {@code {"afterId":0,"batch":200}}: the sweep an admin starts (never a deploy, a
 * migration or a cron). Enqueues {@code DISCOVER_FEEDS} ({@code auto} false, so it runs whatever the switch says; key
 * {@code discover-feeds:<id>:manual}, so an automatic task waiting in the queue never swallows it) for the next
 * {@code batch} (1 to {@value #MAX_BATCH}) followed journals without a usable feed route
 * ({@link FeedDiscoveryMapper#followedWithoutFeedRoute}) in id order, then itself for the next batch (key
 * {@code discover-feeds-all:<last id>}) while batches come back full. Both at the sweep task's own priority: queued at
 * REPROCESS, the sweep runs ahead of a snapshot backfill's BACKFILL tasks (the {@code DISCOVER_FEEDS} type limit keeps
 * it from taking every worker).
 */
@Component
public class DiscoverFeedsAllHandler implements TaskHandler {

  public static final String TYPE = "DISCOVER_FEEDS_ALL";
  static final int DEFAULT_BATCH = 200;
  static final int MAX_BATCH = 5000;
  private static final Logger LOG = LoggerFactory.getLogger(DiscoverFeedsAllHandler.class);

  private final FeedDiscoveryMapper discoveries;
  private final TaskQueue queue;

  public DiscoverFeedsAllHandler(FeedDiscoveryMapper discoveries, TaskQueue queue) {
    this.discoveries = discoveries;
    this.queue = queue;
  }

  @Override
  public String type() {
    return TYPE;
  }

  @Override
  public void handle(Task task) {
    JsonNode p = FinderJson.mapper().readTree(task.payload());
    long afterId = Math.max(0, p.path("afterId").asLong(0));
    int batch = Math.clamp(p.path("batch").asInt(DEFAULT_BATCH), 1, MAX_BATCH);
    List<Long> ids = discoveries.followedWithoutFeedRoute(afterId, batch);
    for (long id : ids) {
      DiscoverFeedsHandler.enqueue(queue, id, false, task.priority());
    }
    if (ids.size() == batch) {
      long last = ids.getLast();
      queue.enqueue(TYPE, "{\"afterId\":" + last + ",\"batch\":" + batch + "}", task.priority(),
          "discover-feeds-all:" + last);
    }
    LOG.info("{} after {}: {} DISCOVER_FEEDS enqueued{}", TYPE, afterId, ids.size(),
        ids.size() == batch ? ", next batch queued" : ", sweep done");
  }
}

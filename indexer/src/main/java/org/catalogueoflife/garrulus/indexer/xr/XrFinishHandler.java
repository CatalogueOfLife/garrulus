package org.catalogueoflife.garrulus.indexer.xr;

import java.util.List;
import java.util.Set;
import org.catalogueoflife.garrulus.finder.api.FinderJson;
import org.catalogueoflife.garrulus.indexer.match.MatchPendingHandler;
import org.catalogueoflife.garrulus.indexer.stats.RebuildStatsHandler;
import org.catalogueoflife.garrulus.indexer.task.TaskHandler;
import org.catalogueoflife.garrulus.store.index.IndexMapper;
import org.catalogueoflife.garrulus.store.index.XrRelease;
import org.catalogueoflife.garrulus.store.task.Task;
import org.catalogueoflife.garrulus.store.task.TaskPriority;
import org.catalogueoflife.garrulus.store.task.TaskQueue;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * {@code XR_FINISH}, payload {@code {"key":k,"skipped":[ids]}} ({@code skipped}: the works that could not be placed in k,
 * usually none), enqueued by the last {@code XR_REPLACE}. While k is the current release
 * in state {@code SWITCHING}: (1) the follow check ({@link FollowCheck}; a CLB outage defers the task, k stays
 * {@code SWITCHING}); then, without a lock, the count of listed works with a pending re-index not placed in k is logged
 * and {@code MATCH_NAMES} is enqueued for every pending work that has none ({@link MatchPendingHandler}, at
 * {@code REPROCESS}); then, in one transaction with the releases locked: if a listed work other than the skipped ones is still not placed in k,
 * {@code XR_REPLACE} is enqueued again instead of finishing; else (2) {@code REBUILD_STATS} is enqueued at
 * {@code REPROCESS} and (3) k becomes {@code CURRENT}, with the skipped works in its
 * note and as an ERROR in the log: they keep their old placement until the next switch or their next indexing; (4) the {@code name_match} rows of every release but k and the one it
 * replaced ({@code previous} in its note) are deleted, outside that lock: they are only a cache, and the lock would
 * hold up every match insert. Without a {@code previous} nothing is deleted. A redelivery once k is {@code CURRENT}
 * only repeats (4). No hit comes from it.
 */
@Component
public class XrFinishHandler implements TaskHandler {

  public static final String TYPE = "XR_FINISH";
  static final String CURRENT = "CURRENT";
  /** At most this many pending works without MATCH_NAMES get one per XR_FINISH. */
  static final int SWEEP_LIMIT = 100_000;

  private static final Logger LOG = LoggerFactory.getLogger(XrFinishHandler.class);

  private final IndexMapper index;
  private final FollowCheck follows;
  private final TaskQueue queue;
  private final TransactionTemplate tx;
  private final MatchPendingHandler matchPending;

  public XrFinishHandler(IndexMapper index, FollowCheck follows, TaskQueue queue, TransactionTemplate tx,
      MatchPendingHandler matchPending) {
    this.index = index;
    this.follows = follows;
    this.queue = queue;
    this.tx = tx;
    this.matchPending = matchPending;
  }

  @Override
  public String type() {
    return TYPE;
  }

  @Override
  public void handle(Task task) throws Exception {
    JsonNode p = FinderJson.mapper().readTree(task.payload());
    int key = XrSwitchHandler.key(p, TYPE);
    XrRelease r = index.release(key);
    if (r != null && r.current() && CURRENT.equals(r.state())) {
      prune(r); // a redelivery after the state change
      return;
    }
    if (!XrReplaceHandler.switching(key, r, TYPE)) return;
    Set<Long> skipped = XrReplaceHandler.skipped(p);
    follows.run(r);
    // outside the release lock: a full scan of the work table must not hold up indexing
    long pending = index.countPendingUnplaced(key);
    if (pending > 0) {
      LOG.info("XR release {}: {} listed works with a pending re-index are not placed in it yet; their MATCH_NAMES "
          + "places them", key, pending);
    }
    int swept = matchPending.enqueueMissing(SWEEP_LIMIT, TaskPriority.REPROCESS, task.runAfter());
    if (swept >= SWEEP_LIMIT) {
      LOG.warn("XR release {}: {} or more pending works had no MATCH_NAMES; run MATCH_PENDING for the rest", key,
          SWEEP_LIMIT);
    }
    Boolean done = tx.execute(s -> {
      index.lockReleases();
      XrRelease now = index.release(key);
      if (!XrReplaceHandler.switching(key, now, TYPE)) return false;
      // under the release lock: an indexing transaction still writing the old release has committed by now
      if (!index.unplacedWorkIds(key, 1, skipped).isEmpty()) {
        queue.enqueue(XrReplaceHandler.TYPE, XrReplaceHandler.payload(key, null, skipped), TaskPriority.REPROCESS,
            "xr-replace:" + key + ":t" + task.id(), task.runAfter());
        LOG.info("XR_FINISH of release {}: works were placed in another release meanwhile, re-placing them first",
            key);
        return false;
      }
      queue.enqueue(RebuildStatsHandler.TYPE, "{}", TaskPriority.REPROCESS, "stats:xr:" + key, task.runAfter());
      index.setReleaseState(key, CURRENT, withSkipped(now.note(), skipped));
      return true;
    });
    if (!Boolean.TRUE.equals(done)) return;
    LOG.info("XR release {} ({}) is CURRENT: the switch has ended", key, r.alias());
    if (!skipped.isEmpty()) {
      LOG.error("{} works could not be placed in XR release {} and keep their old placement: {}", skipped.size(), key,
          skipped);
    }
    prune(r);
  }

  private static @Nullable String withSkipped(@Nullable String note, Set<Long> skipped) {
    if (skipped.isEmpty()) return note;
    ObjectNode o = XrSwitchHandler.note(note);
    ArrayNode ids = o.putArray("skipped");
    skipped.forEach(ids::add);
    return o.toString();
  }

  /** Deletes the matches of every release but r and the one it replaced; keeps all if that one is unknown. */
  private void prune(XrRelease r) {
    JsonNode previous = XrSwitchHandler.note(r.note()).path(XrGateHandler.PREVIOUS);
    if (!previous.isNumber()) {
      LOG.info("XR release {}: the release it replaced is not recorded, so no old matches are deleted", r.key());
      return;
    }
    int deleted = index.deleteMatchesExcept(List.of(r.key(), previous.asInt()));
    LOG.info("Deleted {} name matches of releases other than {} and {}", deleted, r.key(), previous.asInt());
  }
}

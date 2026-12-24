package org.catalogueoflife.garrulus.indexer.stats;

import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.concurrent.locks.ReentrantLock;
import org.catalogueoflife.garrulus.finder.salience.SalienceProperties;
import org.catalogueoflife.garrulus.indexer.index.RescoreHandler;
import org.catalogueoflife.garrulus.indexer.task.TaskHandler;
import org.catalogueoflife.garrulus.store.stats.StatsMapper;
import org.catalogueoflife.garrulus.store.task.Task;
import org.catalogueoflife.garrulus.store.task.TaskMapper;
import org.catalogueoflife.garrulus.store.task.TaskPriority;
import org.catalogueoflife.garrulus.store.task.TaskQueue;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * {@code REBUILD_STATS}, payload {@code {}}, dedup key {@code stats:<date>}. Rebuilds {@code name_ubiquity} (last 5
 * calendar years), {@code taxon_stats} and the language breakdowns {@code taxon_language_stats} and {@code language_stats}, enqueues {@code RESCORE_SALIENCE} (REPROCESS, dedup
 * {@code rescore:changed:<date>}) when a name's ubiquity penalty changed since it was last scored and no such run is
 * queued or running, and enqueues
 * {@code CATEGORISE_SOURCES} with this task's priority and run_after, and {@code REBUILD_COLLECTIONS} (BACKGROUND, dedup
 * {@code collections:rebuild:<date>}, the key of the admin's too). Every step is a full rebuild, so a repeat is
 * harmless. The public tables are computed into staging tables, minutes in which no transaction is open that the search
 * sync would have to wait for, and published in one short transaction. One rebuild at a time (the nightly one and that of
 * an XR switch share the staging tables). The spool is purged by {@code Spool} itself.
 */
@Component
public class RebuildStatsHandler implements TaskHandler {

  public static final String TYPE = "REBUILD_STATS";

  private static final Logger LOG = LoggerFactory.getLogger(RebuildStatsHandler.class);

  private final StatsMapper stats;
  private final TaskQueue queue;
  private final TaskMapper tasks;
  private final Clock clock;
  private final SalienceProperties props;
  private final TransactionTemplate tx;
  /** The staging tables hold one rebuild; one indexer runs, so a lock in this JVM is enough. */
  private final ReentrantLock one = new ReentrantLock();

  public RebuildStatsHandler(StatsMapper stats, TaskQueue queue, TaskMapper tasks, Clock clock,
      SalienceProperties props, TransactionTemplate tx) {
    this.tasks = tasks;
    this.tx = tx;
    this.props = props;
    this.stats = stats;
    this.queue = queue;
    this.clock = clock;
  }

  @Override
  public String type() {
    return TYPE;
  }

  @Override
  public void handle(Task task) throws InterruptedException {
    LocalDate today = LocalDate.now(clock.withZone(ZoneOffset.UTC));
    int ubiquity = stats.rebuildUbiquity(today.getYear() - 4);
    int[] rows;
    one.lockInterruptibly();
    try {
      rows = rebuildPublic();
    } finally {
      one.unlock();
    }
    LOG.info("Rebuilt name_ubiquity ({} rows); rows changed in taxon_stats: {}, taxon_language_stats: {}, "
        + "language_stats: {}, taxon_node: {}, source_taxon_stats: {}", ubiquity, rows[0], rows[1], rows[2], rows[3],
        rows[4]);
    // the ubiquity feeds salience: rescore the works with a name whose penalty moved since it was last scored
    // one run at a time: the names that changed under a running one stay changed for the run of the next night
    if (tasks.countLive(RescoreHandler.TYPE, null) == 0
        && stats.changedUbiquityCount(props.ubiquityFullShare(), RescoreHandler.CHANGE_THRESHOLD) > 0) {
      queue.enqueue("RESCORE_SALIENCE", "{\"afterId\":0}", TaskPriority.REPROCESS, "rescore:changed:" + today,
          task.runAfter());
    }
    queue.enqueue("CATEGORISE_SOURCES", "{}", task.priority(), "categorise:" + today, task.runAfter());
    // the domain collections and rule members follow the journals' hosts and follow states; BACKGROUND like the admin's
    queue.enqueue("REBUILD_COLLECTIONS", "{}", TaskPriority.BACKGROUND, "collections:rebuild:" + today, task.runAfter());
  }

  /** The five public tables; returns the rows changed in each. */
  private int[] rebuildPublic() {
    stats.clearStages();
    long computed = (long) stats.stageTaxonStats() + stats.stageTaxonLanguageStats() + stats.stageLanguageStats()
        + stats.stageTaxonNodes() + stats.stageSourceTaxonStats();
    // the public statistics and the taxon tree change together: a reader never sees one rebuilt and another not
    int[] rows = tx.execute(s -> {
      long staged = stats.stagedRows();
      if (staged != computed) { // unlogged tables: a crash of Postgres meanwhile emptied them
        throw new IllegalStateException("The staged statistics have " + staged + " rows, " + computed + " were computed");
      }
      return new int[] {stats.publishTaxonStats(), stats.publishTaxonLanguageStats(), stats.publishLanguageStats(),
          stats.publishTaxonNodes(), stats.publishSourceTaxonStats()};
    });
    stats.clearStages();
    return rows;
  }
}

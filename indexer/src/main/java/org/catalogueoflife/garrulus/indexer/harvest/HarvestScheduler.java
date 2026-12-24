package org.catalogueoflife.garrulus.indexer.harvest;

import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneOffset;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.catalogueoflife.garrulus.indexer.source.SeedSourcesHandler;
import org.catalogueoflife.garrulus.store.harvest.HarvestRunMapper;
import org.catalogueoflife.garrulus.store.task.TaskMapper;
import org.catalogueoflife.garrulus.store.task.TaskPriority;
import org.catalogueoflife.garrulus.store.task.TaskQueue;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.env.Environment;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Enqueues the periodic tasks; the handlers do the work. Everything is UTC, and every dedup key carries the date, so
 * a second trigger of the same day (a second instance, a restart) adds nothing. Off unless
 * {@code garrulus.harvest.enabled=true}; the flag is read when a job fires, so it can change at run time. Tasks
 * enqueued by hand through the admin endpoint run regardless.
 *
 * <p>An OpenAlex window is skipped while a chain of that window is still QUEUED or RUNNING (continuation tasks of a
 * long run, or one deferred by a spent budget or an outage), so that a run that outlasts a day is not started a second
 * time on top of itself; the windows overlap, so the next fire covers what was skipped. The check is a payload match
 * through {@link TaskMapper#countLive}, not a dedup-key prefix, because the continuation keys carry the window start,
 * not the day the chain was scheduled. Crossref days do not overlap, so Crossref is never skipped but catches up
 * ({@link #crossref}).
 */
@Component
public class HarvestScheduler {

  static final String ENABLED = "garrulus.harvest.enabled";
  static final int CROSSREF_CATCH_UP_DAYS = 14;
  static final int PURGE_DAYS = 14;
  static final int RUN_DAYS = 90;
  private static final Logger LOG = LoggerFactory.getLogger(HarvestScheduler.class);

  private final TaskQueue queue;
  private final TaskMapper tasks;
  private final HarvestRunMapper runs;
  private final Clock clock;
  private final Environment env;

  public HarvestScheduler(TaskQueue queue, TaskMapper tasks, HarvestRunMapper runs, Clock clock, Environment env) {
    this.queue = queue;
    this.tasks = tasks;
    this.runs = runs;
    this.clock = clock;
    this.env = env;
  }

  private boolean enabled() {
    return env.getProperty(ENABLED, Boolean.class, false);
  }

  private LocalDate today() {
    return LocalDate.now(clock.withZone(ZoneOffset.UTC));
  }

  @Scheduled(cron = "${garrulus.harvest.openalex-cron:0 0 2 * * *}", zone = "UTC")
  @SchedulerLock(name = "harvest-openalex-live", lockAtLeastFor = "PT1M")
  public void liveOpenAlex() {
    openAlex("LIVE");
  }

  @Scheduled(cron = "${garrulus.harvest.sweep-cron:0 0 4 * * SUN}", zone = "UTC")
  @SchedulerLock(name = "harvest-openalex-sweep", lockAtLeastFor = "PT1M")
  public void sweepOpenAlex() {
    openAlex("SWEEP");
  }

  private void openAlex(String window) {
    if (!enabled()) {
      return;
    }
    if (tasks.countLive(OpenAlexHarvestHandler.TYPE, window) > 0) {
      LOG.info("{} OpenAlex harvest of {} not scheduled: the previous one is still queued or running", window,
          today());
      return;
    }
    queue.enqueue(OpenAlexHarvestHandler.TYPE, "{\"window\":\"" + window + "\"}", TaskPriority.LIVE,
        "harvest:openalex:" + window + ":" + today());
  }

  /**
   * Crossref changes, one day behind so that each day is complete: every day from the one after the latest CROSSREF
   * run's window (runs that FAILED do not count) up to yesterday, at most {@value #CROSSREF_CATCH_UP_DAYS} days back;
   * only yesterday when there is no run yet. Each day has its own dedup key, so a second fire adds nothing while that
   * day is queued or running, and a day that is still harvesting does not hold up the next one.
   */
  @Scheduled(cron = "${garrulus.harvest.crossref-cron:0 0 3 * * *}", zone = "UTC")
  @SchedulerLock(name = "harvest-crossref", lockAtLeastFor = "PT1M")
  public void crossref() {
    if (!enabled()) {
      return;
    }
    LocalDate yesterday = today().minusDays(1);
    LocalDate latest = runs.latestWindowTo("CROSSREF");
    LocalDate first = latest == null ? yesterday : latest.plusDays(1);
    LocalDate cap = yesterday.minusDays(CROSSREF_CATCH_UP_DAYS - 1);
    if (first.isBefore(cap)) {
      LOG.warn("Crossref harvest missed the days {} to {}; only the last {} days are caught up", first,
          cap.minusDays(1), CROSSREF_CATCH_UP_DAYS);
      first = cap;
    }
    for (LocalDate d = first; !d.isAfter(yesterday); d = d.plusDays(1)) {
      queue.enqueue(CrossrefHarvestHandler.TYPE, "{\"date\":\"" + d + "\"}", TaskPriority.LIVE,
          "harvest:crossref:" + d);
    }
  }

  @Scheduled(cron = "0 30 3 * * *", zone = "UTC")
  @SchedulerLock(name = "openalex-recheck", lockAtLeastFor = "PT1M")
  public void recheck() {
    if (!enabled()) {
      return;
    }
    queue.enqueue(OpenAlexRecheckHandler.TYPE, "{}", TaskPriority.LIVE, "openalex-recheck:" + today());
  }

  /**
   * Daily: deletes DONE tasks older than {@value #PURGE_DAYS} days (DEAD ones stay for inspection). Not behind the
   * harvest switch: the table keeps growing whenever tasks run, however they were enqueued.
   */
  @Scheduled(cron = "0 0 5 * * *", zone = "UTC")
  @SchedulerLock(name = "task-purge", lockAtLeastFor = "PT1M")
  public void purgeDoneTasks() {
    int n = queue.purgeDone(Duration.ofDays(PURGE_DAYS));
    if (n > 0) LOG.info("Purged {} DONE tasks older than {} days", n, PURGE_DAYS);
  }

  /** Daily: deletes harvest runs that ended more than {@value #RUN_DAYS} days ago; not behind the harvest switch either. */
  @Scheduled(cron = "0 10 5 * * *", zone = "UTC")
  @SchedulerLock(name = "harvest-run-purge", lockAtLeastFor = "PT1M")
  public void purgeOldRuns() {
    int n = runs.purge(clock.instant().minus(Duration.ofDays(RUN_DAYS)));
    if (n > 0) LOG.info("Purged {} harvest runs older than {} days", n, RUN_DAYS);
  }

  /** Monthly: new journals appear in the registry as CANDIDATE or higher. */
  @Scheduled(cron = "0 0 1 1 * *", zone = "UTC")
  @SchedulerLock(name = "seed-sources", lockAtLeastFor = "PT1M")
  public void seedSources() {
    if (!enabled()) {
      return;
    }
    queue.enqueue(SeedSourcesHandler.TYPE, "{}", TaskPriority.LIVE, "seed-sources:" + YearMonth.from(today()));
  }
}

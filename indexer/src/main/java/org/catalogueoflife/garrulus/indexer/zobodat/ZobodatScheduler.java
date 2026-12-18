package org.catalogueoflife.garrulus.indexer.zobodat;

import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.catalogueoflife.garrulus.store.task.TaskMapper;
import org.catalogueoflife.garrulus.store.task.TaskPriority;
import org.catalogueoflife.garrulus.store.task.TaskQueue;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.env.Environment;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * The weekly {@code ZOBODAT_SERIES} run ({@code garrulus.zobodat.series-cron}, default Sunday 03:00 UTC; {@code -} = off),
 * behind {@code garrulus.harvest.enabled} and {@code garrulus.zobodat.enabled}: with either off nothing is queued. A run
 * still queued or running (one task per series, so it takes a while at one request a second) is not started on top of
 * itself.
 */
@Component
public class ZobodatScheduler {

  private static final Logger LOG = LoggerFactory.getLogger(ZobodatScheduler.class);

  private final ZobodatProperties props;
  private final TaskQueue queue;
  private final TaskMapper tasks;
  private final Environment env;

  public ZobodatScheduler(ZobodatProperties props, TaskQueue queue, TaskMapper tasks, Environment env) {
    this.props = props;
    this.queue = queue;
    this.tasks = tasks;
    this.env = env;
  }

  @Scheduled(cron = "${garrulus.zobodat.series-cron:0 0 3 * * SUN}", zone = "UTC")
  @SchedulerLock(name = "zobodat-series", lockAtLeastFor = "PT1M")
  public void series() {
    enqueue();
  }

  /** Queues the first task of a run; returns false when a switch is off or a run is still going. */
  boolean enqueue() {
    if (!props.enabled() || !env.getProperty("garrulus.harvest.enabled", Boolean.class, false)) return false;
    if (tasks.countLive(ZobodatSeriesHandler.TYPE, null) > 0) {
      LOG.info("ZOBODAT series run not started: the previous one is still queued or running");
      return false;
    }
    queue.enqueue(ZobodatSeriesHandler.TYPE, ZobodatSeriesHandler.startPayload(), TaskPriority.BACKGROUND,
        ZobodatSeriesHandler.START_KEY);
    return true;
  }
}

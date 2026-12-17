package org.catalogueoflife.garrulus.indexer.licence;

import java.time.Clock;
import java.time.YearMonth;
import java.time.ZoneOffset;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.catalogueoflife.garrulus.store.task.TaskPriority;
import org.catalogueoflife.garrulus.store.task.TaskQueue;
import org.springframework.core.env.Environment;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Queues the monthly {@code LICENCE_PAGE_CHECK} ({@code garrulus.licences.page-check-cron}, {@code 0 0 4 1 * *} UTC,
 * {@code -} switches it off; key {@code licence-page-check:<yyyy-MM>}), behind {@code garrulus.harvest.enabled}: it
 * reads publishers' pages like a harvest.
 */
@Component
public class LicencePageCheckScheduler {

  private final TaskQueue queue;
  private final Clock clock;
  private final Environment env;

  public LicencePageCheckScheduler(TaskQueue queue, Clock clock, Environment env) {
    this.queue = queue;
    this.clock = clock;
    this.env = env;
  }

  @Scheduled(cron = "${garrulus.licences.page-check-cron:0 0 4 1 * *}", zone = "UTC")
  @SchedulerLock(name = "licence-page-check", lockAtLeastFor = "PT1M")
  public void check() {
    if (!env.getProperty("garrulus.harvest.enabled", Boolean.class, false)) return;
    queue.enqueue(LicencePageCheckHandler.TYPE, "{}", TaskPriority.BACKGROUND,
        "licence-page-check:" + YearMonth.now(clock.withZone(ZoneOffset.UTC)));
  }
}

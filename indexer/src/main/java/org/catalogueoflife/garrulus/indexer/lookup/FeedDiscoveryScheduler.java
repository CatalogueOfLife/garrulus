package org.catalogueoflife.garrulus.indexer.lookup;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.catalogueoflife.garrulus.store.feed.FeedDiscoveryMapper;
import org.catalogueoflife.garrulus.store.task.TaskPriority;
import org.catalogueoflife.garrulus.store.task.TaskQueue;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.env.Environment;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Monthly ({@code garrulus.discovery.feeds.cron}, default {@code 0 0 2 2 * *} UTC), behind {@code
 * garrulus.harvest.enabled} and {@code garrulus.discovery.feeds.enabled} (both default false): an automatic {@code
 * DISCOVER_FEEDS} at BACKFILL for up to {@value #LIMIT} followed journals without a usable feed route whose last
 * discovery is due ({@link FeedDiscoveryMapper#dueForMonthly}: older than {@value #RETRY_DAYS} days, a refusal older
 * than {@value #REFUSED_DAYS} days). A journal discovery never ran for is not due: switching discovery on never starts
 * the full sweep by itself ({@code DISCOVER_FEEDS_ALL} is the admin's).
 */
@Component
public class FeedDiscoveryScheduler {

  static final String HARVEST = "garrulus.harvest.enabled";
  static final String SWITCH = "garrulus.discovery.feeds.enabled";
  static final int RETRY_DAYS = 90;
  static final int REFUSED_DAYS = 180;
  static final int LIMIT = 5000;
  private static final Logger LOG = LoggerFactory.getLogger(FeedDiscoveryScheduler.class);

  private final FeedDiscoveryMapper discoveries;
  private final TaskQueue queue;
  private final Clock clock;
  private final Environment env;

  public FeedDiscoveryScheduler(FeedDiscoveryMapper discoveries, TaskQueue queue, Clock clock, Environment env) {
    this.discoveries = discoveries;
    this.queue = queue;
    this.clock = clock;
    this.env = env;
  }

  @Scheduled(cron = "${garrulus.discovery.feeds.cron:0 0 2 2 * *}", zone = "UTC")
  @SchedulerLock(name = "discover-feeds", lockAtLeastFor = "PT1M")
  public void monthly() {
    if (!env.getProperty(HARVEST, Boolean.class, false) || !env.getProperty(SWITCH, Boolean.class, false)) return;
    Instant now = clock.instant();
    List<Long> due = discoveries.dueForMonthly(now.minus(Duration.ofDays(RETRY_DAYS)),
        now.minus(Duration.ofDays(REFUSED_DAYS)), LIMIT);
    for (long id : due) {
      DiscoverFeedsHandler.enqueue(queue, id, true, TaskPriority.BACKGROUND);
    }
    LOG.info("Monthly feed discovery: {} DISCOVER_FEEDS enqueued", due.size());
  }
}

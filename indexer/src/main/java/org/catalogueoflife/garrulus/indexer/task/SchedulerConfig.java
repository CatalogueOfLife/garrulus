package org.catalogueoflife.garrulus.indexer.task;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;

/**
 * Four schedulers, so that no scheduled job can stop the task queue. Spring's default is one thread for every
 * {@code @Scheduled} method: a cron job that hung or ran long (a slow query, a lock wait) then also held back the
 * dispatcher's poll, and tasks that became due after the queue had run dry would stay QUEUED with nothing RUNNING.
 * The dispatcher's poll, heartbeat and stale requeue run on {@link #DISPATCHER}, a thread of their own; every other
 * {@code @Scheduled} method runs on {@code taskScheduler} with {@code garrulus.indexer.scheduler-threads} threads
 * (default 1: the cron jobs run one after the other, as before); the service "Test now" poller has {@link #SERVICES}
 * and the search sync {@link #SEARCH}.
 * Declaring one scheduler bean turns Spring Boot's auto-configured one off, so all are declared here, and the bean
 * name {@code taskScheduler} makes it the default.
 */
@Configuration
public class SchedulerConfig {

  /** The scheduler of {@link TaskDispatcher}'s own scheduled methods. */
  public static final String DISPATCHER = "taskDispatcherScheduler";

  /** The scheduler of the service "Test now" poller: a thread of its own, so no other job can delay a test. */
  public static final String SERVICES = "serviceTestScheduler";

  /** The scheduler of the search sync (outbox to Elasticsearch): a thread of its own, a slow bulk delays no other job. */
  public static final String SEARCH = "searchSyncScheduler";

  /** The default scheduler of the cron jobs and every other {@code @Scheduled} method. */
  @Bean(name = "taskScheduler")
  ThreadPoolTaskScheduler taskScheduler(@Value("${garrulus.indexer.scheduler-threads:1}") int threads) {
    return scheduler("scheduling-", threads);
  }

  @Bean(name = DISPATCHER)
  ThreadPoolTaskScheduler taskDispatcherScheduler() {
    return scheduler("task-dispatcher-", 1);
  }

  @Bean(name = SERVICES)
  ThreadPoolTaskScheduler serviceTestScheduler() {
    return scheduler("service-test-", 1);
  }

  @Bean(name = SEARCH)
  ThreadPoolTaskScheduler searchSyncScheduler() {
    return scheduler("search-sync-", 1);
  }

  private static ThreadPoolTaskScheduler scheduler(String prefix, int threads) {
    if (threads < 1) throw new IllegalArgumentException("A scheduler needs at least one thread: " + threads);
    ThreadPoolTaskScheduler s = new ThreadPoolTaskScheduler();
    s.setPoolSize(threads);
    s.setThreadNamePrefix(prefix);
    return s;
  }
}

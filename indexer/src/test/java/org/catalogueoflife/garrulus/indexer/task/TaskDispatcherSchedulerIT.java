package org.catalogueoflife.garrulus.indexer.task;

import static java.util.concurrent.TimeUnit.SECONDS;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import java.time.Instant;
import java.util.concurrent.CountDownLatch;
import org.catalogueoflife.garrulus.indexer.AbstractPostgresIT;
import org.catalogueoflife.garrulus.store.task.Task;
import org.catalogueoflife.garrulus.store.task.TaskMapper;
import org.catalogueoflife.garrulus.store.task.TaskPriority;
import org.catalogueoflife.garrulus.store.task.TaskQueue;
import org.catalogueoflife.garrulus.store.task.TaskState;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.TestPropertySource;

/**
 * A scheduled job that hangs holds the only cron thread; a task that becomes due afterwards (nothing is due when the
 * job starts, so no finished task can claim it) must still be claimed by the dispatcher's poll on its own thread.
 */
@Import({ClearTasksAtStartup.class, TaskDispatcherSchedulerIT.Config.class})
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@TestPropertySource(properties = {
    "garrulus.indexer.workers=2",
    "garrulus.indexer.scheduler-threads=1"})
class TaskDispatcherSchedulerIT extends AbstractPostgresIT {

  static final CountDownLatch BLOCKED = new CountDownLatch(1);
  static final CountDownLatch RELEASE = new CountDownLatch(1);

  @TestConfiguration
  static class Config {
    @Bean
    TaskHandler quickHandler() {
      return new TaskHandler() {
        @Override public String type() {
          return "QUICK";
        }

        @Override public void handle(Task task) {
        }
      };
    }

    @Bean
    HangingJob hangingJob() {
      return new HangingJob();
    }
  }

  /** Holds the cron scheduler's thread until the test is over. */
  static class HangingJob {
    @Scheduled(fixedDelay = 50)
    void hang() throws InterruptedException {
      BLOCKED.countDown();
      RELEASE.await();
    }
  }

  @Autowired TaskQueue queue;
  @Autowired TaskMapper mapper;

  @AfterAll
  static void release() {
    RELEASE.countDown();
  }

  @Test
  void taskBecomingDueWhileACronJobHangsIsClaimed() throws InterruptedException {
    assertThat(BLOCKED.await(10, SECONDS)).isTrue();
    long id = queue.enqueue("QUICK", "{}", TaskPriority.LIVE, null, Instant.now().plusSeconds(1));
    await().atMost(10, SECONDS).until(() -> mapper.get(id).state() == TaskState.DONE);
  }
}

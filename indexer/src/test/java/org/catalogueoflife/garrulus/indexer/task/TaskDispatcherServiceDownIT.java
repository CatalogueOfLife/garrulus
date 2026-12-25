package org.catalogueoflife.garrulus.indexer.task;

import static java.util.concurrent.TimeUnit.SECONDS;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import java.net.URI;
import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.atomic.AtomicInteger;
import org.catalogueoflife.garrulus.indexer.AbstractPostgresIT;
import org.catalogueoflife.garrulus.indexer.service.ServiceDown;
import org.catalogueoflife.garrulus.indexer.service.ServiceRegister;
import org.catalogueoflife.garrulus.store.task.Task;
import org.catalogueoflife.garrulus.store.task.TaskMapper;
import org.catalogueoflife.garrulus.store.task.TaskPriority;
import org.catalogueoflife.garrulus.store.task.TaskQueue;
import org.catalogueoflife.garrulus.store.task.TaskState;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.TestPropertySource;

@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
// The tests release the waiting tasks themselves. ChecklistBank needs an authority of its own to be in the register, where
// the other services share AbstractPostgresIT.UNROUTABLE.
@TestPropertySource(properties = {"garrulus.indexer.workers=8", "garrulus.indexer.release-interval=1h",
    "garrulus.clb.base-url=http://127.0.0.1:2"})
@Import({ClearTasksAtStartup.class, TaskDispatcherServiceDownIT.Config.class})
class TaskDispatcherServiceDownIT extends AbstractPostgresIT {

  static final Instant NEXT_TRY = Instant.now().plus(Duration.ofMinutes(10));
  static final AtomicInteger FLAKY_CALLS = new AtomicInteger();
  /** The handler of SD_FLAKY throws this many times, then succeeds. */
  static final int FLAKY_THROWS = 6;

  static ServiceDown down(Instant nextTry) {
    return new ServiceDown("CLB", "ChecklistBank", URI.create("https://api.checklistbank.org/match"),
        Instant.now().minus(Duration.ofMinutes(5)), nextTry);
  }

  @TestConfiguration
  static class Config {
    @Bean
    TaskHandler sdDirectHandler() {
      return handler("SD_DIRECT", () -> {
        throw down(NEXT_TRY);
      });
    }

    @Bean
    TaskHandler sdWrappedHandler() {
      return handler("SD_WRAPPED", () -> {
        throw new ServiceOutageException("x", Instant.now().plus(Duration.ofMinutes(30)), down(NEXT_TRY));
      });
    }

    /** Meets the held service until it is up. */
    @Bean
    TaskHandler sdWaitingHandler() {
      return handler("SD_WAITING", () -> {
        if (!up) throw down(NEXT_TRY);
      });
    }

    /** A hold that is over by the time the task is deferred: the task is due again at once. */
    @Bean
    TaskHandler sdFlakyHandler() {
      return handler("SD_FLAKY", () -> {
        if (FLAKY_CALLS.incrementAndGet() <= FLAKY_THROWS) throw down(Instant.now().minus(Duration.ofMinutes(5)));
      });
    }
  }

  static volatile boolean up;

  private static TaskHandler handler(String type, Runnable body) {
    return new TaskHandler() {
      @Override public String type() {
        return type;
      }

      @Override public void handle(Task task) {
        body.run();
      }
    };
  }

  @Autowired TaskQueue queue;
  @Autowired TaskMapper mapper;
  @Autowired JdbcTemplate jdbc;
  @Autowired TaskDispatcher dispatcher;
  @Autowired ServiceRegister services;

  @BeforeEach
  void reset() {
    jdbc.update("DELETE FROM task");
    FLAKY_CALLS.set(0);
    up = false;
  }

  private int count(String where) {
    return jdbc.queryForObject("SELECT count(*) FROM task WHERE type = 'SD_WAITING' AND " + where, Integer.class);
  }

  @Test
  void onlyTheFirstTasksComeBackAfterTheHoldTheOthersWhenTheServiceIsUp() {
    services.tested("CLB", false, "HTTP 503");
    assertThat(services.byId("CLB")).isNotNull();
    assertThat(services.notDown()).doesNotContain("CLB");
    int tasks = 60;
    for (int i = 0; i < tasks; i++) queue.enqueue("SD_WAITING", "{}", TaskPriority.LIVE, null);
    await().atMost(20, SECONDS).until(() -> count("state = 'QUEUED' AND waits_for = 'CLB'") == tasks);
    long soon = jdbc.queryForObject("SELECT count(*) FROM task WHERE type = 'SD_WAITING' AND run_after <= ?", Long.class,
        java.sql.Timestamp.from(NEXT_TRY.plusSeconds(61)));
    // the scouts, and of the 40 others the rare one whose random time in 6 hours is within the first minute (or a scout
    // of another test's hold of this service)
    assertThat(soon).isBetween(1L, TaskDispatcher.SCOUTS + 5L);
    assertThat(count("run_after > now() + interval '6 hours 12 minutes'")).isZero();

    dispatcher.release();
    assertThat(count("waits_for = 'CLB'")).as("still down").isEqualTo(tasks);

    up = true;
    services.tested("CLB", true, "HTTP 200");
    dispatcher.release();
    await().atMost(20, SECONDS).until(() -> count("state = 'DONE' AND waits_for IS NULL AND attempts = 1") == tasks);
  }

  private void assertDeferredToNextTry(long id) {
    await().atMost(10, SECONDS).until(() -> mapper.get(id).runAfter() != null
        && !mapper.get(id).runAfter().isBefore(NEXT_TRY.minusSeconds(1)));
    Task t = mapper.get(id);
    assertThat(t.state()).isEqualTo(TaskState.QUEUED);
    assertThat(t.attempts()).isZero();
    assertThat(t.lastError()).isNull();
    assertThat(t.lockedBy()).isNull();
    assertThat(t.runAfter()).isBetween(NEXT_TRY.minusSeconds(1), NEXT_TRY.plusSeconds(61));
  }

  @Test
  void aHandlerThrowingServiceDownIsDeferredWithoutAnAttempt() {
    assertDeferredToNextTry(queue.enqueue("SD_DIRECT", "{}", TaskPriority.LIVE, null));
  }

  @Test
  void serviceDownWrappedInAnOutageUsesTheServicesNextTry() {
    assertDeferredToNextTry(queue.enqueue("SD_WRAPPED", "{}", TaskPriority.LIVE, null));
  }

  @Test
  void aHandlerWithoutOutageHandlingNeverGoesDeadDuringAHold() {
    long id = queue.enqueue("SD_FLAKY", "{}", TaskPriority.LIVE, null);
    await().atMost(30, SECONDS).until(() -> mapper.get(id).state() == TaskState.DONE
        || mapper.get(id).state() == TaskState.DEAD);
    assertThat(mapper.get(id).state()).isEqualTo(TaskState.DONE);
    assertThat(FLAKY_CALLS.get()).isEqualTo(FLAKY_THROWS + 1);
  }
}

package org.catalogueoflife.garrulus.indexer.task;

import static java.util.concurrent.TimeUnit.SECONDS;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicBoolean;
import org.catalogueoflife.garrulus.indexer.AbstractPostgresIT;
import org.catalogueoflife.garrulus.indexer.service.ServiceRegister;
import org.catalogueoflife.garrulus.store.task.Task;
import org.catalogueoflife.garrulus.store.task.TaskMapper;
import org.catalogueoflife.garrulus.store.task.TaskPriority;
import org.catalogueoflife.garrulus.store.task.TaskQueue;
import org.catalogueoflife.garrulus.store.task.TaskState;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * Time limits per type (garrulus.indexer.type-timeouts). The types are test-only, so the context's own dispatcher never
 * claims them; this test drives a dispatcher of its own, with one worker, over the same queue.
 */
class TaskDispatcherTimeoutIT extends AbstractPostgresIT {

  private interface Body {
    void run() throws Exception;
  }

  @Autowired TaskQueue queue;
  @Autowired TaskMapper mapper;
  @Autowired JdbcTemplate jdbc;

  private final CountDownLatch started = new CountDownLatch(1);
  private final CountDownLatch never = new CountDownLatch(1);
  private TaskDispatcher dispatcher;

  @BeforeEach
  void clean() {
    jdbc.update("DELETE FROM task WHERE type IN ('HANGS', 'NEXT')");
  }

  @AfterEach
  void stop() throws Exception {
    never.countDown();
    if (dispatcher != null) dispatcher.destroy();
  }

  private static TaskHandler handler(String type, Body body) {
    return new TaskHandler() {
      @Override public String type() {
        return type;
      }

      @Override public void handle(Task task) throws Exception {
        body.run();
      }
    };
  }

  /** One worker, a HANGS task running, a NEXT task behind it. */
  private long[] start(String timeouts, int maxAttempts, Body body) throws Exception {
    long hangs = queue.enqueue("HANGS", "{}", TaskPriority.LIVE, null);
    long next = queue.enqueue("NEXT", "{}", TaskPriority.LIVE, null);
    dispatcher = new TaskDispatcher(queue, List.of(handler("HANGS", () -> {
      started.countDown();
      body.run();
    }), handler("NEXT", () -> { })), 1, maxAttempts, Duration.ofMinutes(1), Duration.ofHours(1), "", timeouts, "", 0,
        Clock.systemUTC(), ServiceRegister.NONE);
    dispatcher.onStartup();
    dispatcher.poll();
    assertThat(started.await(10, SECONDS)).isTrue();
    return new long[] {hangs, next};
  }

  private void isDone(long id) {
    await().atMost(10, SECONDS).until(() -> mapper.get(id).state() == TaskState.DONE);
  }

  private void failedOnce(long id) {
    Task t = mapper.get(id);
    assertThat(t.state()).isEqualTo(TaskState.QUEUED);
    assertThat(t.attempts()).isEqualTo(1);
    assertThat(t.runAfter()).isAfter(Instant.now().plusSeconds(20)); // after the backoff
    assertThat(t.lastError()).startsWith("Stopped after").contains("the limit of 0 s for HANGS");
  }

  @Test
  void aTaskThatHangsIsStoppedAndItsWorkerGoesOn() throws Exception {
    long[] ids = start("HANGS=200ms", 5, never::await);
    dispatcher.heartbeat();
    assertThat(mapper.get(ids[0]).state()).isEqualTo(TaskState.RUNNING); // not yet at its limit
    Thread.sleep(250);

    dispatcher.heartbeat();

    isDone(ids[1]);
    failedOnce(ids[0]);
    assertThat(mapper.get(ids[0]).lastError()).contains("InterruptedException");
  }

  @Test
  void aTaskOfAnotherTypeMayRunOn() throws Exception {
    long[] ids = start("NEXT=1ms", 5, never::await);
    Thread.sleep(100);
    dispatcher.heartbeat();
    Thread.sleep(200);
    assertThat(mapper.get(ids[0]).state()).isEqualTo(TaskState.RUNNING);
    never.countDown();
    isDone(ids[0]);
    isDone(ids[1]);
  }

  @Test
  void whateverTheHandlerMakesOfTheInterruptIsAFailedAttempt() throws Exception {
    long[] ids = start("HANGS=1ms", 5, () -> {
      try {
        never.await();
      } catch (InterruptedException e) {
        Thread.currentThread().interrupt();
        // GROBID's client calls an interrupt an outage, which would cost no attempt
        throw new ServiceOutageException("GROBID", Instant.now().plusSeconds(1), e);
      }
    });
    Thread.sleep(20);
    dispatcher.heartbeat();
    isDone(ids[1]);
    failedOnce(ids[0]);
  }

  @Test
  void aHandlerThatSwallowsTheInterruptIsNotDone() throws Exception {
    long[] ids = start("HANGS=1ms", 5, () -> {
      try {
        never.await();
      } catch (InterruptedException e) {
        // goes on as if nothing had happened
      }
    });
    Thread.sleep(20);
    dispatcher.heartbeat();
    isDone(ids[1]);
    failedOnce(ids[0]);
  }

  @Test
  void aTaskThatGoesOnIsInterruptedAgain() throws Exception {
    AtomicBoolean once = new AtomicBoolean();
    long[] ids = start("HANGS=1ms", 5, () -> {
      try {
        never.await();
      } catch (InterruptedException e) {
        once.set(true);
      }
      never.await();
    });
    Thread.sleep(20);
    dispatcher.heartbeat();
    await().atMost(10, SECONDS).untilTrue(once);
    assertThat(mapper.get(ids[0]).state()).isEqualTo(TaskState.RUNNING);
    dispatcher.heartbeat();
    isDone(ids[1]);
    failedOnce(ids[0]);
  }

  /** The interrupt breaks the connection the task waits on; the failure is written over another one. */
  @Test
  void aTaskThatHangsInTheDatabaseIsStoppedToo() throws Exception {
    long[] ids = start("HANGS=1ms", 5, () -> jdbc.queryForList("SELECT pg_sleep(20)"));
    Thread.sleep(300);
    dispatcher.heartbeat();
    isDone(ids[1]);
    failedOnce(ids[0]);
  }

  @Test
  void theLastAttemptIsDead() throws Exception {
    long[] ids = start("HANGS=1ms", 1, never::await);
    Thread.sleep(20);
    dispatcher.heartbeat();
    isDone(ids[1]);
    assertThat(mapper.get(ids[0]).state()).isEqualTo(TaskState.DEAD);
  }

  @Test
  void timeoutsParse() {
    assertThat(TaskDispatcher.parseTimeouts(" RESOLVE_CONTENT=30m, LINK_WORK=2h ,"))
        .isEqualTo(Map.of("RESOLVE_CONTENT", Duration.ofMinutes(30), "LINK_WORK", Duration.ofHours(2)));
    assertThat(TaskDispatcher.parseTimeouts("")).isEmpty();
    assertThatThrownBy(() -> TaskDispatcher.parseTimeouts("X=0s")).isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> TaskDispatcher.parseTimeouts("X=soon")).isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> TaskDispatcher.parseTimeouts("X")).isInstanceOf(IllegalArgumentException.class);
  }
}

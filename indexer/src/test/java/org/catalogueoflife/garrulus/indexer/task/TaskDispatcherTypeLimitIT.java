package org.catalogueoflife.garrulus.indexer.task;

import static java.util.concurrent.TimeUnit.SECONDS;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;

import java.time.Clock;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import org.catalogueoflife.garrulus.indexer.AbstractPostgresIT;
import org.catalogueoflife.garrulus.store.task.Task;
import org.catalogueoflife.garrulus.store.task.TaskPriority;
import org.catalogueoflife.garrulus.store.task.TaskQueue;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * Caps per type (garrulus.indexer.type-limits). The types are test-only, so the context's own dispatcher never claims
 * them; this test drives a dispatcher of its own over the same queue.
 */
class TaskDispatcherTypeLimitIT extends AbstractPostgresIT {

  @Autowired TaskQueue queue;
  @Autowired JdbcTemplate jdbc;

  final AtomicInteger slowNow = new AtomicInteger();
  final AtomicInteger slowMax = new AtomicInteger();
  final List<String> finished = new CopyOnWriteArrayList<>();

  @BeforeEach
  void clean() {
    jdbc.update("DELETE FROM task WHERE type IN ('SLOW', 'FAST')");
  }

  private TaskHandler slow() {
    return new TaskHandler() {
      @Override public String type() {
        return "SLOW";
      }

      @Override public void handle(Task task) throws Exception {
        slowMax.accumulateAndGet(slowNow.incrementAndGet(), Math::max);
        try {
          Thread.sleep(300);
        } finally {
          slowNow.decrementAndGet();
          finished.add("SLOW");
        }
      }
    };
  }

  private TaskHandler fast() {
    return new TaskHandler() {
      @Override public String type() {
        return "FAST";
      }

      @Override public void handle(Task task) {
        finished.add("FAST");
      }
    };
  }

  private TaskDispatcher dispatcher(String limits) {
    return new TaskDispatcher(queue, List.of(slow(), fast()), 4, 5, Duration.ofMinutes(1), Duration.ofHours(1), limits,
        Clock.systemUTC());
  }

  private void enqueue(String type, int n) {
    for (int i = 0; i < n; i++) queue.enqueue(type, "{}", TaskPriority.LIVE, null);
  }

  private void runAll(TaskDispatcher d, int total) {
    d.onStartup();
    // the refills of finished tasks claim the rest; poll again now and then as the scheduler would
    await().atMost(30, SECONDS).pollInterval(Duration.ofMillis(50)).until(() -> {
      d.poll();
      return finished.size() == total;
    });
  }

  @Test
  void aCappedTypeLeavesWorkersForTheOthers() throws Exception {
    // the slow tasks come first in the queue; without a cap they would take all four workers
    enqueue("SLOW", 8);
    enqueue("FAST", 6);
    TaskDispatcher d = dispatcher("SLOW=2");
    try {
      runAll(d, 14);
    } finally {
      d.destroy();
    }
    assertThat(slowMax.get()).isEqualTo(2);
    // every fast task finished long before the last slow one
    int lastFast = finished.lastIndexOf("FAST");
    assertThat(finished.subList(lastFast, finished.size())).filteredOn("SLOW"::equals).hasSizeGreaterThanOrEqualTo(4);
  }

  @Test
  void withoutCapsAllWorkersMayTakeOneType() throws Exception {
    enqueue("SLOW", 8);
    TaskDispatcher d = dispatcher("");
    try {
      runAll(d, 8);
    } finally {
      d.destroy();
    }
    assertThat(slowMax.get()).isEqualTo(4);
  }

  @Test
  void limitsParse() {
    assertThat(TaskDispatcher.parseLimits(" RESOLVE_CONTENT=10, LINK_WORK=4 ,"))
        .isEqualTo(Map.of("RESOLVE_CONTENT", 10, "LINK_WORK", 4));
    assertThat(TaskDispatcher.parseLimits("")).isEmpty();
    assertThatThrownBy(() -> TaskDispatcher.parseLimits("X=0")).isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> TaskDispatcher.parseLimits("X")).isInstanceOf(IllegalArgumentException.class);
  }
}

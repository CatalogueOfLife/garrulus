package org.catalogueoflife.garrulus.store.task;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.Set;
import org.catalogueoflife.garrulus.store.AbstractPostgresIT;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

/** Upkeep at BACKGROUND runs before the history at BACKFILL, however old the history's tasks are. */
class TaskPriorityOrderIT extends AbstractPostgresIT {

  @Autowired TaskMapper mapper;
  @Autowired JdbcTemplate jdbc;
  TaskQueue queue;

  @BeforeEach
  void reset() {
    jdbc.update("DELETE FROM task");
    queue = new TaskQueue(mapper);
  }

  @Test
  void backgroundRunsBeforeBackfill() {
    long history = queue.enqueue("BACKFILL_FILE", "{}", TaskPriority.BACKFILL, null, Instant.parse("2026-01-01T00:00:00Z"));
    long upkeep = queue.enqueue("ONBOARD_SOURCE", "{}", TaskPriority.BACKGROUND, null);
    long reprocess = queue.enqueue("REPROCESS_NAMES", "{}", TaskPriority.REPROCESS, null);
    var types = Set.of("BACKFILL_FILE", "ONBOARD_SOURCE", "REPROCESS_NAMES");
    assertThat(queue.claim(types, "w", 1).getFirst().id()).isEqualTo(reprocess);
    assertThat(queue.claim(types, "w", 1).getFirst().id()).isEqualTo(upkeep);
    assertThat(queue.claim(types, "w", 1).getFirst().id()).isEqualTo(history);
  }

  @Test
  void codes() {
    assertThat(TaskPriority.fromCode(2)).isEqualTo(TaskPriority.BACKGROUND);
    assertThat(TaskPriority.fromCode(3)).isEqualTo(TaskPriority.BACKFILL);
  }
}

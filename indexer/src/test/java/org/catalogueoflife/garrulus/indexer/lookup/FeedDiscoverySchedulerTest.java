package org.catalogueoflife.garrulus.indexer.lookup;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import org.catalogueoflife.garrulus.store.feed.FeedDiscoveryMapper;
import org.catalogueoflife.garrulus.store.task.TaskPriority;
import org.catalogueoflife.garrulus.store.task.TaskQueue;
import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;

class FeedDiscoverySchedulerTest {

  static final Instant NOW = Instant.parse("2026-12-02T02:00:00Z");
  TaskQueue queue = mock(TaskQueue.class);
  FeedDiscoveryMapper discoveries = mock(FeedDiscoveryMapper.class);
  MockEnvironment env = new MockEnvironment();
  FeedDiscoveryScheduler scheduler = new FeedDiscoveryScheduler(discoveries, queue, Clock.fixed(NOW, ZoneOffset.UTC),
      env);

  @Test
  void monthlyOnlyDueJournalsAndOnlyWhenSwitchedOn() {
    when(discoveries.dueForMonthly(any(), any(), anyInt())).thenReturn(List.of(7L, 3L));

    scheduler.monthly(); // both switches default to off
    env.setProperty("garrulus.harvest.enabled", "true");
    scheduler.monthly(); // discovery still off
    verifyNoInteractions(queue, discoveries);

    env.setProperty("garrulus.harvest.enabled", "false");
    env.setProperty("garrulus.discovery.feeds.enabled", "true");
    scheduler.monthly(); // harvest switch off
    verifyNoInteractions(queue, discoveries);

    env.setProperty("garrulus.harvest.enabled", "true");
    scheduler.monthly();
    verify(discoveries).dueForMonthly(NOW.minus(Duration.ofDays(90)), NOW.minus(Duration.ofDays(180)), 5000);
    verify(queue).enqueue("DISCOVER_FEEDS", "{\"sourceId\":7,\"auto\":true}", TaskPriority.BACKGROUND,
        "discover-feeds:7");
    verify(queue).enqueue("DISCOVER_FEEDS", "{\"sourceId\":3,\"auto\":true}", TaskPriority.BACKGROUND,
        "discover-feeds:3");
    verifyNoMoreInteractions(queue);
  }
}

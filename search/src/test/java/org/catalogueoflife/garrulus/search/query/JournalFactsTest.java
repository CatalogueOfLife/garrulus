package org.catalogueoflife.garrulus.search.query;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.catalogueoflife.garrulus.store.search.JournalFactRow;
import org.junit.jupiter.api.Test;

class JournalFactsTest {

  private static JournalFactRow row(long id, String level, String country, String... subfields) {
    return new JournalFactRow(id, level, List.of(subfields), null, country);
  }

  @Test
  void idsByPredicateAndLevel() {
    var facts = new JournalFacts(() -> List.of(row(1, "TAXONOMIC", "DE", "1105"), row(2, "BROAD", "FR"),
        row(3, null, "DE", "1105", "1110"), row(4, "TAXONOMIC", null)), new MutableClock());
    assertThat(facts.ids(r -> "DE".equals(r.country()))).containsExactly("1", "3");
    assertThat(facts.ids(r -> r.subfields().contains("1105"))).containsExactly("1", "3");
    assertThat(facts.levelIds("TAXONOMIC")).containsExactly("1", "4");
    assertThat(facts.levelIds("SPECIES")).isEmpty();
    assertThat(facts.levelIds("NONE")).isEmpty();
  }

  @Test
  void reloadsWhenOlderThanAMinute() {
    AtomicInteger loads = new AtomicInteger();
    AtomicReference<String> level = new AtomicReference<>("BROAD");
    MutableClock clock = new MutableClock();
    var facts = new JournalFacts(() -> {
      loads.incrementAndGet();
      return List.of(row(7, level.get(), null));
    }, clock);
    assertThat(facts.levelIds("BROAD")).containsExactly("7");
    level.set("TAXONOMIC");
    clock.advance(Duration.ofSeconds(60));
    assertThat(facts.levelIds("TAXONOMIC")).isEmpty();
    assertThat(loads).hasValue(1);
    clock.advance(Duration.ofSeconds(1));
    assertThat(facts.levelIds("TAXONOMIC")).containsExactly("7");
    assertThat(loads).hasValue(2);
  }

  @Test
  void staleDataIsServedWhileAnotherCallerReloads() throws Exception {
    MutableClock clock = new MutableClock();
    AtomicInteger loads = new AtomicInteger();
    CountDownLatch reloading = new CountDownLatch(1);
    CountDownLatch release = new CountDownLatch(1);
    var facts = new JournalFacts(() -> {
      if (loads.incrementAndGet() == 2) {
        reloading.countDown();
        try {
          release.await(10, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
          Thread.currentThread().interrupt();
        }
        return List.of(row(1, "SPECIES", null));
      }
      return List.of(row(1, "BROAD", null));
    }, clock);
    assertThat(facts.levelIds("BROAD")).containsExactly("1");
    clock.advance(Duration.ofSeconds(61));
    ExecutorService pool = Executors.newSingleThreadExecutor();
    try {
      Future<List<String>> reloader = pool.submit(() -> facts.levelIds("SPECIES"));
      assertThat(reloading.await(10, TimeUnit.SECONDS)).isTrue();
      // the reload holds the lock: this caller does not wait for it, it gets the old data
      assertThat(facts.levelIds("BROAD")).containsExactly("1");
      release.countDown();
      assertThat(reloader.get(10, TimeUnit.SECONDS)).containsExactly("1");
      assertThat(facts.levelIds("BROAD")).isEmpty();
      assertThat(loads).hasValue(2);
    } finally {
      pool.shutdownNow();
    }
  }
}

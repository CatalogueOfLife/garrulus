package org.catalogueoflife.garrulus.search.query;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.catalogueoflife.garrulus.store.search.JournalFactRow;
import org.junit.jupiter.api.Test;

class JournalFactsTest {

  private static JournalFactRow row(long id, String level, String country, String... subfields) {
    return new JournalFactRow(id, level, List.of(subfields), null, country, List.of());
  }

  @Test
  void idsByPredicateAndLevel() {
    var facts = new JournalFacts(() -> List.of(row(1, "TAXONOMIC", "DE", "1105"), row(2, "BROAD", "FR"),
        row(3, null, "DE", "1105", "1110"), row(4, "TAXONOMIC", null), row(5, "NONE", null)), new MutableClock());
    assertThat(facts.ids(r -> "DE".equals(r.country()))).containsExactly("1", "3");
    assertThat(facts.ids(r -> r.subfields().contains("1105"))).containsExactly("1", "3");
    assertThat(facts.levelIds("TAXONOMIC")).containsExactly("1", "4");
    assertThat(facts.levelIds("SPECIES")).isEmpty();
    assertThat(facts.levelIds("NONE")).containsExactly("5");
    assertThat(facts.levels().measured()).containsExactly("1", "2", "4");
    assertThat(facts.levels().unmeasured()).containsExactly("3", "5");
  }

  @Test
  void readsOnceAndServesThatUntilRefreshed() {
    AtomicInteger loads = new AtomicInteger();
    AtomicReference<String> level = new AtomicReference<>("BROAD");
    MutableClock clock = new MutableClock();
    var facts = new JournalFacts(() -> {
      loads.incrementAndGet();
      return List.of(row(7, level.get(), null));
    }, clock);
    assertThat(facts.levelIds("BROAD")).containsExactly("7");
    level.set("TAXONOMIC");
    // however old: a request never reads again
    clock.advance(Duration.ofHours(1));
    assertThat(facts.levelIds("TAXONOMIC")).isEmpty();
    assertThat(facts.levels().measured()).containsExactly("7");
    assertThat(loads).hasValue(1);
    facts.refresh();
    assertThat(facts.levelIds("TAXONOMIC")).containsExactly("7");
    assertThat(loads).hasValue(2);
  }

  @Test
  void aRefreshBeforeTheFirstRequestServesIt() {
    AtomicInteger loads = new AtomicInteger();
    var facts = new JournalFacts(() -> {
      loads.incrementAndGet();
      return List.of(row(1, "SPECIES", null));
    }, new MutableClock());
    facts.refresh();
    assertThat(facts.levelIds("SPECIES")).containsExactly("1");
    assertThat(loads).hasValue(1);
  }

  @Test
  void aFailedRefreshKeepsTheDataAndWarnsAtMostOnceAMinute() {
    MutableClock clock = new MutableClock();
    AtomicBoolean down = new AtomicBoolean();
    var facts = new JournalFacts(() -> {
      if (down.get()) throw new IllegalStateException("database is down");
      return List.of(row(1, "BROAD", null));
    }, clock);
    assertThat(facts.levelIds("BROAD")).containsExactly("1");
    down.set(true);
    facts.refresh();
    facts.refresh();
    clock.advance(Duration.ofSeconds(59));
    facts.refresh();
    assertThat(facts.levelIds("BROAD")).containsExactly("1");
    assertThat(facts.warnings()).isEqualTo(1);
    clock.advance(Duration.ofSeconds(1));
    facts.refresh();
    assertThat(facts.warnings()).isEqualTo(2);
    down.set(false);
    facts.refresh();
    assertThat(facts.levelIds("BROAD")).containsExactly("1");
    assertThat(facts.warnings()).isEqualTo(2);
  }

  @Test
  void withNothingReadTheFirstRequestReadsAndAFailureReachesIt() {
    AtomicBoolean down = new AtomicBoolean(true);
    var facts = new JournalFacts(() -> {
      if (down.get()) throw new IllegalStateException("database is down");
      return List.of(row(1, "BROAD", null));
    }, new MutableClock());
    facts.refresh(); // fails: nothing read yet
    assertThat(facts.warnings()).isEqualTo(1);
    assertThatThrownBy(() -> facts.levelIds("BROAD")).hasMessageContaining("database is down");
    down.set(false);
    assertThat(facts.levelIds("BROAD")).containsExactly("1");
  }

  @Test
  void requestsDoNotWaitForARefresh() throws Exception {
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
    }, new MutableClock());
    assertThat(facts.levelIds("BROAD")).containsExactly("1");
    ExecutorService pool = Executors.newSingleThreadExecutor();
    try {
      Future<?> refresh = pool.submit(facts::refresh);
      assertThat(reloading.await(10, TimeUnit.SECONDS)).isTrue();
      // the refresh holds the lock: a request does not wait for it, it gets the data read before
      assertThat(facts.levelIds("BROAD")).containsExactly("1");
      release.countDown();
      refresh.get(10, TimeUnit.SECONDS);
      assertThat(facts.levelIds("BROAD")).isEmpty();
      assertThat(facts.levelIds("SPECIES")).containsExactly("1");
      assertThat(loads).hasValue(2);
    } finally {
      pool.shutdownNow();
    }
  }
}

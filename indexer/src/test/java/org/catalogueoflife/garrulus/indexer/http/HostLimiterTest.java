package org.catalogueoflife.garrulus.indexer.http;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.Test;

class HostLimiterTest {

  private static HostLimiter limited(int max) {
    return new HostLimiter(Duration.ZERO, Clock.systemUTC(), d -> { }, max);
  }

  @Test
  void secondEnterWaitsForClose() throws Exception {
    HostLimiter l = limited(1);
    HostLimiter.Slot first = l.enter();
    AtomicBoolean entered = new AtomicBoolean();
    CountDownLatch done = new CountDownLatch(1);
    Thread t = new Thread(() -> {
      try (HostLimiter.Slot s = l.enter()) {
        entered.set(true);
      } catch (InterruptedException e) {
        Thread.currentThread().interrupt();
      }
      done.countDown();
    });
    t.start();
    Thread.sleep(300);
    assertThat(entered).isFalse();
    first.close();
    assertThat(done.await(5, TimeUnit.SECONDS)).isTrue();
    assertThat(entered).isTrue();
  }

  @Test
  void tryEnterTimesOut() throws Exception {
    HostLimiter l = limited(1);
    try (HostLimiter.Slot held = l.enter()) {
      long t0 = System.nanoTime();
      assertThat(l.tryEnter(Duration.ofMillis(200))).isNull();
      assertThat(Duration.ofNanos(System.nanoTime() - t0)).isGreaterThanOrEqualTo(Duration.ofMillis(190));
    }
    // free again after the close
    HostLimiter.Slot s = l.tryEnter(Duration.ofMillis(200));
    assertThat(s).isNotNull();
    s.close();
  }

  @Test
  void closeIsIdempotentAndReleasesOnce() throws Exception {
    HostLimiter l = limited(1);
    HostLimiter.Slot s = l.enter();
    s.close();
    s.close();
    try (HostLimiter.Slot a = l.enter()) {
      assertThat(l.tryEnter(Duration.ofMillis(50))).isNull(); // a second close of s must not have freed a second slot
    }
  }

  @Test
  void refusalsMakeTheIntervalLongerAndAnswersShorterAgain() throws Exception {
    ManualTime time = new ManualTime();
    HostLimiter l = new HostLimiter(Duration.ofMillis(1000), time, time::sleep, 3, Duration.ofSeconds(4));
    Instant first = time.instant();
    time.advance(Duration.ofSeconds(1));
    assertThat(l.refused(first)).isEqualTo(Duration.ofMillis(1500));
    assertThat(l.refused(first)).isNull(); // the others that were on their way are the same burst
    time.advance(Duration.ofSeconds(1));
    assertThat(l.refused(time.instant())).isEqualTo(Duration.ofMillis(2250));
    time.advance(Duration.ofSeconds(1));
    assertThat(l.refused(time.instant())).isEqualTo(Duration.ofMillis(3375));
    time.advance(Duration.ofSeconds(1));
    assertThat(l.refused(time.instant())).isEqualTo(Duration.ofSeconds(4));
    time.advance(Duration.ofSeconds(1));
    assertThat(l.refused(time.instant())).isNull(); // never slower than that
    assertThat(l.interval()).isEqualTo(Duration.ofSeconds(4));
    assertThat(l.acquire()).isZero(); // the next one is spaced by the new interval
    assertThat(l.comeBack()).isEqualTo(Duration.ofSeconds(8));

    l.answered();
    assertThat(l.interval()).isEqualTo(Duration.ofMillis(3920));
    for (int i = 0; i < 200; i++) l.answered();
    assertThat(l.interval()).isEqualTo(l.minInterval()).isEqualTo(Duration.ofSeconds(1));
  }

  @Test
  void refusalsDoNotChangeAFixedInterval() {
    HostLimiter l = new HostLimiter(Duration.ofSeconds(1), Clock.systemUTC(), d -> { }, 3);
    assertThat(l.refused(Instant.now())).isNull();
    l.answered();
    assertThat(l.interval()).isEqualTo(Duration.ofSeconds(1));
  }

  /**
   * Three callers wait for their turn (1, 2 and 3 s after the first start) when the host asks for a pause of 60 s: none
   * may start before it is over, and they keep their spacing.
   */
  @Test
  void aPauseHoldsTheCallersThatAlreadyWait() throws Exception {
    ManualTime time = new ManualTime();
    HostLimiter l = new HostLimiter(Duration.ofSeconds(1), time, time::sleep);
    Instant t0 = time.instant();
    l.acquire(); // the request that will be answered 429
    List<Duration> starts = new CopyOnWriteArrayList<>();
    List<Duration> waits = new CopyOnWriteArrayList<>();
    List<Thread> threads = new ArrayList<>();
    for (int i = 1; i <= 3; i++) {
      threads.add(Thread.ofVirtual().start(() -> {
        waits.add(l.acquire());
        starts.add(Duration.between(t0, time.instant()));
      }));
      time.awaitSleepers(i);
    }
    l.delayNextStart(Duration.ofSeconds(60));
    l.delayNextStart(Duration.ofSeconds(10)); // a shorter one never moves a start earlier
    for (int s = 0; s < 70; s++) time.advance(Duration.ofSeconds(1));
    for (Thread t : threads) assertThat(t.join(Duration.ofSeconds(5))).isTrue();
    assertThat(starts).containsExactly(Duration.ofSeconds(60), Duration.ofSeconds(61), Duration.ofSeconds(62));
    assertThat(waits).containsExactlyElementsOf(starts);
    // and the next caller finds the limiter as spaced as ever
    time.advance(Duration.ofSeconds(1));
    assertThat(l.acquire()).isZero();
  }

  @Test
  void aPauseWithoutWaitersEndsWhenAskedFor() {
    ManualTime time = new ManualTime();
    List<Duration> sleeps = new ArrayList<>();
    HostLimiter l = new HostLimiter(Duration.ofSeconds(1), time, sleeps::add);
    l.acquire();
    l.delayNextStart(Duration.ofSeconds(10));
    assertThat(l.acquire()).isEqualTo(Duration.ofSeconds(10));
    assertThat(sleeps).containsExactly(Duration.ofSeconds(10));
  }

  @Test
  void aTurnTooFarAwayIsRefusedWithoutTakingAPlace() {
    ManualTime time = new ManualTime();
    List<Duration> sleeps = new ArrayList<>();
    HostLimiter l = new HostLimiter(Duration.ofSeconds(5), time, sleeps::add);
    Duration max = Duration.ofSeconds(12);
    for (int i = 0; i < 3; i++) assertThat(l.tryAcquire(max)).isEqualTo(Duration.ofSeconds(5 * i));
    assertThat(l.tryAcquire(max)).isNull(); // 15 s
    assertThat(l.tryAcquire(max)).isNull();
    assertThat(l.acquire()).isEqualTo(Duration.ofSeconds(15)); // the refused calls left no gap
    // those sent away are told different times, one interval apart, all behind the queue as it is
    assertThat(l.comeBack()).isEqualTo(Duration.ofSeconds(25));
    assertThat(l.comeBack()).isEqualTo(Duration.ofSeconds(30));
  }

  @Test
  void theNextTurnIsNeverTooFarAway() {
    ManualTime time = new ManualTime();
    HostLimiter l = new HostLimiter(Duration.ofSeconds(60), time, d -> { });
    assertThat(l.tryAcquire(Duration.ofSeconds(30))).isZero();
    assertThat(l.tryAcquire(Duration.ofSeconds(30))).isEqualTo(Duration.ofSeconds(60)); // one interval, nobody else waits
    assertThat(l.tryAcquire(Duration.ofSeconds(30))).isNull();
  }

  @Test
  void aPauseSendsTheLimitedWaiterAway() throws Exception {
    ManualTime time = new ManualTime();
    HostLimiter l = new HostLimiter(Duration.ofSeconds(1), time, time::sleep);
    l.acquire();
    List<String> got = new CopyOnWriteArrayList<>();
    Thread t = Thread.ofVirtual().start(() -> got.add(String.valueOf(l.tryAcquire(Duration.ofSeconds(30)))));
    time.awaitSleepers(1);
    l.delayNextStart(Duration.ofSeconds(90));
    time.advance(Duration.ofSeconds(1));
    assertThat(t.join(Duration.ofSeconds(5))).isTrue();
    assertThat(got).containsExactly("null");
  }

  /** A clock moved by hand; sleepers wake when it has passed their time. */
  private static final class ManualTime extends Clock {
    private Instant now = Instant.parse("2026-01-01T00:00:00Z"); // guarded by this
    private int sleepers; // guarded by this

    @Override public synchronized Instant instant() { return now; }
    @Override public java.time.ZoneId getZone() { return java.time.ZoneOffset.UTC; }
    @Override public Clock withZone(java.time.ZoneId z) { return this; }

    synchronized void sleep(Duration d) throws InterruptedException {
      Instant until = now.plus(d);
      sleepers++;
      notifyAll();
      while (now.isBefore(until)) wait();
      sleepers--;
    }

    synchronized void awaitSleepers(int n) throws InterruptedException {
      while (sleepers < n) wait(5000);
    }

    /** Moves on and gives the woken threads the time to run to their next sleep or their end. */
    void advance(Duration d) throws InterruptedException {
      synchronized (this) {
        now = now.plus(d);
        notifyAll();
      }
      Thread.sleep(20);
    }
  }

  @Test
  void unlimitedLimiterNeverBlocks() throws Exception {
    HostLimiter l = new HostLimiter(Duration.ZERO, Clock.systemUTC(), d -> { });
    assertThat(l.limited()).isFalse();
    try (HostLimiter.Slot a = l.enter(); HostLimiter.Slot b = l.enter()) {
      assertThat(l.tryEnter(Duration.ZERO)).isNotNull();
    }
  }
}

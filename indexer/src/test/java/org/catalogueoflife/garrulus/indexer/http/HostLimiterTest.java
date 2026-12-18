package org.catalogueoflife.garrulus.indexer.http;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.time.Duration;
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
  void unlimitedLimiterNeverBlocks() throws Exception {
    HostLimiter l = new HostLimiter(Duration.ZERO, Clock.systemUTC(), d -> { });
    assertThat(l.limited()).isFalse();
    try (HostLimiter.Slot a = l.enter(); HostLimiter.Slot b = l.enter()) {
      assertThat(l.tryEnter(Duration.ZERO)).isNotNull();
    }
  }
}

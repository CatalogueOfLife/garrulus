package org.catalogueoflife.garrulus.indexer.http;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import org.jspecify.annotations.Nullable;

/**
 * Spaces request starts for one host by a minimum interval and, when built with a maximum, lets only that many requests
 * be in flight at once ({@link #enter()}). Thread-safe; share one per host.
 */
public class HostLimiter {

  /** Sleeping seam so tests need no real waits. */
  @FunctionalInterface
  public interface Sleeper {
    void sleep(Duration d) throws InterruptedException;
  }

  private Duration minInterval; // guarded by this
  private final Clock clock;
  private final Sleeper sleeper;
  private Instant nextSlot; // guarded by this
  private final @Nullable Semaphore inFlight; // null: no limit, no locking

  public HostLimiter(Duration minInterval, Clock clock, Sleeper sleeper) {
    this(minInterval, clock, sleeper, 0);
  }

  /** {@code maxInFlight} requests at most at once ({@link #enter()}); 0 or less: no limit. */
  public HostLimiter(Duration minInterval, Clock clock, Sleeper sleeper, int maxInFlight) {
    this.minInterval = minInterval;
    this.clock = clock;
    this.sleeper = sleeper;
    this.inFlight = maxInFlight > 0 ? new Semaphore(maxInFlight, true) : null;
  }

  /** The place of one request in flight; close it when the response is read or the stream closed. Idempotent. */
  public static final class Slot implements AutoCloseable {
    private static final Slot NONE = new Slot(null);

    private final @Nullable Semaphore semaphore;
    private final AtomicBoolean closed = new AtomicBoolean();

    private Slot(@Nullable Semaphore semaphore) {
      this.semaphore = semaphore;
    }

    @Override
    public void close() {
      if (semaphore != null && closed.compareAndSet(false, true)) semaphore.release();
    }
  }

  /** True when this limiter caps the requests in flight. */
  public boolean limited() {
    return inFlight != null;
  }

  /**
   * Blocks until a request may be in flight (at once without a limit; waiting callers are served in order). Close the
   * slot on every path.
   */
  public Slot enter() throws InterruptedException {
    if (inFlight == null) return Slot.NONE;
    inFlight.acquire();
    return new Slot(inFlight);
  }

  /** As {@link #enter()}, but null when no slot was free within {@code max}. */
  public @Nullable Slot tryEnter(Duration max) throws InterruptedException {
    if (inFlight == null) return Slot.NONE;
    return inFlight.tryAcquire(max.toNanos(), TimeUnit.NANOSECONDS) ? new Slot(inFlight) : null;
  }

  public synchronized Duration minInterval() {
    return minInterval;
  }

  /** Replaces the interval; the next request is spaced from the previous start by the new one. */
  public synchronized void setMinInterval(Duration d) {
    if (nextSlot != null) nextSlot = nextSlot.minus(minInterval).plus(d);
    minInterval = d;
  }

  /**
   * The next request start is no earlier than now plus {@code wait} (a throttled host's Retry-After or a backoff), for
   * every caller of this limiter; never moves it earlier.
   */
  public synchronized void delayNextStart(Duration wait) {
    if (wait.isZero() || wait.isNegative()) return;
    Instant earliest = clock.instant().plus(wait);
    if (nextSlot == null || nextSlot.isBefore(earliest)) nextSlot = earliest;
  }

  /**
   * Blocks until minInterval has passed since the previous start. Each caller gets its own slot. Returns how long it
   * waited (zero when the slot was free).
   */
  public Duration acquire() {
    Duration wait;
    synchronized (this) {
      Instant now = clock.instant();
      Instant start = nextSlot == null || nextSlot.isBefore(now) ? now : nextSlot;
      nextSlot = start.plus(minInterval);
      wait = Duration.between(now, start);
    }
    if (!wait.isZero() && !wait.isNegative()) {
      try {
        sleeper.sleep(wait);
      } catch (InterruptedException e) {
        Thread.currentThread().interrupt();
        throw new IllegalStateException("Interrupted while waiting for the host limiter", e);
      }
      return wait;
    }
    return Duration.ZERO;
  }
}

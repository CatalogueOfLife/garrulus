package org.catalogueoflife.garrulus.indexer.http;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import org.jspecify.annotations.Nullable;

/**
 * Spaces request starts for one host by a minimum interval and, when built with a maximum, lets only that many requests
 * be in flight at once ({@link #enter()}). Built with a slowest interval, it finds its own pace: every refusal
 * ({@link #refused}) makes the interval longer, every answer ({@link #answered}) a little shorter again. Thread-safe;
 * share one per host.
 */
public class HostLimiter {

  /** A refusal makes the interval this much longer, an answer this much shorter: it settles at about 1 refusal in 20. */
  static final double SLOWER = 1.5;
  static final double FASTER = 0.98;

  /** Sleeping seam so tests need no real waits. */
  @FunctionalInterface
  public interface Sleeper {
    void sleep(Duration d) throws InterruptedException;
  }

  private Duration minInterval; // guarded by this
  private Duration interval; // guarded by this: the spacing now, minInterval or longer after refusals
  private final @Nullable Duration slowest; // null: refusals do not change the interval
  private @Nullable Instant slowedAt; // guarded by this
  private final Clock clock;
  private final Sleeper sleeper;
  private Instant nextSlot; // guarded by this
  private final Deque<Turn> waiting = new ArrayDeque<>(); // guarded by this: who sleeps until its start, in order
  private Instant lastSentAway; // guarded by this: the time the last caller of comeBack() was given
  private final @Nullable Semaphore inFlight; // null: no limit, no locking

  /** The start a caller of {@link #acquire()} sleeps for; a pause moves it. */
  private static final class Turn {
    private Instant start; // guarded by the limiter

    private Turn(Instant start) {
      this.start = start;
    }
  }

  public HostLimiter(Duration minInterval, Clock clock, Sleeper sleeper) {
    this(minInterval, clock, sleeper, 0);
  }

  /** {@code maxInFlight} requests at most at once ({@link #enter()}); 0 or less: no limit. */
  public HostLimiter(Duration minInterval, Clock clock, Sleeper sleeper, int maxInFlight) {
    this(minInterval, clock, sleeper, maxInFlight, null);
  }

  /** {@code slowest}: the interval that refusals lengthen it to at most, null when they do not change it. */
  public HostLimiter(Duration minInterval, Clock clock, Sleeper sleeper, int maxInFlight, @Nullable Duration slowest) {
    this.minInterval = minInterval;
    this.interval = minInterval;
    this.slowest = slowest;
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

  /** The spacing of requests now: {@link #minInterval()}, or longer after refusals. */
  public synchronized Duration interval() {
    return interval;
  }

  /** Replaces the interval; the next request is spaced from the previous start by the new one. */
  public synchronized void setMinInterval(Duration d) {
    if (nextSlot != null) nextSlot = nextSlot.minus(interval).plus(d);
    minInterval = d;
    interval = d;
  }

  /**
   * The host refused a request for its rate that was sent at {@code sent}: the interval becomes {@value #SLOWER} times
   * as long, up to the slowest. A request that was already on its way when the interval last grew says nothing about the
   * new one and does not count. Returns the new interval, null when it stays.
   */
  public synchronized @Nullable Duration refused(Instant sent) {
    if (slowest == null || (slowedAt != null && !sent.isAfter(slowedAt))) return null;
    Duration longer = Duration.ofMillis(Math.round(Math.max(1, interval.toMillis()) * SLOWER));
    if (longer.compareTo(slowest) > 0) longer = slowest;
    slowedAt = clock.instant();
    if (longer.compareTo(interval) <= 0) return null;
    interval = longer;
    return longer;
  }

  /** The host answered a request: after refusals the interval shrinks a little, down to {@link #minInterval()}. */
  public synchronized void answered() {
    if (interval.compareTo(minInterval) <= 0) return;
    Duration shorter = Duration.ofNanos(Math.round(interval.toNanos() * FASTER));
    interval = shorter.compareTo(minInterval) < 0 ? minInterval : shorter;
  }

  /**
   * The next request start is no earlier than now plus {@code wait} (a throttled host's Retry-After or a backoff), for
   * every caller of this limiter, those already waiting for their turn included: they keep their order and spacing and
   * all move back by the same time. Never moves a start earlier.
   */
  public synchronized void delayNextStart(Duration wait) {
    if (wait.isZero() || wait.isNegative()) return;
    Instant earliest = clock.instant().plus(wait);
    Instant next = waiting.isEmpty() ? nextSlot : waiting.peekFirst().start;
    if (next == null) {
      nextSlot = earliest;
    } else if (next.isBefore(earliest)) {
      Duration shift = Duration.between(next, earliest);
      waiting.forEach(t -> t.start = t.start.plus(shift));
      nextSlot = nextSlot.plus(shift);
    }
  }

  /**
   * Blocks until minInterval has passed since the previous start and any pause of the host
   * ({@link #delayNextStart}), also one asked for meanwhile, is over. Each caller gets its own slot. Returns how long
   * it waited (zero when the slot was free).
   */
  public Duration acquire() {
    return acquire(null);
  }

  /**
   * As {@link #acquire()}, but null when the turn is further away than {@code max} (or than the interval, when that is
   * longer: a host nobody else waits for is never too far away), at once and without taking a place; also when a pause
   * puts it further away meanwhile.
   */
  public @Nullable Duration tryAcquire(Duration max) {
    return acquire(max);
  }

  /**
   * How long from now a caller {@link #tryAcquire} sent away should stay away: until the queue as it is now is over, and
   * one interval after the last caller sent away, so that they do not all come back at once. A hint, not a place kept.
   */
  public synchronized Duration comeBack() {
    Instant now = clock.instant();
    Instant free = nextSlot == null || nextSlot.isBefore(now) ? now : nextSlot;
    if (lastSentAway != null && lastSentAway.isAfter(free)) free = lastSentAway;
    lastSentAway = free.plus(interval);
    return Duration.between(now, lastSentAway);
  }

  private @Nullable Duration acquire(@Nullable Duration max) {
    Turn turn;
    Instant now;
    Instant latest;
    synchronized (this) {
      now = clock.instant();
      latest = max == null ? Instant.MAX : now.plus(max.compareTo(interval) > 0 ? max : interval);
      turn = new Turn(nextSlot == null || nextSlot.isBefore(now) ? now : nextSlot);
      if (turn.start.isAfter(latest)) return null;
      nextSlot = turn.start.plus(interval);
      if (!turn.start.isAfter(now)) return Duration.ZERO;
      waiting.addLast(turn);
    }
    Duration waited = Duration.ZERO;
    try {
      Instant slept = now;
      while (true) {
        Duration wait;
        synchronized (this) {
          // slept until the start as it was: go, unless a pause moved it back meanwhile
          if (!turn.start.isAfter(slept)) {
            waiting.remove(turn);
            return waited;
          }
          if (turn.start.isAfter(latest)) {
            waiting.remove(turn);
            return null;
          }
          wait = Duration.between(slept, turn.start);
          slept = turn.start;
        }
        sleeper.sleep(wait);
        waited = waited.plus(wait);
      }
    } catch (InterruptedException e) {
      synchronized (this) {
        waiting.remove(turn);
      }
      Thread.currentThread().interrupt();
      throw new IllegalStateException("Interrupted while waiting for the host limiter", e);
    }
  }
}

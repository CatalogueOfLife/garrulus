package org.catalogueoflife.garrulus.indexer.http;

import java.net.URI;
import java.time.Duration;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.ReentrantLock;
import org.jspecify.annotations.Nullable;

/**
 * Held while one of a site's rule files is read, so that one thread at a time reads it: robots.txt ({@link CrawlPolicy})
 * or the TDMRep file ({@link TdmRep}), each with a lock of its own per origin.
 *
 * <p><b>Order:</b> the TDMRep file is read under the crawling policy, so its lock is taken first and the robots.txt lock
 * inside it, never the other way round. A robots.txt is read under the caller's refusals, and those may ask the TDMRep
 * file: {@link CrawlPolicy#readingRobots()} is true then, and {@link TdmRep} answers from what it knows, without its lock.
 * On 2026-12-29 the two orders met on garrulus.app when both files of a journal's site were a day old at the same moment:
 * 8 of the 10 content workers waited for each other for hours.
 *
 * <p><b>No endless wait:</b> a thread waits {@link #MAX_WAIT} at most and gives up then, whatever the holder is doing. It
 * can be interrupted while it waits.
 */
final class RuleFileLock {

  /** A rule file has a minute to load; whoever still waits after two comes back later. */
  static final Duration MAX_WAIT = Duration.ofMinutes(2);

  private final ReentrantLock lock = new ReentrantLock();

  /**
   * Takes the lock, waiting {@code max} at most. Past it a {@link HostBusy} for a caller that limits its waits ({@code
   * slotWait}, see {@code PoliteHttp.get}), else a {@link RuleFileBusy}; an interrupt is a non-retryable {@link
   * HttpProblem} with the thread's flag set again. {@code uri}: the request that needs the file.
   */
  void lock(URI uri, Duration max, @Nullable Duration slotWait) {
    try {
      if (lock.tryLock(max.toNanos(), TimeUnit.NANOSECONDS)) return;
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      URI safe = PoliteHttp.redact(uri);
      throw new HttpProblem(safe, 0, false, "Interrupted: " + safe, e);
    }
    if (slotWait != null) throw new HostBusy(PoliteHttp.redact(uri), max);
    throw new RuleFileBusy(uri, max);
  }

  void unlock() {
    lock.unlock();
  }
}

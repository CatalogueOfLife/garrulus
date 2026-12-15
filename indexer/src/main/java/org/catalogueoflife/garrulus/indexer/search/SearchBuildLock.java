package org.catalogueoflife.garrulus.indexer.search;

import java.util.concurrent.locks.ReentrantLock;
import org.springframework.stereotype.Component;

/**
 * The lock of the copies of the index on the cluster: the start of a {@code SEARCH_REBUILD} holds it from its check of
 * running builds through its new BUILDING row, the replicas it drops and the index it creates; the finish of a build
 * ({@code afterSwap}) and {@link SearchRetirement} hold it while they check for a running build and raise a live index
 * to one replica. So a replica is never raised beside a build that has just started (a third copy), and two starts
 * never overlap.
 *
 * <p>It is local to this JVM, which is enough: one indexer runs. It is never taken together with the
 * {@link SearchWriteLock} (the finish releases that before {@code afterSwap}); should one path ever need both, it takes
 * this one first. {@link SearchRetirement} takes it inside its own monitor, and nobody takes that monitor holding this.
 */
@Component
public class SearchBuildLock {

  /** Held until {@link #close}; use in try-with-resources. */
  public final class Hold implements AutoCloseable {
    private boolean open = true;

    @Override
    public void close() {
      if (open) {
        open = false;
        lock.unlock();
      }
    }
  }

  private final ReentrantLock lock = new ReentrantLock();

  /** Waits for the lock (it is never held for long: one start, or one check and raise). */
  public Hold hold() {
    lock.lock();
    return new Hold();
  }

  /** Whether a thread waits for the lock (tests). */
  boolean hasQueuedThreads() {
    return lock.hasQueuedThreads();
  }
}

package org.catalogueoflife.garrulus.indexer.search;

import java.util.concurrent.locks.ReentrantLock;
import org.springframework.stereotype.Component;

/**
 * The one lock of writes to the live search index: {@link SearchSync#tick} holds it for each batch (and reads the LIVE
 * index again under it) and for the purge, and the rebuild holds it for its swap of the alias, so no batch of the sync
 * runs across a swap. Nobody holds it for long: a swap waits at most one batch of the sync, and the sync waits for the
 * swap's last few rows of the outbox and the alias move.
 */
@Component
public class SearchWriteLock {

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

  /** Waits for the lock; an interrupt ends the wait with the exception and the flag cleared as usual. */
  public Hold hold() throws InterruptedException {
    lock.lockInterruptibly();
    return new Hold();
  }

  /** Whether the current thread holds the lock (for assertions). */
  public boolean isHeldByCurrentThread() {
    return lock.isHeldByCurrentThread();
  }
}

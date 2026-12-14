package org.catalogueoflife.garrulus.indexer.search;

import java.util.concurrent.locks.ReentrantLock;
import org.springframework.stereotype.Component;

/**
 * The one lock of writes to the live search index: {@link SearchSync#tick} holds it for a whole tick, and a swap of
 * the alias (the rebuild's last step) holds it too, so a tick never interleaves with a swap.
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

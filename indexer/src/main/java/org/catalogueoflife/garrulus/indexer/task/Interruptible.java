package org.catalogueoflife.garrulus.indexer.task;

import java.util.concurrent.locks.Lock;

/** Waits that a task's time limit ({@link TaskDispatcher}) can end. */
public final class Interruptible {

  private Interruptible() {
  }

  /**
   * Takes the lock, as long as it takes, unless the thread is interrupted: then an {@link IllegalStateException} with the
   * thread's flag set again. {@code Lock.lock()} would go on waiting.
   */
  public static void lock(Lock lock, String what) {
    try {
      lock.lockInterruptibly();
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new IllegalStateException("Interrupted while waiting for " + what, e);
    }
  }
}

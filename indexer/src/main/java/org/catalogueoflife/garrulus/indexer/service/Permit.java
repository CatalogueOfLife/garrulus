package org.catalogueoflife.garrulus.indexer.service;

import java.util.concurrent.atomic.AtomicBoolean;
import org.jspecify.annotations.Nullable;

/**
 * One request to a service of the {@link ServiceRegister}, taken before the request and closed after it (try with
 * resources). Report its outcome first: {@link #ok()} for any answer but 502, 503 and 504 (4xx, 429 and a plain 500
 * included, {@link #failureStatus}), {@link #failed(String)} for a 502, 503 or 504 or a connection failure before the
 * status line, {@link #unknownHost(String)} for a
 * name that did not resolve. Anything else (a passed deadline, a stream broken after the status line, a refusal) is no
 * outcome: just close it. Only the first outcome counts. A permit outside the register is a no-op.
 */
public final class Permit implements AutoCloseable {

  /** The permit of a request outside the register: does nothing. */
  static final Permit NOOP = new Permit(null, null);

  private final @Nullable ServiceRegister register;
  private final ServiceRegister.@Nullable Entry entry;
  private final AtomicBoolean done = new AtomicBoolean();

  Permit(@Nullable ServiceRegister register, ServiceRegister.@Nullable Entry entry) {
    this.register = register;
    this.entry = entry;
  }

  /**
   * True for the statuses that count as a service failure: 502, 503 and 504 (a gateway or the service saying it is down
   * or busy). Every other status is an answer, a plain 500 included: a bad name or a heavy query answered with 500 says
   * nothing about the service being down.
   */
  public static boolean failureStatus(int status) {
    return status == 502 || status == 503 || status == 504;
  }

  /** The service answered (any status but 502, 503 and 504). */
  public void ok() {
    if (entry != null && done.compareAndSet(false, true)) register.ok(entry, this);
  }

  /** A service failure: a 502, 503 or 504, or a connection failure before the status line. */
  public void failed(String message) {
    if (entry != null && done.compareAndSet(false, true)) register.failed(entry, this, message);
  }

  /**
   * The service's host name did not resolve: a failure where that is an outage ({@link Service#unknownHostIsOutage()}),
   * else a configuration error, no failure (and, for the passive test, no answer).
   */
  public void unknownHost(String message) {
    if (entry == null) return;
    if (entry.service.unknownHostIsOutage()) {
      failed(message);
    } else if (done.compareAndSet(false, true)) {
      register.noAnswer(entry, this);
    }
  }

  /** Ends the request. Without an outcome a passive test counts as no answer: a new hold. */
  @Override
  public void close() {
    if (entry != null && done.compareAndSet(false, true)) register.noAnswer(entry, this);
  }
}

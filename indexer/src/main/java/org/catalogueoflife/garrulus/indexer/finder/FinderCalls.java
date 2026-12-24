package org.catalogueoflife.garrulus.indexer.finder;

import java.time.Clock;
import java.time.Duration;
import java.util.function.Supplier;
import org.catalogueoflife.garrulus.finder.api.NameFinder;
import org.catalogueoflife.garrulus.finder.gnfinder.GnfinderUnavailableException;
import org.catalogueoflife.garrulus.finder.remote.FinderBusyException;
import org.catalogueoflife.garrulus.finder.remote.FinderUnavailableException;
import org.catalogueoflife.garrulus.finder.remote.RemoteNameFinder;
import org.catalogueoflife.garrulus.indexer.service.Permit;
import org.catalogueoflife.garrulus.indexer.service.ServiceRegister;
import org.catalogueoflife.garrulus.indexer.task.ServiceOutageException;
import org.jspecify.annotations.Nullable;

/**
 * Runs the calls of a task handler into its {@link NameFinder} and reports them to the {@link ServiceRegister}: to
 * {@code FINDER} for a finder service ({@link RemoteNameFinder}), else to {@code GNFINDER}. While that service is held
 * down, a call throws {@link org.catalogueoflife.garrulus.indexer.service.ServiceDown} without calling the finder (the
 * dispatcher defers the task). An unavailable gnfinder or finder service ({@link GnfinderUnavailableException},
 * {@link FinderUnavailableException} in the cause chain) is a failure and a {@link ServiceOutageException} that defers
 * the task without using an attempt. A finder service that runs as many calls as it allows (429,
 * {@link FinderBusyException}) is up; its task comes back after a minute, without using an attempt either. Any other outcome, a result or another error (a 500, a 4xx or a read timeout on one
 * document), means the service answered or took the request: ok, so a passive test that meets a bad document ends the
 * hold.
 */
public final class FinderCalls {

  static final Duration BUSY_DELAY = Duration.ofMinutes(1);

  private final ServiceRegister register;
  private final String serviceId;
  private final Clock clock;
  private final Duration outageDelay;

  public FinderCalls(@Nullable NameFinder finder, ServiceRegister register, Clock clock, Duration outageDelay) {
    this.register = register;
    this.serviceId = finder instanceof RemoteNameFinder ? "FINDER" : "GNFINDER";
    this.clock = clock;
    this.outageDelay = outageDelay;
  }

  /** The register's id of the service the finder calls. */
  public String serviceId() {
    return serviceId;
  }

  /** A call that asks the finder's service (a finder run), reported to the register. */
  public <T> T reported(Supplier<T> call) {
    try (Permit permit = register.acquire(serviceId)) {
      return run(call, permit);
    }
  }

  /**
   * A call that is not reported: the finder's info (local in the pipeline; a finder service's first
   * {@code info()} does ask {@code /v1/info}, then it is kept). An outage still becomes a
   * {@link ServiceOutageException}.
   */
  public <T> T unreported(Supplier<T> call) {
    return run(call, null);
  }

  private <T> T run(Supplier<T> call, @Nullable Permit permit) {
    T result;
    try {
      result = call.get();
    } catch (RuntimeException e) {
      for (Throwable t = e; t != null; t = t.getCause()) {
        String service = t instanceof GnfinderUnavailableException ? "gnfinder"
            : t instanceof FinderUnavailableException ? "finder" : null;
        if (service != null) {
          if (permit != null) failed(permit, t);
          throw new ServiceOutageException(service, clock.instant().plus(outageDelay), e);
        }
        if (t instanceof FinderBusyException) {
          if (permit != null) permit.ok();
          throw new ServiceOutageException("finder", clock.instant().plus(BUSY_DELAY), e);
        }
        if (t.getCause() == t) break;
      }
      if (permit != null) permit.ok(); // the service answered or took the request: this document failed
      throw e;
    }
    if (permit != null) permit.ok();
    return result;
  }

  /** An unavailable finder: a failure, but an unknown host of a local service is a configuration error. */
  private static void failed(Permit permit, Throwable unavailable) {
    String message = String.valueOf(unavailable.getMessage());
    for (Throwable t = unavailable; t != null; t = t.getCause()) {
      if (t instanceof java.net.UnknownHostException) {
        permit.unknownHost(message);
        return;
      }
      if (t.getCause() == t) break;
    }
    permit.failed(message);
  }
}

package org.catalogueoflife.garrulus.indexer.service;

import java.net.URI;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import org.catalogueoflife.garrulus.indexer.http.HttpProblem;
import org.catalogueoflife.garrulus.indexer.http.PoliteHttp;

/**
 * A request to a service the {@link ServiceRegister} holds down, refused without touching the network: retryable,
 * status 0. The dispatcher defers the task to {@link #nextTry()} without using an attempt.
 */
public final class ServiceDown extends HttpProblem {

  private final String serviceId;
  private final Instant nextTry;

  /**
   * @param uri the request's URL (redacted here)
   */
  public ServiceDown(String serviceId, String name, URI uri, Instant since, Instant nextTry) {
    super(PoliteHttp.redact(uri), 0, true, ServiceRegister.cap(name + " is down since "
        + since.truncatedTo(ChronoUnit.SECONDS) + ", next try " + nextTry.truncatedTo(ChronoUnit.SECONDS) + ": "
        + PoliteHttp.redact(uri)), null);
    this.serviceId = serviceId;
    this.nextTry = nextTry;
  }

  public String serviceId() {
    return serviceId;
  }

  /** When the service lets a request through again. */
  public Instant nextTry() {
    return nextTry;
  }
}

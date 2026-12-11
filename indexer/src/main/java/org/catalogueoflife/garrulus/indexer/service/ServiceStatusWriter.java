package org.catalogueoflife.garrulus.indexer.service;

import java.time.Instant;
import org.catalogueoflife.garrulus.store.service.ServiceStatusMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Stores the register's state changes in {@code service_status}: a transition at once, a successful answer as
 * {@code last_ok_at} (the register reports it at most once a minute per service). A failing write is a WARN and never
 * thrown: the in-memory state is authoritative.
 */
public class ServiceStatusWriter implements ServiceListener {

  private static final Logger LOG = LoggerFactory.getLogger(ServiceStatusWriter.class);

  private final ServiceStatusMapper mapper;

  public ServiceStatusWriter(ServiceStatusMapper mapper) {
    this.mapper = mapper;
  }

  @Override
  public void changed(ServiceState s) {
    try {
      mapper.transition(s.id(), s.state(), s.since(), s.lastFailureAt(), s.lastError() == null ? null : ServiceRegister.cap(s.lastError()),
          s.nextTry());
    } catch (RuntimeException e) {
      LOG.warn("Cannot store the state {} of service {}: {}", s.state(), s.id(), e.toString());
    }
  }

  @Override
  public void ok(String id, Instant at) {
    try {
      mapper.touchOk(id, at);
    } catch (RuntimeException e) {
      LOG.warn("Cannot store the last answer of service {}: {}", id, e.toString());
    }
  }
}

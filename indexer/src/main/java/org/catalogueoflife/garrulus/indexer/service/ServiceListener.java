package org.catalogueoflife.garrulus.indexer.service;

import java.time.Instant;

/**
 * Told by the {@link ServiceRegister} about every change of a service's state and, at most once a minute per service,
 * about a successful answer. Called outside the register's locks; an exception is logged and otherwise ignored.
 */
public interface ServiceListener {

  ServiceListener NONE = new ServiceListener() {
    @Override
    public void changed(ServiceState s) {
    }

    @Override
    public void ok(String id, Instant at) {
    }
  };

  /** A transition (to UP or DOWN, or a new hold while DOWN). */
  void changed(ServiceState s);

  /** The service answered at {@code at}. */
  void ok(String id, Instant at);
}

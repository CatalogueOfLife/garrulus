package org.catalogueoflife.garrulus.indexer.match;

import java.time.Instant;
import org.catalogueoflife.garrulus.indexer.task.ServiceOutageException;

/**
 * CLB failed on more names of one work than it may leave unmatched. For the work's own task that is an outage: it waits
 * and tries again. An XR replacement, one task for all works, leaves the work out instead.
 */
public class NamesAtFaultException extends ServiceOutageException {
  public NamesAtFaultException(String service, Instant retryAt, Throwable cause) {
    super(service, retryAt, cause);
  }
}

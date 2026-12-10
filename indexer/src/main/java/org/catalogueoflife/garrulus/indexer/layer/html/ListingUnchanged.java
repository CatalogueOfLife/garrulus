package org.catalogueoflife.garrulus.indexer.layer.html;

import java.io.IOException;

/** The site answered 304 to the listing's conditional GET: nothing changed since the last visit. */
public final class ListingUnchanged extends IOException {

  public ListingUnchanged() {
    super("listing unchanged (304)");
  }

  /** A signal, not a failure: no stack trace. */
  @Override
  public synchronized Throwable fillInStackTrace() {
    return this;
  }
}

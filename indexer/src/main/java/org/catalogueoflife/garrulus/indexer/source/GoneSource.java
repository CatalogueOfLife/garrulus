package org.catalogueoflife.garrulus.indexer.source;

import org.catalogueoflife.garrulus.store.source.SourceMapper;
import org.slf4j.Logger;

/**
 * A task that names a journal which no longer exists (merged into another by {@code MERGE_SOURCE}, or deleted) ends DONE
 * with an INFO instead of failing: the one place that words the log line, with the survivor when there is one.
 */
public final class GoneSource {

  private GoneSource() {
  }

  /** Logs "{@code what}: source {@code id} is gone (merged into n)" at INFO; the redirect is read for the log only. */
  public static void log(Logger log, SourceMapper sources, String what, long id) {
    Long survivor = sources.redirectOf(id);
    if (survivor == null) {
      log.info("{}: source {} is gone (deleted); nothing to do", what, id);
    } else {
      log.info("{}: source {} is gone (merged into {}); nothing to do", what, id, survivor);
    }
  }
}

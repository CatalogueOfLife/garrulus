package org.catalogueoflife.garrulus.indexer.layer;

import java.util.List;
import org.jspecify.annotations.Nullable;

/**
 * One page of a layer: its records, the position of the next page (null on the last page), the external calls it took
 * and the records the layer itself left out (unreadable, or not an article). {@code completion} runs once the works of
 * a last page are stored and the route's lifecycle has seen it ({@link LayerHarvestHandler#lastPage}), before the run
 * is DONE: a layer puts there what must not happen before its works are safe (a feed's validators, bookkeeping that
 * needs the stored works) or must come after the lifecycle's {@code markOk} (a route's {@code last_error}).
 * {@code afterStore} runs after the works of every page, last or not, are stored: bookkeeping about those works that
 * needs their ids and must not wait for the end of a multi-page job (the J-STAGE page reads).
 */
public record LayerPage(List<HarvestedWork> works, @Nullable String nextPosition, int calls, int skipped,
    Runnable completion, Runnable afterStore) {

  public LayerPage(List<HarvestedWork> works, @Nullable String nextPosition, int calls, int skipped,
      Runnable completion) {
    this(works, nextPosition, calls, skipped, completion, () -> { });
  }

  public LayerPage(List<HarvestedWork> works, @Nullable String nextPosition, int calls, int skipped) {
    this(works, nextPosition, calls, skipped, () -> { }, () -> { });
  }
}

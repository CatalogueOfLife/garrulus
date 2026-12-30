package org.catalogueoflife.garrulus.indexer.content;

import java.util.Optional;
import org.catalogueoflife.garrulus.store.source.Source;
import org.catalogueoflife.garrulus.store.work.Work;
import org.jspecify.annotations.Nullable;

/** One way to get the full text of a work. Register as a bean ordered with {@code @Order}; lower runs first. */
public interface ContentRoute {

  /** A {@code content.route} value. */
  String route();

  boolean applies(Work w, @Nullable Source s);

  /**
   * As {@link #applies(Work, Source)}, told whether the run re-fetches a full text that is gone for a forced
   * {@code FIND_NAMES} ({@code RESOLVE_CONTENT} with {@code "reprocess":true}). Only a route that must not repeat a
   * fetch otherwise (the institutional route) looks at it.
   */
  default boolean applies(Work w, @Nullable Source s, boolean reprocess) {
    return applies(w, s);
  }

  /**
   * Empty when the route has nothing. Throws for a problem: a retryable {@link
   * org.catalogueoflife.garrulus.indexer.http.HttpProblem} when the service is down, a non-retryable one (or any other
   * exception) for a failure that would repeat; {@code RESOLVE_CONTENT} tells the two apart on a reprocess.
   */
  Optional<FetchedContent> fetch(Work w, @Nullable Source s);

  /**
   * As {@link #fetch(Work, Source)}, told whether the run re-fetches a full text that is gone, as for
   * {@link #applies(Work, Source, boolean)}. Only the PDF route looks at it.
   */
  default Optional<FetchedContent> fetch(Work w, @Nullable Source s, boolean reprocess) {
    return fetch(w, s);
  }

  /**
   * True when the route has yet to look for the work's full text, in tasks of its own after this run (the PDFs of the
   * history, {@code PDF_FETCH} and {@code PDF_READ}): a route of last resort is not asked meanwhile.
   */
  default boolean later(Work w) {
    return false;
  }

  /**
   * True for a route of last resort (the institutional route): {@code RESOLVE_CONTENT} skips it in a run where an
   * earlier route was down, waits for its budget or looks {@link #later} (it may still have the open text), and an outage
   * ({@link org.catalogueoflife.garrulus.indexer.task.ServiceOutageException}) or a spent cap
   * ({@link org.catalogueoflife.garrulus.indexer.cost.BudgetExhaustedException}) of it defers the whole task.
   */
  default boolean lastResort() {
    return false;
  }

  /** True for a route that costs money per call; {@code RESOLVE_CONTENT} with {@code freeOnly} skips it. */
  default boolean paid() {
    return false;
  }
}

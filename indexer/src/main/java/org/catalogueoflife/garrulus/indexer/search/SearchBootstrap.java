package org.catalogueoflife.garrulus.indexer.search;

import java.util.stream.Stream;
import org.catalogueoflife.garrulus.search.SearchProperties;
import org.catalogueoflife.garrulus.search.SearchSchema;
import org.catalogueoflife.garrulus.search.SearchUnavailableException;
import org.catalogueoflife.garrulus.search.admin.SearchIndices;
import org.catalogueoflife.garrulus.store.search.SearchIndexRow;
import org.catalogueoflife.garrulus.store.search.SearchStateMapper;
import org.catalogueoflife.garrulus.store.task.TaskPriority;
import org.catalogueoflife.garrulus.store.task.TaskQueue;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/**
 * At start (only with {@code garrulus.search.sync-enabled}) queues {@code SEARCH_REBUILD {}} at LIVE with the key
 * {@code search-rebuild:v<VERSION>} when the index of this schema version is missing: the database has no LIVE and no
 * BUILDING index of this version under the prefix, or, when Elasticsearch answers, the alias of this version is not
 * there. Also when the database was restored into a new cluster (a dump and restore, a major upgrade that way), whose
 * transaction ids start again: the outbox cursor of the index is then ahead of every new change, and the sync would
 * pass over all of them without a word. When Elasticsearch does not answer, the database decides alone (one WARN). A build already running makes the
 * queued task a no-op. Nothing escapes: a failure is a WARN and the indexer starts as usual.
 */
@Component
public class SearchBootstrap {

  private static final Logger LOG = LoggerFactory.getLogger(SearchBootstrap.class);

  private final SearchStateMapper state;
  private final SearchIndices indices;
  private final SearchProperties props;
  private final TaskQueue queue;

  public SearchBootstrap(SearchStateMapper state, SearchIndices indices, SearchProperties props, TaskQueue queue) {
    this.state = state;
    this.indices = indices;
    this.props = props;
    this.queue = queue;
  }

  @EventListener(ApplicationReadyEvent.class)
  public void onReady() {
    if (!props.syncEnabled()) return;
    try {
      String missing = missing();
      if (missing == null) return;
      long id = queue.enqueue(SearchRebuildHandler.TYPE, "{}", TaskPriority.LIVE, SearchRebuildHandler.BOOTSTRAP_KEY);
      LOG.info("Search index of schema version {}: {}; SEARCH_REBUILD queued (task {})", SearchSchema.VERSION,
          missing, id);
    } catch (RuntimeException e) {
      LOG.warn("Search bootstrap could not check the index of schema version {}: {}", SearchSchema.VERSION,
          e.toString());
    }
  }

  /**
   * Whether an index of this version has a cursor that this cluster's transaction ids have not reached; null when none.
   * A build among them would end with such a cursor too: it is FAILED. The outbox rows of the old cluster go, the new
   * build reads every work.
   */
  private @Nullable String restored() {
    long next = state.nextXid();
    String why = null;
    for (SearchIndexRow r : Stream.concat(state.byState("LIVE").stream(), state.byState("BUILDING").stream()).toList()) {
      if (r.schemaVersion() != SearchSchema.VERSION || !SearchSchema.ours(props.index(), r.name())
          || r.cursor().xid() <= next) continue;
      why = "the cursor of " + r.name() + " is at transaction " + r.cursor().xid() + ", this database's next one is "
          + next + " (restored into a new cluster), so no change would reach the search";
      LOG.error("Search index: {}; it is built again", why);
      state.failBuild(r.name(), r.taskKey(), why); // only a BUILDING one
    }
    if (why != null) LOG.info("Search outbox: {} rows of the old cluster deleted", state.purgeForeignOutbox());
    return why;
  }

  /** Why a build is needed, null when none is. */
  private @Nullable String missing() {
    String restored = restored();
    if (restored != null) return restored;
    String prefix = props.index();
    boolean known = Stream.concat(state.byState("LIVE").stream(), state.byState("BUILDING").stream())
        .anyMatch(r -> r.schemaVersion() == SearchSchema.VERSION && SearchSchema.ours(prefix, r.name()));
    if (!known) return "the database has no live index and no build";
    String alias = SearchSchema.alias(prefix);
    try {
      return indices.aliasTarget(alias) == null ? "Elasticsearch has no alias " + alias : null;
    } catch (SearchUnavailableException e) {
      LOG.warn("Search bootstrap: Elasticsearch does not answer ({}); the database has an index of schema version {}, "
          + "so no build is queued", e.getMessage(), SearchSchema.VERSION);
      return null;
    }
  }
}

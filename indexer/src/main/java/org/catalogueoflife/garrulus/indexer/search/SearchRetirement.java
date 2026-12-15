package org.catalogueoflife.garrulus.indexer.search;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import org.catalogueoflife.garrulus.search.SearchProperties;
import org.catalogueoflife.garrulus.search.SearchSchema;
import org.catalogueoflife.garrulus.search.admin.SearchIndices;
import org.catalogueoflife.garrulus.store.search.SearchIndexRow;
import org.catalogueoflife.garrulus.store.search.SearchReaderRow;
import org.catalogueoflife.garrulus.store.search.SearchStateMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Step 2 of a schema change (spec "Bootstrap and schema changes"): the LIVE index of another schema version goes once
 * the web of this version reads and no web of that version has for ten minutes ({@code search_reader}, which every web
 * writes each minute). Then its index is deleted, its row RETIRED with its failure rows deleted, and this version's
 * LIVE index, kept at one copy until then, raised to one replica (not while a build of this version runs, which keeps
 * the cluster at two copies itself; the build's finish raises it). The check for a build and the raise hold the
 * {@link SearchBuildLock}, inside this class's monitor. An index of another version whose web read within
 * the ten minutes stays, and so does every BUILDING index.
 *
 * <p>{@link #check} runs every minute on the default scheduler and does nothing with {@code
 * garrulus.search.sync-enabled} false; nothing escapes it (a failure is a WARN, and the next minute tries again: the
 * index is deleted before the replica is raised and the row retired last, so every step is repeated until it is done).
 */
@Component
public class SearchRetirement {

  /** How long a web must have been seen (this version) or not seen (another one). */
  static final Duration QUIET = Duration.ofMinutes(10);

  private static final Logger LOG = LoggerFactory.getLogger(SearchRetirement.class);

  private final SearchStateMapper state;
  private final SearchIndices indices;
  private final SearchProperties props;
  private final SearchBuildLock buildLock;
  private final Clock clock;

  public SearchRetirement(SearchStateMapper state, SearchIndices indices, SearchProperties props,
      SearchBuildLock buildLock, Clock clock) {
    this.state = state;
    this.indices = indices;
    this.props = props;
    this.buildLock = buildLock;
    this.clock = clock;
  }

  @Scheduled(fixedDelay = 1, initialDelay = 1, timeUnit = TimeUnit.MINUTES)
  public synchronized void check() {
    if (!props.syncEnabled()) return;
    try {
      retire();
    } catch (RuntimeException e) {
      LOG.warn("Search retirement failed, it tries again in a minute: {}", e.toString());
    }
  }

  private void retire() {
    String prefix = props.index();
    List<SearchIndexRow> live = state.byState("LIVE").stream()
        .filter(r -> SearchSchema.ours(prefix, r.name())).toList();
    // byState is ordered by creation: the newest LIVE index of this version
    SearchIndexRow mine = live.stream().filter(r -> r.schemaVersion() == SearchSchema.VERSION)
        .reduce((a, b) -> b).orElse(null);
    List<SearchIndexRow> others = live.stream().filter(r -> r.schemaVersion() != SearchSchema.VERSION).toList();
    if (mine == null || others.isEmpty()) return;

    Map<Integer, Instant> seen = new HashMap<>();
    for (SearchReaderRow r : state.readers()) seen.put(r.version(), r.seenAt());
    Instant quietSince = clock.instant().minus(QUIET);
    Instant mineSeen = seen.get(SearchSchema.VERSION);
    if (mineSeen == null || mineSeen.isBefore(quietSince)) return; // no web reads this version yet
    List<SearchIndexRow> gone = others.stream().filter(o -> {
      Instant s = seen.get(o.schemaVersion());
      return s == null || !s.isAfter(quietSince);
    }).toList();
    if (gone.isEmpty()) return;

    for (SearchIndexRow o : gone) indices.delete(o.name());
    // the check for a build and the raise as one step against a start, which writes its row before it drops replicas
    try (SearchBuildLock.Hold hold = buildLock.hold()) {
      boolean building = state.byState("BUILDING").stream()
          .anyMatch(r -> r.schemaVersion() == SearchSchema.VERSION && SearchSchema.ours(prefix, r.name()));
      if (gone.size() == others.size() && !building) indices.setReplicas(mine.name(), 1);
    }
    for (SearchIndexRow o : gone) {
      state.setState(o.name(), "RETIRED", null);
      state.deleteFailures(o.name());
      LOG.info("Search index {} of schema version {} retired and deleted: the web reads version {} ({})", o.name(),
          o.schemaVersion(), SearchSchema.VERSION, mine.name());
    }
  }
}

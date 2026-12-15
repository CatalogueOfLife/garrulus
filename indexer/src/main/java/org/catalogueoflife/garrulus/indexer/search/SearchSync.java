package org.catalogueoflife.garrulus.indexer.search;

import co.elastic.clients.elasticsearch.ElasticsearchClient;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.catalogueoflife.garrulus.indexer.service.Permit;
import org.catalogueoflife.garrulus.indexer.service.ServiceRegister;
import org.catalogueoflife.garrulus.indexer.task.SchedulerConfig;
import org.catalogueoflife.garrulus.search.SearchProperties;
import org.catalogueoflife.garrulus.search.SearchSchema;
import org.catalogueoflife.garrulus.search.SearchUnavailableException;
import org.catalogueoflife.garrulus.search.doc.WorkDoc;
import org.catalogueoflife.garrulus.search.doc.WorkDocLoader;
import org.catalogueoflife.garrulus.search.doc.WorkDocWriter;
import org.catalogueoflife.garrulus.store.search.OutboxPos;
import org.catalogueoflife.garrulus.store.search.OutboxRow;
import org.catalogueoflife.garrulus.store.search.SearchIndexRow;
import org.catalogueoflife.garrulus.store.search.SearchStateMapper;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Carries the changes of the work tables to the live search index: the triggers of V33 queue the id of every changed
 * listed work in {@code search_outbox}, this class reads the rows after the index's cursor, builds the documents of
 * those works from Postgres ({@link WorkDocLoader}) and writes them in one bulk ({@link WorkDocWriter}); a work that is
 * no longer listed is deleted from the index. Every row is a full index or delete of the work as it is now, so a batch
 * may be sent again and the same work in several rows costs one document.
 *
 * <p>{@link #tick} (every {@code garrulus.search.sync-interval}, on the {@link SchedulerConfig#SEARCH} scheduler;
 * nothing with {@code garrulus.search.sync-enabled} false) syncs the LIVE index of this schema version through the
 * alias, batch after batch while a full batch ({@code garrulus.search.sync-batch} rows) comes back, then deletes the
 * outbox rows that every LIVE and BUILDING index of any version has passed ({@link #purge}). It takes the
 * {@link SearchWriteLock} for each batch and reads the LIVE row again under it, and for the purge: a rebuild's swap,
 * which holds the lock too, waits at most one batch, and a batch after the swap reads and moves the new LIVE row's
 * cursor, never the retired one's. Without a LIVE row of this version it does nothing
 * (the rows stay for the build that comes). Nothing escapes it: a failure leaves the cursor where it was, is stored as
 * the index's {@code last_error} (cleared by the next batch that works) and logged at most once a minute, and an
 * outage (not a 429 or a 500: {@link SearchOutcome}) is reported to the service register ({@code ELASTICSEARCH}), whose
 * short hold ({@code garrulus.services.elasticsearch.hold}, 30s) then pauses the sync.
 *
 * <p><b>For the rebuild's catch-up:</b> {@link #syncBatch} is one step on any index row: it reads the batch after the
 * row's cursor, writes it to {@code target} (the alias for the LIVE index, the physical index name of a BUILDING one),
 * records or clears failures under the index's name, moves the cursor and answers how many outbox rows it consumed
 * (a full batch means more may wait); it throws on failure and leaves the cursor, and the caller handles the error
 * (as {@link #tick} does) and holds the {@link SearchWriteLock} if the write may meet a swap. A document Elasticsearch
 * refuses for good (the nested-objects limit) is no failure of the batch: it goes to {@code search_failure} and the
 * cursor moves past it.
 */
@Component
public class SearchSync {

  private static final Logger LOG = LoggerFactory.getLogger(SearchSync.class);

  /** The WARN of a failing sync is repeated at most this often. */
  static final Duration WARN_INTERVAL = Duration.ofMinutes(1);
  private static final int MAX_ERROR = 500;
  private static final String SERVICE = "ELASTICSEARCH";

  private final SearchStateMapper state;
  private final WorkDocLoader loader;
  private final WorkDocWriter writer;
  private final ElasticsearchClient client;
  private final SearchProperties props;
  private final SearchWriteLock lock;
  private final ServiceRegister register;
  private final Clock clock;

  /** The position the outbox was last purged to; guarded by the write lock. */
  private @Nullable OutboxPos purgedTo;
  private volatile @Nullable Instant lastWarn;

  @Autowired
  public SearchSync(SearchStateMapper state, WorkDocLoader loader, WorkDocWriter writer,
      @Qualifier("bulkClient") ElasticsearchClient client, SearchProperties props, SearchWriteLock lock,
      ServiceRegister register, Clock clock) {
    this.state = state;
    this.loader = loader;
    this.writer = writer;
    this.client = client;
    this.props = props;
    this.lock = lock;
    this.register = register;
    this.clock = clock;
  }

  /** The scheduled entry point: nothing when the sync is switched off. */
  @Scheduled(fixedDelayString = "${garrulus.search.sync-interval:2s}", scheduler = SchedulerConfig.SEARCH)
  void scheduled() {
    if (props.syncEnabled()) tick();
  }

  /**
   * One round: syncs this version's LIVE index to the end of the outbox, then purges what every index has passed.
   *
   * @return the works written (indexed or deleted); 0 when there is no LIVE index of this version, nothing to do, or
   *     the sync failed (see the class description)
   */
  public int tick() {
    int written = 0;
    try {
      String alias = SearchSchema.alias(props.index());
      while (true) {
        try (SearchWriteLock.Hold hold = lock.hold()) {
          // read under the lock: a swap may have made another index LIVE since the last batch
          SearchIndexRow live = state.live(SearchSchema.VERSION);
          if (live == null) return written;
          Batch batch;
          try {
            batch = batch(live, alias, true);
          } catch (RuntimeException e) {
            failed(live, e);
            return written;
          }
          written += batch.written();
          if (batch.rows() < props.syncBatch()) break;
        }
      }
      try (SearchWriteLock.Hold hold = lock.hold()) {
        purge();
      }
      return written;
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      return written;
    } catch (RuntimeException e) {
      warn("Search sync cannot read its state: " + e);
      return written;
    }
  }

  /**
   * One batch of the outbox for one index, see the class description.
   *
   * @param index        the index's row as it is now (its cursor is where the batch starts)
   * @param target       where the documents go: the alias, or the physical name of a BUILDING index
   * @param requireAlias the target must be an alias (never creates an index)
   * @return the outbox rows consumed, at most {@code garrulus.search.sync-batch}; 0 when none wait
   * @throws SearchUnavailableException Elasticsearch cannot take the batch now (the cursor is unchanged)
   */
  public int syncBatch(SearchIndexRow index, String target, boolean requireAlias) {
    return batch(index, target, requireAlias).rows();
  }

  private record Batch(int rows, int written) {
  }

  private Batch batch(SearchIndexRow index, String target, boolean requireAlias) {
    List<OutboxRow> rows = state.outboxAfter(index.cursor(), props.syncBatch());
    if (rows.isEmpty()) return new Batch(0, 0);
    Set<Long> ids = new LinkedHashSet<>();
    for (OutboxRow r : rows) ids.add(r.workId());

    WorkDocWriter.WriteResult result;
    // the permit first: while the service is held down the batch is refused before its documents are read (a failing
    // Postgres read inside a passive test closes the permit without an answer: one more short hold, nothing worse)
    try (Permit permit = register.acquire(SERVICE)) {
      Map<Long, WorkDoc> docs = loader.load(ids);
      try {
        result = writer.write(client, target, ids, docs, requireAlias);
      } catch (RuntimeException e) {
        // only an outage is a failure of the service; a 429, a plain 500 or a refused request is an answer
        switch (SearchOutcome.of(e)) {
          case OUTAGE -> permit.failed(message(e));
          case ANSWERED -> permit.ok();
          case NONE -> { }
        }
        throw e;
      }
      permit.ok();
    }

    for (Map.Entry<Long, String> r : result.rejected().entrySet()) {
      state.recordFailure(r.getKey(), index.name(), cut(r.getValue()));
    }
    List<Long> clean = new ArrayList<>(ids);
    clean.removeAll(result.rejected().keySet());
    if (!clean.isEmpty()) state.clearFailures(index.name(), clean);
    if (!result.rejected().isEmpty()) {
      LOG.warn("Search index {}: {} works refused by Elasticsearch and skipped, see the search failures",
          index.name(), result.rejected().size());
    }

    state.setCursor(index.name(), rows.getLast().pos());
    if (index.lastError() != null) {
      state.setSyncError(index.name(), null);
      LOG.info("Search sync of {} works again", index.name());
    }
    return new Batch(rows.size(), result.indexed() + result.deleted());
  }

  /**
   * Deletes the outbox rows that every LIVE and every BUILDING index under the prefix, of any schema version, has
   * passed: an older build may still stand behind a newer one, and the LIVE index of another version (the older one
   * between the two steps of a schema change, frozen while this indexer runs) resumes from its own cursor after a
   * rollback to its indexer. Nothing without a LIVE index of this version (the rows stay for the build that comes).
   */
  private void purge() {
    SearchIndexRow live = state.live(SearchSchema.VERSION);
    if (live == null) return;
    OutboxPos min = live.cursor();
    for (String s : List.of("LIVE", "BUILDING")) {
      for (SearchIndexRow r : state.byState(s)) {
        if (SearchSchema.ours(props.index(), r.name()) && before(r.cursor(), min)) min = r.cursor();
      }
    }
    if (min.equals(purgedTo)) return;
    state.purgeOutbox(min);
    purgedTo = min;
  }

  /** Whether position a comes before b, by (xid, seq). */
  private static boolean before(OutboxPos a, OutboxPos b) {
    return a.xid() < b.xid() || (a.xid() == b.xid() && a.seq() < b.seq());
  }

  /** The sync of the index failed: the cursor stays, the reason is stored and (at most once a minute) logged. */
  private void failed(SearchIndexRow index, RuntimeException e) {
    String message = cut(message(e));
    try {
      if (!message.equals(index.lastError())) state.setSyncError(index.name(), message);
    } catch (RuntimeException db) {
      LOG.debug("Cannot store the search sync error: {}", db.toString());
    }
    warn("Search sync of " + index.name() + " failed, the cursor stays: " + message);
  }

  private void warn(String message) {
    Instant now = clock.instant();
    Instant last = lastWarn;
    if (last == null || !now.isBefore(last.plus(WARN_INTERVAL))) {
      lastWarn = now;
      LOG.warn("{}", message);
    }
  }

  private static String message(Throwable e) {
    return e.getMessage() == null ? e.toString() : e.getMessage();
  }

  private static String cut(String s) {
    return s.length() <= MAX_ERROR ? s : s.substring(0, MAX_ERROR);
  }
}

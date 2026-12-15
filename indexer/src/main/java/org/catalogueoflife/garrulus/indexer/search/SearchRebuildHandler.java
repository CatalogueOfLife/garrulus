package org.catalogueoflife.garrulus.indexer.search;

import co.elastic.clients.elasticsearch.ElasticsearchClient;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.catalogueoflife.garrulus.finder.api.FinderJson;
import org.catalogueoflife.garrulus.indexer.task.NonRetryableTaskException;
import org.catalogueoflife.garrulus.indexer.task.ServiceOutageException;
import org.catalogueoflife.garrulus.indexer.task.TaskHandler;
import org.catalogueoflife.garrulus.search.SearchProperties;
import org.catalogueoflife.garrulus.search.SearchSchema;
import org.catalogueoflife.garrulus.search.SearchUnavailableException;
import org.catalogueoflife.garrulus.search.admin.DiskCheck;
import org.catalogueoflife.garrulus.search.admin.SearchIndices;
import org.catalogueoflife.garrulus.search.doc.WorkDoc;
import org.catalogueoflife.garrulus.search.doc.WorkDocLoader;
import org.catalogueoflife.garrulus.search.doc.WorkDocWriter;
import org.catalogueoflife.garrulus.store.notice.AdminNoticeMapper;
import org.catalogueoflife.garrulus.store.search.SearchDocMapper;
import org.catalogueoflife.garrulus.store.search.SearchIndexRow;
import org.catalogueoflife.garrulus.store.search.SearchStateMapper;
import org.catalogueoflife.garrulus.store.task.Task;
import org.catalogueoflife.garrulus.store.task.TaskPriority;
import org.catalogueoflife.garrulus.store.task.TaskQueue;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * {@code SEARCH_REBUILD}: builds a new physical index of this schema version beside the live one and moves the alias
 * to it, so the cluster never holds more than two copies of the works index (spec "Rebuild"). Only indices and rows
 * under {@code garrulus.search.index} are ever looked at or touched. Three payloads:
 *
 * <ul>
 *   <li>{@code {}} (also {@code {"batch":n}}, default 2000, at most 10000): starts a build, all of it holding the
 *       {@link SearchBuildLock}. While a BUILDING index of this version has a live task (its {@code task_key} is held by
 *       a QUEUED or RUNNING task) it does nothing (INFO).
 *       While this version and an older one are both LIVE (between the two steps of a schema change) it refuses with a
 *       {@link NonRetryableTaskException} before anything changed: a build then would hold a third copy.
 *       A BUILDING index without one, or of another schema version, is set FAILED, but only while its row still holds
 *       the key that was read (a batch may have queued its continuation and recorded the new key meanwhile: then the
 *       start does nothing, INFO); then every index under the prefix that is neither a LIVE index (of any version), nor
 *       a build, nor the target of this version's alias is deleted with its failure rows. The disk check
 *       ({@link DiskCheck}, with the primary size of the largest live index; none: no check) refuses the build as a
 *       {@link NonRetryableTaskException} and the admin notice {@code SEARCH_DISK_LOW} (key
 *       {@code search-disk-low:<UTC date>}) before anything changed. Else the new BUILDING row is written first (at
 *       the outbox's safe position, with the first batch's key), then every live index drops to 0 replicas and the
 *       new index is created (0 replicas, refresh off, {@code garrulus.search.shards} primaries); a failure there sets
 *       the row FAILED. Then the first batch is queued.</li>
 *   <li>{@code {"index","afterId","batch"}} (key {@code search-build:<index>:<afterId>}): writes the next {@code batch}
 *       listed works after {@code afterId} to the new index, queues the next batch (or the finish when fewer came back)
 *       and only then records its progress with the key of that task, so a BUILDING row whose key no task holds is a
 *       build that died.</li>
 *   <li>{@code {"index","finish":true}} (key {@code search-build:<index>:finish}): catches up through the outbox from
 *       the build's start until a batch comes back short (every work touched since the start is written again as it
 *       is now; before each batch the row must still be BUILDING and the index there, else the task fails for good and
 *       a missing index's build is FAILED), sets refresh to 1 s and waits for green; then, holding the
 *       {@link SearchWriteLock}, writes the last rows of the outbox, moves the alias atomically and marks the index LIVE
 *       (the old LIVE index of this version RETIRED). After that lock, holding the {@link SearchBuildLock}, the old
 *       index is deleted with its failure rows and the new one raised to one replica, unless a LIVE index of another
 *       version remains ({@link SearchRetirement} raises it when that one goes) or a new build has started.</li>
 * </ul>
 *
 * <p>Every continuation queues at {@code LIVE} whatever the first task's priority: the old index is frozen while a
 * build of a new version runs, so it must not wait behind a backlog. Elasticsearch unavailable (unreachable, a 5xx, not
 * green in time) defers the task by 5 minutes without an attempt; every step may run again (at-least-once delivery):
 * a batch whose progress already passed it, or a step for an index that is no longer BUILDING, does nothing.
 * The handler runs only with {@code garrulus.search.sync-enabled}; without it its tasks wait in the queue.
 *
 * <p>Locks: the start and {@code afterSwap} take the {@link SearchBuildLock}, the swap the {@link SearchWriteLock};
 * no step holds both (the swap releases the write lock before {@code afterSwap}).
 */
@Component
public class SearchRebuildHandler implements TaskHandler {

  public static final String TYPE = "SEARCH_REBUILD";

  /** The key of the build the bootstrap queues. */
  public static final String BOOTSTRAP_KEY = "search-rebuild:v" + SearchSchema.VERSION;

  static final int DEFAULT_BATCH = 2000;
  static final int MAX_BATCH = 10_000;
  /** How long the finish waits for the new index to be green (all primaries started). */
  static final Duration GREEN_WAIT = Duration.ofMinutes(5);
  /** When a task that met an unavailable Elasticsearch runs again. */
  static final Duration OUTAGE_RETRY = Duration.ofMinutes(5);
  /** Outbox batches written under the lock at most; rows after them reach the new index through the sync. */
  static final int MAX_DRAIN_BATCHES = 10;
  static final String DISK_LOW = "SEARCH_DISK_LOW";

  private static final String SERVICE = "ELASTICSEARCH";
  private static final String BUILDING = "BUILDING";
  private static final String LIVE = "LIVE";
  private static final String RETIRED = "RETIRED";
  private static final String FAILED = "FAILED";
  private static final int MAX_ERROR = 500;

  private static final Logger LOG = LoggerFactory.getLogger(SearchRebuildHandler.class);

  private final SearchStateMapper state;
  private final SearchDocMapper docs;
  private final WorkDocLoader loader;
  private final WorkDocWriter writer;
  private final ElasticsearchClient client;
  private final SearchIndices indices;
  private final SearchProperties props;
  private final SearchSync sync;
  private final SearchWriteLock lock;
  private final TaskQueue queue;
  private final AdminNoticeMapper notices;
  private final TransactionTemplate tx;
  private final Clock clock;

  private final SearchBuildLock buildLock;

  public SearchRebuildHandler(SearchStateMapper state, SearchDocMapper docs, WorkDocLoader loader,
      WorkDocWriter writer, @Qualifier("bulkClient") ElasticsearchClient client, SearchIndices indices,
      SearchProperties props, SearchSync sync, SearchWriteLock lock, SearchBuildLock buildLock, TaskQueue queue,
      AdminNoticeMapper notices, TransactionTemplate tx, Clock clock) {
    this.state = state;
    this.docs = docs;
    this.loader = loader;
    this.writer = writer;
    this.client = client;
    this.indices = indices;
    this.props = props;
    this.sync = sync;
    this.lock = lock;
    this.buildLock = buildLock;
    this.queue = queue;
    this.notices = notices;
    this.tx = tx;
    this.clock = clock;
  }

  @Override
  public String type() {
    return TYPE;
  }

  /** Without the sync the indexer builds nothing either: the tasks wait. */
  @Override
  public boolean enabled() {
    return props.syncEnabled();
  }

  @Override
  public void handle(Task task) throws Exception {
    JsonNode p = FinderJson.mapper().readTree(task.payload());
    try {
      if (!p.hasNonNull("index")) {
        start(batchSize(p));
      } else if (p.path("finish").asBoolean(false)) {
        finish(p.get("index").asString());
      } else {
        batch(p.get("index").asString(), p.path("afterId").asLong(0), batchSize(p));
      }
    } catch (RuntimeException e) {
      if (unavailable(e)) throw new ServiceOutageException(SERVICE, clock.instant().plus(OUTAGE_RETRY), e);
      throw e;
    }
  }

  private static boolean unavailable(Throwable e) {
    for (Throwable t = e; t != null; t = t.getCause()) {
      if (t instanceof SearchUnavailableException) return true;
      if (t.getCause() == t) break;
    }
    return false;
  }

  private static int batchSize(JsonNode p) {
    int b = p.path("batch").asInt(DEFAULT_BATCH);
    return b < 1 ? DEFAULT_BATCH : Math.min(b, MAX_BATCH);
  }

  static String batchKey(String index, long afterId) {
    return "search-build:" + index + ":" + afterId;
  }

  static String finishKey(String index) {
    return "search-build:" + index + ":finish";
  }

  private static String batchPayload(String index, long afterId, int batch) {
    ObjectNode p = FinderJson.mapper().createObjectNode();
    p.put("index", index);
    p.put("afterId", afterId);
    p.put("batch", batch);
    return p.toString();
  }

  private static String finishPayload(String index) {
    ObjectNode p = FinderJson.mapper().createObjectNode();
    p.put("index", index);
    p.put("finish", true);
    return p.toString();
  }

  // ---------------------------------------------------------------------------------------------------- the start

  private void start(int batch) {
    try (SearchBuildLock.Hold hold = buildLock.hold()) {
      List<SearchIndexRow> builds = ours(state.byState(BUILDING));
      for (SearchIndexRow b : builds) {
        if (b.schemaVersion() == SearchSchema.VERSION && b.taskKey() != null && queue.live(b.taskKey()) != null) {
          LOG.info("SEARCH_REBUILD: index {} is being built (task {}), no second build is started", b.name(),
              b.taskKey());
          return;
        }
      }
      refuseThirdCopy();
      for (SearchIndexRow b : builds) {
        String why = b.schemaVersion() != SearchSchema.VERSION
            ? "a build of schema version " + b.schemaVersion() + ", which this indexer (version "
                + SearchSchema.VERSION + ") does not finish"
            : "the build stopped: no task holds its key " + b.taskKey();
        // only the row as it was read: a batch that queued its continuation and recorded the new key between the
        // row's read and the queue's answer is a running build, whose index must stay
        if (state.failBuild(b.name(), b.taskKey(), why) == 0) {
          LOG.info("SEARCH_REBUILD: the build of {} moved on while the start looked (its key {} was replaced or the "
              + "build ended), no second build is started", b.name(), b.taskKey());
          return;
        }
        LOG.warn("SEARCH_REBUILD: {} is FAILED: {}", b.name(), why);
      }

      List<String> existing = indices.list();
      Set<String> keep = new LinkedHashSet<>();
      for (SearchIndexRow r : ours(state.byState(LIVE))) keep.add(r.name());
      for (SearchIndexRow r : ours(state.byState(BUILDING))) keep.add(r.name()); // none now: a build is never deleted
      String aliased = indices.aliasTarget(SearchSchema.alias(props.index()));
      if (aliased != null) keep.add(aliased);
      for (String name : existing) {
        if (keep.contains(name)) continue;
        indices.delete(name);
        state.deleteFailures(name);
        LOG.info("SEARCH_REBUILD: deleted {}, an index that is neither live nor being built", name);
      }

      List<String> live = keep.stream().filter(existing::contains).toList();
      checkDisk(live);

      String name = freeName(existing);
      String key = batchKey(name, 0);
      // the row first: from here afterSwap and the retirement see a build and raise no replica beside it
      state.insertIndex(name, SearchSchema.VERSION, state.safePosition(), key);
      try {
        // the cluster holds at most two copies: the live indices go down to one while the new one is built
        for (String l : live) indices.setReplicas(l, 0);
        indices.create(name, props.shards(), Map.of());
      } catch (RuntimeException e) {
        fail(name, "the start failed: " + cut(e.toString()));
        throw e;
      }
      queue.enqueue(TYPE, batchPayload(name, 0, batch), TaskPriority.LIVE, key);
      LOG.info("SEARCH_REBUILD: building {} ({} shards, {} works a batch); live indices at 0 replicas: {}", name,
          props.shards(), batch, live);
    }
  }

  /**
   * Between the two steps of a schema change this version's index is live beside the older version's, both at one
   * copy: a rebuild within this version now would make a third. It waits until the retirement has removed the older
   * version (the web of this version is deployed). The first build of a version, with no live index of its own yet, is
   * step 1 itself and goes ahead. Checked before anything changes.
   */
  private void refuseThirdCopy() {
    List<SearchIndexRow> live = ours(state.byState(LIVE));
    if (live.stream().noneMatch(r -> r.schemaVersion() == SearchSchema.VERSION)) return;
    List<Integer> older = live.stream().map(SearchIndexRow::schemaVersion)
        .filter(v -> v != SearchSchema.VERSION).distinct().sorted().toList();
    if (older.isEmpty()) return;
    String versions = older.stream().map(String::valueOf).collect(Collectors.joining(", "));
    throw new NonRetryableTaskException("a rebuild now would hold a third copy of the index: retire schema version "
        + versions + " first: deploy the web of version " + SearchSchema.VERSION
        + " (the indexer retires the old index 10 minutes after its last web is gone)");
  }

  /** Refuses the build when its copy of the largest live index would push a data node past the low watermark. */
  private void checkDisk(List<String> live) {
    if (live.isEmpty()) return;
    long needed = 0;
    for (String name : live) needed = Math.max(needed, indices.stats(name).primaryBytes());
    String problem = DiskCheck.problem(needed, indices.nodeDisks(), indices.lowWatermark());
    if (problem == null) return;
    String message = "not enough disk for a new search index: " + problem;
    String day = LocalDate.ofInstant(clock.instant(), ZoneOffset.UTC).toString();
    try {
      notices.insert(DISK_LOW, "search-disk-low:" + day, "Search rebuild refused: the disk is too full",
          "SEARCH_REBUILD did not start, nothing was changed: " + message + ". Free disk space on the cluster (or "
              + "ask for it), then queue SEARCH_REBUILD again from the admin search page.");
    } catch (RuntimeException e) {
      LOG.warn("Cannot write the admin notice {}: {}", DISK_LOW, e.toString());
    }
    LOG.warn("SEARCH_REBUILD refused: {}", message);
    throw new NonRetryableTaskException(message);
  }

  /** The new index's name, one second later while the name is taken (two builds in one second). */
  private String freeName(List<String> existing) {
    Instant at = clock.instant();
    String name = SearchSchema.newIndexName(props.index(), at);
    while (existing.contains(name) || state.byName(name) != null) {
      at = at.plusSeconds(1);
      name = SearchSchema.newIndexName(props.index(), at);
    }
    return name;
  }

  // ---------------------------------------------------------------------------------------------------- a batch

  private void batch(String index, long afterId, int batch) {
    SearchIndexRow row = state.byName(index);
    if (!building(row, index, "batch after " + afterId)) return;
    if (row.builtUntilId() > afterId) {
      // a redelivery: this batch ran and queued its continuation before it recorded its progress
      LOG.info("SEARCH_REBUILD: the batch of {} after id {} ran before (built until {}), nothing to do", index, afterId,
          row.builtUntilId());
      return;
    }
    if (!indices.list().contains(index)) {
      // never write to a missing index: Elasticsearch would create one of that name without the mapping
      failGone(index);
      return;
    }

    List<Long> ids = docs.listedIdsAfter(afterId, batch);
    long indexed = 0;
    if (!ids.isEmpty()) {
      Map<Long, WorkDoc> loaded = loader.load(ids);
      WorkDocWriter.WriteResult result = writer.write(client, index, ids, loaded, false);
      for (Map.Entry<Long, String> r : result.rejected().entrySet()) {
        state.recordFailure(r.getKey(), index, cut(r.getValue()));
      }
      List<Long> clean = new ArrayList<>(ids);
      clean.removeAll(result.rejected().keySet());
      if (!clean.isEmpty()) state.clearFailures(index, clean);
      if (!result.rejected().isEmpty()) {
        LOG.warn("SEARCH_REBUILD of {}: {} works refused by Elasticsearch and skipped, see the search failures", index,
            result.rejected().size());
      }
      indexed = result.indexed();
    }

    long until = ids.isEmpty() ? afterId : ids.getLast();
    boolean last = ids.size() < batch;
    String next = last ? finishKey(index) : batchKey(index, until);
    // the continuation first, then the progress with its key: a key no task holds means the build died
    queue.enqueue(TYPE, last ? finishPayload(index) : batchPayload(index, until, batch), TaskPriority.LIVE, next);
    state.setProgress(index, until, row.docs() + indexed, next);
  }

  // ---------------------------------------------------------------------------------------------------- the finish

  private void finish(String index) throws InterruptedException {
    SearchIndexRow row = state.byName(index);
    if (row != null && ours(row) && LIVE.equals(row.state()) && row.schemaVersion() == SearchSchema.VERSION
        && row.swappedAt() != null) {
      // a redelivery after the swap: the steps after the lock may not have run
      afterSwap(index, null);
      return;
    }
    if (!building(row, index, "finish")) return;

    // catch up without the lock while the sync keeps the live index current; before each batch the build must still
    // be BUILDING and its index there (never write to a missing index: Elasticsearch would create one of that name
    // without the mapping)
    while (true) {
      SearchIndexRow now = state.byName(index);
      if (now == null || !BUILDING.equals(now.state())) {
        throw new NonRetryableTaskException("the build of " + index + " ended during its catch-up: the index is "
            + (now == null ? "no longer in search_index" : now.state()));
      }
      if (!indices.list().contains(index)) {
        failGone(index);
        throw new NonRetryableTaskException("the index " + index + " is gone, its build is FAILED");
      }
      if (sync.syncBatch(now, index, false) < props.syncBatch()) break; // a short batch: caught up
    }
    indices.setRefresh(index, "1s");
    indices.waitGreen(index, GREEN_WAIT);

    String alias = SearchSchema.alias(props.index());
    String old;
    List<String> retired;
    try (SearchWriteLock.Hold hold = lock.hold()) {
      if (!building(state.byName(index), index, "finish")) return;
      // the last rows of the outbox; what comes later reaches the new index through the sync, from its cursor
      for (int i = 0; i < MAX_DRAIN_BATCHES && sync.syncBatch(state.byName(index), index, false) > 0; i++) {
        // until the outbox is empty
      }
      old = indices.aliasTarget(alias);
      if (!index.equals(old)) indices.moveAlias(alias, old, index);
      retired = tx.execute(s -> swapRows(index));
    }
    LOG.info("SEARCH_REBUILD: {} is live, the alias {} moved from {}", index, alias, old);
    if (retired != null && !retired.isEmpty()) LOG.info("SEARCH_REBUILD: retired {}", retired);
    afterSwap(index, old);
  }

  /** The new index LIVE, every other LIVE index of this version RETIRED; returns their names. */
  private List<String> swapRows(String index) {
    state.markSwapped(index);
    state.setState(index, LIVE, null);
    List<String> retired = new ArrayList<>();
    for (SearchIndexRow r : ours(state.byState(LIVE))) {
      if (r.schemaVersion() == SearchSchema.VERSION && !r.name().equals(index)) {
        state.setState(r.name(), RETIRED, null);
        retired.add(r.name());
      }
    }
    return retired;
  }

  /**
   * Deletes the old index of this version (the alias's former target and every RETIRED one still there) with its
   * failure rows, then raises the new index to one replica, unless a LIVE index of another version remains (the
   * retirement raises it) or a new build of this version runs (the cluster holds two copies already).
   */
  private void afterSwap(String index, @Nullable String old) {
    // the check for a build and the raise as one step against a start (SearchBuildLock)
    try (SearchBuildLock.Hold hold = buildLock.hold()) {
      deleteOldAndRaise(index, old);
    }
  }

  private void deleteOldAndRaise(String index, @Nullable String old) {
    Set<String> gone = new LinkedHashSet<>();
    if (old != null && !old.equals(index)) gone.add(old);
    List<String> existing = indices.list();
    for (SearchIndexRow r : ours(state.byState(RETIRED))) {
      if (r.schemaVersion() == SearchSchema.VERSION && existing.contains(r.name())) gone.add(r.name());
    }
    for (String name : gone) {
      indices.delete(name);
      state.deleteFailures(name);
      LOG.info("SEARCH_REBUILD: deleted the old index {}", name);
    }
    boolean otherVersion = ours(state.byState(LIVE)).stream().anyMatch(r -> r.schemaVersion() != SearchSchema.VERSION);
    boolean building = ours(state.byState(BUILDING)).stream()
        .anyMatch(r -> r.schemaVersion() == SearchSchema.VERSION);
    if (otherVersion) {
      LOG.info("SEARCH_REBUILD: {} stays at one copy while an index of another schema version is live; it gets its "
          + "replica when that one is retired", index);
    } else if (!building) {
      indices.setReplicas(index, 1);
    }
  }

  // ---------------------------------------------------------------------------------------------------- helpers

  /** Whether the row is a BUILDING index of this version under the prefix; logs (and fails) when not. */
  private boolean building(@Nullable SearchIndexRow row, String index, String step) {
    if (row == null || !ours(row)) {
      LOG.info("SEARCH_REBUILD {} of {}: no such build, nothing to do", step, index);
      return false;
    }
    if (!BUILDING.equals(row.state())) {
      LOG.info("SEARCH_REBUILD {} of {}: the index is {}, nothing to do", step, index, row.state());
      return false;
    }
    if (row.schemaVersion() != SearchSchema.VERSION) {
      fail(index, "a build of schema version " + row.schemaVersion() + ", which this indexer (version "
          + SearchSchema.VERSION + ") does not finish");
      return false;
    }
    return true;
  }

  /** The build is FAILED; the next {@code {}} deletes its index. */
  private void fail(String index, String why) {
    state.setState(index, FAILED, why);
    LOG.warn("SEARCH_REBUILD: {} is FAILED: {}", index, why);
  }

  /** The build's index is gone: FAILED, and its failure rows go with it. */
  private void failGone(String index) {
    fail(index, "its index is gone");
    state.deleteFailures(index);
  }

  private boolean ours(SearchIndexRow row) {
    return SearchSchema.ours(props.index(), row.name());
  }

  private List<SearchIndexRow> ours(List<SearchIndexRow> rows) {
    return rows.stream().filter(this::ours).toList();
  }

  private static String cut(String s) {
    return s.length() <= MAX_ERROR ? s : s.substring(0, MAX_ERROR);
  }
}

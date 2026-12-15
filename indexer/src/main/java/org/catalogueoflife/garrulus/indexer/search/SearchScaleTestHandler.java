package org.catalogueoflife.garrulus.indexer.search;

import co.elastic.clients.elasticsearch.ElasticsearchClient;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Consumer;
import org.catalogueoflife.garrulus.finder.api.FinderJson;
import org.catalogueoflife.garrulus.indexer.task.NonRetryableTaskException;
import org.catalogueoflife.garrulus.indexer.task.ServiceOutageException;
import org.catalogueoflife.garrulus.indexer.task.TaskHandler;
import org.catalogueoflife.garrulus.search.SearchProperties;
import org.catalogueoflife.garrulus.search.SearchSchema;
import org.catalogueoflife.garrulus.search.SearchUnavailableException;
import org.catalogueoflife.garrulus.search.admin.DiskCheck;
import org.catalogueoflife.garrulus.search.admin.IndexStats;
import org.catalogueoflife.garrulus.search.admin.SearchIndices;
import org.catalogueoflife.garrulus.search.doc.WorkDoc;
import org.catalogueoflife.garrulus.search.doc.WorkDocLoader;
import org.catalogueoflife.garrulus.search.doc.WorkDocWriter;
import org.catalogueoflife.garrulus.search.query.JournalFacts;
import org.catalogueoflife.garrulus.search.query.WorkSearch;
import org.catalogueoflife.garrulus.store.notice.AdminNoticeMapper;
import org.catalogueoflife.garrulus.store.search.SearchDocMapper;
import org.catalogueoflife.garrulus.store.search.SearchIndexRow;
import org.catalogueoflife.garrulus.store.search.SearchStateMapper;
import org.catalogueoflife.garrulus.store.search.WorkFilter;
import org.catalogueoflife.garrulus.store.task.Task;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;

/**
 * {@code SEARCH_SCALE_TEST {"copies":9,"runs":20,"keep":false}} (admin only, no scheduler): proves the search at the
 * target size before the real index grows to it (spec "Tests, scale test"). It writes every listed work {@code copies
 * + 1} times, the copy {@code k} under the id {@code id + k * 1_000_000_000}, into a scratch index
 * {@code <garrulus.search.index>-scale-<yyyyMMdd-HHmmss>} (0 replicas, the shards and mapping of a new index, refresh 1 s
 * after the write), then runs the requests of {@code scripts/search-latency.sh} {@code runs} times each through a
 * {@link WorkSearch} on it and reports the p50, p95 and the slowest time per request, with the write rate and the
 * index size, in the log and as the admin notice {@code SEARCH_SCALE_TEST} (key {@code search-scale-test:<index>}).
 * The scratch index is deleted at the end unless {@code keep} is true, and in every case when the test fails.
 *
 * <p>Before anything is created, with a live index of this schema version, the disk check ({@link DiskCheck}) asks
 * room for {@code copies + 1} times its primaries; it refuses as a {@link NonRetryableTaskException} and the admin
 * notice {@code SEARCH_DISK_LOW} (key {@code search-scale-disk-low:<UTC date>}). Without a live index there is no size
 * to scale and no check. A running build of the search index refuses it as well (the two would compete for disk, and
 * the build deletes every index under the prefix that is not its own). The cluster unavailable defers the task by five
 * minutes without an attempt, as in {@link SearchRebuildHandler}. It runs only with {@code garrulus.search.sync-enabled}.
 */
@Component
public class SearchScaleTestHandler implements TaskHandler {

  public static final String TYPE = "SEARCH_SCALE_TEST";

  static final String KIND = "SEARCH_SCALE_TEST";
  /** The work id offset of each copy. */
  static final long ID_STEP = 1_000_000_000L;
  static final int DEFAULT_COPIES = 9;
  static final int MAX_COPIES = 99;
  static final int DEFAULT_RUNS = 20;
  static final int MAX_RUNS = 1000;
  static final int DEFAULT_BATCH = 1000;
  static final int MAX_BATCH = 10_000;

  private static final String SERVICE = "ELASTICSEARCH";
  private static final DateTimeFormatter STAMP = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss").withZone(ZoneOffset.UTC);
  private static final Logger LOG = LoggerFactory.getLogger(SearchScaleTestHandler.class);

  /** The SPA's work list asks for these facets (SearchPage.tsx). */
  private static final List<String> SPA_FACETS = List.of("code", "taxgroup", "level", "hasActs", "hasNames", "language",
      "mentionedIn");
  private static final long JOURNAL = 440;

  /** One timed request: its name is the one {@code scripts/search-latency.sh} prints, line by line. */
  record Case(String name, Consumer<WorkSearch> run) {}

  /**
   * The requests of {@code scripts/search-latency.sh}, with its names. The feed uses the public feeds' window of 90 days
   * and 50 entries; the journal page's three searches are timed together as the one request they are.
   */
  static final List<Case> CASES = List.of(
      new Case("default list", s -> s.page(WorkFilter.builder().hasNames(true).build(), 20, 0, SPA_FACETS)),
      new Case("chip Insects", s -> s.page(WorkFilter.builder().hasNames(true).taxgroup("Insects").build(), 20, 0,
          SPA_FACETS)),
      new Case("chip hasActs", s -> s.page(WorkFilter.builder().hasNames(true).hasActs(true).build(), 20, 0,
          SPA_FACETS)),
      new Case("facet mentionedIn", s -> s.page(WorkFilter.builder().hasNames(true).build(), 20, 0,
          List.of("mentionedIn"))),
      new Case("taxgroup Plants in title", s -> s.page(WorkFilter.builder().taxgroup("Plants")
          .mentionedIn(List.of("TITLE")).build(), 20, 0, List.of())),
      new Case("taxon V2 works", s -> s.page(WorkFilter.builder().taxon("V2").mainSubjectOnly(true).build(), 20, 0,
          List.of())),
      new Case("journal 440", s -> {
        WorkFilter f = WorkFilter.builder().source(JOURNAL).build();
        s.yearCounts(f);
        s.page(f, 10, 0, List.of());
        s.sourceLanguages(JOURNAL);
      }),
      new Case("feed Insects", s -> s.feed(WorkFilter.builder().taxgroup("Insects").mainSubjectOnly(true).build(), 90,
          50)),
      new Case("journal 440 by year", s -> s.page(WorkFilter.builder().source(JOURNAL).build(), 20, 0,
          List.of("year"))));

  /** The names of {@link #CASES}, in order. */
  public static final List<String> FILTER_NAMES = CASES.stream().map(Case::name).toList();

  private final SearchStateMapper state;
  private final SearchDocMapper docs;
  private final WorkDocLoader loader;
  private final WorkDocWriter writer;
  private final ElasticsearchClient client;
  private final SearchIndices indices;
  private final SearchProperties props;
  private final AdminNoticeMapper notices;
  private final Clock clock;

  public SearchScaleTestHandler(SearchStateMapper state, SearchDocMapper docs, WorkDocLoader loader,
      WorkDocWriter writer, @Qualifier("bulkClient") ElasticsearchClient client, SearchIndices indices,
      SearchProperties props, AdminNoticeMapper notices, Clock clock) {
    this.state = state;
    this.docs = docs;
    this.loader = loader;
    this.writer = writer;
    this.client = client;
    this.indices = indices;
    this.props = props;
    this.notices = notices;
    this.clock = clock;
  }

  @Override
  public String type() {
    return TYPE;
  }

  /** Without the sync the indexer touches Elasticsearch in no way: the task waits. */
  @Override
  public boolean enabled() {
    return props.syncEnabled();
  }

  @Override
  public void handle(Task task) throws Exception {
    JsonNode p = FinderJson.mapper().readTree(task.payload());
    int copies = figure(p, "copies", DEFAULT_COPIES, 0, MAX_COPIES);
    int runs = figure(p, "runs", DEFAULT_RUNS, 1, MAX_RUNS);
    int batch = figure(p, "batch", DEFAULT_BATCH, 1, MAX_BATCH);
    boolean keep = p.path("keep").asBoolean(false);
    try {
      run(copies, runs, batch, keep);
    } catch (RuntimeException e) {
      if (unavailable(e)) {
        throw new ServiceOutageException(SERVICE, clock.instant().plus(SearchRebuildHandler.OUTAGE_RETRY), e);
      }
      throw e;
    }
  }

  private static int figure(JsonNode p, String field, int fallback, int min, int max) {
    int v = p.path(field).asInt(fallback);
    if (v < min || v > max) {
      throw new NonRetryableTaskException("SEARCH_SCALE_TEST: " + field + " must be " + min + ".." + max + ", not " + v);
    }
    return v;
  }

  private static boolean unavailable(Throwable e) {
    for (Throwable t = e; t != null; t = t.getCause()) {
      if (t instanceof SearchUnavailableException) return true;
      if (t.getCause() == t) break;
    }
    return false;
  }

  private void run(int copies, int runs, int batch, boolean keep) {
    for (SearchIndexRow b : state.byState("BUILDING")) {
      if (SearchSchema.ours(props.index(), b.name())) {
        throw new NonRetryableTaskException("SEARCH_SCALE_TEST: the search index " + b.name()
            + " is being built; run the scale test when the build is done");
      }
    }
    long highest = docs.maxListedId();
    if (highest >= ID_STEP) {
      throw new NonRetryableTaskException("SEARCH_SCALE_TEST: work ids reach " + highest + ", the copies' id offset "
          + ID_STEP + " would clash with them");
    }
    checkDisk(copies);

    String index = freeName();
    indices.create(index, props.shards(), Map.of());
    LOG.info("SEARCH_SCALE_TEST: writing {} copies of every listed work to {} ({} shards, 0 replicas)", copies + 1,
        index, props.shards());
    boolean failed = true;
    try {
      String report = measure(index, copies, runs, batch);
      failed = false;
      publish(index, report);
    } finally {
      if (keep && !failed) {
        LOG.info("SEARCH_SCALE_TEST: {} is kept; delete it when done", index);
      } else {
        try {
          indices.delete(index);
        } catch (RuntimeException e) {
          LOG.warn("SEARCH_SCALE_TEST: the scratch index {} could not be deleted, delete it by hand: {}", index,
              e.toString());
        }
      }
    }
  }

  /** Refuses the test when {@code copies + 1} times the live index's primaries would push a data node past the watermark. */
  private void checkDisk(int copies) {
    String alias = SearchSchema.alias(props.index());
    String live = indices.aliasTarget(alias);
    if (live == null) {
      LOG.info("SEARCH_SCALE_TEST: no live index {}, so no size to scale: the disk is not checked", alias);
      return;
    }
    long needed = indices.stats(live).primaryBytes() * (copies + 1L);
    String problem = DiskCheck.problem(needed, indices.nodeDisks(), indices.lowWatermark());
    if (problem == null) return;
    String message = "not enough disk for a scale test of " + (copies + 1) + " copies of " + live + ": " + problem;
    String day = LocalDate.ofInstant(clock.instant(), ZoneOffset.UTC).toString();
    try {
      notices.insert(SearchRebuildHandler.DISK_LOW, "search-scale-disk-low:" + day,
          "Search scale test refused: the disk is too full", "SEARCH_SCALE_TEST did not start, nothing was changed: "
              + message + ". Use fewer copies, free disk space on the cluster, then queue it again.");
    } catch (RuntimeException e) {
      LOG.warn("Cannot write the admin notice {}: {}", SearchRebuildHandler.DISK_LOW, e.toString());
    }
    LOG.warn("SEARCH_SCALE_TEST refused: {}", message);
    throw new NonRetryableTaskException(message);
  }

  /** The scratch index's name, one second later while the name is taken (two tests in one second). */
  private String freeName() {
    List<String> existing = indices.list();
    Instant at = clock.instant();
    String name = props.index() + "-scale-" + STAMP.format(at);
    while (existing.contains(name)) {
      at = at.plusSeconds(1);
      name = props.index() + "-scale-" + STAMP.format(at);
    }
    return name;
  }

  /** Writes the copies, then times the requests; returns the report's lines. */
  private String measure(String index, int copies, int runs, int batch) {
    long works = 0;
    long indexed = 0;
    long rejected = 0;
    long writeNanos = 0;
    long loadNanos = 0;
    long started = System.nanoTime();
    long after = 0;
    while (true) {
      List<Long> ids = docs.listedIdsAfter(after, batch);
      if (ids.isEmpty()) break;
      after = ids.getLast();
      long t0 = System.nanoTime();
      Map<Long, WorkDoc> loaded = loader.load(ids);
      loadNanos += System.nanoTime() - t0;
      works += loaded.size();
      for (int k = 0; k <= copies; k++) {
        List<Long> shiftedIds = new ArrayList<>(loaded.size());
        Map<Long, WorkDoc> shifted = new LinkedHashMap<>();
        for (Map.Entry<Long, WorkDoc> e : loaded.entrySet()) {
          long id = e.getKey() + k * ID_STEP;
          shiftedIds.add(id);
          shifted.put(id, k == 0 ? e.getValue() : e.getValue().withId(id));
        }
        long t1 = System.nanoTime();
        WorkDocWriter.WriteResult result = writer.write(client, index, shiftedIds, shifted, false);
        writeNanos += System.nanoTime() - t1;
        indexed += result.indexed();
        rejected += result.rejected().size();
      }
    }
    long writeAll = System.nanoTime() - started;
    if (rejected > 0) LOG.warn("SEARCH_SCALE_TEST: {} documents were refused by Elasticsearch", rejected);

    indices.setRefresh(index, "1s");
    indices.refresh(index);
    IndexStats size = indices.stats(index);
    double writeSeconds = Math.max(writeNanos, 1) / 1e9;
    long perSecond = Math.round(indexed / writeSeconds);

    List<String> lines = new ArrayList<>();
    lines.add("Search scale test of " + index);
    lines.add((copies + 1) + " x " + works + " works = " + indexed + " documents written, " + rejected + " refused");
    lines.add(String.format(Locale.ROOT, "written at %d works/s (writing %.1f s, loading from Postgres %.1f s, "
        + "%.1f s in all)", perSecond, writeSeconds, loadNanos / 1e9, writeAll / 1e9));
    lines.add(String.format(Locale.ROOT, "index size: primaries %d bytes (%.2f GB), %d Lucene documents, %d shards, "
        + "0 replicas", size.primaryBytes(), size.primaryBytes() / (1024.0 * 1024 * 1024), size.docs(), props.shards()));
    lines.add(runs + " runs of each request, the first one cold; the request names are those of "
        + "scripts/search-latency.sh");
    LOG.info("SEARCH_SCALE_TEST: {}", lines.get(1));
    LOG.info("SEARCH_SCALE_TEST: {}", lines.get(2));
    LOG.info("SEARCH_SCALE_TEST: {}", lines.get(3));

    WorkSearch search = new WorkSearch(client, new JournalFacts(docs, clock), index);
    for (Case c : CASES) {
      double[] ms = new double[runs];
      for (int i = 0; i < runs; i++) {
        long t = System.nanoTime();
        c.run().accept(search);
        ms[i] = (System.nanoTime() - t) / 1e6;
      }
      Arrays.sort(ms);
      String line = String.format(Locale.ROOT, "%s: p50 %.1f ms, p95 %.1f ms, max %.1f ms", c.name(),
          percentile(ms, 50), percentile(ms, 95), ms[ms.length - 1]);
      lines.add(line);
      LOG.info("SEARCH_SCALE_TEST: {}", line);
    }
    return String.join("\n", lines);
  }

  /** Nearest rank of a sorted sample. */
  static double percentile(double[] sorted, int percent) {
    int rank = (int) Math.ceil(percent / 100.0 * sorted.length);
    return sorted[Math.min(sorted.length, Math.max(1, rank)) - 1];
  }

  private void publish(String index, String report) {
    try {
      notices.insert(KIND, "search-scale-test:" + index, "Search scale test: " + index, report);
    } catch (RuntimeException e) {
      LOG.warn("Cannot write the admin notice {}: {}", KIND, e.toString());
    }
  }
}

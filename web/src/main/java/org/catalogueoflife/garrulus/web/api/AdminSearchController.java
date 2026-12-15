package org.catalogueoflife.garrulus.web.api;

import co.elastic.clients.elasticsearch._types.ElasticsearchException;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.catalogueoflife.garrulus.search.SearchProperties;
import org.catalogueoflife.garrulus.search.SearchSchema;
import org.catalogueoflife.garrulus.search.SearchUnavailableException;
import org.catalogueoflife.garrulus.search.admin.IndexStats;
import org.catalogueoflife.garrulus.search.admin.NodeDisk;
import org.catalogueoflife.garrulus.search.admin.SearchIndices;
import org.catalogueoflife.garrulus.store.search.OutboxPos;
import org.catalogueoflife.garrulus.store.search.SearchDocMapper;
import org.catalogueoflife.garrulus.store.search.SearchIndexRow;
import org.catalogueoflife.garrulus.store.search.SearchStateMapper;
import org.catalogueoflife.garrulus.store.task.TaskPriority;
import org.catalogueoflife.garrulus.store.task.TaskQueue;
import org.catalogueoflife.garrulus.web.auth.AdminOrcids;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Conditional;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * The state of the Elasticsearch work index for the admin Index tab, and the button that starts a rebuild. The parts
 * from Postgres (bookkeeping rows, outbox lag, refused documents, build progress) always answer; those from
 * Elasticsearch (size, works, node disks) are null with {@code esError} set when it cannot be read. Admin token or
 * admin session ({@link AdminAccess}); not mapped without either way configured ({@link AdminAccessConfigured}).
 */
@RestController
@Conditional(AdminAccessConfigured.class)
public class AdminSearchController {

  private static final Logger LOG = LoggerFactory.getLogger(AdminSearchController.class);

  static final int FAILURES = 50;

  private final SearchStateMapper state;
  private final SearchDocMapper docs;
  private final SearchIndices indices;
  private final TaskQueue queue;
  private final SearchProperties props;
  private final AdminAccess access;

  public AdminSearchController(SearchStateMapper state, SearchDocMapper docs, SearchIndices indices, TaskQueue queue,
      SearchProperties props, AdminAccess access) {
    this.state = state;
    this.docs = docs;
    this.indices = indices;
    this.queue = queue;
    this.props = props;
    this.access = access;
  }

  /** An outbox position as the page shows it. */
  public record Cursor(long xid, long seq) {}

  /** The live index: Postgres fields always, {@code docs} (works) and the sizes only when Elasticsearch answered. */
  public record Live(String name, @Nullable Long docs, @Nullable Long primaryBytes, @Nullable Long totalBytes,
      Instant created, Cursor cursor, @Nullable Instant swappedAt, @Nullable Instant syncedAt,
      @Nullable String lastError) {}

  /** The index being built: {@code builtUntilId} of {@code maxListedId} is its progress through the work ids. */
  public record Building(String name, long builtUntilId, long maxListedId, long docs, Instant created) {}

  /** Rows after the live index's cursor, and the age of the oldest one in seconds (0 without rows). */
  public record Outbox(long rows, long oldestSeconds) {}

  public record Failure(long workId, String index, String error, Instant at) {}

  public record Node(String node, long totalBytes, long usedBytes, long availBytes) {}

  public record Status(String alias, int version, @Nullable Live live, @Nullable Building building, Outbox outbox,
      List<Failure> failures, @Nullable List<Node> nodes, @Nullable String esError) {}

  @GetMapping("/api/admin/search")
  public Status status(@RequestHeader(name = AdminOrcids.TOKEN_HEADER, required = false) @Nullable String given) {
    access.check(given);
    SearchIndexRow liveRow = state.live(SearchSchema.VERSION);
    SearchIndexRow buildingRow = state.building();

    String esError = null;
    Long works = null;
    IndexStats stats = null;
    if (liveRow != null) {
      try {
        stats = indices.stats(liveRow.name());
        works = indices.count(liveRow.name());
      } catch (RuntimeException e) {
        esError = reason(e);
      }
    }
    List<Node> nodes = null;
    try {
      List<NodeDisk> disks = indices.nodeDisks();
      nodes = disks.stream().map(d -> new Node(d.node(), d.totalBytes(), d.usedBytes(), d.availBytes())).toList();
    } catch (RuntimeException e) {
      if (esError == null) esError = reason(e);
    }

    Live live = liveRow == null ? null : new Live(liveRow.name(), works, stats == null ? null : stats.primaryBytes(),
        stats == null ? null : stats.totalBytes(), liveRow.created(),
        new Cursor(liveRow.cursor().xid(), liveRow.cursor().seq()), liveRow.swappedAt(), liveRow.syncedAt(),
        liveRow.lastError());
    Building building = buildingRow == null ? null : new Building(buildingRow.name(), buildingRow.builtUntilId(),
        docs.maxListedId(), buildingRow.docs(), buildingRow.created());

    OutboxPos after = liveRow == null ? new OutboxPos(0, 0) : liveRow.cursor();
    long rows = state.outboxCountAfter(after);
    Instant oldest = rows == 0 ? null : state.oldestAfter(after);
    Outbox outbox = new Outbox(rows,
        oldest == null ? 0 : Math.max(0, Duration.between(oldest, Instant.now()).toSeconds()));
    List<Failure> failures = state.failures(FAILURES).stream()
        .map(f -> new Failure(f.workId(), f.indexName(), f.error(), f.at())).toList();

    return new Status(SearchSchema.alias(props.index()), SearchSchema.VERSION, live, building, outbox, failures,
        nodes, esError);
  }

  /** A short reason for the page: no stack trace, no host name. */
  private static String reason(RuntimeException e) {
    LOG.warn("Reading the search index for the admin page failed: {}", e.toString());
    if (e instanceof SearchUnavailableException) return "Elasticsearch cannot be reached or did not answer";
    if (e instanceof ElasticsearchException ee) return "Elasticsearch refused the request (HTTP " + ee.status() + ")";
    return "Elasticsearch could not be read";
  }

  /** 202 {@code {"id"}} of the {@code SEARCH_REBUILD} task; an identical queued or running one answers its own id. */
  @PostMapping("/api/admin/search/rebuild")
  @ResponseStatus(HttpStatus.ACCEPTED)
  public Map<String, Long> rebuild(
      @RequestHeader(name = AdminOrcids.TOKEN_HEADER, required = false) @Nullable String given) {
    access.check(given);
    return Map.of("id", queue.enqueue("SEARCH_REBUILD", "{}", TaskPriority.LIVE, "search-rebuild:manual"));
  }
}

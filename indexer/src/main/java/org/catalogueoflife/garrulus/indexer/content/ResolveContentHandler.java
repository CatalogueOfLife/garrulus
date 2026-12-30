package org.catalogueoflife.garrulus.indexer.content;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicLong;
import org.catalogueoflife.garrulus.finder.api.FinderJson;
import org.catalogueoflife.garrulus.indexer.finder.DocumentLoader;
import org.catalogueoflife.garrulus.indexer.finder.FindNamesHandler;
import org.catalogueoflife.garrulus.indexer.finder.Spool;
import org.catalogueoflife.garrulus.store.index.IndexMapper;
import org.catalogueoflife.garrulus.indexer.content.pdf.PdfRoute;
import org.catalogueoflife.garrulus.indexer.content.route.AbstractRoute;
import org.catalogueoflife.garrulus.indexer.content.topup.AbstractTopUps;
import org.catalogueoflife.garrulus.indexer.cost.BudgetExhaustedException;
import org.catalogueoflife.garrulus.indexer.harvest.HarvestOutage;
import org.catalogueoflife.garrulus.indexer.http.HttpStats;
import org.catalogueoflife.garrulus.indexer.task.ServiceOutageException;
import org.catalogueoflife.garrulus.indexer.task.TaskHandler;
import org.catalogueoflife.garrulus.store.content.Content;
import org.catalogueoflife.garrulus.store.blob.BlobStore;
import org.catalogueoflife.garrulus.store.content.ContentMapper;
import org.catalogueoflife.garrulus.store.source.Source;
import org.catalogueoflife.garrulus.store.source.SourceMapper;
import org.catalogueoflife.garrulus.store.task.Task;
import org.catalogueoflife.garrulus.store.task.TaskPriority;
import org.catalogueoflife.garrulus.store.task.TaskQueue;
import org.catalogueoflife.garrulus.store.work.Work;
import org.catalogueoflife.garrulus.store.work.WorkMapper;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;

/**
 * {@code RESOLVE_CONTENT}, payload {@code {"workId":n}} (plus {@code "recheck":k} on a re-check). Tries the full-text
 * routes in order, the first fulltext result wins; the abstract is always stored when there is a title or abstract.
 * Raw and Document blobs are written only for open licences; a closed full text document goes to the transient
 * {@link Spool} instead. When the document the finder should read differs from the one it last saw (the one of the
 * work's pending index, if it has one), FIND_NAMES is enqueued at this task's priority and run_after. A DISCOVERED work
 * ends in CONTENT_RESOLVED with its text level; a later state, INDEXED above all, is kept and only the text level
 * changes, so a listed work stays listed while its full text is named.
 * A work that is only an abstract, from a FOLLOWED source, not of origin BACKFILL and published within the last 90
 * days (or undated), is looked at again 7, 30 and 90 days after it was first seen (dedup key
 * {@code content:<workId>:recheck:<k>}). The rules are checked again after each re-check, so a work that no longer
 * qualifies is resolved once more and then left alone.
 * A work of any origin that is left without full text while something could not be asked is stored as it is and
 * resolved again at the same priority ({@code "retry":k}, dedup key {@code content:<workId>:retry:<k>}): after a route
 * or a top-up service was down 6 hours, then a day, then 3 days later (three times at most); when the host of its PDF was
 * busy ({@link PdfRoute#HOST_BUSY}) at the time the host may have a turn, from the fourth time on no sooner than 6
 * hours, a day and 3 days later (six times at most, counted in {@code "busy"}). Not when only the hosts of its PDFs were down:
 * {@code PDF_PENDING} asks those again daily. A spent daily cap is no outage and repeats nothing.
 *
 * <p>The PDFs of a work of origin BACKFILL are not waited for: the work is stored with what the other routes and the
 * abstract give, {@code PDF_FETCH} and {@code PDF_READ} (package {@code pdf}) fetch and read its PDF later and add the
 * full text through {@link #takeUp}. A run that re-fetches a full text that is gone ({@code "reprocess":true}) does wait.
 *
 * <p>Nor does a work of the history wait for a slow abstract service (CiNii): {@code TOP_UP_ABSTRACT} asks it afterwards.
 *
 * <p>With {@code "freeOnly":true} the paid routes ({@link ContentRoute#paid()}) are skipped; the institutional route
 * costs nothing per call and is not skipped (it guards against repeated fetches itself, see
 * {@link ContentRoute#applies(Work, Source, boolean)}). A route of last resort ({@link ContentRoute#lastResort()},
 * the institutional route) is skipped when an earlier route was down or waited for its budget in this run, or the work
 * has a PDF that is still to be fetched ({@link ContentRoute#later}); when it is
 * down, busy or at its daily cap itself and no full text was found, the task is deferred to when it may ask again
 * (without using an attempt, nothing written). {@code "reprocess":true}
 * comes from a forced FIND_NAMES whose full text is gone: a full text found is stored as usual and a forced FIND_NAMES
 * ({@code "refetched":true}) follows even when the document is unchanged; when none is found, nothing is written and
 * nothing follows, so the work keeps its content, text level and names (counted in an INFO line). If a route is down
 * (it threw a retryable problem, {@link HarvestOutage#retryable}) and none had the text, the task is deferred by 30
 * minutes as an outage instead, without using an attempt and without writing anything. A route that failed for good
 * (a 4xx, an unreadable answer) counts as having no text: deferring would repeat the same failure for ever.
 *
 * <p>After the routes the abstract top-up ({@link AbstractTopUps}) fills a missing abstract, and the work is read again
 * so the ABSTRACT row and the finder see it. {@code "tei":true} comes from an OpenAlex record that newly has TEI: when
 * the TEI route found nothing because the OpenAlex budget is spent, the task is deferred to the budget's reset.
 */
@Component
public class ResolveContentHandler implements TaskHandler {

  public static final String TYPE = "RESOLVE_CONTENT";
  static final int[] RECHECK_DAYS = {7, 30, 90};
  static final int RECHECK_MAX_AGE_DAYS = 90;
  /** When a run is repeated because a route or a top-up service was down: after the first, second and third time. */
  static final Duration[] RETRY_DELAYS = {Duration.ofHours(6), Duration.ofDays(1), Duration.ofDays(3)};
  /**
   * The least time before a run is repeated because the host of its PDF was busy, by how often it was: three times at the
   * host's turn, then further apart, when its queue is shorter. Counted apart from the outages: a work that finds the
   * host busy again and again has not been answered yet.
   */
  static final Duration[] BUSY_DELAYS = {Duration.ZERO, Duration.ZERO, Duration.ZERO, Duration.ofHours(6),
      Duration.ofDays(1), Duration.ofDays(3)};
  /** A new article is not kept waiting longer than this behind the backfill's queue for a busy host. */
  static final Duration LIVE_BUSY_DELAY = Duration.ofHours(1);
  /** How long a re-fetch for reprocessing waits after a full text route failed. */
  static final Duration OUTAGE_DELAY = Duration.ofMinutes(30);
  private static final Logger LOG = LoggerFactory.getLogger(ResolveContentHandler.class);
  /** Works since start that kept their names because their full text was no longer free to get. */
  private final AtomicLong kept = new AtomicLong();

  private final List<ContentRoute> routes;
  private final WorkMapper works;
  private final SourceMapper sources;
  private final ContentMapper contents;
  private final BlobStore blobs;
  private final LicencePolicy policy;
  private final Spool spool;
  private final IndexMapper index;
  private final TaskQueue queue;
  private final TransactionTemplate tx;
  private final Clock clock;
  private final @Nullable AbstractTopUps topUps;
  private @Nullable HttpStats stats;

  /** The full-text routes in the order given, no abstract top-up. */
  public ResolveContentHandler(List<ContentRoute> routes, WorkMapper works, SourceMapper sources,
      ContentMapper contents, BlobStore blobs, LicencePolicy policy, Spool spool, IndexMapper index, TaskQueue queue,
      TransactionTemplate tx, Clock clock) {
    this(routes, works, sources, contents, blobs, policy, spool, index, queue, tx, clock, null);
  }

  /** The full-text routes in the order given and the abstract top-up chain run after them (null: none). */
  public ResolveContentHandler(List<ContentRoute> routes, WorkMapper works, SourceMapper sources,
      ContentMapper contents, BlobStore blobs, LicencePolicy policy, Spool spool, IndexMapper index, TaskQueue queue,
      TransactionTemplate tx, Clock clock, @Nullable AbstractTopUps topUps) {
    this.topUps = topUps;
    this.routes = List.copyOf(routes);
    this.works = works;
    this.sources = sources;
    this.contents = contents;
    this.blobs = blobs;
    this.policy = policy;
    this.spool = spool;
    this.index = index;
    this.queue = queue;
    this.tx = tx;
    this.clock = clock;
  }

  /** Spring: the routes are the beans ordered by {@code @Order}, possibly none. */
  @Autowired
  public ResolveContentHandler(ObjectProvider<ContentRoute> routes, WorkMapper works, SourceMapper sources,
      ContentMapper contents, BlobStore blobs, LicencePolicy policy, Spool spool, IndexMapper index, TaskQueue queue,
      TransactionTemplate tx, Clock clock, AbstractTopUps topUps) {
    this(routes.orderedStream().toList(), works, sources, contents, blobs, policy, spool, index, queue, tx, clock,
        topUps);
  }

  /** Spring: where each route's time is counted (none in tests). */
  @Autowired(required = false)
  public void setStats(@Nullable HttpStats stats) {
    this.stats = stats;
  }

  @Override
  public String type() {
    return TYPE;
  }

  @Override
  public void handle(Task task) throws Exception {
    JsonNode payload = FinderJson.mapper().readTree(task.payload());
    long workId = payload.path("workId").asLong();
    boolean freeOnly = payload.path("freeOnly").asBoolean(false);
    boolean reprocess = payload.path("reprocess").asBoolean(false);
    boolean tei = payload.path("tei").asBoolean(false);
    Work work = works.get(workId);
    if (work == null) {
      LOG.warn("RESOLVE_CONTENT for unknown work {}", workId);
      return;
    }
    if (tei && "FULLTEXT".equals(work.textLevel())) return; // the full text came another way meanwhile
    Source source = work.sourceId() == null ? null : sources.get(work.sourceId());

    FullText found = fullText(work, source, freeOnly, reprocess);
    FetchedContent full = found.content();
    if (full == null && found.lastResortRetry() != null) {
      // the institutional route is down, busy or at its daily cap: ask again then rather than store less
      throw new ServiceOutageException("institutional route", found.lastResortRetry());
    }
    if (reprocess && full == null && found.routeDown()) {
      // a route that is down may have the text: try again later rather than keep the old names
      throw new ServiceOutageException("full text routes", clock.instant().plus(OUTAGE_DELAY));
    }
    if (reprocess && full == null) {
      LOG.info("Work {} keeps its names: its full text is no longer free to get ({} works kept since start)", workId,
          kept.incrementAndGet());
      return;
    }
    if (tei && full == null && found.budgetRetry() != null) {
      // the TEI download this run was queued for waits for the OpenAlex budget; nothing else changed since
      throw new ServiceOutageException("OpenAlex budget", found.budgetRetry());
    }
    boolean topUpUnasked = false;
    boolean topUpDown = false;
    boolean topUpLater = false;
    if (topUps != null) {
      AbstractTopUps.Result top = topUps.run(work, source, reprocess);
      topUpUnasked = top.unasked();
      topUpDown = top.outage();
      topUpLater = top.later();
      if (top.changed()) {
        work = works.get(workId); // the abstract the top-up stored is what the ABSTRACT row and the finder read
      }
    }
    String finalLevel = store(task, work, full, reprocess);
    if (topUpLater) {
      queue.enqueue(TopUpAbstractHandler.TYPE, "{\"workId\":" + workId + "}", task.priority(),
          TopUpAbstractHandler.KEY + workId, task.runAfter());
    }

    // a work with no text at all is looked at again too when a top-up service was down or at its daily cap (it may
    // have the abstract)
    if ("ABSTRACT_ONLY".equals(finalLevel) || "TITLE_ONLY".equals(finalLevel)
        || "NO_TEXT".equals(finalLevel) && topUpUnasked) {
      scheduleRecheck(task, work, source);
    }
    if (!"FULLTEXT".equals(finalLevel)) scheduleRetry(task, payload, workId, found, topUpDown);
  }

  /**
   * Stores a full text that another task found ({@code PDF_READ}) as {@code RESOLVE_CONTENT} stores one: its content
   * row and the abstract's, the text level, and FIND_NAMES at that task's priority and run_after when the finder should
   * read another document than the last. Repeated, it changes nothing.
   */
  public void takeUp(Task task, Work work, FetchedContent full) {
    store(task, work, full, false);
  }

  /**
   * As {@link #takeUp}, for an abstract that another task stored in the work ({@code TOP_UP_ABSTRACT}); {@code work}
   * was read after that. A work with a full text keeps its level and names.
   */
  public void takeUpAbstract(Task task, Work work) {
    store(task, work, null, false);
  }

  /** Stores the full text (or none) and the abstract, enqueues FIND_NAMES when needed; the work's text level. */
  private String store(Task task, Work work, @Nullable FetchedContent full, boolean reprocess) {
    long workId = work.id();
    List<FetchedContent> results = new ArrayList<>();
    if (full != null) results.add(full);
    if (AbstractRoute.present(work)) results.add(AbstractRoute.fetch(work));

    String level = full != null ? "FULLTEXT" : AbstractRoute.hasAbstract(work) ? "ABSTRACT_ONLY"
        : AbstractRoute.present(work) ? "TITLE_ONLY" : "NO_TEXT";
    // never downgrade: an earlier full text (a non-ABSTRACT row, or the stored level) outlives a flaky route
    if (!"FULLTEXT".equals(level) && ("FULLTEXT".equals(work.textLevel())
        || contents.listByWork(workId).stream().anyMatch(c -> !AbstractRoute.ROUTE.equals(c.route())))) {
      level = "FULLTEXT";
    }
    String finalLevel = level;

    // Blobs are content-addressed and written only for open licences; they may precede the transaction.
    List<Content> rows = new ArrayList<>();
    Map<String, byte[]> closed = new HashMap<>(); // closed full text documents by sha, for the spool
    for (FetchedContent f : results) {
      boolean retained = policy.isOpen(f.license());
      byte[] doc = FinderJson.mapper().writeValueAsBytes(f.document());
      String rawSha;
      String docSha;
      if (retained) {
        rawSha = blobs.put(f.raw());
        docSha = blobs.put(doc);
      } else {
        rawSha = BlobStore.sha256(f.raw());
        docSha = BlobStore.sha256(doc);
        if (f.fulltext()) closed.put(docSha, doc);
      }
      rows.add(new Content(null, workId, f.route(), f.kind(), f.license(), retained, rawSha, docSha, f.sourceUrl(),
          null));
    }
    tx.executeWithoutResult(status -> {
      rows.forEach(contents::upsert);
      works.resolveContent(workId, finalLevel);
    });

    List<Content> stored = contents.listByWork(workId);
    String chosen = DocumentLoader.chosenSha(work, finalLevel, stored);
    String pendingSha = index.pendingDocSha(workId);
    if (reprocess || !chosen.equals(pendingSha != null ? pendingSha : index.namesDocSha(workId))) {
      // closed full text waits in the transient spool until FIND_NAMES has run; only when that task follows
      if (closed.containsKey(chosen)) spool.put(workId, chosen, closed.get(chosen));
      // the follow-up takes this task's place in the queue (priority and run_after): depth first
      if (reprocess) {
        queue.enqueue(FindNamesHandler.TYPE, "{\"workId\":" + workId + ",\"force\":true,\"refetched\":true}",
            task.priority(), "find:" + workId + ":force:refetched:" + chosen.substring(0, 12), task.runAfter());
      } else {
        queue.enqueue(FindNamesHandler.TYPE, "{\"workId\":" + workId + "}", task.priority(),
            "names:" + workId + ":" + chosen.substring(0, 12), task.runAfter());
      }
    }
    return finalLevel;
  }

  /**
   * The same run once more when something could not be asked, unless it was repeated often enough for that reason:
   * {@code "retry"} counts all repeats, {@code "busy"} those of them for a busy PDF host alone (left out when 0).
   */
  private void scheduleRetry(Task task, JsonNode payload, long workId, FullText found, boolean topUpDown) {
    int repeats = payload.path("retry").asInt(0);
    int busy = payload.path("busy").asInt(0);
    int outages = repeats - busy;
    Instant now = clock.instant();
    Instant at = null;
    if (found.busyRetry() != null && busy < BUSY_DELAYS.length) {
      Instant latest = now.plus(LIVE_BUSY_DELAY);
      Instant turn = task.priority() == TaskPriority.LIVE && found.busyRetry().isAfter(latest) ? latest
          : found.busyRetry();
      at = later(turn, now.plus(BUSY_DELAYS[busy]));
    }
    if ((found.outageRetry() != null || topUpDown) && outages < RETRY_DELAYS.length) {
      at = later(at, later(found.outageRetry(), now.plus(RETRY_DELAYS[outages])));
    } else if (at != null) {
      busy++;
    }
    if (at == null) return;
    int k = repeats + 1;
    queue.enqueue(TYPE, "{\"workId\":" + workId + (payload.path("freeOnly").asBoolean(false) ? ",\"freeOnly\":true" : "")
        + ",\"retry\":" + k + (busy > 0 ? ",\"busy\":" + busy : "") + "}", task.priority(),
        "content:" + workId + ":retry:" + k, at);
  }

  private static Instant later(@Nullable Instant a, Instant b) {
    return a == null || a.isBefore(b) ? b : a;
  }

  /**
   * The first full text of the routes, or null; {@code routeDown} when a route threw a retryable problem on the way,
   * {@code busyRetry} when that was a busy PDF host (when it may have a turn), {@code outageRetry} when it was an outage
   * that only a repeat of the run makes up for (the earliest time for it), {@code lastResortRetry} when a route of last resort was down, busy or capped (when to ask again).
   */
  private record FullText(@Nullable FetchedContent content, boolean routeDown, @Nullable Instant busyRetry,
      @Nullable Instant outageRetry, @Nullable Instant budgetRetry, @Nullable Instant lastResortRetry) {}

  /**
   * Ends the run when its thread was interrupted (the time limit of {@code TaskDispatcher}): a request that was cut off
   * is no answer, so the next route is not asked and nothing is stored.
   */
  private static void endIfInterrupted(Work work) {
    if (Thread.currentThread().isInterrupted()) {
      throw new IllegalStateException("Interrupted while looking for the text of work " + work.id());
    }
  }

  private FullText fullText(Work work, Source source, boolean freeOnly, boolean reprocess) {
    boolean down = false;
    Instant busyRetry = null;
    Instant outageRetry = null;
    Instant budgetRetry = null;
    Instant lastResortRetry = null;
    for (ContentRoute r : routes) {
      endIfInterrupted(work); // whatever the route before made of it
      try {
        if (freeOnly && r.paid()) continue;
        // a route of last resort only when every earlier route answered: one that is down may have the open text
        if (r.lastResort() && (down || budgetRetry != null)) continue;
        if (!r.applies(work, source, reprocess)) continue;
        if (r.lastResort() && !reprocess && routes.stream().anyMatch(x -> x.later(work))) continue; // nor before a PDF
        long t0 = System.nanoTime();
        Optional<FetchedContent> got = Optional.empty();
        try {
          got = r.fetch(work, source, reprocess);
        } finally {
          if (stats != null) {
            stats.step("route " + r.route(), got.isPresent() && got.get().fulltext(), System.nanoTime() - t0);
          }
        }
        if (got.isPresent() && got.get().fulltext()) return new FullText(got.get(), down, null, null, null, null);
      } catch (BudgetExhaustedException e) {
        LOG.info("Route {} skipped for work {}: budget spent until {}", r.route(), work.id(), e.retryAt());
        if (r.lastResort()) lastResortRetry = e.retryAt();
        else budgetRetry = e.retryAt();
      } catch (ServiceOutageException e) {
        if (PdfRoute.HOST_BUSY.equals(e.service())) {
          LOG.info("Route {} for work {}: the PDF host is busy until {}", r.route(), work.id(), e.retryAt());
          busyRetry = e.retryAt();
        } else {
          LOG.warn("Route {} failed for work {}: {}", r.route(), work.id(), e.toString());
          if (!r.lastResort() && !PdfRoute.HOSTS_DOWN.equals(e.service())) outageRetry = later(outageRetry, e.retryAt());
        }
        if (r.lastResort()) lastResortRetry = e.retryAt();
        else down = true;
      } catch (RuntimeException e) {
        if (HarvestOutage.retryable(e) != null) {
          down = true;
          outageRetry = later(outageRetry, clock.instant());
        }
        LOG.warn("Route {} failed for work {}: {}", r.route(), work.id(), e.toString());
      }
    }
    endIfInterrupted(work);
    return new FullText(null, down, busyRetry, outageRetry, budgetRetry, lastResortRetry);
  }

  private void scheduleRecheck(Task task, Work work, Source source) {
    if (source == null || !"FOLLOWED".equals(source.tier())) return;
    if (work.firstSeenAt() == null || "BACKFILL".equals(work.origin())) return;
    LocalDate today = LocalDate.now(clock.withZone(ZoneOffset.UTC));
    if (work.publicationDate() != null && work.publicationDate().isBefore(today.minusDays(RECHECK_MAX_AGE_DAYS))) {
      return; // an older publication will not gain a full text route any more
    }
    Instant now = clock.instant();
    for (int k = 1; k <= RECHECK_DAYS.length; k++) {
      Instant at = work.firstSeenAt().plus(Duration.ofDays(RECHECK_DAYS[k - 1]));
      if (at.isAfter(now)) {
        queue.enqueue(TYPE, "{\"workId\":" + work.id() + ",\"recheck\":" + k + "}", task.priority(),
            "content:" + work.id() + ":recheck:" + k, at);
        return;
      }
    }
  }
}

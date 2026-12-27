package org.catalogueoflife.garrulus.web.api;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.catalogueoflife.garrulus.store.backfill.BackfillMapper;
import org.catalogueoflife.garrulus.store.backfill.BackfillSummary;
import org.catalogueoflife.garrulus.store.content.InstitutionalFetchMapper;
import org.catalogueoflife.garrulus.store.content.PdfLinkMapper;
import org.catalogueoflife.garrulus.store.content.WorkPdfMapper;
import org.catalogueoflife.garrulus.store.feed.FeedLead;
import org.catalogueoflife.garrulus.store.feed.FeedLeadMapper;
import org.catalogueoflife.garrulus.store.harvest.HarvestRun;
import org.catalogueoflife.garrulus.store.harvest.HarvestRunMapper;
import org.catalogueoflife.garrulus.store.index.FinderRollout;
import org.catalogueoflife.garrulus.store.index.FinderRolloutMapper;
import org.catalogueoflife.garrulus.store.index.IndexMapper;
import org.catalogueoflife.garrulus.store.layer.LayerHealth;
import org.catalogueoflife.garrulus.store.layer.LayerHealthMapper;
import org.catalogueoflife.garrulus.store.licence.LicenceUnmappedMapper;
import org.catalogueoflife.garrulus.store.licence.UnmappedLicence;
import org.catalogueoflife.garrulus.store.route.SourceRouteMapper;
import org.catalogueoflife.garrulus.store.source.SourceMapper;
import org.catalogueoflife.garrulus.store.stats.HttpStatRow;
import org.catalogueoflife.garrulus.store.stats.HttpStatsMapper;
import org.catalogueoflife.garrulus.store.usage.ApiUsageMapper;
import org.catalogueoflife.garrulus.web.auth.AdminOrcids;
import org.jspecify.annotations.Nullable;
import org.springframework.context.annotation.Conditional;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

/**
 * Read-only pipeline status for operators (admin token or admin session, {@link AdminAccess}): grouped counts only,
 * those over whole tables taken in the background ({@link StatusCounts}).
 */
@RestController
@Conditional(AdminAccessConfigured.class)
public class AdminStatusController {

  static final int RUNS = 20;
  static final int LISTED = 20;
  static final int HEALTH_DAYS = 7;
  /** The unmapped licences the status lists (most often seen first); {@code /api/admin/licences} lists more. */
  static final int LICENCES = 50;
  static final int MAX_LICENCES = 2000;
  /** {@code /api/admin/http} reads at most this many hours back (the indexer keeps 7 days). */
  static final int MAX_HTTP_HOURS = 168;

  /**
   * {@code asOf}: when the counts ({@code tasks}, {@code works}, {@code taskFlow}, {@code pdf}) were taken; all of them
   * null before the first ones after a start are done. {@code counting}: new ones are being taken. {@code countMillis}:
   * how long each part of the last ones took.
   */
  public record Status(
      @Nullable Map<String, Map<String, Long>> tasks,
      @Nullable Map<String, Map<String, Long>> works,
      Map<String, Long> sources,
      List<Map<String, Object>> apiUsage,
      List<HarvestRun> harvestRuns,
      List<XrReleaseStatus> xrReleases,
      List<BackfillSummary> backfillRuns,
      List<FinderRollout> finderRollouts,
      List<LayerHealth> layers,
      Map<String, Map<String, Long>> routes,
      Map<String, Map<String, Long>> contribution,
      Map<String, Map<String, Map<String, Long>>> contributionByCountry,
      Map<String, Map<String, Long>> institutional,
      List<UnmappedLicence> unmappedLicences,
      @Nullable Map<String, TaskFlow> taskFlow,
      @Nullable FeedLead feedLead,
      @Nullable PdfStatus pdf,
      @Nullable Instant asOf,
      boolean counting,
      @Nullable Map<String, Long> countMillis) {}

  /**
   * The PDF route's store: per tree ({@code OPEN}, {@code CLOSED}) the files (distinct by sha256) and bytes, the bytes
   * fetched in the last 30 days (a shared file once), today's (UTC) {@code PDF}, {@code PDF_BACKFILL} and
   * {@code PDF_LANDING} usage, and the {@value StatusCounts#PDF_HOSTS} hosts with most candidates tried in the last 30 days: tried
   * (a request or robots.txt read), {@code OK}, refused (robots.txt, {@code search=no}) and skipped (a TDM reservation, a
   * host skipped after refusals).
   */
  public record PdfStatus(List<WorkPdfMapper.StoreSize> stores, long bytesLast30Days, Map<String, Long> usageToday,
      List<PdfLinkMapper.HostOutcome> hosts) {}

  /**
   * How a task type flows: QUEUED tasks due now by priority and those waiting for a later {@code run_after} (re-checks,
   * deferrals), DONE in the last hour and day, the median and 90th percentile run time of the last hour's in seconds
   * ({@code finished - started}, the last attempt), and the earliest {@code run_after} of a due task (how long the
   * oldest one has waited).
   */
  public record TaskFlow(Map<String, Long> due, long waiting, long doneLastHour, long doneLastDay,
      @Nullable Double medianSeconds, @Nullable Double p90Seconds, @Nullable Instant oldestDue) {}

  /**
   * The indexer's outbound summaries of the last {@code hours} ({@code http_stats}): how many 10-minute periods, from
   * when to when, and the hosts and steps (content routes, top-ups) summed over them, most time first.
   */
  public record HttpSummary(int hours, long periods, @Nullable Instant start, @Nullable Instant end,
      List<HttpStatRow> hosts, List<HttpStatRow> steps) {}

  /** A release with its switch progress; the raw note of the row (switch options, who refused) is not exposed. */
  public record XrReleaseStatus(int key, String alias, String state, boolean current, @Nullable Integer keysTotal,
      @Nullable Integer keysLost, @Nullable Instant switchStarted, @Nullable Instant switchedAt) {}

  private final StatusCounts counts;
  private final SourceMapper sources;
  private final ApiUsageMapper usage;
  private final HarvestRunMapper runs;
  private final IndexMapper index;
  private final BackfillMapper backfill;
  private final FinderRolloutMapper rollouts;
  private final LayerHealthMapper health;
  private final SourceRouteMapper routes;
  private final InstitutionalFetchMapper institutional;
  private final LicenceUnmappedMapper licences;
  private final HttpStatsMapper httpStats;
  private final FeedLeadMapper feedLead;
  private final Clock clock;
  private final AdminAccess access;

  AdminStatusController(StatusCounts counts, SourceMapper sources, ApiUsageMapper usage,
      HarvestRunMapper runs, IndexMapper index, BackfillMapper backfill, FinderRolloutMapper rollouts,
      LayerHealthMapper health, SourceRouteMapper routes, InstitutionalFetchMapper institutional,
      LicenceUnmappedMapper licences, HttpStatsMapper httpStats, FeedLeadMapper feedLead, Clock clock,
      AdminAccess access) {
    this.feedLead = feedLead;
    this.licences = licences;
    this.httpStats = httpStats;
    this.counts = counts;
    this.sources = sources;
    this.usage = usage;
    this.runs = runs;
    this.index = index;
    this.backfill = backfill;
    this.rollouts = rollouts;
    this.health = health;
    this.routes = routes;
    this.institutional = institutional;
    this.clock = clock;
    this.access = access;
  }

  /**
   * The counts that read whole tables are the last ones taken ({@code asOf}; null before the first after a start), new
   * ones are taken in the background when those are over a minute old ({@code counting}: ask again for them);
   * {@code fresh=true} waits for new ones, which can take minutes. The rest is always current.
   */
  @GetMapping("/api/admin/status")
  public Status status(@RequestHeader(name = AdminOrcids.TOKEN_HEADER, required = false) @Nullable String given,
      @RequestParam(defaultValue = "false") boolean fresh) {
    access.check(given);
    StatusCounts.Current now = fresh ? new StatusCounts.Current(counts.fresh(), false) : counts.current();
    StatusCounts.Counts n = now.counts();
    LocalDate today = LocalDate.now(clock.withZone(ZoneOffset.UTC));
    List<Map<String, Object>> usageRows = new ArrayList<>();
    for (Map<String, Object> r : usage.listDay(today)) {
      Map<String, Object> m = new LinkedHashMap<>();
      m.put("service", r.get("service"));
      m.put("day", String.valueOf(r.get("day")));
      m.put("calls", r.get("calls"));
      m.put("usd", r.get("usd"));
      m.put("remainingUsd", r.get("remaining_usd"));
      usageRows.add(m);
    }
    Map<String, Long> bySource = new LinkedHashMap<>();
    for (Map<String, Object> r : sources.countByTier()) {
      bySource.put((String) r.get("tier"), ((Number) r.get("n")).longValue());
    }
    LayerContribution c = LayerContribution.of(health.latestContribution(), List.of());
    return new Status(n == null ? null : n.tasks(), n == null ? null : n.works(), bySource, usageRows, runs.recent(RUNS),
        index.releases(LISTED).stream().map(r -> new XrReleaseStatus(r.key(), r.alias(), r.state(), r.current(),
            r.keysTotal(), r.keysLost(), r.switchStarted(), r.switchedAt())).toList(),
        backfill.recentSummaries(LISTED), rollouts.list(LISTED), health.latest(HEALTH_DAYS),
        nested(routes.countByLayerAndStatus(), "layer", "status"), c.total(), c.byCountry(),
        institutional(today), licences.list(null, false, LICENCES), n == null ? null : n.taskFlow(),
        feedLead.newest(), n == null ? null : pdf(n, usageRows), n == null ? null : n.asOf(), now.counting(),
        n == null ? null : n.millis());
  }

  private static PdfStatus pdf(StatusCounts.Counts n, List<Map<String, Object>> usageToday) {
    Map<String, Long> used = new LinkedHashMap<>();
    used.put("PDF", 0L);
    used.put("PDF_BACKFILL", 0L);
    used.put("PDF_LANDING", 0L);
    for (Map<String, Object> r : usageToday) {
      if (used.containsKey(r.get("service"))) {
        used.put((String) r.get("service"), ((Number) r.get("calls")).longValue());
      }
    }
    return new PdfStatus(n.pdfStores(), n.pdfBytesLast30Days(), used, n.pdfHosts());
  }

  /**
   * The indexer's outbound HTTP summaries ({@code http_stats}) of the last {@code hours} (1 to 168, default 24): the
   * hosts (requests, waits for the host's slot, answer time, retries, answers by class) and the steps (content routes and
   * abstract top-ups: calls, hits, time), summed over the periods.
   */
  @GetMapping("/api/admin/http")
  public HttpSummary http(@RequestHeader(name = AdminOrcids.TOKEN_HEADER, required = false) @Nullable String given,
      @RequestParam(defaultValue = "24") int hours) {
    access.check(given);
    if (hours < 1 || hours > MAX_HTTP_HOURS) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "hours must be 1.." + MAX_HTTP_HOURS);
    }
    Instant since = clock.instant().minus(Duration.ofHours(hours));
    HttpStatsMapper.Window w = httpStats.window(since);
    List<HttpStatRow> rows = httpStats.summary(since);
    return new HttpSummary(hours, w.periods(), w.start(), w.end(),
        rows.stream().filter(r -> "HOST".equals(r.kind())).toList(),
        rows.stream().filter(r -> "STEP".equals(r.kind())).toList());
  }

  /**
   * The licence values the indexer could not map to a code (CROSSREF licence URLs, OAI dc:rights, a JATS license
   * element, PMC's licence code), most often seen first, optionally of one origin; {@code limit} 1 to 2000. Values an
   * admin ignored are left out, or with {@code ignored=true} listed alone.
   */
  @GetMapping("/api/admin/licences")
  public List<UnmappedLicence> licences(
      @RequestHeader(name = AdminOrcids.TOKEN_HEADER, required = false) @Nullable String given,
      @RequestParam(required = false) @Nullable String origin, @RequestParam(defaultValue = "false") boolean ignored,
      @RequestParam(defaultValue = "200") int limit) {
    access.check(given);
    if (limit < 1 || limit > MAX_LICENCES) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "limit must be 1.." + MAX_LICENCES);
    }
    return licences.list(origin == null || origin.isBlank() ? null : origin.strip(), ignored, limit);
  }

  /** Which value to mark, and whether it is ignored (no licence to map) or listed again. */
  public record LicencePatch(@Nullable String origin, @Nullable String value, @Nullable Boolean ignored) {}

  /**
   * Marks an unmapped licence value as ignored (it names no licence to map: a publisher's terms page, a copyright
   * notice) or lists it again. The indexer keeps counting it. 404 for an unknown value.
   */
  @PatchMapping("/api/admin/licences")
  public UnmappedLicence patchLicence(
      @RequestHeader(name = AdminOrcids.TOKEN_HEADER, required = false) @Nullable String given,
      @RequestBody LicencePatch patch) {
    access.check(given);
    if (patch.origin() == null || patch.value() == null || patch.ignored() == null) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "origin, value and ignored are required");
    }
    if (licences.setIgnored(patch.origin(), patch.value(), patch.ignored()) == 0) {
      throw new ResponseStatusException(HttpStatus.NOT_FOUND);
    }
    return licences.get(patch.origin(), patch.value());
  }

  /** Institutional fetches per publisher: {@code today} (UTC) and {@code last30Days}, for the KU usage report. */
  private Map<String, Map<String, Long>> institutional(LocalDate today) {
    Instant dayStart = today.atStartOfDay(ZoneOffset.UTC).toInstant();
    Map<String, Map<String, Long>> result = new LinkedHashMap<>();
    for (Map<String, Object> r : institutional.countsByPublisher(dayStart, clock.instant().minus(Duration.ofDays(30)))) {
      Map<String, Long> m = new LinkedHashMap<>();
      m.put("today", ((Number) r.get("today")).longValue());
      m.put("last30Days", ((Number) r.get("last30")).longValue());
      result.put((String) r.get("publisher"), m);
    }
    return result;
  }

  /** Rows of (outer, inner, n) to outer -> inner -> n; a null inner key is written NONE. */
  static Map<String, Map<String, Long>> nested(List<Map<String, Object>> rows, String outer, String inner) {
    Map<String, Map<String, Long>> result = new LinkedHashMap<>();
    for (Map<String, Object> r : rows) {
      String in = r.get(inner) == null ? "NONE" : (String) r.get(inner);
      result.computeIfAbsent((String) r.get(outer), k -> new LinkedHashMap<>()).put(in, ((Number) r.get("n")).longValue());
    }
    return result;
  }
}

package org.catalogueoflife.garrulus.indexer.layer.html;

import java.io.IOException;
import java.net.URI;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.Period;
import java.time.YearMonth;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.catalogueoflife.garrulus.finder.api.FinderJson;
import org.catalogueoflife.garrulus.indexer.harvest.WorksPager;
import org.catalogueoflife.garrulus.indexer.http.CrawlRefused;
import org.catalogueoflife.garrulus.indexer.http.HttpProblem;
import org.catalogueoflife.garrulus.indexer.http.PoliteHttp;
import org.catalogueoflife.garrulus.indexer.layer.HarvestLayer;
import org.catalogueoflife.garrulus.indexer.layer.HarvestedWork;
import org.catalogueoflife.garrulus.indexer.layer.LayerJob;
import org.catalogueoflife.garrulus.indexer.layer.LayerMode;
import org.catalogueoflife.garrulus.indexer.layer.LayerPage;
import org.catalogueoflife.garrulus.indexer.layer.html.kit.PartialDate;
import org.catalogueoflife.garrulus.indexer.task.ServiceOutageException;
import org.catalogueoflife.garrulus.store.html.HtmlIssue;
import org.catalogueoflife.garrulus.store.html.HtmlRoute;
import org.catalogueoflife.garrulus.store.html.HtmlStateMapper;
import org.catalogueoflife.garrulus.store.notice.AdminNoticeMapper;
import org.catalogueoflife.garrulus.store.route.SourceRoute;
import org.catalogueoflife.garrulus.store.route.SourceRouteMapper;
import org.catalogueoflife.garrulus.store.source.Source;
import org.catalogueoflife.garrulus.store.source.SourceMapper;
import org.catalogueoflife.garrulus.store.work.Layer;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;

/**
 * The HTML layer: journal sites read by a {@link SiteAdapter} named in the route config
 * ({@code {"adapter":"<id>","base":"<optional site>"}}). One job is one visit of the site; a page of the job reads the
 * listing and then issue pages until {@code garrulus.html.pages-per-run} requests were sent for issues (the listing,
 * read again by every page, does not count), and continues at the next issue.
 *
 * <p>Which issues a visit reads: {@code LIVE} the newest {@link SiteAdapter#reread()} and the issues listed above the
 * topmost one the route holds that it does not hold (holding none: the {@code ONBOARDING} rule);
 * {@code ONBOARDING} those dated on or after the job's {@code from} (a partial date reaches to its last day) and always
 * the newest; {@code BACKFILL} every issue not read before from {@code garrulus.first-year} on (undated ones too). A
 * {@code LIVE} job does nothing (no request) before the UTC day {@link SiteAdapter#revisit()} after the last visit,
 * and its listing is read conditionally with the route's validators: a 304 ends the visit at once, the route marked ok
 * and its failure count unchanged.
 *
 * <p>Every issue read is held to the adapter's {@link Expectations} ({@link ExpectationCheck}), except that the newest
 * issue of several, which may still be filling up, is not held to the minimum of entries. An issue that fails stores
 * nothing (no work, no {@code html_issue}) and makes the visit failed; the other issues go on. An issue that passes
 * stores its entries once per key, and only the entries whose key is new or whose content hash changed become works
 * (an adapter may skip an entry the route holds, {@link SiteContext#known}: it stays as stored);
 * its {@code html_issue} row (entry key to hash, the unparsed candidates) is written after the works. At the end of a
 * {@code LIVE} or {@code ONBOARDING} visit {@code html_route} records it: a failed visit puts its first reason into the
 * route's {@code last_error} and clears the listing's validators (the next visit reads the listing again); the second
 * failed visit in a row makes the route BROKEN with an {@code HTML_ADAPTER_BROKEN} notice; a visit without failure
 * resets the count and stores the listing's validators. A site that shows no new issue for 1.5 times the adapter's
 * cadence gets one {@code HTML_ADAPTER_QUIET} notice a month. A {@code BACKFILL} job reads the site's history: its
 * failure is only the route's {@code last_error}, and it changes no {@code html_route} state.
 *
 * <p>Every request goes through {@link PoliteHttp} ({@link HtmlVisit}): a refusal of the crawling policy reaches the
 * handler, which marks the route BROKEN, and an outage defers the job. A 4xx answer inside one issue (its page, an
 * article's RIS export) or a link there that is no URL fails that issue like an unmet expectation, and the visit goes
 * on with the other issues ({@link #issueFailure}); a 4xx on the listing fails the job as any error does.
 */
@Component
public class HtmlLayer implements HarvestLayer {

  private static final Logger LOG = LoggerFactory.getLogger(HtmlLayer.class);

  /** The most issues a sampling reads, newest first. */
  static final int SAMPLE_ISSUES = 5;

  /** Failed visits in a row that make the route BROKEN. */
  static final int BREAK_AFTER = 2;

  private final PoliteHttp http;
  private final SourceRouteMapper routes;
  private final SourceMapper sources;
  private final HtmlStateMapper state;
  private final AdminNoticeMapper notices;
  private final SiteAdapters adapters;
  private final Clock clock;
  private final int pagesPerRun;
  private final int firstYear;

  public HtmlLayer(PoliteHttp http, SourceRouteMapper routes, SourceMapper sources, HtmlStateMapper state,
      AdminNoticeMapper notices, SiteAdapters adapters, Clock clock,
      @Value("${garrulus.html.pages-per-run:50}") int pagesPerRun,
      @Value("${garrulus.first-year:2000}") int firstYear) {
    this.http = http;
    this.routes = routes;
    this.sources = sources;
    this.state = state;
    this.notices = notices;
    this.adapters = adapters;
    this.clock = clock;
    this.pagesPerRun = pagesPerRun;
    this.firstYear = firstYear;
  }

  @Override
  public Layer layer() {
    return Layer.HTML;
  }

  /**
   * Where a job goes on: the key of the next issue to read, and what the visit's earlier pages found: the first failure
   * and whether a new issue came. {@code held} is the topmost listed issue the route held when the visit began (null:
   * none), the bound of a LIVE visit's new issues, kept fixed while the visit's own pages store issues. The position of
   * the continuation is this as JSON.
   */
  record Cursor(String next, @Nullable String failed, boolean fresh, @Nullable String held) {

    String json() {
      Map<String, Object> m = WorksPager.map();
      m.put("next", next);
      m.put("failed", failed);
      m.put("fresh", fresh);
      m.put("held", held);
      return WorksPager.json(m);
    }

    static @Nullable Cursor parse(@Nullable String position) {
      if (position == null) return null;
      JsonNode n = FinderJson.mapper().readTree(position);
      String next = WorksPager.text(n, "next");
      if (next == null) throw new IllegalArgumentException("An HTML position needs the next issue: " + position);
      return new Cursor(next, WorksPager.text(n, "failed"), n.path("fresh").asBoolean(false),
          WorksPager.text(n, "held"));
    }
  }

  @Override
  public LayerPage page(LayerJob job, @Nullable String position) throws IOException {
    if (job.routeId() == null) throw new IllegalArgumentException("An HTML harvest needs a route");
    long routeId = job.routeId();
    SourceRoute route = routes.get(routeId);
    if (route == null) throw new IllegalArgumentException("Unknown route " + routeId);
    if (route.sourceId() == null) throw new IllegalArgumentException("HTML route " + routeId + " has no journal");
    long sourceId = route.sourceId();
    JsonNode cfg = FinderJson.mapper().readTree(route.config());
    SiteAdapter adapter = adapter(cfg);
    if (adapter == null) throw new IllegalStateException(unknown(cfg));
    Cursor cursor = Cursor.parse(position);
    HtmlRoute before = state.route(routeId);
    Instant now = clock.instant();
    boolean live = job.mode() == LayerMode.LIVE;

    if (live && cursor == null && before != null && !due(before.lastVisit(), adapter.revisit(), now)) {
      // not due: nothing is fetched, and what the last visit found stays on the route (the lifecycle clears it)
      String keep = before.failedVisits() > 0 ? route.lastError() : null;
      return new LayerPage(List.of(), null, 0, 0, keep == null ? () -> { } : () -> routes.setError(routeId, keep));
    }

    HtmlVisit visit = new HtmlVisit(http, cfg, base(adapter, cfg), firstYear,
        live && cursor == null ? routes.httpState(routeId) : null);
    List<IssueRef> listing;
    try {
      listing = distinct(adapter.issues(visit));
    } catch (ListingUnchanged unchanged) {
      LOG.info("HTML route {} ({}): the listing is unchanged", routeId, adapter.id());
      return new LayerPage(List.of(), null, visit.fetches(), 0, () -> unchanged(route, adapter, before, now));
    } catch (AdapterSwitchedOff off) {
      throw deferred(routeId, adapter, off);
    }

    String failed = cursor == null ? null : cursor.failed();
    boolean fresh = cursor != null && cursor.fresh();
    String listingProblem = ExpectationCheck.listing(listing.size(), before == null ? null : before.listingCount());
    if (listingProblem != null) {
      // the listing count of the last good listing stays, so that the next visit is held to it as well
      String reason = failed != null ? failed : "listing: " + listingProblem;
      LOG.warn("HTML route {} ({}): {}", routeId, adapter.id(), reason);
      Integer count = before == null ? null : before.listingCount();
      boolean f = fresh;
      return new LayerPage(List.of(), null, visit.fetches(), 0,
          () -> end(job.mode(), route, adapter, before, now, count, reason, f, null, null));
    }

    Map<String, HtmlIssue> known = new HashMap<>();
    for (HtmlIssue i : state.issues(routeId)) known.put(i.issueKey(), i);
    String held = cursor != null ? cursor.held() : topmostHeld(listing, known.keySet());
    List<IssueRef> toRead = toRead(listing, known.keySet(), job.mode(), job.from(), adapter.reread(), firstYear,
        held, cursor == null ? null : cursor.next(), routeId);

    int listingFetches = visit.fetches();
    List<HarvestedWork> works = new ArrayList<>();
    List<HtmlIssue> writes = new ArrayList<>();
    int skipped = 0;
    String next = null;
    boolean readOne = false;
    for (IssueRef issue : toRead) {
      if (readOne && visit.fetches() - listingFetches >= pagesPerRun) {
        next = issue.key();
        break;
      }
      readOne = true;
      HtmlIssue old = known.get(issue.key());
      Map<String, String> oldEntries = old == null ? Map.of() : old.entries();
      visit.reading(oldEntries.keySet());
      IssueEntries read;
      try {
        read = adapter.entries(visit, issue);
      } catch (RuntimeException e) {
        if (e instanceof AdapterSwitchedOff off) throw deferred(routeId, adapter, off);
        String broken = issueFailure(e);
        if (broken == null) throw e;
        LOG.warn("HTML route {} ({}), issue {}: {}; nothing of it is stored", routeId, adapter.id(), issue.key(),
            broken);
        if (failed == null) failed = "issue " + issue.key() + ": " + broken;
        continue;
      }
      // stored entries the adapter skipped as known (it read nothing of them) stay as they are
      Set<String> kept = new LinkedHashSet<>(visit.kept());
      read.entries().forEach(e -> kept.remove(e.key()));
      String problem = ExpectationCheck.check(adapter.expect(), read, oldEntries.keySet(),
          old == null ? Set.of() : Set.copyOf(old.unparsed()), kept.size(), growing(listing, issue));
      if (problem != null) {
        LOG.warn("HTML route {} ({}), issue {}: {}; nothing of it is stored", routeId, adapter.id(), issue.key(),
            problem);
        if (failed == null) failed = "issue " + issue.key() + ": " + problem;
        continue;
      }
      Map<String, String> hashes = new LinkedHashMap<>();
      boolean newEntry = false;
      for (Entry e : read.entries()) {
        String key = e.key();
        if (key == null || hashes.containsKey(key)) continue; // the same article twice is one article
        String hash = e.hash();
        hashes.put(key, hash);
        if (hash.equals(oldEntries.get(key))) continue; // stored before and unchanged
        HarvestedWork hw = HtmlEntries.toHarvested(e, sourceId);
        if (hw == null) {
          skipped++;
        } else {
          works.add(hw);
          if (!oldEntries.containsKey(key)) newEntry = true;
        }
      }
      for (String k : kept) hashes.putIfAbsent(k, oldEntries.get(k));
      // a new issue, or a new article in a known one (a cumulative page, a year page), shows the site still publishes
      if (old == null || newEntry) fresh = true;
      writes.add(new HtmlIssue(routeId, issue.key(), issue.label(), issue.url().toString(),
          old == null ? now : old.firstSeen(), now, hashes, read.unparsed()));
    }
    LOG.info("HTML route {} ({}): {} issues listed, {} read, {} works to store", routeId, adapter.id(), listing.size(),
        writes.size(), works.size());

    Runnable afterStore = () -> writes.forEach(state::upsertIssue);
    if (next != null) {
      return new LayerPage(works, new Cursor(next, failed, fresh, held).json(), visit.fetches(), skipped, () -> { },
          afterStore);
    }
    String reason = failed;
    boolean f = fresh;
    int count = listing.size();
    return new LayerPage(works, null, visit.fetches(), skipped,
        () -> end(job.mode(), route, adapter, before, now, count, reason, f, visit.etag(), visit.lastModified()),
        afterStore);
  }

  /**
   * A dry visit for {@code VERIFY_ROUTE}: the adapter exists, the listing reads and lists issues, and the newest issue
   * yields entries that meet the adapter's expectations (none of them known). The newest issue of several may still be
   * filling up: when it has fewer entries than the adapter's minimum (or none), the issue listed after it is read as
   * well and held to all expectations. Nothing is stored: no works, no {@code html_route} or {@code html_issue} row, no
   * validators. Returns null when the route passes, else the reason; a 4xx inside an issue read is the reason too
   * ({@link #issueFailure}). What else the fetches throw (a refusal of the crawling policy, an outage, a 4xx on the
   * listing) is the caller's to judge.
   */
  public @Nullable String verify(SourceRoute route) throws IOException {
    JsonNode cfg = FinderJson.mapper().readTree(route.config());
    SiteAdapter adapter = adapter(cfg);
    if (adapter == null) return unknown(cfg);
    HtmlVisit visit = new HtmlVisit(http, cfg, base(adapter, cfg), firstYear, null);
    List<IssueRef> listing;
    try {
      listing = distinct(adapter.issues(visit));
    } catch (AdapterSwitchedOff off) {
      throw deferred(route.id(), adapter, off);
    }
    String problem = ExpectationCheck.listing(listing.size(), null);
    if (problem != null) return "listing: " + problem;
    IssueRef newest = listing.getFirst();
    boolean growing = growing(listing, newest);
    IssueEntries read;
    try {
      read = adapter.entries(visit, newest);
    } catch (RuntimeException e) {
      if (e instanceof AdapterSwitchedOff off) throw deferred(route.id(), adapter, off);
      String broken = issueFailure(e);
      if (broken == null) throw e;
      return "issue " + newest.key() + ": " + broken;
    }
    problem = ExpectationCheck.check(adapter.expect(), read, Set.of(), Set.of(), 0, growing);
    if (problem != null) return "issue " + newest.key() + ": " + problem;
    int n = read.entries().size();
    if (n > 0 && n >= adapter.expect().minEntries()) return null;
    if (!growing) return "issue " + newest.key() + ": no entries";
    IssueRef next = listing.get(1);
    try {
      read = adapter.entries(visit, next);
    } catch (RuntimeException e) {
      if (e instanceof AdapterSwitchedOff off) throw deferred(route.id(), adapter, off);
      String broken = issueFailure(e);
      if (broken == null) throw e;
      return "issue " + next.key() + ": " + broken;
    }
    problem = ExpectationCheck.check(adapter.expect(), read, Set.of(), Set.of());
    if (problem == null && read.entries().isEmpty()) problem = "no entries";
    return problem == null ? null : "issue " + next.key() + ": " + problem;
  }

  /**
   * The newest entries of an HTML route for journal sampling: at most {@code want} entries dated {@code first-year}
   * or later (an entry without a date has its issue's), newest first, read from the listing's newest issues. Nothing
   * is stored and nothing is held to the adapter's {@link Expectations}; an issue whose page answers a 4xx is skipped
   * ({@link #issueFailure}). An unknown adapter gives no entries; an adapter whose site switch is off throws
   * {@link AdapterSwitchedOff}, and what else the fetches throw (a refusal of the crawling policy, an outage) is the
   * caller's to judge.
   */
  public List<Entry> sample(SourceRoute route, int want) throws IOException {
    JsonNode cfg = FinderJson.mapper().readTree(route.config());
    SiteAdapter adapter = adapter(cfg);
    if (adapter == null) {
      LOG.info("HTML route {} is not sampled: {}", route.id(), unknown(cfg));
      return List.of();
    }
    HtmlVisit visit = new HtmlVisit(http, cfg, base(adapter, cfg), firstYear, null);
    List<IssueRef> listing = distinct(adapter.issues(visit));
    List<Entry> found = new ArrayList<>();
    Map<Entry, Integer> dates = new java.util.IdentityHashMap<>();
    int reads = 0;
    for (IssueRef issue : listing) {
      if (issue.date() != null && issue.date().year() < firstYear) continue;
      if (reads++ == SAMPLE_ISSUES) break;
      IssueEntries read;
      try {
        read = adapter.entries(visit, issue);
      } catch (RuntimeException e) {
        if (e instanceof AdapterSwitchedOff) throw e;
        String broken = issueFailure(e);
        if (broken == null) throw e;
        LOG.info("HTML route {} ({}) sampling, issue {}: {}", route.id(), adapter.id(), issue.key(), broken);
        continue;
      }
      for (Entry e : read.entries()) {
        PartialDate d = e.date() != null ? e.date() : issue.date();
        if (d != null && d.year() < firstYear) continue;
        found.add(e);
        dates.put(e, d == null ? 0 : d.year() * 10000 + Math.max(0, d.month() == null ? 0 : d.month()) * 100
            + Math.max(0, d.day() == null ? 0 : d.day()));
      }
      if (found.size() >= want) break;
    }
    found.sort(Comparator.comparingInt((Entry e) -> dates.get(e)).reversed()); // stable: the page's order within a date
    return List.copyOf(found.subList(0, Math.min(want, found.size())));
  }

  /** How long a job waits when its adapter's site switch is off (nothing was sent; the switch is an admin's act). */
  static final Duration SWITCHED_OFF_WAIT = Duration.ofHours(6);

  /**
   * An adapter that refuses to read because its site's switch is off is no breakage: the job is deferred like one that
   * meets an outage (no attempt is used, no run counts as failed, the route and {@code html_route} stay as they are, so
   * nothing counts toward BROKEN), and tries again later.
   */
  private ServiceOutageException deferred(long routeId, SiteAdapter adapter, AdapterSwitchedOff off) {
    Instant retry = clock.instant().plus(SWITCHED_OFF_WAIT);
    LOG.info("HTML route {} ({}) waits until {}: {}", routeId, adapter.id(), retry, off.getMessage());
    return new ServiceOutageException(adapter.id() + " adapter", retry, off);
  }

  /**
   * Why one issue could not be read, when that is the issue's failure and not the visit's: a 4xx answer to its page or
   * to a page it needs (an article's RIS export), or a link that is no URL. Null for everything else: a refusal of the
   * crawling policy, an outage (a 5xx, a 429, no answer) or another error goes to the handler as before.
   */
  static @Nullable String issueFailure(RuntimeException e) {
    if (e instanceof CrawlRefused) return null;
    if (e instanceof HttpProblem p) {
      return !p.retryable() && p.status() >= 400 && p.status() < 500 ? p.getMessage() : null;
    }
    if (e instanceof IllegalArgumentException) return "a link that is no URL: " + e.getMessage();
    return null;
  }

  /**
   * True for the newest issue of a listing of several: it may still be filling up, so it is not held to the adapter's
   * minimum of entries. The only issue of a listing (a cumulative page) is.
   */
  private static boolean growing(List<IssueRef> listing, IssueRef issue) {
    return listing.size() > 1 && listing.getFirst().key().equals(issue.key());
  }

  private @Nullable SiteAdapter adapter(JsonNode cfg) {
    String id = WorksPager.text(cfg, "adapter");
    return id == null ? null : adapters.get(id.strip());
  }

  private static String unknown(JsonNode cfg) {
    String id = WorksPager.text(cfg, "adapter");
    return id == null ? "the route config names no adapter" : "unknown adapter: " + id;
  }

  private static URI base(SiteAdapter adapter, JsonNode cfg) {
    String b = WorksPager.text(cfg, "base");
    return b == null ? adapter.defaultBase() : URI.create(b.strip());
  }

  /** The listing with each issue key once (the first, newest, wins). */
  private static List<IssueRef> distinct(List<IssueRef> issues) {
    Map<String, IssueRef> byKey = new LinkedHashMap<>();
    for (IssueRef i : issues) byKey.putIfAbsent(i.key(), i);
    return List.copyOf(byKey.values());
  }

  /**
   * True when a LIVE visit is due: on the UTC day of the last visit plus the revisit interval or later. The day, not the
   * instant, so that a visit that ran a little after the daily cron does not push the next one a whole tick later.
   */
  static boolean due(@Nullable Instant lastVisit, Duration revisit, Instant now) {
    if (lastVisit == null) return true;
    LocalDate dueDay = LocalDate.ofInstant(lastVisit.plus(revisit), ZoneOffset.UTC);
    return !LocalDate.ofInstant(now, ZoneOffset.UTC).isBefore(dueDay);
  }

  /** The key of the first (newest) listed issue the route holds, null when it holds none of them. */
  static @Nullable String topmostHeld(List<IssueRef> listing, Set<String> known) {
    for (IssueRef r : listing) {
      if (known.contains(r.key())) return r.key();
    }
    return null;
  }

  /**
   * The issues the visit reads, in listing order, from {@code startAt} (a continuation's next issue) on. A LIVE visit
   * reads the newest {@code reread} issues and the new ones: those listed above {@code held}, the topmost issue the
   * route held when the visit began, that it does not hold (an issue below it that it does not hold is history, the
   * backfill's); holding none, the onboarding window (dated on or after {@code from}, and always the newest).
   */
  static List<IssueRef> toRead(List<IssueRef> listing, Set<String> known, LayerMode mode, LocalDate from, int reread,
      int firstYear, @Nullable String held, @Nullable String startAt, long routeId) {
    int bound = -1;
    if (held != null) {
      for (int i = 0; i < listing.size() && bound < 0; i++) {
        if (listing.get(i).key().equals(held)) bound = i;
      }
    }
    int start = 0;
    if (startAt != null) {
      start = -1;
      for (int i = 0; i < listing.size() && start < 0; i++) {
        if (listing.get(i).key().equals(startAt)) start = i;
      }
      if (start < 0) {
        // the issue left the listing between two pages: read what is still to read from the top
        LOG.warn("HTML route {}: the next issue {} is no longer listed; the visit goes on from the top", routeId,
            startAt);
        start = 0;
      }
    }
    List<IssueRef> out = new ArrayList<>();
    for (int i = start; i < listing.size(); i++) {
      IssueRef r = listing.get(i);
      boolean read = switch (mode) {
        case LIVE -> i < reread || (bound >= 0 ? i < bound && !known.contains(r.key()) : inWindow(r, i, from));
        case ONBOARDING -> inWindow(r, i, from);
        case BACKFILL -> !known.contains(r.key()) && (r.date() == null || r.date().year() >= firstYear);
      };
      if (read) out.add(r);
    }
    return out;
  }

  /** The onboarding window: the newest issue, and those dated on or after {@code from}. */
  private static boolean inWindow(IssueRef r, int index, LocalDate from) {
    return index == 0 || (r.date() != null && !lastDay(r.date()).isBefore(from));
  }

  /** The last day a partial date can mean. */
  static LocalDate lastDay(PartialDate d) {
    if (d.month() == null || d.month() < 1 || d.month() > 12) return LocalDate.of(d.year(), 12, 31);
    LocalDate full = d.full();
    return full != null ? full : YearMonth.of(d.year(), d.month()).atEndOfMonth();
  }

  /** A 304: the visit happened and found nothing new; the failure count stays. */
  private void unchanged(SourceRoute route, SiteAdapter adapter, @Nullable HtmlRoute before, Instant now) {
    HtmlRoute after = before == null ? new HtmlRoute(route.id(), null, now, null, 0)
        : new HtmlRoute(route.id(), before.listingCount(), now, before.lastNewIssue(), before.failedVisits());
    state.upsertRoute(after);
    quiet(route, adapter, after, now);
  }

  /** The end of a visit (the job's last page, after the lifecycle has marked the route ok). */
  private void end(LayerMode mode, SourceRoute route, SiteAdapter adapter, @Nullable HtmlRoute before, Instant now,
      @Nullable Integer listingCount, @Nullable String failure, boolean fresh, @Nullable String etag,
      @Nullable String lastModified) {
    long routeId = route.id();
    if (mode == LayerMode.BACKFILL) {
      // old issues may be laid out differently: a backfill's failure says why on the route and breaks nothing
      if (failure != null) routes.setError(routeId, failure);
      return;
    }
    int failedVisits = failure == null ? 0 : (before == null ? 0 : before.failedVisits()) + 1;
    HtmlRoute after = new HtmlRoute(routeId, listingCount, now,
        fresh ? now : before == null ? null : before.lastNewIssue(), failedVisits);
    state.upsertRoute(after);
    if (failure == null) {
      routes.setHttpState(routeId, etag, lastModified);
      quiet(route, adapter, after, now);
      return;
    }
    routes.setHttpState(routeId, null, null); // the next visit must not be answered 304
    if (failedVisits < BREAK_AFTER) {
      routes.setError(routeId, failure);
      return;
    }
    routes.setStatus(routeId, "BROKEN", failure);
    String journal = journal(route);
    LOG.warn("HTML route {} ({} of \"{}\"): {} visits in a row failed: {}; the route is BROKEN", routeId, adapter.id(),
        journal, failedVisits, failure);
    notices.insert("HTML_ADAPTER_BROKEN", "html-broken:" + routeId + ":" + LocalDate.ofInstant(now, ZoneOffset.UTC),
        "Garrulus: HTML adapter " + adapter.id() + " of \"" + journal + "\" is broken",
        "The HTML route " + routeId + " (adapter " + adapter.id() + ") of the journal \"" + journal + "\" (source "
            + route.sourceId() + ") failed on " + failedVisits + " visits in a row: " + failure
            + ". Nothing of the failing issues was stored and the route is BROKEN. Please check the site, adjust the "
            + "adapter, then verify the route again.\n");
  }

  /** One notice a month when no new issue appeared for 1.5 times the adapter's cadence. */
  private void quiet(SourceRoute route, SiteAdapter adapter, HtmlRoute after, Instant now) {
    Period cadence = adapter.expect().cadence();
    if (cadence == null || cadence.isZero() || cadence.isNegative()) return;
    Instant lastNew = after.lastNewIssue();
    if (lastNew == null) {
      lastNew = state.issues(route.id()).stream().map(HtmlIssue::firstSeen).max(Comparator.naturalOrder())
          .orElse(null);
    }
    if (lastNew == null) return;
    LocalDate today = LocalDate.ofInstant(now, ZoneOffset.UTC);
    long cadenceDays = ChronoUnit.DAYS.between(today.minus(cadence), today);
    if (!lastNew.plus(Duration.ofHours(cadenceDays * 36)).isBefore(now)) return;
    String journal = journal(route);
    LocalDate since = LocalDate.ofInstant(lastNew, ZoneOffset.UTC);
    if (notices.insert("HTML_ADAPTER_QUIET", "html-quiet:" + route.id() + ":" + YearMonth.from(today),
        "Garrulus: HTML adapter " + adapter.id() + " of \"" + journal + "\" is quiet",
        "The HTML route " + route.id() + " (adapter " + adapter.id() + ") of the journal \"" + journal + "\" (source "
            + route.sourceId() + ") has shown no new issue since " + since + ", while the journal publishes about every "
            + cadence + ". The journal may have paused or moved, or the adapter misses its new issues: please check the "
            + "site.\n") > 0) {
      LOG.info("HTML route {} ({}): no new issue since {}", route.id(), adapter.id(), since);
    }
  }

  private String journal(SourceRoute route) {
    Source s = route.sourceId() == null ? null : sources.get(route.sourceId());
    return s == null ? "?" : s.title();
  }
}

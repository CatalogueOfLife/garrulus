package org.catalogueoflife.garrulus.indexer.lookup;

import java.net.URI;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.catalogueoflife.garrulus.finder.api.FinderJson;
import org.catalogueoflife.garrulus.indexer.harvest.HarvestOutage;
import org.catalogueoflife.garrulus.indexer.http.HttpProblem;
import org.catalogueoflife.garrulus.indexer.layer.feed.FeedCheck;
import org.catalogueoflife.garrulus.indexer.task.ServiceOutageException;
import org.catalogueoflife.garrulus.indexer.task.TaskHandler;
import org.catalogueoflife.garrulus.store.feed.FeedDiscoveryMapper;
import org.catalogueoflife.garrulus.store.ident.WebUrls;
import org.catalogueoflife.garrulus.store.route.SourceRoute;
import org.catalogueoflife.garrulus.store.route.SourceRouteMapper;
import org.catalogueoflife.garrulus.store.source.Source;
import org.catalogueoflife.garrulus.store.source.SourceMapper;
import org.catalogueoflife.garrulus.store.task.Task;
import org.catalogueoflife.garrulus.store.task.TaskPriority;
import org.catalogueoflife.garrulus.store.task.TaskQueue;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;

/**
 * {@code DISCOVER_FEEDS}, payload {@code {"sourceId":n,"auto":false}}: feed discovery for one followed journal
 * ({@link SiteLookupService#discover}: its homepage, the page's feeds and the <em>checked</em> templates of its
 * homepage and ISSNs; the journal is the only match).
 *
 * <p><b>Switch.</b> An automatic task ({@code auto} true: a promotion, an identification, the monthly cron) ends DONE
 * without a fetch while {@code garrulus.discovery.feeds.enabled} is false (the default). A task an admin queued
 * ({@code auto} false: "Discover now", the sweep {@code DISCOVER_FEEDS_ALL}) runs regardless.
 *
 * <p><b>Skipped</b> (DONE, nothing fetched, no outcome written): a journal that is gone (folded), not active, not CORE
 * or BROAD, CEASED, or that has a FEED route in PENDING, VERIFIED or ACTIVE.
 *
 * <p><b>Outcome</b>, written to {@code source_feed_discovery} with the lookup's feeds as candidates:
 * <ul>
 *   <li>{@code ROUTE_ADDED}: a feed that was read, has items, is no publisher's feed of several journals and belongs to
 *       the journal ({@link FeedCheck.Belongs#YES}: the item rule, or positive evidence for a journal with fewer than 5
 *       works); of those the best by DOI share, then abstract share, then item count (the first of equals) becomes a
 *       FEED route {@code {"url":…}}, origin {@code DISCOVERED}, {@code verified_at} now, ACTIVE when the journal is
 *       onboarded, else VERIFIED (the nightly rollout gives it its onboarding pass), as {@code VERIFY_ROUTE} decides.
 *       The lookup's {@code recommended} flag is not used: it may mark a feed without evidence.</li>
 *   <li>{@code UNCONFIRMED}: no such feed, but one without evidence either way ({@code NO_EVIDENCE}): the admin
 *       decides on the journal's page. Also when the winner's URL (in its normal form, {@link WebUrls#normalise}) is a
 *       route of the journal in any status, or the journal has a PAUSED feed route: an admin paused or a check broke
 *       that route, and discovery neither re-adds it nor adds a second feed route next to it; the admin decides.</li>
 *   <li>{@code NONE_BELONGS}: only feeds of other journals ({@code NO}, or items of several journals).</li>
 *   <li>{@code NO_FEED}: no feed that parses with items (or the homepage cannot be read for good and no template
 *       filled).</li>
 *   <li>{@code REFUSED}: the homepage is refused (robots.txt, {@code search=no}, an excluded host, not a public
 *       address).</li>
 *   <li>{@code NO_HOMEPAGE}: no homepage and no checked template its ISSNs fill.</li>
 * </ul>
 *
 * <p><b>Outages.</b> Only an outage of the homepage itself (an HTTP 429 or 5xx, an I/O failure, a robots.txt that
 * cannot be read) defers the task ({@link ServiceOutageException}: no attempt used, nothing written). A candidate feed
 * that is down is recorded as its problem and the outcome stands (the monthly cron asks again after 90 days).
 *
 * <p>All fetches end at a deadline of {@value #DEADLINE_MINUTES} minutes (crawl delays are never shortened); the feeds
 * left are recorded as "not checked: time limit".
 */
@Component
public class DiscoverFeedsHandler implements TaskHandler {

  public static final String TYPE = "DISCOVER_FEEDS";
  static final long DEADLINE_MINUTES = 10;
  private static final Logger LOG = LoggerFactory.getLogger(DiscoverFeedsHandler.class);
  private static final Set<String> USABLE = Set.of("PENDING", "VERIFIED", "ACTIVE");
  /** Why the homepage was refused: the outcome is REFUSED. */
  private static final Set<String> REFUSALS = Set.of(LookupReport.ROBOTS, LookupReport.SEARCH_OPT_OUT,
      LookupReport.EXCLUDED_HOST, LookupReport.NOT_PUBLIC);

  /** The outcomes stored in {@code source_feed_discovery.outcome}. */
  public enum Outcome { ROUTE_ADDED, NO_FEED, NONE_BELONGS, UNCONFIRMED, REFUSED, NO_HOMEPAGE }

  private final SourceMapper sources;
  private final SourceRouteMapper routes;
  private final FeedDiscoveryMapper discoveries;
  private final SiteLookupService service;
  private final HarvestOutage outage;
  private final Clock clock;
  private final boolean enabled;

  public DiscoverFeedsHandler(SourceMapper sources, SourceRouteMapper routes, FeedDiscoveryMapper discoveries,
      SiteLookupService service, HarvestOutage outage, Clock clock,
      @Value("${garrulus.discovery.feeds.enabled:false}") boolean enabled) {
    this.sources = sources;
    this.routes = routes;
    this.discoveries = discoveries;
    this.service = service;
    this.outage = outage;
    this.clock = clock;
    this.enabled = enabled;
  }

  @Override
  public String type() {
    return TYPE;
  }

  /** The payload of a task for the journal. */
  public static String payload(long sourceId, boolean auto) {
    return "{\"sourceId\":" + sourceId + ",\"auto\":" + auto + "}";
  }

  /** Queues discovery for the journal, key {@code discover-feeds:<id>} (a queued one is not doubled). */
  public static long enqueue(TaskQueue queue, long sourceId, boolean auto, TaskPriority priority) {
    return queue.enqueue(TYPE, payload(sourceId, auto), priority, "discover-feeds:" + sourceId);
  }

  /** Active, CORE or BROAD and not CEASED: a journal discovery is for (its routes aside). */
  public static boolean followed(@Nullable Source s) {
    return s != null && Boolean.TRUE.equals(s.active()) && ("CORE".equals(s.tier()) || "BROAD".equals(s.tier()))
        && !"CEASED".equals(s.publicationStatus());
  }

  @Override
  public void handle(Task task) {
    JsonNode p = FinderJson.mapper().readTree(task.payload());
    long id = p.path("sourceId").asLong(0);
    boolean auto = p.path("auto").asBoolean(false);
    if (auto && !enabled) {
      LOG.info("{}: source {} not looked at: feed discovery is switched off (garrulus.discovery.feeds.enabled)", TYPE,
          id);
      return;
    }
    Source s = id == 0 ? null : sources.get(id);
    if (s == null) {
      LOG.info("{}: no source {} (folded or deleted); nothing to do", TYPE, id);
      return;
    }
    if (!followed(s)) {
      LOG.info("{}: source {} ({}) is not followed (active, CORE or BROAD, not ceased): skipped", TYPE, id, s.title());
      return;
    }
    List<SourceRoute> own = routes.forSource(id);
    if (own.stream().anyMatch(r -> "FEED".equals(r.layer()) && USABLE.contains(r.status()))) {
      LOG.info("{}: source {} ({}) has a feed route: skipped", TYPE, id, s.title());
      return;
    }
    Instant now = clock.instant();
    LookupReport report;
    try {
      report = service.discover(s, now.plus(Duration.ofMinutes(DEADLINE_MINUTES)));
    } catch (RuntimeException e) {
      HttpProblem down = HarvestOutage.retryable(e);
      if (down != null) {
        throw new ServiceOutageException(down.uri() == null ? "feed discovery" : down.uri().getHost(),
            outage.retryAt(), e);
      }
      throw e;
    }
    if (LookupReport.SITE_UNAVAILABLE.equals(report.failed())) {
      String host = s.homepage() == null ? "feed discovery" : host(s.homepage());
      LOG.info("{}: the homepage of source {} ({}) is unavailable: deferred", TYPE, id, s.homepage());
      throw new ServiceOutageException(host, outage.retryAt());
    }
    Outcome outcome = report.failed() != null ? failed(report.failed()) : decide(s, own, report.feeds(), now);
    discoveries.upsert(id, now, outcome.name(), FinderJson.mapper().writeValueAsString(report.feeds()));
    LOG.info("{}: source {} ({}): {}{} ({} candidates)", TYPE, id, s.title(), outcome,
        report.failed() == null ? "" : ", " + report.failed(), report.feeds().size());
  }

  private static Outcome failed(String reason) {
    if (LookupReport.NO_HOMEPAGE.equals(reason)) return Outcome.NO_HOMEPAGE;
    if (REFUSALS.contains(reason)) return Outcome.REFUSED;
    // the homepage cannot be read (an unknown host, no page, too slow, the time limit): no feed was found
    return Outcome.NO_FEED;
  }

  /** The outcome of a lookup that ran; adds the route for {@code ROUTE_ADDED}. */
  private Outcome decide(Source s, List<SourceRoute> own, List<LookupReport.FeedView> feeds, Instant now) {
    long id = s.id();
    LookupReport.FeedView winner = null;
    boolean noEvidence = false;
    boolean read = false;
    for (LookupReport.FeedView f : feeds) {
      if (f.format() == null || f.items() == 0 || f.problem() != null) continue;
      read = true;
      if (f.multiJournal()) continue; // a publisher's feed: the feed layer takes a journal's own feed only
      FeedCheck.Belongs b = f.belongs().get(id);
      if (b == FeedCheck.Belongs.YES) {
        if (winner == null || SiteLookupService.BEST.compare(f, winner) > 0) winner = f;
      } else if (b == FeedCheck.Belongs.NO_EVIDENCE) {
        noEvidence = true;
      }
    }
    if (winner == null) return noEvidence ? Outcome.UNCONFIRMED : read ? Outcome.NONE_BELONGS : Outcome.NO_FEED;

    Set<String> known = new HashSet<>();
    boolean paused = false;
    for (SourceRoute r : own) {
      if (!"FEED".equals(r.layer())) continue;
      if ("PAUSED".equals(r.status())) paused = true;
      String url = WebUrls.normalise(FinderJson.mapper().readTree(r.config()).path("url").asString(""));
      if (url != null) known.add(url);
    }
    String norm = WebUrls.normalise(winner.url());
    if (paused || known.contains(norm == null ? winner.url() : norm)) {
      LOG.info("{}: source {} ({}): the feed {} belongs, but the journal has {}: no route added", TYPE, id, s.title(),
          winner.url(), paused ? "a paused feed route" : "a route of it");
      return Outcome.UNCONFIRMED;
    }
    String config = FinderJson.mapper().createObjectNode().put("url", winner.url()).toString();
    String status = s.onboardedAt() != null ? "ACTIVE" : "VERIFIED";
    Long routeId = routes.insertIfAbsent(new SourceRoute(0, id, "FEED", config, status, "DISCOVERED", now, null, null,
        null, null, null));
    if (routeId == null) return Outcome.UNCONFIRMED; // written meanwhile in the same form
    LOG.info("{}: source {} ({}): feed route {} {} added: {}", TYPE, id, s.title(), routeId, status, winner.url());
    return Outcome.ROUTE_ADDED;
  }

  private static String host(String url) {
    try {
      String h = URI.create(url.strip()).getHost();
      return h == null ? "feed discovery" : h;
    } catch (IllegalArgumentException e) {
      return "feed discovery";
    }
  }
}

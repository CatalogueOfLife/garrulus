package org.catalogueoflife.garrulus.indexer.route;

import java.net.URI;
import java.time.Clock;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.catalogueoflife.garrulus.finder.api.FinderJson;
import org.catalogueoflife.garrulus.indexer.harvest.HarvestOutage;
import org.catalogueoflife.garrulus.indexer.http.CrawlRefused;
import org.catalogueoflife.garrulus.indexer.http.HttpProblem;
import org.catalogueoflife.garrulus.indexer.http.PoliteHttp;
import org.catalogueoflife.garrulus.indexer.layer.europepmc.EuropePmcLayer;
import org.catalogueoflife.garrulus.indexer.layer.europepmc.EuropePmcSearchClient;
import org.catalogueoflife.garrulus.indexer.layer.feed.Feed;
import org.catalogueoflife.garrulus.indexer.layer.feed.FeedFetch;
import org.catalogueoflife.garrulus.indexer.layer.feed.FeedItem;
import org.catalogueoflife.garrulus.indexer.layer.feed.FeedParser;
import org.catalogueoflife.garrulus.indexer.layer.magtech.MagtechClient;
import org.catalogueoflife.garrulus.indexer.layer.magtech.MagtechLayer;
import org.catalogueoflife.garrulus.indexer.layer.oai.OaiLayer;
import org.catalogueoflife.garrulus.indexer.layer.oai.OaiPmhClient;
import org.catalogueoflife.garrulus.indexer.task.ServiceOutageException;
import org.catalogueoflife.garrulus.indexer.task.TaskHandler;
import org.catalogueoflife.garrulus.store.ident.IdScheme;
import org.catalogueoflife.garrulus.store.ident.Identifier;
import org.catalogueoflife.garrulus.store.ident.WorkIdentifierMapper;
import org.catalogueoflife.garrulus.store.route.SourceRoute;
import org.catalogueoflife.garrulus.store.route.SourceRouteMapper;
import org.catalogueoflife.garrulus.store.source.Source;
import org.catalogueoflife.garrulus.store.source.SourceMapper;
import org.catalogueoflife.garrulus.store.task.Task;
import org.catalogueoflife.garrulus.store.task.TaskPriority;
import org.catalogueoflife.garrulus.store.task.TaskQueue;
import org.catalogueoflife.garrulus.store.work.TitleKey;
import org.catalogueoflife.garrulus.store.work.Work;
import org.catalogueoflife.garrulus.store.work.WorkMapper;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;

/**
 * {@code VERIFY_ROUTE}, payload {@code {"routeId":n}}: checks that a route answers before it is harvested.
 *
 * <ul>
 *   <li>{@code OAI}: {@code Identify} answers, and the route's set (if any) is among {@code ListSets}.</li>
 *   <li>{@code MAGTECH}: the current-issue feed parses as RSS with at least one item.</li>
 *   <li>{@code EUROPEPMC}: Europe PMC has records for one of the route's ISSNs.</li>
 *   <li>{@code FEED}: the feed ({@code url} in the config, {@code scope} only {@code journal}) is read through the
 *       crawling policy, parses, and has at least one item; when the journal already has works, among the first 20
 *       items at least one (with fewer than 20 items at least a third) is one of them, by DOI, page URL or title.
 *       A refusal of robots.txt or a {@code search=no} opt-out marks the route BROKEN (the opt-out is also recorded on
 *       it); a robots.txt that cannot be read defers the task like an outage.</li>
 * </ul>
 *
 * A pass sets {@code verified_at} and clears the route's {@code opt_out} (the site was read without a refusal). A
 * PENDING or BROKEN route then becomes ACTIVE when it was onboarded before, or when its journal has an OpenAlex id
 * and is not onboarded yet (the journal's own onboarding covers the 120 days); otherwise VERIFIED, and the nightly
 * rollout gives it its onboarding pass. A feed route is ACTIVE only when its
 * journal is onboarded, else VERIFIED. A VERIFIED, ACTIVE or PAUSED route keeps
 * its status. A failure, an unusable config included, marks the route BROKEN with the reason. A service that is down
 * defers the task without using an attempt and leaves the route as it is.
 */
@Component
public class VerifyRouteHandler implements TaskHandler {

  public static final String TYPE = "VERIFY_ROUTE";
  private static final Logger LOG = LoggerFactory.getLogger(VerifyRouteHandler.class);

  /** At most this many items of a feed are compared with the journal's works. */
  static final int FEED_SAMPLE = 20;

  private final PoliteHttp http;
  private final WorkMapper works;
  private final WorkIdentifierMapper identifiers;
  private final OaiPmhClient oai;
  private final MagtechClient magtech;
  private final EuropePmcSearchClient europePmc;
  private final SourceRouteMapper routes;
  private final SourceMapper sources;
  private final OaiLayer oaiLayer;
  private final HarvestOutage outage;
  private final TaskQueue queue;
  private final Clock clock;

  public VerifyRouteHandler(PoliteHttp http, SourceRouteMapper routes, SourceMapper sources, OaiLayer oaiLayer,
      HarvestOutage outage, TaskQueue queue, Clock clock, WorkMapper works, WorkIdentifierMapper identifiers,
      @Value("${garrulus.europepmc.base-url:https://www.ebi.ac.uk/europepmc/webservices}") String europePmcUrl) {
    this.http = http;
    this.works = works;
    this.identifiers = identifiers;
    this.oai = new OaiPmhClient(http);
    this.magtech = new MagtechClient(http);
    this.europePmc = new EuropePmcSearchClient(http, europePmcUrl);
    this.routes = routes;
    this.sources = sources;
    this.oaiLayer = oaiLayer;
    this.outage = outage;
    this.queue = queue;
    this.clock = clock;
  }

  @Override
  public String type() {
    return TYPE;
  }

  /** Queues the verification of a route (key {@code verify-route:<routeId>}). */
  public static void enqueue(TaskQueue queue, long routeId, TaskPriority priority) {
    queue.enqueue(TYPE, "{\"routeId\":" + routeId + "}", priority, "verify-route:" + routeId);
  }

  /** Route origins whose routes are fetched only once their journal is followed (CORE or BROAD). */
  static final Set<String> FOUND = Set.of("REGISTERED", "DISCOVERED");

  /** True for a CORE or BROAD source: the only ones whose found routes are verified and harvested. */
  public static boolean followed(@Nullable Source s) {
    return s != null && ("CORE".equals(s.tier()) || "BROAD".equals(s.tier()));
  }

  /**
   * Enqueues {@code VERIFY_ROUTE} for every PENDING route of a source that was just promoted to CORE or BROAD: the
   * routes registration and discovery suggested wait for that. Returns the count.
   */
  public static int enqueuePending(SourceRouteMapper routes, TaskQueue queue, long sourceId, TaskPriority priority) {
    int n = 0;
    for (SourceRoute r : routes.forSource(sourceId)) {
      if (r.status().equals("PENDING")) {
        enqueue(queue, r.id(), priority);
        n++;
      }
    }
    return n;
  }

  /**
   * A followed journal without an OpenAlex id that is not onboarded yet waits for its route's onboarding pass
   * ({@code ONBOARD_SOURCE}); once its last usable route (PENDING, VERIFIED or ACTIVE) is BROKEN, onboarding runs again
   * at once (the Crossref way) instead of at the monthly seeding. Same task and dedup key as the seeder.
   */
  private void onboardWithoutRoute(@Nullable Source owner) {
    if (!followed(owner) || owner.onboardedAt() != null || !Boolean.TRUE.equals(owner.active())
        || (owner.openalexId() != null && !owner.openalexId().isBlank())) {
      return;
    }
    for (SourceRoute r : routes.forSource(owner.id())) {
      if (Set.of("PENDING", "VERIFIED", "ACTIVE").contains(r.status())) return;
    }
    LOG.info("Source {} ({}) lost its last usable route before onboarding: ONBOARD_SOURCE again", owner.id(),
        owner.title());
    queue.enqueue("ONBOARD_SOURCE", "{\"sourceId\":" + owner.id() + "}", TaskPriority.BACKFILL, "onboard:" + owner.id());
  }

  @Override
  public void handle(Task task) {
    long routeId = FinderJson.mapper().readTree(task.payload()).path("routeId").asLong(0);
    SourceRoute route = routeId == 0 ? null : routes.get(routeId);
    if (route == null) {
      LOG.warn("{}: no route {}; nothing to verify", TYPE, routeId);
      return;
    }
    Source owner = sources.get(route.sourceId());
    if (owner != null && "CEASED".equals(owner.publicationStatus())) {
      LOG.info("{}: route {} of source {} is not verified: the journal has ceased publication", TYPE, route.id(),
          route.sourceId());
      return;
    }
    if (FOUND.contains(route.origin()) && !followed(owner)) {
      // nothing a user registered or discovery found is fetched before an admin promotes the journal
      LOG.info("{}: route {} ({}) of source {} waits until the journal is promoted", TYPE, route.id(), route.origin(),
          route.sourceId());
      return;
    }
    String reason;
    try {
      reason = check(route);
    } catch (RuntimeException e) {
      HttpProblem down = HarvestOutage.retryable(e);
      if (down != null) {
        throw new ServiceOutageException(down.uri() == null ? route.layer() : down.uri().getHost(), outage.retryAt(),
            e);
      }
      reason = e.getMessage() != null ? e.getMessage() : e.toString();
    }
    if (reason != null) {
      routes.setStatus(route.id(), "BROKEN", reason);
      LOG.warn("Route {} ({} of source {}) is BROKEN: {}", route.id(), route.layer(), route.sourceId(), reason);
      onboardWithoutRoute(owner);
      return;
    }
    routes.setVerified(route.id(), clock.instant());
    routes.resetLongRestarts(route.id());
    // the site was read without a refusal: an opt-out it once sent is withdrawn
    if (route.optOut() != null) routes.setOptOut(route.id(), null);
    String status = passed(route);
    if (!status.equals(route.status()) || route.lastError() != null) routes.setStatus(route.id(), status, null);
    LOG.info("Route {} ({} of source {}) verified: {}", route.id(), route.layer(), route.sourceId(), status);
  }

  private String passed(SourceRoute route) {
    if (!"PENDING".equals(route.status()) && !"BROKEN".equals(route.status())) return route.status();
    if (route.onboardedAt() != null) return "ACTIVE";
    Source s = sources.get(route.sourceId());
    // a feed has no OpenAlex pass behind it: the rollout's one-read pass onboards a journal that is not onboarded yet
    if ("FEED".equals(route.layer())) return s != null && s.onboardedAt() != null ? "ACTIVE" : "VERIFIED";
    return s != null && s.onboardedAt() == null && s.openalexId() != null ? "ACTIVE" : "VERIFIED";
  }

  /** Null when the route works, else why not. */
  private @Nullable String check(SourceRoute route) {
    JsonNode cfg = FinderJson.mapper().readTree(route.config());
    return switch (route.layer()) {
      case "OAI" -> oai(cfg);
      case "MAGTECH" -> magtech(cfg);
      case "FEED" -> feed(route, cfg);
      case "EUROPEPMC" -> {
        List<String> issns = EuropePmcLayer.issns(route);
        if (issns.isEmpty()) yield "no issns in the route config";
        yield europePmc.hasJournal(issns) ? null : "Europe PMC has no records for the ISSNs " + issns;
      }
      default -> "no verification for routes of the layer " + route.layer();
    };
  }

  private @Nullable String oai(JsonNode cfg) {
    String base = text(cfg, "base");
    if (base == null) return "no base URL in the route config";
    URI uri = URI.create(base);
    oaiLayer.polite(uri);
    oai.identify(uri);
    String set = text(cfg, "set");
    if (set == null) return null;
    return oai.listSets(uri).contains(set) ? null : "set " + set + " is not offered by " + base;
  }

  private @Nullable String magtech(JsonNode cfg) {
    String site = text(cfg, "site");
    String issn = text(cfg, "issn");
    if (site == null || issn == null) return "site and issn are needed in the route config";
    URI feed = MagtechLayer.feed(site, issn, false);
    return magtech.feed(feed).isEmpty() ? "the feed " + feed + " has no items" : null;
  }

  private @Nullable String feed(SourceRoute route, JsonNode cfg) {
    String url = text(cfg, "url");
    if (url == null) return "no url in the route config";
    JsonNode scope = cfg.path("scope");
    if (!scope.isMissingNode() && !scope.isNull() && !"journal".equals(scope.asString())) {
      return "publisher-wide feeds come later";
    }
    URI uri;
    try {
      uri = URI.create(url);
    } catch (IllegalArgumentException e) {
      return "url is not a URL: " + url;
    }
    Feed feed;
    try {
      feed = FeedParser.parse(FeedFetch.get(http, uri, Map.of()).body(), uri);
    } catch (CrawlRefused e) {
      if (e.reason() == CrawlRefused.Reason.ROBOTS_UNAVAILABLE) throw e; // retryable: the task is deferred
      if (e.reason() == CrawlRefused.Reason.SEARCH_OPT_OUT) routes.setOptOut(route.id(), "search=no");
      return e.getMessage();
    }
    if (feed.items().isEmpty()) return "the feed has no items";
    if (!sources.hasWorks(route.sourceId())) return null; // nothing to compare with yet
    List<FeedItem> sample = feed.items().subList(0, Math.min(FEED_SAMPLE, feed.items().size()));
    Set<String> keys = new HashSet<>();
    for (String t : works.recentTitles(route.sourceId(), 200)) {
      String k = TitleKey.of(t);
      if (k != null) keys.add(k);
    }
    int matches = 0;
    for (FeedItem item : sample) {
      if (belongs(item, route.sourceId(), keys)) matches++;
    }
    int needed = sample.size() < FEED_SAMPLE ? (sample.size() + 2) / 3 : 1;
    return matches >= needed ? null : "items do not belong to this journal";
  }

  /** True when the item is a work of the journal: by DOI, by its page URL (within the journal), or by title key. */
  private boolean belongs(FeedItem item, long sourceId, Set<String> titleKeys) {
    List<Identifier> ids = new ArrayList<>();
    Identifier doi = IdScheme.id(IdScheme.DOI, item.doi());
    if (doi != null) ids.add(doi);
    Identifier page = item.link() == null ? null : IdScheme.id(IdScheme.URL, item.link().toString());
    if (page != null) ids.add(page);
    if (!ids.isEmpty() && !identifiers.findWorkIdsInSource(ids, sourceId).isEmpty()) return true;
    if (item.doi() != null) {
      Work w = works.findByDoi(item.doi());
      if (w != null && w.sourceId() != null && w.sourceId() == sourceId) return true;
    }
    String key = TitleKey.of(item.title());
    return key != null && titleKeys.contains(key);
  }

  private static @Nullable String text(JsonNode n, String field) {
    JsonNode v = n.path(field);
    if (v.isMissingNode() || v.isNull()) return null;
    String s = v.asString().strip();
    return s.isEmpty() ? null : s;
  }
}

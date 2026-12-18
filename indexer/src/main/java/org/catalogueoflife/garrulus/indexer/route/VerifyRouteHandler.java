package org.catalogueoflife.garrulus.indexer.route;

import java.io.IOException;
import java.net.URI;
import java.time.Clock;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.catalogueoflife.garrulus.finder.api.FinderJson;
import org.catalogueoflife.garrulus.indexer.harvest.HarvestOutage;
import org.catalogueoflife.garrulus.indexer.http.CrawlRefused;
import org.catalogueoflife.garrulus.indexer.http.HttpProblem;
import org.catalogueoflife.garrulus.indexer.http.PoliteHttp;
import org.catalogueoflife.garrulus.indexer.layer.blr.ZenodoClient;
import org.catalogueoflife.garrulus.indexer.layer.datacite.DataCiteClient;
import org.catalogueoflife.garrulus.indexer.layer.datacite.DataCiteLayer;
import org.catalogueoflife.garrulus.indexer.layer.datacite.DataCiteRecords;
import org.catalogueoflife.garrulus.indexer.layer.europepmc.EuropePmcLayer;
import org.catalogueoflife.garrulus.indexer.layer.europepmc.EuropePmcSearchClient;
import org.catalogueoflife.garrulus.indexer.layer.feed.Feed;
import org.catalogueoflife.garrulus.indexer.layer.feed.FeedCheck;
import org.catalogueoflife.garrulus.indexer.layer.feed.FeedItem;
import org.catalogueoflife.garrulus.indexer.layer.feed.FeedLayer;
import org.catalogueoflife.garrulus.indexer.layer.feed.FeedPlacement;
import org.catalogueoflife.garrulus.indexer.layer.html.HtmlLayer;
import org.catalogueoflife.garrulus.indexer.layer.html.sites.ZobodatAdapter;
import org.catalogueoflife.garrulus.indexer.layer.jstage.JStageClient;
import org.catalogueoflife.garrulus.indexer.layer.jstage.JStageLayer;
import org.catalogueoflife.garrulus.indexer.layer.magtech.MagtechClient;
import org.catalogueoflife.garrulus.indexer.layer.magtech.MagtechLayer;
import org.catalogueoflife.garrulus.indexer.layer.oai.OaiLayer;
import org.catalogueoflife.garrulus.indexer.layer.oai.OaiPmhClient;
import org.catalogueoflife.garrulus.indexer.layer.zenodo.ZenodoRecords;
import org.catalogueoflife.garrulus.indexer.task.ServiceOutageException;
import org.catalogueoflife.garrulus.indexer.task.TaskHandler;
import org.catalogueoflife.garrulus.store.html.HtmlRoute;
import org.catalogueoflife.garrulus.store.html.HtmlStateMapper;
import org.catalogueoflife.garrulus.store.ident.WorkIdentifierMapper;
import org.catalogueoflife.garrulus.store.route.SourceRoute;
import org.catalogueoflife.garrulus.store.route.SourceRouteMapper;
import org.catalogueoflife.garrulus.store.source.JournalTitleKey;
import org.catalogueoflife.garrulus.store.source.Source;
import org.catalogueoflife.garrulus.store.source.SourceMapper;
import org.catalogueoflife.garrulus.store.task.Task;
import org.catalogueoflife.garrulus.store.task.TaskPriority;
import org.catalogueoflife.garrulus.store.task.TaskQueue;
import org.catalogueoflife.garrulus.store.work.WorkMapper;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;

/**
 * {@code VERIFY_ROUTE}, payload {@code {"routeId":n}}: checks that a route answers before it is harvested.
 *
 * <ul>
 *   <li>{@code OAI}: {@code Identify} answers, and the route's set (if any) has a record ({@code ListIdentifiers}, one
 *       request) or, when it has none or the request is refused, is among {@code ListSets}.</li>
 *   <li>{@code MAGTECH}: the current-issue feed parses as RSS with at least one item.</li>
 *   <li>{@code EUROPEPMC}: Europe PMC has records for one of the route's ISSNs.</li>
 *   <li>{@code ZENODO}: the route names a {@code community} (a valid slug that exists: {@code
 *       /api/communities/<id>/records} answers, not 404) and/or a {@code journalTitle}; a community alone needs one
 *       article record, a title route one article of that journal on the first page (the title query also finds
 *       other journals' titles).</li>
 *   <li>{@code DATACITE}: the route names a {@code prefix} or a {@code client}, and the first page of its DOIs (any
 *       date, through the route's {@code query}) holds at least one record of the route's {@code types} (and on its
 *       {@code urlHost}). A {@code urlHost} route is judged on the first 1000 records in creation order only: a
 *       journal whose records come later fails, and an admin activates the route by hand.</li>
 *   <li>{@code JSTAGE}: the route names a valid {@code cdjournal} and J-STAGE lists at least one article of it over
 *       all years. An error answer (HTTP 200 with {@code ERR_001}, an unknown code) fails with its message.</li>
 *   <li>{@code FEED}: the feed ({@code url} in the config, {@code scope} {@code journal}, or {@code multi} for a
 *       publisher feed without a journal, see below) is read through the
 *       crawling policy, parses, and has at least one item; {@link FeedCheck} then says whether it belongs to the
 *       journal. {@code YES} passes; {@code NO} fails; {@code NO_EVIDENCE} fails for a journal that has works (as
 *       before: the items match none of them) and passes for one without works (nothing to compare with yet), but
 *       only for an admin's route: a route found by a registration or by discovery passes on {@code YES} alone. A
 *       publisher feed of several journals ({@link FeedCheck#multiJournal}) fails whatever it says of this one.
 *       A refusal of robots.txt or a {@code search=no} opt-out marks the route BROKEN (the opt-out is also recorded on
 *       it); a robots.txt that cannot be read defers the task like an outage.</li>
 *   <li>{@code HTML}: the route's site adapter exists, its listing shows issues and the newest issue yields entries
 *       that meet the adapter's expectations ({@link HtmlLayer#verify}, a dry visit: nothing is stored). Refusals of
 *       the crawling policy are judged as for a feed. A pass also resets the route's {@code html_route} state (listing
 *       count and failed visits), so that an admin's verification revives a route whose listing legitimately shrank.</li>
 * </ul>
 *
 * A publisher feed ({@code "scope":"multi"}, a route without a journal) passes when at least one of its first 20 items
 * is placed on a followed journal ({@link FeedPlacement}), else it is BROKEN "no item belongs to a followed journal";
 * several journals in it are what it is for. A pass makes it ACTIVE at once. A {@code multi} config on a journal's
 * route is BROKEN ("a publisher feed belongs to no journal"), without a request.
 *
 * <p>A pass sets {@code verified_at} and clears the route's {@code opt_out} (the site was read without a refusal). A
 * PENDING or BROKEN route then becomes ACTIVE when it was onboarded before, or when its journal has an OpenAlex id
 * and is not onboarded yet (the journal's own onboarding covers the 120 days); otherwise VERIFIED, and the nightly
 * rollout gives it its onboarding pass (a ZOBODAT route always is VERIFIED: its pass ends with its backfill). A feed route is ACTIVE only when its
 * journal is onboarded, else VERIFIED. A VERIFIED, ACTIVE or PAUSED route keeps
 * its status. A failure, an unusable config included, marks the route BROKEN with the reason. A service that is down
 * defers the task without using an attempt and leaves the route as it is.
 */
@Component
public class VerifyRouteHandler implements TaskHandler {

  public static final String TYPE = "VERIFY_ROUTE";
  private static final Logger LOG = LoggerFactory.getLogger(VerifyRouteHandler.class);

  private final PoliteHttp http;
  private final FeedCheck feedCheck;
  private final OaiPmhClient oai;
  private final MagtechClient magtech;
  private final EuropePmcSearchClient europePmc;
  private final ZenodoClient zenodo;
  private final DataCiteClient dataCite;
  private final JStageClient jstage;
  private final HtmlLayer htmlLayer;
  private final HtmlStateMapper htmlState;
  private final SourceRouteMapper routes;
  private final SourceMapper sources;
  private final OaiLayer oaiLayer;
  private final HarvestOutage outage;
  private final TaskQueue queue;
  private final Clock clock;
  private final Environment env;

  public VerifyRouteHandler(PoliteHttp http, SourceRouteMapper routes, SourceMapper sources, OaiLayer oaiLayer,
      HarvestOutage outage, TaskQueue queue, Clock clock, Environment env, WorkMapper works, WorkIdentifierMapper identifiers,
      HtmlLayer htmlLayer, HtmlStateMapper htmlState,
      @Value("${garrulus.europepmc.base-url:https://www.ebi.ac.uk/europepmc/webservices}") String europePmcUrl,
      @Value("${garrulus.zenodo.base-url:https://zenodo.org}") String zenodoUrl,
      @Value("${garrulus.datacite.base-url:https://api.datacite.org}") String dataCiteUrl,
      @Value("${garrulus.jstage.base-url:https://api.jstage.jst.go.jp}") String jstageUrl) {
    this.http = http;
    this.feedCheck = new FeedCheck(works, identifiers);
    this.oai = new OaiPmhClient(http);
    this.magtech = new MagtechClient(http);
    this.europePmc = new EuropePmcSearchClient(http, europePmcUrl);
    this.zenodo = new ZenodoClient(http, zenodoUrl);
    this.dataCite = new DataCiteClient(http, dataCiteUrl);
    this.jstage = new JStageClient(http, jstageUrl);
    this.htmlLayer = htmlLayer;
    this.htmlState = htmlState;
    this.routes = routes;
    this.sources = sources;
    this.oaiLayer = oaiLayer;
    this.outage = outage;
    this.queue = queue;
    this.clock = clock;
    this.env = env;
  }

  @Override
  public String type() {
    return TYPE;
  }

  /** Queues the verification of a route (key {@code verify-route:<routeId>}). */
  public static void enqueue(TaskQueue queue, long routeId, TaskPriority priority) {
    queue.enqueue(TYPE, "{\"routeId\":" + routeId + "}", priority, "verify-route:" + routeId);
  }

  /** Route origins whose routes are fetched only once their journal is followed (FOLLOWED). */
  static final Set<String> FOUND = Set.of("REGISTERED", "DISCOVERED");

  /** True for a FOLLOWED source: the only ones whose found routes are verified and harvested. */
  public static boolean followed(@Nullable Source s) {
    return s != null && "FOLLOWED".equals(s.tier());
  }

  /**
   * Enqueues {@code VERIFY_ROUTE} for every PENDING route of a source that was just promoted to FOLLOWED: the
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
    queue.enqueue("ONBOARD_SOURCE", "{\"sourceId\":" + owner.id() + "}", TaskPriority.BACKGROUND, "onboard:" + owner.id());
  }

  @Override
  public void handle(Task task) {
    long routeId = FinderJson.mapper().readTree(task.payload()).path("routeId").asLong(0);
    SourceRoute route = routeId == 0 ? null : routes.get(routeId);
    if (route == null) {
      LOG.warn("{}: no route {}; nothing to verify", TYPE, routeId);
      return;
    }
    // a publisher feed (scope multi) has no journal: no owner to be ceased, followed or onboarded
    Source owner = route.sourceId() == null ? null : sources.get(route.sourceId());
    if (owner != null && "CEASED".equals(owner.publicationStatus())) {
      LOG.info("{}: route {} of source {} is not verified: the journal has ceased publication", TYPE, route.id(),
          route.sourceId());
      return;
    }
    if (route.sourceId() != null && FOUND.contains(route.origin()) && !followed(owner)) {
      // nothing a user registered or discovery found is fetched before an admin promotes the journal
      LOG.info("{}: route {} ({}) of source {} waits until the journal is promoted", TYPE, route.id(), route.origin(),
          route.sourceId());
      return;
    }
    if (layerOff(route.layer())) {
      // a switched-off layer sends nothing (its service may be unchecked, e.g. J-STAGE's terms): the route stays as it
      // is; "Verify again" after switching the layer on
      LOG.info("{}: route {} ({} of source {}) is not verified: the layer is switched off ({})", TYPE, route.id(),
          route.layer(), route.sourceId(), org.catalogueoflife.garrulus.store.work.Layer.valueOf(route.layer())
              .enabledProperty());
      return;
    }
    String reason;
    try {
      reason = check(route);
    } catch (RuntimeException e) {
      // an adapter whose site switch is off (ZOBODAT) is no failure: the task waits, the route stays as it is
      if (e instanceof ServiceOutageException) throw e;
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
    if ("HTML".equals(route.layer())) resetHtmlState(route.id());
    String status = passed(route);
    if (!status.equals(route.status()) || route.lastError() != null) routes.setStatus(route.id(), status, null);
    LOG.info("Route {} ({} of source {}) verified: {}", route.id(), route.layer(), route.sourceId(), status);
  }

  /**
   * A passing verification of an HTML route revives it: the listing count the visits are held to is forgotten (the
   * site's listing may have legitimately shrunk, which is what made the route fail) and the failure count starts again.
   * The last visit and the last new issue stay.
   */
  private void resetHtmlState(long routeId) {
    HtmlRoute state = htmlState.route(routeId);
    if (state == null || (state.listingCount() == null && state.failedVisits() == 0)) return;
    htmlState.upsertRoute(new HtmlRoute(routeId, null, state.lastVisit(), state.lastNewIssue(), 0));
  }

  private boolean layerOff(String layer) {
    try {
      return !env.getProperty(org.catalogueoflife.garrulus.store.work.Layer.valueOf(layer).enabledProperty(),
          Boolean.class, true);
    } catch (IllegalArgumentException e) {
      return false; // not a layer: the check says so
    }
  }

  private String passed(SourceRoute route) {
    if (!"PENDING".equals(route.status()) && !"BROKEN".equals(route.status())) return route.status();
    // a publisher feed has no journal to onboard and no history to read: it is harvested from now on
    if (route.sourceId() == null) return "ACTIVE";
    if (route.onboardedAt() != null) return "ACTIVE";
    Source s = sources.get(route.sourceId());
    // a feed has no OpenAlex pass behind it: the rollout's one-read pass onboards a journal that is not onboarded yet
    if ("FEED".equals(route.layer())) return s != null && s.onboardedAt() != null ? "ACTIVE" : "VERIFIED";
    // a ZOBODAT route is onboarded by its own pass whatever OpenAlex has: that pass's end backfills it from the first year
    if (ZobodatAdapter.isRoute(route)) return "VERIFIED";
    return s != null && s.onboardedAt() == null && s.openalexId() != null ? "ACTIVE" : "VERIFIED";
  }

  /** Null when the route works, else why not. */
  private @Nullable String check(SourceRoute route) {
    JsonNode cfg = FinderJson.mapper().readTree(route.config());
    return switch (route.layer()) {
      case "OAI" -> oai(cfg);
      case "MAGTECH" -> magtech(cfg);
      case "FEED" -> feed(route, cfg);
      case "ZENODO" -> zenodo(cfg);
      case "DATACITE" -> dataCite(cfg);
      case "JSTAGE" -> jstage(cfg);
      case "HTML" -> html(route);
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
    try {
      OaiLayer.sourceFilter(cfg);
    } catch (java.util.regex.PatternSyntaxException e) {
      return "sourceFilter is not a valid regular expression";
    }
    if (text(cfg, "sourceFilter") != null && "jats".equals(text(cfg, "prefix"))) {
      return "sourceFilter needs prefix oai_dc"; // JATS records carry no dc:source: it would drop everything
    }
    URI uri = URI.create(base);
    oaiLayer.polite(uri);
    oai.identify(uri);
    String set = text(cfg, "set");
    if (set == null) return null;
    String prefix = text(cfg, "prefix");
    try {
      if (oai.setHasRecords(uri, set, prefix == null ? "oai_dc" : prefix)) return null;
    } catch (HttpProblem e) {
      if (e.retryable()) throw e;
      // a repository that refuses ListIdentifiers: the list of sets decides
    }
    return oai.listSets(uri).contains(set) ? null : "set " + set + " is not offered by " + base;
  }

  private @Nullable String magtech(JsonNode cfg) {
    String site = text(cfg, "site");
    String issn = text(cfg, "issn");
    if (site == null || issn == null) return "site and issn are needed in the route config";
    URI feed = MagtechLayer.feed(site, issn, false);
    return magtech.feed(feed).isEmpty() ? "the feed " + feed + " has no items" : null;
  }

  private @Nullable String zenodo(JsonNode cfg) {
    String community = text(cfg, "community");
    String journalTitle = text(cfg, "journalTitle");
    if (community == null && journalTitle == null) return "community or journalTitle is needed in the route config";
    if (community != null && !ZenodoClient.validCommunity(community)) return "invalid Zenodo community " + community;
    // an unknown community must never reach a records query: Zenodo ignores it there and answers every record
    if (community != null && !zenodo.communityExists(community)) return "Zenodo community " + community + " does not exist";
    if (journalTitle == null) {
      return zenodo.articleCount(community, null) > 0 ? null : "Zenodo has no article records for this route";
    }
    // a title query is a phrase match: the route needs articles of its own journal
    String key = JournalTitleKey.of(journalTitle);
    for (JsonNode r : zenodo.sample(community, journalTitle)) {
      if (ZenodoRecords.ofJournal(r, key)) return null;
    }
    return "no articles of this journal on Zenodo";
  }

  /** Records of the first page read for a route that shares its prefix between journals (the largest page DataCite gives). */
  private static final int VERIFY_SIZE = 1000;

  private @Nullable String dataCite(JsonNode cfg) {
    String problem = DataCiteLayer.problem(cfg);
    if (problem != null) return problem;
    String urlHost = text(cfg, "urlHost");
    java.util.Set<String> types = DataCiteRecords.types(cfg);
    // any date: the first page in DataCite's cursor order, through the route's own query
    DataCiteClient.DataCitePage page;
    try {
      page = dataCite.page(text(cfg, "prefix"), text(cfg, "client"), text(cfg, "query"), null, null,
          DataCiteClient.FIRST_CURSOR, urlHost == null ? DataCiteClient.PAGE_SIZE : VERIFY_SIZE);
    } catch (DataCiteClient.RefusedLink e) {
      return e.getMessage();
    }
    for (JsonNode r : page.records()) {
      if (DataCiteRecords.toHarvested(r, 0L, types, urlHost, false) != null) return null;
    }
    return "DataCite has no matching records for this route";
  }

  private @Nullable String jstage(JsonNode cfg) {
    String problem = JStageLayer.problem(cfg);
    if (problem != null) return problem;
    String cdjournal = text(cfg, "cdjournal");
    JStageClient.JStagePage page;
    try {
      page = jstage.search(cdjournal, 0, 1, 1); // any year: one entry is enough
    } catch (JStageClient.JStageError e) {
      return "unknown J-STAGE journal code " + cdjournal; // J-STAGE answers an unknown code with 200 and ERR_001
    }
    return page.entries().isEmpty() ? "J-STAGE has no articles for the journal code " + cdjournal : null;
  }

  /**
   * A dry visit of the site by its adapter ({@link HtmlLayer#verify}); nothing is stored. A refusal of the crawling
   * policy is judged as for a feed: a disallow or {@code search=no} fails the route (the opt-out is recorded), an
   * unreadable robots.txt defers the task.
   */
  private @Nullable String html(SourceRoute route) {
    try {
      return htmlLayer.verify(route);
    } catch (CrawlRefused e) {
      if (e.reason() == CrawlRefused.Reason.ROBOTS_UNAVAILABLE) throw e; // retryable: the task is deferred
      if (e.reason() == CrawlRefused.Reason.SEARCH_OPT_OUT) routes.setOptOut(route.id(), "search=no");
      return e.getMessage();
    } catch (IOException e) {
      return e.getMessage() != null ? e.getMessage() : e.toString();
    }
  }

  private @Nullable String feed(SourceRoute route, JsonNode cfg) {
    String url = text(cfg, "url");
    if (url == null) return "no url in the route config";
    String scope = text(cfg, "scope");
    boolean multi = "multi".equals(scope);
    if (multi && route.sourceId() != null) return FeedLayer.PUBLISHER_WITH_JOURNAL;
    if (scope != null && !"journal".equals(scope) && !multi) return "unknown feed scope: " + scope;
    URI uri;
    try {
      uri = URI.create(url);
    } catch (IllegalArgumentException e) {
      return "url is not a URL: " + url;
    }
    Feed feed;
    try {
      feed = FeedCheck.read(http, uri);
    } catch (CrawlRefused e) {
      if (e.reason() == CrawlRefused.Reason.ROBOTS_UNAVAILABLE) throw e; // retryable: the task is deferred
      if (e.reason() == CrawlRefused.Reason.SEARCH_OPT_OUT) routes.setOptOut(route.id(), "search=no");
      return e.getMessage();
    }
    if (feed.items().isEmpty()) return "the feed has no items";
    if (multi) return publisher(feed);
    // a publisher feed of several journals is never a journal's route, whatever its items say about this one
    if (FeedCheck.multiJournal(feed.items())) return "a publisher feed of several journals";
    FeedCheck.Belongs belongs = feedCheck.belongs(feed, sources.get(route.sourceId()));
    // a found route (a registration's hint, discovery) needs positive evidence: no one has looked at it yet
    if (FOUND.contains(route.origin())) {
      return belongs == FeedCheck.Belongs.YES ? null : "items do not belong to this journal";
    }
    // a journal with works keeps the item rule (no evidence is a failure); without works only a foreign feed fails
    return FeedCheck.passes(belongs, sources.hasWorks(route.sourceId())) ? null : "items do not belong to this journal";
  }

  /** How many items of the feed, in feed order, a publisher feed is judged on. */
  private static final int PUBLISHER_SAMPLE = 20;

  /** A publisher feed belongs to no journal: it passes when one of its first items is placed on a followed journal. */
  private @Nullable String publisher(Feed feed) {
    FeedPlacement placement = FeedPlacement.forRun(sources);
    for (FeedItem item : feed.items().subList(0, Math.min(PUBLISHER_SAMPLE, feed.items().size()))) {
      if (placement.place(item) instanceof FeedPlacement.Placed) return null;
    }
    return "no item belongs to a followed journal";
  }

  private static @Nullable String text(JsonNode n, String field) {
    JsonNode v = n.path(field);
    if (v.isMissingNode() || v.isNull()) return null;
    String s = v.asString().strip();
    return s.isEmpty() ? null : s;
  }
}

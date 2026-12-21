package org.catalogueoflife.garrulus.web.api;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.catalogueoflife.garrulus.store.net.PublicHost;
import org.catalogueoflife.garrulus.store.route.AdminRouteRow;
import org.catalogueoflife.garrulus.store.route.SourceRoute;
import org.catalogueoflife.garrulus.store.route.SourceRouteMapper;
import org.catalogueoflife.garrulus.store.source.Source;
import org.catalogueoflife.garrulus.store.source.SourceMapper;
import org.catalogueoflife.garrulus.store.task.TaskPriority;
import org.catalogueoflife.garrulus.store.task.TaskQueue;
import org.catalogueoflife.garrulus.web.auth.AdminOrcids;
import org.jspecify.annotations.Nullable;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.annotation.Conditional;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * The harvest routes of a journal (admin token or admin session, {@link AdminAccess}; not mapped without either way
 * configured).
 * The web app makes no outbound call: a new route is stored PENDING with origin ADMIN and the indexer's
 * {@code VERIFY_ROUTE} checks it. The URL in its config must be http(s) on a public host ({@link RouteConfigCheck}),
 * else 400. PATCH pauses a route or makes it ACTIVE; ACTIVE is an admin override that skips {@code VERIFY_ROUTE} (also
 * for a PENDING or BROKEN route): the route is harvested from the next night on as it is. {@code /verify} queues
 * {@code VERIFY_ROUTE} again (a BROKEN route that passes is revived). {@code GET /api/admin/routes} lists the routes
 * of all journals. A publisher feed (a {@code FEED} route of scope {@code multi}, no journal) is added at
 * {@code POST /api/admin/routes} and paused, activated and verified by its id at {@code /api/admin/routes/{routeId}}.
 * DELETE removes a route for good (204); a deleted SEED, DISCOVERED or REGISTERED route may be added again by the path
 * that found it (seeding, discovery, the Europe PMC probe, OAI beacons, candidate hints, the ZOBODAT job), while a
 * PAUSED one stays out.
 */
@RestController
@Conditional(AdminAccessConfigured.class)
public class AdminRouteController {

  private static final Set<String> LAYERS = RouteConfigCheck.LAYERS;
  private static final Set<String> SETTABLE = Set.of("PAUSED", "ACTIVE");
  private static final Set<String> STATUSES = Set.of("PENDING", "VERIFIED", "ACTIVE", "PAUSED", "BROKEN");
  /** The statuses of a route a journal can still be onboarded through. */
  private static final Set<String> USABLE = Set.of("PENDING", "VERIFIED", "ACTIVE");
  static final int MAX_LIMIT = 500;
  private static final ObjectMapper JSON = new ObjectMapper();

  public record RouteView(long id, String layer, JsonNode config, String status, String origin,
      @Nullable Instant verifiedAt, @Nullable Instant lastOk, @Nullable String lastError,
      @Nullable Instant onboardedAt, @Nullable Instant backfilledAt, Instant created,
      @Nullable String optOut) {
    static RouteView of(SourceRoute r) {
      return new RouteView(r.id(), r.layer(), JSON.readTree(r.config()), r.status(), r.origin(), r.verifiedAt(),
          r.lastOk(), r.lastError(), r.onboardedAt(), r.backfilledAt(), r.created(), r.optOut());
    }
  }

  /**
   * A route of the list of all routes, with its journal's id, title, tier, active flag and publication status (all null
   * for a publisher feed, which has no journal).
   */
  public record RouteListView(long id, @Nullable Long sourceId, @Nullable String sourceTitle,
      @Nullable String sourceTier, @Nullable Boolean sourceActive, @Nullable String sourcePublicationStatus,
      String layer, JsonNode config, String status, String origin,
      @Nullable Instant verifiedAt, @Nullable Instant lastOk, @Nullable String lastError,
      @Nullable Instant onboardedAt, @Nullable Instant backfilledAt, Instant created,
      @Nullable String optOut) {
    static RouteListView of(AdminRouteRow r) {
      return new RouteListView(r.id(), r.sourceId(), r.sourceTitle(), r.sourceTier(), r.sourceActive(),
          r.sourcePublicationStatus(), r.layer(), JSON.readTree(r.config()), r.status(), r.origin(), r.verifiedAt(),
          r.lastOk(), r.lastError(), r.onboardedAt(), r.backfilledAt(), r.created(), r.optOut());
    }
  }

  /** The total of the filter and one page, newest route first. */
  public record RoutePage(long total, List<RouteListView> items) {}

  public record AddRequest(@Nullable String layer, @Nullable JsonNode config) {}

  public record PatchRequest(@Nullable String status) {}

  private final SourceMapper sources;
  private final SourceRouteMapper routes;
  private final TaskQueue queue;
  private final AdminAccess access;
  private final RouteConfigCheck configCheck;
  private final TransactionTemplate tx;

  public AdminRouteController(SourceMapper sources, SourceRouteMapper routes, TaskQueue queue,
      AdminAccess access, ObjectProvider<PublicHost.Resolver> resolver, PlatformTransactionManager txManager) {
    this.tx = new TransactionTemplate(txManager);
    this.configCheck = new RouteConfigCheck(resolver.getIfAvailable(() -> PublicHost.DNS));
    this.sources = sources;
    this.routes = routes;
    this.queue = queue;
    this.access = access;
  }

  @GetMapping("/api/admin/routes")
  public RoutePage listAll(
      @RequestHeader(name = AdminOrcids.TOKEN_HEADER, required = false) @Nullable String given,
      @RequestParam(required = false) @Nullable String layer,
      @RequestParam(required = false) @Nullable String status,
      @RequestParam(required = false) @Nullable String q,
      @RequestParam(defaultValue = "100") int limit,
      @RequestParam(defaultValue = "0") int offset) {
    access.check(given);
    if (layer != null && !LAYERS.contains(layer)) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "layer must be one of " + LAYERS);
    }
    if (status != null && !STATUSES.contains(status)) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "status must be one of " + STATUSES);
    }
    if (limit < 1 || limit > MAX_LIMIT || offset < 0) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "limit must be 1.." + MAX_LIMIT + ", offset >= 0");
    }
    String query = q == null || q.isBlank() ? null : q.strip();
    return new RoutePage(routes.adminCount(layer, status, query),
        routes.adminList(layer, status, query, limit, offset).stream().map(RouteListView::of).toList());
  }

  @GetMapping("/api/admin/sources/{id}/routes")
  public List<RouteView> list(
      @RequestHeader(name = AdminOrcids.TOKEN_HEADER, required = false) @Nullable String given, @PathVariable long id) {
    access.check(given);
    requireSource(id);
    return routes.forSource(id).stream().map(RouteView::of).toList();
  }

  @PostMapping("/api/admin/sources/{id}/routes")
  public ResponseEntity<Map<String, Object>> add(
      @RequestHeader(name = AdminOrcids.TOKEN_HEADER, required = false) @Nullable String given, @PathVariable long id,
      @RequestBody AddRequest req) {
    access.check(given);
    String problem = configCheck.routeProblem(req.layer(), req.config());
    if (problem != null) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, problem);
    requireSource(id);
    // a URL a publisher feed reads is not also this journal's feed: its items would be stored twice
    JsonNode config = stripped(req.layer(), req.config());
    SourceRoute held = urlHeld(req.layer(), config);
    if (held != null && held.sourceId() == null) return conflict(held);
    Long routeId = routes.insertIfAbsent(new SourceRoute(0, id, req.layer(), config.toString(), "PENDING",
        "ADMIN", null, null, null, null, null, null));
    if (routeId == null) {
      throw new ResponseStatusException(HttpStatus.CONFLICT, "the source has this route already");
    }
    queueVerify(routeId);
    return ResponseEntity.accepted().body(Map.of("id", routeId));
  }

  /**
   * Adds a publisher feed: a {@code FEED} route of scope {@code multi} that belongs to no journal (the indexer places
   * each item on its journal). PENDING, origin ADMIN, checked by {@code VERIFY_ROUTE}. 409 when any {@code FEED} route,
   * a journal's or a publisher's, reads this URL already.
   */
  @PostMapping("/api/admin/routes")
  public ResponseEntity<Map<String, Object>> addPublisherFeed(
      @RequestHeader(name = AdminOrcids.TOKEN_HEADER, required = false) @Nullable String given,
      @RequestBody AddRequest req) {
    access.check(given);
    String problem = configCheck.publisherFeedProblem(req.layer(), req.config());
    if (problem != null) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, problem);
    JsonNode config = stripped(req.layer(), req.config());
    SourceRoute held = urlHeld(req.layer(), config);
    if (held != null) return conflict(held);
    long routeId;
    try {
      routeId = routes.insertPublisherFeed(config.toString(), "ADMIN");
    } catch (DuplicateKeyException e) { // a parallel request won: the unique index on the URL
      SourceRoute won = urlHeld(req.layer(), config);
      if (won == null) throw e;
      return conflict(won);
    }
    queueVerify(routeId);
    return ResponseEntity.accepted().body(Map.of("id", routeId));
  }

  @PatchMapping("/api/admin/sources/{id}/routes/{routeId}")
  public RouteView patch(
      @RequestHeader(name = AdminOrcids.TOKEN_HEADER, required = false) @Nullable String given, @PathVariable long id,
      @PathVariable long routeId, @RequestBody PatchRequest req) {
    access.check(given);
    return setStatus(routeId, id, req);
  }

  /** The same for any route by its id, also one that belongs to no journal. */
  @PatchMapping("/api/admin/routes/{routeId}")
  public RouteView patchRoute(
      @RequestHeader(name = AdminOrcids.TOKEN_HEADER, required = false) @Nullable String given,
      @PathVariable long routeId, @RequestBody PatchRequest req) {
    access.check(given);
    return setStatus(routeId, null, req);
  }

  /** Queues {@code VERIFY_ROUTE} for the route again (202 with the task id); the indexer decides what a pass means. */
  @PostMapping("/api/admin/sources/{id}/routes/{routeId}/verify")
  @ResponseStatus(HttpStatus.ACCEPTED)
  public Map<String, Long> verify(
      @RequestHeader(name = AdminOrcids.TOKEN_HEADER, required = false) @Nullable String given, @PathVariable long id,
      @PathVariable long routeId) {
    access.check(given);
    requireRoute(routeId, id);
    return Map.of("id", queueVerify(routeId));
  }

  /** The same for any route by its id, also one that belongs to no journal. */
  @PostMapping("/api/admin/routes/{routeId}/verify")
  @ResponseStatus(HttpStatus.ACCEPTED)
  public Map<String, Long> verifyRoute(
      @RequestHeader(name = AdminOrcids.TOKEN_HEADER, required = false) @Nullable String given,
      @PathVariable long routeId) {
    access.check(given);
    requireRoute(routeId, null);
    return Map.of("id", queueVerify(routeId));
  }

  /** Deletes the route of the journal (204); 404 for an unknown journal or route, or a route of another journal. */
  @DeleteMapping("/api/admin/sources/{id}/routes/{routeId}")
  public ResponseEntity<Void> delete(
      @RequestHeader(name = AdminOrcids.TOKEN_HEADER, required = false) @Nullable String given, @PathVariable long id,
      @PathVariable long routeId) {
    access.check(given);
    remove(routeId, id);
    return ResponseEntity.noContent().build();
  }

  /** The same for any route by its id, also one that belongs to no journal. */
  @DeleteMapping("/api/admin/routes/{routeId}")
  public ResponseEntity<Void> deleteRoute(
      @RequestHeader(name = AdminOrcids.TOKEN_HEADER, required = false) @Nullable String given,
      @PathVariable long routeId) {
    access.check(given);
    remove(routeId, null);
    return ResponseEntity.noContent().build();
  }

  /**
   * Deletes the route in one transaction. A followed, active, not ceased journal without an OpenAlex id that is not
   * onboarded and has no PENDING, VERIFIED or ACTIVE route left gets {@code ONBOARD_SOURCE} at once, as the indexer's
   * {@code VerifyRouteHandler} does when it marks such a journal's last usable route BROKEN (same task and dedup key).
   */
  private void remove(long routeId, @Nullable Long sourceId) {
    tx.executeWithoutResult(status -> {
      SourceRoute route = requireRoute(routeId, sourceId);
      routes.delete(routeId);
      if (route.sourceId() == null) return; // a publisher feed: no journal to onboard
      Source owner = sources.get(route.sourceId());
      if (owner == null || !"FOLLOWED".equals(owner.tier()) || owner.onboardedAt() != null
          || !Boolean.TRUE.equals(owner.active()) || "CEASED".equals(owner.publicationStatus())
          || (owner.openalexId() != null && !owner.openalexId().isBlank())) {
        return;
      }
      for (SourceRoute r : routes.forSource(owner.id())) {
        if (USABLE.contains(r.status())) return;
      }
      queue.enqueue("ONBOARD_SOURCE", "{\"sourceId\":" + owner.id() + "}", TaskPriority.BACKGROUND,
          "onboard:" + owner.id());
    });
  }

  /** The route, which must belong to the journal when one is named; 404 otherwise. */
  private SourceRoute requireRoute(long routeId, @Nullable Long sourceId) {
    SourceRoute route = routes.get(routeId);
    if (route == null || sourceId != null && !sourceId.equals(route.sourceId())) {
      throw new ResponseStatusException(HttpStatus.NOT_FOUND,
          sourceId == null ? "no route " + routeId : "no route " + routeId + " of source " + sourceId);
    }
    return route;
  }

  private RouteView setStatus(long routeId, @Nullable Long sourceId, PatchRequest req) {
    if (req.status() == null || !SETTABLE.contains(req.status())) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "status must be PAUSED or ACTIVE");
    }
    requireRoute(routeId, sourceId);
    routes.setStatus(routeId, req.status(), null);
    return RouteView.of(routes.get(routeId));
  }

  /** The indexer's VerifyRouteHandler: same type, payload and dedup key (a queued check is not doubled). */
  private long queueVerify(long routeId) {
    // a check already queued in the background (the ZOBODAT job, seeding) is raised to LIVE, not joined behind the backlog
    return queue.enqueueAtLeast("VERIFY_ROUTE", "{\"routeId\":" + routeId + "}", TaskPriority.LIVE, "verify-route:" + routeId);
  }

  /**
   * The config as it is stored: a {@code FEED} config's {@code url} and {@code scope} stripped (the checks and the
   * indexer read them stripped; the V17 CHECK and the URL lookups compare the stored text), other keys as given.
   */
  private static JsonNode stripped(String layer, JsonNode config) {
    if (!"FEED".equals(layer) || !(config instanceof ObjectNode o)) return config;
    ObjectNode copy = o.deepCopy();
    for (String key : List.of("url", "scope")) {
      JsonNode v = copy.get(key);
      if (v != null && v.isString()) copy.put(key, v.asString().strip());
    }
    return copy;
  }

  /** The first {@code FEED} route that reads the config's URL (a journal's or a publisher's), or null. */
  private @Nullable SourceRoute urlHeld(@Nullable String layer, @Nullable JsonNode config) {
    if (!"FEED".equals(layer) || config == null) return null;
    List<SourceRoute> held = routes.findFeedByUrl(config.path("url").asString());
    return held.isEmpty() ? null : held.getFirst();
  }

  private ResponseEntity<Map<String, Object>> conflict(SourceRoute held) {
    Map<String, Object> body = new LinkedHashMap<>();
    body.put("routeId", held.id());
    body.put("sourceId", held.sourceId());
    Source source = held.sourceId() == null ? null : sources.get(held.sourceId());
    body.put("sourceTitle", source == null ? null : source.title());
    return ResponseEntity.status(HttpStatus.CONFLICT).body(body);
  }

  private void requireSource(long id) {
    if (sources.get(id) == null) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "no source " + id);
  }
}

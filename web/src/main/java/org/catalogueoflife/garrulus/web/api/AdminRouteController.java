package org.catalogueoflife.garrulus.web.api;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.catalogueoflife.garrulus.store.net.PublicHost;
import org.catalogueoflife.garrulus.store.route.AdminRouteRow;
import org.catalogueoflife.garrulus.store.route.SourceRoute;
import org.catalogueoflife.garrulus.store.route.SourceRouteMapper;
import org.catalogueoflife.garrulus.store.source.SourceMapper;
import org.catalogueoflife.garrulus.store.task.TaskPriority;
import org.catalogueoflife.garrulus.store.task.TaskQueue;
import org.catalogueoflife.garrulus.web.auth.AdminOrcids;
import org.jspecify.annotations.Nullable;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.annotation.Conditional;
import org.springframework.http.HttpStatus;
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

/**
 * The harvest routes of a journal (admin token or admin session, {@link AdminAccess}; not mapped without either way
 * configured).
 * The web app makes no outbound call: a new route is stored PENDING with origin ADMIN and the indexer's
 * {@code VERIFY_ROUTE} checks it. The URL in its config must be http(s) on a public host ({@link RouteConfigCheck}),
 * else 400. PATCH pauses a route or makes it ACTIVE; ACTIVE is an admin override that skips {@code VERIFY_ROUTE} (also
 * for a PENDING or BROKEN route): the route is harvested from the next night on as it is. {@code /verify} queues
 * {@code VERIFY_ROUTE} again (a BROKEN route that passes is revived). {@code GET /api/admin/routes} lists the routes
 * of all journals.
 */
@RestController
@Conditional(AdminAccessConfigured.class)
public class AdminRouteController {

  private static final Set<String> LAYERS = Set.of("OAI", "MAGTECH", "EUROPEPMC");
  private static final Set<String> SETTABLE = Set.of("PAUSED", "ACTIVE");
  private static final Set<String> STATUSES = Set.of("PENDING", "VERIFIED", "ACTIVE", "PAUSED", "BROKEN");
  static final int MAX_LIMIT = 500;
  private static final ObjectMapper JSON = new ObjectMapper();

  public record RouteView(long id, String layer, JsonNode config, String status, String origin,
      @Nullable Instant verifiedAt, @Nullable Instant lastOk, @Nullable String lastError,
      @Nullable Instant onboardedAt, @Nullable Instant backfilledAt, Instant created) {
    static RouteView of(SourceRoute r) {
      return new RouteView(r.id(), r.layer(), JSON.readTree(r.config()), r.status(), r.origin(), r.verifiedAt(),
          r.lastOk(), r.lastError(), r.onboardedAt(), r.backfilledAt(), r.created());
    }
  }

  /** A route of the list of all routes, with its journal's id, title, tier, active flag and publication status. */
  public record RouteListView(long id, long sourceId, String sourceTitle, String sourceTier, boolean sourceActive,
      String sourcePublicationStatus, String layer, JsonNode config, String status, String origin,
      @Nullable Instant verifiedAt, @Nullable Instant lastOk, @Nullable String lastError,
      @Nullable Instant onboardedAt, @Nullable Instant backfilledAt, Instant created) {
    static RouteListView of(AdminRouteRow r) {
      return new RouteListView(r.id(), r.sourceId(), r.sourceTitle(), r.sourceTier(), r.sourceActive(),
          r.sourcePublicationStatus(), r.layer(), JSON.readTree(r.config()), r.status(), r.origin(), r.verifiedAt(),
          r.lastOk(), r.lastError(), r.onboardedAt(), r.backfilledAt(), r.created());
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

  public AdminRouteController(SourceMapper sources, SourceRouteMapper routes, TaskQueue queue,
      AdminAccess access, ObjectProvider<PublicHost.Resolver> resolver) {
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
  @ResponseStatus(HttpStatus.ACCEPTED)
  public Map<String, Long> add(
      @RequestHeader(name = AdminOrcids.TOKEN_HEADER, required = false) @Nullable String given, @PathVariable long id,
      @RequestBody AddRequest req) {
    access.check(given);
    if (req.layer() == null || !LAYERS.contains(req.layer())) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "layer must be one of " + LAYERS);
    }
    if (req.config() == null || !req.config().isObject()) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "config must be a JSON object");
    }
    String problem = configCheck.problem(req.layer(), req.config());
    if (problem != null) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, problem);
    requireSource(id);
    Long routeId = routes.insertIfAbsent(new SourceRoute(0, id, req.layer(), req.config().toString(), "PENDING",
        "ADMIN", null, null, null, null, null, null));
    if (routeId == null) {
      throw new ResponseStatusException(HttpStatus.CONFLICT, "the source has this route already");
    }
    // the indexer's VerifyRouteHandler: same type, payload and dedup key
    queue.enqueue("VERIFY_ROUTE", "{\"routeId\":" + routeId + "}", TaskPriority.LIVE, "verify-route:" + routeId);
    return Map.of("id", routeId);
  }

  @PatchMapping("/api/admin/sources/{id}/routes/{routeId}")
  public RouteView patch(
      @RequestHeader(name = AdminOrcids.TOKEN_HEADER, required = false) @Nullable String given, @PathVariable long id,
      @PathVariable long routeId, @RequestBody PatchRequest req) {
    access.check(given);
    if (req.status() == null || !SETTABLE.contains(req.status())) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "status must be PAUSED or ACTIVE");
    }
    SourceRoute route = routes.get(routeId);
    if (route == null || route.sourceId() != id) {
      throw new ResponseStatusException(HttpStatus.NOT_FOUND, "no route " + routeId + " of source " + id);
    }
    routes.setStatus(routeId, req.status(), null);
    return RouteView.of(routes.get(routeId));
  }

  /** Queues {@code VERIFY_ROUTE} for the route again (202 with the task id); the indexer decides what a pass means. */
  @PostMapping("/api/admin/sources/{id}/routes/{routeId}/verify")
  @ResponseStatus(HttpStatus.ACCEPTED)
  public Map<String, Long> verify(
      @RequestHeader(name = AdminOrcids.TOKEN_HEADER, required = false) @Nullable String given, @PathVariable long id,
      @PathVariable long routeId) {
    access.check(given);
    SourceRoute route = routes.get(routeId);
    if (route == null || route.sourceId() != id) {
      throw new ResponseStatusException(HttpStatus.NOT_FOUND, "no route " + routeId + " of source " + id);
    }
    // the indexer's VerifyRouteHandler: same type, payload and dedup key (a queued check is not doubled)
    return Map.of("id", queue.enqueue("VERIFY_ROUTE", "{\"routeId\":" + routeId + "}", TaskPriority.LIVE,
        "verify-route:" + routeId));
  }

  private void requireSource(long id) {
    if (sources.get(id) == null) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "no source " + id);
  }
}

package org.catalogueoflife.garrulus.web.api;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.catalogueoflife.garrulus.store.ident.WebUrls;
import org.catalogueoflife.garrulus.store.lookup.SiteLookup;
import org.catalogueoflife.garrulus.store.lookup.SiteLookupMapper;
import org.catalogueoflife.garrulus.store.net.PublicHost;
import org.catalogueoflife.garrulus.store.task.TaskPriority;
import org.catalogueoflife.garrulus.store.task.TaskQueue;
import org.catalogueoflife.garrulus.web.auth.AdminOrcids;
import org.jspecify.annotations.Nullable;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.annotation.Conditional;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * The admin site lookup (admin token or admin session, {@link AdminAccess}): {@code POST} stores a lookup and queues
 * {@code LOOKUP_SITE}, which the indexer runs (the web app fetches nothing; its only outbound request is the DNS check of
 * {@link RouteConfigCheck}); {@code GET} reads the state and the report the indexer stored.
 */
@RestController
@Conditional(AdminAccessConfigured.class)
public class AdminLookupController {

  static final int MAX_LIMIT = 100;
  /** The same address looked up again within this time returns the earlier lookup, unless forced. */
  static final Duration REUSE = Duration.ofHours(1);
  private static final ObjectMapper JSON = new ObjectMapper();

  public record CreateRequest(@Nullable String url, @Nullable Boolean force) {}

  /** A lookup with its report ({@code result} as JSON, null until the lookup is done). */
  public record LookupView(long id, String url, String state, @Nullable String reason, Instant created,
      @Nullable Instant finished, @Nullable JsonNode result) {
    static LookupView of(SiteLookup l) {
      return new LookupView(l.id(), l.url(), l.state(), l.reason(), l.created(), l.finished(),
          l.resultJson() == null ? null : JSON.readTree(l.resultJson()));
    }
  }

  /** A line of the recent lookups, with the title of the best match of a finished one. */
  public record LookupListItem(long id, String url, String state, @Nullable String reason, Instant created,
      @Nullable Instant finished, @Nullable String bestMatch) {
    static LookupListItem of(SiteLookup l) {
      String best = null;
      if (l.resultJson() != null) {
        JsonNode title = JSON.readTree(l.resultJson()).path("matches").path(0).path("title");
        if (title.isString()) best = title.asString();
      }
      return new LookupListItem(l.id(), l.url(), l.state(), l.reason(), l.created(), l.finished(), best);
    }
  }

  private final SiteLookupMapper lookups;
  private final TaskQueue queue;
  private final AdminAccess access;
  private final RouteConfigCheck urlCheck;

  public AdminLookupController(SiteLookupMapper lookups, TaskQueue queue, AdminAccess access,
      ObjectProvider<PublicHost.Resolver> resolver) {
    this.lookups = lookups;
    this.queue = queue;
    this.access = access;
    this.urlCheck = new RouteConfigCheck(resolver.getIfAvailable(() -> PublicHost.DNS));
  }

  @PostMapping("/api/admin/lookups")
  @Transactional
  public ResponseEntity<Map<String, Object>> create(
      @RequestHeader(name = AdminOrcids.TOKEN_HEADER, required = false) @Nullable String given,
      @RequestBody CreateRequest req) {
    access.check(given);
    String url = req.url() == null ? "" : req.url().strip();
    String norm = WebUrls.normalise(url);
    // the reason goes in the body ({"error"}), as the 409s of the other admin endpoints send theirs: the form shows it
    if (norm == null) return refused("url is not a web address (http or https)");
    String problem = urlCheck.urlProblem(url);
    if (problem != null) return refused("url " + problem);
    if (!Boolean.TRUE.equals(req.force())) {
      Long earlier = lookups.recent(norm, Instant.now().minus(REUSE));
      if (earlier != null) return ResponseEntity.accepted().body(Map.of("id", earlier));
    }
    long id = lookups.create(url, norm, access.requester(given));
    // the indexer's LookupSiteHandler: same type, payload and dedup key
    queue.enqueue("LOOKUP_SITE", "{\"lookupId\":" + id + "}", TaskPriority.LIVE, "lookup-site:" + id);
    return ResponseEntity.accepted().body(Map.of("id", id));
  }

  private static ResponseEntity<Map<String, Object>> refused(String reason) {
    return ResponseEntity.badRequest().body(Map.of("error", reason));
  }

  @GetMapping("/api/admin/lookups/{id}")
  public LookupView get(
      @RequestHeader(name = AdminOrcids.TOKEN_HEADER, required = false) @Nullable String given,
      @PathVariable long id) {
    access.check(given);
    SiteLookup l = lookups.get(id);
    if (l == null) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "no lookup " + id);
    return LookupView.of(l);
  }

  @GetMapping("/api/admin/lookups")
  public List<LookupListItem> list(
      @RequestHeader(name = AdminOrcids.TOKEN_HEADER, required = false) @Nullable String given,
      @RequestParam(defaultValue = "20") int limit) {
    access.check(given);
    if (limit < 1 || limit > MAX_LIMIT) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "limit must be 1.." + MAX_LIMIT);
    }
    return lookups.newest(limit).stream().map(LookupListItem::of).toList();
  }
}

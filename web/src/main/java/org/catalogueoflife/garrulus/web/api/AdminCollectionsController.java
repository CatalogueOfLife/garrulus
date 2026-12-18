package org.catalogueoflife.garrulus.web.api;

import java.net.URI;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.catalogueoflife.garrulus.store.collection.Collection;
import org.catalogueoflife.garrulus.store.collection.CollectionCount;
import org.catalogueoflife.garrulus.store.collection.CollectionMapper;
import org.catalogueoflife.garrulus.store.source.SourceMapper;
import org.catalogueoflife.garrulus.store.task.Task;
import org.catalogueoflife.garrulus.store.task.TaskPriority;
import org.catalogueoflife.garrulus.store.task.TaskQueue;
import org.catalogueoflife.garrulus.store.task.TaskState;
import org.catalogueoflife.garrulus.web.auth.AdminOrcids;
import org.jspecify.annotations.Nullable;
import org.springframework.context.annotation.Conditional;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.JsonNode;

/**
 * Collections of journals (admin token or admin session, {@link AdminAccess}; docs/journal-admin.md, "Collections").
 * A CURATED collection is the admin's: title, description and homepage, members added and removed by hand, and rules
 * (website domains whose journals the nightly {@code REBUILD_COLLECTIONS} adds). A DOMAIN collection holds the
 * journals of one website domain; the rebuild owns its members and it may only be given another title and
 * description, which the rebuild then keeps. Removing a member the rule or the ZOBODAT job added also excludes it.
 */
@RestController
@Conditional(AdminAccessConfigured.class)
public class AdminCollectionsController {

  /** The queued task that rebuilds the DOMAIN collections and the members of the rules (the indexer's handler). */
  static final String REBUILD = "REBUILD_COLLECTIONS";
  static final int MAX_DESCRIPTION = 2000;
  private static final Pattern SLUG = Pattern.compile("[a-z0-9]+(-[a-z0-9]+)*");
  private static final int MAX_SLUG = 40;
  private static final Pattern LABEL = Pattern.compile("[a-z0-9]([a-z0-9-]{0,61}[a-z0-9])?");
  private static final Set<String> KINDS = Set.of("CURATED", "DOMAIN");
  private static final Set<String> PATCH_FIELDS = Set.of("title", "description", "homepage");

  /** A collection of the list; {@code journals} counts the public members (active, FOLLOWED). */
  public record Item(String slug, String kind, @Nullable String domain, String title, @Nullable String description,
      @Nullable String homepage, boolean titleSetByAdmin, int journals) {}

  /**
   * One collection: {@code journalIds} are all members, public or not; {@code rules} the domains of the rule;
   * {@code exclusions} the journals a rule or ZOBODAT may not add again.
   */
  public record Detail(String slug, String kind, @Nullable String domain, String title, @Nullable String description,
      @Nullable String homepage, boolean titleSetByAdmin, int journals, List<Long> journalIds, List<String> rules,
      List<Long> exclusions) {}

  /** A new curated collection: the slug is final. */
  public record CreateRequest(@Nullable String slug, @Nullable String title, @Nullable String description,
      @Nullable String homepage) {}

  private final CollectionMapper collections;
  private final CollectionMembership membership;
  private final SourceMapper sources;
  private final TaskQueue queue;
  private final AdminAccess access;
  private final Clock clock;

  public AdminCollectionsController(CollectionMapper collections, CollectionMembership membership, SourceMapper sources,
      TaskQueue queue, AdminAccess access, Clock clock) {
    this.sources = sources;
    this.collections = collections;
    this.membership = membership;
    this.queue = queue;
    this.access = access;
    this.clock = clock;
  }

  @GetMapping("/api/admin/collections")
  public List<Item> list(@RequestHeader(name = AdminOrcids.TOKEN_HEADER, required = false) @Nullable String given,
      @RequestParam(required = false) @Nullable String kind) {
    access.check(given);
    if (kind != null && !KINDS.contains(kind)) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "kind is CURATED or DOMAIN");
    }
    Map<Long, Integer> counts = collections.publicMemberCounts().stream()
        .collect(Collectors.toMap(CollectionCount::collectionId, CollectionCount::journals));
    return collections.list(kind).stream().map(c -> item(c, counts.getOrDefault(c.id(), 0))).toList();
  }

  @GetMapping("/api/admin/collections/{slug}")
  public Detail get(@RequestHeader(name = AdminOrcids.TOKEN_HEADER, required = false) @Nullable String given,
      @PathVariable String slug) {
    access.check(given);
    return detail(find(slug));
  }

  /** Creates a curated collection: 201 with it; 400 for a slug that is not {@code [a-z0-9]+(-[a-z0-9]+)*} or longer than 40, 409 for a taken one. */
  @PostMapping("/api/admin/collections")
  @Transactional
  public ResponseEntity<Detail> create(
      @RequestHeader(name = AdminOrcids.TOKEN_HEADER, required = false) @Nullable String given,
      @RequestBody CreateRequest req) {
    access.check(given);
    String slug = req.slug() == null ? "" : req.slug().strip();
    if (slug.length() > MAX_SLUG || !SLUG.matcher(slug).matches()) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
          "slug is lower-case letters and digits in groups joined by single hyphens, at most " + MAX_SLUG + " characters");
    }
    if (req.title() == null) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "title is required");
    String title = AdminSourceController.title(req.title());
    String description = description(req.description());
    String homepage = homepage(req.homepage());
    if (collections.bySlug(slug) != null) throw taken(slug);
    try {
      collections.insert(new Collection(0, slug, "CURATED", null, title, description, homepage, false));
    } catch (DuplicateKeyException e) {
      throw taken(slug);
    }
    return ResponseEntity.status(HttpStatus.CREATED).body(detail(find(slug)));
  }

  /**
   * Changes title, description and homepage (a missing field stays, null or blank empties description and homepage).
   * On a DOMAIN collection only title and description, which sets {@code titleSetByAdmin}: the rebuild keeps them.
   */
  @PatchMapping("/api/admin/collections/{slug}")
  @Transactional
  public Detail patch(@RequestHeader(name = AdminOrcids.TOKEN_HEADER, required = false) @Nullable String given,
      @PathVariable String slug, @RequestBody JsonNode req) {
    access.check(given);
    Collection c = find(slug);
    if (!req.isObject() || req.size() == 0) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "give title, description or homepage");
    }
    for (String k : req.propertyNames()) {
      if (!PATCH_FIELDS.contains(k)) {
        throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "unknown field " + k + " (title, description, homepage)");
      }
    }
    boolean domain = "DOMAIN".equals(c.kind());
    if (domain && req.has("homepage")) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "the homepage of a domain collection is not edited");
    }
    String title = c.title(), description = c.description(), homepage = c.homepage();
    if (req.has("title")) {
      if (!req.path("title").isString()) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "title must be a string");
      title = AdminSourceController.title(req.path("title").asString());
    }
    if (req.has("description")) description = description(text(req, "description"));
    if (req.has("homepage")) homepage = homepage(text(req, "homepage"));
    collections.update(new Collection(c.id(), c.slug(), c.kind(), c.domain(), title, description, homepage,
        c.titleSetByAdmin() || domain));
    return detail(find(slug));
  }

  /**
   * The collection the indexer's ZOBODAT_SERIES job fills (its {@code ZobodatSeriesHandler.COLLECTION_SLUG}): deleting it
   * would only see it made again, without the admin's exclusions.
   */
  static final String ZOBODAT_SLUG = "zobodat";

  /**
   * Deletes the collection with its members, rules, exclusions and follows. 204, or 404. 409 for a DOMAIN collection
   * (the nightly rebuild would make it again from the journals' websites) and for {@code zobodat} (the ZOBODAT job
   * would make it again, without its exclusions).
   */
  @DeleteMapping("/api/admin/collections/{slug}")
  @Transactional
  public ResponseEntity<Void> delete(
      @RequestHeader(name = AdminOrcids.TOKEN_HEADER, required = false) @Nullable String given,
      @PathVariable String slug) {
    access.check(given);
    Collection c = find(slug);
    if ("DOMAIN".equals(c.kind())) {
      throw new ResponseStatusException(HttpStatus.CONFLICT,
          "a DOMAIN collection cannot be deleted: the nightly rebuild makes it again from the journals' websites");
    }
    if (ZOBODAT_SLUG.equals(c.slug())) {
      throw new ResponseStatusException(HttpStatus.CONFLICT,
          "the zobodat collection cannot be deleted: the ZOBODAT job fills it and would make it again; remove journals instead");
    }
    collections.delete(c.id());
    return ResponseEntity.noContent().build();
  }

  /**
   * Replaces the rule domains of a curated collection ({@code ["springer.com", ...]}): each is trimmed, lower-cased,
   * stripped of a leading {@code www.} and checked as a host name (400), duplicates drop. Queues
   * {@code REBUILD_COLLECTIONS} at once. 409 for a DOMAIN collection.
   */
  @PutMapping("/api/admin/collections/{slug}/rules")
  @Transactional
  public Map<String, Object> rules(
      @RequestHeader(name = AdminOrcids.TOKEN_HEADER, required = false) @Nullable String given,
      @PathVariable String slug, @RequestBody List<@Nullable String> domains) {
    access.check(given);
    Collection c = find(slug);
    CollectionMembership.curated(c);
    Set<String> clean = new LinkedHashSet<>();
    for (String d : domains) clean.add(domain(d));
    collections.setRules(c.id(), new ArrayList<>(clean));
    enqueueRebuild();
    return Map.of("rules", collections.rules(c.id()));
  }

  /** Adds a journal as a member by hand (and lifts its exclusion). 204; 404 for an unknown collection or journal, 409 for a DOMAIN collection. */
  @PostMapping("/api/admin/collections/{slug}/members/{sourceId}")
  @Transactional
  public ResponseEntity<Void> addMember(
      @RequestHeader(name = AdminOrcids.TOKEN_HEADER, required = false) @Nullable String given,
      @PathVariable String slug, @PathVariable long sourceId) {
    access.check(given);
    Collection c = find(slug);
    CollectionMembership.curated(c);
    if (sources.get(sourceId) == null) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "no journal " + sourceId);
    membership.add(c, sourceId);
    return ResponseEntity.noContent().build();
  }

  /**
   * Removes a member; one the rule or the ZOBODAT job added is also excluded. 204; 404 for an unknown collection or a
   * journal that is no member, 409 for a DOMAIN collection.
   */
  @DeleteMapping("/api/admin/collections/{slug}/members/{sourceId}")
  @Transactional
  public ResponseEntity<Void> removeMember(
      @RequestHeader(name = AdminOrcids.TOKEN_HEADER, required = false) @Nullable String given,
      @PathVariable String slug, @PathVariable long sourceId) {
    access.check(given);
    Collection c = find(slug);
    CollectionMembership.curated(c);
    if (!membership.remove(c, sourceId)) {
      throw new ResponseStatusException(HttpStatus.NOT_FOUND, "journal " + sourceId + " is no member of " + slug);
    }
    return ResponseEntity.noContent().build();
  }

  /** Queues the rebuild of the DOMAIN collections and the rules' members (one a day waits at a time). 202 {@code {id}}. */
  @PostMapping("/api/admin/collections/rebuild")
  public ResponseEntity<Map<String, Object>> rebuild(
      @RequestHeader(name = AdminOrcids.TOKEN_HEADER, required = false) @Nullable String given) {
    access.check(given);
    return ResponseEntity.accepted().body(Map.of("id", enqueueRebuild()));
  }

  /**
   * Queues a rebuild that starts after this request. The queue dedups against a RUNNING task too, and a running rebuild
   * has probably read the rules already, so while the day's key (or a follow-up key) is RUNNING the task goes under the
   * next key: {@code :next}, {@code :next2}, ... Several requests while one waits collapse into that QUEUED task.
   */
  private long enqueueRebuild() {
    String key = "collections:rebuild:" + LocalDate.now(clock.withZone(ZoneOffset.UTC));
    String candidate = key;
    for (int n = 1; n < 100; n++) {
      Task live = queue.live(candidate);
      if (live == null || live.state() != TaskState.RUNNING) break;
      candidate = key + ":next" + (n == 1 ? "" : n);
    }
    return queue.enqueue(REBUILD, "{}", TaskPriority.BACKGROUND, candidate);
  }

  private Collection find(String slug) {
    Collection c = collections.bySlug(slug);
    if (c == null) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "no collection " + slug);
    return c;
  }

  private Item item(Collection c, int journals) {
    return new Item(c.slug(), c.kind(), c.domain(), c.title(), c.description(), c.homepage(), c.titleSetByAdmin(),
        journals);
  }

  private Detail detail(Collection c) {
    return new Detail(c.slug(), c.kind(), c.domain(), c.title(), c.description(), c.homepage(), c.titleSetByAdmin(),
        collections.publicMemberCount(c.id()), collections.memberIds(c.id()), collections.rules(c.id()),
        collections.exclusions(c.id()));
  }

  private static ResponseStatusException taken(String slug) {
    return new ResponseStatusException(HttpStatus.CONFLICT, "the slug " + slug + " is taken");
  }

  /** JSON null and blank are null; anything else must be a string. */
  private static @Nullable String text(JsonNode req, String field) {
    JsonNode v = req.path(field);
    if (v.isNull()) return null;
    if (!v.isString()) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, field + " must be a string or null");
    return v.asString();
  }

  private static @Nullable String description(@Nullable String raw) {
    if (raw == null || raw.isBlank()) return null;
    String d = raw.strip();
    if (d.codePointCount(0, d.length()) > MAX_DESCRIPTION) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "description is longer than " + MAX_DESCRIPTION + " characters");
    }
    return d;
  }

  /** A link only (never fetched): an http or https URL with a host, or null for none. */
  private static @Nullable String homepage(@Nullable String raw) {
    if (raw == null || raw.isBlank()) return null;
    String url = raw.strip();
    if (url.length() > AdminSourceController.MAX_URL) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "homepage is longer than " + AdminSourceController.MAX_URL + " characters");
    }
    try {
      URI u = new URI(url);
      boolean web = "http".equalsIgnoreCase(u.getScheme()) || "https".equalsIgnoreCase(u.getScheme());
      if (web && u.getHost() != null && !u.getHost().isBlank()) return url;
    } catch (Exception e) {
      // not a URL
    }
    throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "homepage must be an http or https URL");
  }

  /** A rule's domain: trimmed, lower case, without a leading {@code www.}; a host name of at least two labels, else a 400. */
  static String domain(@Nullable String raw) {
    String d = raw == null ? "" : raw.strip().toLowerCase(Locale.ROOT);
    if (d.startsWith("www.")) d = d.substring(4);
    boolean ok = !d.isEmpty() && d.length() <= 253;
    String[] labels = d.split("\\.", -1);
    ok = ok && labels.length >= 2;
    for (String l : labels) ok = ok && LABEL.matcher(l).matches();
    if (!ok) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "not a website domain: " + (raw == null ? "null" : raw.strip()));
    }
    return d;
  }
}

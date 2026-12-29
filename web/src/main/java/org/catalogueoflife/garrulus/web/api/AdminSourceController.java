package org.catalogueoflife.garrulus.web.api;

import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.catalogueoflife.garrulus.store.collection.Collection;
import org.catalogueoflife.garrulus.store.collection.CollectionMapper;
import org.catalogueoflife.garrulus.store.ident.Issn;
import org.catalogueoflife.garrulus.store.net.PublicHost;
import org.catalogueoflife.garrulus.store.registry.IssnLinkMapper;
import org.catalogueoflife.garrulus.store.route.SourceRoute;
import org.catalogueoflife.garrulus.store.route.SourceRouteMapper;
import org.catalogueoflife.garrulus.store.source.AdminSourceQuery;
import org.catalogueoflife.garrulus.store.source.HomepageHost;
import org.catalogueoflife.garrulus.store.source.JournalTitleKey;
import org.catalogueoflife.garrulus.store.source.SiteQuery;
import org.catalogueoflife.garrulus.store.source.Source;
import org.catalogueoflife.garrulus.store.source.SourceDistinctMapper;
import org.catalogueoflife.garrulus.store.source.SourceMapper;
import org.catalogueoflife.garrulus.store.source.SourceTitle;
import org.catalogueoflife.garrulus.store.source.SourceWorkCount;
import org.catalogueoflife.garrulus.store.task.Task;
import org.catalogueoflife.garrulus.store.task.TaskPriority;
import org.catalogueoflife.garrulus.store.task.TaskQueue;
import org.catalogueoflife.garrulus.store.zobodat.ZobodatSeries;
import org.catalogueoflife.garrulus.store.zobodat.ZobodatSeriesMapper;
import org.catalogueoflife.garrulus.web.api.AdminSourceViews.SourceAdminDetail;
import org.catalogueoflife.garrulus.web.api.AdminSourceViews.SourceView;
import org.catalogueoflife.garrulus.web.auth.AdminOrcids;
import org.jspecify.annotations.Nullable;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.annotation.Conditional;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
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
 * Curation of the journal registry (admin token or admin session, {@link AdminAccess}; not mapped at all without either
 * way configured, {@link AdminAccessConfigured}). The web app writes source.tier, source.active, the publication
 * status, the disciplines and an admin's title here, and inserts task rows; journals are added by the indexer
 * ({@code ADD_SOURCE}).
 */
@RestController
@Conditional(AdminAccessConfigured.class)
public class AdminSourceController {

  static final int MAX_LIMIT = 500;
  /** The most journals one dismiss or undismiss names. */
  static final int MAX_DISMISS = 20;
  /** The longest title an admin may give, in code points (as a registration's page title). */
  static final int MAX_TITLE = 500;
  /** The longest homepage an admin may give. */
  static final int MAX_URL = 2000;
  private static final ObjectMapper JSON = new ObjectMapper();
  private static final Set<String> TIERS = Set.of("FOLLOWED", "CANDIDATE", "EXCLUDED");
  private static final Set<String> ADD_TIERS = Set.of("FOLLOWED", "CANDIDATE");
  private static final Pattern OPENALEX_ID = Pattern.compile("S\\d+");
  /** The indexer's feed discovery task ({@code DiscoverFeedsHandler}). */
  static final String DISCOVER_FEEDS = "DISCOVER_FEEDS";

  /**
   * Every field is optional, at least one recognised one must be given. {@code ceasedReason} is needed with CEASED.
   * {@code disciplines} (codes of the vocabulary, not retired; possibly none) is an admin override;
   * {@code releaseDisciplines} gives them back to the derivation. {@code title} is the admin's title, which the
   * seeding keeps from then on. {@code homepage} is the admin's, a public http(s) URL (a missing field leaves it, JSON null or an
   * empty string empties it), which the seeding and identification keep from then on. {@code addIssns} (normalised; an ISSN another
   * journal holds is a 409; new ones queue {@code IDENTIFY_SOURCE}) and {@code removeIssns} change the journal's ISSNs.
   * {@code level} ({@code TAXONOMIC}, {@code SPECIES}, {@code BROAD}, {@code NONE}) pins the journal's level, which the
   * measurement then leaves alone; {@code releaseLevel} gives it back (the level stays until the next measurement); both
   * together are a 400.
   */
  public record PatchRequest(@Nullable String tier, @Nullable Boolean active, @Nullable String publicationStatus,
      @Nullable String ceasedReason, @Nullable Integer lastIssueYear, @Nullable Long continuedBy,
      @Nullable Boolean dismissDormant, @Nullable List<String> disciplines, @Nullable Boolean releaseDisciplines,
      @Nullable String title, @Nullable JsonNode homepage, @Nullable List<String> addIssns,
      @Nullable List<String> removeIssns, @Nullable String level, @Nullable Boolean releaseLevel) {}

  /** "Apply to all": the admin list's filter (its query parameters), the tier to set and the total the admin saw. */
  public record BulkTierRequest(@Nullable Map<String, String> filter, @Nullable String tier, @Nullable Long expected) {}

  /** What "Apply to all" did: journals changed, journals already at the tier, and the ones that failed with why. */
  public record BulkTierResult(int changed, int unchanged, List<Map<String, Object>> failed) {}

  /**
   * "Add to / remove from a collection" for many journals: {@code collection} (a slug), {@code action} ({@code ADD} or
   * {@code REMOVE}) and either {@code ids} or, as for "Apply to all", {@code filter} with the {@code expected} total.
   */
  public record BulkCollectionRequest(@Nullable String collection, @Nullable String action, @Nullable List<Long> ids,
      @Nullable Map<String, String> filter, @Nullable Long expected) {}

  /**
   * "Change series mapping" of a ZOBODAT series: {@code action} {@code MOVE} (with {@code targetId}, an existing other
   * journal) or {@code DETACH}.
   */
  public record ZobodatSeriesRequest(@Nullable Integer seriesId, @Nullable String action, @Nullable Long targetId) {}

  /** The listing: the total of the filter and one page. */
  public record SourcePage(long total, List<SourceView> items) {}

  /**
   * A journal OpenAlex knows ({@code openalexId}), or one it does not: {@code issn} and {@code title}; or one with
   * neither: {@code title}, {@code homepage} and optionally a {@code route} ({@code layer}, {@code config}).
   */
  public record AddRequest(@Nullable String openalexId, @Nullable String tier, @Nullable String issn,
      @Nullable String title, @Nullable String homepage, @Nullable AddRoute route) {}

  /** The route a journal without ISSN is added with, as {@code POST /api/admin/sources/{id}/routes} takes it. */
  public record AddRoute(@Nullable String layer, @Nullable JsonNode config) {}

  /** The journal that stays; {@code POST /api/admin/sources/{id}/merge} merges {@code {id}} into it. */
  public record MergeRequest(@Nullable Long into) {}

  /** One journal of a group of possible duplicates; {@code works} counts its works. */
  public record DuplicateSource(long id, String title, String tier, String publicationStatus, List<String> issns,
      @Nullable String openalexId, @Nullable String homepage, long works) {}

  /** Journals whose titles have one {@link JournalTitleKey}. */
  public record DuplicateGroup(String titleKey, List<DuplicateSource> sources) {}

  private final SourceMapper sources;
  private final SourceRouteMapper routes;
  private final TaskQueue queue;
  private final AdminAccess access;
  private static final Set<String> SORTS = Set.of("score", "title", "id", "works", "acts");
  /** The proposal values the list filters by. */
  private static final List<String> PROPOSALS = List.of("FOLLOW", "EXCLUDE", "UNFOLLOW", "CEASE");
  /** The levels an admin may pin. */
  private static final Set<String> LEVELS = Set.of("TAXONOMIC", "SPECIES", "BROAD", "NONE");
  private static final Set<String> STATUSES = Set.of("ACTIVE", "CEASED");
  /** The filters "Apply to all" takes: the admin list's query parameters without sort and paging. */
  private static final Set<String> BULK_FILTERS = Set.of("tier", "active", "q", "origin", "country",
      "publicationStatus", "dormant", "registered", "proposal", "revival", "missingRoute", "homepage", "level", "collection",
      "minScore");
  static final int MAX_BULK = 5000;

  private final SourceStatusService status;
  private final SourceDisciplineService disciplines;
  private final AdminSourceViews views;
  private final Clock clock;
  private final RouteConfigCheck urlCheck;
  private final IssnLinkMapper links;
  private final SourceDistinctMapper distinct;
  private final TransactionTemplate tx;
  private final CollectionMapper collections;
  private final CollectionMembership membership;
  private final ZobodatSeriesMapper zobodatSeries;

  public AdminSourceController(SourceMapper sources, SourceRouteMapper routes, TaskQueue queue, AdminAccess access,
      SourceStatusService status, SourceDisciplineService disciplines, AdminSourceViews views, Clock clock,
      ObjectProvider<PublicHost.Resolver> resolver, IssnLinkMapper links, SourceDistinctMapper distinct,
      TransactionTemplate tx, CollectionMapper collections, CollectionMembership membership,
      ZobodatSeriesMapper zobodatSeries) {
    this.zobodatSeries = zobodatSeries;
    this.collections = collections;
    this.membership = membership;
    this.tx = tx;
    this.links = links;
    this.distinct = distinct;
    this.urlCheck = new RouteConfigCheck(resolver.getIfAvailable(() -> PublicHost.DNS));
    this.status = status;
    this.disciplines = disciplines;
    this.views = views;
    this.clock = clock;
    this.sources = sources;
    this.routes = routes;
    this.queue = queue;
    this.access = access;
  }

  @GetMapping("/api/admin/sources")
  public SourcePage list(
      @RequestHeader(name = AdminOrcids.TOKEN_HEADER, required = false) @Nullable String given,
      @RequestParam(required = false) @Nullable String tier,
      @RequestParam(required = false) @Nullable Boolean active,
      @RequestParam(required = false) @Nullable String q,
      @RequestParam(required = false) @Nullable String origin,
      @RequestParam(required = false) @Nullable String country,
      @RequestParam(required = false) @Nullable String publicationStatus,
      @RequestParam(required = false) @Nullable Boolean dormant,
      @RequestParam(required = false) @Nullable Boolean registered,
      @RequestParam(required = false) @Nullable String proposal,
      @RequestParam(required = false) @Nullable Boolean revival,
      @RequestParam(required = false) @Nullable String missingRoute,
      @RequestParam(required = false) @Nullable Boolean homepage,
      @RequestParam(required = false) @Nullable String level,
      @RequestParam(required = false) @Nullable String collection,
      @RequestParam(required = false) @Nullable Float minScore,
      @RequestParam(required = false) @Nullable String sort,
      @RequestParam(defaultValue = "100") int limit,
      @RequestParam(defaultValue = "0") int offset) {
    access.check(given);
    if (limit < 1 || limit > MAX_LIMIT || offset < 0) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "limit must be 1.." + MAX_LIMIT + ", offset >= 0");
    }
    AdminSourceQuery f = query(tier, active, q, origin, country, publicationStatus, dormant, registered, proposal,
        revival, missingRoute, homepage, level, collection, minScore, sort);
    return new SourcePage(sources.adminCount(f), views.views(sources.adminList(f, limit, offset)));
  }

  /**
   * The admin list's filter, checked: a 400 for an unknown tier, status, layer, level, sort or proposal value and for a
   * minimum score that is not 0 to 1.
   */
  private AdminSourceQuery query(@Nullable String tier, @Nullable Boolean active, @Nullable String q,
      @Nullable String origin, @Nullable String country, @Nullable String publicationStatus, @Nullable Boolean dormant,
      @Nullable Boolean registered, @Nullable String proposal, @Nullable Boolean revival, @Nullable String missingRoute,
      @Nullable Boolean homepage, @Nullable String level, @Nullable String collection, @Nullable Float minScore,
      @Nullable String sort) {
    if (tier != null && !TIERS.contains(tier)) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "unknown tier " + tier);
    }
    if (publicationStatus != null && !STATUSES.contains(publicationStatus)) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "publicationStatus is ACTIVE or CEASED");
    }
    if (missingRoute != null && !RouteConfigCheck.LAYERS.contains(missingRoute)) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "missingRoute must be one of "
          + new java.util.TreeSet<>(RouteConfigCheck.LAYERS));
    }
    String wantedLevel = level == null || level.isBlank() ? null : level.strip().toUpperCase(java.util.Locale.ROOT);
    if (wantedLevel != null && !LEVELS.contains(wantedLevel) && !wantedLevel.equals("UNMEASURED")) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "level is TAXONOMIC, SPECIES, BROAD, NONE or UNMEASURED");
    }
    if (minScore != null && !(minScore >= 0 && minScore <= 1)) { // NaN too
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "minScore is a number from 0 to 1");
    }
    if (sort != null && !SORTS.contains(sort)) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "sort is score, title, id, works or acts");
    }
    // true/false as Spring reads a boolean (1/0, yes/no, on/off, any case; blank is none) or one proposal value
    String wanted = proposal == null || proposal.isBlank() ? null : proposal.strip().toUpperCase(java.util.Locale.ROOT);
    Boolean anyProposal = wanted == null ? null : Set.of("TRUE", "1", "YES", "ON").contains(wanted) ? Boolean.TRUE
        : Set.of("FALSE", "0", "NO", "OFF").contains(wanted) ? Boolean.FALSE : null;
    if (wanted != null && anyProposal == null && !PROPOSALS.contains(wanted)) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "proposal is true, false or one of " + PROPOSALS);
    }
    String slug = collection == null || collection.isBlank() ? null : collection.strip();
    if (slug != null && collections.bySlug(slug) == null) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "unknown collection " + slug);
    }
    String order = sort != null ? sort : "CANDIDATE".equals(tier) ? "score" : "id";
    return new AdminSourceQuery(tier, active, q, origin, country == null || country.isBlank() ? null
        : country.strip(), publicationStatus, dormant, registered, anyProposal, revival, missingRoute, homepage,
        SiteQuery.of(q), order, anyProposal == null ? wanted : null, wantedLevel, slug, minScore);
  }

  /**
   * "Apply to all": sets {@code tier} on every journal the admin list's {@code filter} holds (its query parameters
   * as strings: tier, active, q, origin, country, publicationStatus, dormant, registered, proposal, revival,
   * missingRoute, homepage, level, collection, minScore), each journal as {@code PATCH /api/admin/sources/{id}} with only {@code tier} does it, in a
   * transaction of its own, so a promotion onboards and verifies routes as a single one does. {@code expected} is the
   * total the admin saw: when the filter now holds another number the answer is 409 {@code {"total"}} and nothing is
   * changed. At most {@value #MAX_BULK} journals; a journal already at the tier is left alone; a failing one is
   * reported and the others go on.
   */
  @PostMapping("/api/admin/sources/bulk-tier")
  public ResponseEntity<Object> bulkTier(
      @RequestHeader(name = AdminOrcids.TOKEN_HEADER, required = false) @Nullable String given,
      @RequestBody BulkTierRequest req) {
    access.check(given);
    if (req.tier() == null || !TIERS.contains(req.tier())) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "tier must be one of " + new java.util.TreeSet<>(TIERS));
    }
    if (req.expected() == null) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "expected (the total shown) is required");
    }
    Map<String, String> m = req.filter() == null ? Map.of() : req.filter();
    for (String k : m.keySet()) {
      if (!BULK_FILTERS.contains(k)) {
        throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "unknown filter " + k);
      }
    }
    AdminSourceQuery f = bulkQuery(m);
    long total = sources.adminCount(f);
    if (total != req.expected()) {
      return ResponseEntity.status(HttpStatus.CONFLICT).body(Map.of("total", total));
    }
    if (total > MAX_BULK) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "at most " + MAX_BULK + " journals at once");
    }
    // every id first: a tier change moves journals out of the filter while it is being read
    List<Source> all = new ArrayList<>();
    for (int off = 0; off < total; off += MAX_LIMIT) {
      List<Source> page = sources.adminList(f, MAX_LIMIT, off);
      all.addAll(page);
      if (page.size() < MAX_LIMIT) break;
    }
    int changed = 0, unchanged = 0;
    List<Map<String, Object>> failed = new ArrayList<>();
    PatchRequest patch = new PatchRequest(req.tier(), null, null, null, null, null, null, null, null, null, null,
        null, null, null, null);
    for (Source s : all) {
      if (req.tier().equals(s.tier())) {
        unchanged++;
        continue;
      }
      try {
        tx.executeWithoutResult(t -> patch(given, s.id(), patch));
        changed++;
      } catch (RuntimeException e) {
        String reason = e instanceof ResponseStatusException r && r.getReason() != null ? r.getReason()
            : String.valueOf(e.getMessage());
        failed.add(Map.of("id", s.id(), "title", s.title(), "error", reason));
      }
    }
    return ResponseEntity.ok(new BulkTierResult(changed, unchanged, failed));
  }

  /**
   * Adds journals to a curated collection or removes them ({@link CollectionMembership}): the journals {@code ids}
   * names, or every journal the admin list's {@code filter} holds (as {@link #bulkTier}, with {@code expected}, the
   * total the admin saw: another number is a 409 {@code {"total"}} and nothing changes; at most {@value #MAX_BULK}).
   * 404 for an unknown collection, 409 for a DOMAIN collection. A journal that is no member (REMOVE) or already one
   * (ADD) is {@code unchanged}; an unknown journal is reported in {@code failed} and the others go on.
   */
  @PostMapping("/api/admin/sources/bulk-collection")
  public ResponseEntity<Object> bulkCollection(
      @RequestHeader(name = AdminOrcids.TOKEN_HEADER, required = false) @Nullable String given,
      @RequestBody BulkCollectionRequest req) {
    access.check(given);
    boolean add = "ADD".equals(req.action());
    if (!add && !"REMOVE".equals(req.action())) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "action is ADD or REMOVE");
    }
    if (req.collection() == null || req.collection().isBlank()) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "collection (a slug) is required");
    }
    if ((req.ids() == null) == (req.filter() == null)) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "give ids or filter, not both");
    }
    if (req.filter() != null && req.expected() == null) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "expected (the total shown) is required with filter");
    }
    List<Long> ids;
    if (req.ids() != null) {
      ids = req.ids().stream().filter(java.util.Objects::nonNull).distinct().toList();
      if (ids.size() > MAX_BULK) {
        throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "at most " + MAX_BULK + " journals at once");
      }
    } else {
      for (String k : req.filter().keySet()) {
        if (!BULK_FILTERS.contains(k)) {
          throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "unknown filter " + k);
        }
      }
      AdminSourceQuery f = bulkQuery(req.filter());
      long total = sources.adminCount(f);
      if (total != req.expected()) {
        return ResponseEntity.status(HttpStatus.CONFLICT).body(Map.of("total", total));
      }
      if (total > MAX_BULK) {
        throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "at most " + MAX_BULK + " journals at once");
      }
      ids = new ArrayList<>();
      for (int off = 0; off < total; off += MAX_LIMIT) {
        List<Source> page = sources.adminList(f, MAX_LIMIT, off);
        page.forEach(s -> ids.add(s.id()));
        if (page.size() < MAX_LIMIT) break;
      }
    }
    Collection c = collections.bySlug(req.collection().strip());
    if (c == null) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "no collection " + req.collection());
    CollectionMembership.curated(c);
    int changed = 0, unchanged = 0;
    List<Map<String, Object>> failed = new ArrayList<>();
    for (long id : ids) {
      if (sources.get(id) == null) {
        failed.add(Map.of("id", id, "error", "no such journal"));
        continue;
      }
      boolean did = tx.execute(t -> add ? membership.add(c, id) : membership.remove(c, id));
      if (did) changed++;
      else unchanged++;
    }
    return ResponseEntity.ok(new BulkTierResult(changed, unchanged, failed));
  }

  private AdminSourceQuery bulkQuery(Map<String, String> m) {
    return query(text(m, "tier"), bool(m, "active"), text(m, "q"), text(m, "origin"),
        text(m, "country"), text(m, "publicationStatus"), bool(m, "dormant"), bool(m, "registered"),
        text(m, "proposal"), bool(m, "revival"), text(m, "missingRoute"), bool(m, "homepage"), text(m, "level"),
        text(m, "collection"), number(m, "minScore"), "id");
  }

  private static @Nullable String text(Map<String, String> m, String key) {
    String v = m.get(key);
    return v == null || v.isBlank() ? null : v.strip();
  }

  private static @Nullable Float number(Map<String, String> m, String key) {
    String v = text(m, key);
    try {
      return v == null ? null : Float.valueOf(v);
    } catch (NumberFormatException e) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, key + " is a number");
    }
  }

  /** A boolean as Spring reads a request parameter: true/false, 1/0, yes/no, on/off in any case; blank is none. */
  private static @Nullable Boolean bool(Map<String, String> m, String key) {
    String v = text(m, key);
    if (v == null) return null;
    String u = v.toLowerCase(java.util.Locale.ROOT);
    if (Set.of("true", "1", "yes", "on").contains(u)) return Boolean.TRUE;
    if (Set.of("false", "0", "no", "off").contains(u)) return Boolean.FALSE;
    throw new ResponseStatusException(HttpStatus.BAD_REQUEST, key + " is true or false");
  }

  /**
   * The calibration of the levels ({@link AdminSourceViews#sampleStats}): per follow state the newest samples'
   * species per article (percentiles), the journals with acts and by level, and the journals by proposal.
   */
  @GetMapping("/api/admin/sources/sample-stats")
  public AdminSourceViews.SampleStatsView sampleStats(
      @RequestHeader(name = AdminOrcids.TOKEN_HEADER, required = false) @Nullable String given) {
    access.check(given);
    return views.sampleStats();
  }

  @GetMapping("/api/admin/sources/{id}")
  public ResponseEntity<Object> detail(
      @RequestHeader(name = AdminOrcids.TOKEN_HEADER, required = false) @Nullable String given,
      @PathVariable long id) {
    access.check(given);
    Source s = sources.get(id);
    if (s == null) return notFound(id);
    return ResponseEntity.ok(views.detail(s));
  }

  /** The slug of the collection of the ZOBODAT series' journals ({@code ZobodatSeriesHandler.COLLECTION_SLUG}, indexer). */
  static final String ZOBODAT_COLLECTION = "zobodat";
  /** The {@code last_error} of a route paused because an admin detached its series. */
  static final String DETACHED_REASON = "the series was detached by an admin";

  /**
   * Changes the mapping of a ZOBODAT series that is mapped to journal {@code {id}} ({@code ZOBODAT_SERIES} maps them,
   * {@code docs/journal-registry.md}); the decision is a pin ({@code zobodat_series.admin_set}): the weekly job never maps
   * the series again. {@code MOVE} re-points the series to {@code targetId} (an existing other journal, else 400) with its
   * route, and the journal's membership of the collection {@code zobodat} moves along: the target joins (an exclusion of it
   * is lifted) and the journal the series left is removed, without an exclusion, unless another series is still mapped to
   * it. {@code DETACH} clears the mapping, pauses the series' route (nothing harvests it; the route status endpoint can
   * set it ACTIVE again) and removes the journal from the collection with an exclusion, as an admin's removal does
   * (unless another series is still mapped to it); the job neither maps nor reads a detached series. {@code RESET} clears
   * the pin (the weekly job maps the series by its rules again; it also takes a detached series, whatever {@code {id}}),
   * changing nothing else. No journal or work is deleted, except a duplicate route of the same series when the target
   * has one already. 404 for an unknown journal or series, 409 for a series mapped to another journal, 400 for anything
   * else wrong. Returns the series after the change.
   */
  @PutMapping("/api/admin/sources/{id}/zobodat-series")
  public ResponseEntity<Object> zobodatSeries(
      @RequestHeader(name = AdminOrcids.TOKEN_HEADER, required = false) @Nullable String given,
      @PathVariable long id, @RequestBody ZobodatSeriesRequest req) {
    access.check(given);
    boolean move = "MOVE".equals(req.action());
    boolean reset = "RESET".equals(req.action());
    if (!move && !reset && !"DETACH".equals(req.action())) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "action is MOVE, DETACH or RESET");
    }
    if (req.seriesId() == null) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "seriesId is required");
    if (move && req.targetId() == null) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "targetId (the journal to move the series to) is required");
    }
    if (move && req.targetId() == id) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "the series is mapped to that journal already");
    }
    if (move && sources.get(req.targetId()) == null) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "no journal " + req.targetId() + " to move the series to");
    }
    if (sources.get(id) == null) return notFound(id);
    int seriesId = req.seriesId();
    ZobodatSeries z = tx.execute(t -> {
      ZobodatSeries before = zobodatSeries.get(seriesId);
      if (before == null) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "no ZOBODAT series " + seriesId);
      boolean releasedDetached = reset && before.sourceId() == null;
      if (!releasedDetached && (before.sourceId() == null || before.sourceId() != id)) {
        throw new ResponseStatusException(HttpStatus.CONFLICT, "series " + seriesId + " is not mapped to journal " + id);
      }
      if (reset) {
        zobodatSeries.resetAdminSet(seriesId);
        return zobodatSeries.get(seriesId);
      }
      Collection c = collections.bySlug(ZOBODAT_COLLECTION);
      if (move) {
        long to = req.targetId();
        zobodatSeries.moveByAdmin(seriesId, to);
        if (routes.moveZobodatRoute(seriesId, id, to) == 0) routes.deleteZobodatRoute(seriesId, id);
        if (c != null) {
          collections.unexclude(c.id(), to);
          if (collections.memberOrigin(c.id(), to) == null) collections.addMember(c.id(), to, "ZOBODAT");
          if (zobodatSeries.forSource(id).isEmpty() && "ZOBODAT".equals(collections.memberOrigin(c.id(), id))) {
            collections.removeMember(c.id(), id);
          }
        }
      } else {
        zobodatSeries.detach(seriesId);
        routes.pauseZobodatRoute(seriesId, id, DETACHED_REASON);
        if (c != null && zobodatSeries.forSource(id).isEmpty() && "ZOBODAT".equals(collections.memberOrigin(c.id(), id))) {
          membership.remove(c, id);
        }
      }
      return zobodatSeries.get(seriesId);
    });
    return ResponseEntity.ok(AdminSourceViews.ZobodatSeriesView.of(z));
  }

  /** 404 for a journal that does not exist; one that was merged into another also names the survivor. */
  private ResponseEntity<Object> notFound(long id) {
    Long into = sources.redirectOf(id);
    if (into == null) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "no source " + id);
    return ResponseEntity.status(HttpStatus.NOT_FOUND).body(Map.of("mergedInto", into));
  }

  /**
   * Merges {@code {id}} into {@code into}: queues {@code MERGE_SOURCE} (202 with the task id), which the indexer does
   * under its identity locks. The checks here are lock-free early answers; the task checks again. 400 without {@code
   * into} or for the same journal; 404 when either does not exist (a merged one also answers {@code {"mergedInto"}}).
   * Journals with different OpenAlex ids merge too: the removed id becomes an alias of the kept journal.
   */
  @PostMapping("/api/admin/sources/{id}/merge")
  public ResponseEntity<Object> merge(
      @RequestHeader(name = AdminOrcids.TOKEN_HEADER, required = false) @Nullable String given,
      @PathVariable long id, @RequestBody MergeRequest req) {
    access.check(given);
    if (req.into() == null) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "into is required");
    long into = req.into();
    if (into == id) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "a journal cannot merge into itself");
    Source from = sources.get(id);
    if (from == null) return notFound(id);
    Source target = sources.get(into);
    if (target == null) return notFound(into);
    // a queued or running merge of this journal is never silently retargeted (the dedup key would return its id)
    Task queued = queue.live("merge-source:" + id);
    if (queued != null) {
      long queuedInto = JSON.readTree(queued.payload()).path("into").asLong();
      if (queuedInto == into) return ResponseEntity.accepted().body(Map.of("id", queued.id()));
      return ResponseEntity.status(HttpStatus.CONFLICT).body(Map.of("error", "a merge of this journal is already queued",
          "into", queuedInto, "taskId", queued.id()));
    }
    // nor a merge into a journal that is itself about to be merged away (A into B and B into C would race)
    Task targetQueued = queue.live("merge-source:" + into);
    if (targetQueued != null) {
      return ResponseEntity.status(HttpStatus.CONFLICT).body(Map.of("error",
          "the target journal is already queued to be merged away", "into",
          JSON.readTree(targetQueued.payload()).path("into").asLong(), "taskId", targetQueued.id()));
    }
    return ResponseEntity.accepted().body(Map.of("id", queue.enqueue("MERGE_SOURCE",
        "{\"from\":" + id + ",\"into\":" + into + "}", TaskPriority.LIVE, "merge-source:" + id)));
  }

  /**
   * Possible duplicates: the journals (every tier and status) that share a {@link JournalTitleKey}, groups of two or
   * more, by title key. A group whose every pair an admin marked as not duplicates is left out, and listed instead with
   * {@code dismissed=true} (a new member whose pairs are not marked brings the group back). With {@code title}, the one
   * group of the journals that have that text's key (also a single one, none gives an empty list), for the add form;
   * marks are ignored there. Grouped in Java over the light title rows; only the grouped journals' works are counted.
   */
  @GetMapping("/api/admin/sources/duplicates")
  public List<DuplicateGroup> duplicates(
      @RequestHeader(name = AdminOrcids.TOKEN_HEADER, required = false) @Nullable String given,
      @RequestParam(required = false) @Nullable String title,
      @RequestParam(defaultValue = "false") boolean dismissed) {
    access.check(given);
    String wanted = null;
    if (title != null) {
      wanted = JournalTitleKey.of(title);
      if (wanted == null) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "title must contain a letter");
    }
    Map<String, List<SourceTitle>> byKey = new LinkedHashMap<>();
    for (SourceTitle t : sources.listTitles()) {
      String key = JournalTitleKey.of(t.title());
      if (key == null || (wanted != null && !key.equals(wanted))) continue;
      byKey.computeIfAbsent(key, k -> new ArrayList<>()).add(t);
    }
    int min = wanted == null ? 2 : 1;
    List<Map.Entry<String, List<SourceTitle>>> kept = byKey.entrySet().stream().filter(e -> e.getValue().size() >= min)
        .sorted(Map.Entry.comparingByKey()).toList();
    if (wanted == null) {
      Set<SourceDistinctMapper.DistinctPair> marked = new HashSet<>(distinct.among(kept.stream()
          .flatMap(e -> e.getValue().stream()).map(SourceTitle::id).toList()));
      kept = kept.stream().filter(e -> allMarked(e.getValue(), marked) == dismissed).toList();
    }
    List<Long> ids = kept.stream().flatMap(e -> e.getValue().stream()).map(SourceTitle::id).toList();
    Map<Long, Long> works = ids.isEmpty() ? Map.of() : sources.countWorks(ids).stream()
        .collect(Collectors.toMap(SourceWorkCount::sourceId, SourceWorkCount::works));
    return kept.stream().map(e -> new DuplicateGroup(e.getKey(), e.getValue().stream()
        .map(t -> new DuplicateSource(t.id(), t.title(), t.tier(), t.publicationStatus(), t.issns(), t.openalexId(),
            t.homepage(), works.getOrDefault(t.id(), 0L))).toList())).toList();
  }

  /** Whether every pair of the group's journals is among the marked pairs. */
  private static boolean allMarked(List<SourceTitle> group, Set<SourceDistinctMapper.DistinctPair> marked) {
    for (int i = 0; i < group.size(); i++) {
      for (int j = i + 1; j < group.size(); j++) {
        long x = group.get(i).id();
        long y = group.get(j).id();
        if (!marked.contains(new SourceDistinctMapper.DistinctPair(Math.min(x, y), Math.max(x, y)))) return false;
      }
    }
    return true;
  }

  /** The body of the dismiss and undismiss endpoints: 2 to 20 distinct journal ids. */
  public record DismissRequest(@Nullable List<Long> ids) {}

  /** Marks every pair among the journals as not duplicates; a repeat changes nothing. 204. */
  @PostMapping("/api/admin/sources/duplicates/dismiss")
  @Transactional
  public ResponseEntity<Void> dismiss(
      @RequestHeader(name = AdminOrcids.TOKEN_HEADER, required = false) @Nullable String given,
      @RequestBody DismissRequest req) {
    access.check(given);
    distinct.mark(dismissIds(req));
    return ResponseEntity.noContent().build();
  }

  /** Removes the marks among the journals (brings their group back); pairs not marked are ignored. 204. */
  @PostMapping("/api/admin/sources/duplicates/undismiss")
  @Transactional
  public ResponseEntity<Void> undismiss(
      @RequestHeader(name = AdminOrcids.TOKEN_HEADER, required = false) @Nullable String given,
      @RequestBody DismissRequest req) {
    access.check(given);
    distinct.unmark(dismissIds(req));
    return ResponseEntity.noContent().build();
  }

  /** 400 unless 2 to 20 distinct, non-null ids; 404 when one is no journal (a merged-away one too). */
  private List<Long> dismissIds(DismissRequest req) {
    if (req.ids() == null || req.ids().contains(null)) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "ids is required");
    }
    List<Long> ids = req.ids().stream().distinct().toList();
    if (ids.size() < 2 || ids.size() > MAX_DISMISS) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "ids must be 2 to " + MAX_DISMISS + " distinct journals");
    }
    for (long id : ids) {
      if (sources.get(id) == null) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "no source " + id);
    }
    return ids;
  }

  /**
   * An admin asks for a fresh sample of a candidate (or of a FOLLOWED journal, for calibration) now, whatever the
   * age of the last one; the indexer skips an EXCLUDED or ceased journal.
   */
  @PostMapping("/api/admin/sources/{id}/sample")
  @ResponseStatus(HttpStatus.ACCEPTED)
  public Map<String, Long> sample(
      @RequestHeader(name = AdminOrcids.TOKEN_HEADER, required = false) @Nullable String given,
      @PathVariable long id) {
    access.check(given);
    if (sources.get(id) == null) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "no source " + id);
    LocalDate today = LocalDate.now(clock.withZone(ZoneOffset.UTC));
    return Map.of("id", queue.enqueue("SAMPLE_SOURCE", "{\"sourceId\":" + id + ",\"force\":true}",
        TaskPriority.LIVE, "sample:" + id + ":manual:" + today));
  }

  /**
   * One transaction that locks the row (after the identity locks when ISSNs are added or removed, else first): a fold
   * that read the source as a candidate waits and then finds it promoted (its conditional delete refuses), and a fold
   * that came first leaves a 404, never a half-applied PATCH.
   */
  @PatchMapping("/api/admin/sources/{id}")
  @Transactional
  public ResponseEntity<Object> patch(
      @RequestHeader(name = AdminOrcids.TOKEN_HEADER, required = false) @Nullable String given,
      @PathVariable long id, @RequestBody PatchRequest req) {
    access.check(given);
    boolean dismiss = Boolean.TRUE.equals(req.dismissDormant());
    boolean release = Boolean.TRUE.equals(req.releaseDisciplines());
    boolean hasIssns = req.addIssns() != null || req.removeIssns() != null;
    boolean releaseLevel = Boolean.TRUE.equals(req.releaseLevel());
    if (req.tier() == null && req.active() == null && req.publicationStatus() == null && !dismiss
        && req.disciplines() == null && !release && req.title() == null && req.homepage() == null && !hasIssns && req.level() == null && !releaseLevel) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
          "tier, active, publicationStatus, dismissDormant, disciplines, releaseDisciplines, title, homepage, "
              + "addIssns, removeIssns, level or releaseLevel is required");
    }
    if (req.level() != null && releaseLevel) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "level and releaseLevel exclude each other");
    }
    String level = req.level() == null ? null : req.level().strip().toUpperCase(java.util.Locale.ROOT);
    if (level != null && !LEVELS.contains(level)) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "level is one of " + new java.util.TreeSet<>(LEVELS));
    }
    String title = req.title() == null ? null : title(req.title());
    boolean setHomepage = req.homepage() != null;
    String homepage = setHomepage ? homepage(req.homepage()) : null;
    List<String> add = req.addIssns() == null ? List.of() : issnsToAdd(req.addIssns());
    List<String> remove = req.removeIssns() == null ? List.of() : issnsToRemove(req.removeIssns());
    if (req.disciplines() != null && release) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "disciplines and releaseDisciplines exclude each other");
    }
    if (req.tier() != null && !TIERS.contains(req.tier())) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "unknown tier " + req.tier());
    }
    if (!add.isEmpty() || !remove.isEmpty()) lockIdentity(id, add, remove);
    Source current = sources.getForUpdate(id);
    if (current == null) {
      throw new ResponseStatusException(HttpStatus.NOT_FOUND, "no source " + id);
    }
    if (req.disciplines() != null) disciplines.validate(req.disciplines()); // before anything is written
    for (String issn : add) {
      for (Source other : sources.findByIssn(issn)) {
        if (!other.id().equals(id)) {
          return ResponseEntity.status(HttpStatus.CONFLICT).body(Map.of("sourceId", other.id(), "title", other.title()));
        }
      }
    }
    if (req.publicationStatus() != null) {
      status.apply(current, req.publicationStatus(), req.ceasedReason(), req.lastIssueYear(), req.continuedBy());
    }
    if (req.disciplines() != null) disciplines.override(id, req.disciplines());
    if (release) disciplines.release(id);
    if (dismiss) {
      sources.dismissDormant(id);
    }
    if (title != null) sources.setTitleByAdmin(id, title);
    if (level != null) sources.setLevelByAdmin(id, level);
    if (releaseLevel) sources.releaseLevel(id);
    if (setHomepage) sources.setHomepageByAdmin(id, homepage);
    if (!remove.isEmpty()) sources.removeIssns(id, remove);
    // IDENTIFY_SOURCE in this transaction: it looks the journal up by the new ISSNs (Crossref, OpenAlex, DOAJ, fold)
    boolean newIssn = add.stream().anyMatch(i -> current.issns() == null || !current.issns().contains(i));
    if (!add.isEmpty() && sources.addIssns(id, add) > 0 && newIssn) {
      queue.enqueue("IDENTIFY_SOURCE", "{\"sourceId\":" + id + "}", TaskPriority.LIVE, "identify:s" + id);
    }
    boolean wasFollowed = followed(current);
    String tier = req.tier() != null ? req.tier() : current.tier();
    boolean active = req.active() != null ? req.active() : Boolean.TRUE.equals(current.active());
    if (req.tier() != null || req.active() != null) {
      sources.setTier(id, tier, active, "ADMIN");
    }
    Source updated = sources.get(id);
    boolean ceased = "CEASED".equals(updated.publicationStatus());
    if (updated.onboardedAt() == null && Boolean.TRUE.equals(updated.active()) && !ceased
        && tier.equals("FOLLOWED")) {
      // same task and dedup key as the seeder, so that it is queued at most once
      queue.enqueue("ONBOARD_SOURCE", "{\"sourceId\":" + id + "}", TaskPriority.BACKGROUND, "onboard:" + id);
    }
    if (!ceased && tier.equals("FOLLOWED")) {
      // the routes registration and discovery suggested are fetched only once an admin promoted the journal
      for (SourceRoute r : routes.forSource(id)) {
        if (r.status().equals("PENDING")) {
          queue.enqueue("VERIFY_ROUTE", "{\"routeId\":" + r.id() + "}", TaskPriority.LIVE, "verify-route:" + r.id());
        }
      }
    }
    if (!wasFollowed && followed(updated)) {
      // a promotion: the journal's feeds are discovered. Automatic: the indexer runs it only while
      // garrulus.discovery.feeds.enabled is true (web cannot read that switch); a queued one is not doubled
      queue.enqueue(DISCOVER_FEEDS, "{\"sourceId\":" + id + ",\"auto\":true}", TaskPriority.BACKGROUND,
          "discover-feeds:" + id);
    }
    return ResponseEntity.ok(views.view(updated));
  }

  /** Active, FOLLOWED and not CEASED. */
  private static boolean followed(@Nullable Source s) {
    return s != null && Boolean.TRUE.equals(s.active()) && "FOLLOWED".equals(s.tier())
        && !"CEASED".equals(s.publicationStatus());
  }

  /**
   * "Discover now": queues {@code DISCOVER_FEEDS} for the journal at LIVE, made by an admin ({@code auto} false), so it
   * runs whatever {@code garrulus.discovery.feeds.enabled} says. Its key {@code discover-feeds:<id>:now} keeps a
   * double click to one task, and keeps it apart from an automatic task of the journal that may wait in the queue (and
   * would do nothing while discovery is switched off) and from the sweep's task at BACKFILL ({@code :manual}), so a
   * click never waits behind either. The indexer skips a journal that is not followed or has a feed route, so a second
   * run of the same journal adds nothing.
   */
  @PostMapping("/api/admin/sources/{id}/discover-feeds")
  @ResponseStatus(HttpStatus.ACCEPTED)
  public Map<String, Long> discoverFeeds(
      @RequestHeader(name = AdminOrcids.TOKEN_HEADER, required = false) @Nullable String given,
      @PathVariable long id) {
    access.check(given);
    if (sources.get(id) == null) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "no source " + id);
    return Map.of("id", queue.enqueue(DISCOVER_FEEDS, "{\"sourceId\":" + id + ",\"auto\":false}", TaskPriority.LIVE,
        "discover-feeds:" + id + ":now"));
  }

  /**
   * The identity locks of the journal's keys and the ISSNs touched, taken before the row lock, in the order the indexer's
   * writers take them (identity locks first, the row after). A fold still takes a second round of identity locks for its
   * partners' keys after a row lock, so a deadlock with it remains possible: Postgres aborts one side (40P01), and a
   * PATCH that loses is not retried here, it answers 500 and the admin sends it again. Released at the end of the
   * PATCH's transaction.
   */
  private void lockIdentity(long id, List<String> add, List<String> remove) {
    Source peek = sources.get(id);
    if (peek == null) return;
    Set<String> keys = new java.util.LinkedHashSet<>();
    for (String i : peek.issns() == null ? List.<String>of() : peek.issns()) keys.add(i);
    if (peek.issnL() != null) keys.add(peek.issnL());
    keys.addAll(add);
    keys.addAll(remove);
    // as the indexer's JournalCompletion.lookupIssns: only valid ISSNs are keys
    List<String> issns = keys.stream().map(Issn::normalise).filter(java.util.Objects::nonNull).distinct().toList();
    links.lockIdentity(issns, peek.openalexId());
  }

  /** The homepage as given: null for JSON null or blank (empties it), else a public http(s) URL or a 400. */
  private @Nullable String homepage(JsonNode v) {
    if (v.isNull()) return null;
    if (!v.isString()) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "homepage must be a string or null");
    String url = v.asString().strip();
    if (url.isEmpty()) return null;
    if (url.length() > MAX_URL) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "homepage is longer than " + MAX_URL + " characters");
    }
    String problem = urlCheck.urlProblem(url);
    if (problem != null) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "homepage " + problem);
    return url;
  }

  /** Valid ISSNs in the hyphenated form, without duplicates; a 400 for any that is not one. */
  private static List<String> issnsToAdd(List<String> raw) {
    Set<String> out = new java.util.LinkedHashSet<>();
    for (String r : raw) {
      String n = Issn.normalise(r);
      if (n == null) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "not a valid ISSN: " + r);
      out.add(n);
    }
    return List.copyOf(out);
  }

  /** Stored ISSNs may carry a wrong check digit, as a service had them: the form is the stored one, not validated. */
  private static List<String> issnsToRemove(List<String> raw) {
    Set<String> out = new java.util.LinkedHashSet<>();
    for (String r : raw) {
      String n = Issn.stored(r);
      if (n != null) out.add(n);
    }
    return List.copyOf(out);
  }

  /**
   * Queues {@code ADD_SOURCE} (202 with the task id). Either {@code openalexId} (S123 or its URL), or {@code issn} and
   * {@code title} for a journal OpenAlex does not have: then a journal that already holds the ISSN is a 409 with its
   * {@code sourceId} and {@code title}, nothing is queued. The 202 of the ISSN form also lists the {@code similar}
   * journals (any tier or status) whose title has the same {@link JournalTitleKey}, for the form to warn about.
   */
  @PostMapping("/api/admin/sources")
  public ResponseEntity<Map<String, Object>> add(
      @RequestHeader(name = AdminOrcids.TOKEN_HEADER, required = false) @Nullable String given,
      @RequestBody AddRequest req) {
    access.check(given);
    if (req.tier() == null || !ADD_TIERS.contains(req.tier())) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "tier must be FOLLOWED or CANDIDATE");
    }
    boolean byIssn = req.issn() != null && !req.issn().isBlank();
    boolean byOpenalex = req.openalexId() != null && !req.openalexId().isBlank();
    if (byIssn && byOpenalex) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "give either openalexId or issn and title");
    }
    if (!byIssn && !byOpenalex) {
      if (req.title() == null && req.homepage() == null) {
        throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
            "give openalexId, or issn and title, or title and homepage");
      }
      return addWithoutIssn(req);
    }
    if (byIssn) return addByIssn(req);
    String openalexId = req.openalexId().strip();
    int slash = openalexId.lastIndexOf('/');
    if (slash >= 0) {
      openalexId = openalexId.substring(slash + 1);
    }
    if (!OPENALEX_ID.matcher(openalexId).matches()) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "openalexId must look like S123");
    }
    String payload = "{\"openalexId\":\"" + openalexId + "\",\"tier\":\"" + req.tier() + "\"}";
    return ResponseEntity.accepted().body(Map.of("id",
        queue.enqueue("ADD_SOURCE", payload, TaskPriority.LIVE, "add-source:" + openalexId)));
  }

  private ResponseEntity<Map<String, Object>> addByIssn(AddRequest req) {
    String issn = Issn.normalise(req.issn());
    if (issn == null) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "issn is not a valid ISSN");
    if (req.title() == null) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "title is required with issn");
    String title = title(req.title());
    List<Source> held = sources.findByIssn(issn);
    if (!held.isEmpty()) {
      return ResponseEntity.status(HttpStatus.CONFLICT).body(Map.of("sourceId", held.getFirst().id(),
          "title", held.getFirst().title()));
    }
    // listed before the task is queued: the indexer may add the journal at once, and it is not its own duplicate
    List<Map<String, Object>> similar = similar(title);
    ObjectNode payload = JSON.createObjectNode().put("issn", issn).put("title", title).put("tier", req.tier());
    long taskId = queue.enqueue("ADD_SOURCE", payload.toString(), TaskPriority.LIVE, "add-source:issn:" + issn);
    return ResponseEntity.accepted().body(Map.of("id", taskId, "similar", similar));
  }

  /** The journals whose title has the same key as this one: id, title and tier; none when the title has no key. */
  private List<Map<String, Object>> similar(String title) {
    String key = JournalTitleKey.of(title);
    if (key == null) return List.of();
    return sources.listTitles().stream().filter(t -> key.equals(JournalTitleKey.of(t.title())))
        .<Map<String, Object>>map(t -> Map.of("id", t.id(), "title", t.title(), "tier", t.tier())).toList();
  }

  /**
   * A journal with neither ISSN nor OpenAlex id: {@code title}, {@code homepage} (a public http(s) URL) and optionally a
   * route, checked as {@code POST /api/admin/sources/{id}/routes} does. One that has the same title key and homepage host
   * is a 409 with its {@code sourceId} and {@code title}. The ADD_SOURCE key names the host and the title key.
   */
  private ResponseEntity<Map<String, Object>> addWithoutIssn(AddRequest req) {
    if (req.title() == null) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "title is required");
    if (req.homepage() == null || req.homepage().isBlank()) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "homepage is required without issn and openalexId");
    }
    String title = title(req.title());
    String titleKey = JournalTitleKey.of(title);
    if (titleKey == null) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "title must contain a letter");
    }
    String homepage = homepage(JSON.valueToTree(req.homepage()));
    String host = HomepageHost.of(homepage);
    if (host == null) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "homepage has no host");
    ObjectNode payload = JSON.createObjectNode().put("title", title).put("homepage", homepage).put("tier", req.tier());
    if (req.route() == null) {
      payload.putNull("route");
    } else {
      String problem = urlCheck.routeProblem(req.route().layer(), req.route().config());
      if (problem != null) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, problem);
      payload.putObject("route").put("layer", req.route().layer()).set("config", req.route().config());
    }
    Source held = sources.findByTitleKeyAndHost(titleKey, host);
    if (held != null) {
      return ResponseEntity.status(HttpStatus.CONFLICT).body(Map.of("sourceId", held.id(), "title", held.title()));
    }
    String key = "add-source:site:" + host + ":" + sha1Hex(titleKey).substring(0, 12);
    return ResponseEntity.accepted().body(Map.of("id",
        queue.enqueue("ADD_SOURCE", payload.toString(), TaskPriority.LIVE, key)));
  }

  private static String sha1Hex(String s) {
    try {
      return java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-1")
          .digest(s.getBytes(java.nio.charset.StandardCharsets.UTF_8)));
    } catch (java.security.NoSuchAlgorithmException e) {
      throw new IllegalStateException(e);
    }
  }

  /** The title stripped and whitespace collapsed; 400 when blank or longer than {@link #MAX_TITLE} code points. */
  static String title(String raw) {
    String t = raw.strip().replaceAll("\\s+", " ");
    if (t.isEmpty()) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "title must not be blank");
    if (t.codePointCount(0, t.length()) > MAX_TITLE) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "title is longer than " + MAX_TITLE + " characters");
    }
    return t;
  }
}

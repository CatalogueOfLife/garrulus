package org.catalogueoflife.garrulus.indexer.zobodat;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpResponse;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.catalogueoflife.garrulus.finder.api.FinderJson;
import org.catalogueoflife.garrulus.indexer.http.PoliteHttp;
import org.catalogueoflife.garrulus.indexer.http.challenge.AnubisSolver;
import org.catalogueoflife.garrulus.indexer.layer.LayerHarvestHandler;
import org.catalogueoflife.garrulus.indexer.layer.LayerMode;
import org.catalogueoflife.garrulus.indexer.layer.html.kit.Pages;
import org.catalogueoflife.garrulus.indexer.layer.html.sites.ZobodatAdapter;
import org.catalogueoflife.garrulus.indexer.registry.IdentityLocks;
import org.catalogueoflife.garrulus.indexer.registry.SourceIdentity;
import org.catalogueoflife.garrulus.indexer.route.VerifyRouteHandler;
import org.catalogueoflife.garrulus.indexer.task.TaskDispatcher;
import org.catalogueoflife.garrulus.indexer.task.TaskHandler;
import org.catalogueoflife.garrulus.indexer.zobodat.ZobodatPages.SeriesPage;
import org.catalogueoflife.garrulus.indexer.zobodat.ZobodatPages.SeriesRef;
import org.catalogueoflife.garrulus.indexer.zobodat.ZobodatPages.Volume;
import org.catalogueoflife.garrulus.store.collection.Collection;
import org.catalogueoflife.garrulus.store.collection.CollectionMapper;
import org.catalogueoflife.garrulus.store.ident.Issn;
import org.catalogueoflife.garrulus.store.route.SourceRoute;
import org.catalogueoflife.garrulus.store.route.SourceRouteMapper;
import org.catalogueoflife.garrulus.store.source.JournalTitleKey;
import org.catalogueoflife.garrulus.store.source.Source;
import org.catalogueoflife.garrulus.store.source.SourceMapper;
import org.catalogueoflife.garrulus.store.source.SourceTitle;
import org.catalogueoflife.garrulus.store.task.Task;
import org.catalogueoflife.garrulus.store.task.TaskMapper;
import org.catalogueoflife.garrulus.store.task.TaskPriority;
import org.catalogueoflife.garrulus.store.task.TaskQueue;
import org.catalogueoflife.garrulus.store.work.Layer;
import org.catalogueoflife.garrulus.store.zobodat.ZobodatSeries;
import org.catalogueoflife.garrulus.store.zobodat.ZobodatSeriesMapper;
import org.jsoup.nodes.Document;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;

/**
 * {@code ZOBODAT_SERIES}, BACKGROUND, payload {@code {"cursor":<series id or null>,"since":<ISO instant>}}: the weekly
 * read of ZOBODAT's series ({@code docs/archive/specs/2026-12-18-zobodat-route-design.md}, section 4), a chain of
 * tasks that each read one series, so every task is short and the one-request-a-second pace of the host spreads over
 * them.
 *
 * <ul>
 *   <li>The task without a cursor reads the series index ({@code publikation_series.php}), stores every series in
 *       {@code zobodat_series} (title, {@code last_seen} = the run's start) and queues the walk.
 *   <li>Every later task reads the next series (by id) that the index listed in this run: its page and, while the last
 *       volume of the page is not before {@code garrulus.first-year}, the further pages of volumes. It stores header and
 *       volumes, maps the series to a journal, adds the journal to the collection {@code zobodat}, creates its route and
 *       queues the next task. A series the index no longer lists is not read.
 * </ul>
 *
 * <p>Mapping, first rule wins: an ISSN of the series matches a journal (ISSN-L through the sibling ISSNs, else plain
 * ISSN, as the registry's identity); the series id is already mapped; the {@link JournalTitleKey} of the title matches
 * exactly one journal; else a journal is created (origin {@code ZOBODAT}, CANDIDATE, ISSNs and homepage as the series
 * gives them; CEASED, reason UNKNOWN and {@code last_issue_year} the newest year when the newest volume is before
 * {@code garrulus.first-year}). A series an admin moved or detached ({@code zobodat_series.admin_set}) is never mapped again: a
 * moved one stays on its journal, a detached one gets none (no journal, route or collection) and is not even read. A series with no volume gets no journal (a mapped one keeps its journal). An existing
 * journal is never re-tiered or ceased: when the newest volume is before the first year, {@code cease_proposed} makes
 * the admin list propose {@code CEASE} for it while it is ACTIVE.
 *
 * <p>The journal joins the curated collection {@code zobodat} (created here when missing, never edited afterwards; a
 * journal the collection excludes is not added again). A journal with a volume since the first year gets the route
 * {@code {"adapter":"zobodat","series":N}} (layer HTML, origin SEED, PENDING) and, for a FOLLOWED or CANDIDATE journal, a
 * {@code VERIFY_ROUTE} for a new route at BACKGROUND: a followed journal's route is then harvested, a candidate's is
 * VERIFIED so that its sampling can read it (a verified route of a candidate is not harvested: the rollout takes the
 * routes of FOLLOWED journals only). A series that gained a volume while its journal is FOLLOWED and its route ACTIVE
 * queues a harvest of that route (the HTML cron does not visit ZOBODAT routes): LIVE for a new volume among the newest two
 * of the listing, BACKFILL (BACKGROUND, key {@code route-backfill:<route id>:<date>}) for one further down, which ZOBODAT
 * digitised late and a LIVE visit would not read. When the ISSNs find another journal than the one the series is mapped
 * to (and not that one among them), the series moves there with its route, and the old journal leaves the collection
 * unless another series still maps to it.
 *
 * <p>The task waits (the handler is not {@link #enabled()}) while {@code garrulus.zobodat.enabled} is off: nothing is
 * requested from zobodat.at then. Idempotent; a series that fails is retried with its task, the run goes on only when it
 * is read.
 */
@Component
public class ZobodatSeriesHandler implements TaskHandler {

  public static final String TYPE = "ZOBODAT_SERIES";
  /** The slug of the collection the series' journals join. */
  public static final String COLLECTION_SLUG = "zobodat";
  /** The origin of the collection members and of the journals this job creates. */
  public static final String ORIGIN = "ZOBODAT";
  /** The dedup key of the first task (the series index). */
  public static final String START_KEY = "zobodat-series:start";

  static final String ACCEPT_HTML = "text/html, application/xhtml+xml;q=0.9, */*;q=0.1";
  /** A series page lists 100 volumes; more pages than this (5000 volumes) is a site gone wrong. */
  static final int MAX_PAGES = 50;
  static final long TITLES_TTL_MILLIS = 30 * 60 * 1000L;
  private static final int FIRST_RUN_DAYS = 120;
  private static final int OVERLAP_DAYS = 3;
  private static final Logger LOG = LoggerFactory.getLogger(ZobodatSeriesHandler.class);

  private final ZobodatProperties props;
  private final PoliteHttp http;
  private final ZobodatSeriesMapper series;
  private final SourceMapper sources;
  private final SourceIdentity identity;
  private final IdentityLocks locks;
  private final SourceRouteMapper routes;
  private final CollectionMapper collections;
  private final TaskQueue queue;
  private final TaskMapper tasks;
  private final TransactionTemplate tx;
  private final Clock clock;
  private final int firstYear;
  private final int maxAttempts;

  /** The journals by {@link JournalTitleKey}, loaded once per run (and after 30 minutes), for the title rule. */
  private record Titles(long loaded, Map<String, List<Long>> byKey) {}

  private volatile @Nullable Titles titles;

  public ZobodatSeriesHandler(ZobodatProperties props, PoliteHttp http, ZobodatSeriesMapper series, SourceMapper sources,
      SourceIdentity identity, IdentityLocks locks, SourceRouteMapper routes, CollectionMapper collections,
      TaskQueue queue, TaskMapper tasks, TransactionTemplate tx, Clock clock,
      @Value("${garrulus.first-year:2000}") int firstYear,
      @Value("${garrulus.indexer.max-attempts:5}") int maxAttempts) {
    this.props = props;
    this.http = http;
    this.series = series;
    this.sources = sources;
    this.identity = identity;
    this.locks = locks;
    this.routes = routes;
    this.collections = collections;
    this.queue = queue;
    this.tasks = tasks;
    this.tx = tx;
    this.clock = clock;
    this.firstYear = firstYear;
    this.maxAttempts = maxAttempts;
  }

  @Override
  public String type() {
    return TYPE;
  }

  @Override
  public boolean enabled() {
    return props.enabled();
  }

  /** The payload of the task that starts a run: the series index is read first. */
  public static String startPayload() {
    return "{\"cursor\":null}";
  }

  @Override
  public void handle(Task task) throws IOException {
    if (!props.enabled()) return; // the dispatcher does not claim the task while the switch is off; defence for a direct call
    JsonNode p = FinderJson.mapper().readTree(task.payload());
    JsonNode c = p.path("cursor");
    if (c.isMissingNode() || c.isNull()) {
      readIndex(task);
      return;
    }
    String since = p.path("since").asString("");
    if (since.isBlank()) throw new IllegalArgumentException(TYPE + " needs a since time: " + task.payload());
    walk(task, c.asInt(), Instant.parse(since));
  }

  // ---- the index

  /**
   * The start of a run. {@code since} comes from the task (its creation time), so a task delivered again yields the same
   * keys: it finds its run already stored and does nothing. It also does nothing while another {@code ZOBODAT_SERIES} task
   * is live (a walk under way, a second start): one run at a time, every series page read once.
   */
  private void readIndex(Task task) throws IOException {
    if (tasks.countLive(TYPE, null) > 1) {
      LOG.info("ZOBODAT series run not started: another {} task is queued or running", TYPE);
      return;
    }
    Instant since = (task.created() != null ? task.created() : clock.instant()).truncatedTo(ChronoUnit.MICROS);
    if (series.countSeenAt(since) > 0) {
      LOG.info("ZOBODAT series run of {} was started already", since);
      return;
    }
    Document index = fetch(base().resolve("publikation_series.php"));
    List<SeriesRef> refs = ZobodatPages.series(index);
    if (refs.isEmpty()) throw new IOException("the ZOBODAT series index lists no series");
    // the series and the first walk task are stored together: a crash between them cannot leave a run with no walk
    tx.executeWithoutResult(s -> {
      for (SeriesRef r : refs) series.seen(r.id(), r.title(), since);
      enqueueNext(0, since, task.priority());
    });
    titles = null; // the title rule reads the journals as they are at the start of a run
    LOG.info("ZOBODAT series index: {} series listed", refs.size());
  }

  // ---- one series

  private void walk(Task task, int cursor, Instant since) throws IOException {
    ZobodatSeries row = series.next(cursor, since);
    if (row == null) {
      LOG.info("ZOBODAT series run of {} done after series {}", since, cursor);
      return;
    }
    if (row.readAt() != null && !row.readAt().isBefore(since)) {
      LOG.info("ZOBODAT series {} was read in this run already", row.seriesId()); // a task delivered again
    } else if (row.adminSet() && row.sourceId() == null) {
      LOG.info("ZOBODAT series {} was detached by an admin: not read", row.seriesId());
    } else {
      try {
        read(row);
      } catch (IOException | RuntimeException e) {
        // a series that cannot be read must not stop the run: on the last attempt (or for an error no retry can cure) it is
        // noted on its row and the walk goes on; before that the task is retried as any task
        if (task.attempts() < maxAttempts && !TaskDispatcher.nonRetryable(e)) throw e;
        String error = e.toString();
        series.setError(row.seriesId(), error.length() <= 500 ? error : error.substring(0, 500));
        LOG.warn("ZOBODAT series {} ({}) not read, the run goes on: {}", row.seriesId(), row.title(), error);
      }
    }
    enqueueNext(row.seriesId(), since, task.priority());
  }

  private void enqueueNext(int cursor, Instant since, TaskPriority priority) {
    queue.enqueue(TYPE, "{\"cursor\":" + cursor + ",\"since\":\"" + since + "\"}", priority,
        "zobodat-series:" + since.toEpochMilli() + ":" + cursor);
  }

  private void read(ZobodatSeries row) throws IOException {
    URI url = base().resolve("publikation_series.php?id=" + row.seriesId());
    SeriesPage head = null;
    List<Volume> volumes = new ArrayList<>();
    URI at = url;
    for (int page = 0; at != null; page++) {
      if (page >= MAX_PAGES) throw new IOException("series " + row.seriesId() + " has more than " + MAX_PAGES + " pages");
      Document doc;
      try {
        doc = fetch(at);
      } catch (Gone e) {
        if (page == 0) {
          series.setOutcome(row.seriesId(), "GONE");
          LOG.warn("ZOBODAT series {} ({}): the page is gone ({})", row.seriesId(), row.title(), e.getMessage());
          return;
        }
        throw new IOException(e.getMessage()); // a later page that vanishes is a failure of this read
      }
      SeriesPage sp = ZobodatPages.series(doc, at);
      if (head == null) {
        // a page with neither a title nor volumes is not the series page (a refusal, an error page): a failure, never
        // data that would empty the stored volumes and ISSNs
        if (sp.title().isBlank() && sp.volumes().isEmpty()) {
          throw new IOException("the page of series " + row.seriesId() + " has neither a title nor volumes");
        }
        head = sp;
      }
      volumes.addAll(sp.volumes());
      Volume last = sp.volumes().isEmpty() ? null : sp.volumes().getLast();
      // older volumes are read only while the page still reaches the first year (a volume without a year may be recent)
      boolean more = sp.next() != null && last != null && (last.year() == null || last.year() >= firstYear);
      at = more ? sp.next() : null;
    }
    store(row, head, volumes);
  }

  private void store(ZobodatSeries row, SeriesPage head, List<Volume> volumes) {
    Integer newest = null;
    Integer oldest = null;
    for (Volume v : volumes) {
      if (v.year() == null) continue;
      if (newest == null || v.year() > newest) newest = v.year();
      if (oldest == null || v.year() < oldest) oldest = v.year();
    }
    String title = head.title().isBlank() ? row.title() : head.title();
    List<String> issns = new ArrayList<>();
    for (String i : head.issns()) {
      String n = Issn.normalise(i);
      if (n != null && !issns.contains(n)) issns.add(n);
    }
    String homepage = head.homepage() == null ? null : head.homepage().toString();
    boolean ceaseProposed = newest != null && newest < firstYear;
    Integer fNewest = newest;
    Integer fOldest = oldest;
    // one transaction: the saved volume list, the mapping, the route and the live harvest of a gained volume stand or fall
    // together, so a failure in between cannot lose the "new volume" signal (the HTML cron does not visit these routes)
    tx.executeWithoutResult(s -> {
      ZobodatSeries before = series.get(row.seriesId());
      Gained gained = gained(before, volumes);
      series.saveRead(new ZobodatSeries(row.seriesId(), title, issns, homepage, volumesJson(volumes), fNewest, fOldest,
          null, null, ceaseProposed, row.firstSeen(), row.lastSeen(), null, row.lastChanged(), null, false));
      if (before != null && before.adminSet()) {
        // an admin's decision stands: a moved series stays on its journal, a detached one gets none (no journal, route or
        // collection); only a moved one is followed on (route, live harvest of a gained volume)
        Long held = before.sourceId();
        if (held != null) {
          joinCollection(held);
          afterMapping(row.seriesId(), held, fNewest, gained);
        }
        return;
      }
      if (volumes.isEmpty() && (before == null || before.sourceId() == null)) {
        series.setOutcome(row.seriesId(), "NO_VOLUMES");
        return;
      }
      Long sourceId = map(row.seriesId(), before, title, issns, homepage, fNewest);
      if (sourceId != null) afterMapping(row.seriesId(), sourceId, fNewest, gained);
    });
  }

  /**
   * What a read gained: {@code top}, a new volume among the newest {@link ZobodatAdapter#REREAD} of the route's listing (the
   * volumes from the first year on, newest first), which a LIVE visit reads; {@code below}, a new volume further down
   * (ZOBODAT digitises older volumes late), which only the route's BACKFILL reads.
   */
  record Gained(boolean top, boolean below) {
    static final Gained NONE = new Gained(false, false);

    boolean any() {
      return top || below;
    }
  }

  /**
   * The volumes of this read that the stored list lacks. A volume of a year before the first year is no news (ZOBODAT
   * digitises old ones all the time); nor is any volume of a series whose volumes were never stored (its {@code read_at}
   * may come from a failed or GONE read).
   */
  private Gained gained(@Nullable ZobodatSeries before, List<Volume> volumes) {
    Set<Integer> known = volumeIds(before);
    if (before == null || before.readAt() == null || known.isEmpty()) return Gained.NONE;
    boolean top = false;
    boolean below = false;
    int position = 0;
    for (Volume v : volumes) {
      if (v.year() != null && v.year() < firstYear) continue; // not in the route's listing
      if (!known.contains(v.id())) {
        if (position < ZobodatAdapter.REREAD) top = true; else below = true;
      }
      position++;
    }
    return new Gained(top, below);
  }

  private static Set<Integer> volumeIds(@Nullable ZobodatSeries s) {
    Set<Integer> ids = new HashSet<>();
    if (s == null) return ids;
    for (JsonNode v : FinderJson.mapper().readTree(s.volumes())) ids.add(v.path("id").asInt());
    return ids;
  }

  private static String volumesJson(List<Volume> volumes) {
    ArrayNode a = FinderJson.mapper().createArrayNode();
    for (Volume v : volumes) {
      var o = a.addObject();
      o.put("id", v.id());
      o.put("label", v.label());
      if (v.year() == null) o.putNull("year"); else o.put("year", v.year());
      o.put("title", v.title());
    }
    return FinderJson.mapper().writeValueAsString(a);
  }

  // ---- the journal

  /** Maps the series to its journal (creating one) and records it; inside the transaction of {@link #store}. */
  private @Nullable Long map(int seriesId, @Nullable ZobodatSeries before, String title, List<String> issns, @Nullable String homepage,
      @Nullable Integer newest) {
    Long current = before == null ? null : before.sourceId();
    String outcome = null;
    Source journal = null;
    if (!issns.isEmpty()) {
      locks.lock(issns, (String) null); // serialises with the registry's offers of the same ISSNs
      List<Source> found = identity.findAll(issns);
      if (!found.isEmpty()) {
        // the journal the series is mapped to stays when the ISSNs find it among others
        journal = found.stream().filter(f -> current != null && current.equals(f.id())).findFirst().orElse(found.getFirst());
        outcome = "ISSN";
      }
    }
    if (journal == null && current != null) {
      journal = sources.get(current);
      outcome = "SERIES";
    }
    if (journal == null) {
      List<Long> ids = titleIds(JournalTitleKey.of(title));
      if (ids.size() == 1) {
        journal = sources.get(ids.getFirst());
        outcome = "TITLE";
      }
    }
    if (journal == null) {
      journal = create(title, issns, homepage, newest);
      outcome = "NEW";
    }
    long id = journal.id();
    // a mapping that is unchanged keeps how it was found
    String kept = before == null ? null : before.outcome();
    boolean same = current != null && current == id;
    series.setSource(seriesId, id,
        same && kept != null && !"NO_VOLUMES".equals(kept) && !"GONE".equals(kept) ? kept : outcome);
    joinCollection(id);
    if (current != null && !same) remapped(seriesId, current, id);
    return id;
  }

  /**
   * The series left journal {@code from} for {@code to} (its ISSNs now find another journal): its route moves along with
   * its status and harvest state, as an admin's MOVE does (a duplicate on {@code to} drops the one of {@code from}), and
   * {@code from} leaves the collection unless another series is still mapped to it or it is no ZOBODAT member (an
   * admin's or a rule's member stays).
   */
  private void remapped(int seriesId, long from, long to) {
    if (routes.moveZobodatRoute(seriesId, from, to) == 0) routes.deleteZobodatRoute(seriesId, from);
    Collection c = collections.bySlug(COLLECTION_SLUG);
    if (c != null && series.forSource(from).isEmpty() && ORIGIN.equals(collections.memberOrigin(c.id(), from))) {
      collections.removeMember(c.id(), from);
    }
    LOG.info("ZOBODAT series {}: moved from journal {} to journal {} (its ISSNs), with its route", seriesId, from, to);
  }

  private Source create(String title, List<String> issns, @Nullable String homepage, @Nullable Integer newest) {
    String issnL = issns.isEmpty() ? null : locks.lock(issns, (String) null);
    Source row = new Source(null, null, issnL, issns, title, null, null, null, null, null, ORIGIN, null, null, null, null,
        null, null, null, null, null, null, null, null, null, null, null, null, null, null);
    long id = sources.insertCandidate(row);
    if (homepage != null) sources.setHomepageIfUnset(id, homepage);
    if (newest != null && newest < firstYear) series.ceaseNew(id, newest);
    String key = JournalTitleKey.of(title);
    Titles t = titles;
    if (key != null && t != null) t.byKey().computeIfAbsent(key, k -> new ArrayList<>()).add(id);
    LOG.info("ZOBODAT series {}: journal {} created", title, id);
    return sources.get(id);
  }

  private List<Long> titleIds(@Nullable String key) {
    if (key == null) return List.of();
    return titles().byKey().getOrDefault(key, List.of());
  }

  private synchronized Titles titles() {
    Titles t = titles;
    long now = clock.millis();
    if (t == null || now - t.loaded() > TITLES_TTL_MILLIS) {
      Map<String, List<Long>> byKey = new HashMap<>();
      for (SourceTitle s : sources.listTitles()) {
        String k = JournalTitleKey.of(s.title());
        if (k != null) byKey.computeIfAbsent(k, x -> new ArrayList<>()).add(s.id());
      }
      t = new Titles(now, byKey);
      titles = t;
    }
    return t;
  }

  private void joinCollection(long sourceId) {
    Collection c = collections.bySlug(COLLECTION_SLUG);
    long id;
    if (c == null) {
      id = collections.insert(new Collection(0, COLLECTION_SLUG, "CURATED", null, "ZOBODAT",
          "Publication series of ZOBODAT, the Zoological-Botanical Database (zobodat.at), whose literature Garrulus reads"
              + " with ZOBODAT's agreement.",
          "https://www.zobodat.at/", false));
    } else {
      id = c.id();
    }
    if (collections.exclusions(id).contains(sourceId)) return; // an admin removed it: never added again
    collections.addMember(id, sourceId, ORIGIN);
  }

  /**
   * The route of the series and, for a gained volume, its harvest (LIVE for a new volume among the newest, BACKFILL for
   * one further down); inside the transaction of {@link #store}.
   */
  private void afterMapping(int seriesId, long sourceId, @Nullable Integer newest, Gained gained) {
    if (newest == null || newest < firstYear) return;
    String config = "{\"adapter\":\"zobodat\",\"series\":" + seriesId + "}";
    Long created = routes.insertIfAbsent(new SourceRoute(0, sourceId, Layer.HTML.name(), config, "PENDING", "SEED", null,
        null, null, null, null, null));
    Source journal = sources.get(sourceId);
    // a new route is verified at once, as SEED routes of the seed file are: a followed journal's route to be harvested,
    // a candidate's to be sampled (SAMPLE_SOURCE reads only VERIFIED or ACTIVE routes). A verified candidate route is
    // not harvested: the rollout takes the routes of FOLLOWED journals only, and the promotion leaves it as it is
    if (created != null && journal != null && Set.of("FOLLOWED", "CANDIDATE").contains(journal.tier())) {
      VerifyRouteHandler.enqueue(queue, created, TaskPriority.BACKGROUND);
    }
    if (!gained.any()) return;
    if (journal == null || !"FOLLOWED".equals(journal.tier()) || !Boolean.TRUE.equals(journal.active())) return;
    for (SourceRoute r : routes.forSource(sourceId)) {
      if (!Layer.HTML.name().equals(r.layer()) || !"ACTIVE".equals(r.status()) || !isSeries(r.config(), seriesId)) continue;
      if (gained.top()) liveHarvest(r, sourceId);
      if (gained.below()) backfillHarvest(r, sourceId);
    }
  }

  private static boolean isSeries(String config, int seriesId) {
    JsonNode c = FinderJson.mapper().readTree(config);
    return "zobodat".equals(c.path("adapter").asString("")) && c.path("series").asInt(-1) == seriesId;
  }

  private void liveHarvest(SourceRoute r, long sourceId) {
    String scope = "r" + r.id();
    String type = "HARVEST_" + Layer.HTML.name();
    if (tasks.countLiveJob(type, scope, LayerMode.LIVE.name()) > 0) return; // the running one reads the new volume too
    LocalDate today = LocalDate.now(clock.withZone(ZoneOffset.UTC));
    LocalDate from = r.lastOk() == null ? today.minusDays(FIRST_RUN_DAYS)
        : LocalDate.ofInstant(r.lastOk(), ZoneOffset.UTC).minusDays(OVERLAP_DAYS);
    queue.enqueue(type, LayerHarvestHandler.firstPayload(scope, r.id(), List.of(sourceId), from, null, LayerMode.LIVE),
        TaskPriority.LIVE, LayerHarvestHandler.key(Layer.HTML, scope, LayerMode.LIVE, from, null));
    LOG.info("ZOBODAT route {}: a new volume, live harvest queued", r.id());
  }

  /**
   * A new volume below the newest ones (digitised late): a LIVE visit reads only the newest volumes and the new ones above
   * the topmost it holds, so the route's BACKFILL is queued, which reads exactly the volumes it does not hold from the
   * first year on. BACKGROUND, key {@code route-backfill:<route id>:<date>}; not while a BACKFILL of the route is queued
   * or running (it reads the volume too).
   */
  private void backfillHarvest(SourceRoute r, long sourceId) {
    String scope = "r" + r.id();
    String type = "HARVEST_" + Layer.HTML.name();
    if (tasks.countLiveJob(type, scope, LayerMode.BACKFILL.name()) > 0) return;
    LocalDate today = LocalDate.now(clock.withZone(ZoneOffset.UTC));
    queue.enqueue(type, LayerHarvestHandler.firstPayload(scope, r.id(), List.of(sourceId), LocalDate.of(firstYear, 1, 1),
        today, LayerMode.BACKFILL), TaskPriority.BACKGROUND, "route-backfill:" + r.id() + ":" + today);
    LOG.info("ZOBODAT route {}: an older volume was added, its backfill queued", r.id());
  }

  // ---- the site

  private URI base() {
    String b = props.baseUrl().strip();
    return URI.create(b.endsWith("/") ? b : b + "/");
  }

  /** The page's own 404 or 410: the series is gone, not the run broken. */
  private static final class Gone extends IOException {
    Gone(String message) {
      super(message);
    }
  }

  /** A page of the site; an Anubis page (a refusal that came back as content) is an I/O failure. */
  private Document fetch(URI url) throws IOException {
    HttpResponse<byte[]> resp = http.get(url, Map.of("Accept", ACCEPT_HTML));
    int status = resp.statusCode();
    if (status == 404 || status == 410) throw new Gone("HTTP " + status + " from " + PoliteHttp.redact(url));
    if (status < 200 || status >= 300) throw new IOException("HTTP " + status + " from " + PoliteHttp.redact(url));
    Document doc = Pages.parse(resp.body() == null ? new byte[0] : resp.body(),
        resp.headers().firstValue("Content-Type").orElse(null), resp.uri() != null ? resp.uri() : url, null);
    if (AnubisSolver.isChallengePage(doc.outerHtml())) {
      throw new IOException("ZOBODAT answered an Anubis page instead of " + PoliteHttp.redact(url));
    }
    return doc;
  }
}

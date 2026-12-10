package org.catalogueoflife.garrulus.indexer.source;

import java.time.Clock;
import java.util.List;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.catalogueoflife.garrulus.finder.api.FinderJson;
import org.catalogueoflife.garrulus.indexer.openalex.OpenAlexClient;
import org.catalogueoflife.garrulus.indexer.registry.Candidate;
import org.catalogueoflife.garrulus.indexer.registry.CandidateRegistry;
import org.catalogueoflife.garrulus.indexer.registry.Deadlock;
import org.catalogueoflife.garrulus.indexer.registry.IdentityLocks;
import org.catalogueoflife.garrulus.indexer.registry.SeedUpsert;
import org.catalogueoflife.garrulus.indexer.stats.DisciplineService;
import org.catalogueoflife.garrulus.indexer.task.TaskHandler;
import org.catalogueoflife.garrulus.store.ident.Issn;
import org.catalogueoflife.garrulus.store.registry.SourceSignalMapper;
import org.catalogueoflife.garrulus.store.route.SourceRoute;
import org.catalogueoflife.garrulus.store.route.SourceRouteMapper;
import org.catalogueoflife.garrulus.store.source.HomepageHost;
import org.catalogueoflife.garrulus.store.source.JournalTitleKey;
import org.catalogueoflife.garrulus.store.source.Source;
import org.catalogueoflife.garrulus.store.source.SourceMapper;
import org.catalogueoflife.garrulus.store.task.Task;
import org.catalogueoflife.garrulus.store.task.TaskPriority;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;

/**
 * {@code ADD_SOURCE}, payload {@code {"openalexId":"S…","tier":"CORE|BROAD|CANDIDATE"}}: an admin adds a journal. The row
 * gets origin MANUAL and the admin's tier ({@code tier_set_by} ADMIN, so seeding never changes it again); CORE and
 * BROAD sources are queued for onboarding. Written through {@link SeedUpsert}: a candidate the registry already holds
 * for the journal is adopted, and any other duplicate folds into it. An OpenAlex id that is an alias of a journal (a
 * journal merged into it) gives the admin's tier to that journal; the removed source is not read.
 *
 * <p>A journal OpenAlex does not have comes as {@code {"issn":"…","title":"…","tier":"…"}}: offered to the
 * {@link CandidateRegistry} (origin and signal MANUAL, key {@code admin}), which finds the journal holding the ISSN or
 * creates it and queues {@code IDENTIFY_SOURCE}; then the admin's tier, and the admin's title for a journal the offer
 * created (or one whose title is still a placeholder). Its onboarding waits for a route when it has one, else it is a
 * Crossref pass ({@code ONBOARD_SOURCE}).
 *
 * <p>A journal with neither ISSN nor OpenAlex id comes as {@code {"title","homepage","tier","route":{"layer","config"}|
 * null}} (read by the missing {@code issn} and {@code openalexId}): inserted directly (the registry needs a key), with the
 * admin's title, homepage and tier, a MANUAL signal, and the route PENDING with origin ADMIN. A journal with the same
 * title key and homepage host is left alone. Nothing is identified or onboarded (no keys; no ISSN for a Crossref pass):
 * a CORE or BROAD journal's route is verified at once, and its onboarding pass onboards it; a CANDIDATE's route waits
 * for the promotion.
 */
@Component
public class AddSourceHandler implements TaskHandler {

  public static final String TYPE = "ADD_SOURCE";
  private static final Logger LOG = LoggerFactory.getLogger(AddSourceHandler.class);
  private static final Set<String> TIERS = Set.of("CORE", "BROAD", "CANDIDATE");

  private final OpenAlexClient client;
  private final SourceMapper sources;
  private final SourceSeeder seeder;
  private final DisciplineService disciplines;
  private final SeedUpsert upsert;
  private final CandidateRegistry registry;
  private final TransactionTemplate tx;
  private final SourceRouteMapper routes;
  private final SourceSignalMapper signals;
  private final IdentityLocks locks;
  private final Clock clock;

  public AddSourceHandler(OpenAlexClient client, SourceMapper sources, SourceSeeder seeder,
      DisciplineService disciplines, SeedUpsert upsert, CandidateRegistry registry, TransactionTemplate tx,
      SourceRouteMapper routes, SourceSignalMapper signals, IdentityLocks locks, Clock clock) {
    this.clock = clock;
    this.locks = locks;
    this.routes = routes;
    this.signals = signals;
    this.upsert = upsert;
    this.registry = registry;
    this.tx = tx;
    this.disciplines = disciplines;
    this.client = client;
    this.sources = sources;
    this.seeder = seeder;
  }

  @Override
  public String type() {
    return TYPE;
  }

  @Override
  public void handle(Task task) {
    JsonNode payload = FinderJson.mapper().readTree(task.payload());
    String tier = payload.path("tier").asString("");
    if (payload.has("issn")) {
      addByIssn(payload, tier, task);
      return;
    }
    if (payload.has("homepage") && !payload.has("openalexId")) {
      addWithoutIssn(payload, tier, task);
      return;
    }
    String id = SourceSeeder.bareId(payload.path("openalexId").asString(""));
    if (id.isEmpty() || !TIERS.contains(tier)) {
      throw new IllegalArgumentException("ADD_SOURCE needs openalexId and a tier of CORE, BROAD or CANDIDATE: "
          + task.payload());
    }
    Source viaAlias = sources.findByOpenalexId(id);
    if (viaAlias != null && !id.equals(viaAlias.openalexId())) { // an alias of a journal: the kept journal is meant
      promoteKept(viaAlias.id(), id, tier);
      return;
    }
    JsonNode node = client.source(id).orElseThrow(() -> new IllegalArgumentException("Unknown OpenAlex source " + id));
    // upsertSeed leaves the tier of an existing row alone; an admin's choice always wins, written before the fold so a
    // candidate the registry already held as a duplicate folds into the admin's journal
    SeedUpsert.Seeded seeded = upsert.upsert(id,
        keep -> SourceSeeder.build(node, id, tier, "MANUAL", "ADMIN", null, keep),
        (sid, before) -> sources.setTier(sid, tier, true, "ADMIN"));
    if (seeded.viaAlias()) { // merged into a journal since the check above
      promoteKept(seeded.sourceId(), id, tier);
      return;
    }
    long sourceId = seeded.sourceId();
    disciplines.applyOpenAlex(sourceId, node);
    if (!"CANDIDATE".equals(tier)) {
      seeder.enqueueOnboarding(sourceId);
    }
    if (tier.equals("CORE") || tier.equals("BROAD")) seeder.verifyPendingRoutes(sourceId);
  }

  /**
   * The OpenAlex id is an alias of the journal {@code keptId}: it is that journal the admin means, so the admin's tier
   * goes to it as for a known journal (the removed source is not read and writes nothing), then its onboarding and
   * pending routes as after any promotion.
   */
  private void promoteKept(long keptId, String alias, String tier) {
    LOG.info("ADD_SOURCE: {} is an alias of source {}, the tier {} applies to that journal", alias, keptId, tier);
    try {
      tx.executeWithoutResult(status -> {
        Source kept = sources.get(keptId);
        if (kept == null) throw new IllegalStateException("Source " + keptId + " vanished; ADD_SOURCE of " + alias
            + " is tried again");
        locks.lockJournal(kept, alias);
        sources.setTier(keptId, tier, true, "ADMIN");
      });
    } catch (RuntimeException e) {
      if (Deadlock.is(e)) throw Deadlock.defer(e, clock); // lost a deadlock: deferred shortly, no attempt used
      throw e;
    }
    if (!"CANDIDATE".equals(tier)) seeder.enqueueOnboarding(keptId);
    if (tier.equals("CORE") || tier.equals("BROAD")) seeder.verifyPendingRoutes(keptId);
  }

  private void addByIssn(JsonNode payload, String tier, Task task) {
    String issn = Issn.normalise(payload.path("issn").asString(""));
    String title = payload.path("title").asString("").strip();
    if (issn == null || title.isEmpty() || !TIERS.contains(tier)) {
      throw new IllegalArgumentException("ADD_SOURCE needs a valid issn, a title and a tier of CORE, BROAD or "
          + "CANDIDATE: " + task.payload());
    }
    // one transaction: the IDENTIFY_SOURCE the offer queues for a new journal runs only after the admin's tier is
    // written, so its fold sees a curated journal (never a foldable candidate)
    Long sourceId = tx.execute(status -> {
      CandidateRegistry.Offer offer = registry.offer(new Candidate("MANUAL", "admin", List.of(issn), title, null,
          null, null, "{}", List.of(), null), TaskPriority.LIVE);
      if (offer == null) throw new IllegalStateException("The registry refused ISSN " + issn);
      Source s = sources.get(offer.sourceId());
      // a journal that was already there keeps its title unless it is still a placeholder (an ISSN)
      if (offer.created() || Issn.normalise(s.title()) != null) sources.setTitleByAdmin(s.id(), title);
      sources.setTier(s.id(), tier, true, "ADMIN");
      return s.id();
    });
    if (!"CANDIDATE".equals(tier)) seeder.enqueueOnboarding(sourceId);
    if (tier.equals("CORE") || tier.equals("BROAD")) seeder.verifyPendingRoutes(sourceId);
  }

  private void addWithoutIssn(JsonNode payload, String tier, Task task) {
    String title = payload.path("title").asString("").strip();
    String homepage = payload.path("homepage").asString("").strip();
    String titleKey = JournalTitleKey.of(title);
    String host = HomepageHost.of(homepage);
    JsonNode route = payload.path("route");
    boolean hasRoute = route.isObject();
    if (titleKey == null || host == null || !TIERS.contains(tier) || (hasRoute
        && (!route.path("layer").isString() || route.path("layer").asString().isBlank()
            || !route.path("config").isObject()))) {
      throw new IllegalArgumentException("ADD_SOURCE needs a title, a homepage with a host, a tier of CORE, BROAD or "
          + "CANDIDATE and a route with layer and config, or none: " + task.payload());
    }
    Long sourceId = tx.execute(status -> {
      Source known = sources.findByTitleKeyAndHost(titleKey, host);
      if (known != null) {
        LOG.info("ADD_SOURCE: journal {} ({}) already has the title and the host {}: nothing added", known.id(),
            known.title(), host);
        return null;
      }
      long id = sources.insertManual(new Source(null, null, null, null, title, null, null, null, null, tier, null,
          null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null,
          homepage));
      signals.upsert(id, "MANUAL", "admin", "{}");
      if (hasRoute) {
        routes.insertIfAbsent(new SourceRoute(0, id, route.path("layer").asString(), route.path("config").toString(),
            "PENDING", "ADMIN", null, null, null, null, null, null));
      }
      return id;
    });
    if (sourceId != null && !tier.equals("CANDIDATE")) seeder.verifyPendingRoutes(sourceId);
  }
}

package org.catalogueoflife.garrulus.indexer.source;

import java.net.URI;
import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import org.catalogueoflife.garrulus.indexer.openalex.OpenAlexClient;
import org.catalogueoflife.garrulus.indexer.openalex.OpenAlexClassifications;
import org.catalogueoflife.garrulus.indexer.openalex.OpenAlexClient.GroupCount;
import org.catalogueoflife.garrulus.indexer.registry.SeedUpsert;
import org.catalogueoflife.garrulus.indexer.stats.DisciplineService;
import org.catalogueoflife.garrulus.store.ident.Issn;
import org.catalogueoflife.garrulus.store.registry.SourceSignalMapper;
import org.catalogueoflife.garrulus.store.source.Source;
import org.catalogueoflife.garrulus.indexer.lookup.FeedDiscoveryTrigger;
import org.catalogueoflife.garrulus.indexer.route.VerifyRouteHandler;
import org.catalogueoflife.garrulus.store.route.SourceRouteMapper;
import org.catalogueoflife.garrulus.store.source.SourceMapper;
import org.catalogueoflife.garrulus.store.task.TaskPriority;
import org.catalogueoflife.garrulus.store.task.TaskQueue;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.catalogueoflife.garrulus.finder.api.FinderJson;
import tools.jackson.databind.JsonNode;

/**
 * Builds the journal registry from OpenAlex: counts the articles of the last three years per journal in the taxonomy
 * topics and in the broad subfields, and sets the tier from the counts and their share of all the journal's articles.
 * Tiers set by an admin are never touched. Each journal is written through {@link SeedUpsert} (locked find, adoption of
 * an ISSN-only candidate, upsert, fold of duplicates). An OpenAlex source that is an alias of a journal (merged into
 * it) only adds its {@code SEED_TOPIC} signal, under its own key, to the kept journal.
 */
public class SourceSeeder {

  private static final Logger LOG = LoggerFactory.getLogger(SourceSeeder.class);

  /** The harvested subfield vocabulary. */
  static final List<String> SUBFIELDS = List.of("1105", "1109", "1103", "1104", "1110", "1911", "2404", "2405", "2303");
  static final int TOTALS_BATCH = 50;
  static final int YEARS = 3;
  /** The group-by page size of OpenAlex; a keyless client sees no more than one page. */
  private static final int PAGE = 200;

  public record SeedReport(int core, int broad, int candidate, int skipped, boolean truncated) {
  }

  private final OpenAlexClient client;
  private final SourceMapper sources;
  private final SourceRouteMapper routes;
  private final TaskQueue queue;
  private final SeedProperties props;
  private final Clock clock;
  private final DisciplineService disciplines;
  private final SeedUpsert upsert;
  private final SourceSignalMapper signals;
  private final boolean paging;
  private final @Nullable FeedDiscoveryTrigger feedDiscovery;

  /** As below, without feed discovery triggers. */
  public SourceSeeder(OpenAlexClient client, SourceMapper sources, SourceRouteMapper routes, TaskQueue queue,
      SeedProperties props, Clock clock, DisciplineService disciplines, SeedUpsert upsert,
      SourceSignalMapper signals, boolean paging) {
    this(client, sources, routes, queue, props, clock, disciplines, upsert, signals, paging, null);
  }

  /**
   * @param paging true with an API key, when group-by calls return all pages
   * @param feedDiscovery queues feed discovery for a promoted journal (when switched on); null: none
   */
  public SourceSeeder(OpenAlexClient client, SourceMapper sources, SourceRouteMapper routes, TaskQueue queue,
      SeedProperties props, Clock clock, DisciplineService disciplines, SeedUpsert upsert,
      SourceSignalMapper signals, boolean paging, @Nullable FeedDiscoveryTrigger feedDiscovery) {
    this.feedDiscovery = feedDiscovery;
    this.routes = routes;
    this.upsert = upsert;
    this.signals = signals;
    this.disciplines = disciplines;
    this.client = client;
    this.sources = sources;
    this.queue = queue;
    this.props = props;
    this.clock = clock;
    this.paging = paging;
  }

  public SeedReport seed() {
    for (String topic : props.taxonomyTopics()) {
      if (client.topic(topic).isEmpty()) LOG.warn("configured taxonomy topic {} is unknown to OpenAlex", topic);
    }
    String window = "from_publication_date:" + LocalDate.now(clock).minusYears(YEARS)
        + ",type:article,primary_location.source.type:journal";
    List<GroupCount> taxGroups = client.groupBy(window + ",primary_topic.id:" + String.join("|", props.taxonomyTopics()),
        "primary_location.source.id");
    List<GroupCount> broadGroups = client.groupBy(
        window + ",primary_topic.subfield.id:" + String.join("|", SUBFIELDS), "primary_location.source.id");
    boolean truncated = !paging && (taxGroups.size() >= PAGE || broadGroups.size() >= PAGE);
    Map<String, Long> taxonomy = counts(taxGroups);
    Map<String, Long> broad = counts(broadGroups);

    Set<String> ids = new LinkedHashSet<>(taxonomy.keySet());
    ids.addAll(broad.keySet());
    Set<String> seen = new LinkedHashSet<>(ids); // the ids this run's counts name

    // A journal with aliases (OpenAlex sources merged into it) is tiered from the sum of its own id's and its aliases'
    // counts of this run (an id the run did not see counts 0), so the usual split of one journal over an old print
    // source and a live online source does not demote it. The sums are made before any tiering, so the order of the ids
    // in the OpenAlex pages does not matter. The signals stay separate (an alias writes its own, under its own key).
    Map<String, Source> holders = new LinkedHashMap<>();
    Set<String> keptIds = new LinkedHashSet<>();
    for (String id : new ArrayList<>(ids)) {
      Source held = sources.findByOpenalexId(id);
      if (held == null) continue;
      holders.put(id, held);
      if (!id.equals(held.openalexId()) && held.openalexId() != null) keptIds.add(held.openalexId());
    }
    ids.addAll(keptIds); // a kept journal the run did not see itself is tiered from its aliases' counts

    Map<String, Long> totals = new LinkedHashMap<>();
    List<String> all = new ArrayList<>(ids);
    for (int i = 0; i < all.size(); i += TOTALS_BATCH) {
      List<String> batch = all.subList(i, Math.min(all.size(), i + TOTALS_BATCH));
      totals.putAll(counts(client.groupBy(window + ",primary_location.source.id:" + String.join("|", batch),
          "primary_location.source.id")));
    }
    Map<String, Long> effTaxonomy = new LinkedHashMap<>(taxonomy);
    Map<String, Long> effBroad = new LinkedHashMap<>(broad);
    Map<String, Long> effTotals = new LinkedHashMap<>(totals);
    for (Map.Entry<String, Source> e : holders.entrySet()) {
      String alias = e.getKey();
      String kept = e.getValue().openalexId();
      if (kept == null || alias.equals(kept)) continue;
      effTaxonomy.merge(kept, taxonomy.getOrDefault(alias, 0L), Long::sum);
      effBroad.merge(kept, broad.getOrDefault(alias, 0L), Long::sum);
      effTotals.merge(kept, totals.getOrDefault(alias, 0L), Long::sum);
    }

    int core = 0, bro = 0, cand = 0, skipped = 0;
    for (String id : all) {
      Source held = holders.get(id);
      boolean isAlias = held != null && !id.equals(held.openalexId());
      String tier = isAlias
          ? tier(taxonomy.getOrDefault(id, 0L), broad.getOrDefault(id, 0L), totals.getOrDefault(id, 0L))
          : tier(effTaxonomy.getOrDefault(id, 0L), effBroad.getOrDefault(id, 0L), effTotals.getOrDefault(id, 0L));
      if (tier == null) {
        skipped++;
        continue;
      }
      if (isAlias) {
        // an alias: the OpenAlex source of a journal merged into the kept one adds its signal to the kept journal and
        // writes nothing else (its metadata, tier and ISSNs never overwrite the kept journal's)
        aliasSignal(held.id(), id, taxonomy, broad, totals);
        skipped++;
        continue;
      }
      JsonNode node = client.source(id).orElse(null);
      if (node == null) {
        skipped++;
        continue;
      }
      long total = totals.getOrDefault(id, 0L);
      int perYear = (int) (effTotals.getOrDefault(id, 0L) / YEARS);
      String seedTier = tier;
      SeedUpsert.Seeded seeded = upsert.upsert(id, keep -> build(node, id, seedTier, "SEED_TOPIC", "SEED", perYear, keep),
          (sid, before) -> {
            if (before != null && "SEED".equals(before.tierSetBy()) && !seedTier.equals(before.tier())
                && !"CEASED".equals(before.publicationStatus())) {
              sources.setTier(sid, seedTier, Boolean.TRUE.equals(before.active()), "SEED");
            }
          });
      if (seeded.viaAlias()) { // merged into a journal between the check above and the locked write
        aliasSignal(seeded.sourceId(), id, taxonomy, broad, totals);
        skipped++;
        continue;
      }
      long sourceId = seeded.sourceId();
      Source existing = seeded.before();
      disciplines.applyOpenAlex(sourceId, node);
      if (seen.contains(id)) {
        // a kept journal the run did not see (only its aliases were) keeps its signal: zero counts would overwrite it
        signals.upsert(sourceId, "SEED_TOPIC", "", FinderJson.mapper().createObjectNode()
            .put("taxonomyWorks", taxonomy.getOrDefault(id, 0L)).put("broadWorks", broad.getOrDefault(id, 0L))
            .put("totalWorks", total).toString());
      }
      Source now = sources.get(sourceId);
      if (VerifyRouteHandler.followed(now)) {
        // a monthly re-seed of a followed journal verifies its pending routes; a journal that became followed (new, or
        // promoted from candidate) is also given feed discovery
        if (existing != null && VerifyRouteHandler.followed(existing)) {
          VerifyRouteHandler.enqueuePending(routes, queue, sourceId, TaskPriority.BACKFILL);
        } else {
          verifyPendingRoutes(sourceId);
        }
      }
      switch (tier) {
        case "CORE" -> core++;
        case "BROAD" -> bro++;
        default -> cand++;
      }
    }
    int queued = enqueueOnboarding();
    LOG.info("Seeded sources: {} core, {} broad, {} candidate, {} skipped{}; {} awaiting onboarding", core, bro, cand,
        skipped, truncated ? " (truncated)" : "", queued);
    return new SeedReport(core, bro, cand, skipped, truncated);
  }

  /** The seeding signal of an alias, under the alias id as signal key: the journal's own signal keeps its counts. */
  private void aliasSignal(long keptId, String alias, Map<String, Long> taxonomy, Map<String, Long> broad,
      Map<String, Long> totals) {
    signals.upsert(keptId, "SEED_TOPIC", alias, FinderJson.mapper().createObjectNode()
        .put("taxonomyWorks", taxonomy.getOrDefault(alias, 0L)).put("broadWorks", broad.getOrDefault(alias, 0L))
        .put("totalWorks", totals.getOrDefault(alias, 0L)).toString());
  }

  /** One ONBOARD_SOURCE task per active CORE/BROAD source not yet onboarded; the dedup key keeps it to one. */
  int enqueueOnboarding() {
    List<Source> todo = sources.listToOnboard();
    for (Source s : todo) {
      enqueueOnboarding(s.id());
    }
    return todo.size();
  }

  /**
   * A source just promoted to CORE or BROAD: the routes registration or discovery suggested are verified now, and its
   * feeds are discovered ({@code DISCOVER_FEEDS}, automatic: only with {@code garrulus.discovery.feeds.enabled}).
   */
  void verifyPendingRoutes(long sourceId) {
    VerifyRouteHandler.enqueuePending(routes, queue, sourceId, TaskPriority.BACKFILL);
    if (feedDiscovery != null) feedDiscovery.followed(sources.get(sourceId));
  }

  void enqueueOnboarding(long sourceId) {
    queue.enqueue("ONBOARD_SOURCE", "{\"sourceId\":" + sourceId + "}", TaskPriority.BACKFILL, "onboard:" + sourceId);
  }

  /** CORE, BROAD, CANDIDATE or null (skipped). A journal without any article in the window has no share and is skipped. */
  @Nullable String tier(long taxonomy, long broad, long total) {
    if (total <= 0) return null;
    if (taxonomy >= props.coreMinWorks() && (double) taxonomy / total >= props.coreMinShare()) return "CORE";
    if (broad >= props.broadMinWorks() && (double) broad / total >= props.broadMinShare()) return "BROAD";
    if (broad >= props.candidateMinWorks()) return "CANDIDATE";
    return null;
  }

  /**
   * The registry row for an OpenAlex source entity; its disciplines are derived by {@link DisciplineService}. {@code
   * worksPerYear} may be null (admin-added sources).
   * Tier, origin and tier_set_by are only used when the row is new.
   */
  public static Source build(JsonNode n, String id, String tier, String origin, String tierSetBy,
      @Nullable Integer worksPerYear) {
    return build(n, id, tier, origin, tierSetBy, worksPerYear, List.of());
  }

  /**
   * As above; {@code keepIssns} (those of an adopted candidate, a DOAJ-only ISSN) follow OpenAlex's own. ISSNs and the
   * ISSN-L are stored in the lookup form ({@link Issn#stored}).
   */
  static Source build(JsonNode n, String id, String tier, String origin, String tierSetBy,
      @Nullable Integer worksPerYear, List<String> keepIssns) {
    String issnL = Issn.stored(text(n, "issn_l"));
    List<String> own = new ArrayList<>();
    n.path("issn").forEach(i -> {
      String stored = Issn.stored(i.asString(""));
      if (stored != null && !own.contains(stored)) own.add(stored);
    });
    List<String> issns = union(own, keepIssns);
    Boolean isOa = bool(n, "is_oa");
    Boolean inDoaj = bool(n, "is_in_doaj");
    JsonNode apc = n.path("apc_usd");
    Double apcUsd = apc.isNumber() ? apc.asDouble(0) : null;
    String homepage = homepage(text(n, "homepage_url"));
    return new Source(null, id, issnL, issns, text(n, "display_name") == null ? id : text(n, "display_name"),
        text(n, "host_organization_name"), host(homepage), isOa, inDoaj, tier, origin, null, true,
        List.of(), null, "CORE".equals(tier) ? "TAXONOMIC" : "GENERAL", null,
        null, null, oaModel(isOa, inDoaj, apcUsd), text(n, "country_code"), null, null, worksPerYear, null, null, null,
        null, tierSetBy, homepage);
  }

  private static List<String> union(List<String> first, List<String> more) {
    List<String> u = new ArrayList<>(first);
    for (String i : more) if (!u.contains(i)) u.add(i);
    return u;
  }

  /** DIAMOND: in DOAJ without a charge; GOLD: open access with a charge; otherwise unknown. */
  static @Nullable String oaModel(@Nullable Boolean isOa, @Nullable Boolean inDoaj, @Nullable Double apcUsd) {
    boolean noCharge = apcUsd == null || apcUsd == 0;
    if (Boolean.TRUE.equals(inDoaj) && noCharge) return "DIAMOND";
    if (Boolean.TRUE.equals(isOa) && apcUsd != null && apcUsd > 0) return "GOLD";
    return null;
  }

  /** The last path segment: {@code https://openalex.org/S123} gives {@code S123}. */
  static String bareId(String key) {
    return OpenAlexClassifications.bareId(key);
  }

  private static Map<String, Long> counts(List<GroupCount> groups) {
    Map<String, Long> m = new LinkedHashMap<>();
    for (GroupCount g : groups) m.merge(bareId(g.key()), g.count(), Long::sum);
    return m;
  }

  private static @Nullable String text(JsonNode n, String field) {
    JsonNode v = n.path(field);
    return v.isString() && !v.asString().isBlank() ? v.asString() : null;
  }

  private static @Nullable Boolean bool(JsonNode n, String field) {
    JsonNode v = n.path(field);
    return v.isBoolean() ? v.asBoolean() : null;
  }

  /** The full homepage URL (the host is derived from it), or null for anything but an http(s) URL with a host. */
  public static @Nullable String homepage(@Nullable String url) {
    if (url == null) return null;
    String u = url.strip();
    try {
      URI uri = URI.create(u);
      String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(Locale.ROOT);
      return (scheme.equals("http") || scheme.equals("https")) && uri.getHost() != null ? u : null;
    } catch (IllegalArgumentException e) {
      return null;
    }
  }

  private static @Nullable String host(@Nullable String url) {
    if (url == null) return null;
    try {
      String h = URI.create(url.strip()).getHost();
      return h == null ? null : h.toLowerCase(Locale.ROOT);
    } catch (IllegalArgumentException e) {
      return null;
    }
  }
}

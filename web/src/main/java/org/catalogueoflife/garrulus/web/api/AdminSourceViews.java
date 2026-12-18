package org.catalogueoflife.garrulus.web.api;

import java.time.Instant;
import java.time.LocalDate;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.catalogueoflife.garrulus.store.collection.CollectionMapper;
import org.catalogueoflife.garrulus.store.discipline.ClassificationRawMapper;
import org.catalogueoflife.garrulus.store.discipline.RawClassification;
import org.catalogueoflife.garrulus.store.feed.FeedDiscovery;
import org.catalogueoflife.garrulus.store.feed.FeedDiscoveryMapper;
import org.catalogueoflife.garrulus.store.registry.RegistrationMapper;
import org.catalogueoflife.garrulus.store.registry.SampleStats;
import org.catalogueoflife.garrulus.store.registry.SourceSample;
import org.catalogueoflife.garrulus.store.registry.SourceSampleMapper;
import org.catalogueoflife.garrulus.store.registry.SourceSignal;
import org.catalogueoflife.garrulus.store.registry.SourceSignalMapper;
import org.catalogueoflife.garrulus.store.route.SourceRouteMapper;
import org.catalogueoflife.garrulus.store.source.AdminSourceFlags;
import org.catalogueoflife.garrulus.store.source.Source;
import org.catalogueoflife.garrulus.store.source.SourceAliasMapper;
import org.catalogueoflife.garrulus.store.source.SourceMapper;
import org.catalogueoflife.garrulus.store.source.SourceWorkCount;
import org.catalogueoflife.garrulus.store.zobodat.ZobodatSeries;
import org.catalogueoflife.garrulus.store.zobodat.ZobodatSeriesMapper;
import org.catalogueoflife.garrulus.web.api.AdminRegistrationController.AdminRegistrationView;
import org.catalogueoflife.garrulus.web.api.AdminRouteController.RouteView;
import org.catalogueoflife.garrulus.web.api.public_.dto.SourceRef;
import org.jspecify.annotations.Nullable;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * What the admin endpoints show of a journal: the list row ({@link SourceView}) and the detail
 * ({@link SourceAdminDetail}). The proposals are computed at read time and never applied: FOLLOW or EXCLUDE for a
 * candidate and UNFOLLOW for a followed journal, from the measured level, a dormancy proposal the coverage check wrote,
 * and a revival proposal for a ceased or excluded journal with dated signs of life. {@link #sampleStats} is the
 * calibration: how the samples of followed journals compare with the candidates', and their levels.
 */
@Component
public class AdminSourceViews {

  private static final ObjectMapper JSON = new ObjectMapper();
  private static final int SAMPLES = 10;

  /** A sample; {@code titles} are its articles {@code [{"title","names","act"}]}, newest first (empty before V25). */
  public record SampleView(Instant sampledAt, @Nullable String route, int articles, int withAbstract,
      @Nullable Float namesPerArticle, @Nullable Float speciesPerArticle, @Nullable Float actShare, JsonNode taxgroups,
      JsonNode titles) {
    static SampleView of(SourceSample s) {
      return new SampleView(s.sampledAt(), s.route(), s.articles(), s.withAbstract(), s.namesPerArticle(),
          s.speciesPerArticle(), s.actShare(), s.taxgroups() == null ? JSON.createObjectNode() : JSON.readTree(s.taxgroups()),
          s.titles() == null ? JSON.createArrayNode() : JSON.readTree(s.titles()));
    }
  }

  /**
   * A journal in the admin list and detail. {@code level} is the journal's level (null: not measured), {@code levelSetBy}
   * MEASURED or ADMIN (a pin), {@code levelBasis} INDEX or SAMPLE, {@code levelWorks} the works or articles counted,
   * {@code speciesPerWork}, {@code namesPerWork} (any rank but OTU) and {@code actShare} the figures it was measured from and {@code levelMeasuredAt} when.
   * {@code works} is the number of works Garrulus holds of the journal.
   */
  public record SourceView(long id, @Nullable String openalexId, String title, String tier, boolean active,
      @Nullable Instant onboardedAt, @Nullable Instant lastHarvested, @Nullable Integer worksPerYear,
      @Nullable String issnL, List<String> issns, String origin, @Nullable String country,
      @Nullable String publisher, @Nullable Float candidateScore, String publicationStatus, boolean dormant,
      boolean revival, @Nullable String proposal, List<String> signalOrigins, @Nullable SampleView sample,
      Map<String, Long> routes, int registrations, @Nullable String ceasedReason, @Nullable Integer lastIssueYear,
      @Nullable Long continuedBy, @Nullable String homepage, @Nullable String level, @Nullable String levelSetBy,
      @Nullable String levelBasis, @Nullable Integer levelWorks, @Nullable Float speciesPerWork,
      @Nullable Float namesPerWork, @Nullable Float actShare, @Nullable Instant levelMeasuredAt, long works) {}

  /**
   * One follow state of the calibration: its journals, those with a usable newest sample ({@code sampled}), the
   * percentiles of species per article over them, how many have an act share of at least the taxonomic one
   * ({@code withActs}) and the journals by level ({@code TAXONOMIC}, {@code SPECIES}, {@code BROAD}, {@code NONE},
   * {@code UNMEASURED}).
   */
  public record TierStats(String tier, long journals, long sampled, @Nullable Double p10, @Nullable Double p25,
      @Nullable Double p50, @Nullable Double p75, @Nullable Double p90, long withActs, Map<String, Long> levels) {
    static TierStats of(SampleStats s) {
      Map<String, Long> levels = new java.util.LinkedHashMap<>();
      levels.put("TAXONOMIC", s.taxonomic());
      levels.put("SPECIES", s.species());
      levels.put("BROAD", s.broad());
      levels.put("NONE", s.none());
      levels.put("UNMEASURED", s.unmeasured());
      return new TierStats(s.tier(), s.journals(), s.sampled(), s.p10(), s.p25(), s.p50(), s.p75(), s.p90(),
          s.withActs(), levels);
    }
  }

  /** The calibration of the levels: per follow state the samples and levels, and the journals by proposal. */
  public record SampleStatsView(List<TierStats> tiers, Map<String, Long> proposals) {}

  public record SignalView(String origin, Instant firstSeen, Instant lastSeen, JsonNode detail) {}

  public record SourceAdminDetail(SourceView source, List<SignalView> signals, List<SampleView> samples,
      List<RouteView> routes, List<AdminRegistrationView> registrations, List<String> disciplines,
      String disciplineSetBy, @Nullable String disciplineSource, List<RawClassification> classifications,
      @Nullable Integer lastIssueYear, @Nullable String ceasedReason, @Nullable SourceRef continuedBy,
      @Nullable LocalDate dormantSince, @Nullable JsonNode dormantEvidence, @Nullable FeedDiscoveryView feedDiscovery,
      List<String> aliases, List<CollectionView> collections, List<ZobodatSeriesView> zobodatSeries) {}

  /**
   * A ZOBODAT series mapped to the journal ({@code zobodat_series}): {@code url} is its page on zobodat.at (a link for
   * the admin, never fetched by the web app), {@code volumes} the number of volumes read, {@code years} their distinct
   * years, newest first; {@code outcome} says how the journal was found, {@code error} why the last read failed.
   * {@code sourceId} is null once the series is detached; {@code adminSet}: an admin moved or detached it, so the weekly
   * job leaves it alone.
   */
  public record ZobodatSeriesView(int seriesId, String title, String url, @Nullable Long sourceId, int volumes,
      List<Integer> years, @Nullable Integer newestYear, @Nullable Integer oldestYear, @Nullable String outcome,
      boolean ceaseProposed, @Nullable Instant readAt, @Nullable String error, boolean adminSet) {
    static final String SERIES_URL = "https://www.zobodat.at/publikation_series.php?id=";

    static ZobodatSeriesView of(ZobodatSeries z) {
      JsonNode vols = JSON.readTree(z.volumes());
      java.util.TreeSet<Integer> years = new java.util.TreeSet<>(Collections.reverseOrder());
      for (JsonNode v : vols) if (v.path("year").isInt()) years.add(v.path("year").asInt());
      return new ZobodatSeriesView(z.seriesId(), z.title(), SERIES_URL + z.seriesId(), z.sourceId(), vols.size(),
          List.copyOf(years), z.newestYear(), z.oldestYear(), z.outcome(), z.ceaseProposed(), z.readAt(), z.error(),
          z.adminSet());
    }
  }

  /** A collection the journal is a member of; {@code origin}: ADMIN, RULE, DOMAIN or ZOBODAT. */
  public record CollectionView(String slug, String title, String kind, @Nullable String origin) {}

  /**
   * The journal's last feed discovery ({@code DISCOVER_FEEDS}): when it ran, its outcome ({@code ROUTE_ADDED},
   * {@code NO_FEED}, {@code NONE_BELONGS}, {@code UNCONFIRMED}, {@code REFUSED}, {@code NO_HOMEPAGE}) and the candidate
   * feeds it looked at, as the site lookup reports them ({@code url}, {@code origin}, {@code format}, {@code items},
   * {@code doiShare}, {@code abstractShare}, {@code newest}, {@code belongs} by journal id, {@code multiJournal},
   * {@code problem}, {@code recommended}).
   */
  public record FeedDiscoveryView(Instant runAt, String outcome, JsonNode candidates) {}

  private final SourceMapper sources;
  private final SourceSignalMapper signals;
  private final SourceSampleMapper samples;
  private final SourceRouteMapper routes;
  private final RegistrationMapper registrations;
  private final ClassificationRawMapper classifications;
  private final FeedDiscoveryMapper discoveries;
  private final int minArticles;
  private final float actShare;
  private final SourceAliasMapper aliases;
  private final CollectionMapper collections;
  private final ZobodatSeriesMapper zobodatSeries;

  public AdminSourceViews(SourceMapper sources, SourceSignalMapper signals, SourceSampleMapper samples,
      SourceRouteMapper routes, RegistrationMapper registrations, ClassificationRawMapper classifications,
      FeedDiscoveryMapper discoveries, SourceAliasMapper aliases, CollectionMapper collections,
      ZobodatSeriesMapper zobodatSeries,
      @Value("${garrulus.levels.min-articles:5}") int minArticles,
      @Value("${garrulus.levels.taxonomic-act-share:0.05}") float taxonomicActShare) {
    this.sources = sources;
    this.aliases = aliases;
    this.collections = collections;
    this.zobodatSeries = zobodatSeries;
    this.discoveries = discoveries;
    this.signals = signals;
    this.samples = samples;
    this.routes = routes;
    this.registrations = registrations;
    this.classifications = classifications;
    this.minArticles = minArticles;
    this.actShare = taxonomicActShare;
  }

  public SampleStatsView sampleStats() {
    return new SampleStatsView(samples.stats(minArticles, actShare).stream().map(TierStats::of).toList(),
        sources.proposalCounts());
  }

  /** The list rows of these sources, in the order given. */
  public List<SourceView> views(List<Source> list) {
    Map<Long, AdminSourceFlags> flags = sources.adminFlags(list.stream().map(Source::id).toList()).stream()
        .collect(Collectors.toMap(AdminSourceFlags::id, Function.identity()));
    Map<Long, SourceSample> latest = list.isEmpty() ? Map.of() : samples.latestFor(list.stream().map(Source::id)
        .toList()).stream().collect(Collectors.toMap(SourceSample::sourceId, Function.identity()));
    Map<Long, Long> works = list.isEmpty() ? Map.of() : sources.countWorks(list.stream().map(Source::id).toList())
        .stream().collect(Collectors.toMap(SourceWorkCount::sourceId, SourceWorkCount::works));
    return list.stream().map(s -> view(s, flags.get(s.id()), latest.get(s.id()), works.getOrDefault(s.id(), 0L))).toList();
  }

  public SourceView view(Source s) {
    return views(List.of(s)).getFirst();
  }

  private SourceView view(Source s, @Nullable AdminSourceFlags f, @Nullable SourceSample sample, long works) {
    return new SourceView(s.id(), s.openalexId(), s.title(), s.tier(), Boolean.TRUE.equals(s.active()),
        s.onboardedAt(), s.lastHarvested(), s.worksPerYear(), s.issnL(), s.issns() == null ? List.of() : s.issns(),
        s.origin(), s.country(), s.publisher(), s.candidateScore(), s.publicationStatus(),
        f != null && f.dormant(), f != null && f.revival(), f == null ? null : f.proposal(),
        f == null ? List.of() : f.signalOrigins(), sample == null ? null : SampleView.of(sample),
        f == null ? Collections.emptyMap() : f.routes(), f == null ? 0 : f.registrations(), s.ceasedReason(),
        s.lastIssueYear(), s.continuedBy(), s.homepage(), s.level(), s.levelSetBy(), s.levelBasis(), s.levelWorks(),
        s.speciesPerWork(), s.namesPerWork(), s.actShare(), s.levelMeasuredAt(), works);
  }

  public SourceAdminDetail detail(Source s) {
    List<AdminRegistrationView> regs = registrations.adminForSource(s.id()).stream()
        .map(AdminRegistrationView::of).toList();
    List<SignalView> sigs = signals.forSource(s.id()).stream().map(g -> signal(g, regs)).toList();
    Source continued = s.continuedBy() == null ? null : sources.get(s.continuedBy());
    return new SourceAdminDetail(view(s), sigs, samples.recent(s.id(), SAMPLES).stream().map(SampleView::of).toList(),
        routes.forSource(s.id()).stream().map(RouteView::of).toList(), regs,
        s.subfields() == null ? List.of() : s.subfields(), s.disciplineSetBy(), s.disciplineSource(),
        classifications.forSource(s.id()), s.lastIssueYear(), s.ceasedReason(),
        continued == null ? null : new SourceRef(continued.id(), continued.title()), s.dormantSince(),
        s.dormantEvidence() == null ? null : JSON.readTree(s.dormantEvidence()), feedDiscovery(s.id()),
        aliases.forSource(s.id()), collections.forSource(s.id()).stream()
            .map(c -> new CollectionView(c.slug(), c.title(), c.kind(), collections.memberOrigin(c.id(), s.id()))).toList(),
        zobodatSeries.forSource(s.id()).stream().map(ZobodatSeriesView::of).toList());
  }

  private @Nullable FeedDiscoveryView feedDiscovery(long sourceId) {
    FeedDiscovery d = discoveries.get(sourceId);
    return d == null ? null : new FeedDiscoveryView(d.runAt(), d.outcome(), JSON.readTree(d.candidatesJson()));
  }

  /** A REGISTERED signal's key is the registration id: its detail gets the user's note and display name. */
  private static SignalView signal(SourceSignal g, List<AdminRegistrationView> regs) {
    JsonNode detail = JSON.readTree(g.detail());
    if ("REGISTERED".equals(g.origin()) && detail instanceof ObjectNode o) {
      for (AdminRegistrationView r : regs) {
        if (String.valueOf(r.id()).equals(g.signalKey())) {
          if (r.note() != null) o.put("note", r.note());
          if (r.userDisplayName() != null) o.put("userDisplayName", r.userDisplayName());
        }
      }
    }
    return new SignalView(g.origin(), g.firstSeen(), g.lastSeen(), detail);
  }
}

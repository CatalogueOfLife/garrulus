package org.catalogueoflife.garrulus.web.api;

import java.time.Instant;
import java.time.LocalDate;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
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
import org.catalogueoflife.garrulus.store.source.ProposalThresholds;
import org.catalogueoflife.garrulus.store.source.Source;
import org.catalogueoflife.garrulus.store.source.SourceAliasMapper;
import org.catalogueoflife.garrulus.store.source.SourceMapper;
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
 * ({@link SourceAdminDetail}). The proposals are computed at read time and never applied: a name-density PROMOTE or
 * DEMOTE from the nightly categorisation, a CORE, BROAD or EXCLUDE for a candidate from its newest sample (thresholds
 * {@code garrulus.admin.proposals.*}, start values), a dormancy proposal the coverage check wrote, and a revival
 * proposal for a ceased or excluded journal with dated signs of life. {@link #sampleStats} is the calibration: how the
 * samples of followed journals compare with the candidates'.
 */
@Component
public class AdminSourceViews {

  private static final ObjectMapper JSON = new ObjectMapper();
  private static final int SAMPLES = 10;

  /** A sample; {@code titles} are its articles {@code [{"title","names","act"}]}, newest first (empty before V25). */
  public record SampleView(Instant sampledAt, @Nullable String route, int articles, int withAbstract,
      @Nullable Float namesPerArticle, @Nullable Float actShare, JsonNode taxgroups, JsonNode titles) {
    static SampleView of(SourceSample s) {
      return new SampleView(s.sampledAt(), s.route(), s.articles(), s.withAbstract(), s.namesPerArticle(),
          s.actShare(), s.taxgroups() == null ? JSON.createObjectNode() : JSON.readTree(s.taxgroups()),
          s.titles() == null ? JSON.createArrayNode() : JSON.readTree(s.titles()));
    }
  }

  /**
   * A journal in the admin list and detail. {@code nameDensity} (names per work outside the references) and
   * {@code actRate} (the share of works with an act) come from the nightly categorisation of its indexed works of the
   * last 3 years, at least 20 of them, else null: the evidence of a PROMOTE or DEMOTE proposal.
   */
  public record SourceView(long id, @Nullable String openalexId, String title, String tier, boolean active,
      @Nullable Instant onboardedAt, @Nullable Instant lastHarvested, @Nullable Integer worksPerYear,
      @Nullable String issnL, List<String> issns, String origin, @Nullable String country,
      @Nullable String publisher, @Nullable Float candidateScore, String publicationStatus, boolean dormant,
      boolean revival, @Nullable String proposal, List<String> signalOrigins, @Nullable SampleView sample,
      Map<String, Long> routes, int registrations, @Nullable String ceasedReason, @Nullable Integer lastIssueYear,
      @Nullable Long continuedBy, @Nullable String homepage, @Nullable Float nameDensity, @Nullable Float actRate) {}

  /** The candidate thresholds in force, as the sample statistics show them. */
  public record CandidateThresholds(int minArticles, float coreNames, float coreActShare, float broadNames,
      float excludeNames) {}

  /**
   * The calibration of the candidate proposals: the thresholds, per tier the figures of the newest samples of at least
   * {@code minArticles} articles ({@code withActs}: an act share of at least the CORE one), and the candidates by
   * proposal.
   */
  public record SampleStatsView(CandidateThresholds thresholds, List<SampleStats> tiers, Map<String, Long> proposals) {}

  public record SignalView(String origin, Instant firstSeen, Instant lastSeen, JsonNode detail) {}

  public record SourceAdminDetail(SourceView source, List<SignalView> signals, List<SampleView> samples,
      List<RouteView> routes, List<AdminRegistrationView> registrations, List<String> disciplines,
      String disciplineSetBy, @Nullable String disciplineSource, List<RawClassification> classifications,
      @Nullable Integer lastIssueYear, @Nullable String ceasedReason, @Nullable SourceRef continuedBy,
      @Nullable LocalDate dormantSince, @Nullable JsonNode dormantEvidence, @Nullable FeedDiscoveryView feedDiscovery,
      List<String> aliases) {}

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
  private final ProposalThresholds thresholds;
  private final SourceAliasMapper aliases;

  public AdminSourceViews(SourceMapper sources, SourceSignalMapper signals, SourceSampleMapper samples,
      SourceRouteMapper routes, RegistrationMapper registrations, ClassificationRawMapper classifications,
      FeedDiscoveryMapper discoveries, SourceAliasMapper aliases,
      @Value("${garrulus.admin.proposals.promote-act-rate:0.10}") float promoteActRate,
      @Value("${garrulus.admin.proposals.promote-names:5}") float promoteNames,
      @Value("${garrulus.admin.proposals.demote-core-act-rate:0.02}") float demoteCoreActRate,
      @Value("${garrulus.admin.proposals.demote-core-names:1}") float demoteCoreNames,
      @Value("${garrulus.admin.proposals.demote-broad-names:0.5}") float demoteBroadNames,
      @Value("${garrulus.admin.proposals.candidate-min-articles:5}") int candidateMinArticles,
      @Value("${garrulus.admin.proposals.candidate-core-names:3}") float candidateCoreNames,
      @Value("${garrulus.admin.proposals.candidate-core-act-share:0.05}") float candidateCoreActShare,
      @Value("${garrulus.admin.proposals.candidate-broad-names:1}") float candidateBroadNames,
      @Value("${garrulus.admin.proposals.candidate-exclude-names:0.1}") float candidateExcludeNames) {
    this.sources = sources;
    this.aliases = aliases;
    this.discoveries = discoveries;
    this.signals = signals;
    this.samples = samples;
    this.routes = routes;
    this.registrations = registrations;
    this.classifications = classifications;
    this.thresholds = new ProposalThresholds(promoteActRate, promoteNames, demoteCoreActRate, demoteCoreNames,
        demoteBroadNames, candidateMinArticles, candidateCoreNames, candidateCoreActShare, candidateBroadNames,
        candidateExcludeNames);
  }

  public ProposalThresholds thresholds() {
    return thresholds;
  }

  public SampleStatsView sampleStats() {
    ProposalThresholds p = thresholds;
    return new SampleStatsView(new CandidateThresholds(p.candidateMinArticles(), p.candidateCoreNames(),
        p.candidateCoreActShare(), p.candidateBroadNames(), p.candidateExcludeNames()),
        samples.stats(p.candidateMinArticles(), p.candidateCoreActShare()), sources.candidateProposals(p));
  }

  /** The list rows of these sources, in the order given. */
  public List<SourceView> views(List<Source> list) {
    Map<Long, AdminSourceFlags> flags = sources.adminFlags(list.stream().map(Source::id).toList(), thresholds).stream()
        .collect(Collectors.toMap(AdminSourceFlags::id, Function.identity()));
    Map<Long, SourceSample> latest = list.isEmpty() ? Map.of() : samples.latestFor(list.stream().map(Source::id)
        .toList()).stream().collect(Collectors.toMap(SourceSample::sourceId, Function.identity()));
    return list.stream().map(s -> view(s, flags.get(s.id()), latest.get(s.id()))).toList();
  }

  public SourceView view(Source s) {
    return views(List.of(s)).getFirst();
  }

  private SourceView view(Source s, @Nullable AdminSourceFlags f, @Nullable SourceSample sample) {
    return new SourceView(s.id(), s.openalexId(), s.title(), s.tier(), Boolean.TRUE.equals(s.active()),
        s.onboardedAt(), s.lastHarvested(), s.worksPerYear(), s.issnL(), s.issns() == null ? List.of() : s.issns(),
        s.origin(), s.country(), s.publisher(), s.candidateScore(), s.publicationStatus(),
        f != null && f.dormant(), f != null && f.revival(), f == null ? null : f.proposal(),
        f == null ? List.of() : f.signalOrigins(), sample == null ? null : SampleView.of(sample),
        f == null ? Collections.emptyMap() : f.routes(), f == null ? 0 : f.registrations(), s.ceasedReason(),
        s.lastIssueYear(), s.continuedBy(), s.homepage(), s.nameDensity(), s.actRate());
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
        aliases.forSource(s.id()));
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

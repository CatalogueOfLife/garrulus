package org.catalogueoflife.garrulus.indexer.registry.sample;

import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.Supplier;
import life.catalogue.api.vocab.TaxGroup;
import org.catalogueoflife.garrulus.finder.api.Document;
import org.catalogueoflife.garrulus.finder.api.FinderJson;
import org.catalogueoflife.garrulus.finder.api.FinderOptions;
import org.catalogueoflife.garrulus.finder.api.FinderResult;
import org.catalogueoflife.garrulus.finder.api.Mention;
import org.catalogueoflife.garrulus.finder.api.NameFinder;
import org.catalogueoflife.garrulus.finder.api.NameKind;
import org.catalogueoflife.garrulus.indexer.finder.DocumentLoader;
import org.catalogueoflife.garrulus.indexer.finder.FinderCalls;
import org.catalogueoflife.garrulus.indexer.finder.ReloadableNameFinder;
import org.catalogueoflife.garrulus.indexer.match.ClbClient;
import org.catalogueoflife.garrulus.indexer.match.ClbMatch;
import org.catalogueoflife.garrulus.indexer.match.MatchQuery;
import org.catalogueoflife.garrulus.indexer.match.TaxGroups;
import org.catalogueoflife.garrulus.indexer.match.UnmatchableNameException;
import org.catalogueoflife.garrulus.indexer.match.XrReleaseService;
import org.catalogueoflife.garrulus.indexer.service.ServiceRegister;
import org.catalogueoflife.garrulus.indexer.stats.LevelProperties;
import org.catalogueoflife.garrulus.indexer.task.ServiceOutageException;
import org.catalogueoflife.garrulus.indexer.task.TaskHandler;
import org.catalogueoflife.garrulus.store.registry.SourceSample;
import org.catalogueoflife.garrulus.store.registry.SourceSampleMapper;
import org.catalogueoflife.garrulus.store.source.Source;
import org.catalogueoflife.garrulus.store.source.SourceMapper;
import org.catalogueoflife.garrulus.store.task.Task;
import org.catalogueoflife.garrulus.store.task.TaskQueue;
import org.catalogueoflife.garrulus.store.work.TitleText;
import org.catalogueoflife.garrulus.store.work.Work;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;

/**
 * {@code SAMPLE_SOURCE}, payload {@code {"sourceId":n}}: reads the newest articles of a candidate journal, or of a
 * followed one for calibration ({@code SAMPLE_FOLLOWED}), ({@link SampleFetcher}), runs the name finder over each title
 * and abstract and stores one aggregate row in {@code source_sample}: the article and abstract counts, the mean number
 * of distinct non-OTU names per article, the mean number of distinct species-level names (binomial, trinomial or
 * abbreviated), the share of articles with an act, the shares of the five biggest taxonomic groups (up to 60 of the
 * names, the most frequent first, matched in the current release with {@link ClbClient}; memoised within the task) and the articles' titles with their name counts and act flags. A candidate's score is then
 * recomputed. A sample of at least {@code garrulus.levels.min-articles} articles of a candidate, or of a followed journal
 * with fewer than {@code garrulus.levels.min-works} recent indexed works (the index cannot measure it), also sets the
 * journal's level ({@code writeLevel(..., "SAMPLE")}: a pinned level keeps its value, the figures are written); a
 * smaller sample changes nothing. The articles are transient {@link Work}s that are never inserted: nothing is written
 * to {@code work}, {@code mention}, {@code name_string} or {@code name_match}.
 *
 * <p>Skipped: an unknown, CEASED or EXCLUDED source, and a source whose latest sample is younger than 365 days unless
 * the payload has {@code "force":true} (a duplicate delivery) or that sample lacks the species count (taken before
 * levels, with articles). A finder that is not ready or down, CLB, or a route that is down defers the task by 30
 * minutes without using an attempt. A journal that cannot be measured yet ({@link SampleFetcher.Sample#measured}: it has an
 * unverified (PENDING) HTML route of its own, an HTML route whose site switch is off, or articles without abstracts and no
 * way to read their PDFs, and no other route gave 5 articles) gets no row and is not due for sampling for {@value
 * #UNMEASURED_DAYS} days ({@code source.sample_unmeasured_until}; a stored sample clears it). An HTML route whose PDF
 * host was busy for too many articles defers the task by a successor task ({@code "busy":n} in the payload, key {@code
 * sample:<id>:busy:<n>}, at the host's retry time); after {@value #MAX_BUSY_DEFERRALS} such deferrals the articles read
 * are the sample, smaller as it may be. Without a finder the handler is not enabled and its tasks wait.
 */
@Component
public class SampleSourceHandler implements TaskHandler {

  public static final String TYPE = "SAMPLE_SOURCE";
  static final Duration OUTAGE_DELAY = Duration.ofMinutes(30);
  static final int MAX_MATCHED_NAMES = 60;
  static final int TOP_GROUPS = 5;
  /** The tiers that are sampled: candidates, and followed journals for calibration. */
  static final Set<String> TIERS = Set.of("CANDIDATE", "FOLLOWED");
  /** The kinds that count as a species-level name (as {@code name_string.kind} in the index). */
  static final Set<NameKind> SPECIES_KINDS = Set.of(NameKind.BINOMIAL, NameKind.TRINOMIAL, NameKind.ABBREVIATED);
  /** A stored title is cut to this many characters. */
  static final int MAX_TITLE = 300;
  /** A journal that could not be measured is not due for sampling for so many days. */
  static final int UNMEASURED_DAYS = 14;
  /** Deferrals for a busy PDF host before the articles read are taken as the sample. */
  static final int MAX_BUSY_DEFERRALS = 3;
  private static final Logger LOG = LoggerFactory.getLogger(SampleSourceHandler.class);

  private final NameFinder finder;
  private final SampleFetcher fetcher;
  private final ClbClient clb;
  private final XrReleaseService xr;
  private final SourceMapper sources;
  private final SourceSampleMapper samples;
  private final CandidateScorer scorer;
  private final TransactionTemplate tx;
  private final Clock clock;
  private final LevelProperties levels;
  /** The finder runs, reported to the service register. */
  private final FinderCalls calls;
  /** For the successor of a task deferred for a busy PDF host; null: the deferral is the dispatcher's (no count). */
  private final @Nullable TaskQueue queue;

  public SampleSourceHandler(ObjectProvider<NameFinder> finder, SampleFetcher fetcher, ClbClient clb,
      XrReleaseService xr, SourceMapper sources, SourceSampleMapper samples, CandidateScorer scorer,
      TransactionTemplate tx, Clock clock, LevelProperties levels) {
    this(finder, fetcher, clb, xr, sources, samples, scorer, tx, clock, levels, ServiceRegister.NONE, null);
  }

  public SampleSourceHandler(ObjectProvider<NameFinder> finder, SampleFetcher fetcher, ClbClient clb,
      XrReleaseService xr, SourceMapper sources, SourceSampleMapper samples, CandidateScorer scorer,
      TransactionTemplate tx, Clock clock, LevelProperties levels, ServiceRegister register) {
    this(finder, fetcher, clb, xr, sources, samples, scorer, tx, clock, levels, register, null);
  }

  /**
   * {@code register}: the finder runs report to it ({@link FinderCalls}; fail fast while the service is held down).
   * {@code queue}: the successor of a task deferred for a busy PDF host.
   */
  @Autowired
  public SampleSourceHandler(ObjectProvider<NameFinder> finder, SampleFetcher fetcher, ClbClient clb,
      XrReleaseService xr, SourceMapper sources, SourceSampleMapper samples, CandidateScorer scorer,
      TransactionTemplate tx, Clock clock, LevelProperties levels, ServiceRegister register,
      @Nullable TaskQueue queue) {
    this.finder = finder.getIfAvailable();
    this.calls = new FinderCalls(this.finder, register, clock, OUTAGE_DELAY);
    this.fetcher = fetcher;
    this.clb = clb;
    this.xr = xr;
    this.sources = sources;
    this.samples = samples;
    this.scorer = scorer;
    this.tx = tx;
    this.clock = clock;
    this.levels = levels;
    this.queue = queue;
  }

  @Override
  public String type() {
    return TYPE;
  }

  @Override
  public boolean enabled() {
    return finder != null;
  }

  @Override
  public void handle(Task task) {
    var payload = FinderJson.mapper().readTree(task.payload());
    long id = payload.path("sourceId").asLong();
    Source s = sources.get(id);
    if (s == null || "CEASED".equals(s.publicationStatus()) || !TIERS.contains(s.tier())) {
      LOG.info("SAMPLE_SOURCE: source {} is gone, ceased or excluded, skipped", id);
      return;
    }
    SourceSample last = samples.latest(id);
    boolean lacksSpecies = last != null && last.articles() > 0 && last.speciesPerArticle() == null;
    if (!payload.path("force").asBoolean(false) && last != null && last.sampledAt() != null && !lacksSpecies
        && last.sampledAt().isAfter(clock.instant().minus(SampleScheduler.RESAMPLE_AFTER))) {
      LOG.info("SAMPLE_SOURCE: source {} was sampled at {}, skipped (\"force\":true samples again)", id,
          last.sampledAt());
      return;
    }
    if (finder instanceof ReloadableNameFinder r && !r.ready()) {
      throw new ServiceOutageException("finder", clock.instant().plus(OUTAGE_DELAY));
    }
    int busy = payload.path("busy").asInt(0);
    SampleFetcher.Sample sample;
    try {
      sample = fetcher.fetch(s, busy >= MAX_BUSY_DEFERRALS);
    } catch (SampleFetcher.PdfHostBusy e) {
      if (queue == null) throw e;
      // a successor counts the deferrals; this task ends
      String next = "{\"sourceId\":" + id + ",\"busy\":" + (busy + 1)
          + (payload.path("force").asBoolean(false) ? ",\"force\":true" : "") + "}";
      queue.enqueue(TYPE, next, task.priority(), "sample:" + id + ":busy:" + (busy + 1), e.retryAt());
      LOG.info("SAMPLE_SOURCE: source {}: the PDF host is busy, sampled again at {} (deferral {} of {})", id,
          e.retryAt(), busy + 1, MAX_BUSY_DEFERRALS);
      return;
    }
    if (!sample.measured()) {
      // an unverified or switched-off HTML route, or no PDF text to be had: no row, and no new try for two weeks
      samples.setUnmeasuredUntil(id, clock.instant().plus(Duration.ofDays(UNMEASURED_DAYS)));
      LOG.info("SAMPLE_SOURCE: source {} ({}) cannot be measured yet (its HTML route is unverified or switched off, or "
          + "no PDF text can be had); no sample is stored, due again in {} days", id, s.title(), UNMEASURED_DAYS);
      return;
    }
    SourceSample row = sample.articles().isEmpty() ? empty(id) : aggregate(id, sample);
    boolean candidate = "CANDIDATE".equals(s.tier());
    // a followed journal with enough indexed works is measured by the index: its sample is calibration only
    boolean measure = row.articles() >= levels.minArticles() && row.speciesPerArticle() != null
        && row.namesPerArticle() != null
        && (candidate || sources.countRecentIndexed(id, LocalDate.now(clock.withZone(ZoneOffset.UTC)).getYear() - 2)
            < levels.minWorks());
    tx.executeWithoutResult(status -> {
      samples.insert(row);
      samples.setUnmeasuredUntil(id, null);
      if (candidate) scorer.rescore(id);
      if (measure) {
        sources.writeLevel(id, levels.level(row.speciesPerArticle(), row.namesPerArticle(), row.actShare()),
            row.speciesPerArticle(), row.namesPerArticle(), row.actShare(), row.articles(), "SAMPLE");
      }
    });
    LOG.info("Sampled source {} ({}): route {}, {} articles, {} names ({} species) per article{}", id, s.title(),
        sample.route(), row.articles(), row.namesPerArticle(), row.speciesPerArticle(),
        measure ? ", level measured" : "");
  }

  private static SourceSample empty(long id) {
    return new SourceSample(0, id, null, null, 0, 0, null, null, null, "{}", null, "[]");
  }

  private SourceSample aggregate(long id, SampleFetcher.Sample sample) {
    int withAbstract = 0;
    int actArticles = 0;
    long names = 0;
    long species = 0;
    Map<String, Integer> frequency = new HashMap<>();
    ArrayNode titles = FinderJson.mapper().createArrayNode();
    for (SampleArticle a : sample.articles()) {
      if (a.hasAbstract()) withAbstract++;
      Document doc = DocumentLoader.abstractDoc(transientWork(a));
      FinderResult result = doc.blocks().isEmpty() ? null : guarded(() -> finder.find(doc, FinderOptions.defaults()));
      Set<String> distinct = new HashSet<>();
      Set<String> speciesLevel = new HashSet<>();
      boolean act = false;
      if (result != null) {
        for (Mention m : result.mentions()) {
          if (m.kind() != NameKind.OTU && !m.name().isBlank()) distinct.add(m.name());
          if (SPECIES_KINDS.contains(m.kind()) && !m.name().isBlank()) speciesLevel.add(m.name());
        }
        names += distinct.size();
        species += speciesLevel.size();
        distinct.forEach(n -> frequency.merge(n, 1, Integer::sum));
        act = !result.acts().isEmpty();
        if (act) actArticles++;
      }
      titles.addObject().put("title", title(a.title())).put("names", distinct.size()).put("act", act);
    }
    int n = sample.articles().size();
    return new SourceSample(0, id, null, sample.route(), n, withAbstract, (float) names / n, (float) species / n,
        (float) actArticles / n, taxgroups(frequency), null, FinderJson.mapper().writeValueAsString(titles));
  }

  /** The title as stored: markup and entities cleaned ({@link TitleText#clean}), cut to {@link #MAX_TITLE}. */
  static String title(String raw) {
    String t = TitleText.clean(raw);
    if (t == null) return "";
    return t.length() <= MAX_TITLE ? t : t.substring(0, MAX_TITLE - 1).strip() + "…";
  }

  /** The shares of the five biggest groups among the matched names, as a JSON object. */
  private String taxgroups(Map<String, Integer> frequency) {
    List<String> chosen = new ArrayList<>(frequency.keySet());
    chosen.sort((a, b) -> frequency.get(b).equals(frequency.get(a)) ? a.compareTo(b)
        : Integer.compare(frequency.get(b), frequency.get(a)));
    if (chosen.size() > MAX_MATCHED_NAMES) chosen = chosen.subList(0, MAX_MATCHED_NAMES);
    if (chosen.isEmpty()) return "{}";
    int release = xr.current();
    Map<String, TaxGroup> memo = new HashMap<>();
    Map<TaxGroup, Integer> counts = new LinkedHashMap<>();
    int matched = 0;
    for (String name : chosen) {
      TaxGroup g = memo.computeIfAbsent(name, k -> group(release, k));
      if (g == null) continue;
      counts.merge(g, 1, Integer::sum);
      matched++;
    }
    List<Map.Entry<TaxGroup, Integer>> top = new ArrayList<>(counts.entrySet());
    top.sort((a, b) -> b.getValue().equals(a.getValue()) ? a.getKey().name().compareTo(b.getKey().name())
        : Integer.compare(b.getValue(), a.getValue()));
    Map<String, Double> shares = new TreeMap<>();
    for (var e : top.subList(0, Math.min(TOP_GROUPS, top.size()))) {
      shares.put(e.getKey().name(), Math.round(1000.0 * e.getValue() / matched) / 1000.0);
    }
    return FinderJson.mapper().writeValueAsString(shares);
  }

  /** The group of the name's match, or null when it has none or CLB cannot match the name. A CLB outage defers. */
  private TaxGroup group(int release, String name) {
    try {
      ClbMatch m = clb.match(release, new MatchQuery(name, null, null, new TreeMap<>()));
      return TaxGroups.of(m);
    } catch (UnmatchableNameException e) {
      LOG.debug("Sampling: CLB cannot match {}", name);
      return null;
    }
  }

  private static Work transientWork(SampleArticle a) {
    return new Work(null, null, null, null, a.title(), null, null, null, null, null, null, null, null, null, null,
        null, a.abstractText(), null, null, null, null, null, null, null, null, null, a.abstractJats(), null, null,
        null, null, null, null);
  }

  /**
   * Runs a finder run, reported to the service register ({@link FinderCalls}): fails fast while the service is held
   * down; an unavailable finder defers the task by 30 minutes without using an attempt.
   */
  <T> T guarded(Supplier<T> call) {
    return calls.reported(call);
  }
}

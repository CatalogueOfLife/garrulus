package org.catalogueoflife.garrulus.indexer;

import java.math.BigDecimal;
import java.net.URI;
import java.net.http.HttpClient;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Arrays;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import org.catalogueoflife.garrulus.store.blob.BlobStore;
import org.catalogueoflife.garrulus.store.net.PublicHost;
import org.catalogueoflife.garrulus.store.blob.FileBlobStore;
import org.catalogueoflife.garrulus.store.crawl.CrawlHostMapper;
import org.catalogueoflife.garrulus.store.notice.AdminNoticeMapper;
import org.catalogueoflife.garrulus.store.ident.WorkIdentifierMapper;
import org.catalogueoflife.garrulus.store.ident.WorkSightingMapper;
import org.catalogueoflife.garrulus.indexer.backfill.SnapshotClient;
import org.catalogueoflife.garrulus.indexer.content.LicencePolicy;
import org.catalogueoflife.garrulus.indexer.cost.OpenAlexBudget;
import org.catalogueoflife.garrulus.indexer.crossref.CrossrefClient;
import org.catalogueoflife.garrulus.indexer.harvest.HarvestOutage;
import org.catalogueoflife.garrulus.indexer.http.CrawlPolicy;
import org.catalogueoflife.garrulus.indexer.http.challenge.AnubisSolver;
import org.catalogueoflife.garrulus.indexer.http.challenge.ChallengeHosts;
import org.catalogueoflife.garrulus.indexer.http.challenge.ChallengeNotices;
import org.catalogueoflife.garrulus.indexer.http.challenge.Challenges;
import org.catalogueoflife.garrulus.indexer.http.HttpStats;
import org.catalogueoflife.garrulus.indexer.http.PoliteHttp;
import org.catalogueoflife.garrulus.indexer.http.TrustedAuthorities;
import org.catalogueoflife.garrulus.indexer.match.ClbClient;
import org.catalogueoflife.garrulus.indexer.lookup.FeedDiscoveryTrigger;
import org.catalogueoflife.garrulus.indexer.openalex.OpenAlexClient;
import org.catalogueoflife.garrulus.indexer.registry.DoajClient;
import org.catalogueoflife.garrulus.indexer.registry.SeedUpsert;
import org.catalogueoflife.garrulus.indexer.service.ServiceRegister;
import org.catalogueoflife.garrulus.indexer.source.SeedProperties;
import org.catalogueoflife.garrulus.indexer.stats.LevelProperties;
import org.catalogueoflife.garrulus.indexer.source.SourceSeeder;
import org.catalogueoflife.garrulus.indexer.stats.DisciplineService;
import org.catalogueoflife.garrulus.indexer.zobodat.ZobodatProperties;
import org.catalogueoflife.garrulus.store.registry.SourceSignalMapper;
import org.catalogueoflife.garrulus.store.route.SourceRouteMapper;
import org.catalogueoflife.garrulus.store.source.SourceMapper;
import org.catalogueoflife.garrulus.store.task.TaskQueue;
import org.catalogueoflife.garrulus.store.usage.ApiUsageMapper;
import org.catalogueoflife.garrulus.store.work.WorkMapper;
import org.catalogueoflife.garrulus.store.work.WorkUpsert;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.properties.bind.Bindable;
import org.springframework.boot.convert.DurationStyle;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;

/**
 * The one place that creates and binds the harvest beans. Properties (all optional, env names in
 * {@code application.yml}): {@code garrulus.openalex.*}, {@code garrulus.seed.*}, {@code garrulus.http.*},
 * {@code garrulus.content.*}, {@code garrulus.crossref.*}, {@code garrulus.snapshot.*} and {@code garrulus.crawl.*}. The content and
 * Crossref properties are read by the content tasks.
 */
@Configuration
public class HarvestConfig {

  private static final org.slf4j.Logger LOG = org.slf4j.LoggerFactory.getLogger(HarvestConfig.class);
  static final String CROSSREF_HOST = "api.crossref.org";

  @Bean
  Clock clock() {
    return Clock.systemUTC();
  }

  /**
   * The default per-host intervals, each overridable as {@code garrulus.http.min-interval.<host>=<duration>}. While
   * {@code garrulus.zobodat.enabled} is off every request to zobodat.at and its subdomains is refused ({@link
   * #refusedHosts}); while it is on, zobodat.at allows one request in flight and at least one second between starts,
   * whatever {@code garrulus.http.max-in-flight} and the intervals say ({@link #maxInFlight(String, boolean)},
   * {@link #zobodatPace}). Crossref has its published limits as defaults ({@link #crossrefInFlight}).
   */
  @Bean
  PoliteHttp politeHttp(Environment env, CrawlPolicy crawl, ServiceRegister services,
      @Value("${garrulus.http.max-response-bytes:52428800}") long maxResponseBytes,
      @Value("${garrulus.http.response-timeout:5m}") Duration responseTimeout,
      @Value("${garrulus.http.site-pause:30m}") Duration sitePause,
      @Value("${garrulus.http.max-in-flight:}") String maxInFlight,
      @Value("${garrulus.http.challenge-hosts:}") String challengeHosts,
      @Value("${garrulus.http.challenge-time-limit:30s}") Duration challengeTimeLimit,
      @Value("${garrulus.http.challenge-max-difficulty:6}") int challengeMaxDifficulty,
      AdminNoticeMapper notices, ZobodatProperties zobodat) {
    Challenges challenges = Challenges.of(ChallengeHosts.parse(challengeHosts), Clock.systemUTC(),
        new AnubisSolver(challengeTimeLimit, challengeMaxDifficulty), challengeNotices(notices, Clock.systemUTC()));
    return new PoliteHttp(httpClient(), zobodatPace(intervals(env), zobodat.enabled()), PoliteHttp.userAgent(),
        Clock.systemUTC(), d -> Thread.sleep(d), maxResponseBytes, new PublicHost(PublicHost.DNS),
        trustedAuthorities(env), crawl, services, crossrefInFlight(maxInFlight(maxInFlight, zobodat.enabled()), env), challenges,
        refusedHosts(zobodat), responseTimeout, sitePause);
  }

  /**
   * The hosts PoliteHttp refuses for every caller ({@code HostRefused}, nothing sent): zobodat.at and its subdomains
   * while {@code garrulus.zobodat.enabled} is off, whatever route, adapter or discovery names them; none while it is on.
   */
  static Predicate<java.net.URI> refusedHosts(ZobodatProperties zobodat) {
    return zobodat.enabled() ? u -> false : ZobodatProperties::isZobodat;
  }

  /** With the ZOBODAT switch on, zobodat.at is spaced at least one second, whatever its configured interval. */
  static Map<String, Duration> zobodatPace(Map<String, Duration> intervals, boolean zobodatOn) {
    if (!zobodatOn) return intervals;
    Map<String, Duration> m = new HashMap<>(intervals);
    m.merge(ZobodatProperties.HOST, Duration.ofSeconds(1), (a, b) -> a.compareTo(b) >= 0 ? a : b);
    return m;
  }

  /** One {@code CHALLENGE_UNSOLVED} admin notice a day per consented host (the key makes a repeat add nothing). */
  static ChallengeNotices challengeNotices(AdminNoticeMapper notices, Clock clock) {
    return (host, outcome, detail) -> {
      LocalDate today = LocalDate.now(clock.withZone(ZoneOffset.UTC));
      if (notices.insert("CHALLENGE_UNSOLVED", "challenge-unsolved:" + host + ":" + today,
          "Garrulus: the bot challenge of " + host + " was not answered",
          "The site " + host + " is listed in garrulus.http.challenge-hosts, but its Anubis bot challenge could not be "
              + "answered (" + outcome + "): " + detail + ". Requests to the site now get the challenge page, a "
              + "refusal, and the host is not tried again for an hour. Check the site's Anubis version and policy "
              + "against AnubisSolver (docs/adr/0014-html-adapters.md).") > 0) {
        LOG.warn("Anubis challenge of {} not answered ({}): {}", host, outcome, detail);
      }
    };
  }

  /**
   * As {@link #maxInFlight(String)}; with the ZOBODAT switch on, zobodat.at allows one request in flight whatever the
   * configuration says (ZOBODAT's condition does not depend on a variable that may be forgotten).
   */
  static Map<String, Integer> maxInFlight(String spec, boolean zobodatOn) {
    Map<String, Integer> m = maxInFlight(spec);
    if (zobodatOn) {
      Integer configured = m.put(ZobodatProperties.HOST, 1);
      if (configured != null && configured != 1) {
        LOG.warn("garrulus.http.max-in-flight: zobodat.at={} ignored, ZOBODAT allows one request at a time", configured);
      }
    }
    return m;
  }

  /**
   * Crossref's published limits of the requests in flight, unless {@code garrulus.http.max-in-flight} names the host: 3 in
   * the polite pool ({@code garrulus.crossref.mailto} set), 1 in the public one. An answer can take seconds, so the
   * spacing alone let five or six overlap and more than half of the calls were refused with 429.
   */
  static Map<String, Integer> crossrefInFlight(Map<String, Integer> configured, Environment env) {
    Map<String, Integer> m = new HashMap<>(configured);
    m.putIfAbsent(CROSSREF_HOST, politeCrossref(env) ? 3 : 1);
    return m;
  }

  private static boolean politeCrossref(Environment env) {
    return !env.getProperty("garrulus.crossref.mailto", "").isBlank();
  }

  /**
   * {@code host=n,...}: the hosts that allow only {@code n} requests in flight at once; blank entries skipped. A host
   * is read as its limiter key ({@link PoliteHttp#keyFor}: {@code www.zobodat.at} is {@code zobodat.at}, any Pensoft host
   * {@code *.pensoft.net}).
   */
  static Map<String, Integer> maxInFlight(String spec) {
    Map<String, Integer> m = new HashMap<>();
    for (String entry : spec.split(",")) {
      if (entry.isBlank()) continue;
      int eq = entry.indexOf('=');
      if (eq <= 0) throw new IllegalArgumentException("garrulus.http.max-in-flight: not host=n: " + entry);
      int n;
      try {
        n = Integer.parseInt(entry.substring(eq + 1).strip());
      } catch (NumberFormatException e) {
        throw new IllegalArgumentException("garrulus.http.max-in-flight: not host=n: " + entry, e);
      }
      if (n < 1) throw new IllegalArgumentException("garrulus.http.max-in-flight: n must be at least 1: " + entry);
      m.put(PoliteHttp.keyFor(null, entry.substring(0, eq).strip()), n);
    }
    return m;
  }

  /**
   * The crawling policy of journal sites: {@code garrulus.crawl.min-delay} (5s) between requests to a site without a
   * Crawl-delay, {@code garrulus.crawl.host-delays} ({@code host=duration,...}) for hosts that get another spacing.
   */
  @Bean
  CrawlPolicy crawlPolicy(CrawlHostMapper crawlHosts, Clock clock,
      @Value("${garrulus.crawl.min-delay:5s}") Duration minDelay,
      @Value("${garrulus.crawl.host-delays:}") String hostDelays) {
    return new CrawlPolicy(crawlHosts, clock, minDelay, hostDelays(hostDelays));
  }

  /** {@code host=duration,...} (durations as {@code 1s}, {@code 500ms} or ISO-8601); blank entries skipped. */
  static Map<String, Duration> hostDelays(String spec) {
    Map<String, Duration> m = new HashMap<>();
    for (String entry : spec.split(",")) {
      if (entry.isBlank()) continue;
      int eq = entry.indexOf('=');
      if (eq <= 0) throw new IllegalArgumentException("garrulus.crawl.host-delays: not host=duration: " + entry);
      m.put(entry.substring(0, eq).strip().toLowerCase(Locale.ROOT),
          DurationStyle.detectAndParse(entry.substring(eq + 1).strip()));
    }
    return m;
  }

  /** The counters of the shared PoliteHttp, also fed by the content routes and top-ups. */
  @Bean
  HttpStats httpStats(PoliteHttp http) {
    return http.stats();
  }

  /**
   * HTTP/1.1 only: Europe PMC (www.ebi.ac.uk) ends every HTTP/2 stream of the JDK client with an EOF, while HTTP/1.1
   * works. Requests are spaced per host anyway, so HTTP/2 multiplexing buys nothing here. No redirects: PoliteHttp
   * follows them itself and checks every hop.
   */
  static HttpClient httpClient() {
    return HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1).followRedirects(HttpClient.Redirect.NEVER)
        .build();
  }

  /**
   * The base URLs of the services PoliteHttp fetches (never public-url, gnfinder, a finder service, GROBID or
   * LibreTranslate). Each has its default in {@code application.yml}, not only in a {@code @Value}, so that the
   * environment holds it: a key the environment does not know trusts nothing.
   */
  static final List<String> SERVICE_URLS = List.of("garrulus.openalex.base-url",
      "garrulus.openalex.content.base-url", "garrulus.snapshot.base-url", "garrulus.clb.base-url",
      "garrulus.clb.match-base-url", "garrulus.crossref.base-url", "garrulus.europepmc.base-url",
      "garrulus.doaj.base-url", "garrulus.pmc.base-url", "garrulus.ncbi.idconv.base-url", "garrulus.pensoft.base-url",
      "garrulus.zenodo.base-url", "garrulus.datacite.base-url", "garrulus.jstage.base-url",
      "garrulus.discovery.plazi.base-url", "garrulus.discovery.issnl.url",
      "garrulus.discovery.pkp-beacon.url", "garrulus.finder.xr-zip-url", "garrulus.links.plazi.base-url",
      "garrulus.links.wikidata.base-url", "garrulus.links.ipni.base-url", "garrulus.links.biodiversitypmc.base-url",
      "garrulus.content.topup.springer.base-url", "garrulus.content.topup.scielo.base-url",
      "garrulus.content.topup.cinii.base-url", "garrulus.content.institutional.elsevier.base-url",
      "garrulus.content.institutional.wiley.base-url");

  /**
   * The authorities PoliteHttp may fetch whatever their addresses, while a chain stays on them: the exact scheme, host
   * and port of each configured service base URL ({@link #SERVICE_URLS}: a local CLB bundle, a test server) and the
   * entries of {@code garrulus.http.trusted-hosts} (comma-separated; {@code host:port}, a URL, or a bare host for
   * any port of it). URLs from registrations, discovery or route configs are never trusted.
   */
  static TrustedAuthorities trustedAuthorities(Environment env) {
    List<String> entries = new java.util.ArrayList<>();
    for (String key : SERVICE_URLS) {
      String v = env.getProperty(key);
      if (v != null && !v.isBlank()) entries.add(v.strip());
    }
    entries.addAll(Arrays.asList(env.getProperty("garrulus.http.trusted-hosts", "").split(",")));
    return TrustedAuthorities.of(entries);
  }

  static Map<String, Duration> intervals(Environment env) {
    Map<String, Duration> intervals = new HashMap<>(PoliteHttp.defaultIntervals());
    // the public pool allows one list request a second, the polite one (the default of PoliteHttp) three
    if (!politeCrossref(env)) intervals.put(CROSSREF_HOST, Duration.ofSeconds(1));
    // a local CLB bundle is not rate limited (unless configured below)
    String match = env.getProperty("garrulus.clb.match-base-url", "");
    if (!match.isBlank()) {
      try {
        String host = URI.create(match.strip()).getHost();
        if (host != null) intervals.put(host.toLowerCase(Locale.ROOT), Duration.ZERO);
      } catch (IllegalArgumentException e) {
        // an unusable URL fails where it is used
      }
    }
    // bound as text: a Map<String, Duration> would split a host name at its dots
    Binder.get(env).bind("garrulus.http.min-interval", Bindable.mapOf(String.class, String.class))
        .ifBound(m -> m.forEach((host, v) -> intervals.put(host, DurationStyle.detectAndParse(v))));
    return intervals;
  }

  @Bean
  OpenAlexBudget openAlexBudget(ApiUsageMapper usage, Clock clock,
      @Value("${garrulus.openalex.max-daily-usd:1.00}") BigDecimal maxDailyUsd,
      @Value("${garrulus.openalex.content.reserve-usd:0.30}") BigDecimal contentReserveUsd,
      @Value("${garrulus.openalex.api-key:}") String apiKey) {
    return new OpenAlexBudget(usage, maxDailyUsd, contentReserveUsd, clock, apiKey.isBlank() ? null : apiKey);
  }

  @Bean
  OpenAlexClient openAlexClient(PoliteHttp http, OpenAlexBudget budget,
      @Value("${garrulus.openalex.api-key:}") String apiKey,
      @Value("${garrulus.openalex.base-url:https://api.openalex.org}") String baseUrl) {
    return new OpenAlexClient(http, budget, apiKey.isBlank() ? null : apiKey, baseUrl);
  }

  @Bean
  CrossrefClient crossrefClient(PoliteHttp http, @Value("${garrulus.crossref.mailto:}") String mailto,
      @Value("${garrulus.crossref.base-url:https://api.crossref.org}") String baseUrl) {
    return new CrossrefClient(http, mailto.isBlank() ? null : mailto, baseUrl);
  }

  /** The DOAJ search API v4 (journal metadata for IDENTIFY_SOURCE and DOAJ discovery). */
  @Bean
  DoajClient doajClient(PoliteHttp http,
      @Value("${garrulus.doaj.base-url:https://doaj.org/api/v4}") String baseUrl) {
    return new DoajClient(http, baseUrl);
  }

  @Bean
  ClbClient clbClient(PoliteHttp http, HarvestOutage outage,
      @Value("${garrulus.clb.base-url:https://api.checklistbank.org}") String baseUrl,
      @Value("${garrulus.clb.match-base-url:}") String matchBaseUrl) {
    return new ClbClient(http, baseUrl, matchBaseUrl, outage);
  }

  /** The free OpenAlex snapshot: the manifest through PoliteHttp, the works files streamed with a read timeout. */
  @Bean
  SnapshotClient snapshotClient(PoliteHttp http,
      @Value("${garrulus.snapshot.base-url:https://openalex.s3.amazonaws.com}") String baseUrl,
      @Value("${garrulus.snapshot.read-timeout:5m}") Duration readTimeout) {
    return new SnapshotClient(http, baseUrl, readTimeout);
  }

  @Bean
  WorkUpsert workUpsert(WorkMapper works, WorkIdentifierMapper identifiers, WorkSightingMapper sightings) {
    return new WorkUpsert(works, identifiers, sightings);
  }

  @Bean
  SeedProperties seedProperties(
      @Value("${garrulus.seed.core-min-works:20}") int coreMinWorks,
      @Value("${garrulus.seed.core-min-share:0.30}") double coreMinShare,
      @Value("${garrulus.seed.broad-min-works:30}") int broadMinWorks,
      @Value("${garrulus.seed.broad-min-share:0.50}") double broadMinShare,
      @Value("${garrulus.seed.candidate-min-works:10}") int candidateMinWorks,
      @Value("${garrulus.seed.taxonomy-topics:}") String taxonomyTopics) {
    List<String> topics = Arrays.stream(taxonomyTopics.split("[,|\\s]+")).filter(x -> !x.isEmpty()).toList();
    return new SeedProperties(coreMinWorks, coreMinShare, broadMinWorks, broadMinShare, candidateMinWorks,
        topics.isEmpty() ? SeedProperties.DEFAULT_TAXONOMY_TOPICS : topics);
  }

  /** The thresholds of a journal's level ({@code garrulus.levels.*}), read by the categoriser and the sampling. */
  @Bean
  LevelProperties levelProperties(
      @Value("${garrulus.levels.taxonomic-act-share:0.05}") float taxonomicActShare,
      @Value("${garrulus.levels.species-names:1.0}") float speciesNames,
      @Value("${garrulus.levels.broad-names:0.1}") float broadNames,
      @Value("${garrulus.levels.min-works:20}") int minWorks,
      @Value("${garrulus.levels.min-articles:5}") int minArticles) {
    return new LevelProperties(taxonomicActShare, speciesNames, broadNames, minWorks, minArticles);
  }

  @Bean
  SourceSeeder sourceSeeder(OpenAlexClient client, SourceMapper sources, SourceRouteMapper routes, TaskQueue queue,
      SeedProperties props, Clock clock, DisciplineService disciplines, SeedUpsert upsert,
      SourceSignalMapper signals, @Value("${garrulus.openalex.api-key:}") String apiKey,
      FeedDiscoveryTrigger feedDiscovery) {
    return new SourceSeeder(client, sources, routes, queue, props, clock, disciplines, upsert, signals,
        !apiKey.isBlank(), feedDiscovery);
  }

  @Bean
  BlobStore blobStore(@Value("${garrulus.blobs.dir:./data/blobs}") String dir) {
    return new FileBlobStore(Path.of(dir));
  }

  @Bean
  LicencePolicy licencePolicy(
      @Value("${garrulus.content.open-licences:cc-by,cc-by-sa,cc0,public-domain,ogl,boai}") String open) {
    return new LicencePolicy(Arrays.stream(open.split(",")).map(String::trim).filter(x -> !x.isEmpty())
        .collect(Collectors.toSet()));
  }
}

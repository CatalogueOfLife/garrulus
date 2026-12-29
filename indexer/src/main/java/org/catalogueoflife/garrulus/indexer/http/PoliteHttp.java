package org.catalogueoflife.garrulus.indexer.http;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.UnknownHostException;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.ByteBuffer;
import java.nio.channels.UnresolvedAddressException;
import java.time.Clock;
import java.time.DateTimeException;
import java.time.Duration;
import java.time.Instant;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Flow;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Predicate;
import org.catalogueoflife.garrulus.indexer.http.challenge.AnubisSolver;
import org.catalogueoflife.garrulus.indexer.http.challenge.Challenges;
import org.catalogueoflife.garrulus.indexer.layer.oai.OaiPmhClient;
import org.catalogueoflife.garrulus.indexer.service.Permit;
import org.catalogueoflife.garrulus.indexer.service.ServiceDown;
import org.catalogueoflife.garrulus.indexer.service.ServiceRegister;
import org.catalogueoflife.garrulus.store.net.PublicHost;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * The one HTTP entry point for every external service: per-host spacing, the Garrulus user agent
 * and bounded retries. One instance is shared by all worker threads.
 *
 * <p>Redirects (301, 302, 303, 307, 308; at most {@value #MAX_REDIRECTS}, never from https to http, always as a GET)
 * are followed here, not by the client (build it with {@code Redirect.NEVER}), and the start URL and every hop must pass
 * {@link PublicHost} before a request goes out: route URLs come from registrations and discovery, and a public site
 * must not be able to send a request into the GBIF network. Only the configured services are exempt
 * ({@link TrustedAuthorities}: exact scheme, host and port), and only while every hop so far was one of them: once a
 * chain has passed an untrusted authority, every later hop is checked, so a public site cannot redirect into a trusted
 * local service either. The JDK client resolves the name again when it connects, so DNS rebinding between check and
 * connect is a known limit (ADR-0009); {@code JournalPage}, which reads pages users register, pins the connection
 * instead.
 *
 * <p>Every request to a journal site also passes the {@link CrawlPolicy} (robots.txt, crawl delays, opt-outs): every
 * hop that is not a trusted authority (while the chain stayed on them), except requests of the OAI-PMH channel, which an
 * endpoint invites, and of {@link #PENSOFT_CHANNEL}, Pensoft's article XML API. A refusal is a {@link CrawlRefused}.
 *
 * <p>A request to a service of the {@link ServiceRegister} takes a permit before anything else (before the host's
 * spacing): a service held down fails fast with {@link ServiceDown}, nothing sent. Only the start URL's authority takes
 * part. Its outcome: any answer of that authority other than 502, 503 and 504 ({@link Permit#failureStatus}: 4xx, 429,
 * a plain 500 and a redirect included, also when the body then passes the deadline or the cap) is a success; a 502, 503
 * or 504 of it after the retries, or a connection failure before its status line (an unknown host where that is an
 * outage), a failure; anything else (a passed deadline before the head, a stream broken after it, a refusal, a failing
 * redirect target on another host) no outcome. Only the first outcome counts, so a 429 or 500 followed by 503s within
 * one call is a success. A 5xx or I/O failure whose retry would pass the deadline ends as a passed deadline too, and so
 * gives no outcome either.
 *
 * <p>Any other site that keeps failing is left alone for {@code garrulus.http.site-pause}: a {@link SitePaused}, nothing
 * sent, not even its robots.txt; then one request tests it ({@link SitePauses}). Every hop of a redirect chain is asked
 * for its own site.
 *
 * <p>An Anubis page (its bot challenge, or its deny or error page; status 200) is never returned as content by
 * {@link #get}: the challenge of a host in {@code garrulus.http.challenge-hosts} is answered ({@link AnubisSolver}, one
 * solve at a time per host) and the request repeated once; when the host is not listed, its solving is paused after a
 * failure, or the answer fails, the call throws a {@link ChallengeRefused} (non-retryable). The hosts the instance
 * refuses for every caller (zobodat.at while {@code garrulus.zobodat.enabled} is off) are a {@link HostRefused}, nothing
 * sent.
 */
public class PoliteHttp {

  static final Duration DEFAULT_INTERVAL = Duration.ofSeconds(1);
  static final Duration DEFAULT_RETRY_AFTER = Duration.ofSeconds(10);
  static final Duration MAX_RETRY_AFTER = Duration.ofSeconds(120);
  /**
   * The pause after a first 429 without a Retry-After, for hosts whose limits are counted per second: the default would
   * leave them idle for ten times as long as the limit lasts. It doubles with every further 429 of the same call, up to
   * {@link #DEFAULT_RETRY_AFTER}. Crossref: 3 requests a second, 3 at once, and no Retry-After (2026).
   */
  static final Map<String, Duration> SHORT_PAUSE = Map.of("api.crossref.org", Duration.ofSeconds(2));
  /**
   * Hosts whose spacing grows with every 429, up to this interval, and shrinks again with every answer
   * ({@link HostLimiter#refused}). Crossref refused a third to a half of our requests although they kept to its published
   * limits (garrulus.app, December 2026), so its limits say too little about the pace it takes.
   */
  static final Map<String, Duration> SLOWEST = Map.of("api.crossref.org", Duration.ofSeconds(10));
  static final int THROTTLE_RETRIES = 3;
  static final Duration[] ERROR_BACKOFF = {Duration.ofSeconds(2), Duration.ofSeconds(8)};
  static final String PENSOFT_KEY = "*.pensoft.net";
  /** One limiter for zobodat.at, every subdomain and every channel: the site allows one request at a time. */
  static final String ZOBODAT_KEY = "zobodat.at";
  private static final Logger LOG = LoggerFactory.getLogger(PoliteHttp.class);
  /** Until the headers arrive; also the whole robots.txt request, body included. */
  private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(60);
  /** The default of {@code garrulus.http.response-timeout}. */
  public static final Duration DEFAULT_RESPONSE_TIMEOUT = Duration.ofMinutes(5);
  static final int MAX_REDIRECTS = 5;
  /**
   * The longest a call with a {@code slotWait} waits for the host's spacing once it has sent a request: at a redirect hop,
   * a retry or a challenge's answer (or one interval, when that is longer). Its first request waits {@code slotWait} at
   * most (or one interval): behind another one that waits for the same host its worker does something else meanwhile. A
   * call that has begun is more patient: leaving it would waste what the host has answered, and call a host that fails busy.
   */
  static final Duration MAX_SPACING_WAIT = Duration.ofSeconds(30);
  /** A page of a consented host is looked at for an Anubis challenge only up to this size (they are a few KiB). */
  private static final int MAX_CHALLENGE_PAGE = 1 << 20;
  /** After a challenge that was not answered, the host is not solved again for this long (no retry loop). */
  static final long SOLVE_PAUSE_MINUTES = 60;
  /** The most characters of a page-derived text (the solver's detail) that go into an admin notice or a log line. */
  static final int MAX_NOTICE_DETAIL = 300;
  /** The bytes every Anubis page carries (its {@code anubis_challenge} or {@code anubis_version} script): a cheap first test. */
  private static final byte[] ANUBIS_MARK = "anubis_".getBytes(java.nio.charset.StandardCharsets.US_ASCII);
  private static final Set<Integer> REDIRECTS = Set.of(301, 302, 303, 307, 308);
  /** Trusted by the convenience constructors (tests and tools against a local mock server): any port. */
  static final TrustedAuthorities LOOPBACK = TrustedAuthorities.of(Set.of("localhost", "127.0.0.1", "[::1]"));

  private final HttpClient client;
  private final Map<String, Duration> intervals;
  private final String userAgent;
  private final Clock clock;
  private final HostLimiter.Sleeper sleeper;
  private final Map<String, HostLimiter> limiters = new ConcurrentHashMap<>();
  private final long maxResponseBytes;
  private final PublicHost hosts;
  private final TrustedAuthorities trusted;
  private final CrawlPolicy crawl;
  private final HttpStats stats = new HttpStats();
  private final ServiceRegister services;
  private final Map<String, Integer> maxInFlight;
  private final Challenges challenges;
  private final Predicate<URI> refusedHosts;
  private final Duration responseTimeout;
  private final SitePauses sites;
  /** One solve at a time per consented host (its {@code ChallengeHosts} entry). */
  private final Map<String, ReentrantLock> solving = new ConcurrentHashMap<>();

  /** The default of {@code garrulus.http.max-response-bytes}: 50 MiB. */
  public static final long DEFAULT_MAX_RESPONSE_BYTES = 52_428_800L;

  public PoliteHttp(HttpClient client, Map<String, Duration> minIntervalPerHost, String userAgent,
      Clock clock, HostLimiter.Sleeper sleeper) {
    this(client, minIntervalPerHost, userAgent, clock, sleeper, DEFAULT_MAX_RESPONSE_BYTES);
  }

  /**
   * A body above {@code maxResponseBytes} is read no further and fails as a non-retryable {@link HttpProblem}. Trusts
   * the loopback names on any port (tests and tools against a local server); production passes its own trust.
   */
  public PoliteHttp(HttpClient client, Map<String, Duration> minIntervalPerHost, String userAgent,
      Clock clock, HostLimiter.Sleeper sleeper, long maxResponseBytes) {
    this(client, minIntervalPerHost, userAgent, clock, sleeper, maxResponseBytes, new PublicHost(PublicHost.DNS),
        LOOPBACK);
  }

  /**
   * {@code hosts} decides which URLs may be fetched (start and every redirect hop), {@code trusted} the service
   * authorities exempt from it while a chain has stayed on them. No crawling policy ({@link CrawlPolicy#OFF}).
   */
  public PoliteHttp(HttpClient client, Map<String, Duration> minIntervalPerHost, String userAgent,
      Clock clock, HostLimiter.Sleeper sleeper, long maxResponseBytes, PublicHost hosts, TrustedAuthorities trusted) {
    this(client, minIntervalPerHost, userAgent, clock, sleeper, maxResponseBytes, hosts, trusted, CrawlPolicy.OFF);
  }

  /** As above, with the crawling policy every journal-site request obeys; no service register. */
  public PoliteHttp(HttpClient client, Map<String, Duration> minIntervalPerHost, String userAgent,
      Clock clock, HostLimiter.Sleeper sleeper, long maxResponseBytes, PublicHost hosts, TrustedAuthorities trusted,
      CrawlPolicy crawl) {
    this(client, minIntervalPerHost, userAgent, clock, sleeper, maxResponseBytes, hosts, trusted, crawl,
        ServiceRegister.NONE);
  }

  /** As above, with the register of the services whose requests fail fast while they are held down (production). */
  public PoliteHttp(HttpClient client, Map<String, Duration> minIntervalPerHost, String userAgent,
      Clock clock, HostLimiter.Sleeper sleeper, long maxResponseBytes, PublicHost hosts, TrustedAuthorities trusted,
      CrawlPolicy crawl, ServiceRegister services) {
    this(client, minIntervalPerHost, userAgent, clock, sleeper, maxResponseBytes, hosts, trusted, crawl, services,
        Map.of());
  }

  /**
   * As above, with {@code maxInFlight}: the limiter keys ({@link #keyFor}: a host, {@code *.pensoft.net},
   * {@code zobodat.at}) that allow that many requests in flight at once, from {@code garrulus.http.max-in-flight}. Any
   * other key is limited by spacing only.
   */
  public PoliteHttp(HttpClient client, Map<String, Duration> minIntervalPerHost, String userAgent,
      Clock clock, HostLimiter.Sleeper sleeper, long maxResponseBytes, PublicHost hosts, TrustedAuthorities trusted,
      CrawlPolicy crawl, ServiceRegister services, Map<String, Integer> maxInFlight) {
    this(client, minIntervalPerHost, userAgent, clock, sleeper, maxResponseBytes, hosts, trusted, crawl, services,
        maxInFlight, Challenges.NONE);
  }

  /**
   * As above, with {@code challenges}: the consented hosts ({@code garrulus.http.challenge-hosts}) whose bot challenge
   * is answered (see {@link AnubisSolver}); only their requests carry the challenge cookies.
   */
  public PoliteHttp(HttpClient client, Map<String, Duration> minIntervalPerHost, String userAgent,
      Clock clock, HostLimiter.Sleeper sleeper, long maxResponseBytes, PublicHost hosts, TrustedAuthorities trusted,
      CrawlPolicy crawl, ServiceRegister services, Map<String, Integer> maxInFlight, Challenges challenges) {
    this(client, minIntervalPerHost, userAgent, clock, sleeper, maxResponseBytes, hosts, trusted, crawl, services,
        maxInFlight, challenges, NONE_REFUSED);
  }

  /**
   * As above, with {@code refusedHosts}: the hosts this instance never sends a request to, for any caller (production:
   * zobodat.at and its subdomains while {@code garrulus.zobodat.enabled} is off). Such a start URL or redirect hop is a
   * {@link HostRefused}, nothing sent, not even its robots.txt.
   */
  public PoliteHttp(HttpClient client, Map<String, Duration> minIntervalPerHost, String userAgent,
      Clock clock, HostLimiter.Sleeper sleeper, long maxResponseBytes, PublicHost hosts, TrustedAuthorities trusted,
      CrawlPolicy crawl, ServiceRegister services, Map<String, Integer> maxInFlight, Challenges challenges,
      Predicate<URI> refusedHosts) {
    this(client, minIntervalPerHost, userAgent, clock, sleeper, maxResponseBytes, hosts, trusted, crawl, services,
        maxInFlight, challenges, refusedHosts, DEFAULT_RESPONSE_TIMEOUT);
  }

  /**
   * As above, with {@code responseTimeout} ({@code garrulus.http.response-timeout}): one exchange (each hop, each
   * retry), body included, must be done within it, from the moment it is sent; the waits for the host's slot and spacing
   * do not count. Past it the exchange is cancelled and a retryable {@link HttpProblem} thrown, not asked again in the
   * same call. A call with a deadline of its own has that one instead; robots.txt gets at most 60 s.
   */
  public PoliteHttp(HttpClient client, Map<String, Duration> minIntervalPerHost, String userAgent,
      Clock clock, HostLimiter.Sleeper sleeper, long maxResponseBytes, PublicHost hosts, TrustedAuthorities trusted,
      CrawlPolicy crawl, ServiceRegister services, Map<String, Integer> maxInFlight, Challenges challenges,
      Predicate<URI> refusedHosts, Duration responseTimeout) {
    this(client, minIntervalPerHost, userAgent, clock, sleeper, maxResponseBytes, hosts, trusted, crawl, services,
        maxInFlight, challenges, refusedHosts, responseTimeout, Duration.ZERO);
  }

  /**
   * As above, with {@code sitePause} ({@code garrulus.http.site-pause}): how long a site outside the service register is
   * left alone that keeps failing ({@link SitePauses}); zero, as in the other constructors: never.
   */
  public PoliteHttp(HttpClient client, Map<String, Duration> minIntervalPerHost, String userAgent,
      Clock clock, HostLimiter.Sleeper sleeper, long maxResponseBytes, PublicHost hosts, TrustedAuthorities trusted,
      CrawlPolicy crawl, ServiceRegister services, Map<String, Integer> maxInFlight, Challenges challenges,
      Predicate<URI> refusedHosts, Duration responseTimeout, Duration sitePause) {
    this.sites = new SitePauses(sitePause, clock);
    this.responseTimeout = responseTimeout;
    this.refusedHosts = refusedHosts;
    this.challenges = challenges;
    this.maxInFlight = Map.copyOf(maxInFlight);
    this.services = services;
    this.crawl = crawl;
    this.hosts = hosts;
    this.trusted = trusted;
    this.maxResponseBytes = maxResponseBytes;
    this.client = client;
    this.intervals = Map.copyOf(minIntervalPerHost);
    this.userAgent = userAgent;
    this.clock = clock;
    this.sleeper = sleeper;
  }

  /** An instance with the default intervals, real sleeping, the UTC system clock and public hosts only. */
  public static PoliteHttp withDefaults(HttpClient client) {
    return new PoliteHttp(client, defaultIntervals(), userAgent(), Clock.systemUTC(), d -> Thread.sleep(d),
        DEFAULT_MAX_RESPONSE_BYTES, new PublicHost(PublicHost.DNS), TrustedAuthorities.NONE);
  }

  /** Defaults by host name; {@code *.pensoft.net} is one entry for all Pensoft hosts. */
  public static Map<String, Duration> defaultIntervals() {
    Map<String, Duration> m = new HashMap<>();
    m.put("api.openalex.org", Duration.ofMillis(100));
    m.put("content.openalex.org", Duration.ofSeconds(1));
    m.put("api.checklistbank.org", Duration.ZERO);
    m.put("api.crossref.org", Duration.ofMillis(350)); // 3 list requests a second per mailto (2026)
    m.put("www.ebi.ac.uk", Duration.ofMillis(200));
    m.put("doaj.org", Duration.ofMillis(600)); // DOAJ allows 2 requests a second
    m.put("dataverse.harvard.edu", Duration.ofSeconds(1));
    m.put("tb.plazi.org", Duration.ofSeconds(1));
    m.put("zenodo.org", Duration.ofSeconds(2)); // 30 anonymous requests a minute (x-ratelimit-limit, 2026)
    m.put("query.wikidata.org", Duration.ofSeconds(1));
    m.put("www.ipni.org", Duration.ofSeconds(1));
    m.put("biodiversitypmc.sibils.org", Duration.ofSeconds(1));
    m.put("api.springernature.com", Duration.ofSeconds(1));
    m.put("articlemeta.scielo.org", Duration.ofSeconds(1));
    m.put("cir.nii.ac.jp", Duration.ofSeconds(1));
    m.put("api.elsevier.com", Duration.ofSeconds(1)); // institutional TDM (off by default)
    m.put("api.wiley.com", Duration.ofSeconds(10)); // institutional TDM (off by default)
    // three requests an article (listing, XML, metadata) since it is asked before Europe PMC (ADR-0012 amendment)
    m.put("pmc-oa-opendata.s3.amazonaws.com", Duration.ofMillis(25));
    m.put("pmc.ncbi.nlm.nih.gov", Duration.ofMillis(350)); // NCBI: at most 3 requests a second without an API key
    m.put(PENSOFT_KEY, Duration.ofSeconds(1));
    return m;
  }

  /**
   * The channel of the Pensoft content route: Pensoft's article XML API on the journal hosts, called by code, not
   * crawled. Exempt from the crawling policy (a Pensoft feed or page fetched without it is checked like any journal
   * site) and spaced on the host's own limiter ({@code *.pensoft.net}), not on a channel limiter of its own.
   */
  public static final String PENSOFT_CHANNEL = "pensoft";

  /**
   * The channel of the answer to a bot challenge ({@link #challengeStep}): exempt from the crawling policy (the page it
   * answers for passed it) and spaced and limited on the host's own limiter and in-flight slot.
   */
  public static final String ANUBIS_CHANNEL = "anubis";

  /**
   * Channels whose requests are exempt from the crawling policy: OAI-PMH (an invitation to harvest), Pensoft and the
   * answer to a bot challenge.
   */
  static boolean crawlExempt(@Nullable String channel) {
    return OaiPmhClient.CHANNEL.equals(channel) || PENSOFT_CHANNEL.equals(channel) || ANUBIS_CHANNEL.equals(channel);
  }

  /** The channel a request is spaced by: {@link #PENSOFT_CHANNEL} and {@link #ANUBIS_CHANNEL} share the host's own limiter. */
  private static @Nullable String limiterChannel(@Nullable String channel) {
    return PENSOFT_CHANNEL.equals(channel) || ANUBIS_CHANNEL.equals(channel) ? null : channel;
  }

  public static String userAgent() {
    String v = PoliteHttp.class.getPackage().getImplementationVersion();
    return "Garrulus/" + (v == null || v.isBlank() ? "dev" : v) + " (+https://www.catalogueoflife.org)";
  }

  /** The register of the services this instance asks before a request ({@link ServiceRegister#NONE} without one). */
  public ServiceRegister services() {
    return services;
  }

  /** What this instance counted since the last summary (requests, waits, answers per limiter key). */
  public HttpStats stats() {
    return stats;
  }

  HostLimiter limiterFor(String host) {
    String key = keyFor(null, host);
    return limiters.computeIfAbsent(key,
        k -> new HostLimiter(intervals.getOrDefault(k, loopback(k) ? Duration.ZERO : DEFAULT_INTERVAL), clock,
            sleeper, maxInFlight.getOrDefault(k, 0), SLOWEST.get(k)));
  }

  /**
   * The key of a host's limiter: the host, {@code *.pensoft.net} for every Pensoft host, {@code zobodat.at} for that
   * site and its subdomains in every channel, {@code channel|host}.
   */
  public static String keyFor(@Nullable String channel, String host) {
    String h = host.toLowerCase(Locale.ROOT);
    if (h.equals(ZOBODAT_KEY) || h.endsWith("." + ZOBODAT_KEY)) return ZOBODAT_KEY;
    channel = limiterChannel(channel);
    if (channel != null) return channel + "|" + h;
    return h.equals("pensoft.net") || h.endsWith(".pensoft.net") ? PENSOFT_KEY : h;
  }

  /**
   * The limiter of a channel on a host: requests of one kind (OAI-PMH) spaced on their own, apart from the host's
   * other traffic (Pensoft's content fetches share {@code *.pensoft.net}). It starts with the host's configured
   * interval (the exact host name), else the default; a null channel is the host's own limiter.
   */
  HostLimiter limiterFor(@Nullable String channel, String host) {
    if (keyFor(channel, host).equals(keyFor(null, host))) return limiterFor(host);
    String h = host.toLowerCase(Locale.ROOT);
    return limiters.computeIfAbsent(keyFor(channel, h),
        k -> new HostLimiter(intervals.getOrDefault(h, loopback(h) ? Duration.ZERO : DEFAULT_INTERVAL), clock,
            sleeper));
  }

  /**
   * Overrides the spacing of requests to a host at runtime (a route's own politeness); it applies from the next request
   * on. Thread-safe.
   */
  public void setMinInterval(String host, Duration minInterval) {
    limiterFor(host).setMinInterval(minInterval);
  }

  /** As {@link #setMinInterval(String, Duration)} for the requests of one channel to the host. */
  public void setMinInterval(String channel, String host, Duration minInterval) {
    limiterFor(channel, host).setMinInterval(minInterval);
  }

  /** True when an interval is configured for the host (defaults, {@code garrulus.http.min-interval.<host>}). */
  boolean configured(String host) {
    return intervals.containsKey(keyFor(null, host));
  }

  /**
   * Refuses a URL the crawling policy does not allow ({@link CrawlRefused}), reading the site's robots.txt first when
   * needed: for a request that cannot go through {@link #get} ({@code JournalPage}). Trusted authorities and service
   * hosts pass.
   */
  public void checkCrawl(URI uri) {
    checkCrawl(uri, NONE_REFUSED);
  }

  /**
   * As {@link #checkCrawl(URI)}; a robots.txt redirect into a host {@code refused} names is not followed: a
   * {@link HostRefused}, and the URL is not fetched.
   */
  public void checkCrawl(URI uri, Predicate<URI> refused) {
    if (refusedHosts.test(uri)) throw new HostRefused(redact(uri));
    if (trusted.trusts(uri)) return;
    try {
      crawl.check(uri, r -> fetchRobots(r, refused, null), this, null);
    } catch (UncheckedIOException e) { // robots.txt's host did not resolve
      URI safe = redact(uri);
      throw new HttpProblem(safe, 0, false, "Unknown host: " + safe, e.getCause());
    }
  }

  /** Records a fetched page's TDM reservation meta for its site (the article page reader). */
  public void observeMeta(URI page, String html) {
    crawl.observeMeta(page, html);
  }

  /** True when the URL's site reserved text and data mining (W3C TDMRep header or meta, as recorded). */
  public boolean tdmReserved(URI uri) {
    return crawl.tdmReserved(uri);
  }

  /** As {@link #tdmReserved(URI)} for any origin of the URL's host, whatever the scheme or port. */
  public boolean tdmReservedHost(URI uri) {
    return crawl.tdmReservedHost(uri);
  }

  /** Records a TDM reservation of the URL's origin (a TDMRep file that reserves the whole site). */
  public void markTdmReserved(URI uri) {
    crawl.markTdmReserved(uri);
  }

  /**
   * robots.txt: one GET (spaced, host-checked, redirects followed) without retries and without the crawl check itself;
   * a hop the caller {@code refused} is not sent ({@link HostRefused}, which the request that asked for robots.txt
   * throws); {@code slotWait} (null: as long as it takes) bounds the wait for the host's turn as in {@link #get} ({@link
   * HostBusy}, which the crawl check lets through uncached); a body over {@link CrawlPolicy#MAX_ROBOTS_BYTES} is cut there, not refused. A name that does not resolve is an
   * {@link UncheckedIOException} around the {@link UnknownHostException}, so that the request that asked for it gets
   * {@link #get}'s second lookup; any other I/O failure a retryable {@link HttpProblem}; an interrupt a non-retryable
   * one with the thread's flag set again.
   */
  private HttpResponse<byte[]> fetchRobots(URI robots, Predicate<URI> refused, @Nullable Duration slotWait) {
    URI safe = redact(robots);
    try {
      return follow(robots, Map.of(), null, new AtomicBoolean(), true, refused, maxResponseBytes, null, null, slotWait,
          true);
    } catch (IOException e) {
      if (unknownHost(e)) throw new UncheckedIOException(e);
      throw new HttpProblem(safe, 0, true, "I/O failure: " + safe, e);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new HttpProblem(safe, 0, false, "Interrupted: " + safe, e);
    }
  }

  /** No host refused by the caller. */
  private static final Predicate<URI> NONE_REFUSED = u -> false;

  /**
   * True when the URL's authority is a trusted one (a configured service, a {@code garrulus.http.trusted-hosts} entry):
   * such a request skips the public-host check and the crawling policy.
   */
  public boolean trusts(URI uri) {
    return trusted.trusts(uri);
  }

  /** A local service (a CLB bundle) is not rate limited unless configured. */
  static boolean loopback(String host) {
    return host.equals("localhost") || host.equals("127.0.0.1") || host.equals("::1") || host.equals("[::1]");
  }

  /**
   * Waits for the host's next slot, for a request that cannot go through {@link #get} (a fetch pinned to checked
   * addresses, {@code JournalPage}): it is spaced like every other request to the host.
   */
  public void space(String host) {
    limiterFor(host).acquire();
  }

  /** The register's permit for a request to {@code uri}; a refusal ({@link ServiceDown}) is counted in the stats. */
  private Permit acquire(URI uri, @Nullable String channel) {
    try {
      return services.acquire(uri);
    } catch (ServiceDown e) {
      stats.failedFast(keyFor(channel, String.valueOf(uri.getHost())));
      throw e;
    }
  }

  /**
   * Asks the pause of the hop's site ({@link SitePaused}, counted in the stats); not for a configured service, and not
   * for the answer to a bot challenge, which belongs to a request that was let through.
   */
  private void enterSite(@Nullable Exchange x, @Nullable String channel, URI uri, String key) {
    if (x == null) return; // robots.txt: asked for by a request that was let through
    boolean site = !ANUBIS_CHANNEL.equals(channel) && !trusted.trusts(uri) && !services.covers(uri);
    try {
      x.site.to(site ? key : null, uri);
    } catch (SitePaused e) {
      stats.failedFast(key);
      throw e;
    }
  }

  /** The spacing of requests to a host (after the defaults and configuration). */
  public Duration intervalFor(String host) {
    return limiterFor(host).minInterval();
  }

  /** The spacing of a channel's requests to a host. */
  public Duration intervalFor(@Nullable String channel, String host) {
    return limiterFor(channel, host).minInterval();
  }

  /**
   * The secret query parameters, as a regex alternation: {@link #redact(URI)} and the stored errors of the service
   * register mask their values.
   */
  public static final String SECRET_PARAMETERS = "api_key|apikey|appid|insttoken|mailto|email";

  /** Replaces the values of the secret query parameters {@code api_key}, {@code apikey}, {@code appid}, {@code insttoken}, {@code mailto} and {@code email} (any case) with {@code ***}. */
  public static URI redact(URI uri) {
    String q = uri.getRawQuery();
    if (q == null) return uri;
    String r = q.replaceAll("(?i)(^|&)(" + SECRET_PARAMETERS + ")=[^&]*", "$1$2=***");
    return r.equals(q) ? uri : URI.create(uri.toString().replace("?" + q, "?" + r));
  }

  public HttpResponse<byte[]> get(URI uri, Map<String, String> headers) {
    return get(uri, headers, null);
  }

  /**
   * As {@link #get(URI, Map)} with this response's own size cap in place of {@code garrulus.http.max-response-bytes}
   * (the PDF route's {@code garrulus.content.pdf.max-bytes}): a body above it is read no further and fails as a
   * {@link ResponseTooLarge}. Same host checks, crawling policy and retries.
   */
  public HttpResponse<byte[]> get(URI uri, Map<String, String> headers, long maxBytes) {
    return get(uri, headers, null, NONE_REFUSED, maxBytes, null);
  }

  /**
   * As {@link #get(URI, Map, long)}; a hop (the start or a redirect target) that {@code refused} names is not sent, not
   * even its robots.txt: a {@link HostRefused} whose {@link HostRefused#uri()} is that hop.
   */
  public HttpResponse<byte[]> get(URI uri, Map<String, String> headers, Predicate<URI> refused, long maxBytes) {
    return get(uri, headers, null, refused, maxBytes, null);
  }

  /**
   * As {@link #get(URI, Map, Predicate, long)} within a total deadline: every hop, retry, wait and the whole body must
   * be done within {@code deadline}, in place of {@code garrulus.http.response-timeout} for each exchange. Past it the
   * exchange is cancelled and a retryable {@link HttpProblem} thrown. For the PDF route's downloads.
   */
  public HttpResponse<byte[]> get(URI uri, Map<String, String> headers, Predicate<URI> refused, long maxBytes,
      Duration deadline) {
    return get(uri, headers, null, refused, maxBytes, new Deadline(Math.max(1, deadline.toNanos())), null);
  }

  /**
   * As {@link #get(URI, Map, Predicate, long, Duration)}, but a busy host is not waited for: a limited one ({@code
   * garrulus.http.max-in-flight}) at most {@code slotWait} per request sent, and a turn of its spacing that is further
   * away than {@code slotWait} and than one interval (another request waits already; for a redirect hop or a retry {@link
   * #MAX_SPACING_WAIT}) not at all: a {@link HostBusy}, nothing sent. The waits for the slot and the spacing never count
   * against {@code deadline}.
   */
  public HttpResponse<byte[]> get(URI uri, Map<String, String> headers, Predicate<URI> refused, long maxBytes,
      Duration deadline, Duration slotWait) {
    return get(uri, headers, null, refused, maxBytes, new Deadline(Math.max(1, deadline.toNanos())), slotWait);
  }

  /** As {@link #get(URI, Map)}, spaced by the channel's own limiter on the host ({@link #limiterFor(String, String)}). */
  public HttpResponse<byte[]> get(URI uri, Map<String, String> headers, @Nullable String channel) {
    return get(uri, headers, channel, NONE_REFUSED);
  }

  /**
   * As {@link #get(URI, Map, String)}; a hop (the start or a redirect target) that {@code refused} names is not sent, not
   * even its robots.txt: a {@link HostRefused}, never retried.
   */
  public HttpResponse<byte[]> get(URI uri, Map<String, String> headers, @Nullable String channel,
      Predicate<URI> refused) {
    return get(uri, headers, channel, refused, maxResponseBytes, null);
  }

  /**
   * As {@link #get(URI, Map, String)}, but a busy host is not waited for: one that caps its requests in flight ({@code
   * garrulus.http.max-in-flight}) at most {@code slotWait} per request sent, and a turn of its spacing that is further
   * away than {@code slotWait} and than one interval (another request waits already; for a redirect hop or a retry {@link
   * #MAX_SPACING_WAIT}) not at all: a {@link HostBusy}, nothing sent. The other overloads wait for both as long as it
   * takes.
   */
  public HttpResponse<byte[]> get(URI uri, Map<String, String> headers, @Nullable String channel,
      Duration slotWait) {
    return get(uri, headers, channel, NONE_REFUSED, maxResponseBytes, null, slotWait);
  }

  private HttpResponse<byte[]> get(URI uri, Map<String, String> headers, @Nullable String channel,
      Predicate<URI> refused, long maxBytes, @Nullable Deadline deadline) {
    return get(uri, headers, channel, refused, maxBytes, deadline, null);
  }

  /**
   * {@code deadline}: by when the answer must be complete (the time spent waiting for the host's slot and spacing is
   * not counted), null for {@code garrulus.http.response-timeout} per exchange. A service of the
   * register is asked first (before any wait) and told the outcome, see the class comment. {@code slotWait}: how long
   * to wait for an in-flight slot of a limited host, and then for the spacing of any host (or one interval; for a redirect
   * hop or a retry {@link #MAX_SPACING_WAIT}), null for as long as it takes.
   */
  private HttpResponse<byte[]> get(URI uri, Map<String, String> headers, @Nullable String channel,
      Predicate<URI> refused, long maxBytes, @Nullable Deadline deadline, @Nullable Duration slotWait) {
    URI safe = redact(uri);
    try (Permit permit = acquire(uri, channel); SitePauses.Call site = sites.call()) {
      Exchange x = new Exchange(uri, permit, site);
      // set by the body subscriber: cancelling the stream can surface as a plain "Stream cancelled" I/O error first
      AtomicBoolean tooLarge = new AtomicBoolean();
      int throttled = 0;
      int failed = 0;
      boolean dnsRetried = false;
      boolean answered = false; // a bot challenge was answered for this call: asked again once
      long solvedGen = 0; // the answer count of the host after that answer
      boolean reasked = false; // an Anubis page without a challenge (it denies 1 in 64 at random): asked again once
      String lastHost = String.valueOf(uri.getHost()); // the host whose limiter a pause is pushed onto
      while (true) {
        Duration wait;
        try {
          HttpResponse<byte[]> resp = follow(uri, headers, channel, tooLarge, false, refused, maxBytes, deadline, x,
              slotWait, true);
          int s = resp.statusCode();
          boolean last = site.testing() && Permit.failureStatus(s); // the one try after a pause failed: that is enough
          if (!last && (s == 429 || s >= 500)) countRetry(uri, channel, s, throttled, failed);
          // the problem names the host that answered (the last hop of a redirect), the message the URL asked for
          URI at = resp.uri() == null ? safe : redact(resp.uri());
          if (resp.uri() != null && resp.uri().getHost() != null) lastHost = resp.uri().getHost();
          if (s == 429 || s == 503) {
            if (last || throttled >= THROTTLE_RETRIES) {
              limiterFor(channel, lastHost).delayNextStart(retryAfter(resp, clock)); // this call gives up, others go on
              throw x.serverError(new HttpProblem(at, s, true, "HTTP " + s + " after " + throttled + " retries: " + safe,
                  null));
            }
            wait = pause(resp, keyFor(channel, lastHost), throttled++, clock);
          } else if (s >= 500) {
            if (last || failed >= ERROR_BACKOFF.length) {
              throw x.serverError(new HttpProblem(at, s, true, "HTTP " + s + " after " + failed + " retries: " + safe,
                  null));
            }
            wait = ERROR_BACKOFF[failed++];
          } else {
            permit.ok();
            String page = anubisPage(resp);
            if (page == null) return resp;
            site.none(); // its proxy answers, also while the site behind it is down
            // an Anubis page (its challenge, or its deny or error page) is never content: a host that is not
            // consented, or whose solving is paused, or whose challenge is not answered, refuses the request
            URI pageUri = resp.uri();
            if (!challenges.hosts().consented(pageUri)) {
              throw new ChallengeRefused(at, "the host is not in garrulus.http.challenge-hosts");
            }
            if (answered) {
              stillChallenged(pageUri, solvedGen);
              throw new ChallengeRefused(at, "still challenged after the challenge was answered");
            }
            if (challenges.cookies().solvingBlocked(pageUri)) {
              throw new ChallengeRefused(at, "solving is paused after a challenge that was not answered");
            }
            if (!AnubisSolver.hasChallenge(page) && !reasked) {
              // Anubis refuses a client that sends no Accept-Encoding gzip one time in 64, at random, with an error page
              reasked = true;
              continue;
            }
            // answered once (or by another request meanwhile), then the request is repeated once
            long gen = answerChallenge(pageUri, page, slotWait, x.challengeGen);
            if (gen < 0) throw new ChallengeRefused(at, "the challenge was not answered");
            answered = true;
            solvedGen = gen;
            continue;
          }
        } catch (IOException e) {
          if (tooLarge.get()) throw new ResponseTooLarge(safe, maxBytes, e);
          if (unknownHost(e)) {
            // one more lookup after a short pause (a resolver hiccup); a name that still does not resolve is an unknown
            // host, and a route that names it is BROKEN
            if (dnsRetried) throw x.connectionFailed(new HttpProblem(safe, 0, false, "Unknown host: " + safe, e), e);
            dnsRetried = true;
            stats.retried(keyFor(channel, String.valueOf(uri.getHost())));
            wait = ERROR_BACKOFF[0];
          } else {
            if (site.testing() || failed >= ERROR_BACKOFF.length) {
              throw x.connectionFailed(
                  new HttpProblem(safe, 0, true, "I/O failure after " + failed + " retries: " + safe, e), e);
            }
            stats.retried(keyFor(channel, String.valueOf(uri.getHost())));
            wait = ERROR_BACKOFF[failed++];
          }
        } catch (InterruptedException e) {
          Thread.currentThread().interrupt();
          throw new HttpProblem(safe, 0, false, "Interrupted: " + safe, e);
        }
        // the host asked for (or earns) a pause: no other request to that key starts before it is over either
        limiterFor(channel, lastHost).delayNextStart(wait);
        if (deadline != null && System.nanoTime() + wait.toNanos() - deadline.at() >= 0) throw pastDeadline(safe, null);
        sleep(safe, wait);
      }
    }
  }

  /**
   * One request as the service register and the site pauses see it: its start URL and permit, the hop last sent and the
   * status of that hop's head (0 until it arrived; set by the body handler, so also when the body then fails).
   */
  private static final class Exchange {
    final URI start;
    final Permit permit;
    final SitePauses.Call site;
    volatile @Nullable URI hop;
    final AtomicInteger head = new AtomicInteger();
    /** A request was sent, at any hop or try. */
    boolean begun;
    /** The {@link ChallengeCookies#generation} of the last hop's consented host when it was sent. */
    volatile long challengeGen;

    Exchange(URI start, Permit permit, SitePauses.Call site) {
      this.start = start;
      this.permit = permit;
      this.site = site;
    }

    /** A hop is about to be checked and sent. */
    void sending(URI uri) {
      hop = uri;
      head.set(0);
      site.none();
    }

    /** The hop's status line arrived. */
    void head(int status) {
      head.set(status);
      site.head(status);
    }

    /** The hop's head arrived, or its exchange ended: an answer of the start authority but 502/503/504 is a success. */
    void headed(URI uri, int status) {
      if (status > 0 && !Permit.failureStatus(status) && sameAuthority(start, uri)) permit.ok();
    }

    private boolean onStart() {
      URI h = hop;
      return h != null && sameAuthority(start, h);
    }

    /**
     * A 5xx after the retries: a failure when the start authority gave a 502, 503 or 504, not a redirect target
     * elsewhere (any other 5xx was already reported as an answer by {@link #headed}).
     */
    HttpProblem serverError(HttpProblem p) {
      if (Permit.failureStatus(p.status()) && onStart()) permit.failed(p.getMessage());
      return p;
    }

    /**
     * No answer: a failure of the start authority when it came before the status line (an unknown host as the register
     * counts it); a stream broken after the head, or a failure of another host, is no outcome.
     */
    HttpProblem connectionFailed(HttpProblem p, Throwable cause) {
      if (head.get() == 0 && onStart()) {
        if (unknownHost(cause)) {
          permit.unknownHost(p.getMessage());
        } else {
          permit.failed(p.getMessage());
        }
      }
      return p;
    }
  }

  /** A total deadline ({@link System#nanoTime()}) that moves out by the time spent waiting for the host's turn. */
  private static final class Deadline {
    private volatile long at;

    Deadline(long nanosFromNow) {
      this.at = System.nanoTime() + nanosFromNow;
    }

    long at() {
      return at;
    }

    void extend(Duration d) {
      at += d.toNanos(); // one request thread only
    }
  }

  private static HttpProblem pastDeadline(URI safe, @Nullable Throwable cause) {
    return new HttpProblem(safe, 0, true, "No complete answer within the deadline: " + safe, cause);
  }

  /** Counts a retry of {@link #get} when the answer will be asked again (not on the last try, which throws). */
  private void countRetry(URI uri, @Nullable String channel, int status, int throttled, int failed) {
    boolean again = status == 429 || status == 503 ? throttled < THROTTLE_RETRIES : failed < ERROR_BACKOFF.length;
    if (again) stats.retried(keyFor(channel, String.valueOf(uri.getHost())));
  }

  /**
   * The answer's page as text when it is an Anubis page (its challenge, or its deny or error page, of any host), else
   * null: an HTML (or untyped) body of at most {@value #MAX_CHALLENGE_PAGE} bytes that carries Anubis's page template.
   */
  private static @Nullable String anubisPage(HttpResponse<byte[]> resp) {
    byte[] body = resp.body();
    String type = resp.headers().firstValue("Content-Type").orElse("").toLowerCase(Locale.ROOT);
    if (body == null || body.length == 0 || body.length > MAX_CHALLENGE_PAGE || !(type.isEmpty() || type.contains("html"))) {
      return null;
    }
    if (!contains(body, ANUBIS_MARK)) return null;
    String html = new String(body, java.nio.charset.StandardCharsets.UTF_8);
    return AnubisSolver.isChallengePage(html) ? html : null;
  }

  private static boolean contains(byte[] body, byte[] mark) {
    outer:
    for (int i = 0; i <= body.length - mark.length; i++) {
      for (int j = 0; j < mark.length; j++) {
        if (body[i + j] != mark[j]) continue outer;
      }
      return true;
    }
    return false;
  }

  /** The lock of one solve at a time for the page's consented host. */
  private ReentrantLock solveLock(URI page) {
    return solving.computeIfAbsent(String.valueOf(challenges.hosts().entryFor(page)), k -> new ReentrantLock());
  }

  /**
   * Answers the challenge on {@code html} (the cookies are kept by the exchange), one solve at a time per host. Returns
   * the host's answer count after the answer, or -1 when it is not answered: then (after an admin notice) the host is not
   * solved again for {@value #SOLVE_PAUSE_MINUTES} minutes. {@code sentGen}: the answer count when the challenged request
   * was sent; when another request answered the challenge since, nothing is solved and its count is returned (the
   * request is asked again with its cookies), and when another request failed to answer it since, -1 without a notice.
   */
  private long answerChallenge(URI page, String html, @Nullable Duration slotWait, long sentGen)
      throws InterruptedException {
    ReentrantLock lock = solveLock(page);
    lock.lockInterruptibly();
    try {
      long now = challenges.cookies().generation(page);
      if (now != sentGen) return now;
      if (challenges.cookies().solvingBlocked(page)) return -1;
      AnubisSolver.Result r = challenges.solver().attempt(page, html, this, slotWait);
      if (r.outcome() == AnubisSolver.Outcome.SOLVED) return challenges.cookies().solved(page);
      unsolved(page, r.outcome(), r.detail());
      return -1;
    } finally {
      lock.unlock();
    }
  }

  /**
   * The request is still challenged after its challenge was answered (count {@code solvedGen}): a refusal of the host,
   * unless another request answered the challenge again since, whose fresh cookies stay.
   */
  private void stillChallenged(URI page, long solvedGen) throws InterruptedException {
    ReentrantLock lock = solveLock(page);
    lock.lockInterruptibly();
    try {
      if (challenges.cookies().generation(page) != solvedGen) return;
      unsolved(page, AnubisSolver.Outcome.FAILED, "still challenged after the challenge was answered");
    } finally {
      lock.unlock();
    }
  }

  /**
   * A challenge that stays a refusal: the host is not solved again for a while, and the admins are told. The detail
   * comes from the page: cut to {@value #MAX_NOTICE_DETAIL} characters without control characters; a notice that cannot
   * be written (a database error) is logged and never fails the request.
   */
  private void unsolved(URI page, AnubisSolver.Outcome outcome, String detail) {
    challenges.cookies().forget(page);
    challenges.cookies().blockSolving(page, Duration.ofMinutes(SOLVE_PAUSE_MINUTES));
    String host = challenges.hosts().entryFor(page);
    try {
      challenges.notices().unsolved(host == null ? String.valueOf(page.getHost()) : host, outcome, clip(detail));
    } catch (RuntimeException e) {
      LOG.warn("The notice of the unanswered bot challenge of {} could not be written: {}", host, e.toString());
    }
  }

  /** A page-derived text for a notice or a log line: control characters as spaces, at most {@value #MAX_NOTICE_DETAIL} characters. */
  static String clip(@Nullable String detail) {
    if (detail == null) return "";
    String d = detail.replaceAll("\\p{Cntrl}", " ");
    return d.length() <= MAX_NOTICE_DETAIL ? d : d.substring(0, MAX_NOTICE_DETAIL - 1) + "…";
  }

  /**
   * The answer to a bot challenge ({@link AnubisSolver}): one exchange as {@link #getOnce}, but a redirect is returned
   * as it is, spaced and limited on the host's limiter and in-flight slot ({@code slotWait} as in {@code get}, null:
   * as long as it takes) and exempt from the crawling policy ({@link #ANUBIS_CHANNEL}). Refused with an {@link
   * IllegalArgumentException}, nothing sent, for any URL but the pass-challenge path of a host in {@code
   * garrulus.http.challenge-hosts}.
   */
  public HttpResponse<byte[]> challengeStep(URI uri, Map<String, String> headers, @Nullable Duration slotWait) {
    // not a way around robots.txt: only the pass-challenge request of a consented host, nothing else
    String path = uri.getPath() == null ? "" : uri.getPath();
    if (!challenges.hosts().consented(uri) || !path.endsWith(AnubisSolver.PASS_PATH)) {
      throw new IllegalArgumentException("not the pass-challenge request of a consented host: " + redact(uri));
    }
    return once(uri, headers, NONE_REFUSED, ANUBIS_CHANNEL, false, slotWait);
  }

  /**
   * One exchange without retries, for a caller that must count every request (the institutional route): spaced,
   * checked and redirected like {@link #get}, but a 429 or 5xx is returned as it is (after a 429 or 503 the host's
   * limiter pauses for its Retry-After, as in {@code get}) and an I/O failure (an unknown host included: no second
   * lookup) is a retryable {@link HttpProblem} at once. Only a body over the size cap or a
   * refused host is a non-retryable one.
   */
  public HttpResponse<byte[]> getOnce(URI uri, Map<String, String> headers) {
    return getOnce(uri, headers, NONE_REFUSED);
  }

  /** As {@link #getOnce(URI, Map)}, with the hops {@code refused} names not sent ({@link HostRefused}). */
  public HttpResponse<byte[]> getOnce(URI uri, Map<String, String> headers, Predicate<URI> refused) {
    return once(uri, headers, refused, null, true, null);
  }

  private HttpResponse<byte[]> once(URI uri, Map<String, String> headers, Predicate<URI> refused,
      @Nullable String channel, boolean followRedirects, @Nullable Duration slotWait) {
    URI safe = redact(uri);
    AtomicBoolean tooLarge = new AtomicBoolean();
    try (Permit permit = acquire(uri, channel); SitePauses.Call site = sites.call()) {
      Exchange x = new Exchange(uri, permit, site);
      try {
        HttpResponse<byte[]> resp = follow(uri, headers, channel, tooLarge, false, refused, maxResponseBytes, null, x,
            slotWait, followRedirects);
        int s = resp.statusCode();
        if (s == 429 || s == 503) {
          URI at = resp.uri() == null || resp.uri().getHost() == null ? uri : resp.uri();
          limiterFor(channel, at.getHost()).delayNextStart(retryAfter(resp, clock));
        }
        if (Permit.failureStatus(s)) {
          x.serverError(new HttpProblem(resp.uri() == null ? safe : redact(resp.uri()), s, true,
              "HTTP " + s + ": " + safe, null));
        } else {
          permit.ok();
        }
        return resp;
      } catch (IOException e) {
        if (tooLarge.get()) throw new ResponseTooLarge(safe, maxResponseBytes, e);
        throw x.connectionFailed(
            new HttpProblem(safe, 0, true, (unknownHost(e) ? "Unknown host: " : "I/O failure: ") + safe, e), e);
      } catch (InterruptedException e) {
        Thread.currentThread().interrupt();
        throw new HttpProblem(safe, 0, false, "Interrupted: " + safe, e);
      }
    }
  }

  /**
   * One exchange: the start URL and each redirect hop checked, spaced and sent; the last answer is returned. A journal
   * site's hop passes the crawling policy before it is sent and its answer's opt-out headers are read; not for
   * {@code robots} (the robots.txt fetch itself, whose body is cut at {@link CrawlPolicy#MAX_ROBOTS_BYTES}). {@code x}
   * (null for robots.txt) learns each hop and its head for the service register and the site pauses; an answer of the
   * start authority below 500 is reported at once, so a body that then fails still counts as an answer. A host that caps its requests in
   * flight is entered before the spacing wait and left when the hop's body is read or its exchange ended (every hop of
   * a redirect chain on its own); {@code slotWait} (null: as long as it takes) limits the wait for it and then the one
   * for the spacing, once the call has sent a request {@link #MAX_SPACING_WAIT} ({@link HostBusy}).
   * A consented host's request carries its challenge cookies and its answer's are kept ({@link Challenges});
   * {@code followRedirects} false returns a redirect answer as it is (the answer to a bot challenge).
   */
  private HttpResponse<byte[]> follow(URI start, Map<String, String> headers, @Nullable String channel,
      AtomicBoolean tooLarge, boolean robots, Predicate<URI> refused, long maxBytes, @Nullable Deadline deadline,
      @Nullable Exchange x, @Nullable Duration slotWait, boolean followRedirects)
      throws IOException, InterruptedException {
    URI uri = start;
    boolean trustedChain = true;
    for (int hop = 0; ; hop++) {
      if (x != null) x.sending(uri);
      // the caller's excluded hosts and those this instance refuses: before anything else, so not even their robots.txt
      // is asked
      if (refused.test(uri) || refusedHosts.test(uri)) throw new HostRefused(redact(uri));
      // a trusted service is exempt only while the chain never left the trusted services
      trustedChain &= trusted.trusts(uri);
      if (!trustedChain) refuseUnlessPublic(uri);
      String key = keyFor(channel, uri.getHost());
      enterSite(x, channel, uri, key); // before its robots.txt is asked for
      // journal sites obey robots.txt; an OAI-PMH endpoint is an invitation to harvest
      boolean crawled = !robots && !trustedChain && !crawlExempt(channel);
      if (crawled) {
        try {
          // robots.txt is read under the caller's refusals too: its redirect never reaches an excluded host
          crawl.check(uri, r -> fetchRobots(r, refused, slotWait), this, slotWait);
        } catch (UncheckedIOException e) { // robots.txt's host did not resolve: get() asks once more
          throw e.getCause();
        }
      }
      HostLimiter limiter = limiterFor(channel, uri.getHost());
      long sent;
      Instant sentAt;
      HttpResponse<byte[]> resp;
      long entering = System.nanoTime();
      HostLimiter.Slot slot = enter(limiter, slotWait, uri);
      Duration waited = limiter.limited() ? Duration.ofNanos(System.nanoTime() - entering) : Duration.ZERO;
      try {
        boolean begun = hop > 0 || x != null && x.begun || ANUBIS_CHANNEL.equals(channel);
        Duration spaced = slotWait == null ? limiter.acquire()
            : limiter.tryAcquire(begun ? MAX_SPACING_WAIT : slotWait);
        if (spaced == null) throw new HostBusy(redact(uri), limiter.comeBack());
        enterSite(x, channel, uri, key); // a pause may have begun while this request waited for its turn
        // waiting for the host's turn is no timeout
        if (deadline != null) deadline.extend(Duration.ofNanos(System.nanoTime() - entering));
        stats.waited(key, waited.plus(spaced));
        HttpRequest.Builder b = HttpRequest.newBuilder(uri).GET().timeout(REQUEST_TIMEOUT)
            .header("User-Agent", userAgent);
        // the challenge cookies of a consented host, and of no other; the answer count first, so that a challenge
        // answered by another request after this point is seen as such (the request then asks again, not solves)
        if (x != null && challenges.hosts().consented(uri)) x.challengeGen = challenges.cookies().generation(uri);
        challenges.cookies().cookieFor(uri).ifPresent(c -> b.header("Cookie", c));
        // the caller's headers may carry a token: they stay on the start authority, only Accept follows a redirect
        boolean sameAuthority = sameAuthority(start, uri);
        headers.forEach((k, v) -> {
          if (sameAuthority || "accept".equalsIgnoreCase(k)) b.header(k, v);
        });
        sent = System.nanoTime();
        sentAt = clock.instant();
        HttpResponse.BodyHandler<byte[]> handler = info -> {
          if (x != null) x.head(info.statusCode());
          return REDIRECTS.contains(info.statusCode()) && info.headers().firstValue("Location").isPresent()
              ? HttpResponse.BodySubscribers.replacing(new byte[0])
              : robots ? new TruncatingSubscriber(CrawlPolicy.MAX_ROBOTS_BYTES)
              : new LimitedSubscriber(maxBytes, tooLarge);
        };
        // the client's own timeout ends when the headers arrive: without a limit a body that stalls holds the worker,
        // and the host's slot, for good
        Deadline by = deadline != null ? deadline : new Deadline(
            (robots && responseTimeout.compareTo(REQUEST_TIMEOUT) > 0 ? REQUEST_TIMEOUT : responseTimeout).toNanos());
        if (x != null) {
          x.begun = true;
          x.site.sent();
        }
        try {
          resp = sendBefore(b.build(), handler, by, uri);
        } catch (IOException | HttpProblem | InterruptedException e) {
          if (!(e instanceof InterruptedException)) stats.answered(key, 0, System.nanoTime() - sent);
          if (x != null) x.headed(uri, x.head.get()); // the head came, the body did not (deadline, cap, broken stream)
          if (x != null && (e instanceof InterruptedException || unknownHost(e))) x.site.none();
          throw e;
        }
      } finally {
        slot.close(); // the body is read (or the exchange ended): the next request to the host may go
      }
      // the answer time first: reporting to the register may write to the database
      stats.answered(key, resp.statusCode(), System.nanoTime() - sent);
      pace(key, limiter, resp.statusCode(), sentAt);
      if (x != null) x.headed(uri, resp.statusCode());
      if (crawled) crawl.observe(uri, resp.headers());
      if (challenges.hosts().consented(uri)) challenges.cookies().store(uri, resp.headers().allValues("Set-Cookie"));
      URI next = followRedirects ? next(uri, resp) : null;
      if (next == null) return resp;
      if (x != null) x.site.redirected();
      if (hop >= MAX_REDIRECTS) {
        URI safe = redact(start);
        throw new HttpProblem(safe, resp.statusCode(), false, "more than " + MAX_REDIRECTS + " redirects: " + safe,
            null);
      }
      uri = next;
    }
  }

  /** Tells the limiter of a host in {@link #SLOWEST} how the request went; a 5xx says nothing about our pace. */
  private static void pace(String key, HostLimiter limiter, int status, Instant sentAt) {
    if (status == 429) {
      Duration slower = limiter.refused(sentAt);
      if (slower != null) LOG.info("{} refused a request (429): one every {} ms from now on", key, slower.toMillis());
    } else if (status < 500) {
      limiter.answered();
    }
  }

  /** The in-flight slot of a limited host (a no-op one for any other); a {@link HostBusy} past {@code slotWait}. */
  private HostLimiter.Slot enter(HostLimiter limiter, @Nullable Duration slotWait, URI uri)
      throws InterruptedException {
    HostLimiter.Slot slot = slotWait == null ? limiter.enter() : limiter.tryEnter(slotWait);
    if (slot == null) throw new HostBusy(redact(uri), limiter.comeBack());
    return slot;
  }

  /**
   * One exchange that must be complete, body included, by {@code deadline}: past it the
   * exchange is cancelled (the connection is closed) and a retryable {@link HttpProblem} thrown.
   */
  private HttpResponse<byte[]> sendBefore(HttpRequest req, HttpResponse.BodyHandler<byte[]> handler,
      Deadline deadline, URI uri) throws IOException, InterruptedException {
    URI safe = redact(uri);
    long left = deadline.at() - System.nanoTime();
    if (left <= 0) throw pastDeadline(safe, null);
    CompletableFuture<HttpResponse<byte[]>> f = client.sendAsync(req, handler);
    try {
      return f.get(left, TimeUnit.NANOSECONDS);
    } catch (TimeoutException e) {
      f.cancel(true);
      throw pastDeadline(safe, e);
    } catch (InterruptedException e) {
      f.cancel(true);
      throw e;
    } catch (ExecutionException e) {
      Throwable c = e.getCause();
      if (c instanceof IOException io) throw io;
      if (c instanceof RuntimeException r) throw r;
      throw new IOException(c);
    }
  }

  /** True when both URIs have the same scheme, host and port (default ports resolved; scheme and host case-blind). */
  static boolean sameAuthority(URI a, URI b) {
    return eq(a.getScheme(), b.getScheme()) && eq(a.getHost(), b.getHost()) && port(a) == port(b);
  }

  private static boolean eq(@Nullable String x, @Nullable String y) {
    return x == null ? y == null : x.equalsIgnoreCase(y);
  }

  private static int port(URI u) {
    if (u.getPort() >= 0) return u.getPort();
    return "https".equalsIgnoreCase(u.getScheme()) ? 443 : "http".equalsIgnoreCase(u.getScheme()) ? 80 : -1;
  }

  /**
   * The URL a redirect answer points at, or null to take the answer as it is (no redirect, https to http, junk). A
   * Location with characters a URI may not hold raw (Crossref's redirect of an aliased DOI carries {@code [} and {@code ]},
   * some servers a space) is read with those characters percent-encoded.
   */
  static @Nullable URI next(URI from, HttpResponse<?> resp) {
    if (!REDIRECTS.contains(resp.statusCode())) return null;
    String location = resp.headers().firstValue("Location").orElse(null);
    if (location == null || location.isBlank()) return null;
    URI next;
    try {
      next = from.resolve(new URI(encodeIllegal(location.strip())));
    } catch (URISyntaxException | IllegalArgumentException e) {
      return null;
    }
    if (next.getRawFragment() != null) {
      String t = next.toString();
      next = URI.create(t.substring(0, t.indexOf('#')));
    }
    if ("https".equalsIgnoreCase(from.getScheme()) && "http".equalsIgnoreCase(next.getScheme())) return null;
    return next;
  }

  /** Percent-encodes the characters RFC 3986 never allows raw (space, quotes, brackets, braces, ...) and non-ASCII. */
  static String encodeIllegal(String s) {
    StringBuilder b = null;
    for (int i = 0; i < s.length(); i++) {
      char c = s.charAt(i);
      boolean ok = c > 0x20 && c < 0x7f && "\"<>\\^`{|}[]".indexOf(c) < 0;
      if (ok) {
        if (b != null) b.append(c);
        continue;
      }
      if (b == null) b = new StringBuilder(s.substring(0, i));
      int cp = s.codePointAt(i);
      if (Character.charCount(cp) == 2) i++;
      for (byte x : new String(Character.toChars(cp)).getBytes(java.nio.charset.StandardCharsets.UTF_8)) {
        b.append('%').append(String.format("%02X", x & 0xff));
      }
    }
    return b == null ? s : b.toString();
  }

  /**
   * A non-retryable problem unless the URL may be fetched; a name that does not resolve is an {@link UnknownHostException}
   * (an I/O failure that {@link #get} retries once).
   */
  private void refuseUnlessPublic(URI uri) throws UnknownHostException {
    PublicHost.Checked c = hosts.check(uri);
    if (c.ok()) return;
    URI safe = redact(uri);
    if (c.unresolved()) { // an I/O failure: get() asks once more before it gives up
      throw new UnknownHostException("Unknown host: " + safe);
    }
    throw new HttpProblem(safe, 0, false, "not a public host (" + c.problem() + "): " + safe, null);
  }

  /** The byte array body, cancelled and failed as soon as it exceeds the cap. */
  private static final class LimitedSubscriber implements HttpResponse.BodySubscriber<byte[]> {
    private final HttpResponse.BodySubscriber<byte[]> delegate = HttpResponse.BodySubscribers.ofByteArray();
    private final long max;
    private final AtomicBoolean exceeded;
    private long total;
    private boolean failed;
    private Flow.Subscription subscription;

    LimitedSubscriber(long max, AtomicBoolean exceeded) {
      this.max = max;
      this.exceeded = exceeded;
    }

    @Override
    public CompletionStage<byte[]> getBody() {
      return delegate.getBody();
    }

    @Override
    public void onSubscribe(Flow.Subscription s) {
      subscription = s;
      delegate.onSubscribe(s);
    }

    @Override
    public void onNext(List<ByteBuffer> item) {
      if (failed) return;
      for (ByteBuffer b : item) total += b.remaining();
      if (total > max) {
        failed = true;
        exceeded.set(true);
        subscription.cancel();
        delegate.onError(new IOException("response too large"));
      } else {
        delegate.onNext(item);
      }
    }

    @Override
    public void onError(Throwable t) {
      if (!failed) delegate.onError(t);
    }

    @Override
    public void onComplete() {
      if (!failed) delegate.onComplete();
    }
  }

  /** The byte array body, cut at the cap: the rest is not read (the stream is cancelled). */
  private static final class TruncatingSubscriber implements HttpResponse.BodySubscriber<byte[]> {
    private final HttpResponse.BodySubscriber<byte[]> delegate = HttpResponse.BodySubscribers.ofByteArray();
    private final long max;
    private long total;
    private boolean done;
    private Flow.Subscription subscription;

    TruncatingSubscriber(long max) {
      this.max = max;
    }

    @Override
    public CompletionStage<byte[]> getBody() {
      return delegate.getBody();
    }

    @Override
    public void onSubscribe(Flow.Subscription s) {
      subscription = s;
      delegate.onSubscribe(s);
    }

    @Override
    public void onNext(List<ByteBuffer> item) {
      if (done) return;
      List<ByteBuffer> kept = new java.util.ArrayList<>(item.size());
      for (ByteBuffer b : item) {
        long room = max - total;
        if (room <= 0) break;
        if (b.remaining() > room) b = b.slice(b.position(), (int) room);
        total += b.remaining();
        kept.add(b);
      }
      delegate.onNext(kept);
      if (total >= max) {
        done = true;
        subscription.cancel();
        delegate.onComplete();
      }
    }

    @Override
    public void onError(Throwable t) {
      if (!done) delegate.onError(t);
    }

    @Override
    public void onComplete() {
      if (!done) delegate.onComplete();
    }
  }

  /**
   * True when the host name did not resolve. The JDK client reports that as an UnknownHostException or as a
   * ConnectException caused by an UnresolvedAddressException.
   */
  public static boolean unknownHost(Throwable e) {
    for (Throwable t = e; t != null; t = t.getCause()) {
      if (t instanceof UnknownHostException || t instanceof UnresolvedAddressException) return true;
      if (t.getCause() == t) break;
    }
    return false;
  }

  private void sleep(URI uri, Duration d) {
    try {
      sleeper.sleep(d);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new HttpProblem(uri, 0, false, "Interrupted: " + uri, e);
    }
  }

  /** The pause before a refused call is asked again: its Retry-After, else {@link #SHORT_PAUSE} or the default. */
  static Duration pause(HttpResponse<?> resp, String key, int throttled, Clock clock) {
    Duration first = SHORT_PAUSE.get(key);
    if (resp.statusCode() != 429 || first == null || resp.headers().firstValue("Retry-After").isPresent()) {
      return retryAfter(resp, clock);
    }
    Duration d = first.multipliedBy(1L << throttled);
    return d.compareTo(DEFAULT_RETRY_AFTER) > 0 ? DEFAULT_RETRY_AFTER : d;
  }

  /** Seconds or an HTTP-date, capped; no header, a date that has passed or garbage means the default. */
  static Duration retryAfter(HttpResponse<?> resp, Clock clock) {
    String v = resp.headers().firstValue("Retry-After").map(String::strip).orElse("");
    Duration d;
    try {
      d = !v.isEmpty() && v.chars().allMatch(c -> c >= '0' && c <= '9') ? Duration.ofSeconds(Long.parseLong(v))
          : Duration.between(clock.instant(), ZonedDateTime.parse(v, DateTimeFormatter.RFC_1123_DATE_TIME));
    } catch (NumberFormatException | DateTimeException e) {
      return DEFAULT_RETRY_AFTER;
    }
    if (d.isNegative()) return DEFAULT_RETRY_AFTER;
    return d.compareTo(MAX_RETRY_AFTER) > 0 ? MAX_RETRY_AFTER : d;
  }
}

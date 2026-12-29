package org.catalogueoflife.garrulus.indexer.http;

import static com.github.tomakehurst.wiremock.client.WireMock.*;
import static org.junit.jupiter.api.Assertions.*;

import com.github.tomakehurst.wiremock.junit5.WireMockRuntimeInfo;
import com.github.tomakehurst.wiremock.junit5.WireMockTest;
import java.net.URI;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.catalogueoflife.garrulus.indexer.TestHttpClients;
import org.catalogueoflife.garrulus.indexer.http.PoliteHttpTest.FakeTime;
import org.catalogueoflife.garrulus.indexer.layer.oai.OaiPmhClient;
import org.catalogueoflife.garrulus.indexer.registry.JournalPage;
import org.catalogueoflife.garrulus.store.crawl.CrawlHost;
import org.catalogueoflife.garrulus.store.crawl.CrawlHostMapper;
import org.catalogueoflife.garrulus.store.net.PublicHost;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;

/**
 * The crawling policy inside PoliteHttp. 127.0.0.1 (and localhost, for a second host) play public journal sites: they
 * pass the host check and nothing is trusted, as for a site named in a route config.
 */
@WireMockTest
class CrawlPolicyTest {

  /** crawl_host in memory. */
  static class MemoryHosts implements CrawlHostMapper {
    final Map<String, CrawlHost> rows = new ConcurrentHashMap<>();

    @Override
    public @Nullable CrawlHost get(String hostKey) {
      return rows.get(hostKey);
    }

    @Override
    public int upsertRobots(String hostKey, int status, @Nullable String body, Instant fetched,
        @Nullable String contentSignal, boolean searchRefused) {
      CrawlHost old = rows.get(hostKey);
      rows.put(hostKey, new CrawlHost(hostKey, status, body, fetched, contentSignal,
          old == null ? null : old.tdmReservedAt(), searchRefused, fetched));
      return 1;
    }

    @Override
    public int markTdmReserved(String hostKey, Instant at) {
      CrawlHost old = rows.get(hostKey);
      rows.put(hostKey, old == null
          ? new CrawlHost(hostKey, null, null, null, null, at, false, at)
          : new CrawlHost(hostKey, old.robotsStatus(), old.robotsBody(), old.robotsFetchedAt(), old.contentSignal(), at,
              old.searchRefused(), at));
      return 1;
    }

    @Override
    public int pdfRefused(String hostKey, int max, Instant skipUntil) {
      CrawlHost old = rows.get(hostKey);
      int n = old == null ? 1 : old.pdfRefusals() + 1;
      Instant skip = old == null ? null : old.pdfSkipUntil();
      if (n >= max) {
        n = 0;
        skip = skipUntil;
      }
      Instant now = Instant.now();
      rows.put(hostKey, old == null
          ? new CrawlHost(hostKey, null, null, null, null, null, false, now, n, skip)
          : new CrawlHost(hostKey, old.robotsStatus(), old.robotsBody(), old.robotsFetchedAt(), old.contentSignal(),
              old.tdmReservedAt(), old.searchRefused(), now, n, skip));
      return 1;
    }

    @Override
    public int pdfAccepted(String hostKey) {
      CrawlHost old = rows.get(hostKey);
      if (old == null || old.pdfRefusals() == 0) return 0;
      rows.put(hostKey, new CrawlHost(hostKey, old.robotsStatus(), old.robotsBody(), old.robotsFetchedAt(),
          old.contentSignal(), old.tdmReservedAt(), old.searchRefused(), Instant.now(), 0, old.pdfSkipUntil()));
      return 1;
    }

    @Override
    public @Nullable Instant pdfSkipUntil(String hostKey) {
      CrawlHost old = rows.get(hostKey);
      return old == null ? null : old.pdfSkipUntil();
    }

    @Override
    public java.util.List<String> tdmReservedHosts() {
      return rows.values().stream().filter(h -> h.tdmReservedAt() != null).map(CrawlHost::hostKey).sorted().toList();
    }
  }

  private static final PublicHost SITES = new PublicHost(PublicHost.DNS, Set.of("127.0.0.1", "localhost"));

  private static CrawlPolicy policy(FakeTime t, MemoryHosts hosts) {
    return new CrawlPolicy(hosts, t, Duration.ofSeconds(5), Map.of());
  }

  private static PoliteHttp http(FakeTime t, CrawlPolicy policy) {
    return http(t, policy, Map.of(), TrustedAuthorities.NONE);
  }

  private static PoliteHttp http(FakeTime t, CrawlPolicy policy, Map<String, Duration> intervals,
      TrustedAuthorities trusted) {
    return new PoliteHttp(TestHttpClients.production(), intervals, PoliteHttp.userAgent(), t, t::sleep,
        PoliteHttp.DEFAULT_MAX_RESPONSE_BYTES, SITES, trusted, policy);
  }

  private static String site(WireMockRuntimeInfo w) {
    return "http://127.0.0.1:" + w.getHttpPort();
  }

  private static URI uri(WireMockRuntimeInfo w, String path) {
    return URI.create(site(w) + path);
  }

  private static void robots(String body) {
    stubFor(get("/robots.txt").willReturn(ok(body).withHeader("Content-Type", "text/plain")));
  }

  @Test
  void disallowedPathRefusedWithoutRequestingIt(WireMockRuntimeInfo w) {
    robots("User-agent: *\nDisallow: /private\n");
    stubFor(get(urlPathMatching("/private.*")).willReturn(ok("secret")));
    CrawlRefused r = assertThrows(CrawlRefused.class,
        () -> http(new FakeTime(), policy(new FakeTime(), new MemoryHosts())).get(uri(w, "/private/feed"), Map.of()));
    assertEquals(CrawlRefused.Reason.ROBOTS, r.reason());
    assertFalse(r.retryable());
    assertEquals(0, r.status());
    assertEquals("robots.txt of " + site(w) + " disallows /private/feed", r.getMessage());
    verify(0, getRequestedFor(urlPathMatching("/private.*")));
    verify(1, getRequestedFor(urlEqualTo("/robots.txt")));
  }

  @Test
  void disallowForOurAgentAppliesToUs(WireMockRuntimeInfo w) {
    robots("User-agent: Googlebot\nDisallow:\n\nUser-agent: Garrulus\nDisallow: /\n");
    FakeTime t = new FakeTime();
    CrawlRefused r = assertThrows(CrawlRefused.class,
        () -> http(t, policy(t, new MemoryHosts())).get(uri(w, "/feed"), Map.of()));
    assertEquals(CrawlRefused.Reason.ROBOTS, r.reason());
  }

  @Test
  void allowedPathFetched(WireMockRuntimeInfo w) {
    robots("User-agent: *\nDisallow: /private\n");
    stubFor(get("/feed").willReturn(ok("items")));
    FakeTime t = new FakeTime();
    assertEquals("items", new String(http(t, policy(t, new MemoryHosts())).get(uri(w, "/feed"), Map.of()).body()));
    verify(1, getRequestedFor(urlEqualTo("/robots.txt"))
        .withHeader("User-Agent", matching("Garrulus/.*")));
  }

  @Test
  void robots404AllowsAll(WireMockRuntimeInfo w) {
    stubFor(get("/robots.txt").willReturn(notFound()));
    stubFor(get("/anything").willReturn(ok("x")));
    FakeTime t = new FakeTime();
    MemoryHosts hosts = new MemoryHosts();
    assertEquals(200, http(t, policy(t, hosts)).get(uri(w, "/anything"), Map.of()).statusCode());
    assertEquals(404, hosts.rows.get(site(w)).robotsStatus());
  }

  @Test
  void robots500RefusesThenAsksAgainAfterAnHour(WireMockRuntimeInfo w) {
    stubFor(get("/robots.txt").willReturn(serverError()));
    stubFor(get("/feed").willReturn(ok("items")));
    FakeTime t = new FakeTime();
    PoliteHttp http = http(t, policy(t, new MemoryHosts()));
    CrawlRefused r = assertThrows(CrawlRefused.class, () -> http.get(uri(w, "/feed"), Map.of()));
    assertEquals(CrawlRefused.Reason.ROBOTS_UNAVAILABLE, r.reason());
    assertEquals("robots.txt of " + site(w) + " unavailable (HTTP 500)", r.getMessage());
    int asked = robotsRequests();
    // within the hour: refused again without asking
    t.sleep(Duration.ofMinutes(59));
    assertThrows(CrawlRefused.class, () -> http.get(uri(w, "/feed"), Map.of()));
    assertEquals(asked, robotsRequests());
    verify(0, getRequestedFor(urlEqualTo("/feed")));
    // after it: asked again, and now the site answers
    t.sleep(Duration.ofMinutes(2));
    stubFor(get("/robots.txt").willReturn(notFound()));
    assertEquals(200, http.get(uri(w, "/feed"), Map.of()).statusCode());
    assertEquals(asked + 1, robotsRequests());
  }

  @Test
  void robotsStillThrottledIsUnavailable(WireMockRuntimeInfo w) {
    stubFor(get("/robots.txt").willReturn(aResponse().withStatus(429).withHeader("Retry-After", "1")));
    FakeTime t = new FakeTime();
    CrawlRefused r = assertThrows(CrawlRefused.class,
        () -> http(t, policy(t, new MemoryHosts())).get(uri(w, "/feed"), Map.of()));
    assertEquals(CrawlRefused.Reason.ROBOTS_UNAVAILABLE, r.reason());
    assertEquals("robots.txt of " + site(w) + " unavailable (HTTP 429)", r.getMessage());
  }

  private static int robotsRequests() {
    return findAll(getRequestedFor(urlEqualTo("/robots.txt"))).size();
  }

  @Test
  void crawlDelaySetsHostInterval(WireMockRuntimeInfo w) {
    robots("User-agent: *\nCrawl-delay: 10\n");
    stubFor(get("/feed").willReturn(ok("items")));
    FakeTime t = new FakeTime();
    PoliteHttp http = http(t, policy(t, new MemoryHosts()));
    http.get(uri(w, "/feed"), Map.of());
    assertEquals(Duration.ofSeconds(10), http.intervalFor("127.0.0.1"));
    // the page waited for the robots request's slot
    assertTrue(t.sleeps.contains(Duration.ofSeconds(10)), t.sleeps.toString());

    // a larger delay is capped at 60 s, and the site is still fetched
    robots("User-agent: *\nCrawl-delay: 120\n");
    FakeTime t2 = new FakeTime();
    PoliteHttp http2 = http(t2, policy(t2, new MemoryHosts()));
    assertEquals(200, http2.get(uri(w, "/feed"), Map.of()).statusCode());
    assertEquals(Duration.ofSeconds(60), http2.intervalFor("127.0.0.1"));
  }

  @Test
  void defaultMinDelayFiveSeconds(WireMockRuntimeInfo w) {
    stubFor(get("/robots.txt").willReturn(notFound()));
    stubFor(get("/feed").willReturn(ok("items")));
    FakeTime t = new FakeTime();
    PoliteHttp http = http(t, policy(t, new MemoryHosts()));
    http.get(uri(w, "/feed"), Map.of());
    http.get(uri(w, "/feed"), Map.of());
    assertEquals(Duration.ofSeconds(5), http.intervalFor("127.0.0.1"));
    assertEquals(List.of(Duration.ofSeconds(5), Duration.ofSeconds(5)), t.sleeps);

    // garrulus.crawl.host-delays says otherwise
    FakeTime t2 = new FakeTime();
    PoliteHttp listed = http(t2, new CrawlPolicy(new MemoryHosts(), t2, Duration.ofSeconds(5),
        Map.of("127.0.0.1", Duration.ofSeconds(1))));
    listed.get(uri(w, "/feed"), Map.of());
    assertEquals(Duration.ofSeconds(1), listed.intervalFor("127.0.0.1"));

    // so does garrulus.http.min-interval.<host>: a configured interval is never changed by the minimum
    FakeTime t3 = new FakeTime();
    PoliteHttp configured = http(t3, policy(t3, new MemoryHosts()), Map.of("127.0.0.1", Duration.ofSeconds(2)),
        TrustedAuthorities.NONE);
    configured.get(uri(w, "/feed"), Map.of());
    assertEquals(Duration.ofSeconds(2), configured.intervalFor("127.0.0.1"));
  }

  @Test
  void contentSignalSearchNoRefuses(WireMockRuntimeInfo w) {
    robots("User-agent: *\nContent-Signal: search=no, ai-train=no\nAllow: /\n");
    stubFor(get("/feed").willReturn(ok("items")));
    FakeTime t = new FakeTime();
    MemoryHosts hosts = new MemoryHosts();
    CrawlRefused r = assertThrows(CrawlRefused.class,
        () -> http(t, policy(t, hosts)).get(uri(w, "/feed"), Map.of()));
    assertEquals(CrawlRefused.Reason.SEARCH_OPT_OUT, r.reason());
    assertEquals(site(w) + " asks not to be used for search (Content-Signal search=no)", r.getMessage());
    verify(0, getRequestedFor(urlEqualTo("/feed")));
    assertTrue(hosts.rows.get(site(w)).searchRefused());
    assertEquals("search=no, ai-train=no", hosts.rows.get(site(w)).contentSignal());
  }

  @Test
  void contentSignalSearchNoInAResponseHeaderRefusesThatAndLaterRequests(WireMockRuntimeInfo w) {
    stubFor(get("/robots.txt").willReturn(notFound()));
    stubFor(get("/feed").willReturn(ok("items").withHeader("Content-Signal", "search=no")));
    FakeTime t = new FakeTime();
    MemoryHosts hosts = new MemoryHosts();
    PoliteHttp http = http(t, policy(t, hosts));
    CrawlRefused r = assertThrows(CrawlRefused.class, () -> http.get(uri(w, "/feed"), Map.of()));
    assertEquals(CrawlRefused.Reason.SEARCH_OPT_OUT, r.reason());
    assertThrows(CrawlRefused.class, () -> http.get(uri(w, "/other"), Map.of()));
    verify(1, getRequestedFor(urlEqualTo("/feed")));
    verify(0, getRequestedFor(urlEqualTo("/other")));
    assertTrue(hosts.rows.get(site(w)).searchRefused());
    // a restart remembers it
    FakeTime t2 = new FakeTime();
    assertThrows(CrawlRefused.class, () -> http(t2, policy(t2, hosts)).get(uri(w, "/other"), Map.of()));
    verify(0, getRequestedFor(urlEqualTo("/other")));
  }

  @Test
  void aiTrainNoIsOnlyRecorded(WireMockRuntimeInfo w) {
    robots("User-agent: *\nContent-Signal: search=yes, ai-train=no\nAllow: /\n");
    stubFor(get("/feed").willReturn(ok("items")));
    FakeTime t = new FakeTime();
    MemoryHosts hosts = new MemoryHosts();
    assertEquals(200, http(t, policy(t, hosts)).get(uri(w, "/feed"), Map.of()).statusCode());
    assertEquals("search=yes, ai-train=no", hosts.rows.get(site(w)).contentSignal());
    assertFalse(hosts.rows.get(site(w)).searchRefused());
  }

  @Test
  void contentSignalOnlyFromOurGroups() {
    String body = """
        # Cloudflare managed
        User-agent: Googlebot
        Content-Signal: search=no
        Disallow: /x

        User-agent: *
        Content-Signal: search=yes,ai-train=no # comment
        Allow: /
        """;
    assertEquals("search=yes,ai-train=no", CrawlPolicy.robotsSignal(body));
    assertNull(CrawlPolicy.robotsSignal("User-agent: *\nDisallow:\n"));
    assertEquals("search=no", CrawlPolicy.robotsSignal("User-agent: Garrulus\nContent-signal: search=no\n"));
    assertTrue(CrawlPolicy.searchRefused("ai-train=no, SEARCH = no"));
    assertFalse(CrawlPolicy.searchRefused("search=yes, ai-train=no"));
    assertFalse(CrawlPolicy.searchRefused(null));
  }

  @Test
  void byteOrderMarkHidesNoDirective(WireMockRuntimeInfo w) {
    String bom = "\uFEFFUser-agent: *\nContent-Signal: search=no\nDisallow: /private\n";
    assertEquals("search=no", CrawlPolicy.robotsSignal(bom));
    // and the first group's rules are read: the refusal is the opt-out of that group
    robots(bom);
    FakeTime t = new FakeTime();
    MemoryHosts hosts = new MemoryHosts();
    CrawlRefused r = assertThrows(CrawlRefused.class, () -> http(t, policy(t, hosts)).get(uri(w, "/feed"), Map.of()));
    assertEquals(CrawlRefused.Reason.SEARCH_OPT_OUT, r.reason());
    assertTrue(hosts.rows.get(site(w)).searchRefused());
  }

  @Test
  void byteOrderMarkHidesNoRule(WireMockRuntimeInfo w) {
    robots("\uFEFFUser-agent: *\nDisallow: /private\n");
    FakeTime t = new FakeTime();
    CrawlRefused r = assertThrows(CrawlRefused.class,
        () -> http(t, policy(t, new MemoryHosts())).get(uri(w, "/private/feed"), Map.of()));
    assertEquals(CrawlRefused.Reason.ROBOTS, r.reason());
  }

  @Test
  void oaiChannelIgnoresDisallow(WireMockRuntimeInfo w) {
    robots("User-agent: *\nDisallow: /\n");
    stubFor(get(urlPathEqualTo("/oai")).willReturn(ok("<OAI-PMH/>")));
    FakeTime t = new FakeTime();
    PoliteHttp http = http(t, policy(t, new MemoryHosts()));
    assertEquals(200, http.get(uri(w, "/oai?verb=Identify"), Map.of(), OaiPmhClient.CHANNEL).statusCode());
    verify(0, getRequestedFor(urlEqualTo("/robots.txt")));
  }

  @Test
  void trustedHostNeverAsksRobots(WireMockRuntimeInfo w) {
    robots("User-agent: *\nDisallow: /\n");
    stubFor(get("/api").willReturn(ok("{}")));
    FakeTime t = new FakeTime();
    PoliteHttp http = http(t, policy(t, new MemoryHosts()), Map.of(),
        TrustedAuthorities.of(List.of(site(w))));
    assertEquals(200, http.get(uri(w, "/api"), Map.of()).statusCode());
    verify(0, getRequestedFor(urlEqualTo("/robots.txt")));
    assertEquals(Duration.ZERO, http.intervalFor("127.0.0.1"));
  }

  @Test
  void robotsCachedAcrossRequestsAndRestart(WireMockRuntimeInfo w) {
    robots("User-agent: *\nDisallow: /private\n");
    stubFor(get("/feed").willReturn(ok("items")));
    FakeTime t = new FakeTime();
    MemoryHosts hosts = new MemoryHosts();
    PoliteHttp http = http(t, policy(t, hosts));
    http.get(uri(w, "/feed"), Map.of());
    http.get(uri(w, "/feed"), Map.of());
    assertEquals(1, robotsRequests());
    // a restart reads crawl_host: no new request, the same rules
    FakeTime t2 = new FakeTime();
    t2.now = t.now.plus(Duration.ofHours(2));
    PoliteHttp restarted = http(t2, policy(t2, hosts));
    assertEquals(200, restarted.get(uri(w, "/feed"), Map.of()).statusCode());
    assertThrows(CrawlRefused.class, () -> restarted.get(uri(w, "/private"), Map.of()));
    assertEquals(1, robotsRequests());
    assertEquals(Duration.ofSeconds(5), restarted.intervalFor("127.0.0.1"));
    // after 24 hours it is read again
    t2.sleep(Duration.ofHours(23));
    restarted.get(uri(w, "/feed"), Map.of());
    assertEquals(2, robotsRequests());
  }

  @Test
  void redirectToOtherHostChecksThatHostsRobots(WireMockRuntimeInfo w) {
    // 127.0.0.1 allows everything and redirects its feed to localhost (a feed proxy), whose robots.txt disallows it
    stubFor(get("/robots.txt").withHeader("Host", containing("127.0.0.1")).willReturn(notFound()));
    stubFor(get("/robots.txt").withHeader("Host", containing("localhost"))
        .willReturn(ok("User-agent: *\nDisallow: /proxied\n")));
    stubFor(get("/feed").willReturn(aResponse().withStatus(301)
        .withHeader("Location", "http://localhost:" + w.getHttpPort() + "/proxied/feed")));
    stubFor(get("/proxied/feed").willReturn(ok("items")));
    FakeTime t = new FakeTime();
    CrawlRefused r = assertThrows(CrawlRefused.class,
        () -> http(t, policy(t, new MemoryHosts())).get(uri(w, "/feed"), Map.of()));
    assertEquals(CrawlRefused.Reason.ROBOTS, r.reason());
    assertEquals("robots.txt of http://localhost:" + w.getHttpPort() + " disallows /proxied/feed", r.getMessage());
    verify(1, getRequestedFor(urlEqualTo("/feed")));
    verify(0, getRequestedFor(urlEqualTo("/proxied/feed")));
    verify(2, getRequestedFor(urlEqualTo("/robots.txt")));
  }

  @Test
  void tdmReservationHeaderRecorded(WireMockRuntimeInfo w) {
    stubFor(get("/robots.txt").willReturn(notFound()));
    stubFor(get("/article").willReturn(ok("<html/>").withHeader("tdm-reservation", "1")));
    FakeTime t = new FakeTime();
    MemoryHosts hosts = new MemoryHosts();
    CrawlPolicy policy = policy(t, hosts);
    PoliteHttp http = http(t, policy);
    assertFalse(http.tdmReserved(uri(w, "/article")));
    // recorded, not refused
    assertEquals(200, http.get(uri(w, "/article"), Map.of()).statusCode());
    assertTrue(http.tdmReserved(uri(w, "/other")));
    assertTrue(policy.tdmReserved(site(w)));
    assertNotNull(hosts.rows.get(site(w)).tdmReservedAt());
    // a restart reads it
    assertTrue(policy(t, hosts).tdmReserved(uri(w, "/x")));
  }

  @Test
  void tdmReservationMetaRecorded() {
    FakeTime t = new FakeTime();
    MemoryHosts hosts = new MemoryHosts();
    CrawlPolicy policy = policy(t, hosts);
    URI page = URI.create("https://journal.example.org/article/1");
    policy.observeMeta(page, "<html><head><meta content=\"0\" name=\"tdm-reservation\"></head></html>");
    assertFalse(policy.tdmReserved(page));
    policy.observeMeta(page, "<html><head><META NAME='tdm-reservation' CONTENT='1'/></head></html>");
    assertTrue(policy.tdmReserved(page));
    assertTrue(policy.tdmReserved("journal.example.org"));
    assertNotNull(hosts.rows.get("https://journal.example.org").tdmReservedAt());
    assertFalse(policy.tdmReserved(URI.create("http://journal.example.org/")));
  }

  @Test
  void robotsAskedOnceUnderConcurrency(WireMockRuntimeInfo w) throws Exception {
    stubFor(get("/robots.txt").willReturn(notFound().withFixedDelay(300)));
    stubFor(get("/feed").willReturn(ok("items")));
    PoliteHttp http = new PoliteHttp(TestHttpClients.production(), Map.of(), PoliteHttp.userAgent(),
        java.time.Clock.systemUTC(), d -> {}, PoliteHttp.DEFAULT_MAX_RESPONSE_BYTES, SITES, TrustedAuthorities.NONE,
        new CrawlPolicy(new MemoryHosts(), java.time.Clock.systemUTC(), Duration.ZERO, Map.of()));
    ExecutorService pool = Executors.newFixedThreadPool(6);
    try {
      List<Future<Integer>> fs = new ArrayList<>();
      for (int i = 0; i < 6; i++) fs.add(pool.submit(() -> http.get(uri(w, "/feed"), Map.of()).statusCode()));
      for (Future<Integer> f : fs) assertEquals(200, f.get());
    } finally {
      pool.shutdownNow();
    }
    assertEquals(1, robotsRequests());
  }

  @Test
  void journalPageObeysRobots(WireMockRuntimeInfo w) {
    robots("User-agent: *\nDisallow: /closed\n");
    stubFor(get("/closed").willReturn(ok("<p>ISSN 1175-5326</p>").withHeader("Content-Type", "text/html")));
    stubFor(get("/open").willReturn(ok("<p>ISSN 1175-5326</p>").withHeader("Content-Type", "text/html")));
    FakeTime t = new FakeTime();
    JournalPage page = new JournalPage(http(t, policy(t, new MemoryHosts())), SITES);
    assertEquals(JournalPage.PAGE_UNREACHABLE, page.fetch(uri(w, "/closed")).reason());
    verify(0, getRequestedFor(urlEqualTo("/closed")));
    assertNull(page.fetch(uri(w, "/open")).reason());
    verify(1, getRequestedFor(urlEqualTo("/robots.txt")));
  }

  @Test
  void robotsFetchedOnceWithoutRetries(WireMockRuntimeInfo w) {
    stubFor(get("/robots.txt").willReturn(aResponse().withStatus(503).withHeader("Retry-After", "120")));
    FakeTime t = new FakeTime();
    CrawlRefused r = assertThrows(CrawlRefused.class,
        () -> http(t, policy(t, new MemoryHosts())).get(uri(w, "/feed"), Map.of()));
    assertEquals(CrawlRefused.Reason.ROBOTS_UNAVAILABLE, r.reason());
    assertEquals("robots.txt of " + site(w) + " unavailable (HTTP 503)", r.getMessage());
    assertTrue(r.retryable(), "an outage");
    assertEquals(1, robotsRequests());
    assertTrue(t.sleeps.isEmpty(), t.sleeps.toString());
  }

  @Test
  void refusalsAreNotRetryable() {
    URI u = URI.create("https://example.org/feed");
    assertFalse(new CrawlRefused(u, CrawlRefused.Reason.ROBOTS, "x").retryable());
    assertFalse(new CrawlRefused(u, CrawlRefused.Reason.SEARCH_OPT_OUT, "x").retryable());
    assertTrue(new CrawlRefused(u, CrawlRefused.Reason.ROBOTS_UNAVAILABLE, "x").retryable());
  }

  @Test
  void oversizedRobotsIsCutNotRefused(WireMockRuntimeInfo w) {
    String rules = "User-agent: *\nDisallow: /private\n";
    robots(rules + "# filler line of a very long robots.txt\n".repeat(20_000)); // about 820 KB
    stubFor(get("/public").willReturn(ok("x")));
    FakeTime t = new FakeTime();
    MemoryHosts hosts = new MemoryHosts();
    PoliteHttp http = http(t, policy(t, hosts));
    assertEquals(200, http.get(uri(w, "/public"), Map.of()).statusCode());
    CrawlRefused r = assertThrows(CrawlRefused.class, () -> http.get(uri(w, "/private"), Map.of()));
    assertEquals(CrawlRefused.Reason.ROBOTS, r.reason());
    CrawlHost row = hosts.rows.get(site(w));
    assertEquals(200, row.robotsStatus());
    assertTrue(row.robotsBody().startsWith(rules));
    assertTrue(row.robotsBody().length() <= CrawlPolicy.MAX_ROBOTS_BYTES, "" + row.robotsBody().length());
  }

  @Test
  void interruptedRobotsFetchIsNeitherCachedNorStored(WireMockRuntimeInfo w) {
    stubFor(get("/robots.txt").willReturn(notFound()));
    FakeTime t = new FakeTime();
    MemoryHosts hosts = new MemoryHosts();
    CrawlPolicy policy = policy(t, hosts);
    PoliteHttp http = http(t, policy);
    URI feed = uri(w, "/feed");
    try {
      HttpProblem p = assertThrows(HttpProblem.class, () -> policy.check(feed, u -> {
        Thread.currentThread().interrupt();
        throw new HttpProblem(u, 0, false, "Interrupted: " + u, new InterruptedException());
      }, http, null));
      assertFalse(p instanceof CrawlRefused, p.toString());
      assertTrue(Thread.currentThread().isInterrupted());
    } finally {
      Thread.interrupted();
    }
    assertTrue(hosts.rows.isEmpty());
    // the next request asks robots.txt again
    stubFor(get("/feed").willReturn(ok("items")));
    assertEquals(200, http.get(feed, Map.of()).statusCode());
    assertEquals(1, robotsRequests());
    assertEquals(404, hosts.rows.get(site(w)).robotsStatus());
  }

  @Test
  void waitingForAnotherThreadsRobotsFetchCanBeInterrupted(WireMockRuntimeInfo w) throws Exception {
    FakeTime t = new FakeTime();
    CrawlPolicy policy = policy(t, new MemoryHosts());
    PoliteHttp http = http(t, policy);
    URI feed = uri(w, "/feed");
    java.util.concurrent.CountDownLatch fetching = new java.util.concurrent.CountDownLatch(1);
    java.util.concurrent.CountDownLatch release = new java.util.concurrent.CountDownLatch(1);
    Thread holder = Thread.ofPlatform().start(() -> policy.check(feed, u -> {
      fetching.countDown();
      try {
        release.await();
      } catch (InterruptedException e) {
        Thread.currentThread().interrupt();
      }
      throw new HttpProblem(u, 404, false, "x", null);
    }, http, null));
    assertTrue(fetching.await(5, java.util.concurrent.TimeUnit.SECONDS));
    java.util.concurrent.atomic.AtomicReference<Throwable> thrown = new java.util.concurrent.atomic.AtomicReference<>();
    Thread waiter = Thread.ofPlatform().start(() -> {
      try {
        policy.check(feed, u -> fail("the waiter must not fetch"), http, null);
      } catch (Throwable e) {
        thrown.set(e);
      }
    });
    Thread.sleep(200); // the waiter blocks on the host's lock
    waiter.interrupt();
    waiter.join(5000);
    assertFalse(waiter.isAlive(), "the waiter left the lock wait");
    assertTrue(thrown.get() instanceof HttpProblem p && p.getMessage().startsWith("Interrupted"), "" + thrown.get());
    release.countDown();
    holder.join(5000);
  }

  @Test
  void pensoftChannelIsNotRobotsChecked(WireMockRuntimeInfo w) {
    robots("User-agent: *\nDisallow: /\n");
    stubFor(get("/article/1/download/xml/").willReturn(ok("<article/>")));
    FakeTime t = new FakeTime();
    PoliteHttp http = http(t, policy(t, new MemoryHosts()));
    assertEquals(200, http.get(uri(w, "/article/1/download/xml/"), Map.of(), PoliteHttp.PENSOFT_CHANNEL)
        .statusCode());
    verify(0, getRequestedFor(urlEqualTo("/robots.txt")));
    // spaced on the host's own limiter, not on a channel limiter of its own
    assertEquals(PoliteHttp.PENSOFT_KEY, PoliteHttp.keyFor(PoliteHttp.PENSOFT_CHANNEL, "zookeys.pensoft.net"));
  }

  @Test
  void pensoftJournalSiteWithoutTheChannelIsChecked(WireMockRuntimeInfo w) {
    // zookeys.pensoft.net through WireMock as a forward proxy: the name passes the host check, nothing is trusted
    robots("User-agent: *\nDisallow: /rss\n");
    stubFor(get("/rss.xml").willReturn(ok("<rss/>")));
    stubFor(get("/article/1/download/xml/").willReturn(ok("<article/>")));
    java.net.http.HttpClient proxied = java.net.http.HttpClient.newBuilder()
        .version(java.net.http.HttpClient.Version.HTTP_1_1)
        .followRedirects(java.net.http.HttpClient.Redirect.NEVER)
        .proxy(java.net.ProxySelector.of(new java.net.InetSocketAddress("127.0.0.1", w.getHttpPort()))).build();
    PublicHost pensoft = new PublicHost(h -> new java.net.InetAddress[] {java.net.InetAddress.getLoopbackAddress()},
        Set.of("zookeys.pensoft.net"));
    FakeTime t = new FakeTime();
    PoliteHttp http = new PoliteHttp(proxied, PoliteHttp.defaultIntervals(), PoliteHttp.userAgent(), t, t::sleep,
        PoliteHttp.DEFAULT_MAX_RESPONSE_BYTES, pensoft, TrustedAuthorities.NONE, policy(t, new MemoryHosts()));
    CrawlRefused r = assertThrows(CrawlRefused.class,
        () -> http.get(URI.create("http://zookeys.pensoft.net/rss.xml"), Map.of()));
    assertEquals(CrawlRefused.Reason.ROBOTS, r.reason());
    assertEquals("robots.txt of http://zookeys.pensoft.net disallows /rss.xml", r.getMessage());
    verify(1, getRequestedFor(urlEqualTo("/robots.txt")));
    verify(0, getRequestedFor(urlEqualTo("/rss.xml")));
    // the route's article XML on the same host passes
    assertEquals(200, http.get(URI.create("http://zookeys.pensoft.net/article/1/download/xml/"), Map.of(),
        PoliteHttp.PENSOFT_CHANNEL).statusCode());
  }

  @Test
  void offAsksNothing(WireMockRuntimeInfo w) {
    robots("User-agent: *\nDisallow: /\n");
    stubFor(get("/feed").willReturn(ok("items")));
    FakeTime t = new FakeTime();
    PoliteHttp http = http(t, CrawlPolicy.OFF);
    assertEquals(200, http.get(uri(w, "/feed"), Map.of()).statusCode());
    verify(0, getRequestedFor(urlEqualTo("/robots.txt")));
    assertFalse(http.tdmReserved(uri(w, "/feed")));
  }

  /** 127.0.0.1's robots.txt (and its page) redirect into localhost, a host the caller refuses. */
  private static void robotsRedirectedToLocalhost(WireMockRuntimeInfo w) {
    stubFor(get("/robots.txt").withHeader("Host", containing("127.0.0.1")).willReturn(aResponse().withStatus(301)
        .withHeader("Location", "http://localhost:" + w.getHttpPort() + "/robots.txt")));
    stubFor(get("/robots.txt").withHeader("Host", containing("localhost")).willReturn(ok("User-agent: *\nAllow: /\n")));
    stubFor(get("/page").withHeader("Host", containing("127.0.0.1")).willReturn(aResponse().withStatus(301)
        .withHeader("Location", "http://localhost:" + w.getHttpPort() + "/page")));
    stubFor(get("/page").withHeader("Host", containing("localhost")).willReturn(ok("<p>ISSN 1175-5326</p>")
        .withHeader("Content-Type", "text/html")));
  }

  @Test
  void robotsRedirectedIntoARefusedHostIsNotFollowed(WireMockRuntimeInfo w) {
    robotsRedirectedToLocalhost(w);
    FakeTime t = new FakeTime();
    MemoryHosts hosts = new MemoryHosts();
    PoliteHttp http = http(t, policy(t, hosts));
    java.util.function.Predicate<URI> refused = u -> "localhost".equals(u.getHost());
    assertThrows(HostRefused.class, () -> http.get(uri(w, "/page"), Map.of(), null, refused));
    verify(1, getRequestedFor(urlEqualTo("/robots.txt")).withHeader("Host", containing("127.0.0.1")));
    verify(0, anyRequestedFor(anyUrl()).withHeader("Host", containing("localhost")));
    verify(0, getRequestedFor(urlEqualTo("/page")));
    // the refusal is the caller's: robots.txt is neither cached nor stored as unavailable
    assertTrue(hosts.rows.isEmpty());
    // the single exchange and the page reader refuse it the same way
    assertThrows(HostRefused.class, () -> http.getOnce(uri(w, "/page"), Map.of(), refused));
    JournalPage page = new JournalPage(http, SITES);
    assertEquals(JournalPage.EXCLUDED_HOST, page.fetch(uri(w, "/page"), refused).reason());
    verify(0, anyRequestedFor(anyUrl()).withHeader("Host", containing("localhost")));
    verify(0, getRequestedFor(urlEqualTo("/page")));
  }
}

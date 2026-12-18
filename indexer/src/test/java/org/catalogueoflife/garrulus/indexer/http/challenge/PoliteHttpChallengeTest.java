package org.catalogueoflife.garrulus.indexer.http.challenge;

import static com.github.tomakehurst.wiremock.client.WireMock.*;
import static org.junit.jupiter.api.Assertions.*;

import com.github.tomakehurst.wiremock.junit5.WireMockRuntimeInfo;
import com.github.tomakehurst.wiremock.junit5.WireMockTest;
import com.github.tomakehurst.wiremock.verification.LoggedRequest;
import java.net.URI;
import java.net.http.HttpResponse;
import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import org.catalogueoflife.garrulus.indexer.TestHttpClients;
import org.catalogueoflife.garrulus.indexer.http.CrawlPolicy;
import org.catalogueoflife.garrulus.indexer.http.PoliteHttp;
import org.catalogueoflife.garrulus.indexer.http.TrustedAuthorities;
import org.catalogueoflife.garrulus.indexer.service.ServiceRegister;
import org.catalogueoflife.garrulus.store.net.PublicHost;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * {@link PoliteHttp} with consented hosts against a WireMock that plays Anubis v1.29.0 (the page recorded from it, the
 * pass request it answers with a 302 and its cookies); {@code AnubisIT} runs the real container.
 */
@WireMockTest
class PoliteHttpChallengeTest {

  private static final String AUTH = "techaro.lol-anubis-auth-e0454d27";
  private static final String VERIFY = "techaro.lol-anubis-cookie-verification-e0454d27";
  private static final String PASS = "/.within.website/x/cmd/anubis/api/pass-challenge";

  private final List<String> notices = new ArrayList<>();
  private String page;

  @BeforeEach
  void setUp() throws Exception {
    page = AnubisSolverTest.recorded();
  }

  private PoliteHttp http(String challengeHosts, Map<String, Duration> intervals) {
    Challenges c = Challenges.of(ChallengeHosts.parse(challengeHosts), Clock.systemUTC(), new AnubisSolver(),
        (host, outcome, detail) -> notices.add(host + " " + outcome + " " + detail));
    return new PoliteHttp(TestHttpClients.production(), intervals, PoliteHttp.userAgent(), Clock.systemUTC(),
        d -> Thread.sleep(d), PoliteHttp.DEFAULT_MAX_RESPONSE_BYTES, new PublicHost(PublicHost.DNS),
        TrustedAuthorities.of(java.util.Set.of("localhost", "127.0.0.1")), CrawlPolicy.OFF, ServiceRegister.NONE, Map.of(), c);
  }

  /** The site behind Anubis: the page for a request with the auth cookie, the challenge for any other. */
  private void anubis() {
    stubFor(get(urlPathEqualTo("/some/page")).atPriority(10).willReturn(ok(page).withHeader("Content-Type", "text/html")
        .withHeader("Set-Cookie", VERIFY + "=01a2897f-d8c3-7d28-8574-1970e0613cda; Path=/; Max-Age=1800; SameSite=Lax")));
    stubFor(get(urlPathEqualTo(PASS)).atPriority(5)
        .withQueryParam("id", equalTo("01a2897f-d8c3-7d28-8574-1970e0613cda"))
        .withQueryParam("nonce", equalTo("121648"))
        .withQueryParam("response", matching("0000[0-9a-f]{60}"))
        .withQueryParam("redir", equalTo("/some/page?x=1"))
        .withQueryParam("elapsedTime", matching("[0-9]+"))
        .withCookie(VERIFY, matching(".+"))
        .withHeader("User-Agent", equalTo(PoliteHttp.userAgent()))
        .willReturn(aResponse().withStatus(302).withHeader("Location", "/some/page?x=1")
            .withHeader("Set-Cookie", AUTH + "=jwt.token.sig; Path=/; Max-Age=604800; SameSite=Lax")));
    stubFor(get(urlPathEqualTo("/some/page")).atPriority(1).withCookie(AUTH, equalTo("jwt.token.sig"))
        .willReturn(ok("<html>the real page</html>").withHeader("Content-Type", "text/html")));
  }

  private URI uri(WireMockRuntimeInfo w) {
    return URI.create(w.getHttpBaseUrl() + "/some/page?x=1");
  }

  @Test
  void solvesAndReusesCookie(WireMockRuntimeInfo w) {
    anubis();
    PoliteHttp http = http("localhost", Map.of());
    HttpResponse<byte[]> first = http.get(uri(w), Map.of());
    assertTrue(notices.isEmpty(), notices.toString());
    assertEquals("<html>the real page</html>", new String(first.body()));
    // challenge page, answer, repeated request
    assertEquals(3, requestsTo("/some/page") + requestsTo(PASS));
    assertEquals(1, requestsTo(PASS));
    HttpResponse<byte[]> second = http.get(uri(w), Map.of());
    assertEquals("<html>the real page</html>", new String(second.body()));
    assertEquals(1, requestsTo(PASS)); // no new challenge
    assertEquals(3, requestsTo("/some/page"));
    assertTrue(notices.isEmpty());
    // the cookie header goes to the consented host only; the user agent never changes
    for (LoggedRequest r : findAll(getRequestedFor(urlPathMatching(".*")))) {
      assertEquals(PoliteHttp.userAgent(), r.getHeader("User-Agent"));
    }
  }

  @Test
  void notConsentedHostStaysRefused(WireMockRuntimeInfo w) {
    anubis();
    PoliteHttp http = http("zobodat.at", Map.of()); // localhost is not listed
    HttpResponse<byte[]> r = http.get(uri(w), Map.of());
    assertEquals(page, new String(r.body())); // the challenge page, as today
    assertEquals(0, requestsTo(PASS));
    assertEquals(1, requestsTo("/some/page"));
    assertTrue(notices.isEmpty());
    // and no cookie was kept or sent: a second request is challenged again, still nothing sent
    http.get(uri(w), Map.of());
    assertEquals(0, requestsTo(PASS));
    verify(0, getRequestedFor(urlPathEqualTo("/some/page")).withHeader("Cookie", matching(".+")));
  }

  @Test
  void unknownChallengeIsRefusalWithNotice(WireMockRuntimeInfo w) {
    page = page.replace("\"algorithm\":\"fast\"", "\"algorithm\":\"preact\"");
    anubis();
    PoliteHttp http = http("localhost", Map.of());
    HttpResponse<byte[]> r = http.get(uri(w), Map.of());
    assertEquals(page, new String(r.body())); // returned as it is: the caller's refusal handling applies
    assertEquals(0, requestsTo(PASS));
    assertEquals(1, requestsTo("/some/page")); // not repeated
    assertEquals(1, notices.size());
    assertTrue(notices.get(0).startsWith("localhost UNSUPPORTED "), notices.get(0));
    // no retry loop: the host is not solved again for a while, and the admins are not told again
    http.get(uri(w), Map.of());
    assertEquals(2, requestsTo("/some/page"));
    assertEquals(1, notices.size());
  }

  @Test
  void aRandomDenyPageIsAskedAgainOnce(WireMockRuntimeInfo w) {
    anubis();
    String deny = "<html><title>Oh noes!</title><script id=\"anubis_version\" type=\"application/json\">\"v1.29.0\"\n</script>"
        + "<p>Client Error: Please ensure your browser is up to date</p></html>";
    // the first request of the host is denied at random, the next is a challenge
    stubFor(get(urlPathEqualTo("/some/page")).atPriority(2).inScenario("deny").whenScenarioStateIs("Started")
        .willSetStateTo("denied").willReturn(ok(deny).withHeader("Content-Type", "text/html")));
    stubFor(get(urlPathEqualTo("/some/page")).atPriority(3).inScenario("deny").whenScenarioStateIs("denied")
        .willReturn(ok(page).withHeader("Content-Type", "text/html")
            .withHeader("Set-Cookie", VERIFY + "=01a2897f-d8c3-7d28-8574-1970e0613cda; Path=/; Max-Age=1800")));
    PoliteHttp http = http("localhost", Map.of());
    HttpResponse<byte[]> r = http.get(uri(w), Map.of());
    assertTrue(notices.isEmpty(), notices.toString());
    assertEquals("<html>the real page</html>", new String(r.body()));
    assertEquals(3, requestsTo("/some/page")); // denied, challenged, answered and asked again
    assertEquals(1, requestsTo(PASS));
  }

  @Test
  void aRejectedAnswerIsRefusalWithNotice(WireMockRuntimeInfo w) {
    anubis();
    stubFor(get(urlPathEqualTo(PASS)).atPriority(1).willReturn(aResponse().withStatus(403).withBody("no")));
    PoliteHttp http = http("localhost", Map.of());
    HttpResponse<byte[]> r = http.get(uri(w), Map.of());
    assertEquals(page, new String(r.body()));
    assertEquals(1, requestsTo(PASS));
    assertEquals(1, requestsTo("/some/page"));
    assertEquals(1, notices.size());
    assertTrue(notices.get(0).startsWith("localhost FAILED "), notices.get(0));
  }

  @Test
  void stillChallengedAfterTheAnswerIsAskedOnlyOnce(WireMockRuntimeInfo w) {
    // the site takes the answer but keeps challenging
    stubFor(get(urlPathEqualTo("/some/page")).willReturn(ok(page).withHeader("Content-Type", "text/html")
        .withHeader("Set-Cookie", VERIFY + "=01a2897f-d8c3-7d28-8574-1970e0613cda; Path=/; Max-Age=1800")));
    stubFor(get(urlPathEqualTo(PASS)).willReturn(aResponse().withStatus(302).withHeader("Location", "/some/page?x=1")
        .withHeader("Set-Cookie", AUTH + "=jwt.token.sig; Path=/; Max-Age=604800")));
    PoliteHttp http = http("localhost", Map.of());
    HttpResponse<byte[]> r = http.get(uri(w), Map.of());
    assertEquals(page, new String(r.body()));
    assertEquals(1, requestsTo(PASS));
    assertEquals(2, requestsTo("/some/page"));
    assertEquals(1, notices.size());
    assertTrue(notices.get(0).contains("still challenged"), notices.get(0));
  }

  @Test
  void everyExchangeRequestIsSpacedByTheHostsLimiter(WireMockRuntimeInfo w) {
    anubis();
    PoliteHttp http = http("localhost", Map.of("localhost", Duration.ofMillis(400)));
    http.get(uri(w), Map.of());
    List<LoggedRequest> all = new ArrayList<>(findAll(getRequestedFor(urlPathMatching(".*"))));
    all.sort(Comparator.comparing(LoggedRequest::getLoggedDate));
    assertEquals(3, all.size());
    for (int i = 1; i < all.size(); i++) {
      long gap = all.get(i).getLoggedDate().getTime() - all.get(i - 1).getLoggedDate().getTime();
      assertTrue(gap >= 350, "gap " + i + " was " + gap + " ms");
    }
  }

  @Test
  void challengeStepIsNoRobotsBypass(WireMockRuntimeInfo w) {
    anubis();
    String base = w.getHttpBaseUrl();
    // a host that is not consented, even on the pass path
    PoliteHttp other = http("zobodat.at", Map.of());
    assertThrows(IllegalArgumentException.class,
        () -> other.challengeStep(URI.create(base + PASS + "?id=x"), Map.of(), null));
    // a consented host, another path
    PoliteHttp http = http("localhost", Map.of());
    assertThrows(IllegalArgumentException.class,
        () -> http.challengeStep(URI.create(base + "/some/page?x=1"), Map.of(), null));
    assertThrows(IllegalArgumentException.class,
        () -> http.challengeStep(URI.create(base + "/robots-disallowed/" + PASS.substring(1) + "/x"), Map.of(), null));
    assertEquals(0, findAll(getRequestedFor(urlPathMatching(".*"))).size());
  }

  private static int requestsTo(String path) {
    return findAll(getRequestedFor(urlPathEqualTo(path))).size();
  }
}

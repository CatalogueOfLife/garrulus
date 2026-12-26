package org.catalogueoflife.garrulus.indexer.http;

import static com.github.tomakehurst.wiremock.client.WireMock.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.github.tomakehurst.wiremock.http.Fault;
import com.github.tomakehurst.wiremock.junit5.WireMockRuntimeInfo;
import com.github.tomakehurst.wiremock.junit5.WireMockTest;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.catalogueoflife.garrulus.indexer.TestHttpClients;
import org.catalogueoflife.garrulus.indexer.http.challenge.Challenges;
import org.catalogueoflife.garrulus.indexer.service.Service;
import org.catalogueoflife.garrulus.indexer.service.ServiceDown;
import org.catalogueoflife.garrulus.indexer.service.ServiceListener;
import org.catalogueoflife.garrulus.indexer.service.ServiceRegister;
import org.catalogueoflife.garrulus.store.net.PublicHost;
import org.junit.jupiter.api.Test;

/** A site that keeps failing is left alone for a while, then tested by one request ({@link SitePauses}). */
@WireMockTest
class PoliteHttpSitePauseTest {

  static final Duration PAUSE = Duration.ofMinutes(30);
  /** Two sites: neither is a trusted service. */
  static final PublicHost SITES = new PublicHost(PublicHost.DNS, Set.of("127.0.0.1", "localhost"));

  final PoliteHttpTest.FakeTime time = new PoliteHttpTest.FakeTime();
  final PoliteHttp http = http(PAUSE, TrustedAuthorities.NONE, CrawlPolicy.OFF, ServiceRegister.NONE);

  PoliteHttp http(Duration pause, TrustedAuthorities trusted, CrawlPolicy crawl, ServiceRegister services) {
    return new PoliteHttp(TestHttpClients.production(), Map.of(), PoliteHttp.userAgent(), time, time::sleep,
        PoliteHttp.DEFAULT_MAX_RESPONSE_BYTES, SITES, trusted, crawl, services, Map.of(), Challenges.NONE, u -> false,
        PoliteHttp.DEFAULT_RESPONSE_TIMEOUT, pause);
  }

  static URI uri(WireMockRuntimeInfo w, String path) {
    return URI.create("http://localhost:" + w.getHttpPort() + path);
  }

  static URI other(WireMockRuntimeInfo w, String path) {
    return URI.create("http://127.0.0.1:" + w.getHttpPort() + path);
  }

  static void fails(PoliteHttp http, URI uri) {
    assertThatThrownBy(() -> http.get(uri, Map.of())).isExactlyInstanceOf(HttpProblem.class);
  }

  /** Three failed calls over five minutes. */
  void pause(PoliteHttp http, URI uri) {
    fails(http, uri);
    fails(http, uri);
    time.sleep(SitePauses.SPAN);
    fails(http, uri);
  }

  static int sent(String path) {
    return findAll(getRequestedFor(urlEqualTo(path))).size();
  }

  @Test
  void aSiteThatKeepsFailingIsNotAskedForHalfAnHour(WireMockRuntimeInfo w) {
    stubFor(get("/a.pdf").willReturn(aResponse().withStatus(502)));
    stubFor(get("/b.pdf").willReturn(ok("b")));
    pause(http, uri(w, "/a.pdf"));
    int before = sent("/a.pdf");
    assertThat(before).isEqualTo(9); // three calls of three tries

    Instant until = time.now.plus(PAUSE);
    assertThatThrownBy(() -> http.get(uri(w, "/b.pdf?api_key=secret"), Map.of()))
        .isInstanceOfSatisfying(SitePaused.class, p -> {
          assertThat(p.retryable()).isTrue();
          assertThat(p.status()).isZero();
          assertThat(p.nextTry()).isEqualTo(until);
          assertThat(p).hasMessageContaining("localhost has not answered since").hasMessageNotContaining("secret");
        });
    assertThatThrownBy(() -> http.getOnce(uri(w, "/b.pdf"), Map.of())).isInstanceOf(SitePaused.class);
    time.sleep(PAUSE.minusSeconds(1));
    assertThatThrownBy(() -> http.get(uri(w, "/b.pdf"), Map.of())).isInstanceOf(SitePaused.class);
    verify(0, getRequestedFor(urlPathEqualTo("/b.pdf")));
    assertThat(sent("/a.pdf")).isEqualTo(before);
    // another site is not affected, and the refusals are counted on the paused one
    assertThat(http.get(other(w, "/b.pdf"), Map.of()).statusCode()).isEqualTo(200);
    assertThat(http.stats().snapshot()).filteredOn(r -> r.key().equals("localhost")).singleElement()
        .satisfies(r -> assertThat(r.failFast()).isEqualTo(3));
  }

  @Test
  void afterThePauseOneRequestTestsTheSiteWithoutRetries(WireMockRuntimeInfo w) {
    stubFor(get("/a.pdf").willReturn(aResponse().withStatus(502)));
    stubFor(get("/busy.pdf").willReturn(aResponse().withStatus(503)));
    stubFor(get("/gone.pdf").willReturn(aResponse().withFault(Fault.EMPTY_RESPONSE)));
    pause(http, uri(w, "/a.pdf"));
    for (String path : List.of("/a.pdf", "/busy.pdf")) {
      int before = sent(path);
      time.sleep(PAUSE);
      fails(http, uri(w, path));
      assertThat(sent(path)).isEqualTo(before + 1);
      assertThatThrownBy(() -> http.get(uri(w, path), Map.of())).isInstanceOf(SitePaused.class); // a new pause
      assertThat(sent(path)).isEqualTo(before + 1);
    }
    time.sleep(PAUSE);
    int sleeps = time.sleeps.size();
    fails(http, uri(w, "/gone.pdf")); // no answer at all: no second try either (the client itself may send a GET twice)
    assertThat(time.sleeps).hasSize(sleeps);
    assertThatThrownBy(() -> http.get(uri(w, "/gone.pdf"), Map.of())).isInstanceOf(SitePaused.class);
  }

  @Test
  void anAnswerEndsThePauseAndTheCount(WireMockRuntimeInfo w) {
    stubFor(get("/a.pdf").willReturn(aResponse().withStatus(504)));
    stubFor(get("/missing.pdf").willReturn(aResponse().withStatus(404)));
    pause(http, uri(w, "/a.pdf"));
    time.sleep(PAUSE);
    assertThat(http.get(uri(w, "/missing.pdf"), Map.of()).statusCode()).isEqualTo(404);
    // from here on the count starts again
    fails(http, uri(w, "/a.pdf"));
    time.sleep(SitePauses.SPAN);
    fails(http, uri(w, "/a.pdf"));
    fails(http, uri(w, "/a.pdf"));
    assertThatThrownBy(() -> http.get(uri(w, "/a.pdf"), Map.of())).isInstanceOf(SitePaused.class);
  }

  @Test
  void aHiccupOfSecondsPausesNothing(WireMockRuntimeInfo w) {
    stubFor(get("/a.pdf").willReturn(aResponse().withStatus(502)));
    for (int i = 0; i < 8; i++) fails(http, uri(w, "/a.pdf")); // 80 seconds in all
    stubFor(get("/a.pdf").willReturn(ok("a")));
    assertThat(http.get(uri(w, "/a.pdf"), Map.of()).statusCode()).isEqualTo(200);
  }

  @Test
  void refusalsAndPlainErrorsAreAnswers(WireMockRuntimeInfo w) {
    stubFor(get("/a.pdf").willReturn(aResponse().withStatus(502)));
    for (int status : new int[] {403, 404, 429, 500}) {
      stubFor(get("/" + status).willReturn(aResponse().withStatus(status)));
      fails(http, uri(w, "/a.pdf"));
      fails(http, uri(w, "/a.pdf"));
      time.sleep(SitePauses.SPAN);
      assertThat(http.getOnce(uri(w, "/" + status), Map.of()).statusCode()).isEqualTo(status);
    }
    fails(http, uri(w, "/500")); // after its retries too
    fails(http, uri(w, "/a.pdf"));
    fails(http, uri(w, "/a.pdf"));
    time.sleep(SitePauses.SPAN);
    fails(http, uri(w, "/429"));
    fails(http, uri(w, "/a.pdf"));
  }

  @Test
  void noAnswerWithinTheDeadlineIsAFailure(WireMockRuntimeInfo w) {
    stubFor(get("/slow.pdf").willReturn(ok("x").withFixedDelay(1500)));
    for (int i = 0; i < 3; i++) {
      if (i == 2) time.sleep(SitePauses.SPAN);
      assertThatThrownBy(() -> http.get(uri(w, "/slow.pdf"), Map.of(), u -> false, 1_000_000L, Duration.ofMillis(150)))
          .isExactlyInstanceOf(HttpProblem.class).hasMessageContaining("within the deadline");
    }
    assertThatThrownBy(() -> http.get(uri(w, "/slow.pdf"), Map.of())).isInstanceOf(SitePaused.class);
  }

  @Test
  void aSlowBodyIsAnAnswer(WireMockRuntimeInfo w) {
    stubFor(get("/slow.pdf").willReturn(ok("0123456789".repeat(20)).withChunkedDribbleDelay(10, 3000)));
    for (int i = 0; i < 4; i++) {
      time.sleep(SitePauses.SPAN);
      assertThatThrownBy(() -> http.get(uri(w, "/slow.pdf"), Map.of(), u -> false, 1_000_000L, Duration.ofMillis(500)))
          .isExactlyInstanceOf(HttpProblem.class).hasMessageContaining("within the deadline");
    }
  }

  @Test
  void noConnectionIsAFailureButAnUnknownHostIsNot() {
    URI closed = URI.create("http://localhost:1/a.pdf");
    pause(http, closed);
    assertThatThrownBy(() -> http.get(closed, Map.of())).isInstanceOf(SitePaused.class);

    URI unknown = URI.create("http://no-such-host.invalid/a.pdf");
    for (int i = 0; i < 5; i++) {
      time.sleep(SitePauses.SPAN);
      assertThatThrownBy(() -> http.get(unknown, Map.of())).isExactlyInstanceOf(HttpProblem.class)
          .hasMessageContaining("Unknown host");
    }
  }

  @Test
  void aRedirectIntoAPausedSiteEndsThere(WireMockRuntimeInfo w) {
    stubFor(get("/go").willReturn(aResponse().withStatus(302).withHeader("Location", uri(w, "/a.pdf").toString())));
    stubFor(get("/a.pdf").willReturn(aResponse().withStatus(502)));
    pause(http, other(w, "/go")); // the failures count for the site that failed, not for the one that redirected
    int before = sent("/a.pdf");
    assertThatThrownBy(() -> http.get(other(w, "/go"), Map.of())).isInstanceOfSatisfying(SitePaused.class,
        p -> assertThat(p.uri()).isEqualTo(uri(w, "/a.pdf")));
    assertThat(sent("/a.pdf")).isEqualTo(before);
    stubFor(get("/b.pdf").willReturn(ok("b")));
    assertThat(http.get(other(w, "/b.pdf"), Map.of()).statusCode()).isEqualTo(200);
  }

  @Test
  void aPausedSiteIsNotAskedForItsRobotsTxtEither(WireMockRuntimeInfo w) {
    stubFor(get("/robots.txt").willReturn(aResponse().withStatus(404)));
    stubFor(get("/a.pdf").willReturn(aResponse().withStatus(502)));
    PoliteHttp h = http(PAUSE, TrustedAuthorities.NONE, new CrawlPolicy(null, time, Duration.ofMillis(1), Map.of()),
        ServiceRegister.NONE);
    pause(h, uri(w, "/a.pdf"));
    int robots = sent("/robots.txt");
    assertThat(robots).isEqualTo(1);
    time.sleep(PAUSE.minusMinutes(1));
    assertThatThrownBy(() -> h.get(uri(w, "/a.pdf"), Map.of())).isInstanceOf(SitePaused.class);
    assertThat(sent("/robots.txt")).isEqualTo(robots);
  }

  @Test
  void configuredServicesHaveTheirOwnHold(WireMockRuntimeInfo w) {
    stubFor(get("/x").willReturn(aResponse().withStatus(502)));
    String base = "http://localhost:" + w.getHttpPort();
    PoliteHttp trusted = http(PAUSE, TrustedAuthorities.of(List.of(base)), CrawlPolicy.OFF, ServiceRegister.NONE);
    pause(trusted, uri(w, "/x"));
    fails(trusted, uri(w, "/x"));

    URI b = URI.create(base);
    ServiceRegister register = new ServiceRegister(List.of(new Service("TEST", "Test service", b,
        Set.of(Service.authority(b)), b.resolve("/"), Duration.ofMinutes(10), false)), 3, true, time,
        ServiceListener.NONE);
    PoliteHttp registered = http(PAUSE, TrustedAuthorities.NONE, CrawlPolicy.OFF, register);
    pause(registered, uri(w, "/x"));
    assertThatThrownBy(() -> registered.get(uri(w, "/x"), Map.of())).isInstanceOf(ServiceDown.class);
    time.sleep(Duration.ofMinutes(10));
    fails(registered, uri(w, "/x")); // its hold is over, and no pause of the site goes on
  }

  @Test
  void aPauseOfZeroNeverPauses(WireMockRuntimeInfo w) {
    stubFor(get("/a.pdf").willReturn(aResponse().withStatus(502)));
    PoliteHttp h = http(Duration.ZERO, TrustedAuthorities.NONE, CrawlPolicy.OFF, ServiceRegister.NONE);
    pause(h, uri(w, "/a.pdf"));
    fails(h, uri(w, "/a.pdf"));
  }

  /** ZOBODAT, 2026-12-25: the bot protection in front of the site answered, the site behind it did not. */
  @Test
  void anAnubisPageIsNoSignOfLife(WireMockRuntimeInfo w) throws Exception {
    try (var in = getClass().getResourceAsStream("/anubis/v1.29.0-challenge.html")) {
      stubFor(get("/page").willReturn(ok(new String(in.readAllBytes(), StandardCharsets.UTF_8))
          .withHeader("Content-Type", "text/html")));
    }
    stubFor(get("/a.pdf").willReturn(aResponse().withStatus(502)));
    fails(http, uri(w, "/a.pdf"));
    fails(http, uri(w, "/a.pdf"));
    time.sleep(SitePauses.SPAN);
    assertThatThrownBy(() -> http.get(uri(w, "/page"), Map.of())).isInstanceOf(ChallengeRefused.class);
    fails(http, uri(w, "/a.pdf"));
    assertThatThrownBy(() -> http.get(uri(w, "/a.pdf"), Map.of())).isInstanceOf(SitePaused.class);
    // as the test it decides nothing: the next request tests the site again
    time.sleep(PAUSE);
    assertThatThrownBy(() -> http.get(uri(w, "/page"), Map.of())).isInstanceOf(ChallengeRefused.class);
    int before = sent("/a.pdf");
    fails(http, uri(w, "/a.pdf"));
    assertThat(sent("/a.pdf")).isEqualTo(before + 1);
    assertThatThrownBy(() -> http.get(uri(w, "/a.pdf"), Map.of())).isInstanceOf(SitePaused.class);
  }

  // --- several calls at once ---------------------------------------------------------------------------------------

  static final URI SITE = URI.create("https://site.example/a.pdf");

  private void failed(SitePauses.Call c) {
    c.sent();
    c.head(502);
    c.close();
  }

  private SitePauses paused() {
    SitePauses p = new SitePauses(PAUSE, time);
    for (int i = 0; i < 3; i++) {
      SitePauses.Call c = p.call();
      c.to("site.example", SITE);
      failed(c);
      time.sleep(SitePauses.SPAN);
    }
    return p;
  }

  @Test
  void onlyOneCallTestsTheSite() {
    SitePauses p = paused();
    time.sleep(PAUSE);
    SitePauses.Call test = p.call();
    test.to("site.example", SITE);
    assertThat(test.testing()).isTrue();
    SitePauses.Call second = p.call();
    assertThatThrownBy(() -> second.to("site.example", SITE)).isInstanceOfSatisfying(SitePaused.class,
        e -> assertThat(e.nextTry()).isEqualTo(time.now.plus(SitePauses.TEST_WAIT)));
    second.close(); // its end is not the test's
    assertThatThrownBy(() -> p.call().to("site.example", SITE)).isInstanceOf(SitePaused.class);

    test.to("site.example", SITE); // asked again after the wait for its turn: still the test
    test.close(); // never sent: no outcome, and the next one tests
    SitePauses.Call third = p.call();
    third.to("site.example", SITE);
    assertThat(third.testing()).isTrue();
    third.sent();
    third.head(200);
    third.close();
    SitePauses.Call free = p.call();
    free.to("site.example", SITE);
    assertThat(free.testing()).isFalse();
  }

  @Test
  void aRequestSentBeforeThePauseNeitherProlongsItNorIsItsAnswerLost() {
    SitePauses p = new SitePauses(PAUSE, time);
    SitePauses.Call late = p.call();
    late.to("site.example", SITE);
    late.sent();
    SitePauses.Call good = p.call();
    good.to("site.example", SITE);
    good.sent();
    for (int i = 0; i < 3; i++) {
      SitePauses.Call c = p.call();
      c.to("site.example", SITE);
      failed(c);
      if (i < 2) time.sleep(SitePauses.SPAN);
    }
    Instant until = time.now.plus(PAUSE);
    time.sleep(Duration.ofMinutes(2));
    late.close(); // no answer: the pause stays as it was
    assertThatThrownBy(() -> p.call().to("site.example", SITE)).isInstanceOfSatisfying(SitePaused.class,
        e -> assertThat(e.nextTry()).isEqualTo(until));
    good.head(200);
    good.close();
    p.call().to("site.example", SITE); // the site is alive
  }
}

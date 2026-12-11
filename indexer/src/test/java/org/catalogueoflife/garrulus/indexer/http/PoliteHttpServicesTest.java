package org.catalogueoflife.garrulus.indexer.http;

import static com.github.tomakehurst.wiremock.client.WireMock.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.github.tomakehurst.wiremock.junit5.WireMockRuntimeInfo;
import com.github.tomakehurst.wiremock.junit5.WireMockTest;
import java.net.URI;
import java.net.http.HttpResponse;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.catalogueoflife.garrulus.indexer.TestHttpClients;
import org.catalogueoflife.garrulus.indexer.service.Service;
import org.catalogueoflife.garrulus.indexer.service.ServiceDown;
import org.catalogueoflife.garrulus.indexer.service.ServiceListener;
import org.catalogueoflife.garrulus.indexer.service.ServiceRegister;
import org.catalogueoflife.garrulus.store.net.PublicHost;
import org.junit.jupiter.api.Test;

/** PoliteHttp asks the {@link ServiceRegister} before a request and reports the outcome of its start authority. */
@WireMockTest
class PoliteHttpServicesTest {

  static final Duration HOLD = Duration.ofMinutes(10);

  /** The register's clock: moved by hand past a hold. */
  static final class MovingClock extends Clock {
    Instant now = Instant.parse("2026-12-11T08:00:00Z");

    @Override public ZoneId getZone() { return ZoneOffset.UTC; }
    @Override public Clock withZone(ZoneId z) { return this; }
    @Override public Instant instant() { return now; }
  }

  final MovingClock clock = new MovingClock();

  static Service service(String base, boolean unknownHostIsOutage) {
    URI b = URI.create(base);
    return new Service("TEST", "Test service", b, Set.of(Service.authority(b)), b.resolve("/"), HOLD,
        unknownHostIsOutage);
  }

  ServiceRegister register(String base) {
    return register(service(base, false));
  }

  ServiceRegister register(Service s) {
    return new ServiceRegister(List.of(s), 3, true, clock, ServiceListener.NONE);
  }

  /** Loopback trusted as in production's configured services; sleeps are skipped. */
  static PoliteHttp http(ServiceRegister services) {
    return new PoliteHttp(TestHttpClients.production(), Map.of(), PoliteHttp.userAgent(), Clock.systemUTC(), d -> { },
        PoliteHttp.DEFAULT_MAX_RESPONSE_BYTES, new PublicHost(PublicHost.DNS), PoliteHttp.LOOPBACK, CrawlPolicy.OFF,
        services);
  }

  static URI uri(WireMockRuntimeInfo w, String path) {
    return URI.create(w.getHttpBaseUrl() + path);
  }

  static String state(ServiceRegister r) {
    return r.state("TEST").state();
  }

  @Test
  void theRegisterIsExposed() {
    ServiceRegister r = register("http://localhost:1");
    assertThat(http(r).services()).isSameAs(r);
    assertThat(PoliteHttp.withDefaults(TestHttpClients.production()).services()).isSameAs(ServiceRegister.NONE);
  }

  @Test
  void aServiceAnswering503IsHeldDownAndTheNextRequestNeverArrives(WireMockRuntimeInfo w) {
    stubFor(get("/x").willReturn(aResponse().withStatus(503)));
    ServiceRegister r = register(w.getHttpBaseUrl());
    PoliteHttp http = http(r);
    for (int i = 0; i < 3; i++) {
      assertThatThrownBy(() -> http.get(uri(w, "/x"), Map.of()))
          .isExactlyInstanceOf(HttpProblem.class).hasMessageContaining("HTTP 503");
    }
    assertThat(state(r)).isEqualTo("DOWN");
    int sent = 3 * (PoliteHttp.THROTTLE_RETRIES + 1);
    verify(sent, getRequestedFor(urlEqualTo("/x")));
    assertThatThrownBy(() -> http.get(uri(w, "/x?api_key=secret"), Map.of()))
        .isInstanceOfSatisfying(ServiceDown.class, d -> {
          assertThat(d.serviceId()).isEqualTo("TEST");
          assertThat(d.nextTry()).isEqualTo(clock.now.plus(HOLD));
          assertThat(d.retryable()).isTrue();
          assertThat(d.getMessage()).doesNotContain("secret");
        });
    verify(sent, getRequestedFor(urlEqualTo("/x")));
    verify(0, getRequestedFor(urlPathEqualTo("/x")).withQueryParam("api_key", equalTo("secret")));
  }

  @Test
  void a404Or400KeepsItUp(WireMockRuntimeInfo w) {
    stubFor(get("/fail").willReturn(aResponse().withStatus(502)));
    stubFor(get("/missing").willReturn(aResponse().withStatus(404)));
    stubFor(get("/bad").willReturn(aResponse().withStatus(400)));
    ServiceRegister r = register(w.getHttpBaseUrl());
    PoliteHttp http = http(r);
    fail(http, w);
    fail(http, w);
    assertThat(http.get(uri(w, "/missing"), Map.of()).statusCode()).isEqualTo(404);
    assertThat(state(r)).isEqualTo("UP");
    fail(http, w);
    fail(http, w);
    assertThat(http.get(uri(w, "/bad"), Map.of()).statusCode()).isEqualTo(400);
    fail(http, w);
    fail(http, w);
    assertThat(state(r)).isEqualTo("UP"); // the answers reset the count every time
    fail(http, w);
    assertThat(state(r)).isEqualTo("DOWN");
  }

  static void fail(PoliteHttp http, WireMockRuntimeInfo w) {
    assertThatThrownBy(() -> http.get(uri(w, "/fail"), Map.of())).hasMessageContaining("HTTP 502");
  }

  @Test
  void a500NeverTakesAServiceDown(WireMockRuntimeInfo w) {
    // a bad name or a heavy query answered with 500 says nothing about the service being down
    stubFor(get("/heavy").willReturn(aResponse().withStatus(500)));
    ServiceRegister r = register(w.getHttpBaseUrl());
    PoliteHttp http = http(r);
    for (int i = 0; i < 4; i++) {
      assertThatThrownBy(() -> http.get(uri(w, "/heavy"), Map.of())).hasMessageContaining("HTTP 500");
    }
    assertThat(state(r)).isEqualTo("UP");
    for (int i = 0; i < 4; i++) {
      assertThat(http.getOnce(uri(w, "/heavy"), Map.of()).statusCode()).isEqualTo(500);
    }
    assertThat(state(r)).isEqualTo("UP");
  }

  @Test
  void a504CountsAFailureLikeA502Or503(WireMockRuntimeInfo w) {
    stubFor(get("/gw").willReturn(aResponse().withStatus(504)));
    ServiceRegister r = register(w.getHttpBaseUrl());
    PoliteHttp http = http(r);
    for (int i = 0; i < 3; i++) {
      assertThatThrownBy(() -> http.get(uri(w, "/gw"), Map.of())).hasMessageContaining("HTTP 504");
    }
    assertThat(state(r)).isEqualTo("DOWN");
    ServiceRegister once = register(w.getHttpBaseUrl());
    for (int i = 0; i < 3; i++) {
      assertThat(http(once).getOnce(uri(w, "/gw"), Map.of()).statusCode()).isEqualTo(504);
    }
    assertThat(state(once)).isEqualTo("DOWN");
  }

  @Test
  void aPassiveTestAnswered500EndsTheHold(WireMockRuntimeInfo w) {
    stubFor(get("/x").willReturn(aResponse().withStatus(502)));
    stubFor(get("/heavy").willReturn(aResponse().withStatus(500)));
    ServiceRegister r = register(w.getHttpBaseUrl());
    PoliteHttp http = http(r);
    for (int i = 0; i < 3; i++) {
      assertThatThrownBy(() -> http.get(uri(w, "/x"), Map.of())).hasMessageContaining("HTTP 502");
    }
    assertThat(state(r)).isEqualTo("DOWN");
    clock.now = clock.now.plus(HOLD);
    assertThatThrownBy(() -> http.get(uri(w, "/heavy"), Map.of())).isNotInstanceOf(ServiceDown.class)
        .hasMessageContaining("HTTP 500"); // the passive test: the service answered
    assertThat(state(r)).isEqualTo("UP");
  }

  @Test
  void a429AfterRetriesIsNoFailure(WireMockRuntimeInfo w) {
    stubFor(get("/busy").willReturn(aResponse().withStatus(429).withHeader("Retry-After", "1")));
    ServiceRegister r = register(w.getHttpBaseUrl());
    PoliteHttp http = http(r);
    for (int i = 0; i < 4; i++) {
      assertThatThrownBy(() -> http.get(uri(w, "/busy"), Map.of()))
          .isInstanceOfSatisfying(HttpProblem.class, p -> assertThat(p.status()).isEqualTo(429));
    }
    assertThat(state(r)).isEqualTo("UP");
    verify(4 * (PoliteHttp.THROTTLE_RETRIES + 1), getRequestedFor(urlEqualTo("/busy")));
  }

  @Test
  void aPassedDeadlineIsNoFailure(WireMockRuntimeInfo w) {
    // no head within the deadline
    stubFor(get("/slow").willReturn(ok("late").withFixedDelay(1500)));
    ServiceRegister r = register(w.getHttpBaseUrl());
    PoliteHttp http = http(r);
    for (int i = 0; i < 4; i++) {
      assertThatThrownBy(() -> http.get(uri(w, "/slow"), Map.of(), u -> false, 1_000_000, Duration.ofMillis(200)))
          .hasMessageContaining("deadline");
    }
    assertThat(state(r)).isEqualTo("UNKNOWN");
    verify(4, getRequestedFor(urlEqualTo("/slow")));
  }

  @Test
  void aBodyPastTheDeadlineAfterTheHeadIsAnAnswer(WireMockRuntimeInfo w) {
    // the head arrives, the body drips past the deadline (a large PDF): the service answered
    stubFor(get("/pdf").willReturn(ok("x".repeat(2000)).withChunkedDribbleDelay(20, 3000)));
    ServiceRegister r = register(w.getHttpBaseUrl());
    PoliteHttp http = http(r);
    for (int i = 0; i < 3; i++) {
      assertThatThrownBy(() -> http.get(uri(w, "/pdf"), Map.of(), u -> false, 1_000_000, Duration.ofMillis(500)))
          .hasMessageContaining("deadline");
    }
    assertThat(state(r)).isEqualTo("UP");
  }

  @Test
  void aBodyOverTheCapIsNoFailure(WireMockRuntimeInfo w) {
    stubFor(get("/big").willReturn(ok("x".repeat(5000))));
    ServiceRegister r = register(w.getHttpBaseUrl());
    PoliteHttp http = http(r);
    for (int i = 0; i < 4; i++) {
      assertThatThrownBy(() -> http.get(uri(w, "/big"), Map.of(), 100)).isInstanceOf(ResponseTooLarge.class);
    }
    assertThat(state(r)).isNotEqualTo("DOWN");
    verify(4, getRequestedFor(urlEqualTo("/big")));
  }

  @Test
  void aRedirectToAnotherHostThatFailsLeavesTheServiceUp(WireMockRuntimeInfo w) {
    // the service (localhost) sends the request to another host (the same server as 127.0.0.1), which fails
    stubFor(get("/landing").willReturn(aResponse().withStatus(302)
        .withHeader("Location", "http://127.0.0.1:" + w.getHttpPort() + "/elsewhere")));
    stubFor(get("/elsewhere").willReturn(aResponse().withStatus(503)));
    ServiceRegister r = register(w.getHttpBaseUrl());
    PoliteHttp http = http(r);
    for (int i = 0; i < 4; i++) {
      assertThatThrownBy(() -> http.get(uri(w, "/landing"), Map.of()))
          .isInstanceOfSatisfying(HttpProblem.class, p -> assertThat(p.status()).isEqualTo(503));
    }
    assertThat(state(r)).isEqualTo("UP"); // the service answered (302); the other host's failure is not its own
    verify(4 * (PoliteHttp.THROTTLE_RETRIES + 1), getRequestedFor(urlEqualTo("/landing")));
  }

  @Test
  void aHostOutsideTheRegisterIsNeverMarked(WireMockRuntimeInfo w) {
    stubFor(get("/x").willReturn(aResponse().withStatus(502)));
    ServiceRegister r = register("http://127.0.0.1:" + w.getHttpPort()); // localhost is another authority
    PoliteHttp http = http(r);
    for (int i = 0; i < 4; i++) {
      assertThatThrownBy(() -> http.get(uri(w, "/x"), Map.of())).hasMessageContaining("HTTP 502");
    }
    assertThat(state(r)).isEqualTo("UNKNOWN");
    verify(4 * (PoliteHttp.ERROR_BACKOFF.length + 1), getRequestedFor(urlEqualTo("/x")));
  }

  @Test
  void getOnceTakesPartToo(WireMockRuntimeInfo w) {
    stubFor(get("/x").willReturn(aResponse().withStatus(503)));
    stubFor(get("/ok").willReturn(ok("fine")));
    ServiceRegister r = register(w.getHttpBaseUrl());
    PoliteHttp http = http(r);
    assertThat(http.getOnce(uri(w, "/ok"), Map.of()).statusCode()).isEqualTo(200);
    assertThat(state(r)).isEqualTo("UP");
    for (int i = 0; i < 3; i++) {
      assertThat(http.getOnce(uri(w, "/x"), Map.of()).statusCode()).isEqualTo(503); // returned, one request each
    }
    assertThat(state(r)).isEqualTo("DOWN");
    assertThatThrownBy(() -> http.getOnce(uri(w, "/ok"), Map.of())).isInstanceOf(ServiceDown.class);
    verify(3, getRequestedFor(urlEqualTo("/x")));
    verify(1, getRequestedFor(urlEqualTo("/ok")));
  }

  @Test
  void aRefusedConnectionCountsAFailure() {
    // port 9 (discard) on loopback: nothing listens, the connection is refused
    ServiceRegister r = register("http://127.0.0.1:9");
    PoliteHttp http = http(r);
    for (int i = 0; i < 3; i++) {
      assertThatThrownBy(() -> http.get(URI.create("http://127.0.0.1:9/x"), Map.of()))
          .isExactlyInstanceOf(HttpProblem.class).hasMessageContaining("I/O failure");
    }
    assertThat(state(r)).isEqualTo("DOWN");
    assertThatThrownBy(() -> http.getOnce(URI.create("http://127.0.0.1:9/x"), Map.of()))
        .isInstanceOf(ServiceDown.class);
  }

  @Test
  void anUnknownHostCountsOnlyWhereThatIsAnOutage() {
    URI u = URI.create("http://nonexistent.invalid/x");
    ServiceRegister api = register(service("http://nonexistent.invalid", true));
    for (int i = 0; i < 3; i++) {
      assertThatThrownBy(() -> http(api).get(u, Map.of())).hasMessageContaining("Unknown host");
    }
    assertThat(state(api)).isEqualTo("DOWN");
    assertThatThrownBy(() -> http(api).get(u, Map.of())).isInstanceOf(ServiceDown.class);

    ServiceRegister local = register(service("http://nonexistent.invalid", false));
    for (int i = 0; i < 4; i++) {
      assertThatThrownBy(() -> http(local).getOnce(u, Map.of())).hasMessageContaining("Unknown host");
    }
    assertThat(state(local)).isEqualTo("UNKNOWN");
  }

  @Test
  void afterTheHoldOneRequestIsTheTestAndAnAnswerEndsTheHold(WireMockRuntimeInfo w) {
    stubFor(get("/x").inScenario("s").whenScenarioStateIs("Started")
        .willReturn(aResponse().withStatus(502)));
    stubFor(get("/x").inScenario("s").whenScenarioStateIs("back").willReturn(ok("fine")));
    ServiceRegister r = register(w.getHttpBaseUrl());
    PoliteHttp http = http(r);
    for (int i = 0; i < 3; i++) {
      assertThatThrownBy(() -> http.get(uri(w, "/x"), Map.of())).hasMessageContaining("HTTP 502");
    }
    assertThat(state(r)).isEqualTo("DOWN");
    setScenarioState("s", "back");
    clock.now = clock.now.plus(HOLD);
    assertThat(http.get(uri(w, "/x"), Map.of()).statusCode()).isEqualTo(200); // the passive test
    assertThat(state(r)).isEqualTo("UP");
    assertThat(http.get(uri(w, "/x"), Map.of()).statusCode()).isEqualTo(200);
  }

  @Test
  void aPassiveTestThatFailsStartsANewHold(WireMockRuntimeInfo w) {
    stubFor(get("/x").willReturn(aResponse().withStatus(502)));
    ServiceRegister r = register(w.getHttpBaseUrl());
    PoliteHttp http = http(r);
    for (int i = 0; i < 3; i++) {
      assertThatThrownBy(() -> http.get(uri(w, "/x"), Map.of())).hasMessageContaining("HTTP 502");
    }
    clock.now = clock.now.plus(HOLD);
    assertThatThrownBy(() -> http.get(uri(w, "/x"), Map.of())).hasMessageContaining("HTTP 502");
    assertThat(r.state("TEST").nextTry()).isEqualTo(clock.now.plus(HOLD));
    assertThatThrownBy(() -> http.get(uri(w, "/x"), Map.of())).isInstanceOf(ServiceDown.class);
  }

  @Test
  void aPassiveTestPastTheDeadlineAfterTheHeadIsAnAnswer(WireMockRuntimeInfo w) {
    // Review Focus 3: a slow file past the PDF deadline, while the passive test runs, is no failure
    stubFor(get("/x").willReturn(aResponse().withStatus(502)));
    stubFor(get("/pdf").willReturn(ok("x".repeat(2000)).withChunkedDribbleDelay(20, 3000)));
    ServiceRegister r = register(w.getHttpBaseUrl());
    PoliteHttp http = http(r);
    for (int i = 0; i < 3; i++) {
      assertThatThrownBy(() -> http.get(uri(w, "/x"), Map.of())).hasMessageContaining("HTTP 502");
    }
    clock.now = clock.now.plus(HOLD);
    assertThatThrownBy(() -> http.get(uri(w, "/pdf"), Map.of(), u -> false, 1_000_000, Duration.ofMillis(500)))
        .hasMessageContaining("deadline");
    assertThat(state(r)).isEqualTo("UP");
  }

  @Test
  void aPassiveTestPastTheDeadlineBeforeTheHeadStartsANewHold(WireMockRuntimeInfo w) {
    // no answer at all within the deadline: the test got no answer, the service is held again
    stubFor(get("/x").willReturn(aResponse().withStatus(502)));
    stubFor(get("/slow").willReturn(ok("late").withFixedDelay(1500)));
    ServiceRegister r = register(w.getHttpBaseUrl());
    PoliteHttp http = http(r);
    for (int i = 0; i < 3; i++) {
      assertThatThrownBy(() -> http.get(uri(w, "/x"), Map.of())).hasMessageContaining("HTTP 502");
    }
    clock.now = clock.now.plus(HOLD);
    assertThatThrownBy(() -> http.get(uri(w, "/slow"), Map.of(), u -> false, 1_000_000, Duration.ofMillis(200)))
        .isNotInstanceOf(ServiceDown.class).hasMessageContaining("deadline");
    assertThat(state(r)).isEqualTo("DOWN");
    assertThat(r.state("TEST").nextTry()).isEqualTo(clock.now.plus(HOLD));
    assertThatThrownBy(() -> http.get(uri(w, "/x"), Map.of())).isInstanceOf(ServiceDown.class);
    verify(1, getRequestedFor(urlEqualTo("/slow")));
  }

  @Test
  void aRefusedHostIsNoOutcome(WireMockRuntimeInfo w) {
    // a refused hop is no outcome, and the permit is closed: the register stays usable
    stubFor(get("/x").willReturn(ok("fine")));
    ServiceRegister r = register(w.getHttpBaseUrl());
    PoliteHttp http = http(r);
    assertThatThrownBy(() -> http.get(uri(w, "/x"), Map.of(), u -> true, 1000)).isInstanceOf(HostRefused.class);
    assertThat(state(r)).isEqualTo("UNKNOWN");
    assertThat(http.get(uri(w, "/x"), Map.of()).statusCode()).isEqualTo(200);
    assertThat(state(r)).isEqualTo("UP");
  }

  @Test
  void aResponseIsReturnedAsBefore(WireMockRuntimeInfo w) {
    stubFor(get("/x").willReturn(ok("fine")));
    HttpResponse<byte[]> resp = http(register(w.getHttpBaseUrl())).get(uri(w, "/x"), Map.of());
    assertThat(new String(resp.body())).isEqualTo("fine");
  }
}

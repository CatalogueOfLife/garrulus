package org.catalogueoflife.garrulus.indexer.service;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.stubFor;
import static org.assertj.core.api.Assertions.assertThat;

import com.github.tomakehurst.wiremock.junit5.WireMockRuntimeInfo;
import com.github.tomakehurst.wiremock.junit5.WireMockTest;
import java.net.URI;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import org.catalogueoflife.garrulus.indexer.AbstractPostgresIT;
import org.catalogueoflife.garrulus.indexer.http.PoliteHttp;
import org.catalogueoflife.garrulus.store.service.ServiceStatusMapper;
import org.catalogueoflife.garrulus.store.service.ServiceStatusRow;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

/** "Test now": a requested test is sent to WireMock, the register and the table get the outcome. */
@WireMockTest
class ServiceTestPollerIT extends AbstractPostgresIT {

  @Autowired ServiceStatusMapper mapper;
  @Autowired ServiceRegister appRegister;
  @Autowired PoliteHttp http;
  @Autowired Clock clock;
  @Autowired JdbcTemplate jdbc;

  @BeforeEach
  void clean() {
    jdbc.update("DELETE FROM service_status WHERE id LIKE 'T7-%'");
  }

  /** The IT database is shared: the application's own services are registered again for the tests that follow. */
  @AfterEach
  void restoreAppServices() {
    jdbc.update("DELETE FROM service_status WHERE id LIKE 'T7-%'");
    ServiceConfig.start(appRegister.services(), 3, true, clock, ServiceListener.NONE, mapper);
  }

  Service service(WireMockRuntimeInfo w, String id, String path) {
    URI base = URI.create(w.getHttpBaseUrl());
    return new Service(id, "Test " + id, base, Set.of(Service.authority(base)), URI.create(w.getHttpBaseUrl() + path),
        Duration.ofMinutes(10), false);
  }

  /** A second service on the same WireMock under another authority (127.0.0.1): authorities are unique. */
  Service other(WireMockRuntimeInfo w, String id, String path) {
    URI base = URI.create("http://127.0.0.1:" + w.getHttpPort());
    return new Service(id, "Test " + id, base, Set.of(Service.authority(base)), URI.create(base + path),
        Duration.ofMinutes(10), false);
  }

  ServiceRegister start(Service... services) {
    return ServiceConfig.start(List.of(services), 3, true, clock, new ServiceStatusWriter(mapper), mapper);
  }

  ServiceTestPoller poller(ServiceRegister r) {
    return new ServiceTestPoller(mapper, r, http, clock);
  }

  @Test
  void aRequestedTestOfAnUpServiceStoresItsResult(WireMockRuntimeInfo w) {
    stubFor(get("/up").willReturn(aResponse().withStatus(200)));
    ServiceRegister r = start(service(w, "T7-UP", "/up"));
    mapper.requestTest("T7-UP");
    assertThat(mapper.get("T7-UP").testRequestedAt()).isNotNull();

    poller(r).poll();

    ServiceStatusRow row = mapper.get("T7-UP");
    assertThat(row.testResult()).startsWith("up: HTTP 200 in ");
    assertThat(row.testRequestedAt()).isNull();
    assertThat(row.testedAt()).isNotNull();
    assertThat(row.state()).isEqualTo("UP");
  }

  @Test
  void aPassingTestEndsAHoldAtOnce(WireMockRuntimeInfo w) {
    stubFor(get("/gone").willReturn(aResponse().withStatus(404)));
    ServiceRegister r = start(service(w, "T7-HELD", "/gone"));
    r.restore("T7-HELD", Instant.now().minusSeconds(60), Instant.now().plus(Duration.ofMinutes(10)), "HTTP 503");
    mapper.transition("T7-HELD", "DOWN", Instant.now().minusSeconds(60), Instant.now().minusSeconds(60), "HTTP 503",
        Instant.now().plus(Duration.ofMinutes(10)));
    mapper.requestTest("T7-HELD");

    poller(r).poll();

    assertThat(r.state("T7-HELD").state()).isEqualTo("UP");
    ServiceStatusRow row = mapper.get("T7-HELD");
    assertThat(row.state()).isEqualTo("UP");
    assertThat(row.nextTry()).isNull();
    assertThat(row.testResult()).startsWith("up: HTTP 404 in ");
  }

  @Test
  void aFailingTestHoldsItDown(WireMockRuntimeInfo w) {
    stubFor(get("/bad").willReturn(aResponse().withStatus(503)));
    ServiceRegister r = start(service(w, "T7-BAD", "/bad"));
    mapper.requestTest("T7-BAD");

    poller(r).poll();

    ServiceStatusRow row = mapper.get("T7-BAD");
    assertThat(row.testResult()).startsWith("down: HTTP 503");
    assertThat(row.testRequestedAt()).isNull();
    assertThat(row.state()).isEqualTo("DOWN");
    assertThat(row.nextTry()).isAfter(Instant.now().plus(Duration.ofMinutes(5)));
    assertThat(r.state("T7-BAD").state()).isEqualTo("DOWN");
  }

  @Test
  void aTooManyRequestsAnswerLeavesTheStateAsItIs(WireMockRuntimeInfo w) {
    // a 429 says Garrulus asked too much, nothing about the service: neither a pass nor a failure
    stubFor(get("/slow").willReturn(aResponse().withStatus(429)));
    ServiceRegister r = start(service(w, "T7-429", "/slow"), other(w, "T7-429H", "/slow"));
    Instant since = Instant.now().minusSeconds(60);
    Instant next = Instant.now().plus(Duration.ofMinutes(10));
    r.restore("T7-429H", since, next, "HTTP 503");
    mapper.transition("T7-429H", "DOWN", since, since, "HTTP 503", next);
    mapper.requestTest("T7-429");
    mapper.requestTest("T7-429H");

    poller(r).poll();

    ServiceStatusRow row = mapper.get("T7-429");
    assertThat(row.testResult()).isEqualTo("throttled: HTTP 429");
    assertThat(row.testRequestedAt()).isNull();
    assertThat(row.testedAt()).isNotNull();
    assertThat(r.state("T7-429").state()).isEqualTo("UNKNOWN");
    ServiceStatusRow held = mapper.get("T7-429H");
    assertThat(held.testResult()).isEqualTo("throttled: HTTP 429");
    assertThat(held.testRequestedAt()).isNull();
    assertThat(held.state()).isEqualTo("DOWN");
    assertThat(r.state("T7-429H").state()).isEqualTo("DOWN");
    assertThat(r.state("T7-429H").nextTry()).isEqualTo(next);
  }

  @Test
  void a500IsAPassOnlyAGatewayErrorFails(WireMockRuntimeInfo w) {
    stubFor(get("/err").willReturn(aResponse().withStatus(500)));
    stubFor(get("/gw").willReturn(aResponse().withStatus(504)));
    ServiceRegister r = start(service(w, "T7-500", "/err"), other(w, "T7-504", "/gw"));
    r.restore("T7-500", Instant.now().minusSeconds(60), Instant.now().plus(Duration.ofMinutes(10)), "HTTP 503");
    mapper.requestTest("T7-500");
    mapper.requestTest("T7-504");

    poller(r).poll();

    assertThat(mapper.get("T7-500").testResult()).startsWith("up: HTTP 500 in ");
    assertThat(r.state("T7-500").state()).isEqualTo("UP");
    assertThat(mapper.get("T7-504").testResult()).isEqualTo("down: HTTP 504");
    assertThat(r.state("T7-504").state()).isEqualTo("DOWN");
  }

  @Test
  void aServiceThatDoesNotAnswerIsDownWithAReason() throws Exception {
    int port;
    try (java.net.ServerSocket ss = new java.net.ServerSocket(0)) {
      port = ss.getLocalPort(); // free now: nothing listens once it is closed
    }
    URI base = URI.create("http://127.0.0.1:" + port);
    Service s = new Service("T7-REFUSED", "Refused", base, Set.of(Service.authority(base)), base,
        Duration.ofMinutes(10), false);
    ServiceRegister r = start(s);
    mapper.requestTest("T7-REFUSED");

    poller(r).poll();

    ServiceStatusRow row = mapper.get("T7-REFUSED");
    assertThat(row.testResult()).startsWith("down: ");
    assertThat(row.testRequestedAt()).isNull();
    assertThat(row.state()).isEqualTo("DOWN");
  }

  @Test
  void aBodyThatStallsPastTheDeadlineIsAFailure(WireMockRuntimeInfo w) {
    stubFor(get("/stall").willReturn(aResponse().withStatus(200).withBody("0123456789")
        .withChunkedDribbleDelay(5, 6000)));
    ServiceRegister r = start(service(w, "T7-STALL", "/stall"));
    mapper.requestTest("T7-STALL");
    ServiceTestPoller p = new ServiceTestPoller(mapper, r, http, clock, java.net.http.HttpClient.newBuilder()
        .followRedirects(java.net.http.HttpClient.Redirect.NEVER).build(), Duration.ofSeconds(1));

    long start = System.nanoTime();
    p.poll();
    long ms = (System.nanoTime() - start) / 1_000_000L;

    assertThat(ms).isLessThan(4000);
    ServiceStatusRow row = mapper.get("T7-STALL");
    assertThat(row.testResult()).isEqualTo("down: no answer within 1 s");
    assertThat(row.testRequestedAt()).isNull();
    assertThat(row.state()).isEqualTo("DOWN");
  }

  @Test
  void aTestThatThrowsIsClearedWithTheError(WireMockRuntimeInfo w) {
    ServiceRegister r = start(service(w, "T7-THROWS", "/up"));
    mapper.requestTest("T7-THROWS");
    PoliteHttp broken = new PoliteHttp(java.net.http.HttpClient.newHttpClient(), java.util.Map.of(),
        PoliteHttp.userAgent(), clock, d -> { }) {
      @Override
      public void space(String host) {
        throw new IllegalStateException("limiter broke for " + host + "?api_key=secret");
      }
    };

    new ServiceTestPoller(mapper, r, broken, clock).poll();

    ServiceStatusRow row = mapper.get("T7-THROWS");
    assertThat(row.testRequestedAt()).isNull();
    assertThat(row.testResult()).startsWith("error: limiter broke for ").doesNotContain("secret");
  }

  @Test
  void aRequestForAnIdNotInTheRegisterIsClearedWithAResult(WireMockRuntimeInfo w) {
    ServiceRegister r = start(service(w, "T7-IN", "/up"));
    mapper.register("T7-GONE", "Gone", "http://127.0.0.1:9", 600); // a row the poller's register does not have
    mapper.requestTest("T7-GONE");

    poller(r).poll();

    ServiceStatusRow row = mapper.get("T7-GONE");
    assertThat(row.testResult()).isEqualTo("not in the register");
    assertThat(row.testRequestedAt()).isNull();
    assertThat(row.testedAt()).isNotNull();
  }
}

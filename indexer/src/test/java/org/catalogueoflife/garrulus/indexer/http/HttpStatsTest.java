package org.catalogueoflife.garrulus.indexer.http;

import static com.github.tomakehurst.wiremock.client.WireMock.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.github.tomakehurst.wiremock.junit5.WireMockRuntimeInfo;
import com.github.tomakehurst.wiremock.junit5.WireMockTest;
import java.net.URI;
import java.time.Clock;
import java.time.Duration;
import java.util.Map;
import org.catalogueoflife.garrulus.indexer.TestHttpClients;
import org.catalogueoflife.garrulus.store.net.PublicHost;
import org.junit.jupiter.api.Test;

@WireMockTest
class HttpStatsTest {

  @Test
  void countsRequestsRetriesAndAnswersPerHost(WireMockRuntimeInfo w) {
    PoliteHttp http = new PoliteHttp(TestHttpClients.production(), Map.of("localhost", Duration.ZERO),
        PoliteHttp.userAgent(), Clock.systemUTC(), d -> { });
    stubFor(get("/ok").willReturn(ok("x")));
    stubFor(get("/gone").willReturn(aResponse().withStatus(404)));
    stubFor(get("/busy").inScenario("s").whenScenarioStateIs(com.github.tomakehurst.wiremock.stubbing.Scenario.STARTED)
        .willReturn(aResponse().withStatus(503)).willSetStateTo("after"));
    stubFor(get("/busy").inScenario("s").whenScenarioStateIs("after").willReturn(ok("y")));

    http.get(URI.create(w.getHttpBaseUrl() + "/ok"), Map.of());
    http.get(URI.create(w.getHttpBaseUrl() + "/gone"), Map.of());
    http.get(URI.create(w.getHttpBaseUrl() + "/busy"), Map.of());

    String s = http.stats().drain(10);
    assertThat(s).contains("host localhost: 4 requests").contains("1 retries").contains("2 ok, 1 4xx, 1 5xx, 0 io");
    assertThat(http.stats().drain(10)).isEmpty(); // drained
  }

  @Test
  void failFastIsCountedPerHost() {
    HttpStats stats = new HttpStats();
    stats.failedFast("api.crossref.org");
    stats.failedFast("api.crossref.org");
    stats.failedFast("www.ebi.ac.uk");
    var rows = stats.snapshot();
    assertThat(rows).filteredOn(r -> r.key().equals("api.crossref.org")).singleElement().satisfies(r -> {
      assertThat(r.failFast()).isEqualTo(2);
      assertThat(r.calls()).isZero(); // refused at once: no request was let through
    });
    assertThat(rows).filteredOn(r -> r.key().equals("www.ebi.ac.uk")).singleElement()
        .satisfies(r -> assertThat(r.failFast()).isEqualTo(1));
    stats.failedFast("api.crossref.org");
    assertThat(stats.drain(10)).contains("host api.crossref.org: 0 requests").contains("1 stopped");
  }

  @Test
  void aHeldServiceRefusalIsCountedByPoliteHttp(WireMockRuntimeInfo w) {
    java.net.URI base = URI.create(w.getHttpBaseUrl());
    org.catalogueoflife.garrulus.indexer.service.Service s = new org.catalogueoflife.garrulus.indexer.service.Service(
        "T7", "Test", base, java.util.Set.of(org.catalogueoflife.garrulus.indexer.service.Service.authority(base)), base,
        Duration.ofMinutes(10), false);
    var register = new org.catalogueoflife.garrulus.indexer.service.ServiceRegister(java.util.List.of(s), 1, true,
        Clock.systemUTC(), org.catalogueoflife.garrulus.indexer.service.ServiceListener.NONE);
    register.tested("T7", false, "down");
    PoliteHttp http = new PoliteHttp(TestHttpClients.production(), Map.of("localhost", Duration.ZERO),
        PoliteHttp.userAgent(), Clock.systemUTC(), d -> { }, 1_000_000L, new PublicHost(PublicHost.DNS),
        TrustedAuthorities.NONE, CrawlPolicy.OFF, register);
    assertThatThrownBy(() -> http.get(URI.create(w.getHttpBaseUrl() + "/x"), Map.of()))
        .isInstanceOf(org.catalogueoflife.garrulus.indexer.service.ServiceDown.class);
    assertThat(http.stats().drain(10)).contains("host localhost: 0 requests").contains("1 stopped");
  }

  @Test
  void stepsAreSummedByName() {
    HttpStats stats = new HttpStats();
    stats.step("route EUROPEPMC", true, 2_000_000_000L);
    stats.step("route EUROPEPMC", false, 1_000_000_000L);
    stats.step("route PENSOFT", true, 10_000_000L);
    String s = stats.drain(10);
    assertThat(s).contains("step route EUROPEPMC: 2 calls, 1 hits, 3s (avg 1500ms)");
    assertThat(s.indexOf("EUROPEPMC")).isLessThan(s.indexOf("PENSOFT")); // most time first
  }

  @Test
  void theLimiterReportsItsWait() {
    long[] now = {0};
    Clock clock = new Clock() {
      @Override public java.time.ZoneId getZone() { return java.time.ZoneOffset.UTC; }
      @Override public Clock withZone(java.time.ZoneId z) { return this; }
      @Override public java.time.Instant instant() { return java.time.Instant.ofEpochMilli(now[0]); }
    };
    HostLimiter l = new HostLimiter(Duration.ofSeconds(1), clock, d -> { });
    assertThat(l.acquire()).isZero();
    assertThat(l.acquire()).isEqualTo(Duration.ofSeconds(1));
  }
}

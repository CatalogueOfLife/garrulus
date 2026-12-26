package org.catalogueoflife.garrulus.indexer.http;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.stubFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static com.github.tomakehurst.wiremock.client.WireMock.verify;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.github.tomakehurst.wiremock.junit5.WireMockRuntimeInfo;
import com.github.tomakehurst.wiremock.junit5.WireMockTest;
import java.net.URI;
import java.time.Clock;
import java.time.Duration;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import org.catalogueoflife.garrulus.indexer.TestHttpClients;
import org.catalogueoflife.garrulus.store.net.PublicHost;
import org.junit.jupiter.api.Test;

@WireMockTest
class TdmRepTest {

  private static final PublicHost SITES = new PublicHost(PublicHost.DNS, Set.of("127.0.0.1", "localhost"));

  private static TdmRep tdm(Duration timeout) {
    PoliteHttp http = new PoliteHttp(TestHttpClients.production(), Map.of(), PoliteHttp.userAgent(), Clock.systemUTC(),
        d -> { }, PoliteHttp.DEFAULT_MAX_RESPONSE_BYTES, SITES, TrustedAuthorities.NONE,
        new CrawlPolicy(new CrawlPolicyTest.MemoryHosts(), Clock.systemUTC(), Duration.ZERO, Map.of()));
    return new TdmRep(http, null, Clock.systemUTC(), timeout);
  }

  @Test
  void aStalledFileIsAnOutageWithinTheDeadlineAndNeverHoldsTheOriginLock(WireMockRuntimeInfo w) throws Exception {
    stubFor(get(urlEqualTo(TdmRep.PATH)).willReturn(aResponse().withHeader("Content-Type", "application/json")
        .withBody("[{\"location\":\"/*\",\"tdm-reservation\":0}]").withChunkedDribbleDelay(10, 30_000)));
    TdmRep tdm = tdm(Duration.ofSeconds(1));
    URI page = URI.create(w.getHttpBaseUrl() + "/a.pdf");
    long t0 = System.nanoTime();

    // two workers ask the same origin at once: both end, neither waits for good on the other's lock
    CompletableFuture<Throwable> one = CompletableFuture.supplyAsync(() -> thrown(tdm, page));
    CompletableFuture<Throwable> two = CompletableFuture.supplyAsync(() -> thrown(tdm, page));
    Throwable a = one.get(20, TimeUnit.SECONDS);
    Throwable b = two.get(20, TimeUnit.SECONDS);

    assertThat(Duration.ofNanos(System.nanoTime() - t0)).isLessThan(Duration.ofSeconds(15));
    assertThat(a).isInstanceOf(HttpProblem.class);
    assertThat(((HttpProblem) a).retryable()).isTrue(); // an outage of the candidate, not a reservation
    assertThat(b).isInstanceOf(HttpProblem.class);
    assertThat(((HttpProblem) b).retryable()).isTrue();
    // and the lock is free for a later caller (the outage is remembered, so it answers at once)
    assertThatThrownBy(() -> tdm.reserved(page)).isInstanceOf(HttpProblem.class);
  }

  @Test
  void aPausedSiteIsAskedForItsFileOnceThePauseIsOver(WireMockRuntimeInfo w) {
    stubFor(get(urlEqualTo("/down.pdf")).willReturn(aResponse().withStatus(502)));
    stubFor(get(urlEqualTo(TdmRep.PATH)).willReturn(aResponse().withHeader("Content-Type", "application/json")
        .withBody("[{\"location\":\"/*\",\"tdm-reservation\":1}]")));
    PoliteHttpTest.FakeTime time = new PoliteHttpTest.FakeTime();
    PoliteHttp http = new PoliteHttp(TestHttpClients.production(), Map.of(), PoliteHttp.userAgent(), time, time::sleep,
        PoliteHttp.DEFAULT_MAX_RESPONSE_BYTES, SITES, TrustedAuthorities.NONE, CrawlPolicy.OFF,
        org.catalogueoflife.garrulus.indexer.service.ServiceRegister.NONE, Map.of(),
        org.catalogueoflife.garrulus.indexer.http.challenge.Challenges.NONE, u -> false,
        PoliteHttp.DEFAULT_RESPONSE_TIMEOUT, Duration.ofMinutes(30));
    TdmRep tdm = new TdmRep(http, null, time, Duration.ofSeconds(10));
    URI page = URI.create(w.getHttpBaseUrl() + "/a.pdf");
    for (int i = 0; i < 3; i++) {
      assertThatThrownBy(() -> http.get(URI.create(w.getHttpBaseUrl() + "/down.pdf"), Map.of()))
          .hasMessageContaining("HTTP 502");
      if (i < 2) time.sleep(SitePauses.SPAN);
    }
    assertThatThrownBy(() -> tdm.reserved(page)).isInstanceOf(SitePaused.class);
    verify(0, getRequestedFor(urlEqualTo(TdmRep.PATH)));
    time.sleep(Duration.ofMinutes(30));
    assertThat(tdm.reserved(page)).isTrue(); // the refusal was not kept for an hour, as an outage of the file is
  }

  private static Throwable thrown(TdmRep tdm, URI page) {
    try {
      tdm.reserved(page);
      return new AssertionError("no outage");
    } catch (RuntimeException e) {
      return e;
    }
  }

  private static boolean reserved(String json, String url) {
    TdmRep.Rules r = TdmRep.Rules.parse(json);
    return r != null && r.reserved(URI.create(url));
  }

  @Test
  void theFirstMatchingRuleDecides() {
    String json = "[{\"location\":\"/open/*\",\"tdm-reservation\":0},{\"location\":\"/*\",\"tdm-reservation\":1}]";
    assertThat(reserved(json, "https://a.example/open/x.pdf")).isFalse();
    assertThat(reserved(json, "https://a.example/closed/x.pdf")).isTrue();
    assertThat(reserved(json, "https://a.example/")).isTrue();
  }

  @Test
  void patternsArePrefixesWithWildcardsAndAnEndAnchor() {
    String json = "[{\"location\":\"/files/*.pdf$\",\"tdm-reservation\":1},"
        + "{\"location\":\"/docs/\",\"tdm-reservation\":1},{\"location\":\"/exact$\",\"tdm-reservation\":1}]";
    assertThat(reserved(json, "https://a.example/files/x/y.pdf")).isTrue();
    assertThat(reserved(json, "https://a.example/files/x.pdf?download=1")).isFalse(); // the query is part of it
    assertThat(reserved(json, "https://a.example/files/x.html")).isFalse();
    assertThat(reserved(json, "https://a.example/docs/a/b")).isTrue();
    assertThat(reserved(json, "https://a.example/Docs/a")).isFalse(); // case-sensitive
    assertThat(reserved(json, "https://a.example/exact")).isTrue();
    assertThat(reserved(json, "https://a.example/exactly")).isFalse();
    assertThat(reserved(json, "https://a.example/docs%2Fa")).isTrue(); // percent-encoded characters decoded
  }

  @Test
  void unsetAndBrokenRulesReserveNothing() {
    assertThat(reserved("[{\"location\":\"/*\",\"tdm-reservation\":2}]", "https://a.example/x")).isFalse();
    assertThat(reserved("[{\"location\":\"/*\",\"tdm-reservation\":\"1\"}]", "https://a.example/x")).isTrue();
    assertThat(reserved("[{\"tdm-reservation\":1}]", "https://a.example/x")).isFalse();
    assertThat(reserved("[]", "https://a.example/x")).isFalse();
    assertThat(TdmRep.Rules.parse("{\"location\":\"/*\"}")).isNull();
    assertThat(TdmRep.Rules.parse("not json")).isNull();
    assertThat(TdmRep.Rules.parse("")).isNull();
  }

  @Test
  void siteWideOnlyWhenTheFirstRuleReservesEverything() {
    assertThat(TdmRep.Rules.parse("[{\"location\":\"/*\",\"tdm-reservation\":1}]").siteWide()).isTrue();
    assertThat(TdmRep.Rules.parse("[{\"location\":\"/\",\"tdm-reservation\":1}]").siteWide()).isTrue();
    assertThat(TdmRep.Rules.parse("[{\"location\":\"*\",\"tdm-reservation\":1}]").siteWide()).isTrue();
    assertThat(TdmRep.Rules.parse("[{\"location\":\"/a/\",\"tdm-reservation\":0},"
        + "{\"location\":\"/*\",\"tdm-reservation\":1}]").siteWide()).isFalse();
    assertThat(TdmRep.Rules.parse("[{\"location\":\"/*\",\"tdm-reservation\":0}]").siteWide()).isFalse();
    assertThat(TdmRep.Rules.parse("[{\"location\":\"/$\",\"tdm-reservation\":1}]").siteWide()).isFalse();
  }
}

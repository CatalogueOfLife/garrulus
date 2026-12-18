package org.catalogueoflife.garrulus.indexer.http;

import static com.github.tomakehurst.wiremock.client.WireMock.*;
import static org.junit.jupiter.api.Assertions.*;

import com.github.tomakehurst.wiremock.junit5.WireMockRuntimeInfo;
import com.github.tomakehurst.wiremock.junit5.WireMockTest;
import java.net.URI;
import java.time.Clock;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;
import org.catalogueoflife.garrulus.indexer.TestHttpClients;
import org.junit.jupiter.api.Test;

/**
 * One request in flight per host key. WireMock only: the zobodat host names are checked on the limiter keys, the
 * requests go to the loopback names, which {@link PoliteHttp} spaces by zero and (here) limits to one in flight.
 */
@WireMockTest
class PoliteHttpInFlightIT {

  private static final long DELAY_MS = 2000;

  private PoliteHttp http(Map<String, Integer> maxInFlight) {
    return new PoliteHttp(TestHttpClients.production(), Map.of(), PoliteHttp.userAgent(), Clock.systemUTC(),
        d -> Thread.sleep(d), PoliteHttp.DEFAULT_MAX_RESPONSE_BYTES, new org.catalogueoflife.garrulus.store.net.PublicHost(
            org.catalogueoflife.garrulus.store.net.PublicHost.DNS), PoliteHttp.LOOPBACK,
        CrawlPolicy.OFF, org.catalogueoflife.garrulus.indexer.service.ServiceRegister.NONE, maxInFlight);
  }

  private void stubSlow() {
    stubFor(get("/slow").willReturn(ok("x").withFixedDelay((int) DELAY_MS)));
  }

  /** The span (ms since the first start) between the earliest and latest request start WireMock saw. */
  private long startSpreadMs() {
    var events = findAll(getRequestedFor(urlEqualTo("/slow")));
    assertEquals(2, events.size());
    long min = Long.MAX_VALUE;
    long max = Long.MIN_VALUE;
    for (var e : events) {
      long t = e.getLoggedDate().getTime();
      min = Math.min(min, t);
      max = Math.max(max, t);
    }
    return max - min;
  }

  private void twoParallel(PoliteHttp h, WireMockRuntimeInfo w) throws Exception {
    URI u = URI.create(w.getHttpBaseUrl() + "/slow");
    ExecutorService ex = Executors.newFixedThreadPool(2);
    try {
      CountDownLatch go = new CountDownLatch(1);
      List<Future<Integer>> fs = List.of(
          ex.submit(() -> { go.await(); return h.get(u, Map.of()).statusCode(); }),
          ex.submit(() -> { go.await(); return h.get(u, Map.of()).statusCode(); }));
      go.countDown();
      for (Future<Integer> f : fs) assertEquals(200, f.get());
    } finally {
      ex.shutdownNow();
    }
  }

  @Test
  void noOverlapOnLimitedHost(WireMockRuntimeInfo w) throws Exception {
    stubSlow();
    twoParallel(http(Map.of("localhost", 1)), w);
    // the second request starts only after the first answered (the delay), not at once
    assertTrue(startSpreadMs() >= DELAY_MS - 100, "start spread " + startSpreadMs());
  }

  @Test
  void unlimitedHostOverlaps(WireMockRuntimeInfo w) throws Exception {
    stubSlow();
    twoParallel(http(Map.of()), w);
    assertTrue(startSpreadMs() < DELAY_MS / 2, "start spread " + startSpreadMs());
  }

  @Test
  void subdomainsShareKey() {
    PoliteHttp h = http(Map.of("zobodat.at", 1));
    assertEquals("zobodat.at", PoliteHttp.keyFor(null, "www.zobodat.at"));
    assertEquals("zobodat.at", PoliteHttp.keyFor("oai", "zobodat.at"));
    assertEquals("zobodat.at", PoliteHttp.keyFor(PoliteHttp.PENSOFT_CHANNEL, "ZOBODAT.AT"));
    assertSame(h.limiterFor("www.zobodat.at"), h.limiterFor("zobodat.at"));
    assertSame(h.limiterFor("www.zobodat.at"), h.limiterFor("oai", "zobodat.at"));
    assertTrue(h.limiterFor("zobodat.at").limited());
    assertNotSame(h.limiterFor("zobodat.at"), h.limiterFor("notzobodat.at"));
    assertEquals("notzobodat.at", PoliteHttp.keyFor(null, "notzobodat.at"));
    assertFalse(http(Map.of()).limiterFor("zobodat.at").limited());
  }

  @Test
  void busyThrowsHostBusy(WireMockRuntimeInfo w) throws Exception {
    stubSlow();
    PoliteHttp h = http(Map.of("localhost", 1));
    URI u = URI.create(w.getHttpBaseUrl() + "/slow");
    ExecutorService ex = Executors.newSingleThreadExecutor();
    try {
      Future<Integer> first = ex.submit(() -> h.get(u, Map.of()).statusCode());
      Thread.sleep(500); // the first is in flight
      HostBusy busy = assertThrows(HostBusy.class, () -> h.get(u, Map.of(), null, Duration.ofMillis(200)));
      assertEquals(u, busy.uri());
      assertEquals(200, first.get());
      // the slot is free again after the first finished
      assertEquals(200, h.get(u, Map.of(), null, Duration.ofSeconds(5)).statusCode());
      assertEquals(2, findAll(getRequestedFor(urlEqualTo("/slow"))).size()); // the busy one was never sent
    } finally {
      ex.shutdownNow();
    }
  }

  @Test
  void slotIsReleasedWhenTheRequestFails(WireMockRuntimeInfo w) {
    stubFor(get("/gone").willReturn(aResponse().withStatus(404)));
    stubFor(get("/reset").willReturn(aResponse().withFault(com.github.tomakehurst.wiremock.http.Fault.CONNECTION_RESET_BY_PEER)));
    PoliteHttp h = http(Map.of("localhost", 1));
    assertEquals(404, h.getOnce(URI.create(w.getHttpBaseUrl() + "/gone"), Map.of()).statusCode());
    assertThrows(HttpProblem.class, () -> h.getOnce(URI.create(w.getHttpBaseUrl() + "/reset"), Map.of()));
    HostLimiter.Slot s = assertDoesNotThrow(
        () -> h.limiterFor("localhost").tryEnter(Duration.ofMillis(200)), "slot leaked");
    assertNotNull(s, "slot leaked");
    s.close();
  }
}

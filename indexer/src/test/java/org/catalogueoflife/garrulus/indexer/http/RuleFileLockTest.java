package org.catalogueoflife.garrulus.indexer.http;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.ok;
import static com.github.tomakehurst.wiremock.client.WireMock.stubFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static com.github.tomakehurst.wiremock.client.WireMock.verify;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.github.tomakehurst.wiremock.junit5.WireMockRuntimeInfo;
import com.github.tomakehurst.wiremock.junit5.WireMockTest;
import java.net.URI;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.function.Predicate;
import java.util.function.Supplier;
import org.catalogueoflife.garrulus.indexer.TestHttpClients;
import org.catalogueoflife.garrulus.store.net.PublicHost;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** Several workers and one site's two rule files, robots.txt and the TDMRep file, each read under a lock of its own. */
@WireMockTest
class RuleFileLockTest {

  private static final PublicHost SITES = new PublicHost(PublicHost.DNS, Set.of("127.0.0.1", "localhost"));
  private static final Duration SLOT_WAIT = Duration.ofSeconds(3);

  private final PoliteHttpTest.FakeTime time = new PoliteHttpTest.FakeTime();
  private final CrawlPolicy policy =
      new CrawlPolicy(new CrawlPolicyTest.MemoryHosts(), time, Duration.ZERO, Map.of());
  private final PoliteHttp http = new PoliteHttp(TestHttpClients.production(), Map.of(), PoliteHttp.userAgent(), time,
      time::sleep, PoliteHttp.DEFAULT_MAX_RESPONSE_BYTES, SITES, TrustedAuthorities.NONE, policy);
  private final TdmRep tdm = new TdmRep(http, null, time, Duration.ofSeconds(10));

  @BeforeEach
  void site() {
    stubFor(get(urlEqualTo("/robots.txt")).willReturn(ok("User-agent: *\nDisallow: /x/\n")));
    stubFor(get(urlEqualTo(TdmRep.PATH)).willReturn(aResponse().withStatus(404)));
    stubFor(get(urlEqualTo("/a.pdf")).willReturn(ok("%PDF")));
  }

  private static URI page(WireMockRuntimeInfo w) {
    return URI.create("http://localhost:" + w.getHttpPort() + "/a.pdf");
  }

  private HttpResponse<byte[]> load(URI uri, Predicate<URI> refused, Duration slotWait) {
    return slotWait == null ? http.get(uri, Map.of(), refused, 1 << 20, Duration.ofSeconds(30))
        : http.get(uri, Map.of(), refused, 1 << 20, Duration.ofSeconds(30), slotWait);
  }

  /** A worker of its own, as in the indexer: one that hangs takes no thread from another test. */
  private static <T> CompletableFuture<T> worker(Supplier<T> work) {
    CompletableFuture<T> result = new CompletableFuture<>();
    Thread.startVirtualThread(() -> {
      try {
        result.complete(work.get());
      } catch (Throwable e) {
        result.completeExceptionally(e);
      }
    });
    return result;
  }

  /** The stall of garrulus.app on 2026-12-29: 8 of the 10 content workers waited for each other until the restart. */
  @Test
  void bothFilesDueAtTheSameMomentDoNotBlockTheWorkers(WireMockRuntimeInfo w) throws Exception {
    URI page = page(w);
    load(page, u -> false, null); // robots.txt is read
    time.sleep(Duration.ofSeconds(5));
    tdm.reserved(page); // and the TDMRep file 5 s later
    time.sleep(CrawlPolicy.TTL.minusSeconds(2)); // a day later: robots.txt is due again, the TDMRep file in 2 s
    CountDownLatch readingRobots = new CountDownLatch(1);
    CountDownLatch waiting = new CountDownLatch(1);

    CompletableFuture<Integer> one = worker(() -> load(page, u -> {
      if (u.getPath().equals("/robots.txt")) { // this worker holds the lock of robots.txt; now the other file is due too
        time.sleep(Duration.ofSeconds(3));
        readingRobots.countDown();
        await(waiting); // the other worker holds the lock of the TDMRep file
      }
      return tdm.reserved(u);
    }, null).statusCode());
    await(readingRobots);
    CompletableFuture<Boolean> two = worker(() -> tdm.reserved(page));
    Thread.sleep(500); // the second worker has its lock and waits for robots.txt
    waiting.countDown();

    assertThat(one.get(20, TimeUnit.SECONDS)).isEqualTo(200);
    assertThat(two.get(20, TimeUnit.SECONDS)).isFalse();
    verify(2, getRequestedFor(urlEqualTo("/robots.txt")));
    verify(2, getRequestedFor(urlEqualTo(TdmRep.PATH)));
  }

  @Test
  void aWaitForAnothersRobotsTxtEnds(WireMockRuntimeInfo w) throws Exception {
    URI page = page(w);
    policy.lockWait = Duration.ofMillis(200);
    CountDownLatch readingRobots = new CountDownLatch(1);
    CountDownLatch go = new CountDownLatch(1);
    CompletableFuture<Integer> slow = worker(() -> load(page, u -> {
      if (u.getPath().equals("/robots.txt")) {
        readingRobots.countDown();
        await(go);
      }
      return false;
    }, null).statusCode());
    await(readingRobots);

    // a caller that limits its waits is told to come back, any other gets an outage
    assertThatThrownBy(() -> load(page, u -> false, SLOT_WAIT)).isInstanceOf(HostBusy.class);
    assertThatThrownBy(() -> load(page, u -> false, null)).isInstanceOfSatisfying(RuleFileBusy.class,
        p -> assertThat(p.retryable()).isTrue());
    // the same for the TDMRep file, which is read under the crawling policy; that is no outage of the file
    assertThatThrownBy(() -> tdm.reserved(page, SLOT_WAIT)).isInstanceOf(HostBusy.class);
    assertThatThrownBy(() -> tdm.reserved(page)).isInstanceOf(RuleFileBusy.class);
    verify(0, getRequestedFor(urlEqualTo(TdmRep.PATH)));

    go.countDown();
    assertThat(slow.get(20, TimeUnit.SECONDS)).isEqualTo(200);
    // nothing of it is remembered against the site
    assertThat(load(page, u -> false, SLOT_WAIT).statusCode()).isEqualTo(200);
    assertThat(tdm.reserved(page)).isFalse();
    verify(1, getRequestedFor(urlEqualTo("/robots.txt")));
  }

  @Test
  void aWaitForAnothersTdmRepFileEnds(WireMockRuntimeInfo w) throws Exception {
    URI page = page(w);
    stubFor(get(urlEqualTo(TdmRep.PATH)).willReturn(aResponse().withStatus(404).withFixedDelay(2_000)));
    tdm.lockWait = Duration.ofMillis(200);
    CompletableFuture<Boolean> slow = worker(() -> tdm.reserved(page));
    for (int i = 0; i < 100 && com.github.tomakehurst.wiremock.client.WireMock.findAll(
        getRequestedFor(urlEqualTo("/robots.txt"))).isEmpty(); i++) Thread.sleep(20);

    assertThatThrownBy(() -> tdm.reserved(page, SLOT_WAIT)).isInstanceOf(HostBusy.class);
    assertThatThrownBy(() -> tdm.reserved(page)).isInstanceOf(RuleFileBusy.class);

    assertThat(slow.get(20, TimeUnit.SECONDS)).isFalse();
    assertThat(tdm.reserved(page)).isFalse();
    verify(1, getRequestedFor(urlEqualTo(TdmRep.PATH)));
  }

  @Test
  void aWaitingWorkerCanBeInterrupted(WireMockRuntimeInfo w) throws Exception {
    URI page = page(w);
    stubFor(get(urlEqualTo(TdmRep.PATH)).willReturn(aResponse().withStatus(404).withFixedDelay(2_000)));
    CompletableFuture<Boolean> slow = worker(() -> tdm.reserved(page));
    for (int i = 0; i < 100 && com.github.tomakehurst.wiremock.client.WireMock.findAll(
        getRequestedFor(urlEqualTo("/robots.txt"))).isEmpty(); i++) Thread.sleep(20);
    CompletableFuture<Throwable> thrown = new CompletableFuture<>();
    Thread waiter = Thread.ofVirtual().start(() -> {
      try {
        tdm.reserved(page);
        thrown.complete(null);
      } catch (Throwable e) {
        thrown.complete(Thread.currentThread().isInterrupted() ? e : new AssertionError("the flag is lost", e));
      }
    });
    Thread.sleep(300);
    waiter.interrupt();

    assertThat(thrown.get(1, TimeUnit.SECONDS)).isInstanceOf(HttpProblem.class).hasMessageStartingWith("Interrupted");
    assertThat(slow.get(20, TimeUnit.SECONDS)).isFalse();
  }

  /** While robots.txt is read, the rules in memory still keep its redirect away from a page they reserve. */
  @Test
  void aRobotsRedirectObeysTheRulesInMemoryAndReadsNoOther(WireMockRuntimeInfo w) {
    URI page = page(w);
    String other = "http://127.0.0.1:" + w.getHttpPort();
    stubFor(get(urlEqualTo("/robots.txt")).withHost(com.github.tomakehurst.wiremock.client.WireMock.equalTo("localhost"))
        .willReturn(aResponse().withStatus(302).withHeader("Location", other + "/rules/robots.txt")));
    stubFor(get(urlEqualTo("/rules/robots.txt")).willReturn(ok("User-agent: *\nDisallow: /x/\n")));
    stubFor(get(urlEqualTo(TdmRep.PATH)).willReturn(aResponse().withHeader("Content-Type", "application/json")
        .withBody("[{\"location\":\"/rules/\",\"tdm-reservation\":1}]")));

    // the other host's file is not known: it is not read on the way
    assertThat(load(page, u -> !u.getHost().equals("localhost") && tdm.reserved(u), null).statusCode()).isEqualTo(200);
    verify(0, getRequestedFor(urlEqualTo(TdmRep.PATH)));

    assertThat(tdm.reserved(URI.create(other + "/rules/x"))).isTrue(); // now it is
    time.sleep(CrawlPolicy.TTL.plusSeconds(1)); // and both are old
    assertThatThrownBy(() -> load(page, u -> !u.getHost().equals("localhost") && tdm.reserved(u), null))
        .isInstanceOf(HostRefused.class);
    verify(1, getRequestedFor(urlEqualTo(TdmRep.PATH)));
  }

  private static void await(CountDownLatch l) {
    try {
      if (!l.await(20, TimeUnit.SECONDS)) throw new AssertionError("nothing happened for 20 s");
    } catch (InterruptedException e) {
      throw new AssertionError(e);
    }
  }
}

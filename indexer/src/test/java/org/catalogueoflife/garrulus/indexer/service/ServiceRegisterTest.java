package org.catalogueoflife.garrulus.indexer.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.net.URI;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

class ServiceRegisterTest {

  static final Instant T0 = Instant.parse("2026-12-11T06:00:00Z");
  static final URI EPMC_URL = URI.create("https://www.ebi.ac.uk/europepmc/webservices/rest/search?query=x");
  static final URI GROBID_URL = URI.create("http://localhost:8070/api/processFulltextDocument");

  final MutableClock clock = new MutableClock(T0);
  final Recorder listener = new Recorder();

  static Service epmc(Duration hold) {
    return new Service("EUROPEPMC", "Europe PMC", URI.create("https://www.ebi.ac.uk/europepmc/webservices"),
        Set.of("https://www.ebi.ac.uk:443"), URI.create("https://www.ebi.ac.uk/europepmc/webservices/rest/search"),
        hold, true);
  }

  static Service grobid() {
    return new Service("GROBID", "GROBID (local)", URI.create("http://localhost:8070"),
        Set.of("http://localhost:8070"), URI.create("http://localhost:8070/api/isalive"), Duration.ofMinutes(10),
        false);
  }

  ServiceRegister register(boolean failFast, Service... services) {
    return new ServiceRegister(List.of(services), 3, failFast, clock, listener);
  }

  ServiceRegister register() {
    return register(true, epmc(Duration.ofMinutes(10)), grobid());
  }

  static void fail(ServiceRegister r, URI uri, int times) {
    for (int i = 0; i < times; i++) {
      try (Permit p = r.acquire(uri)) {
        p.failed("HTTP 503 after 3 retries: " + uri);
      }
    }
  }

  @Test
  void threeFailuresInARowMarkDown() {
    ServiceRegister r = register();
    fail(r, EPMC_URL, 2);
    assertThat(r.state("EUROPEPMC").state()).isEqualTo("UNKNOWN");
    assertThat(listener.changes).isEmpty();
    fail(r, EPMC_URL, 1);

    ServiceState s = r.state("EUROPEPMC");
    assertThat(s.state()).isEqualTo("DOWN");
    assertThat(s.since()).isEqualTo(T0);
    assertThat(s.nextTry()).isEqualTo(T0.plus(Duration.ofMinutes(10)));
    assertThat(s.lastFailureAt()).isEqualTo(T0);
    assertThat(s.lastError()).startsWith("HTTP 503 after 3 retries");
    assertThat(listener.changes).singleElement().isEqualTo(s);

    clock.now = T0.plusSeconds(1);
    assertThatThrownBy(() -> r.acquire(EPMC_URL)).isInstanceOfSatisfying(ServiceDown.class, e -> {
      assertThat(e.serviceId()).isEqualTo("EUROPEPMC");
      assertThat(e.nextTry()).isEqualTo(T0.plus(Duration.ofMinutes(10)));
      assertThat(e.status()).isZero();
      assertThat(e.retryable()).isTrue();
      assertThat(e.getMessage()).isEqualTo("Europe PMC is down since 2026-12-11T06:00:00Z, next try "
          + "2026-12-11T06:10:00Z: " + EPMC_URL);
    });
  }

  @Test
  void notDownLeavesAServiceOutUntilItAnswers() {
    ServiceRegister r = register();
    assertThat(r.notDown()).containsExactlyInAnyOrder("EUROPEPMC", "GROBID");
    fail(r, EPMC_URL, 3);
    assertThat(r.notDown()).containsExactly("GROBID");
    clock.now = T0.plus(Duration.ofMinutes(11)); // the hold is over, the test still to come
    assertThat(r.notDown()).containsExactly("GROBID");
    r.tested("EUROPEPMC", true, "HTTP 200");
    assertThat(r.notDown()).containsExactlyInAnyOrder("EUROPEPMC", "GROBID");
  }

  @Test
  void aSuccessResetsTheCount() {
    ServiceRegister r = register();
    fail(r, EPMC_URL, 2);
    try (Permit p = r.acquire(EPMC_URL)) {
      p.ok();
    }
    fail(r, EPMC_URL, 1);
    assertThat(r.state("EUROPEPMC").state()).isEqualTo("UP");
    assertThat(listener.changes).extracting(ServiceState::state).containsExactly("UP");
    assertThat(listener.oks).containsExactly("EUROPEPMC@" + T0);
  }

  @Test
  void okIsReportedAtMostOnceAMinute() {
    ServiceRegister r = register();
    for (int i = 0; i < 5; i++) {
      clock.now = T0.plusSeconds(i * 20L);
      try (Permit p = r.acquire(EPMC_URL)) {
        p.ok();
      }
    }
    // 0 s, then 60 s; 20, 40 and 80 s are within the minute of the last report
    assertThat(listener.oks).containsExactly("EUROPEPMC@" + T0, "EUROPEPMC@" + T0.plusSeconds(60));
  }

  @Test
  void failFastWithinTheHoldWithoutTouchingTheNetwork() {
    ServiceRegister r = register();
    fail(r, EPMC_URL, 3);
    int changes = listener.changes.size();
    for (int i = 1; i <= 5; i++) {
      clock.now = T0.plus(Duration.ofMinutes(i));
      assertThatThrownBy(() -> r.acquire(EPMC_URL)).isInstanceOf(ServiceDown.class);
      assertThatThrownBy(() -> r.acquire("EUROPEPMC")).isInstanceOf(ServiceDown.class);
    }
    assertThat(listener.changes).hasSize(changes);
    assertThat(listener.oks).isEmpty();
  }

  @Test
  void afterTheHoldOneRequestIsTheTest() {
    ServiceRegister r = register();
    fail(r, EPMC_URL, 3);
    clock.now = T0.plus(Duration.ofMinutes(10));
    Permit test = r.acquire(EPMC_URL);
    assertThatThrownBy(() -> r.acquire(EPMC_URL)).isInstanceOfSatisfying(ServiceDown.class,
        e -> assertThat(e.nextTry()).isAfter(clock.now));
    assertThat(r.state("EUROPEPMC").state()).isEqualTo("DOWN");
    test.ok();
    test.close();

    ServiceState s = r.state("EUROPEPMC");
    assertThat(s.state()).isEqualTo("UP");
    assertThat(s.since()).isEqualTo(clock.now);
    assertThat(s.nextTry()).isNull();
    assertThat(listener.changes).extracting(ServiceState::state).containsExactly("DOWN", "UP");
    try (Permit p = r.acquire(EPMC_URL)) {
      p.ok();
    }
  }

  @Test
  void aFailedTestStartsANewHold() {
    ServiceRegister r = register();
    fail(r, EPMC_URL, 3);
    clock.now = T0.plus(Duration.ofMinutes(10));
    try (Permit test = r.acquire(EPMC_URL)) {
      test.failed("HTTP 502");
    }
    ServiceState s = r.state("EUROPEPMC");
    assertThat(s.state()).isEqualTo("DOWN");
    assertThat(s.since()).isEqualTo(T0); // down since the first time
    assertThat(s.nextTry()).isEqualTo(T0.plus(Duration.ofMinutes(20)));
    assertThat(s.lastError()).isEqualTo("HTTP 502");
    assertThat(listener.changes).hasSize(2);
    assertThatThrownBy(() -> r.acquire(EPMC_URL)).isInstanceOf(ServiceDown.class);
  }

  @Test
  void aPassiveTestThatFailsOrGetsNoAnswerLogsOneInfoLine() {
    ch.qos.logback.classic.Logger log =
        (ch.qos.logback.classic.Logger) org.slf4j.LoggerFactory.getLogger(ServiceRegister.class);
    ch.qos.logback.core.read.ListAppender<ch.qos.logback.classic.spi.ILoggingEvent> app =
        new ch.qos.logback.core.read.ListAppender<>();
    app.start();
    log.addAppender(app);
    try {
      ServiceRegister r = register();
      fail(r, EPMC_URL, 3);
      clock.now = T0.plus(Duration.ofMinutes(10));
      try (Permit test = r.acquire(URI.create(EPMC_URL + "&api_key=secret"))) {
        test.failed("HTTP 502 from " + EPMC_URL + "&api_key=secret");
      }
      clock.now = T0.plus(Duration.ofMinutes(20));
      r.acquire(EPMC_URL).close(); // no answer

      List<String> infos = app.list.stream()
          .filter(e -> e.getLevel() == ch.qos.logback.classic.Level.INFO)
          .map(ch.qos.logback.classic.spi.ILoggingEvent::getFormattedMessage).toList();
      assertThat(infos).containsExactly(
          "Service EUROPEPMC is still down after a test, next try " + T0.plus(Duration.ofMinutes(20))
              + ": HTTP 502 from " + EPMC_URL + "&api_key=***",
          "Service EUROPEPMC is still down after a test, next try " + T0.plus(Duration.ofMinutes(30))
              + ": no answer");
      assertThat(app.list.stream().filter(e -> e.getLevel() == ch.qos.logback.classic.Level.WARN)).hasSize(1);
    } finally {
      log.detachAppender(app);
    }
  }

  @Test
  void onlyGatewayErrorsAreFailureStatuses() {
    assertThat(Permit.failureStatus(502)).isTrue();
    assertThat(Permit.failureStatus(503)).isTrue();
    assertThat(Permit.failureStatus(504)).isTrue();
    for (int s : new int[] {200, 204, 302, 400, 404, 429, 500, 501, 505, 599}) {
      assertThat(Permit.failureStatus(s)).as("HTTP " + s).isFalse();
    }
  }

  @Test
  void aTestClosedWithoutOutcomeStartsANewHold() {
    ServiceRegister r = register();
    fail(r, EPMC_URL, 3);
    clock.now = T0.plus(Duration.ofMinutes(10));
    r.acquire(EPMC_URL).close(); // an interrupt: no answer

    ServiceState s = r.state("EUROPEPMC");
    assertThat(s.state()).isEqualTo("DOWN");
    assertThat(s.nextTry()).isEqualTo(T0.plus(Duration.ofMinutes(20)));
    assertThat(listener.changes).hasSize(2);
    // the flag is released: after the new hold the next request is the test again
    clock.now = T0.plus(Duration.ofMinutes(20));
    try (Permit test = r.acquire(EPMC_URL)) {
      test.ok();
    }
    assertThat(r.state("EUROPEPMC").state()).isEqualTo("UP");
  }

  @Test
  void aPermitWithoutOutcomeNeitherCountsNorResets() {
    ServiceRegister r = register();
    fail(r, EPMC_URL, 2);
    r.acquire(EPMC_URL).close(); // a passed deadline: no outcome
    assertThat(r.state("EUROPEPMC").state()).isEqualTo("UNKNOWN");
    fail(r, EPMC_URL, 1);
    assertThat(r.state("EUROPEPMC").state()).isEqualTo("DOWN");
  }

  @Test
  void onlyTheFirstOutcomeCounts() {
    ServiceRegister r = register();
    for (int i = 0; i < 3; i++) {
      try (Permit p = r.acquire(EPMC_URL)) {
        p.ok();
        p.failed("late");
        p.failed("later");
      }
    }
    assertThat(r.state("EUROPEPMC").state()).isEqualTo("UP");
  }

  @Test
  void aPermitTakenBeforeTheHoldDoesNotEndIt() {
    ServiceRegister r = register();
    Permit early = r.acquire(EPMC_URL);
    fail(r, EPMC_URL, 3);
    early.failed("HTTP 503"); // a request in flight when the service went down
    early.close();
    assertThat(r.state("EUROPEPMC").nextTry()).isEqualTo(T0.plus(Duration.ofMinutes(10)));
    assertThat(listener.changes).hasSize(1);
  }

  @Test
  void concurrentAcquireAfterHoldLetsExactlyOneThrough() throws Exception {
    ServiceRegister r = register();
    fail(r, EPMC_URL, 3);
    clock.now = T0.plus(Duration.ofMinutes(10));
    int n = 16;
    AtomicInteger permits = new AtomicInteger();
    AtomicInteger down = new AtomicInteger();
    CountDownLatch start = new CountDownLatch(1);
    List<Permit> held = new CopyOnWriteArrayList<>();
    ExecutorService pool = Executors.newFixedThreadPool(n);
    try {
      List<Future<?>> fs = new java.util.ArrayList<>();
      for (int i = 0; i < n; i++) {
        fs.add(pool.submit(() -> {
          start.await();
          try {
            held.add(r.acquire(EPMC_URL));
            permits.incrementAndGet();
          } catch (ServiceDown e) {
            down.incrementAndGet();
          }
          return null;
        }));
      }
      start.countDown();
      for (Future<?> f : fs) f.get(10, TimeUnit.SECONDS);
    } finally {
      pool.shutdownNow();
    }
    assertThat(permits).hasValue(1);
    assertThat(down).hasValue(n - 1);
    held.forEach(Permit::close);
  }

  @Test
  void unknownHostCountsOnlyForApiHosts() {
    ServiceRegister r = register();
    for (int i = 0; i < 3; i++) {
      try (Permit p = r.acquire(GROBID_URL)) {
        p.unknownHost("Unknown host: localhost");
      }
    }
    assertThat(r.state("GROBID").state()).isEqualTo("UNKNOWN");
    for (int i = 0; i < 3; i++) {
      try (Permit p = r.acquire(EPMC_URL)) {
        p.unknownHost("Unknown host: www.ebi.ac.uk");
      }
    }
    assertThat(r.state("EUROPEPMC").state()).isEqualTo("DOWN");
    assertThat(listener.changes).extracting(ServiceState::id).containsExactly("EUROPEPMC");
  }

  @Test
  void failFastOffRecordsButNeverThrows() {
    ServiceRegister r = register(false, epmc(Duration.ofMinutes(10)));
    fail(r, EPMC_URL, 3);
    assertThat(r.state("EUROPEPMC").state()).isEqualTo("DOWN");
    clock.now = T0.plus(Duration.ofMinutes(1));
    try (Permit a = r.acquire(EPMC_URL); Permit b = r.acquire(EPMC_URL)) {
      a.failed("HTTP 503"); // within the hold: recorded, no new hold
      b.failed("HTTP 503");
    }
    assertThat(r.state("EUROPEPMC").nextTry()).isEqualTo(T0.plus(Duration.ofMinutes(10)));
    assertThat(listener.changes).hasSize(1);
    clock.now = T0.plus(Duration.ofMinutes(11));
    try (Permit p = r.acquire(EPMC_URL)) {
      p.failed("HTTP 503"); // after the hold: a new one
    }
    assertThat(r.state("EUROPEPMC").nextTry()).isEqualTo(T0.plus(Duration.ofMinutes(21)));
    try (Permit p = r.acquire(EPMC_URL)) {
      p.ok();
    }
    assertThat(r.state("EUROPEPMC").state()).isEqualTo("UP");
    assertThat(listener.changes).extracting(ServiceState::state).containsExactly("DOWN", "DOWN", "UP");
  }

  @Test
  void perServiceHold() {
    ServiceRegister r = register(true, epmc(Duration.ofMinutes(30)));
    fail(r, EPMC_URL, 3);
    assertThatThrownBy(() -> r.acquire(EPMC_URL)).isInstanceOfSatisfying(ServiceDown.class,
        e -> assertThat(e.nextTry()).isEqualTo(T0.plus(Duration.ofMinutes(30))));
  }

  @Test
  void outsideTheRegisterIsANoOp() {
    ServiceRegister r = register();
    URI journal = URI.create("https://www.zootaxa.example/feed");
    assertThat(r.serviceFor(journal)).isNull();
    for (int i = 0; i < 10; i++) {
      try (Permit p = r.acquire(journal)) {
        p.failed("HTTP 503");
      }
      try (Permit p = r.acquire("NO_SUCH")) {
        p.failed("HTTP 503");
      }
    }
    r.acquire(journal).close();
    assertThat(listener.changes).isEmpty();
    assertThat(listener.oks).isEmpty();
    assertThat(r.byId("NO_SUCH")).isNull();

    for (int i = 0; i < 5; i++) {
      try (Permit p = ServiceRegister.NONE.acquire(EPMC_URL)) {
        p.failed("HTTP 503");
      }
    }
    assertThat(ServiceRegister.NONE.services()).isEmpty();
    ServiceRegister.NONE.acquire(EPMC_URL).close();
  }

  @Test
  void lookupsByAuthorityAndId() {
    ServiceRegister r = register();
    assertThat(r.serviceFor(URI.create("https://WWW.EBI.AC.UK/other"))).extracting(Service::id).isEqualTo("EUROPEPMC");
    assertThat(r.serviceFor(URI.create("https://www.ebi.ac.uk:443/x"))).extracting(Service::id).isEqualTo("EUROPEPMC");
    assertThat(r.serviceFor(URI.create("http://www.ebi.ac.uk/x"))).isNull(); // another scheme, another authority
    assertThat(r.serviceFor(URI.create("http://localhost:8071/"))).isNull();
    assertThat(r.byId("GROBID")).extracting(Service::name).isEqualTo("GROBID (local)");
    assertThat(r.services()).extracting(Service::id).containsExactly("EUROPEPMC", "GROBID");
  }

  @Test
  void restoreHoldsDownFromStorage() {
    ServiceRegister r = register();
    Instant since = T0.minus(Duration.ofMinutes(30));
    r.restore("EUROPEPMC", since, T0.plus(Duration.ofMinutes(5)), "HTTP 503");
    r.restore("NO_SUCH", since, T0.plus(Duration.ofMinutes(5)), null); // ignored
    assertThatThrownBy(() -> r.acquire(EPMC_URL)).isInstanceOf(ServiceDown.class);
    ServiceState s = r.state("EUROPEPMC");
    assertThat(s.since()).isEqualTo(since);
    assertThat(s.lastError()).isEqualTo("HTTP 503");
    assertThat(listener.changes).isEmpty(); // the row is already stored
  }

  @Test
  void aManualTestEndsOrStartsAHold() {
    ServiceRegister r = register();
    r.tested("EUROPEPMC", false, "down: HTTP 503");
    ServiceState s = r.state("EUROPEPMC");
    assertThat(s.state()).isEqualTo("DOWN"); // no threshold
    assertThat(s.nextTry()).isEqualTo(T0.plus(Duration.ofMinutes(10)));
    assertThat(s.lastError()).isEqualTo("down: HTTP 503");
    assertThatThrownBy(() -> r.acquire(EPMC_URL)).isInstanceOf(ServiceDown.class);

    clock.now = T0.plus(Duration.ofMinutes(2));
    r.tested("EUROPEPMC", true, "up: HTTP 200 in 312 ms");
    assertThat(r.state("EUROPEPMC").state()).isEqualTo("UP"); // the hold ends at once
    try (Permit p = r.acquire(EPMC_URL)) {
      p.ok();
    }
    assertThat(listener.changes).extracting(ServiceState::state).containsExactly("DOWN", "UP");
    r.tested("NO_SUCH", true, "up"); // ignored
  }

  @Test
  void storedErrorsAreRedactedAndCapped() {
    ServiceRegister r = register();
    fail(r, URI.create("https://www.ebi.ac.uk/x?api_key=secret&q=1"), 3);
    assertThat(r.state("EUROPEPMC").lastError()).contains("api_key=***").doesNotContain("secret");

    r.tested("GROBID", false, "x".repeat(2000));
    assertThat(r.state("GROBID").lastError()).hasSize(500);

    URI longUri = URI.create("https://www.ebi.ac.uk/" + "y".repeat(1000) + "?apikey=secret");
    assertThatThrownBy(() -> r.acquire(longUri)).isInstanceOfSatisfying(ServiceDown.class, e -> {
      assertThat(e.getMessage()).hasSizeLessThanOrEqualTo(500).doesNotContain("secret");
      assertThat(e.uri().toString()).doesNotContain("secret");
    });
  }

  @Test
  void aFailingListenerDoesNotBreakTheRegister() {
    ServiceListener broken = new ServiceListener() {
      @Override
      public void changed(ServiceState s) {
        throw new IllegalStateException("db down");
      }

      @Override
      public void ok(String id, Instant at) {
        throw new IllegalStateException("db down");
      }
    };
    ServiceRegister r = new ServiceRegister(List.of(epmc(Duration.ofMinutes(10))), 3, true, clock, broken);
    fail(r, EPMC_URL, 3);
    assertThat(r.state("EUROPEPMC").state()).isEqualTo("DOWN");
    r.tested("EUROPEPMC", true, "up");
    try (Permit p = r.acquire(EPMC_URL)) {
      p.ok();
    }
    assertThat(r.state("EUROPEPMC").state()).isEqualTo("UP");
  }

  static final class Recorder implements ServiceListener {
    final List<ServiceState> changes = new CopyOnWriteArrayList<>();
    final List<String> oks = new CopyOnWriteArrayList<>();

    @Override
    public void changed(ServiceState s) {
      changes.add(s);
    }

    @Override
    public void ok(String id, Instant at) {
      oks.add(id + "@" + at);
    }
  }

  @Test
  void checkNotHeldRefusesOnlyWithinTheHoldAndTakesNoPermit() {
    ServiceRegister r = register();
    r.checkNotHeld(GROBID_URL); // unknown: no refusal
    r.tested("GROBID", false, "refused");
    assertThatThrownBy(() -> r.checkNotHeld(GROBID_URL)).isInstanceOfSatisfying(ServiceDown.class,
        e -> assertThat(e.nextTry()).isEqualTo(T0.plus(Duration.ofMinutes(10))));
    r.checkNotHeld(URI.create("https://example.org/x")); // outside the register
    clock.now = T0.plus(Duration.ofMinutes(10));
    r.checkNotHeld(GROBID_URL); // the hold is over
    // it took no test: the next request still is the passive test
    try (Permit test = r.acquire(GROBID_URL)) {
      assertThatThrownBy(() -> r.acquire(GROBID_URL)).isInstanceOf(ServiceDown.class);
      test.ok();
    }
    assertThat(r.state("GROBID").state()).isEqualTo("UP");
    ServiceRegister off = register(false, grobid());
    off.tested("GROBID", false, "refused");
    off.checkNotHeld(GROBID_URL); // fail fast off: never refused
  }

  static final class MutableClock extends Clock {
    volatile Instant now;

    MutableClock(Instant now) {
      this.now = now;
    }

    @Override
    public ZoneId getZone() {
      return ZoneOffset.UTC;
    }

    @Override
    public Clock withZone(ZoneId zone) {
      return this;
    }

    @Override
    public Instant instant() {
      return now;
    }
  }
}

package org.catalogueoflife.garrulus.indexer.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.net.URI;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import org.catalogueoflife.garrulus.indexer.AbstractPostgresIT;
import org.catalogueoflife.garrulus.store.service.ServiceStatusMapper;
import org.catalogueoflife.garrulus.store.service.ServiceStatusRow;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

class ServiceStatusWriterIT extends AbstractPostgresIT {

  static final URI BASE = URI.create("http://127.0.0.1:19991/api?api_key=secret");
  static final URI REQUEST = URI.create("http://127.0.0.1:19991/api/search");

  @Autowired ServiceStatusMapper mapper;
  @Autowired ServiceRegister appRegister;
  @Autowired Clock clock;
  @Autowired JdbcTemplate jdbc;

  @BeforeEach
  void clean() {
    jdbc.update("DELETE FROM service_status WHERE id LIKE 'T3-%'");
  }

  /** The IT database is shared: the application's own services are registered again for the tests that follow. */
  @AfterEach
  void restoreAppServices() {
    jdbc.update("DELETE FROM service_status WHERE id LIKE 'T3-%'");
    ServiceConfig.start(appRegister.services(), 3, true, clock, ServiceListener.NONE, mapper);
  }

  static Service service(String id, Duration hold) {
    return new Service(id, "Test " + id, BASE, Set.of("http://127.0.0.1:19991"), URI.create(BASE + "&t=1"), hold,
        false);
  }

  ServiceRegister start(Service... services) {
    return ServiceConfig.start(List.of(services), 3, true, clock, new ServiceStatusWriter(mapper), mapper);
  }

  @Test
  void theRegisterIsABeanAndItsServicesAreStored() {
    assertThat(appRegister).isNotSameAs(ServiceRegister.NONE);
    for (Service s : appRegister.services()) {
      ServiceStatusRow row = mapper.get(s.id());
      assertThat(row).as(s.id()).isNotNull();
      assertThat(row.inRegister()).isTrue();
    }
  }

  @Test
  void aTransitionIsStored() {
    ServiceRegister r = start(service("T3-A", Duration.ofMinutes(10)));
    ServiceStatusRow row = mapper.get("T3-A");
    assertThat(row.state()).isEqualTo("UNKNOWN");
    assertThat(row.inRegister()).isTrue();
    assertThat(row.holdSeconds()).isEqualTo(600);
    assertThat(row.url()).isEqualTo("http://127.0.0.1:19991/api?api_key=***");

    for (int i = 0; i < 3; i++) {
      try (Permit p = r.acquire(REQUEST)) {
        p.failed("HTTP 503 after 3 retries");
      }
    }
    row = mapper.get("T3-A");
    assertThat(row.state()).isEqualTo("DOWN");
    assertThat(row.since()).isNotNull();
    assertThat(row.lastFailureAt()).isNotNull();
    assertThat(row.lastError()).isEqualTo("HTTP 503 after 3 retries");
    assertThat(row.nextTry()).isAfter(Instant.now().plusSeconds(500));

    r.tested("T3-A", true, "");
    row = mapper.get("T3-A");
    assertThat(row.state()).isEqualTo("UP");
    assertThat(row.nextTry()).isNull();
    assertThat(row.lastError()).as("history stays").isEqualTo("HTTP 503 after 3 retries");
    assertThat(row.lastOkAt()).isNotNull();
  }

  @Test
  void aFirstUpWithoutAnErrorIsStored() {
    ServiceRegister r = start(service("T3-A", Duration.ofMinutes(10)));
    try (Permit p = r.acquire(REQUEST)) {
      p.ok();
    }
    ServiceStatusRow row = mapper.get("T3-A");
    assertThat(row.state()).isEqualTo("UP");
    assertThat(row.since()).isNotNull();
    assertThat(row.lastError()).isNull();
    assertThat(row.lastOkAt()).isNotNull();
  }

  @Test
  void aLongErrorIsCappedAt500Characters() {
    start(service("T3-A", Duration.ofMinutes(10)));
    Instant now = Instant.now();
    new ServiceStatusWriter(mapper).changed(
        new ServiceState("T3-A", "DOWN", now, now, "x".repeat(700), now.plusSeconds(60)));
    assertThat(mapper.get("T3-A").lastError()).hasSize(500);
  }

  @Test
  void aRestartKeepsTheHold() {
    start(service("T3-A", Duration.ofMinutes(10)));
    // truncated before it is written: on its way into timestamptz an instant with nanoseconds (Linux clocks have them)
    // is rounded, not truncated, to the microsecond
    Instant since = Instant.now().minusSeconds(120).truncatedTo(java.time.temporal.ChronoUnit.MICROS);
    mapper.transition("T3-A", "DOWN", since, since, "HTTP 503", Instant.now().plusSeconds(300));

    ServiceRegister restarted = start(service("T3-A", Duration.ofMinutes(10)));

    ServiceState s = restarted.state("T3-A");
    assertThat(s.state()).isEqualTo("DOWN");
    assertThat(s.lastError()).isEqualTo("HTTP 503");
    assertThat(s.since()).isEqualTo(since);
    assertThatThrownBy(() -> restarted.acquire(REQUEST)).isInstanceOf(ServiceDown.class);
  }

  @Test
  void aPastHoldIsNotRestored() {
    start(service("T3-A", Duration.ofMinutes(10)));
    Instant since = Instant.now().minusSeconds(900);
    mapper.transition("T3-A", "DOWN", since, since, "HTTP 503", Instant.now().minusSeconds(300));

    ServiceRegister restarted = start(service("T3-A", Duration.ofMinutes(10)));

    assertThat(restarted.state("T3-A").state()).isEqualTo("UNKNOWN");
    assertThatCode(() -> restarted.acquire(REQUEST).close()).doesNotThrowAnyException();
    assertThat(mapper.get("T3-A").state()).as("the stale row is not left DOWN").isEqualTo("UNKNOWN");
  }

  @Test
  void aStaleUpIsNotKept() {
    start(service("T3-A", Duration.ofMinutes(10)));
    mapper.transition("T3-A", "UP", Instant.now().minusSeconds(900), null, null, null);

    ServiceRegister restarted = start(service("T3-A", Duration.ofMinutes(10)));

    assertThat(restarted.state("T3-A").state()).isEqualTo("UNKNOWN");
    assertThat(mapper.get("T3-A").state()).isEqualTo("UNKNOWN");
  }

  @Test
  void aRemovedServiceIsUnregistered() {
    start(service("T3-A", Duration.ofMinutes(10)));
    assertThat(mapper.get("T3-A").inRegister()).isTrue();

    ServiceRegister restarted = start(service("T3-B", Duration.ofMinutes(10)));

    assertThat(mapper.get("T3-A").inRegister()).isFalse();
    assertThat(mapper.get("T3-B").inRegister()).isTrue();
    assertThat(restarted.byId("T3-A")).isNull();
  }

  @Test
  void aRemovedServiceIsNotRestoredEvenWhenHeld() {
    start(service("T3-A", Duration.ofMinutes(10)));
    mapper.transition("T3-A", "DOWN", Instant.now(), Instant.now(), "x", Instant.now().plusSeconds(300));

    ServiceRegister restarted = start(service("T3-B", Duration.ofMinutes(10)));

    assertThat(restarted.state("T3-A")).isNull();
    assertThat(mapper.get("T3-A").inRegister()).isFalse();
  }

  @Test
  void aFailingWriteIsSwallowed() {
    AtomicInteger calls = new AtomicInteger();
    ServiceStatusMapper failing = new FailingMapper(calls);
    ServiceStatusWriter writer = new ServiceStatusWriter(failing);
    Instant now = Instant.now();

    assertThatCode(() -> writer.changed(new ServiceState("T3-A", "DOWN", now, now, "boom", now.plusSeconds(60))))
        .doesNotThrowAnyException();
    assertThatCode(() -> writer.ok("T3-A", now)).doesNotThrowAnyException();
    assertThat(calls.get()).isEqualTo(2);
  }

  /** Every write fails; reads are not used. */
  static final class FailingMapper implements ServiceStatusMapper {
    final AtomicInteger calls;

    FailingMapper(AtomicInteger calls) {
      this.calls = calls;
    }

    @Override
    public void register(String id, String name, String url, int holdSeconds) {
      throw new UnsupportedOperationException();
    }

    @Override
    public int unregisterOthers(List<String> ids) {
      throw new UnsupportedOperationException();
    }

    @Override
    public List<ServiceStatusRow> all() {
      throw new UnsupportedOperationException();
    }

    @Override
    public ServiceStatusRow get(String id) {
      throw new UnsupportedOperationException();
    }

    @Override
    public void transition(String id, String state, Instant since, Instant lastFailureAt, String lastError,
        Instant nextTry) {
      calls.incrementAndGet();
      throw new IllegalStateException("database is gone");
    }

    @Override
    public void touchOk(String id, Instant at) {
      calls.incrementAndGet();
      throw new IllegalStateException("database is gone");
    }

    @Override
    public int requestTest(String id) {
      throw new UnsupportedOperationException();
    }

    @Override
    public List<String> testsRequested() {
      throw new UnsupportedOperationException();
    }

    @Override
    public void testDone(String id, Instant at, String result) {
      throw new UnsupportedOperationException();
    }
  }
}

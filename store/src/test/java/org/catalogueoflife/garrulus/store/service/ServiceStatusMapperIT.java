package org.catalogueoflife.garrulus.store.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import org.catalogueoflife.garrulus.store.AbstractPostgresIT;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

class ServiceStatusMapperIT extends AbstractPostgresIT {

  @Autowired ServiceStatusMapper services;

  @Test
  void registerInsertsUnknownAndKeepsStateOnRepeat() {
    services.register("t-reg", "Test service", "https://one.example", 60);
    ServiceStatusRow r = services.get("t-reg");
    assertThat(r.state()).isEqualTo("UNKNOWN");
    assertThat(r.name()).isEqualTo("Test service");
    assertThat(r.url()).isEqualTo("https://one.example");
    assertThat(r.holdSeconds()).isEqualTo(60);
    assertThat(r.inRegister()).isTrue();
    assertThat(r.since()).isNull();

    Instant since = Instant.now().truncatedTo(ChronoUnit.MILLIS);
    Instant next = since.plusSeconds(60);
    services.transition("t-reg", "DOWN", since, since, "connection refused", next);
    services.register("t-reg", "Renamed", "https://two.example", 120);

    ServiceStatusRow again = services.get("t-reg");
    assertThat(again.state()).isEqualTo("DOWN");
    assertThat(again.since()).isEqualTo(since);
    assertThat(again.lastFailureAt()).isEqualTo(since);
    assertThat(again.lastError()).isEqualTo("connection refused");
    assertThat(again.nextTry()).isEqualTo(next);
    assertThat(again.name()).isEqualTo("Renamed");
    assertThat(again.url()).isEqualTo("https://two.example");
    assertThat(again.holdSeconds()).isEqualTo(120);
    assertThat(again.inRegister()).isTrue();

    Instant ok = since.plusSeconds(90);
    services.transition("t-reg", "UP", ok, null, null, null);
    services.touchOk("t-reg", ok);
    ServiceStatusRow up = services.get("t-reg");
    assertThat(up.state()).isEqualTo("UP");
    assertThat(up.nextTry()).isNull();
    assertThat(up.lastOkAt()).isEqualTo(ok);
    // the last failure stays as history
    assertThat(up.lastFailureAt()).isEqualTo(since);
    assertThat(services.get("t-none")).isNull();
  }

  @Test
  void unregisterOthersFlagsMissingIds() {
    services.register("t-u1", "One", "https://u1.example", 30);
    services.register("t-u2", "Two", "https://u2.example", 30);
    services.unregisterOthers(List.of("t-u1"));
    assertThat(services.get("t-u1").inRegister()).isTrue();
    assertThat(services.get("t-u2").inRegister()).isFalse();
    // registering again brings it back
    services.register("t-u2", "Two", "https://u2.example", 30);
    assertThat(services.get("t-u2").inRegister()).isTrue();
    assertThat(services.all()).extracting(ServiceStatusRow::id).contains("t-u1", "t-u2");
  }

  @Test
  void requestTestOnlyForRegistered() {
    assertThat(services.requestTest("t-unknown")).isZero();
    services.register("t-gone", "Gone", "https://gone.example", 30);
    services.unregisterOthers(List.of());
    assertThat(services.requestTest("t-gone")).isZero();
    services.register("t-rt", "Tested", "https://rt.example", 30);
    assertThat(services.requestTest("t-rt")).isEqualTo(1);
    assertThat(services.testsRequested()).contains("t-rt");
  }

  @Test
  void testDoneClearsTheRequest() {
    services.register("t-td", "Done", "https://td.example", 30);
    services.requestTest("t-td");
    assertThat(services.get("t-td").testRequestedAt()).isNotNull();
    Instant at = Instant.now().truncatedTo(ChronoUnit.MILLIS);
    services.testDone("t-td", at, "up: HTTP 200 in 312 ms");
    assertThat(services.testsRequested()).doesNotContain("t-td");
    ServiceStatusRow r = services.get("t-td");
    assertThat(r.testRequestedAt()).isNull();
    assertThat(r.testedAt()).isEqualTo(at);
    assertThat(r.testResult()).isEqualTo("up: HTTP 200 in 312 ms");
  }
}

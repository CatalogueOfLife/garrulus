package org.catalogueoflife.garrulus.indexer.http;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import org.catalogueoflife.garrulus.store.stats.HttpStatRow;
import org.catalogueoflife.garrulus.store.stats.HttpStatsMapper;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

class HttpStatsLoggerTest {

  private final HttpStatsMapper store = mock(HttpStatsMapper.class);
  private final Instant t0 = Instant.parse("2026-12-09T12:00:00Z");

  @Test
  void storesOneRowPerHostAndStepForThePeriodAndPurgesOldOnes() {
    HttpStats stats = new HttpStats();
    MutableClock clock = new MutableClock(t0);
    HttpStatsLogger logger = new HttpStatsLogger(stats, store, clock);
    stats.waited("www.ebi.ac.uk", Duration.ofMillis(150));
    stats.answered("www.ebi.ac.uk", 200, 2_000_000_000L);
    stats.step("route EUROPEPMC", true, 3_000_000_000L);
    clock.now = t0.plus(Duration.ofMinutes(10));

    logger.log();

    ArgumentCaptor<HttpStatRow> rows = ArgumentCaptor.forClass(HttpStatRow.class);
    verify(store, org.mockito.Mockito.times(2)).insert(org.mockito.ArgumentMatchers.eq(t0),
        org.mockito.ArgumentMatchers.eq(clock.now), rows.capture());
    assertThat(rows.getAllValues()).containsExactlyInAnyOrder(
        new HttpStatRow("HOST", "www.ebi.ac.uk", 1, 0, 150, 150, 2000, 0, 1, 0, 0, 0, 0),
        new HttpStatRow("STEP", "route EUROPEPMC", 1, 1, 0, 0, 3000, 0, 0, 0, 0, 0, 0));
    verify(store).purgeBefore(clock.now.minus(Duration.ofDays(7)));
  }

  @Test
  void nothingAskedWritesNothingAndAFailedWriteIsNoFailure() {
    HttpStats stats = new HttpStats();
    HttpStatsLogger logger = new HttpStatsLogger(stats, store, new MutableClock(t0));
    logger.log();
    verify(store, never()).insert(any(), any(), any());

    stats.step("route PENSOFT", false, 1L);
    doThrow(new IllegalStateException("db down")).when(store).insert(any(), any(), any());
    logger.log(); // logged as a WARN
    assertThat(stats.snapshot()).isEmpty(); // the period was taken all the same
  }

  private static final class MutableClock extends Clock {
    Instant now;

    MutableClock(Instant now) {
      this.now = now;
    }

    @Override public java.time.ZoneId getZone() { return ZoneOffset.UTC; }
    @Override public Clock withZone(java.time.ZoneId zone) { return this; }
    @Override public Instant instant() { return now; }
  }
}

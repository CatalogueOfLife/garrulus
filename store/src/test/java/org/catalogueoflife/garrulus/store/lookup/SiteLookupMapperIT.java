package org.catalogueoflife.garrulus.store.lookup;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import org.catalogueoflife.garrulus.store.AbstractPostgresIT;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

class SiteLookupMapperIT extends AbstractPostgresIT {

  @Autowired SiteLookupMapper lookups;
  @Autowired JdbcTemplate jdbc;

  @BeforeEach
  void clean() {
    jdbc.update("DELETE FROM site_lookup");
  }

  @Test
  void createRecentGetFinishPurge() {
    Instant since = Instant.now().minus(1, ChronoUnit.HOURS);
    long a = lookups.create("https://Journal.example/", "journal.example", 7L);
    long b = lookups.create("https://journal.example/ojs", "journal.example", null);
    assertThat(b).isGreaterThan(a);

    SiteLookup got = lookups.get(a);
    assertThat(got.url()).isEqualTo("https://Journal.example/");
    assertThat(got.urlNorm()).isEqualTo("journal.example");
    assertThat(got.requestedBy()).isEqualTo(7L);
    assertThat(got.state()).isEqualTo("QUEUED");
    assertThat(got.created()).isNotNull();
    assertThat(got.started()).isNull();
    assertThat(got.finished()).isNull();
    assertThat(got.reason()).isNull();
    assertThat(got.resultJson()).isNull();
    assertThat(lookups.get(b).requestedBy()).isNull();
    assertThat(lookups.get(-1L)).isNull();

    // the newest of the address, whatever its state but FAILED
    assertThat(lookups.recent("journal.example", since)).isEqualTo(b);
    assertThat(lookups.recent("other.example", since)).isNull();

    Instant t = Instant.now().truncatedTo(ChronoUnit.MILLIS);
    assertThat(lookups.start(a, t)).isEqualTo(1);
    SiteLookup running = lookups.get(a);
    assertThat(running.state()).isEqualTo("RUNNING");
    assertThat(running.started()).isEqualTo(t);

    Instant t2 = t.plusSeconds(3);
    assertThat(lookups.finish(a, "DONE", null, "{\"feeds\":[]}", t2)).isEqualTo(1);
    SiteLookup done = lookups.get(a);
    assertThat(done.state()).isEqualTo("DONE");
    assertThat(done.finished()).isEqualTo(t2);
    assertThat(done.resultJson()).contains("feeds");

    assertThat(lookups.finish(b, "FAILED", "address not public", null, t2)).isEqualTo(1);
    SiteLookup failed = lookups.get(b);
    assertThat(failed.state()).isEqualTo("FAILED");
    assertThat(failed.reason()).isEqualTo("address not public");
    assertThat(failed.resultJson()).isNull();

    // newest first
    assertThat(lookups.newest(10)).extracting(SiteLookup::id).containsExactly(b, a);
    assertThat(lookups.newest(1)).extracting(SiteLookup::id).containsExactly(b);

    // purge deletes what was created before the cutoff
    assertThat(lookups.purgeBefore(Instant.now().minus(1, ChronoUnit.DAYS))).isZero();
    jdbc.update("UPDATE site_lookup SET created = now() - interval '40 days' WHERE id = ?", a);
    assertThat(lookups.purgeBefore(Instant.now().minus(30, ChronoUnit.DAYS))).isEqualTo(1);
    assertThat(lookups.get(a)).isNull();
    assertThat(lookups.get(b)).isNotNull();
  }

  @Test
  void recentIgnoresFailedAndOlder() {
    long old = lookups.create("https://x.example/", "x.example", null);
    jdbc.update("UPDATE site_lookup SET created = now() - interval '3 days' WHERE id = ?", old);
    long failed = lookups.create("https://x.example/", "x.example", null);
    lookups.finish(failed, "FAILED", "unreachable", null, Instant.now());
    Instant since = Instant.now().minus(1, ChronoUnit.DAYS);
    // the older one is before since, the newer one failed
    assertThat(lookups.recent("x.example", since)).isNull();
    assertThat(lookups.recent("x.example", Instant.now().minus(7, ChronoUnit.DAYS))).isEqualTo(old);

    long queued = lookups.create("https://x.example/", "x.example", null);
    assertThat(lookups.recent("x.example", since)).isEqualTo(queued);
    lookups.finish(queued, "DONE", null, "{}", Instant.now());
    assertThat(lookups.recent("x.example", since)).isEqualTo(queued);
    assertThat(lookups.newest(10)).hasSize(3);
  }
}

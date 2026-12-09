package org.catalogueoflife.garrulus.store.feed;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import org.catalogueoflife.garrulus.store.AbstractPostgresIT;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

class FeedLeadMapperIT extends AbstractPostgresIT {

  @Autowired FeedLeadMapper leads;
  @Autowired JdbcTemplate jdbc;

  @BeforeEach
  void clean() {
    jdbc.update("DELETE FROM work");
    jdbc.update("DELETE FROM feed_lead");
  }

  private long work(String origin, Instant firstSeen) {
    long id = jdbc.queryForObject("INSERT INTO work (origin, title) VALUES (?, 'A title') RETURNING id", Long.class,
        origin);
    jdbc.update("UPDATE work SET first_seen_at = ? WHERE id = ?", java.sql.Timestamp.from(firstSeen), id);
    return id;
  }

  private void sight(long work, String layer, Instant at) {
    jdbc.update("INSERT INTO work_sighting (work_id, layer, first_seen) VALUES (?, ?, ?)", work, layer,
        java.sql.Timestamp.from(at));
  }

  @Test
  void computeLeadOverWindow() {
    LocalDate day = LocalDate.now(ZoneOffset.UTC).minusDays(1);
    Instant end = day.plusDays(1).atStartOfDay(ZoneOffset.UTC).toInstant();
    Instant base = end.minus(2, ChronoUnit.DAYS);

    long a = work("LIVE", base);
    sight(a, "FEED", base);
    sight(a, "OPENALEX", base.plus(5, ChronoUnit.HOURS));
    long b = work("LIVE", base);
    sight(b, "FEED", base);
    sight(b, "CROSSREF", base.plus(30, ChronoUnit.HOURS));
    sight(b, "OPENALEX", base.plus(40, ChronoUnit.HOURS));
    // FEED-only for 20 days: counts as only_feed
    Instant old = end.minus(20, ChronoUnit.DAYS);
    long c = work("LIVE", old);
    sight(c, "FEED", old);
    // FEED-only for 3 days: not yet counted
    long d = work("LIVE", end.minus(3, ChronoUnit.DAYS));
    sight(d, "FEED", end.minus(3, ChronoUnit.DAYS));
    // the feed was not first: not a lead
    long e = work("LIVE", base);
    sight(e, "FEED", base.plus(2, ChronoUnit.HOURS));
    sight(e, "CROSSREF", base);
    // another origin, or outside the window: ignored
    long f = work("BACKFILL", base);
    sight(f, "FEED", base);
    sight(f, "OPENALEX", base.plus(1, ChronoUnit.HOURS));
    long g = work("LIVE", end.minus(40, ChronoUnit.DAYS));
    sight(g, "FEED", end.minus(40, ChronoUnit.DAYS));
    long h = work("LIVE", end.plus(1, ChronoUnit.HOURS));
    sight(h, "FEED", end.plus(1, ChronoUnit.HOURS));
    // no FEED sighting at all
    long i = work("LIVE", base);
    sight(i, "OPENALEX", base);

    FeedLead lead = leads.compute(day);
    assertThat(lead.day()).isEqualTo(day);
    assertThat(lead.works()).isEqualTo(2);
    assertThat(lead.medianHours()).isCloseTo(17.5, within(0.001));
    assertThat(lead.p90Hours()).isCloseTo(5 + 0.9 * 25, within(0.001));
    assertThat(lead.onlyFeed()).isEqualTo(1);
  }

  @Test
  void computeWithNothingGivesAnEmptyRow() {
    LocalDate day = LocalDate.now(ZoneOffset.UTC);
    FeedLead lead = leads.compute(day);
    assertThat(lead).isNotNull();
    assertThat(lead.day()).isEqualTo(day);
    assertThat(lead.works()).isZero();
    assertThat(lead.medianHours()).isNull();
    assertThat(lead.p90Hours()).isNull();
    assertThat(lead.onlyFeed()).isZero();
  }

  @Test
  void upsertAndNewest() {
    assertThat(leads.newest()).isNull();
    LocalDate day = LocalDate.of(2026, 12, 1);
    assertThat(leads.upsert(new FeedLead(day, 3, 1.5, 9.0, 1))).isEqualTo(1);
    assertThat(leads.upsert(new FeedLead(day.plusDays(1), 0, null, null, 0))).isEqualTo(1);
    FeedLead newest = leads.newest();
    assertThat(newest.day()).isEqualTo(day.plusDays(1));
    assertThat(newest.medianHours()).isNull();
    assertThat(leads.upsert(new FeedLead(day.plusDays(1), 4, 2.0, 3.0, 2))).isEqualTo(1);
    FeedLead again = leads.newest();
    assertThat(again.works()).isEqualTo(4);
    assertThat(again.medianHours()).isEqualTo(2.0);
    assertThat(again.p90Hours()).isEqualTo(3.0);
    assertThat(again.onlyFeed()).isEqualTo(2);
  }
}

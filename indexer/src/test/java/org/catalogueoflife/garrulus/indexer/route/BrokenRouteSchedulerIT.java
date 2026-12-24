package org.catalogueoflife.garrulus.indexer.route;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import org.catalogueoflife.garrulus.indexer.AbstractPostgresIT;
import org.catalogueoflife.garrulus.store.notice.AdminNoticeMapper;
import org.catalogueoflife.garrulus.store.route.SourceRouteMapper;
import org.catalogueoflife.garrulus.store.task.TaskMapper;
import org.catalogueoflife.garrulus.store.task.TaskQueue;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.env.MockEnvironment;

class BrokenRouteSchedulerIT extends AbstractPostgresIT {

  private static final Instant NOW = Instant.parse("2026-12-24T08:30:00Z");

  @Autowired SourceRouteMapper routes;
  @Autowired TaskMapper tasks;
  @Autowired TaskQueue queue;
  @Autowired AdminNoticeMapper notices;
  @Autowired RouteBackfill backfill;
  @Autowired JdbcTemplate jdbc;

  MockEnvironment env = new MockEnvironment().withProperty("garrulus.harvest.enabled", "true");
  long journal;

  @BeforeEach
  void clean() {
    jdbc.update("DELETE FROM task");
    jdbc.update("DELETE FROM admin_notice");
    jdbc.update("DELETE FROM work"); // of the ITs before
    jdbc.update("DELETE FROM source_route");
    jdbc.update("DELETE FROM source");
    journal = journal(null, "FOLLOWED");
  }

  private BrokenRouteScheduler at(Instant now) {
    return new BrokenRouteScheduler(routes, tasks, queue, notices, backfill, Clock.fixed(now, ZoneOffset.UTC), env, 3);
  }

  private long journal(@Nullable String openalexId, String tier) {
    return jdbc.queryForObject("INSERT INTO source (openalex_id, title, tier, origin, onboarded_at) VALUES "
        + "(?, 'Fake Journal', ?, 'MANUAL', now()) RETURNING id", Long.class, openalexId, tier);
  }

  private long route(@Nullable Long sourceId, String layer, String config, String status) {
    return jdbc.queryForObject("INSERT INTO source_route (source_id, layer, config, status, origin) "
        + "VALUES (?, ?, ?::jsonb, ?, 'SEED') RETURNING id", Long.class, sourceId, layer, config, status);
  }

  /** A feed of the journal that became BROKEN at the time. */
  private long broken(String url, Instant at) {
    long id = route(journal, "FEED", "{\"url\":\"" + url + "\"}", "ACTIVE");
    routes.setStatus(id, "BROKEN", "HTTP 403");
    jdbc.update("UPDATE source_route SET broken_at = ? WHERE id = ?", Timestamp.from(at), id);
    return id;
  }

  /** Runs the daily job; the routes whose verification it queued. */
  private List<Long> verified(Instant now) {
    jdbc.update("DELETE FROM task");
    at(now).daily();
    return jdbc.queryForList("SELECT (payload->>'routeId')::bigint FROM task WHERE type = 'VERIFY_ROUTE' "
        + "AND priority = 2 ORDER BY id", Long.class);
  }

  private static Instant days(double n) {
    return NOW.plus(Duration.ofMinutes((long) (n * 24 * 60)));
  }

  @Test
  void aBrokenRouteIsVerifiedAgainAtGrowingIntervals() {
    long id = broken("https://j.example.org/feed", NOW);
    assertThat(verified(days(0.5))).isEmpty();
    assertThat(verified(days(1))).containsExactly(id);
    assertThat(verified(days(2))).isEmpty();
    assertThat(verified(days(3))).containsExactly(id);
    routes.setStatus(id, "BROKEN", "HTTP 404"); // the check failed again: still broken since NOW
    assertThat(verified(days(6))).isEmpty();
    assertThat(verified(days(7))).containsExactly(id);
    assertThat(verified(days(36))).isEmpty();
    assertThat(verified(days(37))).containsExactly(id);
    assertThat(verified(days(66))).isEmpty();
    assertThat(verified(days(67))).containsExactly(id);
  }

  @Test
  void aRouteThatPassesAndBreaksAgainWaitsLongerUntilItHarvested() {
    long id = broken("https://j.example.org/feed", NOW);
    assertThat(verified(days(1))).containsExactly(id);
    routes.setStatus(id, "ACTIVE", null);
    assertThat(jdbc.queryForObject("SELECT broken_at FROM source_route WHERE id = ?", Timestamp.class, id)).isNull();
    assertThat(verified(days(5))).isEmpty();
    routes.setStatus(id, "BROKEN", "HTTP 403");
    jdbc.update("UPDATE source_route SET broken_at = ? WHERE id = ?", Timestamp.from(days(5)), id);
    assertThat(verified(days(6))).isEmpty(); // three days this time
    assertThat(verified(days(8))).containsExactly(id);

    routes.setStatus(id, "ACTIVE", null);
    routes.markOk(id, days(9));
    routes.setStatus(id, "BROKEN", "HTTP 403");
    jdbc.update("UPDATE source_route SET broken_at = ? WHERE id = ?", Timestamp.from(days(20)), id);
    assertThat(verified(days(21))).containsExactly(id); // it had harvested: the intervals start again
  }

  @Test
  void onlyRoutesThatCanBeHarvestedAndDoNotWaitForAnAdminAreVerified() {
    long publisher = jdbc.queryForObject("INSERT INTO source_route (source_id, layer, config, status, origin, broken_at) "
        + "VALUES (NULL, 'FEED', '{\"url\":\"https://p.example.org/rss\",\"scope\":\"multi\"}', 'BROKEN', 'ADMIN', ?) "
        + "RETURNING id", Long.class, Timestamp.from(NOW));
    long candidate = route(journal("S1", "CANDIDATE"), "OAI", "{}", "BROKEN");
    long optedOut = broken("https://out.example.org/feed", NOW);
    routes.setOptOut(optedOut, "search=no");
    long adapter = route(journal, "HTML", "{\"adapter\":\"bje\"}", "BROKEN");
    jdbc.update("INSERT INTO html_route (route_id, failed_visits) VALUES (?, 2)", adapter);
    long capped = route(journal, "OAI", "{\"base\":\"https://r.example.org/oai\"}", "BROKEN");
    jdbc.update("UPDATE source_route SET long_restarts = 4 WHERE id = ?", capped);
    long off = route(journal, "JSTAGE", "{\"cdjournal\":\"x\"}", "BROKEN");
    jdbc.update("UPDATE source_route SET broken_at = ? WHERE id IN (?, ?, ?, ?)", Timestamp.from(NOW), candidate, adapter,
        capped, off);
    env.setProperty("garrulus.layers.jstage.enabled", "false");

    assertThat(verified(days(1))).containsExactly(publisher);
    env.setProperty("garrulus.layers.jstage.enabled", "true");
    assertThat(verified(days(1))).containsExactly(off); // not counted while its layer was off

    env.setProperty("garrulus.harvest.enabled", "false");
    assertThat(verified(days(60))).isEmpty();
  }

  @Test
  void oneNoticePerHostAndDay() {
    broken("https://onlinelibrary.wiley.com/feed/1", Instant.parse("2026-12-23T15:15:00Z"));
    broken("https://onlinelibrary.wiley.com/feed/2", Instant.parse("2026-12-23T15:20:00Z"));
    broken("https://smujo.id/feed", Instant.parse("2026-12-20T02:00:00Z"));
    broken("https://old.example.org/feed", Instant.parse("2026-12-01T02:00:00Z"));
    broken("https://today.example.org/feed", Instant.parse("2026-12-24T01:00:00Z")); // told tomorrow, with the whole day
    at(NOW).daily();
    at(NOW).daily();
    List<Map<String, Object>> told = jdbc.queryForList("SELECT kind, dedup_key, subject, body FROM admin_notice "
        + "ORDER BY dedup_key");
    assertThat(told).extracting(n -> n.get("dedup_key")).containsExactly(
        "routes-broken:onlinelibrary.wiley.com:2026-12-23", "routes-broken:smujo.id:2026-12-20");
    assertThat(told.getFirst().get("kind")).isEqualTo("ROUTES_BROKEN");
    assertThat(told.getFirst().get("subject")).isEqualTo("Garrulus: 2 routes of onlinelibrary.wiley.com broken");
    assertThat((String) told.getFirst().get("body")).contains("2 routes of onlinelibrary.wiley.com stopped working on "
        + "2026-12-23", "\"Fake Journal\", source " + journal, "HTTP 403");
  }

  private long dead(long routeId, String mode, String finished) {
    return jdbc.queryForObject("INSERT INTO task (type, payload, priority, state, finished) VALUES ('HARVEST_FEED', "
        + "jsonb_build_object('routeId', ?::bigint, 'mode', ?::text), 0, 'DEAD', ?::timestamptz) RETURNING id",
        Long.class, routeId, mode, finished);
  }

  @Test
  void deadTasksOfARouteThatHarvestedSinceAreDeleted() {
    long id = route(journal, "FEED", "{\"url\":\"https://j.example.org/feed\"}", "ACTIVE");
    routes.markOk(id, Instant.parse("2026-12-20T00:15:00Z"));
    long other = route(journal, "FEED", "{\"url\":\"https://k.example.org/feed\"}", "ACTIVE");
    dead(id, "LIVE", "2026-12-14T15:40:00Z");
    long later = dead(id, "LIVE", "2026-12-21T15:40:00Z");
    long history = dead(id, "BACKFILL", "2026-12-14T15:40:00Z");
    long never = dead(other, "LIVE", "2026-12-14T15:40:00Z");
    at(NOW).daily();
    assertThat(jdbc.queryForList("SELECT id FROM task WHERE state = 'DEAD' ORDER BY id", Long.class))
        .containsExactly(later, history, never);
    routes.setBackfilled(id, Instant.parse("2026-12-22T00:00:00Z"));
    at(NOW).daily();
    assertThat(jdbc.queryForList("SELECT id FROM task WHERE state = 'DEAD' ORDER BY id", Long.class))
        .containsExactly(later, never);
  }

  @Test
  void aLostBackfillIsQueuedAgain() {
    long lost = onboarded(journal, "OAI", "{\"base\":\"https://a.example.org/oai\"}");
    long done = onboarded(journal, "OAI", "{\"base\":\"https://b.example.org/oai\"}");
    routes.setBackfilled(done, NOW);
    route(journal, "OAI", "{\"base\":\"https://c.example.org/oai\"}", "ACTIVE"); // never onboarded
    long inOpenAlex = journal("S1", "FOLLOWED");
    onboarded(inOpenAlex, "OAI", "{\"base\":\"https://d.example.org/oai\"}"); // the snapshot has its history
    long zobodat = onboarded(inOpenAlex, "HTML", "{\"adapter\":\"zobodat\",\"series\":1}");

    at(NOW).lostBackfills();
    at(NOW).lostBackfills(); // still queued: nothing is added
    assertThat(jdbc.queryForList("SELECT dedup_key FROM task ORDER BY id", String.class))
        .containsExactly("route-backfill:" + lost, "route-backfill:" + zobodat);
    assertThat(jdbc.queryForList("SELECT DISTINCT payload->>'mode' FROM task", String.class)).containsExactly("BACKFILL");
  }

  private long onboarded(long sourceId, String layer, String config) {
    long id = route(sourceId, layer, config, "ACTIVE");
    routes.setOnboarded(id, NOW);
    return id;
  }
}

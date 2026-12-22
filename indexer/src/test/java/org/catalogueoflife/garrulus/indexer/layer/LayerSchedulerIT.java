package org.catalogueoflife.garrulus.indexer.layer;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import org.catalogueoflife.garrulus.indexer.AbstractPostgresIT;
import org.catalogueoflife.garrulus.store.harvest.HarvestRunMapper;
import org.catalogueoflife.garrulus.store.route.SourceRouteMapper;
import org.catalogueoflife.garrulus.store.source.SourceMapper;
import org.catalogueoflife.garrulus.store.task.TaskMapper;
import org.catalogueoflife.garrulus.store.task.TaskQueue;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.env.MockEnvironment;

/** The nightly route cron against the database (the unit test of the scheduler mocks the mappers). */
class LayerSchedulerIT extends AbstractPostgresIT {

  @Autowired SourceRouteMapper routes;
  @Autowired SourceMapper sources;
  @Autowired HarvestRunMapper runs;
  @Autowired TaskMapper tasks;
  @Autowired TaskQueue queue;
  @Autowired JdbcTemplate jdbc;

  @BeforeEach
  void clean() {
    jdbc.update("DELETE FROM task");
    jdbc.update("DELETE FROM source_route");
    jdbc.update("DELETE FROM work"); // other ITs leave works that refer to a source (shared database, any class order)
    jdbc.update("DELETE FROM source");
  }

  private long htmlRoute(long sourceId, String config) {
    return jdbc.queryForObject("INSERT INTO source_route (source_id, layer, config, status, origin) VALUES "
        + "(?, 'HTML', ?::jsonb, 'ACTIVE', 'SEED') RETURNING id", Long.class, sourceId, config);
  }

  @Test
  void htmlCronSkipsZobodat() {
    long source = jdbc.queryForObject("INSERT INTO source (issn_l, title, tier, origin, active, onboarded_at) VALUES "
        + "('1175-5326', 'J', 'FOLLOWED', 'MANUAL', true, now()) RETURNING id", Long.class);
    long zobodat = htmlRoute(source, "{\"adapter\":\"zobodat\",\"series\":21619}");
    long bje = htmlRoute(source, "{\"adapter\":\"bje\"}");
    long other = htmlRoute(source, "{\"adapter\":\"kr-coleoptera\"}");
    MockEnvironment env = new MockEnvironment().withProperty("garrulus.harvest.enabled", "true");
    LayerScheduler scheduler = new LayerScheduler(routes, sources, runs, tasks, queue,
        Clock.fixed(Instant.parse("2026-12-18T07:00:00Z"), ZoneOffset.UTC), env);

    scheduler.html();

    // the weekly series job queues the visits of ZOBODAT routes itself, when a volume is new
    assertThat(jdbc.queryForList("SELECT (payload->>'routeId')::bigint FROM task WHERE type = 'HARVEST_HTML'", Long.class))
        .containsExactlyInAnyOrder(bje, other).doesNotContain(zobodat);
  }
}

package org.catalogueoflife.garrulus.store.route;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import java.util.List;
import org.catalogueoflife.garrulus.store.AbstractPostgresIT;
import org.catalogueoflife.garrulus.store.source.Source;
import org.catalogueoflife.garrulus.store.source.SourceMapper;
import org.catalogueoflife.garrulus.store.task.TaskMapper;
import org.catalogueoflife.garrulus.store.task.TaskPriority;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DuplicateKeyException;

class SourceRouteMapperIT extends AbstractPostgresIT {

  @Autowired SourceMapper sources;
  @Autowired SourceRouteMapper routes;
  @Autowired TaskMapper tasks;

  private long source(String oa) {
    return sources.upsertSeed(new Source(null, oa, "1111-2222", List.of("1111-2222"), "T", "Pub", "host", true, true,
        "FOLLOWED", "SEED_TOPIC", "{}", true, List.of("sf"), "sf", null, List.of(), "{}", List.of(), "GOLD", "DE", null,
        null, 50, null, null, null, null, "SEED"));
  }

  private static SourceRoute route(long sourceId, String layer, String config) {
    return new SourceRoute(0L, sourceId, layer, config, "PENDING", "SEED", null, null, null, null, null, null);
  }

  @Test
  void insertAndListByStatus() {
    long s = source("S-route-1");
    long a = routes.insert(route(s, "OAI", "{\"url\":\"https://a\"}"));
    long b = routes.insert(route(s, "EUROPEPMC", "{\"journal\":\"x\"}"));
    routes.setStatus(b, "ACTIVE", null);
    SourceRoute got = routes.get(a);
    assertThat(got.sourceId()).isEqualTo(s);
    assertThat(got.status()).isEqualTo("PENDING");
    assertThat(got.config()).contains("url");
    assertThat(got.created()).isNotNull();
    assertThat(routes.forSource(s)).extracting(SourceRoute::id).containsExactly(a, b);
    assertThat(routes.listByStatus("OAI", "PENDING", 10)).extracting(SourceRoute::id).contains(a).doesNotContain(b);
    assertThat(routes.listByStatus(null, "ACTIVE", 10)).extracting(SourceRoute::id).contains(b);

    Instant now = Instant.now();
    assertThat(routes.setVerified(a, now)).isEqualTo(1);
    assertThat(routes.markOk(a, now)).isEqualTo(1);
    assertThat(routes.setOnboarded(a, now)).isEqualTo(1);
    assertThat(routes.setBackfilled(a, now)).isEqualTo(1);
    SourceRoute done = routes.get(a);
    assertThat(done.verifiedAt()).isNotNull();
    assertThat(done.lastOk()).isNotNull();
    assertThat(done.onboardedAt()).isNotNull();
    assertThat(done.backfilledAt()).isNotNull();
  }

  @Test
  void deleteRemovesRouteAndItsHtmlState() {
    long id = routes.insert(route(source("S-route-del"), "HTML", "{\"adapter\":\"x\"}"));
    jdbc.update("INSERT INTO html_route (route_id) VALUES (?)", id);
    jdbc.update("INSERT INTO html_issue (route_id, issue_key, url) VALUES (?, 'v1', 'https://x/v1')", id);
    assertThat(routes.delete(id)).isEqualTo(1);
    assertThat(routes.get(id)).isNull();
    assertThat(jdbc.queryForObject("SELECT count(*) FROM html_route WHERE route_id = ?", Long.class, id)).isZero();
    assertThat(jdbc.queryForObject("SELECT count(*) FROM html_issue WHERE route_id = ?", Long.class, id)).isZero();
    assertThat(routes.delete(id)).isZero();
  }

  @Test
  void setStatusOverwritesError() {
    long id = routes.insert(route(source("S-route-2"), "OAI", "{}"));
    routes.setStatus(id, "BROKEN", "HTTP 500");
    assertThat(routes.get(id).lastError()).isEqualTo("HTTP 500");
    routes.setStatus(id, "ACTIVE", null);
    assertThat(routes.get(id).status()).isEqualTo("ACTIVE");
    assertThat(routes.get(id).lastError()).isNull();
  }

  @Test
  void uniquePerSourceLayerConfig() {
    long s = source("S-route-3");
    routes.insert(route(s, "OAI", "{\"a\": 1}"));
    assertThatThrownBy(() -> routes.insert(route(s, "OAI", "{\"a\":1}"))).isInstanceOf(DuplicateKeyException.class);
    routes.insert(route(s, "OAI", "{\"a\":2}"));
    routes.insert(route(s, "EUROPEPMC", "{\"a\":1}"));
  }

  @Test
  void insertIfAbsentReturnsNullOnConflict() {
    long s = source("S-route-4");
    Long a = routes.insertIfAbsent(route(s, "OAI", "{\"a\": 1}"));
    assertThat(a).isNotNull();
    assertThat(routes.insertIfAbsent(route(s, "OAI", "{\"a\":1}"))).isNull();
    assertThat(routes.forSource(s)).extracting(SourceRoute::id).containsExactly(a);
  }

  @Test
  void rolloutListsVerifiedRoutesOfWantedSourcesWithoutLiveHarvest() {
    long wanted = source("S-route-5");
    long candidate = sources.upsertSeed(new Source(null, "S-route-6", "3333-4444", List.of("3333-4444"), "T", "Pub",
        "host", true, true, "CANDIDATE", "SEED_TOPIC", "{}", true, List.of("sf"), "sf", null, List.of(), "{}",
        List.of(), "GOLD", "DE", null, null, 50, null, null, null, null, "SEED"));
    long ready = routes.insert(route(wanted, "OAI", "{\"r\":1}"));
    long running = routes.insert(route(wanted, "OAI", "{\"r\":2}"));
    long pending = routes.insert(route(wanted, "OAI", "{\"r\":3}"));
    long unwanted = routes.insert(route(candidate, "OAI", "{\"r\":4}"));
    for (long id : List.of(ready, running, unwanted)) routes.setStatus(id, "VERIFIED", null);
    tasks.insert("HARVEST_OAI", "{\"routeId\":" + running + ",\"mode\":\"ONBOARDING\"}", TaskPriority.REPROCESS,
        "rollout-test:" + running, null);
    List<Long> got = routes.listRollout(1000).stream().map(SourceRoute::id).toList();
    assertThat(got).contains(ready).doesNotContain(running, pending, unwanted);
    assertThat(routes.listRollout(1)).hasSize(1);
  }

  @Autowired org.springframework.jdbc.core.JdbcTemplate jdbc;

  @Test
  void rolloutSkipsRoutesWhoseOnboardingDiedSinceTheirVerification() {
    long wanted = source("S-route-7");
    long dead = routes.insert(route(wanted, "OAI", "{\"d\":1}"));
    routes.setStatus(dead, "VERIFIED", null);
    routes.setVerified(dead, java.time.Instant.now().minusSeconds(3600));
    tasks.insert("HARVEST_OAI", "{\"routeId\":" + dead + ",\"mode\":\"ONBOARDING\"}", TaskPriority.REPROCESS,
        "rollout-dead:" + dead, null);
    jdbc.update("UPDATE task SET state = 'DEAD', finished = now() WHERE dedup_key = ?", "rollout-dead:" + dead);
    // a dead pass does not block the routes after it night after night
    assertThat(routes.listRollout(1000)).extracting(SourceRoute::id).doesNotContain(dead);
    // verified again since: rolled out again
    routes.setVerified(dead, java.time.Instant.now().plusSeconds(60));
    assertThat(routes.listRollout(1000)).extracting(SourceRoute::id).contains(dead);
  }

  @Test
  void markOkClearsTheLastError() {
    long s = source("S-route-8");
    long id = routes.insert(route(s, "OAI", "{\"ok\":1}"));
    routes.setError(id, "HTTP 400");
    routes.markOk(id, java.time.Instant.now());
    assertThat(routes.get(id).lastError()).isNull();
    assertThat(routes.get(id).lastOk()).isNotNull();
  }

  @Test
  void httpStateRoundTrip() {
    long id = routes.insert(route(source("S-http"), "FEED", "{\"url\":\"https://a/feed\"}"));
    assertThat(routes.httpState(id)).isEqualTo(new SourceRouteMapper.HttpState(null, null));
    assertThat(routes.setHttpState(id, "\"abc\"", "Wed, 01 Jan 2025 00:00:00 GMT")).isEqualTo(1);
    assertThat(routes.httpState(id)).isEqualTo(
        new SourceRouteMapper.HttpState("\"abc\"", "Wed, 01 Jan 2025 00:00:00 GMT"));
    assertThat(routes.setHttpState(id, null, null)).isEqualTo(1);
    assertThat(routes.httpState(id)).isEqualTo(new SourceRouteMapper.HttpState(null, null));
    assertThat(routes.httpState(-1L)).isNull();
  }

  @Test
  void optOutShownInAdminRow() {
    long id = routes.insert(route(source("S-optout"), "FEED", "{\"url\":\"https://o/feed\"}"));
    assertThat(routes.adminList("FEED", null, "o/feed", 10, 0)).extracting(AdminRouteRow::id, AdminRouteRow::optOut)
        .containsExactly(org.assertj.core.groups.Tuple.tuple(id, null));
    assertThat(routes.setOptOut(id, "robots.txt")).isEqualTo(1);
    assertThat(routes.adminList("FEED", null, "o/feed", 10, 0).get(0).optOut()).isEqualTo("robots.txt");
    assertThat(routes.setOptOut(id, null)).isEqualTo(1);
    assertThat(routes.adminList("FEED", null, "o/feed", 10, 0).get(0).optOut()).isNull();
  }

  private static final String MULTI = "{\"url\":\"https://pub.example/feed\",\"scope\":\"multi\"}";

  @Test
  void publisherFeedHasNoSource() {
    long id = routes.insertPublisherFeed(MULTI, "ADMIN");
    SourceRoute got = routes.get(id);
    assertThat(got.sourceId()).isNull();
    assertThat(got.layer()).isEqualTo("FEED");
    assertThat(got.status()).isEqualTo("PENDING");
    assertThat(got.origin()).isEqualTo("ADMIN");
    assertThat(routes.listByStatus("FEED", "PENDING", 1000)).extracting(SourceRoute::id).contains(id);
    var row = routes.adminList("FEED", null, "pub.example/feed", 10, 0);
    assertThat(row).hasSize(1);
    assertThat(row.get(0).id()).isEqualTo(id);
    assertThat(row.get(0).sourceId()).isNull();
    assertThat(row.get(0).sourceTitle()).isNull();
    assertThat(row.get(0).sourceTier()).isNull();
    assertThat(row.get(0).sourceActive()).isNull();
    assertThat(row.get(0).sourcePublicationStatus()).isNull();
    assertThat(routes.adminCount("FEED", null, "pub.example/feed")).isEqualTo(1);
    assertThat(routes.findPublisherFeedByUrl("https://pub.example/feed").id()).isEqualTo(id);
    assertThat(routes.findPublisherFeedByUrl("https://pub.example/other")).isNull();
  }

  @Test
  void findFeedByUrlFindsJournalAndPublisherFeeds() {
    long journal = routes.insert(route(source("S-find-feed"), "FEED", "{\"url\":\"https://both.example/feed\"}"));
    long publisher = routes.insertPublisherFeed(
        "{\"url\":\"https://both.example/feed\",\"scope\":\"multi\"}", "ADMIN");
    routes.insert(route(source("S-find-oai"), "OAI", "{\"url\":\"https://both.example/feed\"}"));
    assertThat(routes.findFeedByUrl("https://both.example/feed")).extracting(SourceRoute::id)
        .containsExactlyInAnyOrder(journal, publisher);
    assertThat(routes.findFeedByUrl("https://none.example/feed")).isEmpty();
  }

  @Test
  void sourceLessRouteOnlyForMultiFeeds() {
    assertThatThrownBy(() -> jdbc.update(
        "INSERT INTO source_route (source_id, layer, config, origin) VALUES (NULL, 'OAI', '{\"scope\":\"multi\"}', 'ADMIN')"))
        .isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
    assertThatThrownBy(() -> jdbc.update(
        "INSERT INTO source_route (source_id, layer, config, origin) VALUES (NULL, 'FEED', '{\"url\":\"https://x/f\"}', 'ADMIN')"))
        .isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
    assertThatThrownBy(() -> jdbc.update(
        "INSERT INTO source_route (source_id, layer, config, origin) VALUES (NULL, 'FEED', '{\"scope\":\"journal\"}', 'ADMIN')"))
        .isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
  }

  @Test
  void samePublisherUrlTwiceRefused() {
    String url = "{\"url\":\"https://twice.example/feed\",\"scope\":\"multi\"}";
    routes.insertPublisherFeed(url, "ADMIN");
    assertThatThrownBy(() -> routes.insertPublisherFeed(
        "{\"scope\":\"multi\",\"url\":\"https://twice.example/feed\"}", "ADMIN"))
        .isInstanceOf(DuplicateKeyException.class);
  }

  @Test
  void feedOriginAccepted() {
    long id = sources.upsertSeed(new Source(null, "S-origin-feed", "5555-6666", List.of("5555-6666"), "T", "Pub", "host",
        true, true, "CANDIDATE", "FEED", "{}", true, List.of("sf"), "sf", null, List.of(), "{}", List.of(), "GOLD", "DE",
        null, null, 50, null, null, null, null, "SEED"));
    assertThat(sources.get(id).origin()).isEqualTo("FEED");
  }
}

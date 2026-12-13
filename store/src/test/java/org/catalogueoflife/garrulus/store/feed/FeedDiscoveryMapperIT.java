package org.catalogueoflife.garrulus.store.feed;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import org.catalogueoflife.garrulus.store.AbstractPostgresIT;
import org.catalogueoflife.garrulus.store.route.SourceRoute;
import org.catalogueoflife.garrulus.store.route.SourceRouteMapper;
import org.catalogueoflife.garrulus.store.source.Source;
import org.catalogueoflife.garrulus.store.source.SourceMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;

class FeedDiscoveryMapperIT extends AbstractPostgresIT {

  @Autowired FeedDiscoveryMapper discoveries;
  @Autowired SourceMapper sources;
  @Autowired SourceRouteMapper routes;
  @Autowired JdbcTemplate jdbc;

  @BeforeEach
  void clean() {
    jdbc.update("DELETE FROM work");
    jdbc.update("DELETE FROM source");
  }

  private long source(String oa, String tier) {
    return sources.upsertSeed(new Source(null, oa, "1111-2222", List.of("1111-2222"), "T " + oa, "Pub", "host", true,
        true, tier, "SEED_TOPIC", "{}", true, List.of("sf"), "sf", null, List.of(), "{}", List.of(), "GOLD", "DE", null,
        null, 50, null, null, null, null, "SEED"));
  }

  private long route(long sourceId, String layer, String url, String status) {
    long id = routes.insert(new SourceRoute(0L, sourceId, layer, "{\"url\":\"" + url + "\"}", "PENDING", "SEED", null,
        null, null, null, null, null));
    if (!"PENDING".equals(status)) {
      routes.setStatus(id, status, null);
    }
    return id;
  }

  @Test
  void upsertAndDue() {
    long followed = source("S-fd-1", "FOLLOWED");
    long broad = source("S-fd-2", "FOLLOWED");
    long candidate = source("S-fd-3", "CANDIDATE");
    long inactive = source("S-fd-4", "FOLLOWED");
    jdbc.update("UPDATE source SET active = false WHERE id = ?", inactive);
    long ceased = source("S-fd-5", "FOLLOWED");
    jdbc.update("UPDATE source SET publication_status = 'CEASED' WHERE id = ?", ceased);
    long pending = source("S-fd-6", "FOLLOWED");
    route(pending, "FEED", "https://a/feed", "PENDING");
    long verified = source("S-fd-7", "FOLLOWED");
    route(verified, "FEED", "https://b/feed", "VERIFIED");
    long active = source("S-fd-8", "FOLLOWED");
    route(active, "FEED", "https://c/feed", "ACTIVE");
    long paused = source("S-fd-9", "FOLLOWED");
    route(paused, "FEED", "https://d/feed", "PAUSED");
    long broken = source("S-fd-10", "FOLLOWED");
    route(broken, "FEED", "https://e/feed", "BROKEN");
    long otherLayer = source("S-fd-11", "FOLLOWED");
    route(otherLayer, "OAI", "https://f/oai", "ACTIVE");

    // followed, not ceased, without a feed route in PENDING/VERIFIED/ACTIVE (a PAUSED or BROKEN one does not count)
    List<Long> expected = List.of(followed, broad, paused, broken, otherLayer);
    assertThat(discoveries.followedWithoutFeedRoute(0, 100)).containsExactlyElementsOf(expected);
    assertThat(discoveries.followedWithoutFeedRoute(0, 2)).containsExactly(followed, broad);
    assertThat(discoveries.followedWithoutFeedRoute(broad, 100)).containsExactly(paused, broken, otherLayer);

    // the outcome row
    assertThat(discoveries.get(followed)).isNull();
    Instant t = Instant.now().truncatedTo(ChronoUnit.MILLIS);
    assertThat(discoveries.upsert(followed, t, "NO_FEED", "[]")).isEqualTo(1);
    FeedDiscovery got = discoveries.get(followed);
    assertThat(got.sourceId()).isEqualTo(followed);
    assertThat(got.runAt()).isEqualTo(t);
    assertThat(got.outcome()).isEqualTo("NO_FEED");
    assertThat(got.candidatesJson()).isEqualTo("[]");
    assertThat(discoveries.upsert(followed, t.plusSeconds(1), "NONE_BELONGS", "[{\"url\":\"https://x/feed\"}]"))
        .isEqualTo(1);
    FeedDiscovery again = discoveries.get(followed);
    assertThat(again.outcome()).isEqualTo("NONE_BELONGS");
    assertThat(again.runAt()).isEqualTo(t.plusSeconds(1));
    assertThat(again.candidatesJson()).contains("https://x/feed");
    assertThatThrownBy(() -> discoveries.upsert(followed, t, "SOMETHING", "[]"))
        .isInstanceOf(DataIntegrityViolationException.class);

    // monthly: only rows of the same set; REFUSED older than refusedBefore, the others older than retryBefore
    Instant now = Instant.now();
    Instant old = now.minus(40, ChronoUnit.DAYS);
    discoveries.upsert(followed, old, "NO_FEED", "[]");
    discoveries.upsert(broad, old, "ROUTE_ADDED", "[]");
    discoveries.upsert(paused, old, "REFUSED", "[]");
    discoveries.upsert(broken, now.minus(5, ChronoUnit.DAYS), "UNCONFIRMED", "[]");
    discoveries.upsert(otherLayer, now.minus(10, ChronoUnit.DAYS), "REFUSED", "[]");
    discoveries.upsert(pending, old, "NO_FEED", "[]");
    Instant retryBefore = now.minus(30, ChronoUnit.DAYS);
    Instant refusedBefore = now.minus(7, ChronoUnit.DAYS);
    assertThat(discoveries.dueForMonthly(retryBefore, refusedBefore, 100))
        .containsExactlyInAnyOrder(followed, paused, otherLayer);
    assertThat(discoveries.dueForMonthly(retryBefore, refusedBefore, 2)).hasSize(2);
    // the candidate, inactive and ceased journals never come up
    discoveries.upsert(candidate, old, "NO_FEED", "[]");
    discoveries.upsert(inactive, old, "NO_FEED", "[]");
    discoveries.upsert(ceased, old, "NO_FEED", "[]");
    assertThat(discoveries.dueForMonthly(retryBefore, refusedBefore, 100))
        .containsExactlyInAnyOrder(followed, paused, otherLayer);
  }

  @Test
  void dueForMonthlyIgnoresJournalsWithoutRow() {
    long a = source("S-fd-20", "FOLLOWED");
    assertThat(discoveries.followedWithoutFeedRoute(0, 100)).contains(a);
    assertThat(discoveries.dueForMonthly(Instant.now(), Instant.now(), 100)).doesNotContain(a);
  }

  @Test
  void rowGoesWithTheSource() {
    long a = source("S-fd-30", "FOLLOWED");
    discoveries.upsert(a, Instant.now(), "NO_FEED", "[]");
    jdbc.update("DELETE FROM source WHERE id = ?", a);
    assertThat(discoveries.get(a)).isNull();
  }
}

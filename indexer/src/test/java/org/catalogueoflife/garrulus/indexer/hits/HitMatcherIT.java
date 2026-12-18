package org.catalogueoflife.garrulus.indexer.hits;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import org.catalogueoflife.garrulus.indexer.AbstractPostgresIT;
import org.catalogueoflife.garrulus.store.account.Subscription;
import org.catalogueoflife.garrulus.store.account.SubscriptionMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

class HitMatcherIT extends AbstractPostgresIT {

  @Autowired JdbcTemplate jdbc;
  @Autowired SubscriptionMapper subs;
  @Autowired HitMatcher matcher;

  long user;

  @BeforeEach
  void clean() {
    jdbc.update("DELETE FROM hit");
    jdbc.update("DELETE FROM subscription");
    jdbc.update("DELETE FROM app_user");
    jdbc.update("DELETE FROM work");
    jdbc.update("DELETE FROM collection");
    user = jdbc.queryForObject("INSERT INTO app_user (email) VALUES ('hm@example.org') RETURNING id", Long.class);
  }

  private long source() {
    return jdbc.queryForObject("INSERT INTO source (title, origin) VALUES ('J', 'MANUAL') RETURNING id", Long.class);
  }

  private long work(long source) {
    LocalDate d = LocalDate.now(ZoneOffset.UTC).minusDays(3);
    return jdbc.queryForObject("INSERT INTO work (doi, title, origin, state, text_level, publication_date, year, "
        + "source_id, indexed_at, first_indexed_at) VALUES ('10.1/' || nextval('work_id_seq'), 't', 'LIVE', 'INDEXED', "
        + "'ABSTRACT_ONLY', ?, ?, ?, now(), now()) RETURNING id", Long.class, java.sql.Date.valueOf(d), d.getYear(), source);
  }

  private void collection(String slug, long... members) {
    long c = jdbc.queryForObject("INSERT INTO collection (slug, title) VALUES (?, ?) RETURNING id", Long.class, slug, slug);
    for (long m : members) {
      jdbc.update("INSERT INTO collection_source (collection_id, source_id, origin) VALUES (?, ?, 'ADMIN')", c, m);
    }
  }

  private long follow(String type, String target) {
    return subs.insert(new Subscription(null, user, type, target, null, false, false, true, false, "{}", null, null,
        false, null));
  }

  @Test
  void collectionFollowGetsHit() {
    long in = source();
    long out = source();
    collection("zobodat", in);
    collection("other", out);
    long sub = follow("COLLECTION", "zobodat");
    follow("COLLECTION", "other");
    long win = work(in);
    long wout = work(out);

    assertThat(matcher.matching(win)).extracting(m -> m.s().id()).contains(sub).hasSize(1);
    // a work of a journal in another collection only matches that collection's follow
    assertThat(matcher.matching(wout)).extracting(m -> m.s().id()).doesNotContain(sub).hasSize(1);
    // not a member any more: no match
    jdbc.update("DELETE FROM collection_source WHERE source_id = ?", in);
    assertThat(matcher.matching(win)).isEmpty();
  }
}

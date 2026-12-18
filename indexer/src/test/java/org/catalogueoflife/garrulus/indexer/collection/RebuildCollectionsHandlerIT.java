package org.catalogueoflife.garrulus.indexer.collection;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.catalogueoflife.garrulus.indexer.AbstractPostgresIT;
import org.catalogueoflife.garrulus.store.collection.Collection;
import org.catalogueoflife.garrulus.store.collection.CollectionMapper;
import org.catalogueoflife.garrulus.store.task.Task;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

class RebuildCollectionsHandlerIT extends AbstractPostgresIT {

  @Autowired JdbcTemplate jdbc;
  @Autowired CollectionMapper collections;
  @Autowired RebuildCollectionsHandler handler;

  private long seq;

  @BeforeEach
  void clean() {
    jdbc.update("DELETE FROM subscription WHERE type = 'COLLECTION'");
    jdbc.update("DELETE FROM collection");
    jdbc.execute("TRUNCATE source CASCADE");
  }

  private long journal(String host, boolean followed) {
    return jdbc.queryForObject("INSERT INTO source (issn_l, title, host, tier, origin, active) VALUES (?, ?, ?, ?, 'MANUAL', true) "
        + "RETURNING id", Long.class, null, "J" + (seq++), host, followed ? "FOLLOWED" : "CANDIDATE");
  }

  private void run() {
    try {
      handler.handle(null);
    } catch (Exception e) {
      throw new IllegalStateException(e);
    }
  }

  private long curated(String slug, String... rules) {
    long id = collections.insert(new Collection(0, slug, "CURATED", null, slug, null, null, false));
    collections.setRules(id, List.of(rules));
    return id;
  }

  @Test
  void domainWithThreePublicJournalsGetsCollection() {
    long a = journal("link.springer.com", true);
    long b = journal("www.springer.com", true);
    long c = journal("springer.com", true);
    run();
    Collection col = collections.bySlug("springer-com");
    assertThat(col).isNotNull();
    assertThat(col.kind()).isEqualTo("DOMAIN");
    assertThat(col.domain()).isEqualTo("springer.com");
    assertThat(col.title()).isEqualTo("springer.com");
    assertThat(col.description()).isEqualTo("Journals whose website is on springer.com");
    assertThat(collections.memberIds(col.id())).containsExactly(a, b, c);
    assertThat(collections.memberOrigin(col.id(), a)).isEqualTo("DOMAIN");
  }

  @Test
  void twoJournalsNoCollection() {
    journal("a.example.org", true);
    journal("b.example.org", true);
    journal("c.example.org", false);
    journal(null, true);
    run();
    assertThat(collections.list("DOMAIN")).isEmpty();
  }

  @Test
  void membersIncludeNonPublic() {
    long a = journal("a.nature.com", true);
    long b = journal("b.nature.com", true);
    long c = journal("c.nature.com", true);
    long d = journal("d.nature.com", false);
    jdbc.update("UPDATE source SET active = false WHERE id = ?", b);
    long e = journal("e.nature.com", true);
    run();
    Collection col = collections.bySlug("nature-com");
    assertThat(col).isNotNull();
    assertThat(collections.memberIds(col.id())).containsExactly(a, b, c, d, e);
    assertThat(collections.publicMemberCount(col.id())).isEqualTo(3);
  }

  @Test
  void adminTitleKept() {
    journal("a.pensoft.net", true);
    journal("b.pensoft.net", true);
    journal("c.pensoft.net", true);
    run();
    Collection col = collections.bySlug("pensoft-net");
    collections.update(new Collection(col.id(), col.slug(), col.kind(), col.domain(), "Pensoft", "Our own text", null, true));
    run();
    Collection after = collections.bySlug("pensoft-net");
    assertThat(after.title()).isEqualTo("Pensoft");
    assertThat(after.description()).isEqualTo("Our own text");
    assertThat(after.titleSetByAdmin()).isTrue();
  }

  @Test
  void ruleAddsAndRemoves() {
    long a = journal("a.springer.com", true);
    long b = journal("b.biomedcentral.com", false);
    long other = journal("x.example.org", true);
    long adminAdded = journal("y.example.org", true);
    long cur = curated("publishers", "springer.com", "biomedcentral.com");
    collections.addMember(cur, adminAdded, "ADMIN");
    run();
    assertThat(collections.memberIds(cur)).containsExactly(a, b, adminAdded);
    assertThat(collections.memberOrigin(cur, a)).isEqualTo("RULE");
    assertThat(collections.memberOrigin(cur, adminAdded)).isEqualTo("ADMIN");
    assertThat(collections.memberOrigin(cur, other)).isNull();

    collections.setRules(cur, List.of("springer.com"));
    jdbc.update("UPDATE source SET host = 'z.example.org' WHERE id = ?", a);
    long a2 = journal("c.springer.com", true);
    run();
    assertThat(collections.memberIds(cur)).containsExactlyInAnyOrder(a2, adminAdded);
    run(); // idempotent
    assertThat(collections.memberIds(cur)).containsExactlyInAnyOrder(a2, adminAdded);
  }

  @Test
  void exclusionRespected() {
    long a = journal("a.springer.com", true);
    long b = journal("b.springer.com", true);
    long c = journal("c.springer.com", true);
    long cur = curated("publishers", "springer.com");
    collections.exclude(cur, b);
    run();
    assertThat(collections.memberIds(cur)).containsExactly(a, c);
    // the DOMAIN collection has no exclusions of its own
    assertThat(collections.memberIds(collections.bySlug("springer-com").id())).containsExactly(a, b, c);
  }

  @Test
  void domainCollectionKeptWhenEmpty() {
    long a = journal("a.springer.com", true);
    long b = journal("b.springer.com", true);
    long c = journal("c.springer.com", true);
    run();
    Collection col = collections.bySlug("springer-com");
    assertThat(collections.memberIds(col.id())).hasSize(3);
    jdbc.update("UPDATE source SET host = NULL WHERE id IN (?, ?, ?)", a, b, c);
    run();
    assertThat(collections.bySlug("springer-com")).isNotNull();
    assertThat(collections.memberIds(col.id())).isEmpty();
  }

  @Test
  void curatedSlugTakenGivesDomainSuffix() {
    curated("springer-com");
    journal("a.springer.com", true);
    journal("b.springer.com", true);
    journal("c.springer.com", true);
    run();
    Collection col = collections.bySlug("springer-com-domain");
    assertThat(col).isNotNull();
    assertThat(col.domain()).isEqualTo("springer.com");
    run(); // found again by domain, not created twice
    assertThat(collections.list("DOMAIN")).hasSize(1);
  }

  @Test
  void tooLongSlugSkipped() {
    String d = "a-very-long-registrable-domain-name-for-a-publisher.com";
    for (int i = 0; i < 3; i++) journal("j" + i + "." + d, true);
    journal("a.nature.com", true);
    journal("b.nature.com", true);
    journal("c.nature.com", true);
    run();
    assertThat(collections.list("DOMAIN")).extracting(Collection::domain).containsExactly("nature.com");
  }
}

package org.catalogueoflife.garrulus.store.collection;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;

import java.util.List;
import java.util.UUID;
import org.catalogueoflife.garrulus.store.AbstractPostgresIT;
import org.catalogueoflife.garrulus.store.source.SourceMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

class CollectionMapperIT extends AbstractPostgresIT {

  @Autowired CollectionMapper collections;
  @Autowired SourceMapper sources;
  @Autowired JdbcTemplate jdbc;

  private long journal(String title) {
    return jdbc.queryForObject("INSERT INTO source (title, origin) VALUES (?, 'MANUAL') RETURNING id", Long.class, title);
  }

  private long collection(String kind, String domain) {
    String slug = "c-" + UUID.randomUUID().toString().substring(0, 8);
    return collections.insert(new Collection(0, slug, kind, domain, "Title " + slug, null, null, false));
  }

  private long user() {
    return jdbc.queryForObject("INSERT INTO app_user (orcid, email, display_name) VALUES (?, ?, 'U') RETURNING id",
        Long.class, UUID.randomUUID().toString(), UUID.randomUUID() + "@example.org");
  }

  private long curated() {
    return collection("CURATED", null);
  }

  @Test
  void insertAndFindBySlug() {
    String slug = "springer-" + UUID.randomUUID().toString().substring(0, 8);
    long id = collections.insert(new Collection(0, slug, "CURATED", null, "Springer", "Journals", "https://example.org", true));
    assertThat(id).isPositive();
    Collection c = collections.bySlug(slug);
    assertThat(c).isEqualTo(new Collection(id, slug, "CURATED", null, "Springer", "Journals", "https://example.org", true));
    assertThat(collections.bySlug("no-such-collection")).isNull();
    assertThat(collections.list("CURATED")).extracting(Collection::slug).contains(slug);
    assertThat(collections.list(null)).extracting(Collection::slug).contains(slug);
    assertThat(collections.list("DOMAIN")).extracting(Collection::slug).doesNotContain(slug);

    collections.update(new Collection(id, slug, "CURATED", null, "Springer Nature", null, null, false));
    Collection u = collections.bySlug(slug);
    assertThat(u.title()).isEqualTo("Springer Nature");
    assertThat(u.description()).isNull();
    assertThat(u.titleSetByAdmin()).isFalse();
  }

  @Test
  void domainCollectionsHaveAUniqueDomain() {
    String domain = "d" + UUID.randomUUID().toString().substring(0, 8) + ".org";
    collection("DOMAIN", domain);
    assertThatCode(() -> collection("DOMAIN", domain)).isInstanceOf(Exception.class);
  }

  @Test
  void kindAndDomainGoTogether() {
    assertThatCode(() -> collection("DOMAIN", null)).isInstanceOf(Exception.class);
    assertThatCode(() -> collection("CURATED", "curated-with-domain.org")).isInstanceOf(Exception.class);
  }

  @Test
  void slugFormatAndLengthAreChecked() {
    for (String bad : List.of("Bad_Slug", "-lead", "trail-", "dou--ble", "has space", "",
        "a".repeat(41))) {
      assertThatCode(() -> collections.insert(new Collection(0, bad, "CURATED", null, "T", null, null, false)))
          .as(bad).isInstanceOf(Exception.class);
    }
    String ok = "a".repeat(40);
    assertThat(collections.insert(new Collection(0, ok, "CURATED", null, "T", null, null, false))).isPositive();
  }

  @Test
  void replaceMembersKeepsAdminMembers() {
    long c = curated();
    long s1 = journal("Rep A1"), s2 = journal("Rep A2"), s3 = journal("Rep A3"), s4 = journal("Rep A4");
    collections.addMember(c, s1, "ADMIN");
    collections.addMember(c, s2, "RULE");
    collections.addMember(c, s3, "RULE");
    collections.replaceMembers(c, "RULE", List.of(s3, s4));
    assertThat(collections.memberIds(c)).containsExactlyInAnyOrder(s1, s3, s4);
    // the member that stays keeps its origin; an ADMIN member is not turned into a RULE member
    collections.replaceMembers(c, "RULE", List.of(s1));
    assertThat(collections.memberIds(c)).containsExactlyInAnyOrder(s1);
    assertThat(jdbc.queryForObject("SELECT origin FROM collection_source WHERE collection_id = ? AND source_id = ?",
        String.class, c, s1)).isEqualTo("ADMIN");
  }

  @Test
  void memberOriginOfAMemberOrNull() {
    long c = curated();
    long s1 = journal("Org A1"), s2 = journal("Org A2");
    collections.addMember(c, s1, "ZOBODAT");
    assertThat(collections.memberOrigin(c, s1)).isEqualTo("ZOBODAT");
    assertThat(collections.memberOrigin(c, s2)).isNull();
  }

  @Test
  void replaceMembersSkipsExclusions() {
    long c = curated();
    long s1 = journal("Rep E1"), s3 = journal("Rep E3"), s4 = journal("Rep E4");
    collections.addMember(c, s1, "ADMIN");
    collections.addMember(c, s3, "RULE");
    collections.exclude(c, s4);
    assertThat(collections.exclusions(c)).containsExactly(s4);
    collections.replaceMembers(c, "RULE", List.of(s3, s4));
    assertThat(collections.memberIds(c)).containsExactlyInAnyOrder(s1, s3);
    collections.unexclude(c, s4);
    assertThat(collections.exclusions(c)).isEmpty();
    collections.replaceMembers(c, "RULE", List.of(s3, s4));
    assertThat(collections.memberIds(c)).containsExactlyInAnyOrder(s1, s3, s4);
  }

  @Test
  void replaceMembersWithAnEmptyListRemovesAllOfThatOrigin() {
    long c = curated();
    long s1 = journal("Rep Z1"), s2 = journal("Rep Z2");
    collections.addMember(c, s1, "ADMIN");
    collections.addMember(c, s2, "DOMAIN");
    collections.replaceMembers(c, "DOMAIN", List.of());
    assertThat(collections.memberIds(c)).containsExactly(s1);
  }

  @Test
  void addAndRemoveMemberAndForSource() {
    long c1 = curated(), c2 = curated();
    long s = journal("Member S");
    collections.addMember(c1, s, "ADMIN");
    collections.addMember(c1, s, "RULE");
    collections.addMember(c2, s, "ADMIN");
    assertThat(collections.memberIds(c1)).containsExactly(s);
    assertThat(collections.forSource(s)).extracting(Collection::id).containsExactlyInAnyOrder(c1, c2);
    collections.removeMember(c1, s);
    assertThat(collections.memberIds(c1)).isEmpty();
    assertThat(collections.forSource(s)).extracting(Collection::id).containsExactly(c2);
  }

  @Test
  void publicMemberCountCountsActiveFollowedJournalsOnly() {
    long c = curated();
    long pub = journal("Count public"), cand = journal("Count candidate"), inactive = journal("Count inactive");
    jdbc.update("UPDATE source SET tier = 'FOLLOWED', active = true WHERE id = ?", pub);
    jdbc.update("UPDATE source SET tier = 'CANDIDATE', active = true WHERE id = ?", cand);
    jdbc.update("UPDATE source SET tier = 'FOLLOWED', active = false WHERE id = ?", inactive);
    for (long s : List.of(pub, cand, inactive)) collections.addMember(c, s, "ADMIN");
    assertThat(collections.memberIds(c)).hasSize(3);
    assertThat(collections.publicMemberCount(c)).isEqualTo(1);
  }

  @Test
  void rulesAreReplacedAsAWhole() {
    long c = curated();
    assertThat(collections.rules(c)).isEmpty();
    collections.setRules(c, List.of("springer.com", "biomedcentral.com"));
    assertThat(collections.rules(c)).containsExactly("biomedcentral.com", "springer.com");
    collections.setRules(c, List.of("nature.com"));
    assertThat(collections.rules(c)).containsExactly("nature.com");
    collections.setRules(c, List.of());
    assertThat(collections.rules(c)).isEmpty();
  }

  @Test
  void deleteRemovesFollows() {
    String slug = "del-" + UUID.randomUUID().toString().substring(0, 8);
    long c = collections.insert(new Collection(0, slug, "CURATED", null, "Del", null, null, false));
    long other = curated();
    long s = journal("Delete member");
    collections.addMember(other, s, "ADMIN");
    collections.addMember(c, s, "ADMIN");
    collections.setRules(c, List.of("x.org"));
    collections.exclude(c, s);
    long user = user();
    jdbc.update("INSERT INTO subscription (user_id, type, target) VALUES (?, 'COLLECTION', ?)", user, slug);
    jdbc.update("INSERT INTO subscription (user_id, type, target) VALUES (?, 'COLLECTION', ?)", user, "keep-" + slug);
    collections.delete(c);
    assertThat(collections.bySlug(slug)).isNull();
    assertThat(jdbc.queryForObject("SELECT count(*) FROM subscription WHERE type = 'COLLECTION' AND target = ?",
        Integer.class, slug)).isZero();
    assertThat(jdbc.queryForObject("SELECT count(*) FROM subscription WHERE target = ?", Integer.class,
        "keep-" + slug)).isEqualTo(1);
    assertThat(jdbc.queryForObject("SELECT count(*) FROM collection_source WHERE collection_id = ?", Integer.class, c))
        .isZero();
    assertThat(collections.memberIds(other)).containsExactly(s);
  }

  @Test
  void mergeMovesMembership() {
    long c1 = curated(), c2 = curated(), c3 = curated();
    long s7 = journal("Merge keep"), s8 = journal("Merge away");
    collections.addMember(c1, s7, "ADMIN");
    collections.addMember(c1, s8, "RULE");   // both are members: one row for 7 remains
    collections.addMember(c2, s8, "ADMIN");  // only 8: moves to 7
    collections.addMember(c3, s7, "ADMIN");
    sources.moveToHolder(s8, s7);
    assertThat(collections.memberIds(c1)).containsExactly(s7);
    assertThat(collections.memberIds(c2)).containsExactly(s7);
    assertThat(collections.memberIds(c3)).containsExactly(s7);
    assertThat(jdbc.queryForObject("SELECT count(*) FROM collection_source WHERE source_id = ?", Integer.class, s8))
        .isZero();
    assertThat(jdbc.queryForObject("SELECT origin FROM collection_source WHERE collection_id = ? AND source_id = ?",
        String.class, c1, s7)).isEqualTo("ADMIN");
  }

  /**
   * A membership of the loser in a collection that excludes the survivor is not copied; the loser's exclusions move to the
   * survivor (unless it is a member there) without a duplicate key, so an admin's removal survives the merge.
   */
  @Test
  void mergeRespectsAndMovesExclusions() {
    long c1 = curated(), c2 = curated(), c3 = curated(), c4 = curated();
    long keep = journal("Merge keep excl"), away = journal("Merge away excl");
    collections.exclude(c1, keep);
    collections.addMember(c1, away, "ZOBODAT"); // the survivor is excluded there: not copied
    collections.exclude(c2, away);               // only the loser excluded: moves to the survivor
    collections.exclude(c3, away);
    collections.exclude(c3, keep);               // both excluded: one row for the survivor
    collections.exclude(c4, away);
    collections.addMember(c4, keep, "ADMIN");    // the survivor is a member: its membership stands
    sources.moveToHolder(away, keep);
    assertThat(collections.memberIds(c1)).isEmpty();
    assertThat(collections.exclusions(c1)).containsExactly(keep);
    assertThat(collections.exclusions(c2)).containsExactly(keep);
    assertThat(collections.exclusions(c3)).containsExactly(keep);
    assertThat(collections.exclusions(c4)).isEmpty();
    assertThat(collections.memberIds(c4)).containsExactly(keep);
    assertThat(jdbc.queryForObject("SELECT count(*) FROM collection_exclusion WHERE source_id = ?", Integer.class, away))
        .isZero();
  }

  @Test
  void subscriptionTypeCollectionAccepted() {
    long user = user();
    assertThat(jdbc.update("INSERT INTO subscription (user_id, type, target) VALUES (?, 'COLLECTION', 'some-slug')", user))
        .isEqualTo(1);
    assertThatCode(() -> jdbc.update("INSERT INTO subscription (user_id, type, target) VALUES (?, 'BOGUS', 'x')", user))
        .isInstanceOf(Exception.class);
  }
}

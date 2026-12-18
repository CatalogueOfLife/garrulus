package org.catalogueoflife.garrulus.store.stats;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import org.catalogueoflife.garrulus.store.AbstractPostgresIT;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

class TaxonTreeMapperIT extends AbstractPostgresIT {

  private static final AtomicInteger SEQ = new AtomicInteger();
  // classification ids, top-level last, as CLB answers: Araneus diadematus < Araneus < Araneidae < Araneae < Animalia
  static final String CLS = "[{\"id\":\"G\",\"name\":\"Araneus\",\"rank\":\"genus\"},"
      + "{\"id\":\"F\",\"name\":\"Araneidae\",\"rank\":\"family\"},{\"id\":\"O\",\"name\":\"Araneae\",\"rank\":\"order\"},"
      + "{\"id\":\"K\",\"name\":\"Animalia\",\"rank\":\"kingdom\"}]";

  @Autowired StatsMapper stats;
  @Autowired TaxonTreeMapper tree;
  @Autowired JdbcTemplate jdbc;

  @BeforeEach
  void clean() {
    jdbc.execute("TRUNCATE work, source, name_string, xr_release, taxon_node, taxon_stats, source_taxon_stats CASCADE");
    jdbc.update("INSERT INTO xr_release (key, alias, current, state) VALUES (1, 'old', false, 'RETIRED'), (2, 'new', true, 'CURRENT')");
  }

  long nameString(String name) {
    return jdbc.queryForObject("INSERT INTO name_string (name, kind) VALUES (?, 'BINOMIAL') RETURNING id", Long.class,
        name + " " + SEQ.incrementAndGet());
  }

  void match(long ns, int release, String usageId, String usageName, String rank, String status, String cls) {
    jdbc.update("INSERT INTO name_match (name_string_id, hint_key, release_key, match_type, usage_id, usage_name, usage_rank, "
        + "usage_status, classification) VALUES (?, '', ?, 'exact', ?, ?, ?, ?, ?::jsonb)", ns, release, usageId, usageName,
        rank, status, cls);
  }

  long source() {
    return jdbc.queryForObject("INSERT INTO source (title, origin) VALUES ('J', 'MANUAL') RETURNING id", Long.class);
  }

  long work(int year, Long source) {
    return jdbc.queryForObject("INSERT INTO work (doi, title, year, state, origin, source_id, text_level) "
        + "VALUES (?, 't', ?, 'INDEXED', 'LIVE', ?, 'ABSTRACT_ONLY') RETURNING id", Long.class,
        "10.9/t" + SEQ.incrementAndGet(), year, source);
  }

  void name(long work, long ns, boolean onlyRef, String... path) {
    jdbc.update("INSERT INTO work_name (work_id, name_string_id, mention_count, body_count, in_title, in_abstract, in_heading, "
        + "only_reference, best_snippet, placement_method, usage_id, taxon_path, salience, main_subject) "
        + "VALUES (?, ?, 1, 1, false, false, false, ?, 's', 'MATCH', ?, ?, 0.5, false)", work, ns, onlyRef, path[0], path);
  }

  /** A name with acts outside the references. */
  void actName(long work, long ns, String... path) {
    jdbc.update("INSERT INTO work_name (work_id, name_string_id, mention_count, body_count, in_title, in_abstract, in_heading, "
        + "only_reference, best_snippet, placement_method, usage_id, taxon_path, salience, main_subject, act_types) "
        + "VALUES (?, ?, 1, 1, false, false, false, false, 's', 'MATCH', ?, ?, 0.5, false, '{SP_NOV}')", work, ns, path[0], path);
  }

  void ownActs(long work) {
    jdbc.update("UPDATE work SET has_acts = true WHERE id = ?", work);
  }

  @Test
  void actsCountOnlyWhereTheActIsOnANameUnderTheTaxon() {
    long mite = nameString("Araneus novus");
    match(mite, 2, "S", "Araneus novus", "species", "accepted", CLS);
    long plant = nameString("Annona squamosa");
    match(plant, 2, "P", "Annona squamosa", "species", "accepted",
        "[{\"id\":\"PG\",\"name\":\"Annona\",\"rank\":\"genus\"},{\"id\":\"PL\",\"name\":\"Plantae\",\"rank\":\"kingdom\"}]");
    long journal = source();
    // a new spider that names its host plant: the act is the spider's
    long described = work(2025, journal);
    ownActs(described);
    actName(described, mite, "S", "G", "F", "O", "K");
    name(described, plant, false, "P", "PG", "PL");
    // an act on a name of a work whose acts are not its own (cited only) counts nowhere
    long cited = work(2025, journal);
    actName(cited, mite, "S", "G", "F", "O", "K");
    rebuild();
    assertThat(tree.children(null, null, null, null, false)).containsExactly(
        new TaxonCount("K", "Animalia", "kingdom", 2L), new TaxonCount("PL", "Plantae", "kingdom", 1L));
    assertThat(tree.children(null, null, null, null, true)).containsExactly(new TaxonCount("K", "Animalia", "kingdom", 1L));
    assertThat(tree.children(null, null, 2025, 2025, true)).containsExactly(new TaxonCount("K", "Animalia", "kingdom", 1L));
    assertThat(tree.children(null, List.of(journal), null, null, true)).containsExactly(new TaxonCount("K", "Animalia", "kingdom", 1L));
    assertThat(tree.path("G", List.of(journal), null, null, true)).extracting(TaxonCount::works).containsExactly(1L, 1L, 1L, 1L);
    assertThat(tree.path("PG", null, null, null, true)).extracting(TaxonCount::works).containsExactly(0L, 0L);
  }

  @Test
  void anActFoundLaterIsCountedAtTheNextRebuild() {
    long sp = nameString("Araneus diadematus");
    match(sp, 2, "S", "Araneus diadematus", "species", "accepted", CLS);
    long journal = source();
    long w = work(2025, journal);
    actName(w, sp, "S", "G", "F", "O", "K");
    rebuild();
    assertThat(tree.children(null, List.of(journal), null, null, true)).isEmpty();
    ownActs(w);
    rebuild();
    assertThat(tree.children(null, List.of(journal), null, null, true)).containsExactly(new TaxonCount("K", "Animalia", "kingdom", 1L));
    assertThat(tree.children(null, null, null, null, true)).containsExactly(new TaxonCount("K", "Animalia", "kingdom", 1L));
  }

  void rebuild() {
    stats.rebuildTaxonNodes();
    stats.rebuildTaxonStats();
    stats.rebuildSourceTaxonStats();
  }

  @Test
  void nodesComeFromTheCurrentReleaseWithoutSynonyms() {
    long sp = nameString("Araneus diadematus");
    match(sp, 2, "S", "Araneus diadematus Clerck, 1757", "species", "accepted", CLS);
    long syn = nameString("Epeira diademata");
    // a synonym's classification starts with its accepted name
    match(syn, 2, "Y", "Epeira diademata", "species", "synonym",
        "[{\"id\":\"S\",\"name\":\"Araneus diadematus Clerck, 1757\",\"rank\":\"species\"}," + CLS.substring(1));
    long old = nameString("Old one");
    match(old, 1, "X", "Old one", "species", "accepted", "[{\"id\":\"OLDG\",\"name\":\"Oldgenus\",\"rank\":\"genus\"}]");
    stats.rebuildTaxonNodes();
    assertThat(jdbc.queryForList("SELECT id || '<' || coalesce(parent_id, '-') FROM taxon_node ORDER BY id", String.class))
        .containsExactly("F<O", "G<F", "K<-", "O<K", "S<G");
    assertThat(jdbc.queryForObject("SELECT name || '/' || rank FROM taxon_node WHERE id = 'S'", String.class))
        .isEqualTo("Araneus diadematus Clerck, 1757/species");
  }

  @Test
  void childrenCountedOverAllYearsOrAYearRange() {
    long sp = nameString("Araneus diadematus");
    match(sp, 2, "S", "Araneus diadematus", "species", "accepted", CLS);
    long w1 = work(2024, null);
    long w2 = work(2025, null);
    long w3 = work(2025, null);
    name(w1, sp, false, "S", "G", "F", "O", "K");
    name(w2, sp, false, "S", "G", "F", "O", "K");
    // a name in the references only counts nowhere
    name(w3, sp, true, "S", "G", "F", "O", "K");
    rebuild();
    assertThat(tree.children(null, null, null, null, false)).containsExactly(new TaxonCount("K", "Animalia", "kingdom", 2L));
    assertThat(tree.children("F", null, 2025, 2025, false)).containsExactly(new TaxonCount("G", "Araneus", "genus", 1L));
    assertThat(tree.children("F", null, 2026, null, false)).isEmpty();
    assertThat(tree.children("S", null, null, null, false)).isEmpty();
  }

  @Test
  void childrenOfAJournal() {
    long sp = nameString("Araneus diadematus");
    match(sp, 2, "S", "Araneus diadematus", "species", "accepted", CLS);
    long journal = source();
    long other = source();
    name(work(2024, journal), sp, false, "S", "G", "F", "O", "K");
    name(work(2025, journal), sp, false, "S", "G", "F", "O", "K");
    name(work(2025, other), sp, false, "S", "G", "F", "O", "K");
    rebuild();
    assertThat(tree.children("O", List.of(journal), null, null, false)).containsExactly(new TaxonCount("F", "Araneidae", "family", 2L));
    assertThat(tree.children("O", List.of(other), null, null, false)).containsExactly(new TaxonCount("F", "Araneidae", "family", 1L));
    assertThat(tree.children("O", null, null, null, false)).containsExactly(new TaxonCount("F", "Araneidae", "family", 3L));
  }

  @Test
  void journalCountsHoldNoForeignKeyThatWouldLockJournalsDuringTheRebuild() {
    assertThat(jdbc.queryForObject("SELECT count(*) FROM information_schema.table_constraints "
        + "WHERE table_name = 'source_taxon_stats' AND constraint_type = 'FOREIGN KEY'", Integer.class)).isZero();
  }

  @Test
  void anUnchangedRebuildWritesNothing() {
    long sp = nameString("Araneus diadematus");
    match(sp, 2, "S", "Araneus diadematus", "species", "accepted", CLS);
    name(work(2024, source()), sp, false, "S", "G", "F", "O", "K");
    rebuild();
    assertThat(stats.rebuildTaxonNodes()).isZero();
    assertThat(stats.rebuildSourceTaxonStats()).isZero();
  }

  @Test
  void pathRunsFromTheTopToTheTaxon() {
    long sp = nameString("Araneus diadematus");
    match(sp, 2, "S", "Araneus diadematus", "species", "accepted", CLS);
    long journal = source();
    name(work(2024, journal), sp, false, "S", "G", "F", "O", "K");
    rebuild();
    List<TaxonCount> path = tree.path("G", List.of(journal), null, null, false);
    assertThat(path).extracting(TaxonCount::id).containsExactly("K", "O", "F", "G");
    assertThat(path).extracting(TaxonCount::works).containsOnly(1L);
    assertThat(tree.path("NOPE", null, null, null, false)).isEmpty();
    // a taxon without papers here keeps its place with no count
    assertThat(tree.path("G", null, 2030, null, false)).extracting(TaxonCount::works).containsOnly((Long) null);
  }
}

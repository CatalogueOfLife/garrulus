package org.catalogueoflife.garrulus.indexer.stats;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import org.catalogueoflife.garrulus.indexer.AbstractPostgresIT;
import org.catalogueoflife.garrulus.store.task.Task;
import org.catalogueoflife.garrulus.store.task.TaskPriority;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

class SourceCategoriserIT extends AbstractPostgresIT {

  @Autowired JdbcTemplate jdbc;
  @Autowired SourceCategoriser handler;

  private final int year = LocalDate.now(ZoneOffset.UTC).getYear();
  private static long seq;

  @BeforeEach
  void clean() {
    jdbc.update("DELETE FROM work_name");
    jdbc.update("DELETE FROM work");
    jdbc.update("DELETE FROM source");
    jdbc.update("DELETE FROM task");
  }

  private long source(String tier) {
    return jdbc.queryForObject("INSERT INTO source (title, tier, origin, "
        + "taxgroups, codes) VALUES ('J' || ?, ?, 'MANUAL', '{Seed}', '{ICN}') RETURNING id",
        Long.class, seq++, tier);
  }

  private long work(long source, int y, boolean acts, String state) {
    return jdbc.queryForObject("INSERT INTO work (doi, title, origin, state, year, source_id, has_acts) "
        + "VALUES ('10.9/' || ?, 't', 'LIVE', ?, ?, ?, ?) RETURNING id", Long.class, "w" + (seq++), state, (short) y,
        source, acts);
  }

  private long name() {
    return name("SCIENTIFIC");
  }

  private long name(String kind) {
    return jdbc.queryForObject("INSERT INTO name_string (name, kind) VALUES ('N' || ?, ?) RETURNING id", Long.class,
        seq++, kind);
  }

  /** A name of the given kind in a work: in its title or abstract, or only in the body. */
  private void wnKind(long w, String kind, boolean title, boolean abs) {
    jdbc.update("INSERT INTO work_name (work_id, name_string_id, mention_count, body_count, in_title, in_abstract, "
        + "in_heading, only_reference, best_snippet, placement_method, salience, main_subject) "
        + "VALUES (?, ?, 1, 1, ?, ?, false, false, 's', 'MATCH', 0.5, false)", w, name(kind), title, abs);
  }

  private void act(long w, String block) {
    jdbc.update("INSERT INTO mention (work_id, name_string_id, block_id, block_type, start_cp, end_cp, verbatim, "
        + "confidence, act_type, snippet) VALUES (?, ?, 'b1', ?, 0, 1, 'x', 0.9, 'SP_NOV', 's')", w, name(), block);
  }

  private Map<String, Object> level(long id) {
    return jdbc.queryForMap("SELECT level, level_set_by, level_basis, level_works, species_per_work, names_per_work, act_share, "
        + "level_measured_at FROM source WHERE id = ?", id);
  }

  private void wn(long w, boolean onlyRef, boolean main, String code, String group) {
    jdbc.update("INSERT INTO work_name (work_id, name_string_id, mention_count, body_count, in_title, in_abstract, "
        + "in_heading, only_reference, best_snippet, placement_method, salience, main_subject, code, taxgroup) "
        + "VALUES (?, ?, 1, 1, false, false, false, ?, 's', 'MATCH', 0.5, ?, ?, ?)", w, name(), onlyRef, main, code,
        group);
  }

  private void run() throws Exception {
    handler.handle(new Task(1, "CATEGORISE_SOURCES", "{}", TaskPriority.REPROCESS, null, 0, null, null, null, null,
        null, null));
  }

  private Map<String, Object> row(long id) {
    return jdbc.queryForMap("SELECT taxgroups, taxgroup_shares::text AS shares, codes "
        + "FROM source WHERE id = ?", id);
  }

  @Test
  void sourcesWithFewerThan20IndexedWorksKeepSeededValues() throws Exception {
    long few = source("FOLLOWED");
    for (int i = 0; i < 19; i++) work(few, year, true, "INDEXED");
    work(few, year, true, "MATCHED"); // not indexed
    long old = source("FOLLOWED");
    for (int i = 0; i < 25; i++) work(old, year - 3, true, "INDEXED"); // outside the window
    run();
    for (long id : List.of(few, old)) {
      assertThat(row(id).get("codes").toString()).contains("ICN");
      assertThat(level(id).get("level")).isNull(); // never measured: no level
      assertThat(level(id).get("level_measured_at")).isNull();
    }
    // window edge: year - 2 counts
    long edge = source("FOLLOWED");
    for (int i = 0; i < 20; i++) work(edge, year - 2, false, i % 2 == 0 ? "INDEXED" : "NOTIFIED");
    run();
    assertThat(level(edge).get("level_basis")).isEqualTo("INDEX");
    assertThat(level(edge).get("level_works")).isEqualTo(20);
  }

  @Test
  void groupsAt20PercentOrMoreAreKept() throws Exception {
    long s = source("FOLLOWED");
    long w = 0;
    for (int i = 0; i < 20; i++) w = work(s, year, false, "INDEXED");
    long first = jdbc.queryForObject("SELECT min(id) FROM work WHERE source_id = ?", Long.class, s);
    for (int i = 0; i < 62; i++) wn(first, false, true, null, "Coleoptera");
    for (int i = 0; i < 21; i++) wn(first, false, true, null, "Hymenoptera");
    for (int i = 0; i < 17; i++) wn(first, false, true, null, "Aves");
    for (int i = 0; i < 40; i++) wn(first, false, false, null, "Aves"); // not main subject
    for (int i = 0; i < 40; i++) wn(first, true, true, null, "Aves"); // reference only
    for (int i = 0; i < 40; i++) wn(first, false, true, null, null); // null group excluded
    run();
    Map<String, Object> r = row(s);
    assertThat(jdbc.queryForObject("SELECT array_to_string(taxgroups, ',') FROM source WHERE id = ?", String.class, s)).isEqualTo("Coleoptera,Hymenoptera");
    assertThat(r.get("shares")).isEqualTo("{\"Coleoptera\": 0.62, \"Hymenoptera\": 0.21}");
  }

  @Test
  void codesAt20PercentOrMore() throws Exception {
    long s = source("FOLLOWED");
    for (int i = 0; i < 20; i++) work(s, year, false, "INDEXED");
    long first = jdbc.queryForObject("SELECT min(id) FROM work WHERE source_id = ?", Long.class, s);
    for (int i = 0; i < 70; i++) wn(first, false, true, "ICZN", "Aves");
    for (int i = 0; i < 20; i++) wn(first, false, true, "ICN", "Aves");
    for (int i = 0; i < 10; i++) wn(first, false, true, "ICNP", "Aves");
    run();
    assertThat(jdbc.queryForObject("SELECT array_to_string(codes, ',') FROM source WHERE id = ?", String.class, s)).isEqualTo("ICZN,ICN");
  }

  @Test
  void measuresFollowedJournalFromTitleAndAbstract() throws Exception {
    long s = source("FOLLOWED");
    for (int i = 0; i < 20; i++) work(s, year, false, "INDEXED");
    List<Long> ids = jdbc.queryForList("SELECT id FROM work WHERE source_id = ? ORDER BY id", Long.class, s);
    for (int i = 0; i < 10; i++) wnKind(ids.get(i), "BINOMIAL", false, true); // one species in the abstract
    for (int i = 0; i < 30; i++) wnKind(ids.get(i % 20), i % 2 == 0 ? "BINOMIAL" : "TRINOMIAL", false, false); // body
    for (long w : ids) wnKind(w, "UNINOMIAL", true, false); // a genus in every title
    act(ids.get(3), "ABSTRACT");
    act(ids.get(4), "BODY"); // an act in the full text only does not count
    run();
    Map<String, Object> l = level(s);
    assertThat(l.get("level")).isEqualTo("TAXONOMIC");
    assertThat(l.get("level_basis")).isEqualTo("INDEX");
    assertThat(l.get("level_works")).isEqualTo(20);
    assertThat(l.get("level_set_by")).isEqualTo("MEASURED");
    assertThat(((Number) l.get("species_per_work")).doubleValue()).isEqualTo(0.5, org.assertj.core.data.Offset.offset(1e-6));
    assertThat(((Number) l.get("act_share")).doubleValue()).isEqualTo(0.05, org.assertj.core.data.Offset.offset(1e-6));
    assertThat(l.get("level_measured_at")).isNotNull();
  }

  @Test
  void levelsFollowTheThresholds() throws Exception {
    long species = source("FOLLOWED"); // 1 species per work, no acts
    long broad = source("FOLLOWED"); // 0.2 species, so 0.2 names of any rank
    long genera = source("FOLLOWED"); // no species, 0.1 genus names per work
    long none = source("FOLLOWED"); // 0.05 names
    long otus = source("FOLLOWED"); // OTUs only: no names
    for (long s : List.of(species, broad, genera, none, otus)) for (int i = 0; i < 20; i++) work(s, year, false, "INDEXED");
    for (int i = 0; i < 20; i++) {
      wnKind(jdbc.queryForObject("SELECT id FROM work WHERE source_id = ? ORDER BY id OFFSET ? LIMIT 1", Long.class,
          species, i), "ABBREVIATED", true, false);
    }
    for (int i = 0; i < 4; i++) {
      wnKind(jdbc.queryForObject("SELECT id FROM work WHERE source_id = ? ORDER BY id OFFSET ? LIMIT 1", Long.class,
          broad, i), "BINOMIAL", false, true);
    }
    for (int i = 0; i < 2; i++) {
      wnKind(jdbc.queryForObject("SELECT id FROM work WHERE source_id = ? ORDER BY id OFFSET ? LIMIT 1", Long.class,
          genera, i), "UNINOMIAL", true, false);
    }
    wnKind(jdbc.queryForObject("SELECT id FROM work WHERE source_id = ? ORDER BY id LIMIT 1", Long.class, none),
        "BINOMIAL", false, true);
    for (int i = 0; i < 5; i++) {
      wnKind(jdbc.queryForObject("SELECT id FROM work WHERE source_id = ? ORDER BY id OFFSET ? LIMIT 1", Long.class,
          otus, i), "OTU", false, true);
    }
    run();
    assertThat(level(species).get("level")).isEqualTo("SPECIES");
    assertThat(level(broad).get("level")).isEqualTo("BROAD");
    assertThat(level(genera).get("level")).isEqualTo("BROAD");
    assertThat(((Number) level(genera).get("names_per_work")).doubleValue()).isEqualTo(0.1, within(1e-6));
    assertThat(level(none).get("level")).isEqualTo("NONE");
    assertThat(level(otus).get("level")).isEqualTo("NONE");
  }

  private void sample(long source, int articles, float species, float names, float acts) {
    jdbc.update("INSERT INTO source_sample (source_id, articles, with_abstract, names_per_article, species_per_article, "
        + "act_share) VALUES (?, ?, ?, ?, ?, ?)", source, articles, articles, names, species, acts);
  }

  @Test
  void sampleLevelsAreDerivedAgain() throws Exception {
    // the levels stored from samples are worked out again from the samples' figures: names of any rank under 0.1 per
    // article is NONE, a journal naming genera (0.5 names, no species) is BROAD
    long none = source("CANDIDATE");
    long fossils = source("CANDIDATE");
    jdbc.update("UPDATE source SET level = 'BROAD', level_basis = 'SAMPLE' WHERE id = ?", none);
    jdbc.update("UPDATE source SET level = 'NONE', level_basis = 'SAMPLE' WHERE id = ?", fossils);
    sample(none, 10, 0.05f, 0.05f, 0f);
    sample(fossils, 10, 0.0f, 0.5f, 0f);
    run();
    Map<String, Object> l = level(none);
    assertThat(l.get("level")).isEqualTo("NONE");
    assertThat(l.get("level_basis")).isEqualTo("SAMPLE");
    assertThat(l.get("level_works")).isEqualTo(10);
    assertThat(((Number) l.get("names_per_work")).floatValue()).isEqualTo(0.05f);
    assertThat(level(fossils).get("level")).isEqualTo("BROAD");
  }

  @Test
  void pinnedSampleLevelKeptFiguresUpdated() throws Exception {
    long s = source("CANDIDATE");
    jdbc.update("UPDATE source SET level = 'BROAD', level_set_by = 'ADMIN', level_basis = 'SAMPLE' WHERE id = ?", s);
    sample(s, 8, 0.0f, 0.0f, 0f);
    run();
    Map<String, Object> l = level(s);
    assertThat(l.get("level")).isEqualTo("BROAD");
    assertThat(((Number) l.get("names_per_work")).floatValue()).isZero();
    assertThat(l.get("level_works")).isEqualTo(8);
  }

  @Test
  void pinnedLevelKeepsLevelButGetsFigures() throws Exception {
    long s = source("FOLLOWED");
    for (int i = 0; i < 20; i++) work(s, year, false, "INDEXED"); // measures NONE
    jdbc.update("UPDATE source SET level = 'SPECIES', level_set_by = 'ADMIN', species_per_work = 3, "
        + "level_measured_at = now() - interval '2 days' WHERE id = ?", s);
    java.sql.Timestamp before = (java.sql.Timestamp) level(s).get("level_measured_at");
    run();
    Map<String, Object> l = level(s);
    assertThat(l.get("level")).isEqualTo("SPECIES");
    assertThat(l.get("level_set_by")).isEqualTo("ADMIN");
    assertThat(((Number) l.get("species_per_work")).doubleValue()).isZero();
    assertThat((java.sql.Timestamp) l.get("level_measured_at")).isAfter(before);
    assertThat(l.get("level_basis")).isEqualTo("INDEX");
  }

  @Test
  void onlyFollowedJournalsAreMeasured() throws Exception {
    long cand = source("CANDIDATE");
    for (int i = 0; i < 20; i++) work(cand, year, false, "INDEXED");
    run();
    assertThat(level(cand).get("level")).isNull();
    assertThat(level(cand).get("level_basis")).isNull();
  }

  @Test
  void crosswalkChangeRederivesWithoutExternalCall() throws Exception {
    long s = source("FOLLOWED");
    jdbc.update("INSERT INTO source_classification_raw (source_id, scheme, code, share, rank) VALUES (?, 'DOAJ_LCC', "
        + "'QL1-991', NULL, 0)", s);
    run();
    assertThat(jdbc.queryForObject("SELECT array_to_string(subfields, ',') FROM source WHERE id = ?", String.class, s))
        .isEqualTo("1103");
    assertThat(jdbc.queryForObject("SELECT discipline_source FROM source WHERE id = ?", String.class, s))
        .isEqualTo("DOAJ");
    try {
      jdbc.update("UPDATE discipline_mapping SET discipline = '1105' WHERE scheme = 'DOAJ_LCC' AND external_code = 'QL1-991'");
      run();
      assertThat(jdbc.queryForObject("SELECT array_to_string(subfields, ',') FROM source WHERE id = ?", String.class, s))
          .isEqualTo("1105");
      assertThat(jdbc.queryForObject("SELECT primary_subfield FROM source WHERE id = ?", String.class, s)).isEqualTo("1105");
    } finally {
      jdbc.update("UPDATE discipline_mapping SET discipline = '1103' WHERE scheme = 'DOAJ_LCC' AND external_code = 'QL1-991'");
    }
  }

  @Test
  void adminSetDisciplinesSurviveRecompute() throws Exception {
    long s = source("FOLLOWED");
    jdbc.update("UPDATE source SET subfields = '{2404}', primary_subfield = '2404', discipline_source = 'ADMIN', "
        + "discipline_set_by = 'ADMIN' WHERE id = ?", s);
    jdbc.update("INSERT INTO source_classification_raw (source_id, scheme, code, share, rank) VALUES (?, "
        + "'OPENALEX_SUBFIELD', '1105', 1, 0)", s);
    run();
    assertThat(jdbc.queryForObject("SELECT array_to_string(subfields, ',') FROM source WHERE id = ?", String.class, s))
        .isEqualTo("2404");
    assertThat(jdbc.queryForObject("SELECT discipline_source FROM source WHERE id = ?", String.class, s)).isEqualTo("ADMIN");
  }

  @Test
  void followOnRetiredDisciplineIsRewrittenWithNote() throws Exception {
    jdbc.update("DELETE FROM subscription");
    jdbc.update("DELETE FROM app_user");
    long user = jdbc.queryForObject("INSERT INTO app_user (email, email_verified) VALUES ('d@example.org', now()) "
        + "RETURNING id", Long.class);
    jdbc.update("INSERT INTO discipline (code, label, replaced_by, sort_order) VALUES ('1199', 'Old', '1105', 99)");
    try {
      long ok = jdbc.queryForObject("INSERT INTO subscription (user_id, type, target, filters) VALUES (?, 'TAXGROUP', "
          + "'Insects', '{\"subfield\":\"1199\"}') RETURNING id", Long.class, user);
      long missing = jdbc.queryForObject("INSERT INTO subscription (user_id, type, target, filters, target_status, xr_note) "
          + "VALUES (?, 'TAXON', 'X1', '{\"subfield\":\"1199\"}', 'MISSING', 'taxon gone') RETURNING id", Long.class, user);
      long other = jdbc.queryForObject("INSERT INTO subscription (user_id, type, target, filters) VALUES (?, 'TAXGROUP', "
          + "'Aves', '{\"subfield\":\"1103\"}') RETURNING id", Long.class, user);
      run();
      assertThat(jdbc.queryForObject("SELECT filters->>'subfield' FROM subscription WHERE id = ?", String.class, ok))
          .isEqualTo("1105");
      assertThat(jdbc.queryForObject("SELECT xr_note FROM subscription WHERE id = ?", String.class, ok)).contains("1105");
      assertThat(jdbc.queryForObject("SELECT xr_note_at IS NOT NULL FROM subscription WHERE id = ?", Boolean.class, ok)).isTrue();
      assertThat(jdbc.queryForObject("SELECT filters->>'subfield' FROM subscription WHERE id = ?", String.class, missing))
          .isEqualTo("1105");
      assertThat(jdbc.queryForObject("SELECT xr_note FROM subscription WHERE id = ?", String.class, missing)).isEqualTo("taxon gone");
      assertThat(jdbc.queryForObject("SELECT filters->>'subfield' FROM subscription WHERE id = ?", String.class, other))
          .isEqualTo("1103");
      assertThat(jdbc.queryForObject("SELECT xr_note FROM subscription WHERE id = ?", String.class, other)).isNull();
    } finally {
      jdbc.update("DELETE FROM subscription");
      jdbc.update("DELETE FROM app_user");
      jdbc.update("DELETE FROM discipline WHERE code = '1199'");
    }
  }

  @Test
  void unchangedDisciplinesLeaveModifiedAlone() throws Exception {
    long s = source("FOLLOWED");
    jdbc.update("INSERT INTO source_classification_raw (source_id, scheme, code, share, rank) VALUES (?, 'DOAJ_LCC', "
        + "'QL1-991', NULL, 0)", s);
    run();
    java.sql.Timestamp first = jdbc.queryForObject("SELECT modified FROM source WHERE id = ?", java.sql.Timestamp.class, s);
    run();
    assertThat(jdbc.queryForObject("SELECT modified FROM source WHERE id = ?", java.sql.Timestamp.class, s)).isEqualTo(first);
    assertThat(jdbc.queryForObject("SELECT array_to_string(subfields, ',') FROM source WHERE id = ?", String.class, s))
        .isEqualTo("1103");
  }
}

package org.catalogueoflife.garrulus.indexer.index;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.Array;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.catalogueoflife.garrulus.indexer.AbstractPostgresIT;
import org.catalogueoflife.garrulus.indexer.match.PlacedWork;
import org.catalogueoflife.garrulus.indexer.match.Placement;
import org.catalogueoflife.garrulus.store.index.IndexMapper;
import org.catalogueoflife.garrulus.store.index.WorkName;
import org.catalogueoflife.garrulus.store.task.Task;
import org.catalogueoflife.garrulus.store.task.TaskPriority;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;

/** The genus guard in indexing and in RESCORE_SALIENCE, and its switch {@code garrulus.salience.genus-guard}. */
class GenusGuardIT extends AbstractPostgresIT {

  @Autowired IndexMapper index;
  @Autowired JdbcTemplate jdbc;
  @Autowired WorkIndexer indexer;
  @Autowired RescoreHandler rescore;

  @BeforeEach
  void clean() {
    jdbc.update("DELETE FROM task");
    jdbc.update("DELETE FROM work");
    // a name keeps the kind and rank it was first stored with: another IT's "Carabus" without the rank GENUS is not guarded
    jdbc.execute("TRUNCATE name_string CASCADE");
    jdbc.update("DELETE FROM name_ubiquity");
    jdbc.update("DELETE FROM xr_release");
    jdbc.update("INSERT INTO xr_release (key, alias, current, state) VALUES (1, 'COL XR 1', true, 'CURRENT')");
  }

  long work() {
    return jdbc.queryForObject("INSERT INTO work (doi, title, license, origin, state, text_level, year) "
        + "VALUES ('10.1/' || nextval('work_id_seq'), 't', 'cc-by', 'LIVE', 'MATCHED', 'FULLTEXT', 2026) RETURNING id",
        Long.class);
  }

  long mention(long work, String name, String kind, String rank, String blockType, int start, String evidence) {
    return mention(work, name, kind, rank, blockType, start, evidence, null);
  }

  long mention(long work, String name, String kind, String rank, String blockType, int start, String evidence,
      String qualifier) {
    long ns = index.nameStringId(name, kind, rank);
    jdbc.update("INSERT INTO mention (work_id, name_string_id, block_id, block_type, start_cp, end_cp, verbatim, "
        + "qualifier, confidence, snippet, evidence) VALUES (?, ?, ?, ?, ?, ?, ?, ?, 0.9, 's', ?::jsonb)",
        work, ns, blockType + start, blockType, start, start + 10, name, qualifier, evidence);
    return ns;
  }

  Placement placed(String name) {
    return new Placement("MATCH", "u-" + name, List.of("a", "b"), "ZOOLOGICAL", "Coleoptera");
  }

  /** A work whose abstract mentions the genus once, with the given evidence, and the extra names; indexed. */
  long indexed(String evidence, String... species) {
    long w = work();
    Map<Long, Placement> p = new HashMap<>();
    p.put(mention(w, "Carabus", "UNINOMIAL", "GENUS", "ABSTRACT", 0, evidence), placed("Carabus"));
    int start = 20;
    for (String s : species) {
      p.put(mention(w, s, "BINOMIAL", "SPECIES", s.startsWith("REF ") ? "REFERENCE" : "PARAGRAPH", start, "{}"),
          placed(s));
      start += 20;
    }
    indexer.index(w, new PlacedWork(index.indexRows(w), p), 1);
    return w;
  }

  WorkName genus(long w) {
    long ns = index.nameStringId("Carabus", "UNINOMIAL", "GENUS");
    return index.workNames(w).stream().filter(n -> n.nameStringId() == ns).findFirst().orElseThrow();
  }

  String[] taxgroups(long w) throws Exception {
    return (String[]) ((Array) jdbc.queryForMap("SELECT taxgroups FROM work WHERE id = ?", w).get("taxgroups"))
        .getArray();
  }

  String[] codes(long w) throws Exception {
    return (String[]) ((Array) jdbc.queryForMap("SELECT codes FROM work WHERE id = ?", w).get("codes")).getArray();
  }

  void rescoreAll() throws Exception {
    rescore.handle(new Task(1, RescoreHandler.TYPE, "{\"all\":true}", TaskPriority.BACKFILL, null, 0, null, null, null,
        null, null, null));
  }

  @Test
  void aLoneGenusIsNoMainSubject() throws Exception {
    long w = indexed("{}");
    WorkName g = genus(w);
    assertThat(g.mainSubject()).isFalse();
    assertThat(g.salience()).isGreaterThan(0.35f); // salience is stored unchanged
    assertThat(g.taxgroup()).isEqualTo("Coleoptera"); // the placement stays
    assertThat(taxgroups(w)).isEmpty();
    assertThat(codes(w)).isEmpty();
    // a rescore applies the same guard
    rescoreAll();
    assertThat(genus(w).mainSubject()).isFalse();
    assertThat(taxgroups(w)).isEmpty();
  }

  @Test
  void aSpeciesARankWordOrItalicsSupportIt() throws Exception {
    for (long w : List.of(indexed("{}", "Carabus monilis"), indexed("{\"generators\":[],\"rankWord\":true}"),
        indexed("{\"generators\":[\"GNFINDER\",\"ITALIC\"]}"))) {
      assertThat(genus(w).mainSubject()).isTrue();
      assertThat(taxgroups(w)).contains("Coleoptera");
    }
  }

  @Test
  void aGenusFollowedBySpIsSupported() throws Exception {
    long w = work();
    long ns = mention(w, "Carabus", "UNINOMIAL", "GENUS", "ABSTRACT", 0, "{}", "sp.");
    indexer.index(w, new PlacedWork(index.indexRows(w), Map.of(ns, placed("Carabus"))), 1);
    assertThat(genus(w).mainSubject()).isTrue();
    assertThat(taxgroups(w)).contains("Coleoptera");
    rescoreAll(); // a stored work reads the qualifier column
    assertThat(genus(w).mainSubject()).isTrue();
  }

  @Test
  void aSpeciesInTheReferencesDoesNot() throws Exception {
    long w = indexed("{}", "REF Carabus monilis");
    assertThat(genus(w).mainSubject()).isFalse();
  }

  @Test
  void aRescoreDropsTheFlagOfAGenusIndexedWithoutTheGuard() throws Exception {
    long w = indexed("{}");
    jdbc.update("UPDATE work_name SET main_subject = true WHERE work_id = ?", w);
    rescoreAll();
    assertThat(genus(w).mainSubject()).isFalse();
  }

  @Nested
  @TestPropertySource(properties = "garrulus.salience.genus-guard=false")
  class GuardOff {

    @Autowired WorkIndexer unguarded;

    @Test
    void aLoneGenusIsAMainSubject() throws Exception {
      indexer = unguarded;
      long w = indexed("{}");
      assertThat(genus(w).mainSubject()).isTrue();
      assertThat(taxgroups(w)).contains("Coleoptera");
      assertThat(codes(w)).containsExactly("ZOOLOGICAL");
    }
  }
}

package org.catalogueoflife.garrulus.store.search;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.UnaryOperator;
import org.catalogueoflife.garrulus.store.AbstractPostgresIT;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

/** The filter of {@code SearchMapper.workMatches} (the oracle the Elasticsearch search is held to) and the by-id rows. */
class SearchMapperIT extends AbstractPostgresIT {

  private static final AtomicInteger SEQ = new AtomicInteger();

  @Autowired SearchMapper search;
  @Autowired JdbcTemplate jdbc;

  @BeforeEach
  void clean() {
    // The ITs share one database: CASCADE also empties what other ITs left in the tables that refer to these
    // (name_match from IndexMapperIT broke a plain DELETE when the run order put it first, as on Linux).
    jdbc.execute("TRUNCATE work, source, name_string CASCADE");
  }

  static WorkFilter filter(UnaryOperator<Builder> f) {
    return f.apply(new Builder()).build();
  }

  /** Test helper: all-null filter with a few setters. */
  static final class Builder {
    String taxon, taxgroup, q, code, actType;
    List<String> level;
    Long source;
    Boolean hasActs;
    boolean mainSubjectOnly;
    Integer yearFrom, yearTo;

    Builder taxon(String v) { taxon = v; return this; }
    Builder taxgroup(String v) { taxgroup = v; return this; }
    Builder q(String v) { q = v; return this; }
    Builder code(String v) { code = v; return this; }
    Builder level(String... v) { level = List.of(v); return this; }
    Builder main() { mainSubjectOnly = true; return this; }
    Builder acts(Boolean v) { hasActs = v; return this; }
    Builder act(String v) { actType = v; return this; }

    WorkFilter build() {
      return WorkFilter.builder().taxon(taxon).code(code).taxgroup(taxgroup).level(level).source(source)
          .yearFrom(yearFrom).yearTo(yearTo).hasActs(hasActs).actType(actType).mainSubjectOnly(mainSubjectOnly).q(q).build();
    }
  }

  long source(String level) {
    return jdbc.queryForObject("INSERT INTO source (title, origin, level) VALUES ('J', 'MANUAL', ?) RETURNING id",
        Long.class, level);
  }

  long work(String state, String date, String title, String abs, String[] codes, String[] groups, Long source) {
    int n = SEQ.incrementAndGet();
    return jdbc.queryForObject(
        "INSERT INTO work (doi, title, abstract, publication_date, year, state, origin, codes, taxgroups, source_id, text_level) "
            + "VALUES (?, ?, ?, ?::date, EXTRACT(YEAR FROM ?::date), ?, 'LIVE', ?, ?, ?, 'ABSTRACT_ONLY') RETURNING id",
        Long.class, "10.9/s" + n, title, abs, date, date, state, codes, groups, source);
  }

  long indexed(String date, String title, String[] groups) {
    return work("INDEXED", date, title, null, new String[] {"ZOOLOGICAL"}, groups, null);
  }

  void name(long work, String taxonId, boolean onlyRef, boolean main) {
    long ns = jdbc.queryForObject("INSERT INTO name_string (name, kind) VALUES (?, 'SCIENTIFIC') RETURNING id",
        Long.class, "Name " + SEQ.incrementAndGet());
    jdbc.update("INSERT INTO work_name (work_id, name_string_id, mention_count, body_count, in_title, in_abstract, "
        + "in_heading, only_reference, best_snippet, placement_method, usage_id, taxon_path, salience, main_subject) "
        + "VALUES (?, ?, 1, 1, false, false, false, ?, 's', 'MATCH', ?, ?, 0.5, ?)",
        work, ns, onlyRef, taxonId, new String[] {taxonId, "ROOT"}, main);
  }

  /** The listed works that pass the filter, by the oracle {@code workMatches}, in no particular order. */
  List<Long> ids(WorkFilter f) {
    return jdbc.queryForList("SELECT id FROM work ORDER BY id", Long.class).stream()
        .filter(id -> search.workMatches(id, f)).toList();
  }

  private long languageWork(String lang) {
    long id = indexed("2026-01-01", "w " + lang, new String[] {});
    jdbc.update("UPDATE work SET language = ? WHERE id = ?", lang, id);
    return id;
  }

  private static WorkFilter languages(String... langs) {
    return WorkFilter.builder().languages(List.of(langs)).build();
  }

  @Test
  void languageFilterSelectsCodesAndTheUndecided() {
    long zh = languageWork("zh");
    long ja = languageWork("ja");
    languageWork("en");
    long none = languageWork(null);
    assertThat(ids(languages("zh"))).containsExactlyInAnyOrder(zh);
    assertThat(ids(languages("zh", "ja"))).containsExactlyInAnyOrder(zh, ja);
    assertThat(ids(languages(""))).containsExactlyInAnyOrder(none);
    assertThat(ids(languages("zh", ""))).containsExactlyInAnyOrder(zh, none);
  }

  @Test
  void onlyIndexedWorksAreListed() {
    long a = indexed("2026-01-01", "a", new String[] {});
    long b = work("NOTIFIED", "2026-01-02", "b", null, new String[] {}, new String[] {}, null);
    work("DISCOVERED", "2026-01-03", "c", null, new String[] {}, new String[] {}, null);
    work("MATCHED", "2026-01-04", "d", null, new String[] {}, new String[] {}, null);
    assertThat(ids(filter(x -> x))).containsExactlyInAnyOrder(b, a);
  }

  @Test
  void taxonFilterIncludesDescendants() {
    long w = indexed("2026-01-01", "a", new String[] {});
    name(w, "SPECIES1", false, true); // path SPECIES1, ROOT
    long other = indexed("2026-01-02", "b", new String[] {});
    name(other, "OTHER", false, true);
    assertThat(ids(filter(x -> x.taxon("ROOT")))).containsExactlyInAnyOrder(w, other);
    assertThat(ids(filter(x -> x.taxon("SPECIES1")))).containsExactlyInAnyOrder(w);
  }

  @Test
  void taxonFilterFindsWorksNamingASynonym() {
    long w = indexed("2026-01-01", "a", new String[] {});
    long ns = jdbc.queryForObject("INSERT INTO name_string (name, kind) VALUES ('Syn onym', 'SCIENTIFIC') RETURNING id", Long.class);
    // a synonym is placed under its accepted taxon: the path is the accepted taxon's
    jdbc.update("INSERT INTO work_name (work_id, name_string_id, mention_count, body_count, in_title, in_abstract, "
        + "in_heading, only_reference, best_snippet, placement_method, usage_id, taxon_path, salience, main_subject) "
        + "VALUES (?, ?, 1, 1, false, false, false, false, 's', 'MATCH', 'SYN', ?, 0.5, true)",
        w, ns, new String[] {"ACC", "GEN", "ROOT"});
    assertThat(ids(filter(x -> x.taxon("ACC")))).containsExactlyInAnyOrder(w);
  }

  @Test
  void taxonFilterIgnoresReferenceOnlyNames() {
    long w = indexed("2026-01-01", "a", new String[] {});
    name(w, "T1", true, false);
    assertThat(ids(filter(x -> x.taxon("T1")))).isEmpty();
  }

  @Test
  void mainSubjectOnlyNarrows() {
    long w1 = indexed("2026-01-01", "a", new String[] {});
    name(w1, "T1", false, true);
    long w2 = indexed("2026-01-02", "b", new String[] {});
    name(w2, "T1", false, false);
    assertThat(ids(filter(x -> x.taxon("T1")))).containsExactlyInAnyOrder(w1, w2);
    assertThat(ids(filter(x -> x.taxon("T1").main()))).containsExactlyInAnyOrder(w1);
    assertThat(ids(filter(Builder::main))).containsExactlyInAnyOrder(w1);
  }

  @Test
  void taxgroupFilterIsHierarchical() {
    long beetle = indexed("2026-01-01", "beetle", new String[] {"Coleoptera", "Insects", "Animals"});
    indexed("2026-01-02", "plant", new String[] {"Plants"});
    assertThat(ids(filter(x -> x.taxgroup("Insects")))).containsExactlyInAnyOrder(beetle);
    assertThat(ids(filter(x -> x.taxgroup("Coleoptera")))).containsExactlyInAnyOrder(beetle);
  }

  @Test
  void qSearchesTitleAndAbstract() {
    long a = work("INDEXED", "2026-01-01", "A new weevil", null, new String[] {}, new String[] {}, null);
    long b = work("INDEXED", "2026-01-02", "Other", "about a weevil too", new String[] {}, new String[] {}, null);
    work("INDEXED", "2026-01-03", "Nothing", "nada", new String[] {}, new String[] {}, null);
    assertThat(ids(filter(x -> x.q("weevil")))).containsExactlyInAnyOrder(b, a);
    assertThat(ids(filter(x -> x.q("\"new weevil\"")))).containsExactlyInAnyOrder(a);
  }

  @Test
  void levelFilterIsExactAndEmptyValueSelectsUnmeasured() {
    long tax = source("TAXONOMIC");
    long spec = source("SPECIES");
    long broad = source("BROAD");
    long none = source("NONE");
    long unmeasured = jdbc.queryForObject("INSERT INTO source (title, origin) VALUES ('J', 'MANUAL') RETURNING id", Long.class);
    long t = work("INDEXED", "2026-01-01", "t", null, new String[0], new String[0], tax);
    long sp = work("INDEXED", "2026-01-02", "s", null, new String[0], new String[0], spec);
    long b = work("INDEXED", "2026-01-03", "b", null, new String[0], new String[0], broad);
    long n = work("INDEXED", "2026-01-04", "n", null, new String[0], new String[0], none);
    long u = work("INDEXED", "2026-01-05", "u", null, new String[0], new String[0], unmeasured);
    long free = work("INDEXED", "2026-01-06", "free", null, new String[0], new String[0], null);

    assertThat(ids(filter(x -> x))).hasSize(6);
    assertThat(ids(filter(x -> x.level("SPECIES")))).containsExactlyInAnyOrder(sp);
    assertThat(ids(filter(x -> x.level("TAXONOMIC", "SPECIES")))).containsExactlyInAnyOrder(t, sp);
    assertThat(ids(filter(x -> x.level("")))).containsExactlyInAnyOrder(n, u, free);
    assertThat(ids(filter(x -> x.level("", "BROAD")))).containsExactlyInAnyOrder(b, n, u, free);
  }

  /** A name row with acts (empty for none), its taxgroup and main-subject flag; returns its name string id. */
  long actName(long work, String taxonId, String taxgroup, boolean main, String... acts) {
    long ns = jdbc.queryForObject("INSERT INTO name_string (name, kind) VALUES (?, 'SCIENTIFIC') RETURNING id",
        Long.class, "Act name " + SEQ.incrementAndGet());
    jdbc.update("INSERT INTO work_name (work_id, name_string_id, mention_count, body_count, in_title, in_abstract, "
        + "in_heading, only_reference, best_snippet, placement_method, usage_id, taxon_path, salience, main_subject, "
        + "taxgroup, act_types) VALUES (?, ?, 1, 1, false, false, false, false, 's', 'MATCH', ?, ?, 0.5, ?, ?, ?)",
        work, ns, taxonId, new String[] {taxonId, "ROOT"}, main, taxgroup, acts);
    return ns;
  }

  @Test
  void withATaxonNameOrGroupHasActsMeansAnActOnANameOfIt() {
    // a new mite species that names its host plant: the act is the mite's, not the plant's
    long mite = indexed("2026-01-01", "mite", new String[] {"Coleoptera", "Insects", "Animals", "Plants"});
    jdbc.update("UPDATE work SET has_acts = true WHERE id = ?", mite);
    long miteNs = actName(mite, "MITE", "Coleoptera", true, "SP_NOV");
    long plantNs = actName(mite, "PLANT", "Plants", true);
    long plain = indexed("2026-01-02", "plant", new String[] {"Plants"});
    actName(plain, "PLANT", "Plants", true);
    // a name with an act in a work whose acts are not its own (cited only): no act paper
    long cited = indexed("2026-01-03", "cited", new String[] {});
    actName(cited, "MITE", null, false, "SP_NOV");

    assertThat(ids(filter(x -> x.taxon("MITE").acts(true)))).containsExactlyInAnyOrder(mite);
    assertThat(ids(filter(x -> x.taxon("PLANT").acts(true)))).isEmpty();
    assertThat(ids(filter(x -> x.taxon("PLANT").acts(false)))).containsExactlyInAnyOrder(mite, plain);
    assertThat(ids(filter(x -> x.taxon("MITE").acts(false)))).containsExactlyInAnyOrder(cited);
    // the act must be on a name that meets the other name conditions: here a main subject
    assertThat(ids(filter(x -> x.taxon("ROOT").main().acts(true)))).containsExactlyInAnyOrder(mite);
    assertThat(ids(WorkFilter.builder().name(miteNs).hasActs(true).build())).containsExactlyInAnyOrder(mite);
    assertThat(ids(WorkFilter.builder().name(plantNs).hasActs(true).build())).isEmpty();
    // a group: an act on a main subject of the group (Coleoptera is one of the insects)
    assertThat(ids(filter(x -> x.taxgroup("Insects").acts(true)))).containsExactlyInAnyOrder(mite);
    assertThat(ids(filter(x -> x.taxgroup("Plants").acts(true)))).isEmpty();
    // without a taxon, name or group an act anywhere in the work counts, as before
    assertThat(ids(filter(x -> x.acts(true)))).containsExactlyInAnyOrder(mite);
    // an act type follows the same rule; without a target any mention with that act counts, as before
    jdbc.update("INSERT INTO mention (work_id, name_string_id, block_id, block_type, start_cp, end_cp, verbatim, "
        + "confidence, act_type, snippet) VALUES (?, ?, 'b', 'ABSTRACT', 0, 3, 'Act', 0.9, 'SP_NOV', 's')", mite, miteNs);
    assertThat(ids(filter(x -> x.taxon("MITE").act("SP_NOV")))).containsExactlyInAnyOrder(mite);
    assertThat(ids(filter(x -> x.taxon("MITE").act("COMB_NOV")))).isEmpty();
    assertThat(ids(filter(x -> x.taxon("PLANT").act("SP_NOV")))).isEmpty();
    assertThat(ids(filter(x -> x.taxgroup("Plants").act("SP_NOV")))).isEmpty();
    assertThat(ids(WorkFilter.builder().name(miteNs).actType("SP_NOV").build())).containsExactlyInAnyOrder(mite);
    assertThat(ids(filter(x -> x.act("SP_NOV")))).containsExactlyInAnyOrder(mite);
  }

  @Test
  void actTypeHasActsYearAndNameFilters() {
    long a = work("INDEXED", "2024-05-01", "a", null, new String[] {}, new String[] {}, null);
    long b = work("INDEXED", "2026-05-01", "b", null, new String[] {}, new String[] {}, null);
    jdbc.update("UPDATE work SET has_acts = true WHERE id = ?", a);
    long ns = jdbc.queryForObject("INSERT INTO name_string (name, kind) VALUES ('Act name', 'SCIENTIFIC') RETURNING id", Long.class);
    jdbc.update("INSERT INTO mention (work_id, name_string_id, block_id, block_type, start_cp, end_cp, verbatim, "
        + "confidence, act_type, snippet) VALUES (?, ?, 'b', 'PARAGRAPH', 0, 3, 'Act', 0.9, 'sp. nov.', 's')", a, ns);
    jdbc.update("INSERT INTO work_name (work_id, name_string_id, mention_count, body_count, in_title, in_abstract, "
        + "in_heading, only_reference, best_snippet, placement_method, salience, main_subject) "
        + "VALUES (?, ?, 1, 1, false, false, false, true, 's', 'NONE', 0.5, false)", b, ns);
    WorkFilter none = filter(x -> x);
    assertThat(ids(WorkFilter.builder().actType("sp. nov.").mainSubjectOnly(false).build()))
        .containsExactlyInAnyOrder(a);
    assertThat(ids(WorkFilter.builder().actType("comb. nov.").mainSubjectOnly(false).build()))
        .isEmpty();
    assertThat(ids(WorkFilter.builder().hasActs(true).mainSubjectOnly(false).build()))
        .containsExactlyInAnyOrder(a);
    assertThat(ids(WorkFilter.builder().hasActs(false).mainSubjectOnly(false).build()))
        .containsExactlyInAnyOrder(b);
    assertThat(ids(WorkFilter.builder().yearFrom(2025).mainSubjectOnly(false).build()))
        .containsExactlyInAnyOrder(b);
    assertThat(ids(WorkFilter.builder().yearTo(2025).mainSubjectOnly(false).build()))
        .containsExactlyInAnyOrder(a);
    assertThat(ids(WorkFilter.builder().yearFrom(2024).yearTo(2026).mainSubjectOnly(false).build()))
        .containsExactlyInAnyOrder(a, b);
    // the name filter keeps reference-only occurrences
    assertThat(ids(WorkFilter.builder().name(ns).mainSubjectOnly(false).build()))
        .containsExactlyInAnyOrder(b);
    assertThat(ids(WorkFilter.builder().name(ns).mainSubjectOnly(true).build()))
        .isEmpty();
    assertThat(ids(none)).hasSize(2);
  }

  /** A name of a kind (BINOMIAL, UNINOMIAL, ...) in the given parts of the work. */
  void kindName(long work, String kind, boolean title, boolean abs, boolean onlyRef) {
    long ns = jdbc.queryForObject("INSERT INTO name_string (name, kind) VALUES (?, ?) RETURNING id",
        Long.class, "Kind " + SEQ.incrementAndGet(), kind);
    jdbc.update("INSERT INTO work_name (work_id, name_string_id, mention_count, body_count, in_title, in_abstract, "
        + "in_heading, only_reference, best_snippet, placement_method, salience, main_subject) "
        + "VALUES (?, ?, 1, 1, ?, ?, false, ?, 's', 'MATCH', 0.5, false)", work, ns, title, abs, onlyRef);
  }

  @Test
  void hasSpeciesCountsSpeciesLevelNamesInTitleOrAbstractAsTheLevelsDo() {
    long binomialTitle = indexed("2026-01-06", "binomial in the title", new String[] {});
    kindName(binomialTitle, "BINOMIAL", true, false, false);
    long trinomialAbstract = indexed("2026-01-05", "trinomial in the abstract", new String[] {});
    kindName(trinomialAbstract, "TRINOMIAL", false, true, false);
    long abbreviated = indexed("2026-01-04", "abbreviated", new String[] {});
    kindName(abbreviated, "ABBREVIATED", false, true, false);
    long genus = indexed("2026-01-03", "a genus only", new String[] {});
    kindName(genus, "UNINOMIAL", true, false, false);
    long body = indexed("2026-01-02", "a species in the body only", new String[] {});
    kindName(body, "BINOMIAL", false, false, false);
    long reference = indexed("2026-01-01", "a species in a reference", new String[] {});
    kindName(reference, "BINOMIAL", true, false, true);
    long none = indexed("2025-12-31", "no names", new String[] {});
    assertThat(ids(WorkFilter.builder().hasSpecies(true).build()))
        .containsExactlyInAnyOrder(binomialTitle, trinomialAbstract, abbreviated);
    assertThat(ids(WorkFilter.builder().hasSpecies(false).build())).containsExactlyInAnyOrder(genus, body, reference, none);
  }

  @Test
  void hasNamesFilterAndFacetReadTheWorkFlag() {
    long named = indexed("2026-01-03", "named", new String[] {});
    long nameless = indexed("2026-01-02", "nameless", new String[] {});
    long namedActs = indexed("2026-01-01", "named with acts", new String[] {});
    jdbc.update("UPDATE work SET has_names = true WHERE id IN (?, ?)", named, namedActs);
    jdbc.update("UPDATE work SET has_acts = true WHERE id = ?", namedActs);
    assertThat(ids(WorkFilter.NAMED)).containsExactlyInAnyOrder(named, namedActs);
    assertThat(ids(WorkFilter.builder().hasNames(false).build())).containsExactlyInAnyOrder(nameless);
    assertThat(ids(WorkFilter.builder().hasNames(true).hasActs(true).build())).containsExactlyInAnyOrder(namedActs);
  }

  @Test
  void byIdsReturnsListedWorksOnly() {
    long a = indexed("2026-01-01", "A", new String[] {"Insecta"});
    long b = work("DISCOVERED", "2026-01-02", "B", null, new String[0], new String[0], null);
    assertThat(search.byIds(List.of(a, b))).extracting(WorkHit::id).containsExactlyInAnyOrder(a);
  }

}

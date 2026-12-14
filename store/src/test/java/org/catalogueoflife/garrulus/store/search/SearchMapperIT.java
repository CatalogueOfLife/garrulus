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

class SearchMapperIT extends AbstractPostgresIT {

  private static final AtomicInteger SEQ = new AtomicInteger();

  @Autowired SearchMapper search;
  @Autowired JdbcTemplate jdbc;
  @Autowired org.apache.ibatis.session.SqlSessionFactory sessions;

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

  List<Long> ids(WorkFilter f) {
    return search.search(f, 100, 0).stream().map(WorkHit::id).toList();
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
    assertThat(ids(languages("zh"))).containsExactly(zh);
    assertThat(ids(languages("zh", "ja"))).containsExactlyInAnyOrder(zh, ja);
    assertThat(ids(languages(""))).containsExactly(none);
    assertThat(ids(languages("zh", ""))).containsExactlyInAnyOrder(zh, none);
    assertThat(search.count(languages("ja", ""))).isEqualTo(2);
    assertThat(search.count(languages())).isEqualTo(4);
  }

  /** The plan of the count query with sequential scans priced out: the language index must be usable. */
  private String countPlan(WorkFilter f) {
    return plan("count", f);
  }

  /** The plan of the list query (first page of 20), sequential scans and the given settings priced out. */
  private String searchPlan(WorkFilter f, String... settings) {
    return plan("search", f, settings);
  }

  private String plan(String statement, WorkFilter f, String... settings) {
    var params = java.util.Map.of("f", f, "param1", f, "limit", 20, "offset", 0);
    var bound = sessions.getConfiguration()
        .getMappedStatement("org.catalogueoflife.garrulus.store.search.SearchMapper." + statement)
        .getBoundSql(params);
    var meta = sessions.getConfiguration().newMetaObject(params);
    String sql = bound.getSql();
    for (var m : bound.getParameterMappings()) { // as MyBatis binds them; strings quoted (plain words only here)
      String prop = m.getProperty();
      Object v = bound.hasAdditionalParameter(prop) ? bound.getAdditionalParameter(prop) : meta.getValue(prop);
      sql = sql.replaceFirst("\\?", v instanceof Number || v instanceof Boolean ? v.toString() : "'" + v + "'");
    }
    String explain = "EXPLAIN " + sql;
    return jdbc.execute((org.springframework.jdbc.core.ConnectionCallback<String>) con -> {
      boolean auto = con.getAutoCommit();
      con.setAutoCommit(false);
      try (var st = con.createStatement()) {
        st.execute("SET LOCAL enable_seqscan = off");
        for (String setting : settings) st.execute("SET LOCAL " + setting);
        StringBuilder plan = new StringBuilder();
        try (var rs = st.executeQuery(explain)) {
          while (rs.next()) plan.append(rs.getString(1)).append('\n');
        }
        return plan.toString();
      } finally {
        con.rollback();
        con.setAutoCommit(auto);
      }
    });
  }

  @Test
  void languageFilterCanUseTheLanguageIndex() {
    languageWork("zh");
    languageWork(null);
    // many works of another language, so a selective condition is worth an index lookup
    jdbc.update("INSERT INTO work (doi, title, state, origin, language, text_level) SELECT '10.9/en' || g, 'en', "
        + "'INDEXED', 'LIVE', 'en', 'ABSTRACT_ONLY' FROM generate_series(1, 2000) g");
    jdbc.execute("ANALYZE work");
    // an index condition on the language, not a full scan of the partial index with the filter applied per row
    for (WorkFilter f : List.of(languages("zh"), languages("zh", ""), languages(""))) {
      assertThat(countPlan(f)).contains("work_language_idx").containsPattern("Index Cond: \\(+(w\\.)?language");
    }
  }

  @Test
  void onlyIndexedWorksAreListed() {
    long a = indexed("2026-01-01", "a", new String[] {});
    long b = work("NOTIFIED", "2026-01-02", "b", null, new String[] {}, new String[] {}, null);
    work("DISCOVERED", "2026-01-03", "c", null, new String[] {}, new String[] {}, null);
    work("MATCHED", "2026-01-04", "d", null, new String[] {}, new String[] {}, null);
    assertThat(ids(filter(x -> x))).containsExactly(b, a);
    assertThat(search.count(filter(x -> x))).isEqualTo(2);
  }

  @Test
  void taxonFilterIncludesDescendants() {
    long w = indexed("2026-01-01", "a", new String[] {});
    name(w, "SPECIES1", false, true); // path SPECIES1, ROOT
    long other = indexed("2026-01-02", "b", new String[] {});
    name(other, "OTHER", false, true);
    assertThat(ids(filter(x -> x.taxon("ROOT")))).containsExactlyInAnyOrder(w, other);
    assertThat(ids(filter(x -> x.taxon("SPECIES1")))).containsExactly(w);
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
    assertThat(ids(filter(x -> x.taxon("ACC")))).containsExactly(w);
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
    assertThat(ids(filter(x -> x.taxon("T1").main()))).containsExactly(w1);
    assertThat(ids(filter(Builder::main))).containsExactly(w1);
  }

  @Test
  void taxgroupFilterIsHierarchical() {
    long beetle = indexed("2026-01-01", "beetle", new String[] {"Coleoptera", "Insects", "Animals"});
    indexed("2026-01-02", "plant", new String[] {"Plants"});
    assertThat(ids(filter(x -> x.taxgroup("Insects")))).containsExactly(beetle);
    assertThat(ids(filter(x -> x.taxgroup("Coleoptera")))).containsExactly(beetle);
  }

  @Test
  void qSearchesTitleAndAbstract() {
    long a = work("INDEXED", "2026-01-01", "A new weevil", null, new String[] {}, new String[] {}, null);
    long b = work("INDEXED", "2026-01-02", "Other", "about a weevil too", new String[] {}, new String[] {}, null);
    work("INDEXED", "2026-01-03", "Nothing", "nada", new String[] {}, new String[] {}, null);
    assertThat(ids(filter(x -> x.q("weevil")))).containsExactly(b, a);
    assertThat(ids(filter(x -> x.q("\"new weevil\"")))).containsExactly(a);
  }

  @Test
  void facetsCountTheFilteredSet() {
    long tax = source("TAXONOMIC");
    long gen = source("BROAD");
    work("INDEXED", "2026-01-01", "a", null, new String[] {"ZOOLOGICAL"}, new String[] {"Insects", "Animals"}, tax);
    work("INDEXED", "2026-02-01", "b", null, new String[] {"ZOOLOGICAL", "BOTANICAL"}, new String[] {"Animals"}, tax);
    work("INDEXED", "2025-02-01", "c", null, new String[] {"BOTANICAL"}, new String[] {"Plants"}, gen);
    work("DISCOVERED", "2025-02-01", "d", null, new String[] {"BOTANICAL"}, new String[] {"Plants"}, gen);

    assertThat(search.facet(filter(x -> x), "code"))
        .containsExactly(new FacetCount("BOTANICAL", 2), new FacetCount("ZOOLOGICAL", 2));
    assertThat(search.facet(filter(x -> x), "year"))
        .containsExactlyInAnyOrder(new FacetCount("2026", 2), new FacetCount("2025", 1));
    assertThat(search.facet(filter(x -> x), "level"))
        .containsExactly(new FacetCount("TAXONOMIC", 2), new FacetCount("BROAD", 1));
    // facets honour the filter
    assertThat(search.facet(filter(x -> x.level("TAXONOMIC")), "taxgroup"))
        .containsExactly(new FacetCount("Animals", 2), new FacetCount("Insects", 1));
    assertThat(search.facet(filter(x -> x.taxgroup("Plants")), "source")).containsExactly(new FacetCount("" + gen, 1));
    assertThat(search.facet(filter(x -> x), "hasActs")).containsExactly(new FacetCount("false", 3));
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
    assertThat(ids(filter(x -> x.level("SPECIES")))).containsExactly(sp);
    assertThat(ids(filter(x -> x.level("TAXONOMIC", "SPECIES")))).containsExactlyInAnyOrder(t, sp);
    assertThat(ids(filter(x -> x.level("")))).containsExactlyInAnyOrder(n, u, free);
    assertThat(ids(filter(x -> x.level("", "BROAD")))).containsExactlyInAnyOrder(b, n, u, free);
    assertThat(search.count(filter(x -> x.level("")))).isEqualTo(3);
    assertThat(search.facet(filter(x -> x), "level")).containsExactlyInAnyOrder(new FacetCount("TAXONOMIC", 1),
        new FacetCount("SPECIES", 1), new FacetCount("BROAD", 1), new FacetCount("", 3));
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

    assertThat(ids(filter(x -> x.taxon("MITE").acts(true)))).containsExactly(mite);
    assertThat(ids(filter(x -> x.taxon("PLANT").acts(true)))).isEmpty();
    assertThat(ids(filter(x -> x.taxon("PLANT").acts(false)))).containsExactlyInAnyOrder(mite, plain);
    assertThat(ids(filter(x -> x.taxon("MITE").acts(false)))).containsExactly(cited);
    // the act must be on a name that meets the other name conditions: here a main subject
    assertThat(ids(filter(x -> x.taxon("ROOT").main().acts(true)))).containsExactly(mite);
    assertThat(ids(WorkFilter.builder().name(miteNs).hasActs(true).build())).containsExactly(mite);
    assertThat(ids(WorkFilter.builder().name(plantNs).hasActs(true).build())).isEmpty();
    // a group: an act on a main subject of the group (Coleoptera is one of the insects)
    assertThat(ids(filter(x -> x.taxgroup("Insects").acts(true)))).containsExactly(mite);
    assertThat(ids(filter(x -> x.taxgroup("Plants").acts(true)))).isEmpty();
    // without a taxon, name or group an act anywhere in the work counts, as before
    assertThat(ids(filter(x -> x.acts(true)))).containsExactly(mite);
    // an act type follows the same rule; without a target any mention with that act counts, as before
    jdbc.update("INSERT INTO mention (work_id, name_string_id, block_id, block_type, start_cp, end_cp, verbatim, "
        + "confidence, act_type, snippet) VALUES (?, ?, 'b', 'ABSTRACT', 0, 3, 'Act', 0.9, 'SP_NOV', 's')", mite, miteNs);
    assertThat(ids(filter(x -> x.taxon("MITE").act("SP_NOV")))).containsExactly(mite);
    assertThat(ids(filter(x -> x.taxon("MITE").act("COMB_NOV")))).isEmpty();
    assertThat(ids(filter(x -> x.taxon("PLANT").act("SP_NOV")))).isEmpty();
    assertThat(ids(filter(x -> x.taxgroup("Plants").act("SP_NOV")))).isEmpty();
    assertThat(ids(WorkFilter.builder().name(miteNs).actType("SP_NOV").build())).containsExactly(mite);
    assertThat(ids(filter(x -> x.act("SP_NOV")))).containsExactly(mite);
    // the facet splits the taxon's works the same way
    assertThat(search.facet(filter(x -> x.taxon("PLANT")), "hasActs")).containsExactly(new FacetCount("false", 2));
    assertThat(search.facet(filter(x -> x.taxon("MITE")), "hasActs"))
        .containsExactlyInAnyOrder(new FacetCount("true", 1), new FacetCount("false", 1));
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
        .containsExactly(a);
    assertThat(ids(WorkFilter.builder().actType("comb. nov.").mainSubjectOnly(false).build()))
        .isEmpty();
    assertThat(ids(WorkFilter.builder().hasActs(true).mainSubjectOnly(false).build()))
        .containsExactly(a);
    assertThat(ids(WorkFilter.builder().hasActs(false).mainSubjectOnly(false).build()))
        .containsExactly(b);
    assertThat(ids(WorkFilter.builder().yearFrom(2025).mainSubjectOnly(false).build()))
        .containsExactly(b);
    assertThat(ids(WorkFilter.builder().yearTo(2025).mainSubjectOnly(false).build()))
        .containsExactly(a);
    assertThat(ids(WorkFilter.builder().yearFrom(2024).yearTo(2026).mainSubjectOnly(false).build()))
        .containsExactlyInAnyOrder(a, b);
    // the name filter keeps reference-only occurrences
    assertThat(ids(WorkFilter.builder().name(ns).mainSubjectOnly(false).build()))
        .containsExactlyInAnyOrder(b);
    assertThat(ids(WorkFilter.builder().name(ns).mainSubjectOnly(true).build()))
        .isEmpty();
    assertThat(ids(none)).hasSize(2);
  }

  @Test
  void sortIsNewestFirst() {
    long old = indexed("2020-01-01", "old", new String[] {});
    long newer = indexed("2026-03-01", "new", new String[] {});
    long undated = work("INDEXED", null, "undated", null, new String[] {}, new String[] {}, null);
    long sameDayLow = indexed("2026-03-01", "same", new String[] {});
    assertThat(ids(filter(x -> x))).containsExactly(sameDayLow, newer, old, undated);
    assertThat(search.search(filter(x -> x), 2, 1).stream().map(WorkHit::id)).containsExactly(newer, old);
  }

  @Test
  void aDateAfterTheFirstSightingSortsAsThatDay() {
    // deposits dated ahead ("Title Pending" in 2036, issues months ahead) would head the list until then
    long future = indexed("2036-12-02", "future", new String[] {});
    long issue = indexed("2027-01-01", "issue", new String[] {});
    long today = indexed("2026-12-03", "today", new String[] {});
    long lastWeek = indexed("2026-11-26", "last week", new String[] {});
    long backfilled = indexed("2010-05-01", "backfilled", new String[] {});
    long undated = work("INDEXED", null, "undated", null, new String[] {}, new String[] {}, null);
    String seen = "UPDATE work SET first_seen_at = ?::timestamptz WHERE id = ?";
    jdbc.update(seen, "2026-12-02T23:30:00-05:00", future); // 04:30 on 3 December, UTC: ties with today, the id decides
    jdbc.update(seen, "2026-11-30T10:00:00Z", issue);
    jdbc.update(seen, "2026-12-03T08:00:00Z", today);
    jdbc.update(seen, "2026-11-28T08:00:00Z", lastWeek);
    jdbc.update(seen, "2026-12-03T09:00:00Z", backfilled);
    jdbc.update(seen, "2026-12-03T09:00:00Z", undated); // undated works stay last
    assertThat(ids(filter(x -> x))).containsExactly(today, future, issue, lastWeek, backfilled, undated);
    // the list shows the date as deposited
    assertThat(search.search(filter(x -> x), 1, 1).getFirst().publicationDate())
        .isEqualTo(java.time.LocalDate.of(2036, 12, 2));
  }

  @Test
  void unfilteredListReadsTheListDateIndex() {
    jdbc.update("INSERT INTO work (doi, title, state, origin, publication_date, text_level) SELECT '10.9/l' || g, 't', "
        + "'INDEXED', 'LIVE', DATE '2026-01-01' - g, 'ABSTRACT_ONLY' FROM generate_series(1, 2000) g");
    jdbc.execute("ANALYZE work");
    // the first 20 index entries, in index order: no sort of all listed works
    assertThat(searchPlan(filter(x -> x))).contains("work_list_date_idx").doesNotContain("Sort Key");
  }

  @Test
  void filteredListsNeverWalkTheListDateIndex() {
    // walking the index newest first until 20 works pass the filter reads most of it when few or only old works do
    // (a rare word: 0.6 ms became 1.6 s on 270,000 works): a filtered list is found first and then sorted
    jdbc.update("INSERT INTO work (doi, title, state, origin, publication_date, year, has_acts, text_level) "
        + "SELECT '10.9/f' || g, 'common words', 'INDEXED', 'LIVE', DATE '2026-01-01' - g, 2026 - g / 365, g % 3 = 0, "
        + "'ABSTRACT_ONLY' FROM generate_series(1, 2000) g");
    jdbc.execute("ANALYZE work");
    for (WorkFilter f : List.of(filter(x -> x.q("rare")), filter(x -> x.code("ZOOLOGICAL")),
        WorkFilter.builder().yearTo(2005).build(), WorkFilter.builder().hasActs(true).build())) {
      assertThat(searchPlan(f, "enable_sort = off")).as(f.toString()).doesNotContain("work_list_date_idx");
    }
    assertThat(WorkFilter.builder().build().listIndexed()).isTrue();
    assertThat(WorkFilter.builder().mentionedIn(List.of()).languages(List.of()).build().listIndexed()).isTrue();
    assertThat(WorkFilter.NAMED.listIndexed()).isTrue();
    assertThat(WorkFilter.builder().hasNames(false).build().listIndexed()).isFalse();
    assertThat(WorkFilter.builder().hasNames(true).hasActs(true).build().listIndexed()).isFalse();
    assertThat(WorkFilter.builder().mainSubjectOnly(true).build().listIndexed()).isFalse();
  }

  @Test
  void namedListReadsTheNamedListDateIndex() {
    jdbc.update("INSERT INTO work (doi, title, state, origin, publication_date, has_names, text_level) SELECT '10.9/n' || g, "
        + "'t', 'INDEXED', 'LIVE', DATE '2026-01-01' - g, g % 2 = 0, 'ABSTRACT_ONLY' FROM generate_series(1, 2000) g");
    jdbc.execute("ANALYZE work");
    // the web app's default list: the first 20 entries of the partial index, no sort of all named works
    assertThat(searchPlan(WorkFilter.NAMED)).contains("work_list_date_named_idx").doesNotContain("Sort Key");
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
        .containsExactly(binomialTitle, trinomialAbstract, abbreviated);
    assertThat(ids(WorkFilter.builder().hasSpecies(false).build())).containsExactly(genus, body, reference, none);
    assertThat(search.count(WorkFilter.builder().hasSpecies(true).build())).isEqualTo(3);
    assertThat(WorkFilter.builder().hasNames(true).hasSpecies(true).build().listIndexed()).isFalse();
  }

  @Test
  void hasNamesFilterAndFacetReadTheWorkFlag() {
    long named = indexed("2026-01-03", "named", new String[] {});
    long nameless = indexed("2026-01-02", "nameless", new String[] {});
    long namedActs = indexed("2026-01-01", "named with acts", new String[] {});
    jdbc.update("UPDATE work SET has_names = true WHERE id IN (?, ?)", named, namedActs);
    jdbc.update("UPDATE work SET has_acts = true WHERE id = ?", namedActs);
    assertThat(ids(WorkFilter.NAMED)).containsExactly(named, namedActs);
    assertThat(ids(WorkFilter.builder().hasNames(false).build())).containsExactly(nameless);
    assertThat(ids(WorkFilter.builder().hasNames(true).hasActs(true).build())).containsExactly(namedActs);
    assertThat(search.count(WorkFilter.NAMED)).isEqualTo(2);
    assertThat(search.facet(WorkFilter.builder().build(), "hasNames"))
        .extracting(FacetCount::value, FacetCount::count)
        .containsExactly(org.assertj.core.groups.Tuple.tuple("true", 2L), org.assertj.core.groups.Tuple.tuple("false", 1L));
  }

  @Test
  void byIdsReturnsListedWorksOnly() {
    long a = indexed("2026-01-01", "A", new String[] {"Insecta"});
    long b = work("DISCOVERED", "2026-01-02", "B", null, new String[0], new String[0], null);
    assertThat(search.byIds(List.of(a, b))).extracting(WorkHit::id).containsExactly(a);
  }

  @Test
  void yearCountsGroupListedWorksOfTheSourceAscendingWithoutCap() {
    long src = source("TAXONOMIC");
    long other = source("BROAD");
    for (int y = 1990; y < 2030; y++) { // 40 years: more than the facet cap of 20
      work("INDEXED", y + "-03-01", "W" + y, null, new String[0], new String[0], src);
    }
    work("NOTIFIED", "2000-05-01", "notified", null, new String[0], new String[0], src);
    work("MATCHED", "2000-06-01", "not listed", null, new String[0], new String[0], src);
    work("INDEXED", "2000-07-01", "elsewhere", null, new String[0], new String[0], other);
    jdbc.update("INSERT INTO work (doi, title, state, origin, source_id) VALUES ('10.9/noyear', 'no year', 'INDEXED', 'LIVE', ?)", src);
    var years = search.yearCounts(filter(b -> { b.source = src; return b; }));
    assertThat(years).hasSize(40);
    assertThat(years.get(0).year()).isEqualTo(1990);
    assertThat(years.get(39).year()).isEqualTo(2029);
    assertThat(years).filteredOn(y -> y.year() == 2000).singleElement().satisfies(y -> assertThat(y.works()).isEqualTo(2));
    assertThat(years).extracting(org.catalogueoflife.garrulus.store.names.YearCount::year).isSorted();
  }

  /** A name in the work with explicit parts; returns its name_string id. */
  long partName(long work, String path, String group, boolean title, boolean abs, int body, boolean heading,
      boolean onlyRef, boolean main) {
    long ns = jdbc.queryForObject("INSERT INTO name_string (name, kind) VALUES (?, 'SCIENTIFIC') RETURNING id",
        Long.class, "Part " + SEQ.incrementAndGet());
    jdbc.update("INSERT INTO work_name (work_id, name_string_id, mention_count, body_count, in_title, in_abstract, "
        + "in_heading, only_reference, best_snippet, placement_method, usage_id, taxon_path, taxgroup, salience, main_subject) "
        + "VALUES (?, ?, 1, ?, ?, ?, ?, ?, 's', 'MATCH', ?, ?, ?, 0.5, ?)",
        work, ns, body, title, abs, heading, onlyRef, path, new String[] {path, "ROOT"}, group, main);
    return ns;
  }

  @Test
  void mentionedInFacetCountsEachPartAsItsFilter() {
    long taxonomic = source("TAXONOMIC");
    String[] insects = {"Animals", "Arthropods", "Insects"};
    // 1: an insect main subject in the title, a minor plant in the body
    long w1 = work("INDEXED", "2024-01-01", "W1", null, new String[] {"ZOOLOGICAL"}, insects, taxonomic);
    long shared = partName(w1, "INS", "Insects", true, false, 0, false, false, true);
    partName(w1, "PLA", "Angiosperms", false, false, 3, false, false, false);
    // 2: the insect, minor, in the abstract; a heading-only plant main subject
    long w2 = work("INDEXED", "2024-01-02", "W2", null, new String[] {"BOTANICAL"}, new String[] {"Plants", "Angiosperms"}, null);
    partName(w2, "INS", "Insects", false, true, 0, false, false, false);
    partName(w2, "PLA", "Angiosperms", false, false, 0, true, false, true);
    // 3: the shared name in title and abstract, but only in the references: never counts
    long w3 = work("INDEXED", "2024-01-03", "W3", null, new String[] {"ZOOLOGICAL"}, insects, taxonomic);
    jdbc.update("INSERT INTO work_name (work_id, name_string_id, mention_count, body_count, in_title, in_abstract, in_heading, "
        + "only_reference, best_snippet, placement_method, usage_id, taxon_path, taxgroup, salience, main_subject) "
        + "VALUES (?, ?, 1, 0, true, true, false, true, 's', 'MATCH', 'INS', '{INS,ROOT}', 'Insects', 0.5, true)", w3, shared);
    // 4: the insect in the title (minor) and a plant main subject in the abstract
    long w4 = work("INDEXED", "2024-01-04", "W4", null, new String[] {"ZOOLOGICAL"}, new String[] {"Plants", "Angiosperms"}, taxonomic);
    partName(w4, "INS", "Insects", true, false, 0, false, false, false);
    partName(w4, "PLA", "Angiosperms", false, true, 0, false, false, true);
    // 5: not listed
    long w5 = work("MATCHED", "2024-01-05", "W5", null, new String[] {"ZOOLOGICAL"}, insects, null);
    partName(w5, "INS", "Insects", true, true, 1, false, false, true);
    // 6: no names at all
    work("INDEXED", "2024-01-06", "W6", null, new String[] {"ZOOLOGICAL"}, new String[0], null);

    List<WorkFilter> filters = List.of(
        filter(x -> x), filter(x -> x.main()), filter(x -> x.taxon("INS")), filter(x -> x.taxon("INS").main()),
        filter(x -> x.taxon("ROOT")), filter(x -> x.taxgroup("Arthropods")), filter(x -> x.taxgroup("Plants").main()),
        filter(x -> x.taxgroup("Insects").taxon("PLA")), filter(x -> x.level("TAXONOMIC")), filter(x -> x.code("BOTANICAL")),
        WorkFilter.builder().name(shared).build(), WorkFilter.builder().name(shared).mainSubjectOnly(true).build(),
        WorkFilter.builder().name(shared).taxon("INS").build(), WorkFilter.builder().name(shared).taxon("PLA").build());
    for (WorkFilter f : filters) {
      List<FacetCount> expected = List.of("TITLE", "ABSTRACT", "BODY").stream()
          .map(p -> new FacetCount(p, search.count(f.withMentionedIn(List.of(p))))).toList();
      assertThat(search.facet(f, "mentionedIn")).as(f.toString()).isEqualTo(expected);
      // its own value is ignored
      assertThat(search.facet(f.withMentionedIn(List.of("BODY")), "mentionedIn")).as(f.toString()).isEqualTo(expected);
    }
    // the comparison is not vacuous
    assertThat(search.facet(filter(x -> x), "mentionedIn")).containsExactly(
        new FacetCount("TITLE", 2), new FacetCount("ABSTRACT", 2), new FacetCount("BODY", 2));
    assertThat(search.facet(filter(x -> x.taxon("INS").main()), "mentionedIn")).containsExactly(
        new FacetCount("TITLE", 1), new FacetCount("ABSTRACT", 0), new FacetCount("BODY", 0));
    assertThat(search.facet(filter(x -> x.taxgroup("Plants").main()), "mentionedIn")).containsExactly(
        new FacetCount("TITLE", 0), new FacetCount("ABSTRACT", 1), new FacetCount("BODY", 1));
  }
}

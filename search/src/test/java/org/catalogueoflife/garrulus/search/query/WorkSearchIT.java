package org.catalogueoflife.garrulus.search.query;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import co.elastic.clients.elasticsearch.ElasticsearchClient;
import co.elastic.clients.elasticsearch._types.ShardStatistics;
import co.elastic.clients.json.jackson.Jackson3JsonpMapper;
import co.elastic.clients.transport.rest5_client.Rest5ClientTransport;
import co.elastic.clients.transport.rest5_client.low_level.Rest5Client;
import java.net.URI;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.UnaryOperator;
import org.apache.hc.core5.util.Timeout;
import org.catalogueoflife.garrulus.search.SearchProperties;
import org.catalogueoflife.garrulus.search.SearchSchema;
import org.catalogueoflife.garrulus.search.SearchUnavailableException;
import org.catalogueoflife.garrulus.search.doc.WorkDoc;
import org.catalogueoflife.garrulus.search.doc.WorkDocWriter;
import org.catalogueoflife.garrulus.search.test.AbstractSearchIT;
import org.catalogueoflife.garrulus.search.test.SearchFixtures;
import org.catalogueoflife.garrulus.store.lang.LanguageYear;
import org.catalogueoflife.garrulus.store.names.YearCount;
import org.catalogueoflife.garrulus.store.search.FacetCount;
import org.catalogueoflife.garrulus.store.search.SearchDocMapper;
import org.catalogueoflife.garrulus.store.search.WorkFilter;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.ApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * The expectations of SearchMapperIT's search, count, facet and year tests, on Elasticsearch, and what only
 * Elasticsearch can get wrong: the last page, shard failures, a missing alias, the journal facts cache, the feed window.
 */
class WorkSearchIT extends AbstractSearchIT {

  private static final AtomicInteger SEQ = new AtomicInteger();

  @Autowired ApplicationContext ctx;
  @Autowired JdbcTemplate jdbc;
  @Autowired SearchDocMapper docMapper;
  @Autowired SearchProperties props;
  @Autowired WorkDocWriter writer;
  @Autowired @Qualifier("searchClient") ElasticsearchClient client;
  @Autowired @Qualifier("bulkClient") ElasticsearchClient bulkClient;

  private MutableClock clock;
  private JournalFacts facts;
  private WorkSearch search;

  @BeforeEach
  void clean() {
    jdbc.execute("TRUNCATE work, source, name_string CASCADE");
    SearchFixtures.reset(ctx);
    clock = new MutableClock();
    facts = new JournalFacts(docMapper, clock);
    search = new WorkSearch(client, facts, SearchSchema.alias(props.index()));
  }

  @AfterEach
  void reset() {
    SearchFixtures.reset(ctx);
  }

  // --- fixtures (as SearchMapperIT's)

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
          .hasActs(hasActs).actType(actType).mainSubjectOnly(mainSubjectOnly).q(q).build();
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

  /** Writes every listed work to the index. */
  void index() {
    SearchFixtures.indexAll(ctx);
  }

  List<Long> ids(WorkFilter f) {
    return search.page(f, 100, 0, List.of()).ids();
  }

  long count(WorkFilter f) {
    return search.page(f, 0, 0, List.of()).total();
  }

  List<FacetCount> facet(WorkFilter f, String facet) {
    return search.page(f, 0, 0, List.of(facet)).facets().get(facet);
  }

  private long languageWork(String lang) {
    long id = indexed("2026-01-01", "w " + lang, new String[] {});
    jdbc.update("UPDATE work SET language = ? WHERE id = ?", lang, id);
    return id;
  }

  private static WorkFilter languages(String... langs) {
    return WorkFilter.builder().languages(List.of(langs)).build();
  }

  // --- SearchMapperIT's expectations

  @Test
  void languageFilterSelectsCodesAndTheUndecided() {
    long zh = languageWork("zh");
    long ja = languageWork("ja");
    languageWork("en");
    long none = languageWork(null);
    index();
    assertThat(ids(languages("zh"))).containsExactly(zh);
    assertThat(ids(languages("zh", "ja"))).containsExactlyInAnyOrder(zh, ja);
    assertThat(ids(languages(""))).containsExactly(none);
    assertThat(ids(languages("zh", ""))).containsExactlyInAnyOrder(zh, none);
    assertThat(count(languages("ja", ""))).isEqualTo(2);
    assertThat(count(languages())).isEqualTo(4);
    assertThat(facet(languages(), "language")).containsExactly(new FacetCount("", 1), new FacetCount("en", 1),
        new FacetCount("ja", 1), new FacetCount("zh", 1));
  }

  @Test
  void onlyIndexedWorksAreListed() {
    long a = indexed("2026-01-01", "a", new String[] {});
    long b = work("NOTIFIED", "2026-01-02", "b", null, new String[] {}, new String[] {}, null);
    work("DISCOVERED", "2026-01-03", "c", null, new String[] {}, new String[] {}, null);
    work("MATCHED", "2026-01-04", "d", null, new String[] {}, new String[] {}, null);
    index();
    assertThat(ids(filter(x -> x))).containsExactly(b, a);
    assertThat(count(filter(x -> x))).isEqualTo(2);
  }

  @Test
  void taxonFilterIncludesDescendants() {
    long w = indexed("2026-01-01", "a", new String[] {});
    name(w, "SPECIES1", false, true); // path SPECIES1, ROOT
    long other = indexed("2026-01-02", "b", new String[] {});
    name(other, "OTHER", false, true);
    index();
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
    index();
    assertThat(ids(filter(x -> x.taxon("ACC")))).containsExactly(w);
  }

  @Test
  void taxonFilterIgnoresReferenceOnlyNames() {
    long w = indexed("2026-01-01", "a", new String[] {});
    name(w, "T1", true, false);
    index();
    assertThat(ids(filter(x -> x.taxon("T1")))).isEmpty();
  }

  @Test
  void mainSubjectOnlyNarrows() {
    long w1 = indexed("2026-01-01", "a", new String[] {});
    name(w1, "T1", false, true);
    long w2 = indexed("2026-01-02", "b", new String[] {});
    name(w2, "T1", false, false);
    index();
    assertThat(ids(filter(x -> x.taxon("T1")))).containsExactlyInAnyOrder(w1, w2);
    assertThat(ids(filter(x -> x.taxon("T1").main()))).containsExactly(w1);
    assertThat(ids(filter(Builder::main))).containsExactly(w1);
  }

  @Test
  void taxgroupFilterIsHierarchical() {
    long beetle = indexed("2026-01-01", "beetle", new String[] {"Coleoptera", "Insects", "Animals"});
    indexed("2026-01-02", "plant", new String[] {"Plants"});
    index();
    assertThat(ids(filter(x -> x.taxgroup("Insects")))).containsExactly(beetle);
    assertThat(ids(filter(x -> x.taxgroup("Coleoptera")))).containsExactly(beetle);
  }

  @Test
  void qSearchesTitleAndAbstract() {
    long a = work("INDEXED", "2026-01-01", "A new weevil", null, new String[] {}, new String[] {}, null);
    long b = work("INDEXED", "2026-01-02", "Other", "about a weevil too", new String[] {}, new String[] {}, null);
    work("INDEXED", "2026-01-03", "Nothing", "nada", new String[] {}, new String[] {}, null);
    index();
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
    index();

    assertThat(facet(filter(x -> x), "code"))
        .containsExactly(new FacetCount("BOTANICAL", 2), new FacetCount("ZOOLOGICAL", 2));
    assertThat(facet(filter(x -> x), "year"))
        .containsExactlyInAnyOrder(new FacetCount("2026", 2), new FacetCount("2025", 1));
    assertThat(facet(filter(x -> x), "level"))
        .containsExactly(new FacetCount("TAXONOMIC", 2), new FacetCount("BROAD", 1));
    // facets honour the filter
    assertThat(facet(filter(x -> x.level("TAXONOMIC")), "taxgroup"))
        .containsExactly(new FacetCount("Animals", 2), new FacetCount("Insects", 1));
    assertThat(facet(filter(x -> x.taxgroup("Plants")), "source")).containsExactly(new FacetCount("" + gen, 1));
    assertThat(facet(filter(x -> x), "hasActs")).containsExactly(new FacetCount("false", 3));
    // all facets of one request, in the order asked
    var page = search.page(filter(x -> x), 1, 0, List.of("year", "code"));
    assertThat(page.facets().keySet()).containsExactly("year", "code");
    assertThat(page.ids()).hasSize(1);
    assertThat(page.total()).isEqualTo(3);
  }

  @Test
  void unknownFacetIsRefused() {
    assertThatThrownBy(() -> search.page(filter(x -> x), 10, 0, List.of("title")))
        .isInstanceOf(IllegalArgumentException.class);
    assertThat(WorkSearch.FACETS).containsExactly("code", "taxgroup", "level", "year", "source", "hasActs", "hasNames",
        "language", "mentionedIn");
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
    index();

    assertThat(ids(filter(x -> x))).hasSize(6);
    assertThat(ids(filter(x -> x.level("SPECIES")))).containsExactly(sp);
    assertThat(ids(filter(x -> x.level("TAXONOMIC", "SPECIES")))).containsExactlyInAnyOrder(t, sp);
    assertThat(ids(filter(x -> x.level("")))).containsExactlyInAnyOrder(n, u, free);
    assertThat(ids(filter(x -> x.level("", "BROAD")))).containsExactlyInAnyOrder(b, n, u, free);
    assertThat(count(filter(x -> x.level("")))).isEqualTo(3);
    assertThat(facet(filter(x -> x), "level")).containsExactlyInAnyOrder(new FacetCount("TAXONOMIC", 1),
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
    index();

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
    index();
    assertThat(ids(filter(x -> x.taxon("MITE").act("SP_NOV")))).containsExactly(mite);
    assertThat(ids(filter(x -> x.taxon("MITE").act("COMB_NOV")))).isEmpty();
    assertThat(ids(filter(x -> x.taxon("PLANT").act("SP_NOV")))).isEmpty();
    assertThat(ids(filter(x -> x.taxgroup("Plants").act("SP_NOV")))).isEmpty();
    assertThat(ids(WorkFilter.builder().name(miteNs).actType("SP_NOV").build())).containsExactly(mite);
    assertThat(ids(filter(x -> x.act("SP_NOV")))).containsExactly(mite);
    // the facet splits the taxon's works the same way
    assertThat(facet(filter(x -> x.taxon("PLANT")), "hasActs")).containsExactly(new FacetCount("false", 2));
    assertThat(facet(filter(x -> x.taxon("MITE")), "hasActs"))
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
    index();
    assertThat(ids(WorkFilter.builder().actType("sp. nov.").build())).containsExactly(a);
    assertThat(ids(WorkFilter.builder().actType("comb. nov.").build())).isEmpty();
    assertThat(ids(WorkFilter.builder().hasActs(true).build())).containsExactly(a);
    assertThat(ids(WorkFilter.builder().hasActs(false).build())).containsExactly(b);
    assertThat(ids(WorkFilter.builder().yearFrom(2025).build())).containsExactly(b);
    assertThat(ids(WorkFilter.builder().yearTo(2025).build())).containsExactly(a);
    assertThat(ids(WorkFilter.builder().yearFrom(2024).yearTo(2026).build())).containsExactlyInAnyOrder(a, b);
    // the name filter keeps reference-only occurrences
    assertThat(ids(WorkFilter.builder().name(ns).build())).containsExactlyInAnyOrder(b);
    assertThat(ids(WorkFilter.builder().name(ns).mainSubjectOnly(true).build())).isEmpty();
    assertThat(ids(filter(x -> x))).hasSize(2);
  }

  @Test
  void sortIsNewestFirst() {
    long old = indexed("2020-01-01", "old", new String[] {});
    long newer = indexed("2026-03-01", "new", new String[] {});
    long undated = work("INDEXED", null, "undated", null, new String[] {}, new String[] {}, null);
    long sameDayLow = indexed("2026-03-01", "same", new String[] {});
    index();
    assertThat(ids(filter(x -> x))).containsExactly(sameDayLow, newer, old, undated);
    assertThat(search.page(filter(x -> x), 2, 1, List.of()).ids()).containsExactly(newer, old);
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
    index();
    assertThat(ids(filter(x -> x))).containsExactly(today, future, issue, lastWeek, backfilled, undated);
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
    index();
    assertThat(ids(WorkFilter.builder().hasSpecies(true).build()))
        .containsExactly(binomialTitle, trinomialAbstract, abbreviated);
    assertThat(ids(WorkFilter.builder().hasSpecies(false).build())).containsExactly(genus, body, reference, none);
    assertThat(count(WorkFilter.builder().hasSpecies(true).build())).isEqualTo(3);
  }

  @Test
  void hasNamesFilterAndFacetReadTheWorkFlag() {
    long named = indexed("2026-01-03", "named", new String[] {});
    long nameless = indexed("2026-01-02", "nameless", new String[] {});
    long namedActs = indexed("2026-01-01", "named with acts", new String[] {});
    jdbc.update("UPDATE work SET has_names = true WHERE id IN (?, ?)", named, namedActs);
    jdbc.update("UPDATE work SET has_acts = true WHERE id = ?", namedActs);
    index();
    assertThat(ids(WorkFilter.NAMED)).containsExactly(named, namedActs);
    assertThat(ids(WorkFilter.builder().hasNames(false).build())).containsExactly(nameless);
    assertThat(ids(WorkFilter.builder().hasNames(true).hasActs(true).build())).containsExactly(namedActs);
    assertThat(count(WorkFilter.NAMED)).isEqualTo(2);
    assertThat(facet(WorkFilter.builder().build(), "hasNames"))
        .containsExactly(new FacetCount("true", 2), new FacetCount("false", 1));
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
    index();
    List<YearCount> years = search.yearCounts(WorkFilter.builder().source(src).build());
    assertThat(years).hasSize(40);
    assertThat(years.get(0).year()).isEqualTo(1990);
    assertThat(years.get(39).year()).isEqualTo(2029);
    assertThat(years).filteredOn(y -> y.year() == 2000).singleElement().satisfies(y -> assertThat(y.works()).isEqualTo(2));
    assertThat(years).extracting(YearCount::year).isSorted();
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
  void mentionedInCountsEachPartAsItsFilter() {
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
    index();

    List<WorkFilter> filters = List.of(
        filter(x -> x), filter(x -> x.main()), filter(x -> x.taxon("INS")), filter(x -> x.taxon("INS").main()),
        filter(x -> x.taxon("ROOT")), filter(x -> x.taxgroup("Arthropods")), filter(x -> x.taxgroup("Plants").main()),
        filter(x -> x.taxgroup("Insects").taxon("PLA")), filter(x -> x.level("TAXONOMIC")), filter(x -> x.code("BOTANICAL")),
        WorkFilter.builder().name(shared).build(), WorkFilter.builder().name(shared).mainSubjectOnly(true).build(),
        WorkFilter.builder().name(shared).taxon("INS").build(), WorkFilter.builder().name(shared).taxon("PLA").build());
    for (WorkFilter f : filters) {
      List<FacetCount> expected = List.of("TITLE", "ABSTRACT", "BODY").stream()
          .map(p -> new FacetCount(p, count(f.withMentionedIn(List.of(p))))).toList();
      assertThat(facet(f, "mentionedIn")).as(f.toString()).isEqualTo(expected);
      // its own value is ignored, while the total and the other facets keep it
      WorkFilter body = f.withMentionedIn(List.of("BODY"));
      var page = search.page(body, 100, 0, List.of("mentionedIn", "code"));
      assertThat(page.facets().get("mentionedIn")).as(f.toString()).isEqualTo(expected);
      assertThat(page.total()).as(f.toString()).isEqualTo(count(body));
      assertThat(page.ids()).as(f.toString()).isEqualTo(ids(body));
      assertThat(page.facets().get("code")).as(f.toString()).isEqualTo(facet(body, "code"));
    }
    // the comparison is not vacuous
    assertThat(facet(filter(x -> x), "mentionedIn")).containsExactly(
        new FacetCount("TITLE", 2), new FacetCount("ABSTRACT", 2), new FacetCount("BODY", 2));
    assertThat(facet(filter(x -> x.taxon("INS").main()), "mentionedIn")).containsExactly(
        new FacetCount("TITLE", 1), new FacetCount("ABSTRACT", 0), new FacetCount("BODY", 0));
    assertThat(facet(filter(x -> x.taxgroup("Plants").main()), "mentionedIn")).containsExactly(
        new FacetCount("TITLE", 0), new FacetCount("ABSTRACT", 1), new FacetCount("BODY", 1));
    assertThat(search.page(filter(x -> x).withMentionedIn(List.of("BODY")), 0, 0, List.of("code")).facets().get("code"))
        .containsExactly(new FacetCount("BOTANICAL", 1), new FacetCount("ZOOLOGICAL", 1));
  }

  // --- q on Elasticsearch

  @Test
  void qReadsWebSearchSyntax() {
    long carabus = work("INDEXED", "2026-01-05", "Carabus nitens sp. nov. from the Alps", null, new String[0], new String[0], null);
    long reversed = work("INDEXED", "2026-01-04", "Bembidion nov. sp.", "Carabus too", new String[0], new String[0], null);
    long baeume = work("INDEXED", "2026-01-03", "Bäume und Käfer", null, new String[0], new String[0], null);
    long baume = work("INDEXED", "2026-01-02", "baume", null, new String[0], new String[0], null);
    jdbc.update("UPDATE work SET title_en = 'Trees and beetles' WHERE id = ?", baeume);
    index();
    assertThat(ids(filter(x -> x.q("carabus nov")))).containsExactly(carabus, reversed);
    assertThat(ids(filter(x -> x.q("\"sp nov\"")))).containsExactly(carabus);
    assertThat(ids(filter(x -> x.q("\"sp nov")))).containsExactly(carabus);
    assertThat(ids(filter(x -> x.q("carabus -bembidion")))).containsExactly(carabus);
    assertThat(ids(filter(x -> x.q("nitens or bembidion")))).containsExactly(carabus, reversed);
    assertThat(ids(filter(x -> x.q("Bäume")))).containsExactly(baeume);
    assertThat(ids(filter(x -> x.q("BAUME")))).containsExactly(baume);
    assertThat(ids(filter(x -> x.q("beetles")))).containsExactly(baeume);
    assertThat(ids(filter(x -> x.q("-carabus")))).containsExactly(baeume, baume);
    for (String q : List.of("-", "\"", "***", "-***", "&|!")) {
      assertThat(search.page(filter(x -> x.q(q)), 20, 0, List.copyOf(WorkSearch.FACETS)).total()).as(q).isZero();
    }
  }

  // --- the feed

  long feedWork(String date, Integer year, String firstSeen, String firstIndexed) {
    int n = SEQ.incrementAndGet();
    return jdbc.queryForObject("INSERT INTO work (doi, title, publication_date, year, state, origin, text_level, "
        + "first_seen_at, first_indexed_at) VALUES (?, ?, ?::date, ?, 'INDEXED', 'LIVE', 'ABSTRACT_ONLY', "
        + "?::timestamptz, ?::timestamptz) RETURNING id", Long.class, "10.9/f" + n, "F" + n, date, year, firstSeen,
        firstIndexed);
  }

  @Test
  void feedKeepsTheWindowAndSortsByFirstIndexed() {
    // today is 14 December 2026 (UTC); a 90-day window starts on 15 September
    search = new WorkSearch(client, new JournalFacts(docMapper, clock), SearchSchema.alias(props.index()),
        java.time.Clock.fixed(Instant.parse("2026-12-14T23:30:00Z"), java.time.ZoneOffset.UTC));
    String seen = "2026-12-10T10:00:00Z";
    long recent = feedWork("2026-12-01", 2026, seen, "2026-12-11T10:00:00Z");
    feedWork("2026-01-01", 2026, seen, "2026-12-11T11:00:00Z"); // published too long ago
    long firstDay = feedWork("2026-09-15", 2026, seen, "2026-12-11T12:00:00Z");
    feedWork("2026-09-14", 2026, seen, "2026-12-11T13:00:00Z"); // the day before the window
    long weekAhead = feedWork("2026-12-21", 2026, seen, "2026-12-11T14:00:00Z");
    feedWork("2026-12-22", 2026, seen, "2026-12-11T15:00:00Z"); // more than 7 days ahead
    // undated: the day first seen (UTC) counts, and a year before the window's is outside
    long undatedNoYear = feedWork(null, null, "2026-12-12T10:00:00Z", null); // feed date = first seen
    feedWork(null, 2001, "2026-12-12T11:00:00Z", null);
    long undatedThisYear = feedWork(null, 2026, "2026-12-12T12:00:00Z", null);
    long undatedLastYearsWindow = feedWork(null, 2026, "2026-09-15T00:30:00Z", "2026-12-13T09:00:00Z");
    feedWork(null, null, "2026-09-14T23:30:00Z", "2026-12-13T10:00:00Z"); // seen the day before the window
    long sameFeedDateLow = feedWork("2026-12-02", 2026, seen, "2026-12-11T10:00:00Z");
    long notListed = feedWork("2026-12-03", 2026, seen, "2026-12-14T10:00:00Z");
    jdbc.update("UPDATE work SET state = 'MATCHED' WHERE id = ?", notListed);
    index();

    assertThat(search.feed(WorkFilter.builder().build(), 90, 100)).containsExactly(undatedLastYearsWindow,
        undatedThisYear, undatedNoYear, weekAhead, firstDay, sameFeedDateLow, recent);
    assertThat(search.feed(WorkFilter.builder().build(), 90, 2)).containsExactly(undatedLastYearsWindow,
        undatedThisYear);
    // a window reaching into last year lets last year's undated works in
    long lastYear = feedWork(null, 2025, "2026-12-12T13:00:00Z", null);
    index();
    assertThat(search.feed(WorkFilter.builder().build(), 90, 100)).doesNotContain(lastYear);
    assertThat(search.feed(WorkFilter.builder().build(), 400, 100)).contains(lastYear);
  }

  @Test
  void feedOfANameIgnoresReferences() {
    search = new WorkSearch(client, new JournalFacts(docMapper, clock), SearchSchema.alias(props.index()),
        java.time.Clock.fixed(Instant.parse("2026-12-14T12:00:00Z"), java.time.ZoneOffset.UTC));
    long inText = feedWork("2026-12-01", 2026, "2026-12-10T10:00:00Z", "2026-12-11T10:00:00Z");
    long inRefs = feedWork("2026-12-01", 2026, "2026-12-10T10:00:00Z", "2026-12-11T11:00:00Z");
    long ns = jdbc.queryForObject("INSERT INTO name_string (name, kind) VALUES ('Feed name', 'SCIENTIFIC') RETURNING id", Long.class);
    for (long[] row : new long[][] {{inText, 0}, {inRefs, 1}}) {
      jdbc.update("INSERT INTO work_name (work_id, name_string_id, mention_count, body_count, in_title, in_abstract, "
          + "in_heading, only_reference, best_snippet, placement_method, salience, main_subject) "
          + "VALUES (?, ?, 1, 1, false, false, false, ?, 's', 'NONE', 0.5, false)", row[0], ns, row[1] == 1);
    }
    index();
    // the search lists both (the name filter keeps reference-only occurrences), the feed only the first
    assertThat(ids(WorkFilter.builder().name(ns).build())).containsExactlyInAnyOrder(inText, inRefs);
    assertThat(search.feed(WorkFilter.builder().name(ns).build(), 90, 100)).containsExactly(inText);
  }

  // --- the journal page's languages

  @Test
  void sourceLanguagesCountListedWorksPerYearAndLanguage() {
    long src = source("TAXONOMIC");
    long other = source("BROAD");
    String[][] rows = {{"2024", "en"}, {"2024", "en"}, {"2024", "de"}, {"2024", null}, {"2024", null}, {"2025", "fr"},
        {"2025", "de"}, {"2023", "zh"}};
    for (String[] r : rows) {
      long w = work("INDEXED", r[0] + "-06-01", "w", null, new String[0], new String[0], src);
      jdbc.update("UPDATE work SET language = ? WHERE id = ?", r[1], w);
    }
    long notified = work("NOTIFIED", "2025-06-01", "w", null, new String[0], new String[0], src);
    jdbc.update("UPDATE work SET language = 'de' WHERE id = ?", notified);
    work("MATCHED", "2024-06-01", "w", null, new String[0], new String[0], src);
    work("INDEXED", "2024-06-01", "w", null, new String[0], new String[0], other);
    jdbc.update("INSERT INTO work (doi, title, state, origin, source_id, language) VALUES ('10.9/ny', 'n', 'INDEXED', 'LIVE', ?, 'en')", src);
    index();
    assertThat(search.sourceLanguages(src)).containsExactly(new LanguageYear("zh", 2023, 1),
        new LanguageYear("", 2024, 2), new LanguageYear("en", 2024, 2), new LanguageYear("de", 2024, 1),
        new LanguageYear("de", 2025, 2), new LanguageYear("fr", 2025, 1));
    assertThat(search.sourceLanguages(other + 1000)).isEmpty();
  }

  // --- what only Elasticsearch can get wrong

  /** Review Focus 4: offset 10,000 and limit 100 (from + size = max_result_window) is answered. */
  @Test
  void lastAllowedPageIsAnswered() {
    String alias = SearchSchema.alias(props.index());
    try {
      SearchFixtures.createIndex(bulkClient, SearchSchema.newIndexName(props.index(), Instant.now()), alias);
    } catch (java.io.IOException e) {
      throw new java.io.UncheckedIOException(e);
    }
    int n = 10_101;
    Instant seen = Instant.parse("2026-12-01T10:00:00Z");
    LocalDate day = LocalDate.of(2026, 12, 1);
    for (int from = 1; from <= n; from += 2000) {
      List<Long> ids = new ArrayList<>();
      Map<Long, WorkDoc> docs = new HashMap<>();
      for (long id = from; id < from + 2000 && id <= n; id++) {
        ids.add(id);
        docs.put(id, new WorkDoc(id, null, 2026, day, seen, day, seen, List.of(), List.of(), false, false, null,
            List.of(), List.of(), "", List.of(), List.of()));
      }
      assertThat(writer.write(bulkClient, alias, ids, docs, true).rejected()).isEmpty();
    }
    try {
      bulkClient.indices().refresh(r -> r.index(alias));
    } catch (java.io.IOException e) {
      throw new java.io.UncheckedIOException(e);
    }
    var page = search.page(WorkFilter.builder().build(), 100, 10_000, List.of());
    assertThat(page.total()).isEqualTo(n);
    // equal list dates: id descending, so offset 10,000 starts at id 101; the 10,101st (id 1) lies beyond the window
    assertThat(page.ids()).hasSize(100);
    assertThat(page.ids().getFirst()).isEqualTo(101L);
    assertThat(page.ids().getLast()).isEqualTo(2L);
  }

  /** Review Focus 1: a 200 with failed shards carries partial totals and facets; it must never be served. */
  @Test
  void responseWithShardFailuresIsUnavailable() {
    ShardStatistics failed = ShardStatistics.of(s -> s.total(2).successful(1).failed(1).skipped(0));
    assertThatThrownBy(() -> WorkSearch.checkShards(failed)).isInstanceOf(SearchUnavailableException.class);
    ShardStatistics ok = ShardStatistics.of(s -> s.total(2).successful(2).failed(0).skipped(0));
    assertThatCode(() -> WorkSearch.checkShards(ok)).doesNotThrowAnyException();
  }

  @Test
  void missingAliasIsUnavailable() {
    indexed("2026-01-01", "a", new String[] {});
    index();
    WorkSearch other = new WorkSearch(client, new JournalFacts(docMapper, clock), props.index() + "-v999");
    WorkFilter all = WorkFilter.builder().build();
    assertThatThrownBy(() -> other.page(all, 20, 0, List.copyOf(WorkSearch.FACETS)))
        .isInstanceOf(SearchUnavailableException.class);
    assertThatThrownBy(() -> other.yearCounts(all)).isInstanceOf(SearchUnavailableException.class);
    assertThatThrownBy(() -> other.feed(all, 90, 20)).isInstanceOf(SearchUnavailableException.class);
    assertThatThrownBy(() -> other.sourceLanguages(1)).isInstanceOf(SearchUnavailableException.class);
    // the alias of this version answers
    assertThat(search.page(all, 20, 0, List.of()).total()).isEqualTo(1);
  }

  @Test
  void unreachableIsUnavailable() throws Exception {
    Rest5Client rest = Rest5Client.builder(List.of(URI.create("http://127.0.0.1:9")))
        .setConnectionConfigCallback(c -> c.setConnectTimeout(Timeout.ofSeconds(1)).setSocketTimeout(Timeout.ofSeconds(1)))
        .build();
    try (var transport = new Rest5ClientTransport(rest, new Jackson3JsonpMapper())) {
      WorkSearch down = new WorkSearch(new ElasticsearchClient(transport), new JournalFacts(docMapper, clock),
          SearchSchema.alias(props.index()));
      assertThatThrownBy(() -> down.page(WorkFilter.builder().build(), 20, 0, List.of()))
          .isInstanceOf(SearchUnavailableException.class);
    }
  }

  @Test
  void journalLevelChangeShowsWithoutReindex() {
    long src = source("BROAD");
    long w = work("INDEXED", "2026-01-01", "w", null, new String[0], new String[0], src);
    index();
    WorkFilter taxonomic = filter(x -> x.level("TAXONOMIC"));
    assertThat(ids(taxonomic)).isEmpty();
    assertThat(facet(filter(x -> x), "level")).containsExactly(new FacetCount("BROAD", 1));
    jdbc.update("UPDATE source SET level = 'TAXONOMIC' WHERE id = ?", src);
    // the journal facts are read again only by a refresh (web's JournalFactsRefresh, every minute)
    clock.advance(java.time.Duration.ofHours(1));
    assertThat(ids(taxonomic)).isEmpty();
    facts.refresh();
    assertThat(ids(taxonomic)).containsExactly(w);
    assertThat(facet(filter(x -> x), "level")).containsExactly(new FacetCount("TAXONOMIC", 1));
  }
}

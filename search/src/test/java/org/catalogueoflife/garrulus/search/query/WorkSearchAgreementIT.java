package org.catalogueoflife.garrulus.search.query;

import static org.assertj.core.api.Assertions.assertThat;

import co.elastic.clients.elasticsearch.ElasticsearchClient;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.Function;
import java.util.stream.Stream;
import life.catalogue.api.vocab.TaxGroup;
import org.assertj.core.api.SoftAssertions;
import org.catalogueoflife.garrulus.search.SearchProperties;
import org.catalogueoflife.garrulus.search.SearchSchema;
import org.catalogueoflife.garrulus.search.admin.SearchIndices;
import org.catalogueoflife.garrulus.search.test.AbstractSearchIT;
import org.catalogueoflife.garrulus.search.test.SearchFixtures;
import org.catalogueoflife.garrulus.store.ident.Identifier;
import org.catalogueoflife.garrulus.store.names.YearCount;
import org.catalogueoflife.garrulus.store.search.FacetCount;
import org.catalogueoflife.garrulus.store.search.JournalFactRow;
import org.catalogueoflife.garrulus.store.search.SearchDocMapper;
import org.catalogueoflife.garrulus.store.search.SearchMapper;
import org.catalogueoflife.garrulus.store.search.WorkFilter;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.ApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * Elasticsearch must answer every filter as the SQL filter does ({@link SearchMapper#workMatches}, the {@code where}
 * fragment of SearchMapper.xml, the oracle): the same works in the same order, the same total, the same facets. One
 * fixture set, indexed once into an index of two shards (so facets merge across shards), and a matrix of filters: each
 * rule alone and the pairs that interact.
 *
 * <p>The fixtures keep the indexer's invariants, which the index relies on: a name only in the references is never a
 * main subject (WorkIndexer), and a work's taxgroups are the groups of its main subjects with their ancestors.
 *
 * <p>The {@code q} cases read {@code work.fts} through the oracle; V34 drops that column, and then they move to fixed
 * expectations ({@code WorkSearchIT}, {@code QueryTextTest}).
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class WorkSearchAgreementIT extends AbstractSearchIT {

  private static final List<String> PARTS = List.of("TITLE", "ABSTRACT", "BODY");

  @Autowired ApplicationContext ctx;
  @Autowired JdbcTemplate jdbc;
  @Autowired SearchMapper sql;
  @Autowired SearchDocMapper docMapper;
  @Autowired SearchProperties props;
  @Autowired @Qualifier("searchClient") ElasticsearchClient client;
  @Autowired @Qualifier("bulkClient") ElasticsearchClient bulkClient;

  private final Fx fx = new Fx();
  private WorkSearch search;
  private WorkSearch otherNoneForm;
  /** Every fixture work (one not listed), in the order of the SQL list: list date descending, undated last, id descending. */
  private List<Long> listOrder;
  private Map<Long, Row> rows;

  /** The ids of the fixture rows. */
  static final class Fx {
    long sTax, sTax2, sSpec, sBroad, sNone, sUnmeasured, sMember;
    long nA, nB, nG, nAb, nR, nI, nS, nP, nM;
    long w1, w2, w3, w4, w5, w6, w7, w8, w9, w10, w11, w12, w13, w14;
  }

  /** What the facets count of a work. */
  record Row(List<String> codes, List<String> taxgroups, Integer year, Long source, boolean hasNames, String language,
      String level) {}

  /** A name string's place: the taxon path and group every work_name row of it gets. */
  record Def(String[] path, String group) {}

  private final Map<Long, Def> defs = new HashMap<>();
  /** Per work, the groups of its main names outside the references (with ancestors), and whether it has one. */
  private final Map<Long, Set<String>> mainGroups = new HashMap<>();
  private final Set<Long> named = new java.util.HashSet<>();

  // --- fixtures

  @BeforeAll
  void fixtures() {
    jdbc.execute("TRUNCATE work, source, name_string, collection CASCADE");
    SearchFixtures.reset(ctx);

    fx.sTax = source("TAXONOMIC", new String[] {"1105", "1110"}, "DIAMOND", "DE");
    fx.sTax2 = source("TAXONOMIC", new String[] {}, "GOLD", "DE");
    fx.sSpec = source("SPECIES", new String[] {"1105"}, "GOLD", "FR");
    fx.sBroad = source("BROAD", new String[] {}, "CLOSED", "DE");
    fx.sNone = source("NONE", new String[] {"1110"}, null, "BR");
    fx.sUnmeasured = source(null, new String[] {}, "DIAMOND", null);
    // a journal without a work, only a member of a collection: the facts must know it
    fx.sMember = source(null, new String[] {}, null, null);

    // zobodat: a measured journal with several works, another measured one and the member without works; springer: two
    // others; nothing: no member
    long zobodat = collection("zobodat");
    long springer = collection("springer");
    collection("nothing");
    member(zobodat, fx.sTax);
    member(zobodat, fx.sSpec);
    member(zobodat, fx.sMember);
    member(springer, fx.sBroad);
    member(springer, fx.sSpec);

    fx.nA = nameString("Carabus nitens", "BINOMIAL", "Coleoptera", "CN", "CAR", "COL", "INS", "ANIM", "ROOT");
    fx.nB = nameString("Carabus auratus", "BINOMIAL", "Coleoptera", "CA", "CAR", "COL", "INS", "ANIM", "ROOT");
    fx.nG = nameString("Carabus", "UNINOMIAL", "Coleoptera", "CAR", "COL", "INS", "ANIM", "ROOT");
    fx.nAb = nameString("C. nitens", "ABBREVIATED", "Coleoptera", "CN", "CAR", "COL", "INS", "ANIM", "ROOT");
    fx.nR = nameString("Bembidion lampros", "BINOMIAL", "Coleoptera", "BL", "BEM", "COL", "INS", "ANIM", "ROOT");
    fx.nI = nameString("Insecta", "UNINOMIAL", "Insects", "INS", "ANIM", "ROOT");
    fx.nS = nameString("Araneus diadematus", "BINOMIAL", "Arachnids", "AD", "ARA", "ANIM", "ROOT");
    fx.nP = nameString("Rosa canina", "BINOMIAL", "Angiosperms", "RC", "ROSA", "PLA", "ROOT");
    fx.nM = nameString("Mus musculus", "BINOMIAL", null, "MM", "ANIM", "ROOT");

    // 1: a new species, main in title and abstract; a minor plant in the body; a name in the references
    fx.w1 = work("INDEXED", "2024-05-10", 2024, fx.sTax, new String[] {"ZOOLOGICAL"}, "en", true,
        "Carabus nitens sp. nov. from the Alps", "A new species of ground beetle.");
    name(fx.w1, fx.nA, true, true, false, 0, false, true, "SP_NOV");
    name(fx.w1, fx.nP, false, false, false, 3, false, false);
    name(fx.w1, fx.nR, false, false, false, 0, true, false);
    mention(fx.w1, fx.nA, "TITLE", "SP_NOV");
    mention(fx.w1, fx.nP, "PARAGRAPH", null);
    mention(fx.w1, fx.nR, "REFERENCE", null);
    identifier(fx.w1, "DOI", "10.1/w1");
    // 2: the same list date as 1; the species minor in the abstract, the genus main in a heading only
    fx.w2 = work("INDEXED", "2024-05-10", 2024, fx.sSpec, new String[] {"ZOOLOGICAL"}, "de", false,
        "Laufkäfer der Alpen", "Carabus nitens im Gebirge.");
    name(fx.w2, fx.nA, false, true, false, 0, false, false);
    name(fx.w2, fx.nG, false, false, true, 0, false, true);
    mention(fx.w2, fx.nA, "ABSTRACT", null);
    mention(fx.w2, fx.nG, "HEADING", null);
    // 3: a combination of the plant (main, abstract); the species cited with its act in the references only
    fx.w3 = work("INDEXED", "2023-01-15", 2023, fx.sBroad, new String[] {"BOTANICAL"}, null, true,
        "Rosa canina comb. nov.", null);
    name(fx.w3, fx.nP, false, true, false, 0, false, true, "COMB_NOV");
    name(fx.w3, fx.nA, false, false, false, 0, true, false, "SP_NOV");
    mention(fx.w3, fx.nP, "ABSTRACT", "COMB_NOV");
    mention(fx.w3, fx.nA, "REFERENCE", "SP_NOV");
    // 4: a journal measured NONE; an insect main in the title, the plant main in the body
    fx.w4 = work("INDEXED", "2022-07-01", 2022, fx.sNone, new String[] {"ZOOLOGICAL", "BOTANICAL"}, "fr", false,
        "Insectes et plantes", "Des insectes sur Rosa canina.");
    name(fx.w4, fx.nI, true, false, false, 0, false, true);
    name(fx.w4, fx.nP, false, false, false, 2, false, true);
    mention(fx.w4, fx.nI, "TITLE", null);
    mention(fx.w4, fx.nP, "PARAGRAPH", null);
    // 5: an unmeasured journal, no names
    fx.w5 = work("INDEXED", "2021-02-02", 2021, fx.sUnmeasured, new String[] {}, "en", false,
        "A note without names", null);
    identifier(fx.w5, "ZENODO", "5");
    // 6: no journal; the species main in the abstract, its act only in a reference (not the work's own)
    fx.w6 = work("INDEXED", "2020-12-31", 2020, null, new String[] {"ZOOLOGICAL"}, null, false,
        "Carabus revisited", "On a species described before.");
    name(fx.w6, fx.nA, false, true, false, 0, false, true, "SP_NOV");
    mention(fx.w6, fx.nA, "ABSTRACT", null);
    mention(fx.w6, fx.nA, "REFERENCE", "SP_NOV");
    // 7: undated, no year; a new genus of spiders in the body
    fx.w7 = work("INDEXED", null, null, fx.sTax, new String[] {"ZOOLOGICAL"}, "en", true,
        "A new genus of orb weavers", null);
    name(fx.w7, fx.nS, false, false, false, 1, false, true, "GEN_NOV");
    mention(fx.w7, fx.nS, "PARAGRAPH", "GEN_NOV");
    // 8: another new species; the first species minor in the title, abbreviated in the abstract
    fx.w8 = work("INDEXED", "2025-03-03", 2025, fx.sTax2, new String[] {"ZOOLOGICAL"}, "es", true,
        "Carabus auratus sp. nov.", "Nueva especie de Carabus, cerca de C. nitens.");
    name(fx.w8, fx.nB, true, true, false, 0, false, true, "SP_NOV");
    name(fx.w8, fx.nA, true, false, false, 0, false, false);
    name(fx.w8, fx.nAb, false, true, false, 0, false, false);
    mention(fx.w8, fx.nB, "TITLE", "SP_NOV");
    mention(fx.w8, fx.nA, "TITLE", null);
    mention(fx.w8, fx.nAb, "ABSTRACT", null);
    identifier(fx.w8, "DOI", "10.1/w8");
    // 9: a main name without a group
    fx.w9 = work("INDEXED", "2019-06-06", 2019, fx.sSpec, new String[] {}, "en", false, "Mus musculus in the lab", null);
    name(fx.w9, fx.nM, true, false, false, 0, false, true);
    mention(fx.w9, fx.nM, "TITLE", null);
    // 10: names in the references only
    fx.w10 = work("INDEXED", "2018-01-01", 2018, fx.sBroad, new String[] {}, null, false, "Citations only", null);
    name(fx.w10, fx.nR, false, false, false, 0, true, false);
    name(fx.w10, fx.nA, false, false, false, 0, true, false);
    mention(fx.w10, fx.nR, "REFERENCE", null);
    mention(fx.w10, fx.nA, "REFERENCE", null);
    // 11: not listed
    fx.w11 = work("MATCHED", "2024-01-01", 2024, fx.sTax, new String[] {"ZOOLOGICAL"}, "en", true,
        "Carabus not listed", null);
    name(fx.w11, fx.nA, true, false, false, 0, false, true, "SP_NOV");
    mention(fx.w11, fx.nA, "TITLE", "SP_NOV");
    // 12: undated with a year; minor names only
    fx.w12 = work("INDEXED", null, 2022, fx.sNone, new String[] {"BOTANICAL"}, "de", false, "Rosa ohne Datum", null);
    name(fx.w12, fx.nP, true, false, false, 0, false, false);
    name(fx.w12, fx.nG, false, false, false, 1, false, false);
    mention(fx.w12, fx.nP, "TITLE", null);
    mention(fx.w12, fx.nG, "PARAGRAPH", null);
    // 13: dated ahead of its first sighting (lists on that day); umlauts in the title
    fx.w13 = work("INDEXED", "2026-01-01", 2026, fx.sTax, new String[] {"ZOOLOGICAL"}, "en", false,
        "Bäume und Käfer", "Carabus in Wäldern.");
    jdbc.update("UPDATE work SET first_seen_at = '2025-12-20T10:00:00Z' WHERE id = ?", fx.w13);
    name(fx.w13, fx.nG, false, true, false, 0, false, true);
    mention(fx.w13, fx.nG, "ABSTRACT", null);
    // 14: a new spider on a plant, both main subjects: the act is the spider's
    fx.w14 = work("INDEXED", "2017-04-04", 2017, fx.sTax, new String[] {"ZOOLOGICAL", "BOTANICAL"}, "en", true,
        "A spider on Rosa canina", "Araneus diadematus sp. nov. on Rosa canina.");
    name(fx.w14, fx.nS, false, true, false, 0, false, true, "SP_NOV");
    name(fx.w14, fx.nP, true, true, false, 0, false, true);
    mention(fx.w14, fx.nS, "ABSTRACT", "SP_NOV");
    mention(fx.w14, fx.nP, "TITLE", null);
    mention(fx.w14, fx.nP, "ABSTRACT", null);

    // the work columns the indexer derives from the names (WorkIndexer): groups of the main subjects, has_names
    for (long w : List.of(fx.w1, fx.w2, fx.w3, fx.w4, fx.w5, fx.w6, fx.w7, fx.w8, fx.w9, fx.w10, fx.w11, fx.w12,
        fx.w13, fx.w14)) {
      jdbc.update("UPDATE work SET taxgroups = ?, has_names = ? WHERE id = ?",
          mainGroups.getOrDefault(w, Set.of()).stream().sorted().toArray(String[]::new), named.contains(w), w);
    }

    listOrder = jdbc.queryForList("SELECT id FROM work ORDER BY work_list_date(publication_date, first_seen_at) "
        + "DESC NULLS LAST, id DESC", Long.class);
    rows = new HashMap<>();
    jdbc.query("SELECT w.id, w.codes, w.taxgroups, w.year, w.source_id, w.has_names, w.language, "
        + "COALESCE(NULLIF(s.level, 'NONE'), '') AS level FROM work w LEFT JOIN source s ON s.id = w.source_id", rs -> {
          rows.put(rs.getLong("id"), new Row(List.of((String[]) rs.getArray("codes").getArray()),
              List.of((String[]) rs.getArray("taxgroups").getArray()), (Integer) rs.getObject("year", Integer.class),
              (Long) rs.getObject("source_id", Long.class), rs.getBoolean("has_names"), rs.getString("language"),
              rs.getString("level")));
        });

    // an index of two shards behind the alias, so every count is merged across shards
    SearchIndices indices = new SearchIndices(bulkClient, props.index());
    String index = SearchSchema.newIndexName(props.index(), Instant.now());
    indices.create(index, 2, Map.of());
    indices.setRefresh(index, "1s");
    indices.moveAlias(SearchSchema.alias(props.index()), null, index);
    SearchFixtures.indexAll(ctx);

    search = new WorkSearch(client, new JournalFacts(docMapper, new MutableClock()), SearchSchema.alias(props.index()));
    // the fixture has more measured journals than others, so level '' is asked as "of an unmeasured journal or of
    // none"; ten journals without works and level make the others the longer list, "of no measured journal"
    List<JournalFactRow> padded = new ArrayList<>(docMapper.journalFacts());
    for (int i = 0; i < 10; i++) padded.add(new JournalFactRow(Long.MAX_VALUE - i, null, List.of(), null, null, List.of()));
    otherNoneForm = new WorkSearch(client, new JournalFacts(() -> padded, new MutableClock()),
        SearchSchema.alias(props.index()));
  }

  @AfterAll
  void cleanUp() {
    SearchFixtures.reset(ctx);
  }

  private long source(String level, String[] subfields, String oa, String country) {
    return jdbc.queryForObject("INSERT INTO source (title, origin, level, subfields, oa_model, country) "
        + "VALUES ('J', 'MANUAL', ?, ?, ?, ?) RETURNING id", Long.class, level, subfields, oa, country);
  }

  private long collection(String slug) {
    return jdbc.queryForObject("INSERT INTO collection (slug, title) VALUES (?, ?) RETURNING id", Long.class, slug,
        slug);
  }

  private void member(long collection, long source) {
    jdbc.update("INSERT INTO collection_source (collection_id, source_id, origin) VALUES (?, ?, 'ADMIN')", collection,
        source);
  }

  private long nameString(String name, String kind, String group, String... path) {
    long id = jdbc.queryForObject("INSERT INTO name_string (name, kind) VALUES (?, ?) RETURNING id", Long.class, name,
        kind);
    defs.put(id, new Def(path, group));
    return id;
  }

  private long work(String state, String date, Integer year, Long source, String[] codes, String language,
      boolean hasActs, String title, String abs) {
    return jdbc.queryForObject("INSERT INTO work (doi, title, abstract, publication_date, year, state, origin, codes, "
        + "source_id, language, has_acts, text_level) VALUES ('10.1/ag' || nextval('work_id_seq'), ?, ?, ?::date, ?, ?, "
        + "'LIVE', ?, ?, ?, ?, 'ABSTRACT_ONLY') RETURNING id", Long.class, title, abs, date, year, state, codes, source,
        language, hasActs);
  }

  /** A work_name row; a name only in the references is never a main subject (WorkIndexer). */
  private void name(long work, long ns, boolean title, boolean abs, boolean heading, int body, boolean ref,
      boolean main, String... acts) {
    if (ref && main) throw new IllegalArgumentException("a name only in the references is never a main subject");
    Def d = defs.get(ns);
    jdbc.update("INSERT INTO work_name (work_id, name_string_id, mention_count, body_count, in_title, in_abstract, "
        + "in_heading, only_reference, act_types, best_snippet, placement_method, usage_id, taxon_path, taxgroup, "
        + "salience, main_subject) VALUES (?, ?, 1, ?, ?, ?, ?, ?, ?, 's', 'MATCH', ?, ?, ?, 0.5, ?)",
        work, ns, body, title, abs, heading, ref, acts, d.path()[0], d.path(), d.group(), main);
    if (main) {
      named.add(work);
      Set<String> groups = mainGroups.computeIfAbsent(work, k -> new LinkedHashSet<>());
      if (d.group() != null) {
        TaxGroup g = TaxGroup.valueOf(d.group());
        groups.add(g.name());
        for (TaxGroup a : g.classification()) groups.add(a.name());
      }
    }
  }

  private void mention(long work, long ns, String blockType, String act) {
    jdbc.update("INSERT INTO mention (work_id, name_string_id, block_id, block_type, start_cp, end_cp, verbatim, "
        + "confidence, snippet, act_type) VALUES (?, ?, 'b', ?, 0, 1, 'v', 1, 's', ?)", work, ns, blockType, act);
  }

  private void identifier(long work, String scheme, String value) {
    jdbc.update("INSERT INTO work_identifier (work_id, scheme, value) VALUES (?, ?, ?)", work, scheme, value);
  }

  // --- the matrix

  record Case(String name, Function<Fx, WorkFilter> filter) {
    @Override
    public String toString() {
      return name;
    }
  }

  private static Case c(String name, Function<Fx, WorkFilter.Builder> f) {
    return new Case(name, x -> f.apply(x).build());
  }

  private static WorkFilter.Builder b() {
    return WorkFilter.builder();
  }

  private static List<String> l(String... v) {
    return List.of(v);
  }

  static Stream<Case> cases() {
    return Stream.of(
        // each rule alone
        c("everything", x -> b()),
        c("hasNames", x -> b().hasNames(true)),
        c("hasNames=false", x -> b().hasNames(false)),
        c("code ZOOLOGICAL", x -> b().code("ZOOLOGICAL")),
        c("code BOTANICAL", x -> b().code("BOTANICAL")),
        c("taxgroup Insects", x -> b().taxgroup("Insects")),
        c("taxgroup Arthropods", x -> b().taxgroup("Arthropods")),
        c("taxgroup Plants", x -> b().taxgroup("Plants")),
        c("taxgroup Coleoptera", x -> b().taxgroup("Coleoptera")),
        c("taxgroup none", x -> b().taxgroupNone(true)),
        c("subfield 1105", x -> b().subfield("1105")),
        c("subfield no journal has", x -> b().subfield("9999")),
        c("level TAXONOMIC", x -> b().level(l("TAXONOMIC"))),
        c("level SPECIES or BROAD", x -> b().level(l("SPECIES", "BROAD"))),
        c("level none", x -> b().level(l(""))),
        c("level none or TAXONOMIC", x -> b().level(l("", "TAXONOMIC"))),
        c("level unknown", x -> b().level(l("FOO"))),
        c("oa DIAMOND", x -> b().oa("DIAMOND")),
        c("oa no journal has", x -> b().oa("HYBRID")),
        c("country DE", x -> b().country("DE")),
        c("source", x -> b().source(x.sTax)),
        c("yearFrom 2022", x -> b().yearFrom(2022)),
        c("yearTo 2021", x -> b().yearTo(2021)),
        c("years 2020 to 2023", x -> b().yearFrom(2020).yearTo(2023)),
        c("hasActs", x -> b().hasActs(true)),
        c("hasActs=false", x -> b().hasActs(false)),
        c("hasSpecies", x -> b().hasSpecies(true)),
        c("hasSpecies=false", x -> b().hasSpecies(false)),
        c("actType SP_NOV", x -> b().actType("SP_NOV")),
        c("actType COMB_NOV", x -> b().actType("COMB_NOV")),
        c("actType GEN_NOV", x -> b().actType("GEN_NOV")),
        c("identifier DOI", x -> b().identifier(new Identifier("DOI", "10.1/w1"))),
        c("identifier ZENODO", x -> b().identifier(new Identifier("ZENODO", "5"))),
        c("identifier unknown", x -> b().identifier(new Identifier("DOI", "10.1/none"))),
        c("language en", x -> b().languages(l("en"))),
        c("language none", x -> b().languages(l(""))),
        c("language de or none", x -> b().languages(l("de", ""))),
        c("q carabus", x -> b().q("carabus")),
        c("q phrase", x -> b().q("\"sp nov\"")),
        c("q minus", x -> b().q("carabus -auratus")),
        c("q or", x -> b().q("rosa or bäume")),
        c("q without tokens", x -> b().q("***")),
        c("taxon ROOT", x -> b().taxon("ROOT")),
        c("taxon COL", x -> b().taxon("COL")),
        c("taxon ROSA", x -> b().taxon("ROSA")),
        c("taxon only in references", x -> b().taxon("BL")),
        c("name", x -> b().name(x.nA)),
        c("name only in references", x -> b().name(x.nR)),
        c("mainSubjectOnly", x -> b().mainSubjectOnly(true)),
        c("mentionedIn TITLE", x -> b().mentionedIn(l("TITLE"))),
        c("mentionedIn BODY", x -> b().mentionedIn(l("BODY"))),
        c("mentionedIn TITLE ABSTRACT", x -> b().mentionedIn(l("TITLE", "ABSTRACT"))),
        // the pairs that interact
        c("taxon INS + TITLE", x -> b().taxon("INS").mentionedIn(l("TITLE"))),
        c("taxon ROOT + ABSTRACT + main", x -> b().taxon("ROOT").mentionedIn(l("ABSTRACT")).mainSubjectOnly(true)),
        c("taxon CAR + main", x -> b().taxon("CAR").mainSubjectOnly(true)),
        c("taxon ROSA + BODY", x -> b().taxon("ROSA").mentionedIn(l("BODY"))),
        c("name + main", x -> b().name(x.nA).mainSubjectOnly(true)),
        c("name + ABSTRACT", x -> b().name(x.nA).mentionedIn(l("ABSTRACT"))),
        c("name only in references + TITLE", x -> b().name(x.nR).mentionedIn(l("TITLE"))),
        c("name + TITLE + main", x -> b().name(x.nA).mentionedIn(l("TITLE")).mainSubjectOnly(true)),
        c("name + taxon + BODY", x -> b().name(x.nP).taxon("ROSA").mentionedIn(l("BODY"))),
        c("taxgroup Insects + TITLE", x -> b().taxgroup("Insects").mentionedIn(l("TITLE"))),
        c("taxgroup Arthropods + BODY", x -> b().taxgroup("Arthropods").mentionedIn(l("BODY"))),
        c("taxgroup Plants + main", x -> b().taxgroup("Plants").mainSubjectOnly(true)),
        c("taxgroup Plants + ABSTRACT + main",
            x -> b().taxgroup("Plants").mentionedIn(l("ABSTRACT")).mainSubjectOnly(true)),
        c("taxgroup Insects + taxon ROSA + BODY", x -> b().taxgroup("Insects").taxon("ROSA").mentionedIn(l("BODY"))),
        c("taxgroup Coleoptera + name + ABSTRACT",
            x -> b().taxgroup("Coleoptera").name(x.nA).mentionedIn(l("ABSTRACT"))),
        c("hasActs + taxon ROOT", x -> b().hasActs(true).taxon("ROOT")),
        c("hasActs=false + taxon COL", x -> b().hasActs(false).taxon("COL")),
        // a spider's act in the abstract, the plant (same root) without one in the title: the TITLE bucket counts the
        // work, the plain filter does not
        c("hasActs=false + taxon ROOT", x -> b().hasActs(false).taxon("ROOT")),
        c("hasActs + taxgroup Insects", x -> b().hasActs(true).taxgroup("Insects")),
        c("hasActs=false + taxgroup Plants", x -> b().hasActs(false).taxgroup("Plants")),
        c("hasActs=false + taxgroup Arachnids", x -> b().hasActs(false).taxgroup("Arachnids")),
        c("hasActs=false + taxgroup Arthropods + TITLE",
            x -> b().hasActs(false).taxgroup("Arthropods").mentionedIn(l("TITLE"))),
        c("hasActs=false + taxgroup Plants + ABSTRACT",
            x -> b().hasActs(false).taxgroup("Plants").mentionedIn(l("ABSTRACT"))),
        c("hasActs + taxgroup Arachnids", x -> b().hasActs(true).taxgroup("Arachnids")),
        c("hasActs + taxgroup Plants", x -> b().hasActs(true).taxgroup("Plants")),
        c("hasActs + name", x -> b().hasActs(true).name(x.nA)),
        c("hasActs=false + name", x -> b().hasActs(false).name(x.nA)),
        c("hasActs + taxon ROOT + main", x -> b().hasActs(true).taxon("ROOT").mainSubjectOnly(true)),
        c("hasActs + taxgroup Arthropods + TITLE", x -> b().hasActs(true).taxgroup("Arthropods").mentionedIn(l("TITLE"))),
        c("hasActs + taxon ROSA + ABSTRACT", x -> b().hasActs(true).taxon("ROSA").mentionedIn(l("ABSTRACT"))),
        c("actType SP_NOV + name", x -> b().actType("SP_NOV").name(x.nA)),
        c("actType SP_NOV + taxon ROOT", x -> b().actType("SP_NOV").taxon("ROOT")),
        c("actType COMB_NOV + taxgroup Plants", x -> b().actType("COMB_NOV").taxgroup("Plants")),
        c("actType SP_NOV + taxgroup Plants", x -> b().actType("SP_NOV").taxgroup("Plants")),
        c("actType SP_NOV + hasActs=false + taxon ROOT", x -> b().actType("SP_NOV").hasActs(false).taxon("ROOT")),
        c("actType SP_NOV + hasActs + taxgroup Animals + main",
            x -> b().actType("SP_NOV").hasActs(true).taxgroup("Animals").mainSubjectOnly(true)),
        c("level none + country DE", x -> b().level(l("")).country("DE")),
        c("level none + country BR", x -> b().level(l("")).country("BR")),
        c("level TAXONOMIC + oa + subfield", x -> b().level(l("TAXONOMIC")).oa("DIAMOND").subfield("1110")),
        c("taxgroup none + main", x -> b().taxgroupNone(true).mainSubjectOnly(true)),
        c("BODY + main", x -> b().mentionedIn(l("BODY")).mainSubjectOnly(true)),
        c("named + taxgroup Insects + TITLE", x -> b().hasNames(true).taxgroup("Insects").mentionedIn(l("TITLE"))),
        c("named + hasActs", x -> b().hasNames(true).hasActs(true)),
        c("hasSpecies + ABSTRACT", x -> b().hasSpecies(true).mentionedIn(l("ABSTRACT"))),
        c("collectionOnly", x -> b().collection("zobodat")),
        c("collection of a journal in two", x -> b().collection("springer")),
        c("collectionAndSource", x -> b().collection("zobodat").source(x.sTax)),
        c("collection and a source outside it", x -> b().collection("zobodat").source(x.sTax2)),
        c("collectionAndTaxon", x -> b().collection("zobodat").taxon("COL")),
        c("collection + level + language", x -> b().collection("springer").level(l("SPECIES", "BROAD")).languages(l("en", ""))),
        c("emptyCollection", x -> b().collection("nothing")),
        c("unknown collection", x -> b().collection("no-such-collection")),
        c("source + yearFrom", x -> b().source(x.sTax).yearFrom(2020)),
        c("code + language + level", x -> b().code("ZOOLOGICAL").languages(l("en", "")).level(l("TAXONOMIC", ""))));
  }

  @Test
  void journalFactsListTheCollectionsAndTheMembersWithoutWorks() {
    var facts = docMapper.journalFacts();
    assertThat(facts).filteredOn(r -> r.id() == fx.sMember).singleElement()
        .satisfies(r -> assertThat(r.collections()).containsExactly("zobodat"));
    assertThat(facts).filteredOn(r -> r.id() == fx.sSpec).singleElement()
        .satisfies(r -> assertThat(r.collections()).containsExactlyInAnyOrder("zobodat", "springer"));
    assertThat(facts).filteredOn(r -> r.id() == fx.sTax2).singleElement()
        .satisfies(r -> assertThat(r.collections()).isEmpty());
  }

  @Test
  void theMatrixIsLargeAndNotVacuous() {
    List<Case> all = cases().toList();
    assertThat(all).hasSizeGreaterThanOrEqualTo(60);
    assertThat(all.stream().map(Case::name).distinct()).hasSameSizeAs(all);
    long listed = listOrder.stream().filter(id -> sql.isIndexed(id)).count();
    long selective = all.stream().map(k -> oracle(k.filter().apply(fx)).size())
        .filter(n -> n > 0 && n < listed).count();
    assertThat(selective).isGreaterThanOrEqualTo(50);
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource("cases")
  void agreesWithTheSqlFilter(Case c) {
    WorkFilter f = c.filter().apply(fx);
    List<Long> expected = oracle(f);
    SoftAssertions soft = new SoftAssertions();

    // every facet in one request: with mentionedIn the query is the union of the filter and its three part filters,
    // the filter the post_filter, the other facets in a filter aggregation of it
    var page = search.page(f, 100, 0, WorkSearch.FACETS);
    soft.assertThat(page.ids()).as("ids").isEqualTo(expected);
    soft.assertThat(page.total()).as("total").isEqualTo(expected.size());
    Map<String, List<FacetCount>> facets = expectedFacets(f, expected);
    for (String facet : WorkSearch.FACETS) {
      soft.assertThat(page.facets().get(facet)).as("facet " + facet).isEqualTo(facets.get(facet));
    }
    // the other form of level '' (FilterQueries.levelNone), in the filter and the level facet's bucket
    var other = otherNoneForm.page(f, 100, 0, WorkSearch.FACETS);
    soft.assertThat(other.ids()).as("ids, other level '' form").isEqualTo(expected);
    soft.assertThat(other.total()).as("total, other level '' form").isEqualTo(expected.size());
    soft.assertThat(other.facets().get("level")).as("facet level, other level '' form").isEqualTo(facets.get("level"));

    // without the mentionedIn facet the query is the filter itself, the facets top-level: another request shape
    List<String> others = WorkSearch.FACETS.stream().filter(x -> !x.equals("mentionedIn")).toList();
    var plain = search.page(f, 100, 0, others);
    soft.assertThat(plain.ids()).as("ids, plain").isEqualTo(expected);
    soft.assertThat(plain.total()).as("total, plain").isEqualTo(expected.size());
    for (String facet : others) {
      soft.assertThat(plain.facets().get(facet)).as("facet " + facet + ", plain").isEqualTo(facets.get(facet));
    }

    // the journal page's year counts
    Map<Integer, Long> years = new TreeMap<>();
    for (long id : expected) if (rows.get(id).year() != null) years.merge(rows.get(id).year(), 1L, Long::sum);
    soft.assertThat(search.yearCounts(f)).as("year counts")
        .isEqualTo(years.entrySet().stream().map(e -> new YearCount(e.getKey(), e.getValue())).toList());
    soft.assertAll();
  }

  @Test
  void pagingGivesTheFourthAndFifth() {
    WorkFilter all = WorkFilter.builder().build();
    List<Long> expected = oracle(all);
    assertThat(expected).hasSizeGreaterThan(5);
    var page = search.page(all, 2, 3, List.of("code"));
    assertThat(page.ids()).containsExactly(expected.get(3), expected.get(4));
    assertThat(page.total()).isEqualTo(expected.size());
    // the two works with one list date: the higher id first
    assertThat(expected.indexOf(fx.w2)).isEqualTo(expected.indexOf(fx.w1) - 1);
    // undated works last
    assertThat(expected.subList(expected.size() - 2, expected.size())).containsExactly(fx.w12, fx.w7);
  }

  // --- the oracle

  /** The fixture works the SQL filter lists, in the SQL list order. */
  private List<Long> oracle(WorkFilter f) {
    return listOrder.stream().filter(id -> sql.workMatches(id, f)).toList();
  }

  /** What counting the oracle's works gives for every facet. */
  private Map<String, List<FacetCount>> expectedFacets(WorkFilter f, List<Long> works) {
    Map<String, Map<String, Long>> counts = new LinkedHashMap<>();
    for (String facet : WorkSearch.FACETS) counts.put(facet, new HashMap<>());
    Set<Long> acts = new java.util.HashSet<>(oracle(withActs(f, true)));
    for (long id : works) {
      Row r = rows.get(id);
      for (String code : r.codes()) counts.get("code").merge(code, 1L, Long::sum);
      if (r.taxgroups().isEmpty()) counts.get("taxgroup").merge("", 1L, Long::sum);
      for (String g : r.taxgroups()) counts.get("taxgroup").merge(g, 1L, Long::sum);
      counts.get("level").merge(r.level(), 1L, Long::sum);
      if (r.year() != null) counts.get("year").merge(r.year().toString(), 1L, Long::sum);
      if (r.source() != null) counts.get("source").merge(r.source().toString(), 1L, Long::sum);
      // with a taxon, name or group the facet splits by an act on a name of it (the oracle of hasActs=true)
      counts.get("hasActs").merge(Boolean.toString(acts.contains(id)), 1L, Long::sum);
      counts.get("hasNames").merge(Boolean.toString(r.hasNames()), 1L, Long::sum);
      counts.get("language").merge(r.language() == null ? "" : r.language(), 1L, Long::sum);
    }
    Map<String, List<FacetCount>> out = new LinkedHashMap<>();
    for (var e : counts.entrySet()) {
      if (e.getKey().equals("mentionedIn")) continue;
      out.put(e.getKey(), e.getValue().entrySet().stream().filter(x -> x.getValue() > 0)
          .map(x -> new FacetCount(x.getKey(), x.getValue()))
          .sorted(Comparator.comparingLong(FacetCount::count).reversed().thenComparing(FacetCount::value))
          .limit(100).toList());
    }
    // per part, the oracle count of the filter with that part alone; all three, in this order, zeros included
    out.put("mentionedIn", PARTS.stream()
        .map(p -> new FacetCount(p, oracle(f.withMentionedIn(List.of(p))).size())).toList());
    return out;
  }

  /** The filter with hasActs set (the record has no builder from a filter). */
  private static WorkFilter withActs(WorkFilter f, boolean hasActs) {
    return new WorkFilter(f.taxon(), f.name(), f.code(), f.taxgroup(), f.subfield(), f.level(), f.oa(), f.country(),
        f.source(), f.collection(), f.yearFrom(), f.yearTo(), hasActs, f.hasNames(), f.hasSpecies(), f.actType(), f.mainSubjectOnly(),
        f.q(), f.identifier(), f.mentionedIn(), f.languages(), f.taxgroupNone(), null);
  }
}

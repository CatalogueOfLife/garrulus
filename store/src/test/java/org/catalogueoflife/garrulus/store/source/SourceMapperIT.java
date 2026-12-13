package org.catalogueoflife.garrulus.store.source;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.catalogueoflife.garrulus.store.AbstractPostgresIT;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

class SourceMapperIT extends AbstractPostgresIT {

  @Autowired SourceMapper sources;
  @Autowired org.springframework.jdbc.core.JdbcTemplate jdbc;
  @Autowired org.apache.ibatis.session.SqlSessionFactory sqlSessions;
  @Autowired org.catalogueoflife.garrulus.store.registry.RegistrationMapper registrations;

  private static Source source(String openalexId, String title, String tier) {
    return new Source(null, openalexId, "1111-2222", List.of("1111-2222"), title, "Pub", "host", true, true, tier,
        "SEED_TOPIC", "{}", true, List.of("sf"), "sf", null, List.of(), "{}", List.of(), "GOLD", "DE", null, null, 50,
        null, null, null, null, "SEED");
  }

  @Test
  void upsertSeedNeverChangesAdminTier() {
    long id = sources.upsertSeed(source("S-admin", "Old", "CANDIDATE"));
    assertThat(sources.setTier(id, "EXCLUDED", false, "ADMIN")).isEqualTo(1);
    long again = sources.upsertSeed(source("S-admin", "New", "FOLLOWED"));
    assertThat(again).isEqualTo(id);
    Source s = sources.findByOpenalexId("S-admin");
    assertThat(s.tier()).isEqualTo("EXCLUDED");
    assertThat(s.active()).isFalse();
    assertThat(s.tierSetBy()).isEqualTo("ADMIN");
    assertThat(s.title()).isEqualTo("New");
    assertThat(s.origin()).isEqualTo("SEED_TOPIC");
  }

  @Test
  void coreTierRefused() {
    for (String old : List.of("CORE", "BROAD")) {
      assertThatThrownBy(() -> jdbc.update("INSERT INTO source (title, tier, origin) VALUES ('Old', ?, 'MANUAL')", old))
          .isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
    }
    long id = sources.upsertSeed(source("S-followed", "Followed", "FOLLOWED"));
    assertThat(sources.get(id).tier()).isEqualTo("FOLLOWED");
  }

  @Test
  void reSeedReplacesIssnsWithOpenAlexsList() {
    long id = sources.upsertSeed(new Source(null, "S-drop", null, List.of("1313-2989", "1175-5326"), "A", null, null, null,
        null, "FOLLOWED", "SEED_TOPIC", "{}", true, List.of(), null, null, List.of(), "{}", List.of(), null, null, null, null,
        null, null, null, null, null, "SEED"));
    sources.upsertSeed(new Source(null, "S-drop", null, List.of("1313-2989"), "A", null, null, null, null, "FOLLOWED",
        "SEED_TOPIC", "{}", true, List.of(), null, null, List.of(), "{}", List.of(), null, null, null, null, null, null,
        null, null, null, "SEED"));
    assertThat(sources.get(id).issns()).containsExactly("1313-2989");
  }

  @Test
  void listHarvestableNeedsOnboarding() {
    long a = sources.upsertSeed(source("S-h-a", "A", "FOLLOWED"));
    long b = sources.upsertSeed(source("S-h-b", "B", "FOLLOWED"));
    assertThat(sources.setOnboarded(a, Instant.now())).isEqualTo(1);
    assertThat(sources.listHarvestable()).extracting(Source::id).contains(a).doesNotContain(b);
    assertThat(sources.listToOnboard()).extracting(Source::id).contains(b).doesNotContain(a);
    assertThat(sources.setLastHarvested(a, Instant.now())).isEqualTo(1);
    assertThat(sources.get(a).lastHarvested()).isNotNull();
    sources.setTier(a, "CANDIDATE", true, "ADMIN");
    assertThat(sources.listHarvestable()).extracting(Source::id).doesNotContain(a);
  }

  // --- the level of a journal (journal levels) --------------------------------------------------------------------

  private long levelSource(String tier) {
    return jdbc.queryForObject("INSERT INTO source (title, tier, origin) VALUES ('Level journal', ?, 'MANUAL') "
        + "RETURNING id", Long.class, tier);
  }

  private long levelWork(long source, int year, String state) {
    return jdbc.queryForObject("INSERT INTO work (doi, title, origin, state, year, source_id) VALUES "
        + "('10.8/' || nextval('work_id_seq'), 't', 'LIVE', ?, ?, ?) RETURNING id", Long.class, state, (short) year,
        source);
  }

  private long levelName(String kind) {
    return jdbc.queryForObject("INSERT INTO name_string (name, kind) VALUES ('Name ' || nextval('name_string_id_seq'), "
        + "?) RETURNING id", Long.class, kind);
  }

  private void levelWorkName(long work, long name, boolean title, boolean abs, boolean onlyReference) {
    jdbc.update("INSERT INTO work_name (work_id, name_string_id, mention_count, body_count, in_title, in_abstract, "
        + "in_heading, only_reference, best_snippet, placement_method, salience, main_subject) "
        + "VALUES (?, ?, 1, 1, ?, ?, false, ?, 's', 'MATCH', 0.5, false)", work, name, title, abs, onlyReference);
  }

  private void levelMention(long work, long name, String block, String act) {
    jdbc.update("INSERT INTO mention (work_id, name_string_id, block_id, block_type, start_cp, end_cp, verbatim, "
        + "confidence, act_type, snippet) VALUES (?, ?, 'b1', ?, 0, 1, 'x', 0.9, ?, 's')", work, name, block, act);
  }

  private LevelBase levelBaseOf(long id, int fromYear, int minWorks) {
    return sources.levelBase(fromYear, minWorks).stream().filter(b -> b.sourceId() == id).findFirst().orElse(null);
  }

  @Test
  void levelBaseCountsSpeciesAndActsInTitleAndAbstractOfIndexedWorks() {
    int year = java.time.LocalDate.now(java.time.ZoneOffset.UTC).getYear();
    long s = levelSource("FOLLOWED");
    long binomial = levelName("BINOMIAL");
    long trinomial = levelName("TRINOMIAL");
    long abbreviated = levelName("ABBREVIATED");
    long uninomial = levelName("UNINOMIAL");
    long infrageneric = levelName("INFRAGENERIC");
    long otu = levelName("OTU");
    List<Long> w = new java.util.ArrayList<>();
    for (int i = 0; i < 4; i++) w.add(levelWork(s, year - 2, i == 3 ? "NOTIFIED" : "INDEXED"));
    levelWork(s, year - 3, "INDEXED"); // outside the window
    levelWork(s, year, "MATCHED"); // not indexed
    // work 0: three species-level names (one in the title, two in the abstract) and kinds that do not count
    levelWorkName(w.get(0), binomial, true, false, false);
    levelWorkName(w.get(0), trinomial, false, true, false);
    levelWorkName(w.get(0), abbreviated, false, true, false);
    levelWorkName(w.get(0), uninomial, true, true, false);
    levelWorkName(w.get(0), infrageneric, true, false, false);
    levelWorkName(w.get(0), otu, false, true, false);
    // work 1: a binomial in the body only and one in the references only: neither counts
    levelWorkName(w.get(1), binomial, false, false, false);
    levelWorkName(w.get(1), trinomial, false, false, true);
    // work 2: a distinct binomial in the abstract; an act in its abstract
    levelWorkName(w.get(2), binomial, false, true, false);
    levelMention(w.get(2), binomial, "ABSTRACT", "SP_NOV");
    levelMention(w.get(2), binomial, "TITLE", "SP_NOV"); // the same work twice: still one work
    // work 3: an act only in the body does not count
    levelMention(w.get(3), binomial, "BODY", "SP_NOV");
    levelMention(w.get(3), binomial, "ABSTRACT", null); // a name without an act

    LevelBase b = levelBaseOf(s, year - 2, 4);
    assertThat(b).isNotNull();
    assertThat(b.works()).isEqualTo(4);
    assertThat(b.speciesPerWork()).isEqualTo(1.0); // 3 + 0 + 1 + 0 over 4 works
    // names of any rank but OTU: work 0 has five (the infrageneric and the uninomial count), work 2 one
    assertThat(b.namesPerWork()).isEqualTo(1.5);
    assertThat(b.actShare()).isEqualTo(0.25);
    assertThat(levelBaseOf(s, year - 2, 5)).isNull(); // fewer works than asked
    assertThat(sources.countRecentIndexed(s, year - 2)).isEqualTo(4);
    assertThat(sources.countRecentIndexed(s, year - 3)).isEqualTo(5);
  }

  @Test
  void levelBaseIsForFollowedJournalsOnly() {
    int year = java.time.LocalDate.now(java.time.ZoneOffset.UTC).getYear();
    long cand = levelSource("CANDIDATE");
    long excluded = levelSource("EXCLUDED");
    for (int i = 0; i < 3; i++) {
      levelWork(cand, year, "INDEXED");
      levelWork(excluded, year, "INDEXED");
    }
    assertThat(levelBaseOf(cand, year - 2, 1)).isNull();
    assertThat(levelBaseOf(excluded, year - 2, 1)).isNull();
  }

  @Test
  void writeLevelWritesFiguresAlwaysAndLevelOnlyWhenNotPinned() {
    long s = levelSource("FOLLOWED");
    assertThat(sources.writeLevel(s, "BROAD", 0.3f, 0.4f, 0.01f, 25, "INDEX")).isEqualTo(1);
    var row = jdbc.queryForMap("SELECT level, level_set_by, species_per_work, names_per_work, act_share, level_works, level_basis, "
        + "level_measured_at FROM source WHERE id = ?", s);
    assertThat(row.get("level")).isEqualTo("BROAD");
    assertThat(row.get("level_set_by")).isEqualTo("MEASURED");
    assertThat(((Number) row.get("species_per_work")).floatValue()).isEqualTo(0.3f);
    assertThat(((Number) row.get("names_per_work")).floatValue()).isEqualTo(0.4f);
    assertThat(((Number) row.get("act_share")).floatValue()).isEqualTo(0.01f);
    assertThat(row.get("level_works")).isEqualTo(25);
    assertThat(row.get("level_basis")).isEqualTo("INDEX");
    assertThat(row.get("level_measured_at")).isNotNull();

    jdbc.update("UPDATE source SET level = 'SPECIES', level_set_by = 'ADMIN', level_measured_at = now() - interval "
        + "'1 day' WHERE id = ?", s);
    java.sql.Timestamp before = jdbc.queryForObject("SELECT level_measured_at FROM source WHERE id = ?",
        java.sql.Timestamp.class, s);
    assertThat(sources.writeLevel(s, "NONE", 0.05f, 0.06f, 0f, 6, "SAMPLE")).isEqualTo(1);
    row = jdbc.queryForMap("SELECT level, level_set_by, species_per_work, level_works, level_basis, level_measured_at "
        + "FROM source WHERE id = ?", s);
    assertThat(row.get("level")).isEqualTo("SPECIES"); // pinned
    assertThat(row.get("level_set_by")).isEqualTo("ADMIN");
    assertThat(((Number) row.get("species_per_work")).floatValue()).isEqualTo(0.05f);
    assertThat(row.get("level_works")).isEqualTo(6);
    assertThat(row.get("level_basis")).isEqualTo("SAMPLE");
    assertThat((java.sql.Timestamp) row.get("level_measured_at")).isAfter(before);
  }

  private void levelSample(long source, String age, int articles, Float species, Float names, Float acts) {
    jdbc.update("INSERT INTO source_sample (source_id, sampled_at, articles, with_abstract, names_per_article, "
        + "species_per_article, act_share) VALUES (?, now() - ?::interval, ?, ?, ?, ?, ?)", source, age, articles,
        articles, names, species, acts);
  }

  @Test
  void sampleLevelBaseTakesTheNewestUsableSampleOfSampleMeasuredJournals() {
    long measured = levelSource("CANDIDATE");
    jdbc.update("UPDATE source SET level = 'BROAD', level_basis = 'SAMPLE' WHERE id = ?", measured);
    levelSample(measured, "3 days", 10, 0.5f, 0.8f, 0.1f);
    levelSample(measured, "2 days", 12, 0.4f, 0.05f, 0f);
    levelSample(measured, "1 day", 3, 2.0f, 3.0f, 0f); // newest, but too small
    long indexed = levelSource("FOLLOWED");
    jdbc.update("UPDATE source SET level = 'SPECIES', level_basis = 'INDEX' WHERE id = ?", indexed);
    levelSample(indexed, "1 day", 20, 0.1f, 0.1f, 0f);
    long old = levelSource("CANDIDATE");
    jdbc.update("UPDATE source SET level = 'NONE', level_basis = 'SAMPLE' WHERE id = ?", old);
    levelSample(old, "1 day", 20, null, 0.3f, 0f); // taken before levels: no species count

    var rows = sources.sampleLevelBase(5).stream()
        .filter(r -> r.sourceId() == measured || r.sourceId() == indexed || r.sourceId() == old).toList();
    assertThat(rows).hasSize(1);
    SampleLevelBase r = rows.getFirst();
    assertThat(r.sourceId()).isEqualTo(measured);
    assertThat(r.articles()).isEqualTo(12);
    assertThat(r.speciesPerArticle()).isEqualTo(0.4f);
    assertThat(r.namesPerArticle()).isEqualTo(0.05f);
    assertThat(r.actShare()).isEqualTo(0f);
  }

  private static AdminSourceQuery q(String tier, Boolean active, String q) {
    return new AdminSourceQuery(tier, active, q, null, null, null, null, null, null, null, null, null, SiteQuery.of(q),
        "id");
  }

  private long withLevel(String oa, String title, String tier, String level) {
    long id = sources.upsertSeed(source(oa, title, tier));
    if (level != null) jdbc.update("UPDATE source SET level = ?, level_set_by = 'MEASURED' WHERE id = ?", level, id);
    return id;
  }

  @Test
  void proposalsFromLevel() {
    long candSpecies = withLevel("S-pl-1", "Proplevel cand species", "CANDIDATE", "SPECIES");
    long candTax = withLevel("S-pl-2", "Proplevel cand taxonomic", "CANDIDATE", "TAXONOMIC");
    long candBroad = withLevel("S-pl-3", "Proplevel cand broad", "CANDIDATE", "BROAD");
    long candNone = withLevel("S-pl-4", "Proplevel cand none", "CANDIDATE", "NONE");
    long candNull = withLevel("S-pl-5", "Proplevel cand null", "CANDIDATE", null);
    long folNone = withLevel("S-pl-6", "Proplevel fol none", "FOLLOWED", "NONE");
    long folBroad = withLevel("S-pl-7", "Proplevel fol broad", "FOLLOWED", "BROAD");
    long folNull = withLevel("S-pl-8", "Proplevel fol null", "FOLLOWED", null);
    long exclNone = withLevel("S-pl-9", "Proplevel excl none", "EXCLUDED", "NONE");
    List<Long> all = List.of(candSpecies, candTax, candBroad, candNone, candNull, folNone, folBroad, folNull, exclNone);
    var flags = sources.adminFlags(all).stream()
        .collect(java.util.stream.Collectors.toMap(AdminSourceFlags::id, f -> String.valueOf(f.proposal())));
    assertThat(flags).containsEntry(candSpecies, "FOLLOW").containsEntry(candTax, "FOLLOW")
        .containsEntry(candBroad, "FOLLOW").containsEntry(candNone, "EXCLUDE").containsEntry(candNull, "null")
        .containsEntry(folNone, "UNFOLLOW").containsEntry(folBroad, "null").containsEntry(folNull, "null")
        .containsEntry(exclNone, "null");
    java.util.function.Function<String, AdminSourceQuery> by = v -> new AdminSourceQuery(null, null, "Proplevel", null,
        null, null, null, null, null, null, null, null, null, "id", v);
    assertThat(sources.adminList(by.apply("FOLLOW"), 50, 0)).extracting(Source::id)
        .containsExactly(candSpecies, candTax, candBroad);
    assertThat(sources.adminList(by.apply("EXCLUDE"), 50, 0)).extracting(Source::id).containsExactly(candNone);
    assertThat(sources.adminList(by.apply("UNFOLLOW"), 50, 0)).extracting(Source::id).containsExactly(folNone);
    assertThat(sources.adminCount(by.apply("FOLLOW"))).isEqualTo(3);
    var any = new AdminSourceQuery(null, null, "Proplevel", null, null, null, null, null, true, null, null, null, null,
        "id");
    assertThat(sources.adminList(any, 50, 0)).extracting(Source::id)
        .containsExactly(candSpecies, candTax, candBroad, candNone, folNone);
    Map<String, Long> counts = sources.proposalCounts();
    assertThat(counts.get("FOLLOW")).isGreaterThanOrEqualTo(3);
    assertThat(counts.get("UNFOLLOW")).isGreaterThanOrEqualTo(1);
  }

  @Test
  void levelFilterAndAdminPin() {
    long tax = withLevel("S-lf-1", "Levelfilter tax", "FOLLOWED", "TAXONOMIC");
    long species = withLevel("S-lf-2", "Levelfilter species", "FOLLOWED", "SPECIES");
    long none = withLevel("S-lf-3", "Levelfilter none", "FOLLOWED", "NONE");
    long unmeasured = withLevel("S-lf-4", "Levelfilter unmeasured", "FOLLOWED", null);
    java.util.function.Function<String, AdminSourceQuery> by = v -> new AdminSourceQuery(null, null, "Levelfilter", null,
        null, null, null, null, null, null, null, null, null, "id", null, v);
    assertThat(sources.adminList(by.apply("SPECIES"), 50, 0)).extracting(Source::id).containsExactly(species);
    assertThat(sources.adminList(by.apply("NONE"), 50, 0)).extracting(Source::id).containsExactly(none);
    assertThat(sources.adminList(by.apply("UNMEASURED"), 50, 0)).extracting(Source::id).containsExactly(unmeasured);
    assertThat(sources.adminCount(by.apply(null))).isEqualTo(4);

    assertThat(sources.setLevelByAdmin(unmeasured, "BROAD")).isEqualTo(1);
    assertThat(jdbc.queryForMap("SELECT level, level_set_by FROM source WHERE id = ?", unmeasured))
        .containsEntry("level", "BROAD").containsEntry("level_set_by", "ADMIN");
    assertThat(sources.releaseLevel(unmeasured)).isEqualTo(1);
    assertThat(jdbc.queryForMap("SELECT level, level_set_by FROM source WHERE id = ?", unmeasured))
        .containsEntry("level", "BROAD").containsEntry("level_set_by", "MEASURED");
    assertThat(sources.releaseLevel(unmeasured)).isZero(); // nothing pinned
    assertThat(sources.adminList(by.apply("TAXONOMIC"), 50, 0)).extracting(Source::id).containsExactly(tax);
  }

  @Test
  void listFiltersAndPages() {
    long a = sources.upsertSeed(source("S-l-a", "Zootaxa listing", "FOLLOWED"));
    long b = sources.upsertSeed(source("S-l-b", "ZooKeys listing", "FOLLOWED"));
    sources.setTier(b, "FOLLOWED", false, "ADMIN");
    assertThat(sources.adminList(q("FOLLOWED", null, "zootaxa LISTING"), 10, 0)).extracting(Source::id).containsExactly(a);
    assertThat(sources.adminList(q(null, false, "listing"), 10, 0)).extracting(Source::id).containsExactly(b);
    assertThat(sources.adminList(q(null, null, "listing"), 1, 0)).hasSize(1);
    assertThat(sources.adminList(q(null, null, "listing"), 1, 1)).hasSize(1);
    assertThat(sources.adminList(q(null, null, "%"), 10, 0)).isEmpty();
    assertThat(sources.countByTier()).anySatisfy(r -> {
      assertThat(r).containsEntry("tier", "FOLLOWED");
      assertThat(((Number) r.get("n")).longValue()).isGreaterThanOrEqualTo(1);
    });
  }

  @Test
  void filtersJournalsMissingAWorkingRouteOrAHomepage() {
    long feed = jdbc.queryForObject("INSERT INTO source (title, origin, homepage) VALUES ('Gapfilter Feed', 'MANUAL', "
        + "'https://gap.ex/feed') RETURNING id", Long.class);
    long broken = jdbc.queryForObject("INSERT INTO source (title, origin) VALUES ('Gapfilter Broken', 'MANUAL') "
        + "RETURNING id", Long.class);
    long oai = jdbc.queryForObject("INSERT INTO source (title, origin, homepage) VALUES ('Gapfilter Oai', 'MANUAL', "
        + "'  ') RETURNING id", Long.class);
    jdbc.update("INSERT INTO source_route (source_id, layer, config, origin, status) VALUES (?, 'FEED', "
        + "'{\"url\":\"https://gap.ex/feed.rss\"}'::jsonb, 'ADMIN', 'ACTIVE')", feed);
    jdbc.update("INSERT INTO source_route (source_id, layer, config, origin, status) VALUES (?, 'FEED', "
        + "'{\"url\":\"https://gap.ex/broken.rss\"}'::jsonb, 'ADMIN', 'BROKEN')", broken);
    jdbc.update("INSERT INTO source_route (source_id, layer, config, origin, status) VALUES (?, 'OAI', "
        + "'{\"base\":\"https://gap.ex/oai\"}'::jsonb, 'ADMIN', 'ACTIVE')", oai);
    assertThat(sources.adminList(gap("FEED", null), 10, 0)).extracting(Source::id)
        .containsExactlyInAnyOrder(broken, oai);
    assertThat(sources.adminList(gap("OAI", null), 10, 0)).extracting(Source::id)
        .containsExactlyInAnyOrder(feed, broken);
    assertThat(sources.adminList(gap(null, false), 10, 0)).extracting(Source::id)
        .containsExactlyInAnyOrder(broken, oai);
    assertThat(sources.adminList(gap(null, true), 10, 0)).extracting(Source::id).containsExactly(feed);
    assertThat(sources.adminList(gap("OAI", true), 10, 0)).extracting(Source::id).containsExactly(feed);
    assertThat(sources.adminCount(gap("FEED", false))).isEqualTo(2);
  }

  private static AdminSourceQuery gap(String missingRoute, Boolean homepage) {
    return new AdminSourceQuery(null, null, "Gapfilter", null, null, null, null, null, null, null, missingRoute, homepage,
        null, "id");
  }

  @Test
  void searchFindsJournalByHomepageHostPathAndRouteUrl() {
    long j1 = jdbc.queryForObject("INSERT INTO source (title, origin, homepage) VALUES ('Bulletin of Sites One', "
        + "'MANUAL', 'https://www.ex.org/j1') RETURNING id", Long.class);
    long j2 = jdbc.queryForObject("INSERT INTO source (title, origin, homepage) VALUES ('Sites Two', 'MANUAL', "
        + "'https://ex.org/j2/') RETURNING id", Long.class);
    jdbc.update("INSERT INTO source_route (source_id, layer, config, origin) VALUES (?, 'FEED', "
        + "'{\"url\":\"https://feeds.ex.org/j1.rss\"}'::jsonb, 'ADMIN')", j1);
    assertThat(sources.adminList(q(null, null, "ex.org"), 10, 0)).extracting(Source::id)
        .containsExactlyInAnyOrder(j1, j2);
    assertThat(sources.adminCount(q(null, null, "https://ex.org/"))).isEqualTo(2);
    assertThat(sources.adminList(q(null, null, "https://ex.org/j1/issue/5"), 10, 0)).extracting(Source::id)
        .containsExactly(j1);
    assertThat(sources.adminList(q(null, null, "ex.org/j2"), 10, 0)).extracting(Source::id).containsExactly(j2);
    assertThat(sources.adminList(q(null, null, "feeds.ex.org/j1.rss"), 10, 0)).extracting(Source::id)
        .containsExactly(j1);
    assertThat(sources.adminList(q(null, null, "https://feeds.ex.org/"), 10, 0)).extracting(Source::id)
        .containsExactly(j1);
    assertThat(sources.adminList(q(null, null, "Bulletin"), 10, 0)).extracting(Source::id).containsExactly(j1);
    assertThat(sources.adminList(q(null, null, "other.org"), 10, 0)).isEmpty();
  }

  @Test
  void insertManualAndFindByTitleKeyAndHost() {
    long id = sources.insertManual(new Source(null, null, null, null, "The Zoo-Taxa", null, null, null, null, "FOLLOWED",
        null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null,
        null, "https://WWW.Mapress.com/zt/"));
    var row = jdbc.queryForMap("SELECT * FROM source WHERE id = ?", id);
    assertThat(row).containsEntry("title", "The Zoo-Taxa").containsEntry("title_set_by", "ADMIN")
        .containsEntry("homepage", "https://WWW.Mapress.com/zt/").containsEntry("homepage_set_by", "ADMIN")
        .containsEntry("tier", "FOLLOWED").containsEntry("tier_set_by", "ADMIN").containsEntry("origin", "MANUAL")
        .containsEntry("active", true);
    assertThat(row.get("openalex_id")).isNull();
    assertThat(sources.listByHomepageHost("mapress.com")).extracting(Source::id).containsExactly(id);
    assertThat(sources.listByHomepageHost("www.mapress.com")).isEmpty();
    assertThat(sources.findByTitleKeyAndHost(JournalTitleKey.of("ZOO TAXA"), HomepageHost.of("http://mapress.com/x")).id())
        .isEqualTo(id);
    assertThat(sources.findByTitleKeyAndHost(JournalTitleKey.of("Other"), "mapress.com")).isNull();
    assertThat(sources.findByTitleKeyAndHost(JournalTitleKey.of("Zoo Taxa"), "other.org")).isNull();
    assertThat(sources.findByTitleKeyAndHost(null, "mapress.com")).isNull();
  }

  @Test
  void findByIssnMatchesLinkingAndOtherIssns() {
    long a = sources.upsertSeed(new Source(null, "S-issn-a", "5555-666X", List.of("5555-666X", "7777-8888"), "A",
        "Pub", "host", true, true, "FOLLOWED", "SEED_TOPIC", "{}", true, List.of("sf"), "sf", null, List.of(), "{}",
        List.of(), "GOLD", "DE", null, null, 50, null, null, null, null, "SEED"));
    assertThat(sources.findByIssn("5555-666X")).extracting(Source::id).containsExactly(a);
    assertThat(sources.findByIssn("5555-666x")).extracting(Source::id).containsExactly(a);
    assertThat(sources.findByIssn("7777-8888")).extracting(Source::id).containsExactly(a);
    assertThat(sources.findByIssn("0000-0000")).isEmpty();
  }

  @Test
  void findByIssnUsesTheIssnIndexes() {
    String sql = sqlSessions.getConfiguration()
        .getMappedStatement("org.catalogueoflife.garrulus.store.source.SourceMapper.findByIssn")
        .getBoundSql(java.util.Map.of("issn", "1175-5326")).getSql().replace("?", "'1175-5326'");
    List<String> plan = jdbc.execute((org.springframework.jdbc.core.ConnectionCallback<List<String>>) c -> {
      List<String> lines = new java.util.ArrayList<>();
      c.setAutoCommit(false);
      try (var st = c.createStatement()) {
        st.execute("SET LOCAL enable_seqscan = off");
        try (var rs = st.executeQuery("EXPLAIN " + sql)) {
          while (rs.next()) lines.add(rs.getString(1));
        }
      } finally {
        c.rollback();
        c.setAutoCommit(true);
      }
      return lines;
    });
    assertThat(String.join("\n", plan)).contains("source_issns_idx").contains("source_issn_l_idx")
        .doesNotContain("Seq Scan");
  }

  /** The statements of a fold in the order SourceFold runs them (its moves, then the guarded delete). */
  private int foldInto(long from, long to) {
    sources.carryAdminData(from, to);
    int moved = sources.moveToHolder(from, to);
    if (sources.deleteFoldable(from) != 1) {
      throw new IllegalStateException("Source " + from + " is no longer a foldable candidate; fold into " + to
          + " abandoned");
    }
    return moved;
  }

  @Test
  void foldDeletesOnlyAFoldableCandidate() {
    long promoted = jdbc.queryForObject("INSERT INTO source (title, origin, tier, tier_set_by) VALUES ('Promoted', "
        + "'DOAJ', 'FOLLOWED', 'ADMIN') RETURNING id", Long.class);
    long curated = jdbc.queryForObject("INSERT INTO source (title, origin, tier, tier_set_by) VALUES ('Curated', "
        + "'DOAJ', 'CANDIDATE', 'ADMIN') RETURNING id", Long.class);
    // an admin promoted it after the fold read it as a candidate: the delete finds nothing (SourceFold then throws and
    // the fold's transaction rolls back, see IdentifySourceHandlerIT)
    assertThat(sources.deleteFoldable(promoted)).isZero();
    assertThat(sources.deleteFoldable(curated)).isZero();
    assertThat(sources.get(promoted)).isNotNull();
    assertThat(sources.get(curated)).isNotNull();
  }

  @Test
  void carryHarvestStateKeepsTheSurvivorsAndTakesTheLaters() {
    long from = jdbc.queryForObject("INSERT INTO source (title, origin, onboarded_at, crossref_history_at, "
        + "last_harvested) VALUES ('From', 'MANUAL', '2026-01-01 12:00+00', '2026-02-01 12:00+00', '2026-06-01 12:00+00') RETURNING id",
        Long.class);
    long into = jdbc.queryForObject("INSERT INTO source (title, origin, crossref_history_at, last_harvested) VALUES "
        + "('Into', 'MANUAL', '2026-03-01 12:00+00', '2026-05-01 12:00+00') RETURNING id", Long.class);

    assertThat(sources.carryHarvestState(from, into)).isEqualTo(1);

    assertThat(jdbc.queryForObject("SELECT to_char(onboarded_at AT TIME ZONE 'UTC', 'YYYY-MM-DD') FROM source WHERE id = ?", String.class, into))
        .isEqualTo("2026-01-01"); // the survivor had none
    assertThat(jdbc.queryForObject("SELECT to_char(crossref_history_at AT TIME ZONE 'UTC', 'YYYY-MM-DD') FROM source WHERE id = ?", String.class,
        into)).isEqualTo("2026-03-01"); // its own stays
    assertThat(jdbc.queryForObject("SELECT to_char(last_harvested AT TIME ZONE 'UTC', 'YYYY-MM-DD') FROM source WHERE id = ?", String.class, into))
        .isEqualTo("2026-06-01"); // the later of the two
    assertThat(sources.carryHarvestState(from, into)).isZero(); // nothing left to change
  }

  @Test
  void aRegistrationFoldedIntoAnExcludedJournalIsNoAdminDecision() {
    long user = jdbc.queryForObject("INSERT INTO app_user (email) VALUES ('fold-excluded@store.test') RETURNING id",
        Long.class);
    long excluded = jdbc.queryForObject("INSERT INTO source (title, origin, tier, active) VALUES ('Nope', 'MANUAL', "
        + "'EXCLUDED', false) RETURNING id", Long.class);
    long core = jdbc.queryForObject("INSERT INTO source (title, origin, tier) VALUES ('Yes', 'MANUAL', 'FOLLOWED') "
        + "RETURNING id", Long.class);
    long a = jdbc.queryForObject("INSERT INTO source (title, origin) VALUES ('A', 'DOAJ') RETURNING id", Long.class);
    long b = jdbc.queryForObject("INSERT INTO source (title, origin) VALUES ('B', 'DOAJ') RETURNING id", Long.class);
    long toExcluded = jdbc.queryForObject("INSERT INTO source_registration (user_id, kind, input, state, outcome, "
        + "source_id, tier_at_identification) VALUES (?, 'ISSN', 'x', 'IDENTIFIED', 'NEW_CANDIDATE', ?, 'CANDIDATE') "
        + "RETURNING id", Long.class, user, a);
    long toCore = jdbc.queryForObject("INSERT INTO source_registration (user_id, kind, input, state, outcome, "
        + "source_id, tier_at_identification) VALUES (?, 'ISSN', 'y', 'IDENTIFIED', 'NEW_CANDIDATE', ?, 'CANDIDATE') "
        + "RETURNING id", Long.class, user, b);
    try {
      foldInto(a, excluded);
      foldInto(b, core);
      // like a direct hit on the excluded journal: nobody declined anything, no mail; the followed one is accepted
      assertThat(jdbc.queryForObject("SELECT tier_at_identification FROM source_registration WHERE id = ?",
          String.class, toExcluded)).isEqualTo("EXCLUDED");
      assertThat(registrations.claimDecisions(10)).extracting(
          org.catalogueoflife.garrulus.store.registry.RegistrationMapper.Decision::id).containsExactly(toCore);
    } finally {
      jdbc.update("DELETE FROM app_user WHERE id = ?", user);
    }
  }

  @Test
  void foldNeverMakesASourceContinueItself() {
    long keep = jdbc.queryForObject("INSERT INTO source (title, origin) VALUES ('Keep', 'MANUAL') RETURNING id", Long.class);
    long dup = jdbc.queryForObject("INSERT INTO source (title, origin, continued_by) VALUES ('Dup', 'MANUAL', ?) "
        + "RETURNING id", Long.class, keep);
    long old = jdbc.queryForObject("INSERT INTO source (title, origin, continued_by) VALUES ('Old', 'MANUAL', ?) "
        + "RETURNING id", Long.class, dup);
    jdbc.update("UPDATE source SET continued_by = ? WHERE id = ?", dup, keep); // keep continues dup, dup continues keep
    foldInto(dup, keep);
    assertThat(jdbc.queryForObject("SELECT continued_by FROM source WHERE id = ?", Long.class, keep)).isNull();
    assertThat(jdbc.queryForObject("SELECT continued_by FROM source WHERE id = ?", Long.class, old)).isEqualTo(keep);
  }

  @Test
  void homepageRoundTripAndAdminWins() {
    long id = sources.upsertSeed(source("S-home", "A", "FOLLOWED"));
    assertThat(sources.get(id).homepage()).isNull();
    assertThat(sources.setHomepageIfUnset(id, "https://a.example/j")).isEqualTo(1);
    assertThat(sources.get(id).homepage()).isEqualTo("https://a.example/j");
    // only when unset
    assertThat(sources.setHomepageIfUnset(id, "https://b.example/j")).isEqualTo(0);
    assertThat(sources.get(id).homepage()).isEqualTo("https://a.example/j");
    // the seeding refreshes a seeded homepage
    sources.upsertSeed(withHomepage(source("S-home", "A", "FOLLOWED"), "https://c.example/j"));
    assertThat(sources.get(id).homepage()).isEqualTo("https://c.example/j");
    // a seed row without a homepage keeps the stored one
    sources.upsertSeed(source("S-home", "A", "FOLLOWED"));
    assertThat(sources.get(id).homepage()).isEqualTo("https://c.example/j");
    // an admin's wins over the seeding and over setHomepageIfUnset
    assertThat(sources.setHomepageByAdmin(id, "https://admin.example/j")).isEqualTo(1);
    sources.upsertSeed(withHomepage(source("S-home", "A", "FOLLOWED"), "https://d.example/j"));
    assertThat(sources.setHomepageIfUnset(id, "https://e.example/j")).isEqualTo(0);
    assertThat(sources.get(id).homepage()).isEqualTo("https://admin.example/j");
    assertThat(jdbc.queryForObject("SELECT homepage_set_by FROM source WHERE id = ?", String.class, id))
        .isEqualTo("ADMIN");
    // clearing by the admin leaves the row admin-owned and empty
    assertThat(sources.setHomepageByAdmin(id, null)).isEqualTo(1);
    sources.upsertSeed(withHomepage(source("S-home", "A", "FOLLOWED"), "https://f.example/j"));
    assertThat(sources.get(id).homepage()).isNull();
  }

  private static Source withHomepage(Source s, String homepage) {
    return new Source(s.id(), s.openalexId(), s.issnL(), s.issns(), s.title(), s.publisher(), s.host(), s.isOa(),
        s.inDoaj(), s.tier(), s.origin(), s.adapterConfig(), s.active(), s.subfields(), s.primarySubfield(),
        s.level(), s.taxgroups(), s.taxgroupShares(), s.codes(), s.oaModel(), s.country(), s.speciesPerWork(),
        s.actShare(), s.worksPerYear(), s.lastHarvested(), s.created(), s.modified(), s.onboardedAt(), s.tierSetBy(),
        "ACTIVE", null, null, null, null, null, null, null, null, null, null, null, "DERIVED", null, List.of(),
        homepage, "MEASURED", null, null, null, null);
  }

  @Test
  void addAndRemoveIssnsNormalised() {
    long id = sources.upsertSeed(new Source(null, "S-issn", "1111-2222", List.of("1111-2222"), "T", null, null, null,
        null, "FOLLOWED", "SEED_TOPIC", "{}", true, List.of(), null, null, List.of(), "{}", List.of(), null, null, null,
        null, null, null, null, null, null, "SEED"));
    assertThat(sources.addIssns(id, List.of("1234-567x", "1111-2222", "1234-567X"))).isEqualTo(1);
    assertThat(sources.get(id).issns()).containsExactlyInAnyOrder("1111-2222", "1234-567X");
    // nothing new: no write
    assertThat(sources.addIssns(id, List.of("1234-567x"))).isEqualTo(0);
    assertThat(sources.findByIssn("1234-567x")).extracting(Source::id).containsExactly(id);
    assertThat(sources.removeIssns(id, List.of("1234-567x"))).isEqualTo(1);
    assertThat(sources.get(id).issns()).containsExactly("1111-2222");
    assertThat(sources.removeIssns(id, List.of("9999-9999"))).isEqualTo(1); // nothing held, but never to come back
    // removing the ISSN-L clears it too
    assertThat(sources.get(id).issnL()).isEqualTo("1111-2222");
    assertThat(sources.removeIssns(id, List.of("1111-2222"))).isEqualTo(1);
    assertThat(sources.get(id).issnL()).isNull();
    assertThat(sources.get(id).issns()).isEmpty();
  }

  private List<String> list(String sql, long id) {
    return jdbc.queryForObject(sql, (rs, n) -> List.of((String[]) rs.getArray(1).getArray()), id);
  }

  @Test
  void seedingKeepsAnAdminsIssnsAndNeverReAddsARemovedOne() {
    long id = sources.upsertSeed(new Source(null, "S-adm", "1111-2222", List.of("1111-2222", "3333-4444"), "T", null,
        null, null, null, "FOLLOWED", "SEED_TOPIC", "{}", true, List.of(), null, null, List.of(), "{}", List.of(), null,
        null, null, null, null, null, null, null, null, "SEED"));
    sources.addIssns(id, List.of("5555-6666"));
    sources.removeIssns(id, List.of("3333-4444", "1111-2222")); // the ISSN-L goes too
    assertThat(sources.get(id).issnL()).isNull();
    // the seeding brings what OpenAlex has: the removed ones again, not the admin's addition
    sources.upsertSeed(new Source(null, "S-adm", "1111-2222", List.of("1111-2222", "3333-4444", "7777-8888"), "T",
        null, null, null, null, "FOLLOWED", "SEED_TOPIC", "{}", true, List.of(), null, null, List.of(), "{}", List.of(),
        null, null, null, null, null, null, null, null, null, "SEED"));
    Source s = sources.get(id);
    assertThat(s.issns()).containsExactly("5555-6666", "7777-8888");
    assertThat(s.issnL()).isNull(); // an ISSN-L the admin removed is not written
    assertThat(list("SELECT issns_added_by_admin FROM source WHERE id = ?", id)).containsExactly("5555-6666");
    assertThat(list("SELECT issns_removed_by_admin FROM source WHERE id = ?", id))
        .containsExactly("1111-2222", "3333-4444");
    // adding a removed one takes it off the list; removing an added one puts it on it
    sources.addIssns(id, List.of("3333-4444"));
    sources.removeIssns(id, List.of("5555-6666"));
    assertThat(list("SELECT issns_added_by_admin FROM source WHERE id = ?", id)).containsExactly("3333-4444");
    assertThat(list("SELECT issns_removed_by_admin FROM source WHERE id = ?", id))
        .containsExactly("1111-2222", "5555-6666");
    assertThat(sources.get(id).issns()).containsExactly("3333-4444", "7777-8888");
  }

  @Test
  void identityWriteRespectsTheAdminsIssns() {
    long id = sources.upsertSeed(new Source(null, "S-adm2", "1111-2222", List.of("1111-2222"), "T", null, null, null,
        null, "FOLLOWED", "SEED_TOPIC", "{}", true, List.of(), null, null, List.of(), "{}", List.of(), null, null, null,
        null, null, null, null, null, null, "SEED"));
    sources.removeIssns(id, List.of("1111-2222", "3333-4444"));
    sources.addIssns(id, List.of("5555-6666"));
    // Crossref, OpenAlex or a fold bring ISSNs and an ISSN-L: the removed ones stay out, the added one stays in
    assertThat(sources.updateIdentity(id, "1111-2222", List.of("1111-2222", "3333-4444", "7777-8888"), null, null,
        null, null, null)).isEqualTo(1);
    Source s = sources.get(id);
    assertThat(s.issns()).containsExactly("5555-6666", "7777-8888");
    assertThat(s.issnL()).isNull();
    // an ISSN-L that is not removed is written
    sources.updateIdentity(id, "7777-8888", List.of(), null, null, null, null, null);
    assertThat(sources.get(id).issnL()).isEqualTo("7777-8888");
    // nothing new: no write
    assertThat(sources.updateIdentity(id, null, List.of("3333-4444"), null, null, null, null, null)).isEqualTo(0);
  }

  @Test
  void foldCarriesTheAdminsIssnsAndHomepage() {
    long keep = sources.upsertSeed(source("S-keep", "Keep", "FOLLOWED"));
    long dup = jdbc.queryForObject("INSERT INTO source (title, origin) VALUES ('Dup', 'MANUAL') RETURNING id", Long.class);
    jdbc.update("UPDATE source SET issns_added_by_admin = '{1000-0001,1000-0002}', "
        + "issns_removed_by_admin = '{1000-0003,1000-0004,1111-2222}', issns = '{1000-0001,1000-0002}' WHERE id = ?", dup);
    // the survivor decided on its own: 1000-0002 removed, 1000-0003 added; its seeded ISSN 1111-2222 is in the loser's removed
    sources.removeIssns(keep, List.of("1000-0002"));
    sources.addIssns(keep, List.of("1000-0003"));
    sources.setHomepageByAdmin(dup, "https://admin.example/j");
    foldInto(dup, keep);
    Source s = sources.get(keep);
    assertThat(list("SELECT issns_added_by_admin FROM source WHERE id = ?", keep))
        .containsExactly("1000-0001", "1000-0003");
    // the loser's removal of an ISSN the survivor holds (1111-2222) is not carried; 1000-0004 is
    assertThat(list("SELECT issns_removed_by_admin FROM source WHERE id = ?", keep))
        .containsExactly("1000-0002", "1000-0004");
    assertThat(s.issns()).containsExactly("1000-0001", "1000-0003", "1111-2222");
    assertThat(s.issnL()).isEqualTo("1111-2222");
    assertThat(s.homepage()).isEqualTo("https://admin.example/j");
    assertThat(jdbc.queryForObject("SELECT homepage_set_by FROM source WHERE id = ?", String.class, keep)).isEqualTo("ADMIN");
  }

  @Test
  void foldNeverStripsTheSurvivorsOwnIssns() {
    long keep = sources.upsertSeed(source("S-own", "Own", "FOLLOWED")); // holds 1111-2222 as its ISSN and ISSN-L
    long dup = jdbc.queryForObject("INSERT INTO source (title, origin) VALUES ('Dup', 'MANUAL') RETURNING id", Long.class);
    // an admin took 1111-2222 off the candidate (wrongly given to it there): no verdict on the survivor's own ISSN
    jdbc.update("UPDATE source SET issns_removed_by_admin = '{1111-2222}' WHERE id = ?", dup);
    foldInto(dup, keep);
    Source s = sources.get(keep);
    assertThat(s.issns()).containsExactly("1111-2222");
    assertThat(s.issnL()).isEqualTo("1111-2222");
    assertThat(list("SELECT issns_removed_by_admin FROM source WHERE id = ?", keep)).isEmpty();
  }

  @Test
  void foldCarriesAHomepageOnlyWhereItBelongs() {
    // a non-admin homepage fills an empty one
    long a = sources.upsertSeed(source("S-ha", "A", "FOLLOWED"));
    long da = sources.insertCandidate(source("S-x", "DA", "CANDIDATE"));
    sources.setHomepageIfUnset(da, "https://seeded.example/j");
    foldInto(da, a);
    assertThat(sources.get(a).homepage()).isEqualTo("https://seeded.example/j");
    assertThat(jdbc.queryForObject("SELECT homepage_set_by FROM source WHERE id = ?", String.class, a)).isNull();
    // ... but not one the survivor has, and not over an admin's
    long b = sources.upsertSeed(source("S-hb", "B", "FOLLOWED"));
    sources.setHomepageByAdmin(b, "https://mine.example/j");
    long db = sources.insertCandidate(source("S-y", "DB", "CANDIDATE"));
    sources.setHomepageIfUnset(db, "https://other.example/j");
    foldInto(db, b);
    assertThat(sources.get(b).homepage()).isEqualTo("https://mine.example/j");
    long c = sources.upsertSeed(withHomepage(source("S-hc", "C", "FOLLOWED"), "https://c-seeded.example/j"));
    long dc = sources.insertCandidate(source("S-z", "DC", "CANDIDATE"));
    sources.setHomepageIfUnset(dc, "https://other2.example/j");
    foldInto(dc, c);
    assertThat(sources.get(c).homepage()).isEqualTo("https://c-seeded.example/j");
    // an admin's emptied homepage on the loser empties the survivor's seeded one: the admin decided
    long d = sources.upsertSeed(withHomepage(source("S-hd", "D", "FOLLOWED"), "https://d-seeded.example/j"));
    long dd = sources.insertCandidate(source("S-w", "DD", "CANDIDATE"));
    sources.setHomepageByAdmin(dd, null);
    foldInto(dd, d);
    assertThat(sources.get(d).homepage()).isNull();
    assertThat(jdbc.queryForObject("SELECT homepage_set_by FROM source WHERE id = ?", String.class, d)).isEqualTo("ADMIN");
  }

  private long insertSource(String title, String tier) {
    return jdbc.queryForObject("INSERT INTO source (title, origin, tier) VALUES (?, 'MANUAL', ?) RETURNING id",
        Long.class, title, tier);
  }

  private long insertWork(long sourceId, String title) {
    return jdbc.queryForObject("INSERT INTO work (source_id, title, origin) VALUES (?, ?, 'LIVE') RETURNING id", Long.class, sourceId,
        title);
  }

  @Test
  void moveWorksMovesAll() {
    long from = insertSource("Merge from", "FOLLOWED");
    long to = insertSource("Merge to", "FOLLOWED");
    long other = insertSource("Merge other", "FOLLOWED");
    long w1 = insertWork(from, "w1");
    long w2 = insertWork(from, "w2");
    long w3 = insertWork(to, "w3");
    long w4 = insertWork(other, "w4");
    jdbc.update("UPDATE work SET modified = now() - interval '1 day' WHERE id IN (?, ?)", w1, w2);
    assertThat(sources.moveWorks(from, to)).isEqualTo(2);
    assertThat(jdbc.queryForList("SELECT id FROM work WHERE source_id = ? ORDER BY id", Long.class, to))
        .containsExactly(w1, w2, w3);
    assertThat(jdbc.queryForObject("SELECT source_id FROM work WHERE id = ?", Long.class, w4)).isEqualTo(other);
    assertThat(sources.hasWorks(from)).isFalse();
    assertThat(jdbc.queryForObject("SELECT modified > now() - interval '1 hour' FROM work WHERE id = ?",
        Boolean.class, w1)).isTrue();
    assertThat(sources.moveWorks(from, to)).isEqualTo(0);
  }

  @Test
  void deleteMergedDeletesAFollowedJournal() {
    long core = jdbc.queryForObject("INSERT INTO source (title, origin, tier, tier_set_by, discipline_set_by) VALUES "
        + "('Followed', 'MANUAL', 'FOLLOWED', 'ADMIN', 'ADMIN') RETURNING id", Long.class);
    long candidate = insertSource("Cand", "CANDIDATE");
    long keep = insertSource("Keeper", "FOLLOWED");
    jdbc.update("INSERT INTO source_route (source_id, layer, config, origin) VALUES (?, 'FEED', "
        + "'{\"url\":\"https://merge.example/f\"}'::jsonb, 'ADMIN')", core);
    assertThat(sources.deleteMerged(core)).isEqualTo(1);
    assertThat(sources.get(core)).isNull();
    assertThat(jdbc.queryForObject("SELECT count(*) FROM source_route WHERE source_id = ?", Long.class, core))
        .isEqualTo(0L);
    assertThat(sources.deleteMerged(candidate)).isEqualTo(1);
    assertThat(sources.deleteMerged(core)).isEqualTo(0);
    assertThat(sources.get(keep)).isNotNull();
  }

  @Test
  void deleteMergedFailsWhileAWorkStillPointsAtTheJournal() {
    long from = insertSource("Still has works", "FOLLOWED");
    long w = insertWork(from, "late work");
    org.assertj.core.api.Assertions.assertThatThrownBy(() -> sources.deleteMerged(from))
        .isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
    assertThat(sources.get(from)).isNotNull();
    assertThat(jdbc.queryForObject("SELECT source_id FROM work WHERE id = ?", Long.class, w)).isEqualTo(from);
  }

  @Test
  void redirectChainCollapses() {
    long b = insertSource("Redirect B", "FOLLOWED");
    long c = insertSource("Redirect C", "FOLLOWED");
    long a = 900_000_001L; // removed: no row any more
    sources.addRedirect(a, b);
    assertThat(sources.redirectOf(a)).isEqualTo(b);
    // B is merged into C: A's redirect is repointed, B gets its own
    sources.addRedirect(b, c);
    assertThat(sources.redirectOf(a)).isEqualTo(c);
    assertThat(sources.redirectOf(b)).isEqualTo(c);
    assertThat(sources.redirectOf(c)).isNull();
    assertThat(jdbc.queryForObject("SELECT count(*) FROM source_redirect WHERE to_id = ?", Long.class, b))
        .isEqualTo(0L);
  }

  @Test
  void aRedirectGoesWithItsTargetAndNeverPointsAtItself() {
    long to = insertSource("Redirect target", "FOLLOWED");
    assertThat(sources.redirectOf(910_000_001L)).isNull();
    org.assertj.core.api.Assertions.assertThatThrownBy(() -> sources.addRedirect(to, to))
        .isInstanceOf(IllegalArgumentException.class);
    sources.addRedirect(910_000_002L, to);
    assertThat(sources.redirectOf(910_000_002L)).isEqualTo(to);
    jdbc.update("DELETE FROM source WHERE id = ?", to);
    assertThat(sources.redirectOf(910_000_002L)).isNull();
  }

  @Test
  void redirectOfUnknownIsNull() {
    assertThat(sources.redirectOf(987_654_321L)).isNull();
  }

  @Test
  void listTitlesGivesTheLightRecordAndCountWorksCountsTheAskedOnes() {
    long a = jdbc.queryForObject("INSERT INTO source (title, origin, tier, host, homepage, openalex_id, issns, "
        + "publication_status) VALUES ('Titles A', 'MANUAL', 'FOLLOWED', 'h.example', 'https://h.example/a', 'S-titles-a', "
        + "'{1111-1111,2222-2222}', 'CEASED') RETURNING id", Long.class);
    long b = insertSource("Titles B", "CANDIDATE");
    insertWork(a, "t1");
    insertWork(a, "t2");
    List<SourceTitle> all = sources.listTitles();
    SourceTitle ta = all.stream().filter(t -> t.id() == a).findFirst().orElseThrow();
    assertThat(ta).isEqualTo(new SourceTitle(a, "Titles A", "FOLLOWED", "h.example", "CEASED", List.of("1111-1111", "2222-2222"),
        "S-titles-a", "https://h.example/a"));
    SourceTitle tb = all.stream().filter(t -> t.id() == b).findFirst().orElseThrow();
    assertThat(sources.countWorks(List.of(a, b))).containsExactlyInAnyOrder(new SourceWorkCount(a, 2));
    assertThat(sources.countWorks(List.of())).isEmpty();
    assertThat(tb.host()).isNull();
    assertThat(tb.issns()).isEmpty();
    assertThat(tb.publicationStatus()).isEqualTo("ACTIVE");
  }

  @Test
  void adminSearchFindsAnAlias() {
    long id = sources.upsertSeed(source("S-q-keep", "Alias search keeper", "FOLLOWED"));
    jdbc.update("INSERT INTO source_openalex_alias (openalex_id, source_id) VALUES ('S9876543', ?)", id);
    assertThat(sources.adminList(q(null, null, "S9876543"), 10, 0)).extracting(Source::id).containsExactly(id);
    assertThat(sources.adminList(q(null, null, "https://openalex.org/s9876543"), 10, 0)).extracting(Source::id)
        .containsExactly(id);
    assertThat(sources.adminCount(q(null, null, "S9876543"))).isEqualTo(1);
  }

  @Test
  void findByOpenalexIdPrefersTheSourceItself() {
    long id = sources.upsertSeed(source("S-q-own", "Own id", "FOLLOWED"));
    long other = sources.upsertSeed(source("S-q-other", "Other", "FOLLOWED"));
    assertThat(sources.findByOpenalexId("S-q-own").id()).isEqualTo(id);
    // the same id also held as an alias of another journal (no constraint forbids it: writers check): the source wins
    jdbc.update("INSERT INTO source_openalex_alias (openalex_id, source_id) VALUES ('S-q-own', ?)", other);
    assertThat(sources.findByOpenalexId("S-q-own").id()).isEqualTo(id);
    // and an id that only an alias holds finds the alias's journal
    jdbc.update("INSERT INTO source_openalex_alias (openalex_id, source_id) VALUES ('S-q-gone', ?)", other);
    assertThat(sources.findByOpenalexId("S-q-gone").id()).isEqualTo(other);
  }
}

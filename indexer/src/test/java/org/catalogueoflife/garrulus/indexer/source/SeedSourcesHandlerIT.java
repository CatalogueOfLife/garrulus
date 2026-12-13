package org.catalogueoflife.garrulus.indexer.source;

import static com.github.tomakehurst.wiremock.client.WireMock.*;
import static org.assertj.core.api.Assertions.assertThat;

import com.github.tomakehurst.wiremock.junit5.WireMockRuntimeInfo;
import com.github.tomakehurst.wiremock.junit5.WireMockTest;
import java.time.Clock;
import java.util.List;
import org.catalogueoflife.garrulus.indexer.AbstractPostgresIT;
import org.catalogueoflife.garrulus.indexer.openalex.OpenAlexClient;
import org.catalogueoflife.garrulus.indexer.registry.CandidateRegistry;
import org.catalogueoflife.garrulus.indexer.registry.IdentityLocks;
import org.catalogueoflife.garrulus.indexer.registry.SeedUpsert;
import org.catalogueoflife.garrulus.store.registry.SourceSignalMapper;
import org.catalogueoflife.garrulus.store.route.SourceRouteMapper;
import org.catalogueoflife.garrulus.store.source.Source;
import org.catalogueoflife.garrulus.store.source.SourceMapper;
import org.catalogueoflife.garrulus.store.task.Task;
import org.catalogueoflife.garrulus.store.task.TaskPriority;
import org.catalogueoflife.garrulus.store.task.TaskQueue;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.AdditionalAnswers;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import tools.jackson.databind.JsonNode;

@WireMockTest(httpPort = 18999)
class SeedSourcesHandlerIT extends AbstractPostgresIT {

  @DynamicPropertySource
  static void props(DynamicPropertyRegistry r) {
    r.add("garrulus.openalex.base-url", () -> "http://localhost:18999");
    r.add("garrulus.http.min-interval.localhost", () -> "0s");
  }

  @Autowired SeedSourcesHandler seed;
  @Autowired AddSourceHandler add;
  @Autowired SourceMapper sources;
  @Autowired org.catalogueoflife.garrulus.indexer.stats.DisciplineService disciplines;
  @Autowired JdbcTemplate jdbc;
  @Autowired OpenAlexClient client;
  @Autowired SourceRouteMapper routes;
  @Autowired TaskQueue queue;
  @Autowired SeedProperties seedProps;
  @Autowired Clock clock;
  @Autowired SeedUpsert upsert;
  @Autowired SourceSignalMapper signals;
  @Autowired SourceSeeder seeder;
  @Autowired CandidateRegistry registry;
  @Autowired TransactionTemplate tx;
  @Autowired IdentityLocks locks;

  @BeforeEach
  void clean() {
    jdbc.update("DELETE FROM task");
    jdbc.update("DELETE FROM api_usage");
    jdbc.update("DELETE FROM source_registration");
    jdbc.update("DELETE FROM app_user WHERE email LIKE '%@seed.test'");
    jdbc.update("DELETE FROM work"); // other ITs of this context leave works behind
    jdbc.update("DELETE FROM source");
  }

  private static void stubRegistry() {
    stubFor(get(urlPathEqualTo("/works")).withQueryParam("filter", containing("primary_topic.id:T14399"))
        .willReturn(okJson(SourceSeederTest.group("t", "S901", "50"))));
    stubFor(get(urlPathEqualTo("/works")).withQueryParam("filter", containing("primary_topic.subfield.id:1105"))
        .willReturn(okJson(SourceSeederTest.group("b", "S901", "60", "S902", "80"))));
    stubFor(get(urlPathEqualTo("/works")).withQueryParam("filter", containing("primary_location.source.id:S"))
        .willReturn(okJson(SourceSeederTest.group("n", "S901", "100", "S902", "100"))));
    stubFor(get(urlPathEqualTo("/sources/S901"))
        .willReturn(okJson(SourceSeederTest.source("S901", "Taxon Journal", ""))));
    stubFor(get(urlPathEqualTo("/sources/S902"))
        .willReturn(okJson(SourceSeederTest.source("S902", "Broad Journal", ""))));
  }

  private static Task task(String type, String payload) {
    return new Task(1, type, payload, TaskPriority.LIVE, null, 1, null, null, null, null, null, null);
  }

  private long onboardTasks() {
    return jdbc.queryForObject("SELECT count(*) FROM task WHERE type = 'ONBOARD_SOURCE'", Long.class);
  }

  @Test
  void seedTwiceKeepsAdminTierAndEnqueuesOnboardingOnce(WireMockRuntimeInfo w) throws Exception {
    stubRegistry();
    seed.handle(task("SEED_SOURCES", "{}"));

    Source core = sources.findByOpenalexId("S901");
    Source broad = sources.findByOpenalexId("S902");
    assertThat(core.tier()).isEqualTo("FOLLOWED");
    assertThat(broad.tier()).isEqualTo("FOLLOWED");
    assertThat(core.origin()).isEqualTo("SEED_TOPIC");
    assertThat(core.tierSetBy()).isEqualTo("SEED");
    assertThat(onboardTasks()).isEqualTo(2);

    // an admin excludes the broad journal
    sources.setTier(broad.id(), "EXCLUDED", false, "ADMIN");
    seed.handle(task("SEED_SOURCES", "{}"));

    assertThat(sources.findByOpenalexId("S902").tier()).isEqualTo("EXCLUDED");
    assertThat(sources.findByOpenalexId("S902").tierSetBy()).isEqualTo("ADMIN");
    assertThat(sources.findByOpenalexId("S902").active()).isFalse();
    assertThat(sources.findByOpenalexId("S901").tier()).isEqualTo("FOLLOWED");
    // the queued onboarding is not duplicated by the second run
    assertThat(onboardTasks()).isEqualTo(2);
    List<String> payloads = jdbc.queryForList(
        "SELECT payload::text FROM task WHERE type = 'ONBOARD_SOURCE' ORDER BY id", String.class);
    assertThat(payloads).hasSize(2).allMatch(p -> p.replace(" ", "").matches("\\{\"sourceId\":\\d+}"));
    assertThat(jdbc.queryForObject("SELECT priority FROM task WHERE type = 'ONBOARD_SOURCE' LIMIT 1", Integer.class))
        .isEqualTo(TaskPriority.BACKGROUND.code());
  }

  @Test
  void addSourceSetsAdminTierAndOnboards(WireMockRuntimeInfo w) throws Exception {
    stubFor(get(urlPathEqualTo("/sources/S903"))
        .willReturn(okJson(SourceSeederTest.source("S903", "Added Journal", ""))));

    add.handle(task("ADD_SOURCE", "{\"openalexId\":\"S903\",\"tier\":\"FOLLOWED\"}"));
    add.handle(task("ADD_SOURCE", "{\"openalexId\":\"S903\",\"tier\":\"FOLLOWED\"}"));

    Source s = sources.findByOpenalexId("S903");
    assertThat(s.origin()).isEqualTo("MANUAL");
    assertThat(s.tier()).isEqualTo("FOLLOWED");
    assertThat(s.tierSetBy()).isEqualTo("ADMIN");
    assertThat(s.active()).isTrue();
    assertThat(onboardTasks()).isEqualTo(1);

    stubFor(get(urlPathEqualTo("/sources/S904"))
        .willReturn(okJson(SourceSeederTest.source("S904", "Candidate", ""))));
    add.handle(task("ADD_SOURCE", "{\"openalexId\":\"S904\",\"tier\":\"CANDIDATE\"}"));
    assertThat(sources.findByOpenalexId("S904").tier()).isEqualTo("CANDIDATE");
    assertThat(onboardTasks()).isEqualTo(1);
  }

  @Test
  void addByIssnCreatesTheJournalWithTheAdminsTitleAndTier() throws Exception {
    add.handle(task("ADD_SOURCE", "{\"issn\":\"0253-116X\",\"title\":\"Linzer biologische Beiträge\","
        + "\"tier\":\"FOLLOWED\"}"));

    Source s = sources.findByIssn("0253-116X").getFirst();
    assertThat(s.title()).isEqualTo("Linzer biologische Beiträge");
    assertThat(sources.titleSetBy(s.id())).isEqualTo("ADMIN");
    assertThat(s.openalexId()).isNull();
    assertThat(s.origin()).isEqualTo("MANUAL");
    assertThat(s.tier()).isEqualTo("FOLLOWED");
    assertThat(s.tierSetBy()).isEqualTo("ADMIN");
    assertThat(s.active()).isTrue();
    assertThat(jdbc.queryForList("SELECT origin || ':' || signal_key FROM source_signal WHERE source_id = ?",
        String.class, s.id())).containsExactly("MANUAL:admin");
    assertThat(jdbc.queryForList("SELECT dedup_key FROM task ORDER BY id", String.class))
        .containsExactly("identify:s" + s.id(), "onboard:" + s.id());

    // again (a retried task): still one journal, one identification, one onboarding
    add.handle(task("ADD_SOURCE", "{\"issn\":\"0253-116X\",\"title\":\"Linzer biologische Beiträge\","
        + "\"tier\":\"FOLLOWED\"}"));
    assertThat(jdbc.queryForObject("SELECT count(*) FROM source", Long.class)).isEqualTo(1);
    assertThat(jdbc.queryForObject("SELECT count(*) FROM task", Long.class)).isEqualTo(2);
  }

  @Test
  void addByIssnOfAKnownJournalSetsTheTierAndKeepsARealTitle() throws Exception {
    long known = jdbc.queryForObject("INSERT INTO source (title, origin, tier, issns) VALUES ('Stapfia', 'DOAJ', "
        + "'CANDIDATE', '{0252-192X}') RETURNING id", Long.class);
    long placeholder = jdbc.queryForObject("INSERT INTO source (title, origin, tier, issns) VALUES ('0253-116X', "
        + "'REGISTERED', 'CANDIDATE', '{0253-116X}') RETURNING id", Long.class);

    add.handle(task("ADD_SOURCE", "{\"issn\":\"0252-192X\",\"title\":\"Stapfia (Linz)\",\"tier\":\"FOLLOWED\"}"));
    add.handle(task("ADD_SOURCE", "{\"issn\":\"0253116x\",\"title\":\"Linzer biologische Beiträge\","
        + "\"tier\":\"CANDIDATE\"}"));

    assertThat(sources.get(known).title()).isEqualTo("Stapfia");
    assertThat(sources.titleSetBy(known)).isNull();
    assertThat(sources.get(known).tier()).isEqualTo("FOLLOWED");
    assertThat(sources.get(placeholder).title()).isEqualTo("Linzer biologische Beiträge");
    assertThat(sources.titleSetBy(placeholder)).isEqualTo("ADMIN");
    assertThat(sources.get(placeholder).tierSetBy()).isEqualTo("ADMIN");
    assertThat(jdbc.queryForObject("SELECT count(*) FROM source", Long.class)).isEqualTo(2);
    assertThat(jdbc.queryForList("SELECT dedup_key FROM task", String.class)).containsExactly("onboard:" + known);
  }

  @Test
  void seedingKeepsAnAdminsTitle(WireMockRuntimeInfo w) throws Exception {
    stubFor(get(urlPathEqualTo("/sources/S903"))
        .willReturn(okJson(SourceSeederTest.source("S903", "Added Journal", ""))));
    add.handle(task("ADD_SOURCE", "{\"openalexId\":\"S903\",\"tier\":\"FOLLOWED\"}"));
    long id = sources.findByOpenalexId("S903").id();
    sources.setTitleByAdmin(id, "The Admin's Title");
    add.handle(task("ADD_SOURCE", "{\"openalexId\":\"S903\",\"tier\":\"FOLLOWED\"}")); // upsertSeed again
    assertThat(sources.get(id).title()).isEqualTo("The Admin's Title");
  }

  private static String zootaxa(String id) {
    return "{\"id\":\"https://openalex.org/" + id + "\",\"display_name\":\"Zootaxa\",\"issn_l\":\"1175-5326\","
        + "\"issn\":[\"1175-5326\",\"1175-5334\"],\"host_organization_name\":\"Magnolia\",\"is_oa\":false}";
  }

  @Test
  void addSourceOfARegisteredCandidateKeepsOneSourceAndCoversTheRegistration(WireMockRuntimeInfo w) throws Exception {
    long cand = jdbc.queryForObject("INSERT INTO source (title, origin, tier, issns) VALUES ('1175-5326', "
        + "'REGISTERED', 'CANDIDATE', '{1175-5326}') RETURNING id", Long.class);
    long user = jdbc.queryForObject("INSERT INTO app_user (email) VALUES ('add@seed.test') RETURNING id", Long.class);
    long reg = jdbc.queryForObject("INSERT INTO source_registration (user_id, kind, input, state, outcome, source_id, "
        + "tier_at_identification) VALUES (?, 'ISSN', '1175-5326', 'IDENTIFIED', 'NEW_CANDIDATE', ?, 'CANDIDATE') "
        + "RETURNING id", Long.class, user, cand);
    stubFor(get(urlPathEqualTo("/sources/S906")).willReturn(okJson(zootaxa("S906"))));

    add.handle(task("ADD_SOURCE", "{\"openalexId\":\"S906\",\"tier\":\"FOLLOWED\"}"));

    assertThat(jdbc.queryForObject("SELECT count(*) FROM source", Long.class)).isEqualTo(1);
    Source s = sources.findByOpenalexId("S906");
    assertThat(s.id()).isEqualTo(cand);
    assertThat(s.tier()).isEqualTo("FOLLOWED");
    assertThat(s.tierSetBy()).isEqualTo("ADMIN");
    assertThat(s.issns()).containsExactly("1175-5326", "1175-5334");
    assertThat(jdbc.queryForObject("SELECT source_id FROM source_registration WHERE id = ?", Long.class, reg))
        .isEqualTo(cand); // the user's registration now points at a followed journal: COVERED
  }

  @Test
  void addSourceAdoptsOneCandidateAndFoldsTheOther(WireMockRuntimeInfo w) throws Exception {
    long print = jdbc.queryForObject("INSERT INTO source (title, origin, tier, issns) VALUES ('P', 'DOAJ', "
        + "'CANDIDATE', '{1175-5326}') RETURNING id", Long.class);
    long online = jdbc.queryForObject("INSERT INTO source (title, origin, tier, issns) VALUES ('E', 'PKP_BEACON', "
        + "'CANDIDATE', '{1175-5334}') RETURNING id", Long.class);
    stubFor(get(urlPathEqualTo("/sources/S907")).willReturn(okJson(zootaxa("S907"))));

    add.handle(task("ADD_SOURCE", "{\"openalexId\":\"S907\",\"tier\":\"FOLLOWED\"}"));

    assertThat(jdbc.queryForObject("SELECT count(*) FROM source", Long.class)).isEqualTo(1);
    assertThat(sources.get(online)).isNull();
    assertThat(sources.get(print).openalexId()).isEqualTo("S907");
    assertThat(sources.get(print).tier()).isEqualTo("FOLLOWED");
  }

  @Test
  void seedingAdoptsTheCandidateUnderTheLocks(WireMockRuntimeInfo w) throws Exception {
    long cand = jdbc.queryForObject("INSERT INTO source (title, origin, tier, issns) VALUES ('E', 'PKP_BEACON', "
        + "'CANDIDATE', '{1175-5334}') RETURNING id", Long.class);
    long other = jdbc.queryForObject("INSERT INTO source (title, origin, tier, issns) VALUES ('P', 'DOAJ', "
        + "'CANDIDATE', '{1175-5326}') RETURNING id", Long.class);
    stubFor(get(urlPathEqualTo("/works")).withQueryParam("filter", containing("primary_topic.id:T14399"))
        .willReturn(okJson(SourceSeederTest.group("t", "S908", "50"))));
    stubFor(get(urlPathEqualTo("/works")).withQueryParam("filter", containing("primary_topic.subfield.id:1105"))
        .willReturn(okJson(SourceSeederTest.group("b", "S908", "60"))));
    stubFor(get(urlPathEqualTo("/works")).withQueryParam("filter", containing("primary_location.source.id:S"))
        .willReturn(okJson(SourceSeederTest.group("n", "S908", "100"))));
    stubFor(get(urlPathEqualTo("/sources/S908")).willReturn(okJson(zootaxa("S908"))));

    seed.handle(task("SEED_SOURCES", "{}"));

    assertThat(jdbc.queryForObject("SELECT count(*) FROM source", Long.class)).isEqualTo(1);
    assertThat(sources.get(cand).openalexId()).isEqualTo("S908");
    assertThat(sources.get(cand).tier()).isEqualTo("FOLLOWED");
    assertThat(sources.get(other)).isNull();
  }

  /** A candidate a user registered, with the PENDING route its page suggested. */
  private long registeredCandidate(String openalexId) {
    long id = jdbc.queryForObject("INSERT INTO source (openalex_id, title, origin, tier) VALUES (?, 'Registered', "
        + "'REGISTERED', 'CANDIDATE') RETURNING id", Long.class, openalexId);
    jdbc.update("INSERT INTO source_route (source_id, layer, config, status, origin) VALUES (?, 'OAI', "
        + "'{\"base\":\"https://journal.example.org/oai\"}'::jsonb, 'PENDING', 'REGISTERED')", id);
    return id;
  }

  private List<String> verifyTasks() {
    return jdbc.queryForList("SELECT dedup_key FROM task WHERE type = 'VERIFY_ROUTE'", String.class);
  }

  @Test
  void promotionVerifiesTheCandidatesPendingRoutes(WireMockRuntimeInfo w) throws Exception {
    // by an admin (ADD_SOURCE of a known journal)
    long added = registeredCandidate("S903");
    stubFor(get(urlPathEqualTo("/sources/S903"))
        .willReturn(okJson(SourceSeederTest.source("S903", "Added Journal", ""))));
    add.handle(task("ADD_SOURCE", "{\"openalexId\":\"S903\",\"tier\":\"CANDIDATE\"}"));
    assertThat(verifyTasks()).isEmpty();
    add.handle(task("ADD_SOURCE", "{\"openalexId\":\"S903\",\"tier\":\"FOLLOWED\"}"));
    long route = jdbc.queryForObject("SELECT id FROM source_route WHERE source_id = ?", Long.class, added);
    assertThat(verifyTasks()).containsExactly("verify-route:" + route);

    // by the seeding
    jdbc.update("DELETE FROM task");
    long seeded = registeredCandidate("S901");
    stubRegistry();
    seed.handle(task("SEED_SOURCES", "{}"));
    assertThat(sources.get(seeded).tier()).isEqualTo("FOLLOWED");
    long route2 = jdbc.queryForObject("SELECT id FROM source_route WHERE source_id = ?", Long.class, seeded);
    assertThat(verifyTasks()).containsExactly("verify-route:" + route2);
  }

  /** A followed journal that kept S900 and took S901 (a merged journal's OpenAlex id) as an alias. */
  private long keptJournalWithAlias() {
    long kept = jdbc.queryForObject("INSERT INTO source (openalex_id, issn_l, issns, title, tier, tier_set_by, origin, onboarded_at) "
        + "VALUES ('S900', '2222-2222', '{2222-2222}', 'Kept Journal', 'FOLLOWED', 'ADMIN', 'MANUAL', now()) RETURNING id",
        Long.class);
    jdbc.update("INSERT INTO source_openalex_alias (openalex_id, source_id) VALUES ('S901', ?)", kept);
    return kept;
  }

  @Test
  void seedingAnAliasOnlyAddsItsSignal(WireMockRuntimeInfo w) throws Exception {
    long kept = keptJournalWithAlias();
    stubRegistry(); // S901 would be followed by the taxonomy rule, S902 by the broad one

    seed.handle(task("SEED_SOURCES", "{}"));

    assertThat(jdbc.queryForObject("SELECT count(*) FROM source", Long.class)).isEqualTo(2); // kept + S902
    assertThat(sources.findByOpenalexId("S901").id()).isEqualTo(kept);
    Source s = sources.get(kept);
    assertThat(s.title()).isEqualTo("Kept Journal");
    assertThat(s.tier()).isEqualTo("FOLLOWED");
    assertThat(s.tierSetBy()).isEqualTo("ADMIN");
    assertThat(s.openalexId()).isEqualTo("S900");
    assertThat(s.issns()).containsExactly("2222-2222");
    assertThat(jdbc.queryForList("SELECT origin || ':' || signal_key FROM source_signal WHERE source_id = ?",
        String.class, kept)).containsExactly("SEED_TOPIC:S901");
    assertThat(jdbc.queryForObject("SELECT detail->>'taxonomyWorks' FROM source_signal WHERE source_id = ?",
        String.class, kept)).isEqualTo("50");
    verify(0, getRequestedFor(urlPathEqualTo("/sources/S901"))); // the removed source is not even read
    assertThat(sources.findByOpenalexId("S902").tier()).isEqualTo("FOLLOWED"); // the others are seeded as ever
    assertThat(onboardTasks()).isEqualTo(1); // S902 only
  }

  /** K = S900 (SEED-tiered CANDIDATE, a trickle of its own) with S901 (the live online source) as its alias. */
  private long seedTieredKeptJournal() {
    long kept = keptJournalWithAlias();
    jdbc.update("UPDATE source SET tier = 'CANDIDATE', tier_set_by = 'SEED' WHERE id = ?", kept);
    return kept;
  }

  private static void stubSplitJournal(boolean keptFirst, boolean keptSeen) {
    String[] taxonomy = keptSeen ? (keptFirst ? new String[] {"S900", "2", "S901", "50"}
        : new String[] {"S901", "50", "S900", "2"}) : new String[] {"S901", "50"};
    String[] broad = keptSeen ? (keptFirst ? new String[] {"S900", "12", "S901", "60"}
        : new String[] {"S901", "60", "S900", "12"}) : new String[] {"S901", "60"};
    stubFor(get(urlPathEqualTo("/works")).withQueryParam("filter", containing("primary_topic.id:T14399"))
        .willReturn(okJson(SourceSeederTest.group("t", taxonomy))));
    stubFor(get(urlPathEqualTo("/works")).withQueryParam("filter", containing("primary_topic.subfield.id:1105"))
        .willReturn(okJson(SourceSeederTest.group("b", broad))));
    stubFor(get(urlPathEqualTo("/works")).withQueryParam("filter", containing("primary_location.source.id:S"))
        .willReturn(okJson(SourceSeederTest.group("n", keptSeen ? new String[] {"S900", "60", "S901", "100"}
            : new String[] {"S901", "100"}))));
    stubFor(get(urlPathEqualTo("/sources/S900"))
        .willReturn(okJson(SourceSeederTest.source("S900", "Kept Journal", ""))));
  }

  private void assertKeptJournalIsCore(long kept) {
    Source s = sources.get(kept);
    assertThat(s.tier()).isEqualTo("FOLLOWED");
    assertThat(s.tierSetBy()).isEqualTo("SEED");
    assertThat(s.openalexId()).isEqualTo("S900");
    assertThat(jdbc.queryForObject("SELECT count(*) FROM source", Long.class)).isEqualTo(1); // the alias is no row
    // the signals stay separate: the journal's own counts, and the alias's under its own key
    assertThat(jdbc.queryForObject("SELECT detail->>'taxonomyWorks' FROM source_signal WHERE source_id = ? "
        + "AND signal_key = 'S901'", String.class, kept)).isEqualTo("50");
    assertThat(jdbc.queryForList("SELECT signal_key FROM source_signal WHERE source_id = ? ORDER BY signal_key",
        String.class, kept)).containsExactly("", "S901");
    verify(0, getRequestedFor(urlPathEqualTo("/sources/S901")));
  }

  @Test
  void seedingTiersAJournalFromItsOwnAndItsAliasesCounts(WireMockRuntimeInfo w) throws Exception {
    long kept = seedTieredKeptJournal();
    stubSplitJournal(true, true); // own counts alone: CANDIDATE; with the alias: FOLLOWED

    seed.handle(task("SEED_SOURCES", "{}"));

    assertKeptJournalIsCore(kept);
    assertThat(jdbc.queryForObject("SELECT detail->>'taxonomyWorks' FROM source_signal WHERE source_id = ? "
        + "AND signal_key = ''", String.class, kept)).isEqualTo("2"); // not the sum
  }

  @Test
  void aliasTierDoesNotDependOnTheOrderInTheOpenAlexPages(WireMockRuntimeInfo w) throws Exception {
    long kept = seedTieredKeptJournal();
    stubSplitJournal(false, true); // the alias is listed before the kept journal

    seed.handle(task("SEED_SOURCES", "{}"));

    assertKeptJournalIsCore(kept);
  }

  @Test
  void aKeptJournalTheRunDidNotSeeIsTieredFromItsAliases(WireMockRuntimeInfo w) throws Exception {
    long kept = seedTieredKeptJournal();
    jdbc.update("UPDATE source SET tier = 'FOLLOWED' WHERE id = ?", kept);
    stubSplitJournal(true, false); // S900 has no articles in the window at all: S901's counts decide

    seed.handle(task("SEED_SOURCES", "{}"));

    assertThat(sources.get(kept).tier()).isEqualTo("FOLLOWED");
    assertThat(sources.get(kept).tierSetBy()).isEqualTo("SEED");
    // the journal's own signal is not written with counts the run did not see (zeros): only the alias's signal is
    assertThat(jdbc.queryForList("SELECT signal_key FROM source_signal WHERE source_id = ? ORDER BY signal_key",
        String.class, kept)).containsExactly("S901");
  }

  @Test
  void aKeptJournalTheRunDidNotSeeKeepsItsOwnSignal(WireMockRuntimeInfo w) throws Exception {
    long kept = seedTieredKeptJournal();
    jdbc.update("INSERT INTO source_signal (source_id, origin, signal_key, detail) VALUES (?, 'SEED_TOPIC', '', "
        + "'{\"taxonomyWorks\":7,\"broadWorks\":9,\"totalWorks\":30}'::jsonb)", kept);
    stubSplitJournal(true, false);

    seed.handle(task("SEED_SOURCES", "{}"));

    assertThat(jdbc.queryForObject("SELECT detail->>'taxonomyWorks' FROM source_signal WHERE source_id = ? "
        + "AND signal_key = ''", String.class, kept)).isEqualTo("7"); // not overwritten with zeros
  }

  /** A mapper that reports no holder of {@code id} on its first lookup, as before a merge that commits just after. */
  private SourceMapper blindOnce(String id) {
    SourceMapper blind = Mockito.mock(SourceMapper.class, AdditionalAnswers.delegatesTo(sources));
    Mockito.doReturn(null).doAnswer(inv -> sources.findByOpenalexId(id)).when(blind).findByOpenalexId(id);
    return blind;
  }

  @Test
  void anAliasWrittenBetweenTheCheckAndTheLockedWriteOnlyAddsItsSignal(WireMockRuntimeInfo w) throws Exception {
    long kept = keptJournalWithAlias();
    stubRegistry();
    SourceSeeder racing = new SourceSeeder(client, blindOnce("S901"), routes, queue, seedProps, clock, disciplines,
        upsert, signals, true);

    racing.seed();

    assertThat(jdbc.queryForObject("SELECT count(*) FROM source WHERE openalex_id = 'S901'", Long.class)).isZero();
    assertThat(jdbc.queryForList("SELECT signal_key FROM source_signal WHERE source_id = ? ORDER BY signal_key",
        String.class, kept)).containsExactly("S901");
    assertThat(sources.get(kept).title()).isEqualTo("Kept Journal");
  }

  @Test
  void anAliasAddedBetweenTheCheckAndTheLockedWriteIsPromotedAsTheKeptJournal(WireMockRuntimeInfo w) throws Exception {
    long kept = keptJournalWithAlias();
    jdbc.update("UPDATE source SET tier = 'CANDIDATE', tier_set_by = 'SEED' WHERE id = ?", kept);
    stubFor(get(urlPathEqualTo("/sources/S901")).willReturn(okJson(SourceSeederTest.source("S901", "Old", ""))));
    AddSourceHandler racing = new AddSourceHandler(client, blindOnce("S901"), seeder, disciplines, upsert, registry,
        tx, routes, signals, locks, clock);

    racing.handle(task("ADD_SOURCE", "{\"openalexId\":\"S901\",\"tier\":\"FOLLOWED\"}"));

    assertThat(jdbc.queryForObject("SELECT count(*) FROM source", Long.class)).isEqualTo(1);
    Source s = sources.get(kept);
    assertThat(s.tier()).isEqualTo("FOLLOWED");
    assertThat(s.tierSetBy()).isEqualTo("ADMIN");
    assertThat(s.title()).isEqualTo("Kept Journal");
    assertThat(jdbc.queryForList("SELECT dedup_key FROM task WHERE type = 'ONBOARD_SOURCE'", String.class))
        .containsExactly("onboard:" + kept);
  }

  @Test
  void anAdminTierOfAJournalWithAliasesIsLeftAlone(WireMockRuntimeInfo w) throws Exception {
    long kept = keptJournalWithAlias(); // followed, tier_set_by ADMIN
    stubSplitJournal(true, true);

    seed.handle(task("SEED_SOURCES", "{}"));

    assertThat(sources.get(kept).tier()).isEqualTo("FOLLOWED");
    assertThat(sources.get(kept).tierSetBy()).isEqualTo("ADMIN");
  }

  @Test
  void addSourceOfAnAliasPromotesTheKeptJournal(WireMockRuntimeInfo w) throws Exception {
    long kept = keptJournalWithAlias();
    jdbc.update("UPDATE source SET tier = 'CANDIDATE', tier_set_by = 'SEED' WHERE id = ?", kept);

    add.handle(task("ADD_SOURCE", "{\"openalexId\":\"S901\",\"tier\":\"FOLLOWED\"}"));

    assertThat(jdbc.queryForObject("SELECT count(*) FROM source", Long.class)).isEqualTo(1);
    Source s = sources.get(kept);
    assertThat(s.tier()).isEqualTo("FOLLOWED");
    assertThat(s.tierSetBy()).isEqualTo("ADMIN");
    assertThat(s.title()).isEqualTo("Kept Journal");
    assertThat(s.openalexId()).isEqualTo("S900");
    assertThat(jdbc.queryForList("SELECT dedup_key FROM task WHERE type = 'ONBOARD_SOURCE'", String.class))
        .containsExactly("onboard:" + kept);
    verify(0, getRequestedFor(urlPathEqualTo("/sources/S901")));
  }

  private static String withTopics() {
    return SourceSeederTest.source("S905", "Topical", ",\"topics\":["
        + "{\"id\":\"https://openalex.org/T1\",\"display_name\":\"One\",\"count\":70,"
        + "\"subfield\":{\"id\":\"https://openalex.org/subfields/1109\"}},"
        + "{\"id\":\"https://openalex.org/T2\",\"display_name\":\"Two\",\"count\":30,"
        + "\"subfield\":{\"id\":\"https://openalex.org/subfields/1103\"}}]");
  }

  private String subfields(long id) {
    return jdbc.queryForObject("SELECT coalesce(array_to_string(subfields, ','), '') FROM source WHERE id = ?",
        String.class, id);
  }

  @Test
  void disciplinesAreDerivedOnAddAndSurviveReseedAndAdminSetting(WireMockRuntimeInfo w) throws Exception {
    stubFor(get(urlPathEqualTo("/sources/S905")).willReturn(okJson(withTopics())));
    add.handle(task("ADD_SOURCE", "{\"openalexId\":\"S905\",\"tier\":\"FOLLOWED\"}"));
    long id = sources.findByOpenalexId("S905").id();
    // a fresh source ends with the disciplines derived from its raw classification
    assertThat(subfields(id)).isEqualTo("1109,1103");
    assertThat(jdbc.queryForObject("SELECT discipline_source FROM source WHERE id = ?", String.class, id))
        .isEqualTo("OPENALEX");
    assertThat(jdbc.queryForObject("SELECT count(*) FROM source_classification_raw WHERE source_id = ?", Long.class, id))
        .isEqualTo(4L);

    // upsertSeed on conflict leaves subfields alone
    jdbc.update("UPDATE source SET subfields = '{2404}' WHERE id = ?", id);
    JsonNode node = tools.jackson.databind.json.JsonMapper.builder().build().readTree(withTopics());
    sources.upsertSeed(SourceSeeder.build(node, "S905", "FOLLOWED", "MANUAL", "ADMIN", null));
    assertThat(subfields(id)).isEqualTo("2404");

    // an admin sets the disciplines: neither the re-seed nor applyOpenAlex changes them
    jdbc.update("UPDATE source SET subfields = '{1105}', primary_subfield = '1105', discipline_source = 'ADMIN', "
        + "discipline_set_by = 'ADMIN' WHERE id = ?", id);
    sources.upsertSeed(SourceSeeder.build(node, "S905", "FOLLOWED", "MANUAL", "ADMIN", null));
    disciplines.applyOpenAlex(id, node);
    add.handle(task("ADD_SOURCE", "{\"openalexId\":\"S905\",\"tier\":\"FOLLOWED\"}"));
    assertThat(subfields(id)).isEqualTo("1105");
    assertThat(jdbc.queryForObject("SELECT discipline_source FROM source WHERE id = ?", String.class, id))
        .isEqualTo("ADMIN");
  }
}

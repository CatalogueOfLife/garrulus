package org.catalogueoflife.garrulus.indexer.registry;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.sql.SQLException;
import java.time.Clock;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.catalogueoflife.garrulus.indexer.AbstractPostgresIT;
import org.catalogueoflife.garrulus.indexer.task.ServiceOutageException;
import org.catalogueoflife.garrulus.store.registry.SourceSignal;
import org.catalogueoflife.garrulus.store.registry.SourceSignalMapper;
import org.catalogueoflife.garrulus.store.route.SourceRoute;
import org.catalogueoflife.garrulus.store.route.SourceRouteMapper;
import org.catalogueoflife.garrulus.store.source.Source;
import org.catalogueoflife.garrulus.store.source.SourceAliasMapper;
import org.catalogueoflife.garrulus.store.source.SourceDistinctMapper;
import org.catalogueoflife.garrulus.store.source.SourceMapper;
import org.catalogueoflife.garrulus.store.task.Task;
import org.catalogueoflife.garrulus.store.task.TaskPriority;
import org.catalogueoflife.garrulus.store.task.TaskQueue;
import org.catalogueoflife.garrulus.store.task.TaskState;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;

class MergeSourceHandlerIT extends AbstractPostgresIT {

  @Autowired MergeSourceHandler handler;
  @Autowired SourceMapper sources;
  @Autowired SourceSignalMapper signals;
  @Autowired SourceRouteMapper routes;
  @Autowired SourceFold fold;
  @Autowired SourceAliasMapper aliases;
  @Autowired SourceDistinctMapper distinct;
  @Autowired IdentityLocks locks;
  @Autowired TaskQueue queue;
  @Autowired TransactionTemplate tx;
  @Autowired Clock clock;
  @Autowired JdbcTemplate jdbc;

  @BeforeEach
  void clean() {
    jdbc.update("DELETE FROM task");
    jdbc.update("DELETE FROM work");
    jdbc.update("DELETE FROM subscription");
    jdbc.update("DELETE FROM source_registration");
    jdbc.update("DELETE FROM app_user WHERE email LIKE '%@merge.test'");
    jdbc.update("DELETE FROM source_route");
    jdbc.update("DELETE FROM source_signal");
    jdbc.update("DELETE FROM source_classification_raw");
    jdbc.update("DELETE FROM source_sample");
    jdbc.update("DELETE FROM issn_link");
    jdbc.update("DELETE FROM source_redirect");
    jdbc.update("DELETE FROM source_openalex_alias");
    jdbc.update("DELETE FROM source_distinct");
    jdbc.update("UPDATE source SET continued_by = NULL");
    jdbc.update("DELETE FROM source");
  }

  // --- fixtures ---------------------------------------------------------------------------------------------------

  private long source(String title, String tier, String openalexId, String... issns) {
    return jdbc.queryForObject("INSERT INTO source (openalex_id, issns, title, tier, origin, active) "
        + "VALUES (?, ?::text[], ?, ?, 'SEED_TOPIC', true) RETURNING id", Long.class, openalexId,
        "{" + String.join(",", issns) + "}", title, tier);
  }

  private long work(long sourceId, String doi) {
    return jdbc.queryForObject("INSERT INTO work (doi, title, origin, source_id) VALUES (?, 'A paper', 'LIVE', ?) "
        + "RETURNING id", Long.class, doi, sourceId);
  }

  private long user(String name) {
    return jdbc.queryForObject("INSERT INTO app_user (email) VALUES (? || '@merge.test') RETURNING id", Long.class,
        name);
  }

  private void follow(long user, long source) {
    jdbc.update("INSERT INTO subscription (user_id, type, target) VALUES (?, 'SOURCE', ?)", user,
        String.valueOf(source));
  }

  private List<String> follows(long user) {
    return jdbc.queryForList("SELECT target FROM subscription WHERE user_id = ? AND type = 'SOURCE' ORDER BY target",
        String.class, user);
  }

  private static Task task(long from, long into) {
    return new Task(0, MergeSourceHandler.TYPE, "{\"from\":" + from + ",\"into\":" + into + "}",
        TaskPriority.LIVE, TaskState.RUNNING, 1, null, null, null, null, null, null);
  }

  private long tasks(String type) {
    return jdbc.queryForObject("SELECT count(*) FROM task WHERE type = ?", Long.class, type);
  }

  private long worksOf(long sourceId) {
    return jdbc.queryForObject("SELECT count(*) FROM work WHERE source_id = ?", Long.class, sourceId);
  }

  // --- the merge --------------------------------------------------------------------------------------------------

  @Test
  void mergeMovesWorksRoutesFollowsAndRedirects() {
    long from = source("Old name", "FOLLOWED", null, "1111-1119");
    long into = source("New name", "FOLLOWED", null, "2222-2227");
    work(from, "10.1/a");
    work(from, "10.1/b");
    work(into, "10.1/c");
    jdbc.update("INSERT INTO source_route (source_id, layer, config, status, origin) VALUES "
        + "(?, 'OAI', '{\"base\":\"https://x.test/oai\"}'::jsonb, 'VERIFIED', 'ADMIN')", from);
    signals.upsert(from, "DOAJ", "", "{}");
    jdbc.update("INSERT INTO source_sample (source_id, articles, with_abstract) VALUES (?, 5, 4)", from);
    long user = user("reg");
    long reg = jdbc.queryForObject("INSERT INTO source_registration (user_id, kind, input, state, source_id) VALUES "
        + "(?, 'ISSN', '1111-1119', 'IDENTIFIED', ?) RETURNING id", Long.class, user, from);
    follow(user, from);
    long third = source("Third", "FOLLOWED", null, "3333-3335");
    jdbc.update("UPDATE source SET continued_by = ? WHERE id = ?", from, third);

    handler.handle(task(from, into));

    assertThat(sources.get(from)).isNull();
    assertThat(worksOf(into)).isEqualTo(3);
    assertThat(routes.forSource(into)).extracting(SourceRoute::layer).containsExactly("OAI");
    assertThat(signals.forSource(into)).extracting(SourceSignal::origin).containsExactly("DOAJ");
    assertThat(jdbc.queryForObject("SELECT count(*) FROM source_sample WHERE source_id = ?", Long.class, into))
        .isEqualTo(1);
    assertThat(jdbc.queryForObject("SELECT source_id FROM source_registration WHERE id = ?", Long.class, reg))
        .isEqualTo(into);
    assertThat(follows(user)).containsExactly(String.valueOf(into));
    assertThat(sources.get(third).continuedBy()).isEqualTo(into);
    assertThat(sources.redirectOf(from)).isEqualTo(into);
    assertThat(sources.get(into).issns()).containsExactlyInAnyOrder("1111-1119", "2222-2227");
  }

  @Test
  void followerOfBothKeepsOneFollow() {
    long from = source("From", "FOLLOWED", null, "1111-1119");
    long into = source("Into", "FOLLOWED", null, "2222-2227");
    long both = user("both");
    long onlyFrom = user("onlyfrom");
    follow(both, from);
    follow(both, into);
    follow(onlyFrom, from);

    handler.handle(task(from, into));

    assertThat(follows(both)).containsExactly(String.valueOf(into));
    assertThat(follows(onlyFrom)).containsExactly(String.valueOf(into));
  }

  @Test
  void aGoneTargetWithARedirectIsFollowedToItsSurvivor() {
    long a = source("A", "FOLLOWED", null, "1111-1119");
    long b = source("B", "FOLLOWED", null, "2222-2227");
    long c = source("C", "FOLLOWED", null, "3333-3335");
    long w = work(a, "10.1/a");

    handler.handle(task(b, c)); // B runs first
    handler.handle(task(a, b)); // A -> B was queued before: B is gone, redirected to C

    assertThat(sources.get(a)).isNull();
    assertThat(jdbc.queryForObject("SELECT source_id FROM work WHERE id = ?", Long.class, w)).isEqualTo(c);
    assertThat(sources.redirectOf(a)).isEqualTo(c);
    assertThat(sources.get(c).issns()).containsExactlyInAnyOrder("1111-1119", "2222-2227", "3333-3335");
  }

  @Test
  void aGoneTargetsSurvivorGetsTheAliasAndStillRunsEveryRefusal() {
    long a = source("A", "FOLLOWED", "S1", "1111-1119");
    long b = source("B", "FOLLOWED", null, "2222-2227");
    long c = source("C", "FOLLOWED", "S2", "3333-3335");
    handler.handle(task(b, c));

    handler.handle(task(a, b)); // resolves to C: both have OpenAlex ids, S1 becomes an alias of C

    assertThat(sources.get(a)).isNull();
    assertThat(sources.redirectOf(a)).isEqualTo(c);
    assertThat(aliases.forSource(c)).containsExactly("S1");
    handler.handle(task(c, b)); // the resolved target is the journal itself: nothing to do
    assertThat(sources.get(c)).isNotNull();
  }

  @Test
  void followUpsAreQueuedInTheMergeTransaction() {
    long from = source("From", "FOLLOWED", null, "1111-1119");
    long into = source("Into", "FOLLOWED", null, "2222-2227");
    long w = work(from, "10.1/a");
    jdbc.update("INSERT INTO source_route (source_id, layer, config, status, origin) VALUES "
        + "(?, 'OAI', '{\"base\":\"https://x.test/oai\"}'::jsonb, 'PENDING', 'ADMIN')", from);
    TaskQueue failing = Mockito.spy(queue);
    Mockito.doThrow(new IllegalStateException("queue down")).when(failing)
        .enqueue(Mockito.eq(CandidateRegistry.IDENTIFY_TYPE), Mockito.anyString(), Mockito.any(), Mockito.anyString());
    MergeSourceHandler h = new MergeSourceHandler(sources, aliases, fold, locks, routes, failing, tx, clock);

    assertThatThrownBy(() -> h.handle(task(from, into))).isInstanceOf(IllegalStateException.class);

    assertThat(sources.get(from)).isNotNull(); // the whole merge rolled back with its follow-ups
    assertThat(sources.redirectOf(from)).isNull();
    assertThat(jdbc.queryForObject("SELECT source_id FROM work WHERE id = ?", Long.class, w)).isEqualTo(from);
    assertThat(tasks("VERIFY_ROUTE") + tasks("IDENTIFY_SOURCE") + tasks("ONBOARD_SOURCE")).isZero();
  }

  @Test
  void aPrivateFeedTokenOfTheRemovedFollowSurvivesOnTheKeptFollow() {
    long from = source("From", "FOLLOWED", null, "1111-1119");
    long into = source("Into", "FOLLOWED", null, "2222-2227");
    long both = user("both");
    long onlyFrom = user("onlyfrom");
    follow(both, from);
    follow(both, into);
    follow(onlyFrom, from);
    jdbc.update("UPDATE subscription SET feed_token = 'tok-from-both' WHERE user_id = ? AND target = ?", both,
        String.valueOf(from));
    jdbc.update("UPDATE subscription SET feed_token = 'tok-only' WHERE user_id = ?", onlyFrom);

    handler.handle(task(from, into));

    assertThat(jdbc.queryForList("SELECT feed_token FROM subscription WHERE user_id = ?", String.class, both))
        .containsExactly("tok-from-both");
    assertThat(jdbc.queryForList("SELECT target FROM subscription WHERE feed_token = 'tok-from-both'", String.class))
        .containsExactly(String.valueOf(into));
    assertThat(jdbc.queryForList("SELECT feed_token FROM subscription WHERE user_id = ?", String.class, onlyFrom))
        .containsExactly("tok-only");
  }

  @Test
  void theKeptFollowsOwnTokenWins() {
    long from = source("From", "FOLLOWED", null, "1111-1119");
    long into = source("Into", "FOLLOWED", null, "2222-2227");
    long both = user("both");
    follow(both, from);
    follow(both, into);
    jdbc.update("UPDATE subscription SET feed_token = 'tok-from' WHERE target = ?", String.valueOf(from));
    jdbc.update("UPDATE subscription SET feed_token = 'tok-into' WHERE target = ?", String.valueOf(into));

    handler.handle(task(from, into));

    assertThat(jdbc.queryForList("SELECT feed_token FROM subscription WHERE user_id = ?", String.class, both))
        .containsExactly("tok-into");
  }

  @Test
  void survivorKeepsTitleTierAndStatus() {
    long from = source("From title", "FOLLOWED", null, "1111-1119");
    long into = source("Into title", "FOLLOWED", null, "2222-2227");
    jdbc.update("UPDATE source SET publication_status = 'CEASED', ceased_reason = 'STOPPED', "
        + "discipline_set_by = 'ADMIN', tier_set_by = 'ADMIN' WHERE id = ?", into);

    handler.handle(task(from, into));

    Source s = sources.get(into);
    assertThat(s.title()).isEqualTo("Into title");
    assertThat(s.tier()).isEqualTo("FOLLOWED");
    assertThat(s.publicationStatus()).isEqualTo("CEASED");
    assertThat(s.disciplineSetBy()).isEqualTo("ADMIN");
    assertThat(s.tierSetBy()).isEqualTo("ADMIN");
  }

  @Test
  void identityFillsOnlyGaps() {
    long from = source("From title", "FOLLOWED", "S100", "1111-1119");
    jdbc.update("UPDATE source SET publisher = 'From publisher', country = 'NZ', host = 'from-host' WHERE id = ?",
        from);
    long into = source("Into title", "FOLLOWED", null, "2222-2227");
    jdbc.update("UPDATE source SET publisher = 'Into publisher' WHERE id = ?", into);

    handler.handle(task(from, into));

    Source s = sources.get(into);
    assertThat(s.title()).isEqualTo("Into title");
    assertThat(s.publisher()).isEqualTo("Into publisher"); // the survivor's own value stays
    assertThat(s.country()).isEqualTo("NZ"); // gaps are filled
    assertThat(s.host()).isEqualTo("from-host");
    assertThat(s.openalexId()).isEqualTo("S100"); // the unique id moves after the removed row is gone
  }

  @Test
  void aPlaceholderTitleOfTheSurvivorIsReplaced() {
    long from = source("A real title", "FOLLOWED", null, "1175-5326");
    long into = source("1175-5334", "FOLLOWED", null, "1175-5334");

    handler.handle(task(from, into));

    assertThat(sources.get(into).title()).isEqualTo("A real title");
  }

  @Test
  void adminRemovedIssnNotBroughtBack() {
    long from = source("From", "FOLLOWED", null, "1111-1119", "4444-4443");
    long into = source("Into", "FOLLOWED", null, "2222-2227");
    jdbc.update("UPDATE source SET issns_removed_by_admin = '{4444-4443}' WHERE id = ?", into);

    handler.handle(task(from, into));

    assertThat(sources.get(into).issns()).containsExactlyInAnyOrder("1111-1119", "2222-2227");
  }

  private void onboarded(long id) {
    jdbc.update("UPDATE source SET onboarded_at = '2026-01-01 12:00+00' WHERE id = ?", id);
  }

  private List<String> aliasPasses() {
    return jdbc.queryForList("SELECT payload::text FROM task WHERE type = 'ONBOARD_SOURCE' AND dedup_key LIKE "
        + "'onboard-alias:%' ORDER BY id", String.class);
  }

  @Test
  void mergesTwoOpenalexJournals() {
    long from = source("From", "FOLLOWED", "S1", "1111-1119");
    long into = source("Into", "FOLLOWED", "S2", "2222-2227");
    onboarded(into);
    long w = work(from, "10.1/a");

    handler.handle(task(from, into));

    assertThat(sources.get(from)).isNull();
    assertThat(sources.redirectOf(from)).isEqualTo(into);
    assertThat(jdbc.queryForObject("SELECT source_id FROM work WHERE id = ?", Long.class, w)).isEqualTo(into);
    assertThat(aliases.forSource(into)).containsExactly("S1");
    assertThat(sources.get(into).openalexId()).isEqualTo("S2");
    assertThat(sources.findByOpenalexId("S1").id()).isEqualTo(into);
    assertThat(sources.get(into).issns()).containsExactlyInAnyOrder("1111-1119", "2222-2227");
    assertThat(jdbc.queryForList("SELECT payload::text FROM task WHERE type = 'ONBOARD_SOURCE'", String.class))
        .hasSize(1).first().asString().contains("\"sourceId\": " + into).contains("\"alias\": \"S1\"");
    assertThat(jdbc.queryForMap("SELECT dedup_key, priority FROM task WHERE type = 'ONBOARD_SOURCE'"))
        .containsEntry("dedup_key", "onboard-alias:S1").containsEntry("priority", TaskPriority.BACKGROUND.code());
  }

  @Test
  void mergeCarriesTheRemovedJournalsAliases() {
    long from = source("From", "FOLLOWED", "S1", "1111-1119");
    long into = source("Into", "FOLLOWED", "S2", "2222-2227");
    onboarded(into);
    aliases.add("S9", from);

    handler.handle(task(from, into));

    assertThat(aliases.forSource(into)).containsExactly("S1", "S9");
    assertThat(aliases.all()).hasSize(2);
    assertThat(sources.findByOpenalexId("S9").id()).isEqualTo(into);
  }

  @Test
  void removedIdMovesWhenKeptHasNone() {
    long from = source("From", "FOLLOWED", "S1", "1111-1119");
    long into = source("Into", "FOLLOWED", null, "2222-2227");
    onboarded(into);

    handler.handle(task(from, into));

    assertThat(sources.get(into).openalexId()).isEqualTo("S1");
    assertThat(aliases.all()).isEmpty();
    assertThat(aliasPasses()).isEmpty();
  }

  @Test
  void noAliasPassForAnUnfollowedKeptJournal() {
    long from = source("From", "FOLLOWED", "S1", "1111-1119");
    long candidate = source("Candidate", "CANDIDATE", "S2", "2222-2227");
    onboarded(candidate);
    handler.handle(task(from, candidate));
    assertThat(aliases.forSource(candidate)).containsExactly("S1");
    assertThat(aliasPasses()).isEmpty();

    long other = source("Other", "FOLLOWED", "S3", "3333-3335");
    long ceased = source("Ceased", "FOLLOWED", "S4", "4444-4443");
    onboarded(ceased);
    jdbc.update("UPDATE source SET publication_status = 'CEASED', ceased_reason = 'STOPPED' WHERE id = ?", ceased);
    handler.handle(task(other, ceased));
    assertThat(aliases.forSource(ceased)).containsExactly("S3");

    long third = source("Third", "FOLLOWED", "S5", "5555-5556");
    long inactive = source("Inactive", "FOLLOWED", "S6", "6666-6668");
    onboarded(inactive);
    jdbc.update("UPDATE source SET active = false WHERE id = ?", inactive);
    handler.handle(task(third, inactive));
    assertThat(aliases.forSource(inactive)).containsExactly("S5");
    assertThat(aliasPasses()).isEmpty();
  }

  @Test
  void aKeptJournalNotYetOnboardedGetsItsNormalOnboardingNotAnAliasPass() {
    long from = source("From", "FOLLOWED", "S1", "1111-1119");
    long into = source("Into", "FOLLOWED", "S2", "2222-2227");

    handler.handle(task(from, into));

    assertThat(aliases.forSource(into)).containsExactly("S1");
    assertThat(aliasPasses()).isEmpty();
    assertThat(jdbc.queryForList("SELECT dedup_key FROM task WHERE type = 'ONBOARD_SOURCE'", String.class))
        .containsExactly("onboard:" + into);
  }

  @Test
  void anOnboardedRemovedJournalDoesNotOnboardAnUnonboardedKeptOne() {
    long from = source("From", "FOLLOWED", "S1", "1111-1119");
    onboarded(from);
    jdbc.update("UPDATE source SET crossref_history_at = '2026-02-01 12:00+00', last_harvested = '2026-06-01 12:00+00' "
        + "WHERE id = ?", from);
    long into = source("Into", "FOLLOWED", "S2", "2222-2227");

    handler.handle(task(from, into));

    Source s = sources.get(into);
    assertThat(s.onboardedAt()).isNull();
    assertThat(s.lastHarvested().toString()).startsWith("2026-06-01"); // the rest of the state carries as before
    assertThat(jdbc.queryForObject("SELECT crossref_history_at IS NOT NULL FROM source WHERE id = ?", Boolean.class,
        into)).isTrue();
    assertThat(aliasPasses()).isEmpty();
    assertThat(jdbc.queryForList("SELECT dedup_key FROM task WHERE type = 'ONBOARD_SOURCE'", String.class))
        .containsExactly("onboard:" + into);
  }

  @Test
  void anOnboardedRemovedJournalStillOnboardsTheKeptIdOfACandidateAtPromotion() {
    long from = source("From", "FOLLOWED", "S1", "1111-1119");
    onboarded(from);
    long candidate = source("Candidate", "CANDIDATE", "S2", "2222-2227");

    handler.handle(task(from, candidate));

    assertThat(sources.get(candidate).onboardedAt()).isNull(); // a later promotion onboards it
    assertThat(tasks("ONBOARD_SOURCE")).isZero();
  }

  @Test
  void mergeMovesDistinctMarks() {
    long from = source("From", "FOLLOWED", null, "1111-1119");
    long into = source("Into", "FOLLOWED", null, "2222-2227");
    long c = source("C", "FOLLOWED", null, "3333-3335");
    long d = source("D", "FOLLOWED", null, "4444-4443");
    distinct.mark(List.of(from, c));
    distinct.mark(List.of(from, into)); // the pair of the two merged journals disappears
    distinct.mark(List.of(into, d));

    handler.handle(task(from, into));

    assertThat(distinct.among(List.of(into, c, d))).extracting(p -> List.of(p.a(), p.b()))
        .containsExactlyInAnyOrder(List.of(Math.min(into, c), Math.max(into, c)),
            List.of(Math.min(into, d), Math.max(into, d)));
    assertThat(jdbc.queryForObject("SELECT count(*) FROM source_distinct", Long.class)).isEqualTo(2);
  }

  @Test
  void theLocksCoverBothJournalsKeysAndAliasesInBothRounds() {
    long from = source("From", "FOLLOWED", "S1", "1111-1119");
    long into = source("Into", "FOLLOWED", "S2", "2222-2227");
    aliases.add("S8", from);
    aliases.add("S9", into);
    IdentityLocks spy = Mockito.spy(locks);
    MergeSourceHandler h = new MergeSourceHandler(sources, aliases, fold, spy, routes, queue, tx, clock);

    h.handle(task(from, into));

    @SuppressWarnings("unchecked")
    org.mockito.ArgumentCaptor<List<String>> oa = org.mockito.ArgumentCaptor.forClass(List.class);
    Mockito.verify(spy, Mockito.times(2)).lock(Mockito.anyList(), oa.capture());
    for (List<String> ids : oa.getAllValues()) {
      assertThat(ids).containsExactlyInAnyOrder("S1", "S2", "S8", "S9");
    }
  }

  @Test
  void alreadyMergedIsDone() {
    long from = source("From", "FOLLOWED", null, "1111-1119");
    long into = source("Into", "FOLLOWED", null, "2222-2227");
    handler.handle(task(from, into));

    handler.handle(task(from, into)); // from is gone: DONE, nothing changes
    handler.handle(task(into, into)); // the same journal
    handler.handle(task(into, 987654321L)); // the survivor is gone

    assertThat(sources.get(into)).isNotNull();
    assertThat(sources.redirectOf(from)).isEqualTo(into);
  }

  @Test
  void chainedMergesRedirectToTheLastSurvivor() {
    long a = source("A", "FOLLOWED", null, "1111-1119");
    long b = source("B", "FOLLOWED", null, "2222-2227");
    long c = source("C", "FOLLOWED", null, "3333-3335");

    handler.handle(task(a, b));
    handler.handle(task(b, c));

    assertThat(sources.redirectOf(a)).isEqualTo(c);
    assertThat(sources.redirectOf(b)).isEqualTo(c);
  }

  @Test
  void pendingRoutesVerifiedForFollowedSurvivor() {
    long from = source("From", "FOLLOWED", null, "1111-1119");
    jdbc.update("INSERT INTO source_route (source_id, layer, config, status, origin) VALUES "
        + "(?, 'OAI', '{\"base\":\"https://x.test/oai\"}'::jsonb, 'PENDING', 'ADMIN')", from);
    long into = source("Into", "FOLLOWED", null, "2222-2227");
    long candidate = source("Candidate", "CANDIDATE", null, "3333-3335");

    handler.handle(task(from, into));
    assertThat(tasks("VERIFY_ROUTE")).isEqualTo(1);

    jdbc.update("INSERT INTO source_route (source_id, layer, config, status, origin) VALUES "
        + "(?, 'OAI', '{\"base\":\"https://y.test/oai\"}'::jsonb, 'PENDING', 'ADMIN')", into);
    jdbc.update("DELETE FROM task");
    handler.handle(task(into, candidate)); // the survivor is only a candidate: its routes wait for the promotion
    assertThat(tasks("VERIFY_ROUTE")).isZero();
  }

  @Test
  void gainedIssnQueuesIdentify() {
    long from = source("From", "FOLLOWED", null, "1111-1119");
    long into = source("Into", "FOLLOWED", null, "2222-2227");

    handler.handle(task(from, into));

    assertThat(jdbc.queryForList("SELECT dedup_key FROM task WHERE type = 'IDENTIFY_SOURCE'", String.class))
        .containsExactly("identify:s" + into);
  }

  @Test
  void noGainedIssnNoIdentify() {
    long from = source("From", "FOLLOWED", null, "1111-1119");
    long into = source("Into", "FOLLOWED", null, "1111-1119", "2222-2227");
    jdbc.update("UPDATE source SET issns = '{2222-2227}' WHERE id = ?", from); // nothing the survivor lacks

    handler.handle(task(from, into));

    assertThat(sources.get(from)).isNull();
    assertThat(tasks("IDENTIFY_SOURCE")).isZero();
  }

  @Test
  void aLostDeadlockDefersWithoutAttempt() {
    long from = source("From", "FOLLOWED", null, "1111-1119");
    long into = source("Into", "FOLLOWED", null, "2222-2227");
    IdentityLocks failing = Mockito.mock(IdentityLocks.class);
    Mockito.when(failing.lock(Mockito.anyList(), Mockito.anyList()))
        .thenThrow(new RuntimeException(new SQLException("deadlock detected", "40P01")));
    MergeSourceHandler h = new MergeSourceHandler(sources, aliases, fold, failing, routes, queue, tx, clock);

    assertThatThrownBy(() -> h.handle(task(from, into))).isInstanceOf(ServiceOutageException.class);
    assertThat(sources.get(from)).isNotNull();

    Mockito.reset(failing);
    Mockito.when(failing.lock(Mockito.anyList(), Mockito.anyList())).thenThrow(new IllegalStateException("other"));
    assertThatThrownBy(() -> h.handle(task(from, into))).isInstanceOf(IllegalStateException.class);
  }

  @Test
  void onboardedLoserMakesSurvivorOnboarded() {
    long from = source("From", "FOLLOWED", "S154771817", "1111-1119");
    jdbc.update("UPDATE source SET onboarded_at = '2026-01-01 12:00+00', crossref_history_at = '2026-02-01 12:00+00', "
        + "last_harvested = '2026-06-01 12:00+00' WHERE id = ?", from);
    long into = source("Into", "FOLLOWED", null, "2222-2227");
    jdbc.update("UPDATE source SET last_harvested = '2026-05-01 12:00+00' WHERE id = ?", into);

    handler.handle(task(from, into));

    Source s = sources.get(into);
    assertThat(s.openalexId()).isEqualTo("S154771817");
    assertThat(s.onboardedAt()).isNotNull();
    assertThat(s.onboardedAt().toString()).startsWith("2026-01-01");
    assertThat(jdbc.queryForObject("SELECT to_char(crossref_history_at AT TIME ZONE 'UTC', 'YYYY-MM-DD') FROM source WHERE id = ?",
        String.class, into)).isEqualTo("2026-02-01");
    assertThat(s.lastHarvested().toString()).startsWith("2026-06-01");
    assertThat(tasks("ONBOARD_SOURCE")).isZero(); // it is onboarded: nothing to queue
  }

  @Test
  void followedUnonboardedSurvivorGetsOnboarding() {
    long from = source("From", "FOLLOWED", null, "1111-1119");
    long into = source("Into", "FOLLOWED", null, "2222-2227");

    handler.handle(task(from, into));

    assertThat(jdbc.queryForList("SELECT dedup_key FROM task WHERE type = 'ONBOARD_SOURCE'", String.class))
        .containsExactly("onboard:" + into);
  }

  @Test
  void unfollowedOrCeasedSurvivorGetsNoOnboarding() {
    long from = source("From", "FOLLOWED", null, "1111-1119");
    long candidate = source("Candidate", "CANDIDATE", null, "2222-2227");
    handler.handle(task(from, candidate));
    assertThat(tasks("ONBOARD_SOURCE")).isZero();

    long other = source("Other", "FOLLOWED", null, "3333-3335");
    long ceased = source("Ceased", "FOLLOWED", null, "4444-4443");
    jdbc.update("UPDATE source SET publication_status = 'CEASED', ceased_reason = 'STOPPED' WHERE id = ?", ceased);
    handler.handle(task(other, ceased));
    assertThat(tasks("ONBOARD_SOURCE")).isZero();
  }

  /** A deadlock lost anywhere in the merge rolls it all back: works, rows, redirect; the task defers. */
  private void assertNothingMerged(long from, long into, long workId) {
    assertThat(sources.get(from)).isNotNull();
    assertThat(sources.get(into)).isNotNull();
    assertThat(jdbc.queryForObject("SELECT source_id FROM work WHERE id = ?", Long.class, workId)).isEqualTo(from);
    assertThat(sources.redirectOf(from)).isNull();
    assertThat(sources.get(into).issns()).containsExactly("2222-2227");
    assertThat(tasks("IDENTIFY_SOURCE") + tasks("VERIFY_ROUTE") + tasks("ONBOARD_SOURCE")).isZero();
  }

  @Test
  void aDeadlockAtTheSecondLockRoundRollsBackAndDefers() {
    long from = source("From", "FOLLOWED", null, "1111-1119");
    long into = source("Into", "FOLLOWED", null, "2222-2227");
    long w = work(from, "10.1/a");
    IdentityLocks spy = Mockito.spy(locks);
    Mockito.doCallRealMethod().doThrow(new RuntimeException(new SQLException("deadlock detected", "40P01")))
        .when(spy).lock(Mockito.anyList(), Mockito.anyList());
    MergeSourceHandler h = new MergeSourceHandler(sources, aliases, fold, spy, routes, queue, tx, clock);

    assertThatThrownBy(() -> h.handle(task(from, into))).isInstanceOf(ServiceOutageException.class);

    assertNothingMerged(from, into, w);
  }

  @Test
  void aDeadlockAfterTheWorksMovedRollsBackAndDefers() {
    long from = source("From", "FOLLOWED", null, "1111-1119");
    long into = source("Into", "FOLLOWED", null, "2222-2227");
    long w = work(from, "10.1/a");
    SourceFold spy = Mockito.spy(fold);
    Mockito.doThrow(new RuntimeException(new SQLException("deadlock detected", "40P01"))).when(spy)
        .moveAll(Mockito.any(), Mockito.any()); // after moveWorks
    MergeSourceHandler failing = new MergeSourceHandler(sources, aliases, spy, locks, routes, queue, tx, clock);

    assertThatThrownBy(() -> failing.handle(task(from, into))).isInstanceOf(ServiceOutageException.class);

    assertNothingMerged(from, into, w);
    MergeSourceHandler h = new MergeSourceHandler(sources, aliases, fold, locks, routes, queue, tx, clock);
    h.handle(task(from, into)); // the deferred task runs again and merges
    assertThat(sources.get(from)).isNull();
    assertThat(jdbc.queryForObject("SELECT source_id FROM work WHERE id = ?", Long.class, w)).isEqualTo(into);
  }

  // --- concurrency ------------------------------------------------------------------------------------------------

  private ExecutorService pool;

  @AfterEach
  void stopPool() {
    if (pool != null) pool.shutdownNow();
  }

  /**
   * The merge takes the identity locks of both journals before it touches anything, so a fold that needs one of the
   * survivor's keys waits until the merge commits, and then folds into the merged journal. The merge runs in a
   * transaction of the test that stays open (latch) after {@link MergeSourceHandler#mergeLocked}; the fold of a
   * candidate that shares the survivor's ISSN runs in another thread and is seen waiting on an advisory lock.
   */
  @Test
  void concurrentFoldWaitsForTheMerge() throws Exception {
    long from = source("From", "FOLLOWED", null, "1111-1119");
    long into = source("Into", "FOLLOWED", null, "2222-2227");
    work(from, "10.1/a");
    long candidate = source("Candidate", "CANDIDATE", null, "2222-2227"); // shares the survivor's ISSN
    pool = Executors.newFixedThreadPool(2);
    CountDownLatch merged = new CountDownLatch(1);
    CountDownLatch release = new CountDownLatch(1);

    CompletableFuture<Void> merge = CompletableFuture.runAsync(() -> tx.executeWithoutResult(st -> {
      handler.mergeLocked(from, into, TaskPriority.LIVE);
      merged.countDown();
      await(release);
    }), pool);
    assertThat(merged.await(30, TimeUnit.SECONDS)).isTrue();

    CompletableFuture<Long> folding = CompletableFuture.supplyAsync(
        () -> tx.execute(st -> fold.foldDuplicates(candidate)), pool);
    long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(30);
    while (jdbc.queryForObject("SELECT count(*) FROM pg_locks WHERE locktype = 'advisory' AND NOT granted",
        Long.class) == 0) {
      assertThat(System.nanoTime()).as("the fold waits for the merge's advisory lock").isLessThan(deadline);
      assertThat(folding.isDone()).as("the fold must not pass the merge's locks: " + (folding.isCompletedExceptionally()
          ? folding.handle((v, e) -> e).join() : "")).isFalse();
      Thread.sleep(20);
    }
    assertThat(folding.isDone()).isFalse();

    release.countDown();
    merge.get(30, TimeUnit.SECONDS);
    Long survivor = folding.get(30, TimeUnit.SECONDS);

    // the fold saw the merged journal: the candidate folded into it, nothing is half done
    assertThat(survivor).isEqualTo(into);
    assertThat(sources.get(candidate)).isNull();
    assertThat(sources.get(from)).isNull();
    assertThat(worksOf(into)).isEqualTo(1);
    assertThat(sources.redirectOf(from)).isEqualTo(into);
  }

  private static void await(CountDownLatch latch) {
    try {
      if (!latch.await(60, TimeUnit.SECONDS)) throw new IllegalStateException("latch timeout");
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new IllegalStateException(e);
    }
  }
}

package org.catalogueoflife.garrulus.store.registry;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.List;
import org.catalogueoflife.garrulus.store.AbstractPostgresIT;
import org.catalogueoflife.garrulus.store.source.Source;
import org.catalogueoflife.garrulus.store.source.SourceMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

class RegistryMappersIT extends AbstractPostgresIT {

  @Autowired SourceMapper sources;
  @Autowired SourceSignalMapper signals;
  @Autowired IssnLinkMapper issnLinks;
  @Autowired PkpBeaconMapper beacon;
  @Autowired SourceSampleMapper samples;
  @Autowired JdbcTemplate jdbc;
  @Autowired PlatformTransactionManager txManager;

  private long coreSource(String oa) {
    return sources.upsertSeed(new Source(null, oa, "1111-2222", List.of("1111-2222"), "T", "Pub", "host", true, true,
        "FOLLOWED", "SEED_TOPIC", "{}", true, List.of(), null, null, List.of(), "{}", List.of(), null, null, null, null,
        null, null, null, null, null, "SEED"));
  }

  private static SourceSample sample(long sourceId, int articles, float names, float acts, String titles) {
    return new SourceSample(0, sourceId, null, "CROSSREF", articles, articles, names, 1f, acts, "{}", null, titles);
  }

  private SampleStats tier(String tier) {
    return samples.stats(5, 0.1f).stream().filter(t -> t.tier().equals(tier)).findFirst().orElseThrow();
  }

  @Test
  void sampleKeepsItsTitles() {
    long s = coreSource("S-sample-titles");
    samples.insert(sample(s, 6, 2f, 0.5f, "[{\"title\":\"A new <i>Aus</i>\",\"names\":2,\"act\":true}]"));
    assertThat(samples.latest(s).titles()).contains("A new <i>Aus</i>").contains("\"act\": true");
    assertThat(samples.latestFor(List.of(s))).singleElement().satisfies(x -> assertThat(x.titles()).contains("Aus"));
  }

  @Test
  void followedJournalsDueForCalibrationSampling() {
    long core = coreSource("S-cal-due");
    long sampled = coreSource("S-cal-sampled");
    long queued = coreSource("S-cal-queued");
    long ceased = coreSource("S-cal-ceased");
    long cand = sources.insertCandidate(new Source(null, null, null, List.of("2222-3334"), "Cal cand", null, null,
        null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null,
        null, null, null));
    samples.insert(sample(sampled, 6, 1f, 0f, "[]"));
    jdbc.update("INSERT INTO task (type, payload, priority, state, dedup_key) VALUES ('SAMPLE_SOURCE', ?::jsonb,"
        + " 2, 'QUEUED', ?)", "{\"sourceId\":" + queued + "}", "sample-cal-test:" + queued);
    jdbc.update("UPDATE source SET publication_status = 'CEASED' WHERE id = ?", ceased);
    List<Long> due = samples.dueOfTier("FOLLOWED", Instant.now().minusSeconds(3600), 100000);
    assertThat(due).contains(core).doesNotContain(sampled, queued, ceased, cand);
    assertThat(samples.dueOfTier("FOLLOWED", Instant.now().plusSeconds(3600), 100000)).contains(sampled);
    assertThat(samples.dueOfTier("FOLLOWED", Instant.now().minusSeconds(3600), 1)).hasSize(1);
  }

  @Test
  void statsPerTierCountOnlySamplesOfEnoughArticles() {
    SampleStats before = tier("FOLLOWED");
    long a = coreSource("S-stats-a");
    long b = coreSource("S-stats-b");
    long c = coreSource("S-stats-c");
    samples.insert(sample(a, 10, 3f, 0.2f, "[]"));
    samples.insert(sample(b, 4, 9f, 0.9f, "[]")); // too few articles
    samples.insert(sample(c, 20, 9f, 0f, "[]"));
    jdbc.update("UPDATE source_sample SET sampled_at = now() - interval '1 day' WHERE source_id = ?", c);
    samples.insert(sample(c, 3, 9f, 0f, "[]")); // the newest sample counts, and it is too small
    SampleStats after = tier("FOLLOWED");
    assertThat(after.journals()).isEqualTo(before.journals() + 3);
    assertThat(after.sampled()).isEqualTo(before.sampled() + 1);
    assertThat(after.withActs()).isEqualTo(before.withActs() + 1);
    assertThat(after.p50()).isNotNull();
    assertThat(samples.stats(5, 0.1f)).extracting(SampleStats::tier).containsSubsequence("FOLLOWED", "CANDIDATE");
  }

  @Test
  void statsNeedASpeciesCountAndCountLevels() {
    SampleStats before = tier("FOLLOWED");
    long old = coreSource("S-stats-old");
    long lvl = coreSource("S-stats-lvl");
    samples.insert(new SourceSample(0, old, null, "CROSSREF", 10, 10, 3f, null, 0f, "{}", null, "[]")); // before levels
    jdbc.update("UPDATE source SET level = 'SPECIES', level_set_by = 'MEASURED' WHERE id = ?", lvl);
    SampleStats after = tier("FOLLOWED");
    assertThat(after.sampled()).isEqualTo(before.sampled());
    assertThat(after.journals()).isEqualTo(before.journals() + 2);
    assertThat(after.species()).isEqualTo(before.species() + 1);
    assertThat(after.unmeasured()).isEqualTo(before.unmeasured() + 1);
  }

  @Test
  void signalUpsertKeepsFirstSeenAndBumpsLastSeen() {
    long s = coreSource("S-sig-1");
    assertThat(signals.upsert(s, "PLAZI", "k", "{\"treatments\":1}")).isEqualTo(1);
    jdbc.update("UPDATE source_signal SET first_seen = now() - interval '2 days', last_seen = now() - interval '2 days'"
        + " WHERE source_id = ?", s);
    SourceSignal before = signals.forSource(s).get(0);
    assertThat(signals.upsert(s, "PLAZI", "k", "{\"treatments\":2}")).isEqualTo(1);
    List<SourceSignal> after = signals.forSource(s);
    assertThat(after).hasSize(1);
    assertThat(after.get(0).firstSeen()).isEqualTo(before.firstSeen());
    assertThat(after.get(0).lastSeen()).isAfter(before.lastSeen());
    assertThat(after.get(0).detail()).contains("\"treatments\"").contains("2");
    assertThat(signals.delete(s, "PLAZI", "k")).isEqualTo(1);
    assertThat(signals.forSource(s)).isEmpty();
  }

  @Test
  void signalsMoveToAnotherSource() {
    long a = coreSource("S-sig-a");
    long b = coreSource("S-sig-b");
    signals.upsert(a, "DOAJ", "", "{}");
    signals.upsert(a, "BLR", "", "{}");
    signals.upsert(b, "DOAJ", "", "{}"); // already on the target
    assertThat(signals.moveAll(a, b)).isEqualTo(1);
    assertThat(signals.forSource(b)).extracting(SourceSignal::origin).containsExactlyInAnyOrder("DOAJ", "BLR");
    assertThat(signals.forSource(a)).isEmpty(); // the duplicate is dropped, not left behind
  }

  @Test
  void beaconRowsByAnyIssn() {
    jdbc.update("DELETE FROM pkp_beacon");
    jdbc.update("INSERT INTO pkp_beacon (context_name, issns, oai_url, set_spec, records_2025, unresponsive, loaded) "
        + "VALUES ('a', '{1111-2222,3333-4445}', 'https://a.example/oai', 'a', 12, false, now()), "
        + "('b', '{5555-6666}', null, null, null, true, now())");
    assertThat(beacon.byIssns(List.of("3333-4445", "9999-9999"))).singleElement().satisfies(r -> {
      assertThat(r.contextName()).isEqualTo("a");
      assertThat(r.issns()).containsExactly("1111-2222", "3333-4445");
      assertThat(r.oaiUrl()).isEqualTo("https://a.example/oai");
      assertThat(r.setSpec()).isEqualTo("a");
      assertThat(r.records2025()).isEqualTo(12);
      assertThat(r.totalRecords()).isNull();
      assertThat(r.unresponsive()).isFalse();
    });
    assertThat(beacon.byIssns(List.of("0000-0000"))).isEmpty();
  }

  @Test
  void identityAndDoajWritesOnlyOnChange() {
    long id = sources.insertCandidate(new Source(null, null, null, List.of("2222-3334"), "Cand", null, null, null,
        null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null,
        null, null, null));
    assertThat(sources.updateIdentity(id, null, List.of("2222-3334"), "Cand", null, null, null, null)).isZero();
    assertThat(sources.setOpenAccess(id, true, null)).isEqualTo(1);
    assertThat(sources.setOpenAccess(id, true, null)).isZero();
    assertThat(sources.setDoaj(id, true, java.time.LocalDate.of(2024, 6, 30), List.of("2118-9781"))).isEqualTo(1);
    assertThat(sources.setDoaj(id, true, java.time.LocalDate.of(2024, 6, 30), List.of("2118-9781"))).isZero();
    Source s = sources.get(id);
    assertThat(s.isOa()).isTrue();
    assertThat(s.inDoaj()).isTrue();
    assertThat(s.doajDiscontinued()).isEqualTo(java.time.LocalDate.of(2024, 6, 30));
    assertThat(s.successorIssns()).containsExactly("2118-9781");
    assertThat(sources.hasWorks(id)).isFalse();
  }

  @Test
  void ceasedSourcesAreNotHarvestable() {
    long live = coreSource("S-ceased-live");
    long ceased = coreSource("S-ceased-x");
    sources.setOnboarded(live, Instant.now());
    sources.setOnboarded(ceased, Instant.now());
    long notOnboarded = coreSource("S-ceased-n");
    jdbc.update("UPDATE source SET publication_status = 'CEASED', ceased_reason = 'STOPPED' WHERE id IN (?, ?)",
        ceased, notOnboarded);
    assertThat(sources.listHarvestable()).extracting(Source::id).contains(live).doesNotContain(ceased);
    assertThat(sources.listToOnboard()).extracting(Source::id).doesNotContain(notOnboarded);
    assertThat(sources.listBackfillable()).extracting(Source::id).contains(live, ceased, notOnboarded);
    assertThat(sources.get(ceased).publicationStatus()).isEqualTo("CEASED");
    assertThat(sources.get(ceased).ceasedReason()).isEqualTo("STOPPED");
    assertThat(sources.get(live).publicationStatus()).isEqualTo("ACTIVE");
  }

  @Test
  void updateIdentityIgnoresNullIssnElements() {
    long id = sources.insertCandidate(new Source(null, null, null, List.of("2222-3334"), "Cand", null, null, null,
        null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null,
        null, null, null));
    sources.updateIdentity(id, null, java.util.Arrays.asList("3333-4445", null), null, null, null, null, null);
    assertThat(sources.get(id).issns()).containsExactly("2222-3334", "3333-4445");
  }

  @Test
  void updateIdentityUnionsIssnsAndKeepsNulls() {
    long id = sources.insertCandidate(new Source(null, null, null, List.of("2222-3334"), "Cand", null, null, null,
        null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null,
        null, null, null));
    Source c = sources.get(id);
    assertThat(c.tier()).isEqualTo("CANDIDATE");
    assertThat(c.tierSetBy()).isEqualTo("SEED");
    assertThat(sources.updateIdentity(id, "2222-3334", List.of("2222-3334", "3333-4445"), null, "Pub", null,
        "S-ident-1", null)).isEqualTo(1);
    assertThat(sources.updateIdentity(id, null, List.of("5555-6666"), "New title", null, "DE", null, "host"))
        .isEqualTo(1);
    Source u = sources.get(id);
    assertThat(u.issnL()).isEqualTo("2222-3334");
    assertThat(u.issns()).containsExactlyInAnyOrder("2222-3334", "3333-4445", "5555-6666");
    assertThat(u.title()).isEqualTo("New title");
    assertThat(u.publisher()).isEqualTo("Pub");
    assertThat(u.country()).isEqualTo("DE");
    assertThat(u.openalexId()).isEqualTo("S-ident-1");
    assertThat(u.host()).isEqualTo("host");
    assertThat(sources.findByIssnL("2222-3334")).extracting(Source::id).containsExactly(id);
    assertThat(sources.setCandidateScore(id, 0.5f)).isEqualTo(1);
    assertThat(sources.get(id).candidateScore()).isEqualTo(0.5f);
    assertThat(sources.get(id).candidateScoredAt()).isNotNull();
    // the nightly rescore writes only a changed score
    java.time.Instant modified = sources.get(id).modified();
    assertThat(sources.setCandidateScore(id, 0.5f)).isZero();
    assertThat(sources.get(id).modified()).isEqualTo(modified);
    assertThat(sources.setCandidateScore(id, 0.75f)).isEqualTo(1);
    assertThat(sources.get(id).candidateScore()).isEqualTo(0.75f);
  }

  @Test
  void insertCandidateWithoutTitleFallsBackToFirstIssn() {
    long id = sources.insertCandidate(new Source(null, null, null, List.of("7777-8888"), null, null, null, null,
        null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null,
        null, null, null));
    assertThat(sources.get(id).title()).isEqualTo("7777-8888");
  }

  @Test
  void issnLinkLookups() {
    jdbc.update("INSERT INTO issn_link (issn, issn_l) VALUES ('1000-0001', '1000-0001'), ('1000-0002', '1000-0001')");
    assertThat(issnLinks.issnL("1000-0002")).isEqualTo("1000-0001");
    assertThat(issnLinks.issnL("9999-9999")).isNull();
    assertThat(issnLinks.siblings("1000-0001")).containsExactly("1000-0001", "1000-0002");
  }

  @Test
  void lockIdentityTakesEveryOpenAlexIdAndKeepsTheOldSignature() {
    jdbc.update("INSERT INTO issn_link (issn, issn_l) VALUES ('1000-0011', '1000-0011')");
    var tx = new TransactionTemplate(txManager);
    tx.executeWithoutResult(st -> {
      long before = advisoryLocks();
      assertThat(issnLinks.lockIdentity(List.of("1000-0011"), "S-lock-1")).isEqualTo("1000-0011");
      // issn, issn-l and one OpenAlex id
      assertThat(advisoryLocks() - before).isEqualTo(3);
      assertThat(issnLinks.lockIdentity(List.of("1000-0011"), List.of("S-lock-1", "S-lock-2", "S-lock-3")))
          .isEqualTo("1000-0011");
      // the two further ids add two locks, the rest are held already
      assertThat(advisoryLocks() - before).isEqualTo(5);
      assertThat(issnLinks.lockIdentity(List.of(), (String) null)).isNull();
      assertThat(advisoryLocks() - before).isEqualTo(5);
    });
  }

  private long advisoryLocks() {
    return jdbc.queryForObject("SELECT count(*) FROM pg_locks WHERE locktype = 'advisory' AND pid = pg_backend_pid()",
        Long.class);
  }
}

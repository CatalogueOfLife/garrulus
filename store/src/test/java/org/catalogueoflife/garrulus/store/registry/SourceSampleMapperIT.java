package org.catalogueoflife.garrulus.store.registry;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.List;
import org.catalogueoflife.garrulus.store.AbstractPostgresIT;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

/** Which journals are due for sampling now that a followed journal with few works is measured by its sample. */
class SourceSampleMapperIT extends AbstractPostgresIT {

  private static final int FROM_YEAR = java.time.LocalDate.now(java.time.ZoneOffset.UTC).getYear() - 2;

  @Autowired SourceSampleMapper samples;
  @Autowired JdbcTemplate jdbc;

  private long source(String tier, String origin, Float score) {
    return jdbc.queryForObject("INSERT INTO source (title, tier, origin, candidate_score) VALUES ('Due journal', ?, ?, "
        + "?) RETURNING id", Long.class, tier, origin, score);
  }

  private void works(long source, int n, int year) {
    for (int i = 0; i < n; i++) {
      jdbc.update("INSERT INTO work (doi, title, origin, state, year, source_id) VALUES "
          + "('10.7/' || nextval('work_id_seq'), 't', 'LIVE', 'INDEXED', ?, ?)", (short) year, source);
    }
  }

  /** A sample {@code days} old; {@code species} null is one taken before levels. */
  private void sample(long source, int days, int articles, Float species) {
    jdbc.update("INSERT INTO source_sample (source_id, sampled_at, articles, with_abstract, species_per_article) "
        + "VALUES (?, now() - make_interval(days => ?), ?, ?, ?)", source, days, articles, articles, species);
  }

  private List<Long> due(long... mine) {
    List<Long> all = samples.dueForSampling(Instant.now().minusSeconds(365L * 86400), FROM_YEAR, 20, 100000);
    List<Long> out = new java.util.ArrayList<>();
    for (long m : mine) if (all.contains(m)) out.add(m);
    out.sort((a, b) -> Integer.compare(all.indexOf(a), all.indexOf(b)));
    return out;
  }

  @Test
  void dueIncludesSmallFollowedAndSamplesWithoutSpecies() {
    long neverSampled = source("CANDIDATE", "DOAJ", 0.9f);
    long registered = source("CANDIDATE", "REGISTERED", 0.1f);
    long smallFollowed = source("FOLLOWED", "SEED_TOPIC", null);
    works(smallFollowed, 3, FROM_YEAR);
    // a sample of 10 days ago is not due, unless it lacks the species count
    long sampledNew = source("CANDIDATE", "DOAJ", 0.5f);
    sample(sampledNew, 10, 10, 1.5f);
    long sampledOld = source("CANDIDATE", "DOAJ", 0.5f);
    sample(sampledOld, 10, 10, null);
    // the newest sample counts: an old one without species behind a new one with
    long resampled = source("CANDIDATE", "DOAJ", 0.5f);
    sample(resampled, 20, 10, null);
    sample(resampled, 10, 10, 0.4f);
    // an empty sample (no route yielded articles) has no species count to wait for
    long empty = source("CANDIDATE", "DOAJ", 0.5f);
    sample(empty, 10, 0, null);
    // a followed journal the index measures, one whose recent works are old, and a small one with a species sample
    long bigFollowed = source("FOLLOWED", "SEED_TOPIC", null);
    works(bigFollowed, 25, FROM_YEAR);
    long oldWorksFollowed = source("FOLLOWED", "SEED_TOPIC", null);
    works(oldWorksFollowed, 25, FROM_YEAR - 1);
    long sampledFollowed = source("FOLLOWED", "SEED_TOPIC", null);
    works(sampledFollowed, 3, FROM_YEAR);
    sample(sampledFollowed, 10, 6, 2f);
    // never due: excluded, ceased, inactive, queued
    long excluded = source("EXCLUDED", "DOAJ", 0.9f);
    long ceased = source("CANDIDATE", "DOAJ", 0.9f);
    jdbc.update("UPDATE source SET publication_status = 'CEASED' WHERE id = ?", ceased);
    long inactive = source("CANDIDATE", "DOAJ", 0.9f);
    jdbc.update("UPDATE source SET active = false WHERE id = ?", inactive);
    long queued = source("CANDIDATE", "DOAJ", 0.9f);
    jdbc.update("INSERT INTO task (type, payload, priority, state, dedup_key) VALUES ('SAMPLE_SOURCE', ?::jsonb, 2, "
        + "'QUEUED', ?)", "{\"sourceId\":" + queued + "}", "due-test:" + queued);

    List<Long> due = due(neverSampled, registered, smallFollowed, sampledNew, sampledOld, resampled, empty,
        bigFollowed, oldWorksFollowed, sampledFollowed, excluded, ceased, inactive, queued);

    // registered candidate, then the followed journals (the one with old works only counts as small too), then the
    // never sampled candidate, then the rest by score
    assertThat(due).startsWith(registered, smallFollowed, oldWorksFollowed, neverSampled);
    assertThat(due).containsExactlyInAnyOrder(registered, smallFollowed, neverSampled, sampledOld, oldWorksFollowed);
    // the candidate rows for rescoring stay candidates only
    assertThat(samples.candidateRows()).extracting(CandidateRow::id).contains(neverSampled, registered)
        .doesNotContain(smallFollowed, excluded, ceased, inactive);
  }

  @Test
  void dueOfTierUsesTheSameRuleWhateverTheNumberOfWorks() {
    long big = source("FOLLOWED", "SEED_TOPIC", null);
    works(big, 25, FROM_YEAR);
    long bigWithSpecies = source("FOLLOWED", "SEED_TOPIC", null);
    sample(bigWithSpecies, 10, 10, 1f);
    long bigWithout = source("FOLLOWED", "SEED_TOPIC", null);
    sample(bigWithout, 10, 10, null);
    long candidate = source("CANDIDATE", "DOAJ", null);
    Instant before = Instant.now().minusSeconds(365L * 86400);
    assertThat(samples.dueOfTier("FOLLOWED", before, 100000)).contains(big, bigWithout)
        .doesNotContain(bigWithSpecies, candidate);
    assertThat(samples.dueOfTier("CANDIDATE", before, 100000)).contains(candidate).doesNotContain(big, bigWithout);
  }
}

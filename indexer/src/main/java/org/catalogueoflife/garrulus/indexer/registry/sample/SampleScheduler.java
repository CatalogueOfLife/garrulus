package org.catalogueoflife.garrulus.indexer.registry.sample;

import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.catalogueoflife.garrulus.indexer.stats.LevelProperties;
import org.catalogueoflife.garrulus.store.registry.SourceSampleMapper;
import org.catalogueoflife.garrulus.store.task.TaskPriority;
import org.catalogueoflife.garrulus.store.task.TaskQueue;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.env.Environment;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Nightly ({@code garrulus.candidates.sample-cron}, default {@code 0 30 1 * * *} UTC), behind
 * {@code garrulus.harvest.enabled} and {@code garrulus.candidates.sampling.enabled} (default true): rescores
 * every candidate from its signals and latest sample, then enqueues {@code SAMPLE_SOURCE} at BACKFILL (key
 * {@code sample:<id>:<yyyy-mm-dd>}) for up to {@code garrulus.candidates.sample-per-night} (200) active, not ceased
 * candidates and followed journals with fewer than {@code garrulus.levels.min-works} recent indexed works (their level
 * comes from a sample) that have no sample or one older than 365 days, or whose newest sample lacks the species count
 * (taken before levels), and that are not marked as not measurable until a later time ({@code
 * source.sample_unmeasured_until}, 14 days after a sample that could not measure them): the registered candidates first, then the followed journals, then those never sampled, then
 * by score, highest first.
 */
@Component
public class SampleScheduler {

  static final String HARVEST = "garrulus.harvest.enabled";
  static final String SAMPLING = "garrulus.candidates.sampling.enabled";
  static final Duration RESAMPLE_AFTER = Duration.ofDays(365);
  private static final Logger LOG = LoggerFactory.getLogger(SampleScheduler.class);

  private final TaskQueue queue;
  private final SourceSampleMapper samples;
  private final CandidateScorer scorer;
  private final Clock clock;
  private final Environment env;
  private final LevelProperties levels;

  public SampleScheduler(TaskQueue queue, SourceSampleMapper samples, CandidateScorer scorer, Clock clock,
      Environment env, LevelProperties levels) {
    this.queue = queue;
    this.samples = samples;
    this.scorer = scorer;
    this.clock = clock;
    this.env = env;
    this.levels = levels;
  }

  @Scheduled(cron = "${garrulus.candidates.sample-cron:0 30 1 * * *}", zone = "UTC")
  @SchedulerLock(name = "candidate-sampling", lockAtLeastFor = "PT1M")
  public void nightly() {
    if (!env.getProperty(HARVEST, Boolean.class, false) || !env.getProperty(SAMPLING, Boolean.class, true)) return;
    scorer.rescoreAll();
    int perNight = env.getProperty("garrulus.candidates.sample-per-night", Integer.class, 200);
    LocalDate today = LocalDate.now(clock.withZone(ZoneOffset.UTC));
    int fromYear = today.getYear() - 2;
    List<Long> due = samples.dueForSampling(clock.instant().minus(RESAMPLE_AFTER), fromYear, levels.minWorks(),
        perNight);
    for (long id : due) {
      queue.enqueue(SampleSourceHandler.TYPE, "{\"sourceId\":" + id + "}", TaskPriority.BACKGROUND,
          "sample:" + id + ":" + today);
    }
    LOG.info("Journal sampling {}: {} SAMPLE_SOURCE tasks enqueued", today, due.size());
  }
}

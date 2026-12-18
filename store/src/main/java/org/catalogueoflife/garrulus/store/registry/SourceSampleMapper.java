package org.catalogueoflife.garrulus.store.registry;

import java.time.Instant;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.jspecify.annotations.Nullable;

@Mapper
public interface SourceSampleMapper {

  /** Inserts the sample (id and sampled_at of the argument are ignored) and returns the generated id. */
  long insert(@Param("o") SourceSample sample);

  /**
   * The journal could not be measured: not due for sampling before {@code until} ({@code source.sample_unmeasured_until});
   * null clears it (a sample was stored).
   */
  int setUnmeasuredUntil(@Param("sourceId") long sourceId, @Param("until") @Nullable Instant until);

  /** When the journal is due for sampling again after it could not be measured, or null. */
  @Nullable Instant unmeasuredUntil(@Param("sourceId") long sourceId);

  /** The newest sample of the source, or null. */
  @Nullable SourceSample latest(@Param("sourceId") long sourceId);

  /** The newest sample of each of these sources (one query); a source without one has no entry. */
  List<SourceSample> latestFor(@Param("ids") List<Long> ids);

  /** The newest samples of the source, newest first. */
  List<SourceSample> recent(@Param("sourceId") long sourceId, @Param("limit") int limit);

  /** True when a user registered the source (origin REGISTERED or a registration that is not withdrawn). */
  boolean registered(@Param("sourceId") long sourceId);

  /** Every active, not ceased CANDIDATE with whether a user registered it, ordered by id. */
  List<CandidateRow> candidateRows();

  /**
   * Up to {@code limit} ids of the journals to sample tonight: active, not ceased CANDIDATEs, and FOLLOWED journals with
   * fewer than {@code minWorks} indexed works (INDEXED or NOTIFIED) of {@code fromYear} or later, whose level the index
   * cannot measure. Due: no sample newer than {@code sampledBefore}, or a newest sample that read articles but has no
   * {@code species_per_article} (taken before levels). Not those with a QUEUED or RUNNING SAMPLE_SOURCE task, nor those
   * that could not be measured until their {@code sample_unmeasured_until} has passed. Order:
   * registered candidates, then followed journals, then those never sampled, then candidate score descending (unscored
   * last), then id.
   */
  List<Long> dueForSampling(@Param("sampledBefore") Instant sampledBefore, @Param("fromYear") int fromYear,
      @Param("minWorks") int minWorks, @Param("limit") int limit);

  /**
   * Up to {@code limit} ids of active, not ceased journals of this tier ({@code FOLLOWED} or {@code CANDIDATE}), in
   * random order, that are due as in {@link #dueForSampling} (whatever their number of works): the calibration sample
   * ({@code SAMPLE_FOLLOWED}).
   */
  List<Long> dueOfTier(@Param("tier") String tier, @Param("sampledBefore") Instant sampledBefore,
      @Param("limit") int limit);

  /**
   * Per tier (CANDIDATE, FOLLOWED; active, not ceased journals): the figures of the newest samples that read at least
   * {@code minArticles} articles and have a species count ({@link SampleStats}); {@code withActs} counts those with an
   * act share of at least {@code actShare}; the journals are also counted by measured level. Ordered FOLLOWED,
   * CANDIDATE.
   */
  List<SampleStats> stats(@Param("minArticles") int minArticles, @Param("actShare") float actShare);
}

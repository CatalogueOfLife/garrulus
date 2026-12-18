package org.catalogueoflife.garrulus.store.zobodat;

import java.time.Instant;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.jspecify.annotations.Nullable;

/** The series of zobodat.at and their mapping to journals ({@code zobodat_series}, V36). */
@Mapper
public interface ZobodatSeriesMapper {

  /**
   * A series of the index: inserted, or seen again ({@code last_seen} {@code at}, the title refreshed); everything read
   * from its own page is kept.
   */
  void seen(@Param("seriesId") int seriesId, @Param("title") String title, @Param("at") Instant at);

  @Nullable ZobodatSeries get(@Param("seriesId") int seriesId);

  /**
   * The next series after {@code afterId} (by series id) that the index listed at or after {@code since}: what the
   * {@code ZOBODAT_SERIES} walk reads next. Null at the end.
   */
  @Nullable ZobodatSeries next(@Param("afterId") int afterId, @Param("since") Instant since);

  /** Every series mapped to the journal, by series id. */
  List<ZobodatSeries> forSource(@Param("sourceId") long sourceId);

  /**
   * Stores what the series page said: title, ISSNs, homepage, volumes, years and the cease proposal; {@code read_at} is now, {@code last_changed} only when title, ISSNs, homepage or volumes differ from what was
   * stored.
   */
  void saveRead(@Param("s") ZobodatSeries s);

  /** Sets the journal and how it was found; a null journal detaches the series. */
  void setSource(@Param("seriesId") int seriesId, @Param("sourceId") @Nullable Long sourceId,
      @Param("outcome") String outcome);

  /** The series the index run {@code at} listed (zero: that run did not start yet). */
  int countSeenAt(@Param("at") Instant at);

  /**
   * Notes that the series page could not be read on the last attempt (the run went on): {@code error} is kept until the
   * next successful read, {@code read_at} is now so the same run does not read it again.
   */
  void setError(@Param("seriesId") int seriesId, @Param("error") String error);

  /** Sets only the outcome (a series without volumes, one the site no longer has); {@code read_at} is now. */
  void setOutcome(@Param("seriesId") int seriesId, @Param("outcome") String outcome);

  /**
   * A journal created from a series whose newest volume is before the first year: CEASED, reason UNKNOWN, last issue year
   * {@code year}, no {@code status_set_by} (the job, not an admin, decided).
   */
  void ceaseNew(@Param("sourceId") long sourceId, @Param("year") int year);

  /**
   * An admin detaches the series: no journal and no outcome any more (the series stays, with what was read). The next
   * weekly {@code ZOBODAT_SERIES} read maps it again by its rules unless an admin has dealt with the cause.
   */
  void detach(@Param("seriesId") int seriesId);
}

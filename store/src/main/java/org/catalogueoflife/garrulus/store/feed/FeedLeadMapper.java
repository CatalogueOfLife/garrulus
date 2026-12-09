package org.catalogueoflife.garrulus.store.feed;

import java.time.LocalDate;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.jspecify.annotations.Nullable;

@Mapper
public interface FeedLeadMapper {

  /**
   * Measures the lead on {@code day} (UTC) over LIVE works first seen in {@code [day-27, day+1)}: {@code f} is a work's
   * FEED sighting, {@code o} its earliest CROSSREF or OPENALEX sighting. {@code works} counts those with {@code f < o},
   * median and 90th percentile are of {@code o - f} in hours over them, {@code onlyFeed} counts works with {@code f}
   * and no {@code o} where {@code f} is before {@code day+1} minus 14 days. Always returns a row: with nothing to
   * count, works and onlyFeed are 0 and the hours null. Does not store it.
   */
  FeedLead compute(@Param("day") LocalDate day);

  /** Stores the row of the day, replacing an earlier one. Returns 1. */
  int upsert(@Param("l") FeedLead l);

  /** The row of the latest day, or null when none is stored. */
  @Nullable FeedLead newest();
}

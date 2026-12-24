package org.catalogueoflife.garrulus.indexer.hits;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import org.jspecify.annotations.Nullable;

/**
 * Whether a paper is inside a follow's alert window. Both ends are inclusive. A paper without a publication date is
 * placed by its first-seen date, but in the rolling window a known year before the year of the window start puts it
 * outside (an old paper harvested today is not news).
 */
public final class HitWindow {

  private HitWindow() {}

  public static boolean contains(@Nullable LocalDate publicationDate, @Nullable Integer year, Instant firstSeenAt,
      @Nullable Integer sinceYear, LocalDate todayUtc, HitProperties p) {
    LocalDate seen = firstSeenAt.atZone(ZoneOffset.UTC).toLocalDate();
    LocalDate date = publicationDate != null ? publicationDate : seen;
    if (date.isAfter(todayUtc.plusDays(p.futureDays()))) return false;
    if (sinceYear != null) {
      return sinceYearOf(year, firstSeenAt) >= sinceYear;
    }
    return !beforeWindow(publicationDate, year, firstSeenAt, todayUtc, p);
  }

  /** Too old for the rolling window (a follow without {@code since_year}); once true, it stays true on every later day. */
  static boolean beforeWindow(@Nullable LocalDate publicationDate, @Nullable Integer year, Instant firstSeenAt,
      LocalDate todayUtc, HitProperties p) {
    LocalDate start = todayUtc.minusDays(p.windowDays());
    if (publicationDate == null && year != null && year < start.getYear()) return true;
    LocalDate date = publicationDate != null ? publicationDate : firstSeenAt.atZone(ZoneOffset.UTC).toLocalDate();
    return date.isBefore(start);
  }

  /** The year a follow's {@code since_year} is compared with. */
  static int sinceYearOf(@Nullable Integer year, Instant firstSeenAt) {
    return year != null ? year : firstSeenAt.atZone(ZoneOffset.UTC).getYear();
  }
}

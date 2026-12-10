package org.catalogueoflife.garrulus.indexer.layer.html.kit;

import java.time.DateTimeException;
import java.time.LocalDate;
import org.jspecify.annotations.Nullable;

/** A publication date that may lack its month or day. */
public record PartialDate(int year, @Nullable Integer month, @Nullable Integer day) {

  /** The complete date, or null when the month or day is missing or the combination does not exist. */
  public @Nullable LocalDate full() {
    if (month == null || day == null) {
      return null;
    }
    try {
      return LocalDate.of(year, month, day);
    } catch (DateTimeException e) {
      return null;
    }
  }
}

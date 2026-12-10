package org.catalogueoflife.garrulus.indexer.layer.html.kit;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import org.junit.jupiter.api.Test;

class DatesTest {

  static void full(String text, int y, int m, int d) {
    var p = Dates.parse(text);
    assertThat(p).as(text).isNotNull();
    assertThat(p.full()).as(text).isEqualTo(LocalDate.of(y, m, d));
  }

  @Test
  void datesInAllForms() {
    full("2025-08-06", 2025, 8, 6);
    full("2025/07/25", 2025, 7, 25);
    full("31 December, 2025", 2025, 12, 31);
    full("Published on 31 December, 2025", 2025, 12, 31);
    full("06 August 2025", 2025, 8, 6);
    full("2025  August 06", 2025, 8, 6);
    full("2025   Aug 06", 2025, 8, 6);
    full("3 Mar 2024", 2024, 3, 3);
  }

  @Test
  void monthAndYearOnly() {
    var p = Dates.parse("December 2025");
    assertThat(p).isEqualTo(new PartialDate(2025, 12, null));
    assertThat(p.full()).isNull();
    assertThat(Dates.parse("Mai 2024")).isEqualTo(new PartialDate(2024, 5, null));
  }

  @Test
  void yearOnly() {
    assertThat(Dates.parse("2026")).isEqualTo(new PartialDate(2026, null, null));
    assertThat(Dates.parse("Vol. 12, 2026")).isEqualTo(new PartialDate(2026, null, null));
  }

  @Test
  void otherLanguages() {
    full("15 Dezember 2023", 2023, 12, 15);
    full("3 de marzo 2022", 2022, 3, 3);
    full("12 févr. 2021", 2021, 2, 12);
    full("1 mars 2020", 2020, 3, 1);
    full("4 Okt 2019", 2019, 10, 4);
    full("9 enero, 2018", 2018, 1, 9);
  }

  @Test
  void noDate() {
    assertThat(Dates.parse("no date")).isNull();
    assertThat(Dates.parse("")).isNull();
    assertThat(Dates.parse(null)).isNull();
    assertThat(Dates.parse("page 12345")).isNull();
  }

  @Test
  void impossibleDayFallsBack() {
    var p = Dates.parse("2025-02-31");
    assertThat(p == null || p.full() == null).isTrue();
  }
}

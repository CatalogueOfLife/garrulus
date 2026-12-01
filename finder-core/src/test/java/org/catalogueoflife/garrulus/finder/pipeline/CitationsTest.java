package org.catalogueoflife.garrulus.finder.pipeline;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class CitationsTest {
  private static int[] cps(String s) {
    return s.codePoints().toArray();
  }

  @Test
  void aYearOrAuthorListAfterAWordIsACitation() {
    assertThat(Citations.citationFollows(cps("Meigen, 1818 described"), 6)).isTrue();
    assertThat(Citations.citationFollows(cps("Sander 1985"), 6)).isTrue();
    assertThat(Citations.citationFollows(cps("Hyde et al. 2020"), 4)).isTrue();
    assertThat(Citations.citationFollows(cps("Bremer & Sander 2000"), 6)).isTrue();
  }

  @Test
  void aGenusWithItsAuthorshipOrAnEpithetIsNoCitation() {
    assertThat(Citations.citationFollows(cps("Pilumnus Leach, 1816"), 8)).isFalse();
    assertThat(Citations.citationFollows(cps("Carabus nigrus"), 7)).isFalse();
    assertThat(Citations.citationFollows(cps("Carabus"), 7)).isFalse();
  }
}

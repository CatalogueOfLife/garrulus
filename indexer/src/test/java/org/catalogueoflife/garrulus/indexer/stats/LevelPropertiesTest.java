package org.catalogueoflife.garrulus.indexer.stats;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class LevelPropertiesTest {

  private final LevelProperties props = LevelProperties.DEFAULTS;

  @Test
  void defaultsAreTheDocumentedThresholds() {
    assertThat(props).isEqualTo(new LevelProperties(0.05f, 1.0f, 0.1f, 20, 5));
  }

  @Test
  void actsDecideFirst() {
    assertThat(props.level(0.4, 0.4, 0.05)).isEqualTo("TAXONOMIC");
    assertThat(props.level(0.0, 0.0, 0.05)).isEqualTo("TAXONOMIC");
  }

  @Test
  void speciesNamesDecideNext() {
    assertThat(props.level(1.0, 1.0, 0.049)).isEqualTo("SPECIES");
    assertThat(props.level(1.2, 0.0, 0.0)).isEqualTo("SPECIES"); // whatever the names of any rank
  }

  @Test
  void broadCountsNamesOfAnyRank() {
    assertThat(props.level(0.04, 0.12, 0)).isEqualTo("BROAD"); // a few species, some genera
    assertThat(props.level(0.0, 0.5, 0)).isEqualTo("BROAD"); // a fossil journal naming genera
    assertThat(props.level(0.99, 0.99, 0)).isEqualTo("BROAD");
    assertThat(props.level(0.04, 0.09, 0)).isEqualTo("NONE");
    assertThat(props.level(0.5, 0.0, 0)).isEqualTo("NONE"); // only the names of any rank decide Broad
    assertThat(props.level(0, 0, 0)).isEqualTo("NONE");
  }

  @Test
  void floatFiguresAtTheThresholdCount() {
    // the figures are stored as real: 0.05f, 0.1f and 1.0f read back as doubles must still meet the thresholds
    assertThat(props.level(0.0, 0.0, (double) 0.05f)).isEqualTo("TAXONOMIC");
    assertThat(props.level(0.0, (double) 0.1f, 0.0)).isEqualTo("BROAD");
    assertThat(props.level((double) 1.0f, 0.0, 0.0)).isEqualTo("SPECIES");
  }
}

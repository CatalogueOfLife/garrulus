package org.catalogueoflife.garrulus.finder.pipeline;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class LatinShapeTest {
  @Test
  void latinEpithetEndings() {
    assertThat(LatinShape.epithetLike("yuelingensis")).isTrue();
    assertThat(LatinShape.epithetLike("carpatica")).isTrue();
    assertThat(LatinShape.epithetLike("stejnegeri")).isTrue();
    assertThat(LatinShape.epithetLike("novae-zelandiae")).isTrue();
    assertThat(LatinShape.epithetLike("hongheensis")).isTrue();
  }

  @Test
  void scienceWordsShortWordsAndOtherShapesAreNot() {
    assertThat(LatinShape.epithetLike("taxa")).isFalse();
    assertThat(LatinShape.epithetLike("fungi")).isFalse();
    assertThat(LatinShape.epithetLike("was")).isFalse();
    assertThat(LatinShape.epithetLike("Carabus")).isFalse();
    assertThat(LatinShape.epithetLike("found")).isFalse();
    assertThat(LatinShape.epithetLike("co2")).isFalse();
    assertThat(LatinShape.epithetLike("-ensis")).isFalse();
  }
}

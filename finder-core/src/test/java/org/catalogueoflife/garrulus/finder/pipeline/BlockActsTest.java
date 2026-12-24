package org.catalogueoflife.garrulus.finder.pipeline;

import org.catalogueoflife.garrulus.finder.api.ActPatterns;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class BlockActsTest {
  @Test void everyTextIsReadOnce() {
    BlockActs acts = new BlockActs();
    String text = "Xus alba Smith, sp. nov. and Yus minor comb. nov.";
    assertThat(acts.of(text)).isEqualTo(ActPatterns.find(text)).hasSize(2);
    assertThat(acts.of(new String(text.toCharArray()))).isSameAs(acts.of(text));
    assertThat(acts.markers(text)).isSameAs(acts.markers(text));
    assertThat(acts.markers(text).at(acts.of(text).get(0).start())).isTrue();
    assertThat(acts.of("Yus minor")).isEmpty();
  }
}

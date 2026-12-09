package org.catalogueoflife.garrulus.store.work;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class LayerTest {

  @Test
  void crossrefOwnsBibliographicFieldsOverOpenalex() {
    assertThat(Layer.CROSSREF.biblioRank()).isLessThan(Layer.OPENALEX.biblioRank());
  }

  @Test
  void openalexOwnsAccessFields() {
    assertThat(Layer.OPENALEX.accessRank()).isLessThan(Layer.CROSSREF.accessRank());
  }

  @Test
  void feedLayerRanksLastAndHasItsOwnSwitch() {
    for (Layer l : Layer.values()) {
      if (l == Layer.FEED) continue;
      assertThat(Layer.FEED.biblioRank()).isGreaterThan(l.biblioRank());
      assertThat(Layer.FEED.accessRank()).isGreaterThan(l.accessRank());
    }
    assertThat(Layer.FEED.enabledProperty()).isEqualTo("garrulus.layers.feed.enabled");
    assertThat(Layer.FEED.adapter()).isEqualTo("FEED");
  }

  @Test
  void adapterNames() {
    assertThat(Layer.OPENALEX.adapter()).isEqualTo("OPENALEX_LIVE");
    assertThat(Layer.CROSSREF.adapter()).isEqualTo("CROSSREF");
    assertThat(Layer.MAGTECH.enabledProperty()).isEqualTo("garrulus.layers.magtech.enabled");
  }
}

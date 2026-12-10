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
      if (l == Layer.FEED || l == Layer.HTML) continue;
      assertThat(Layer.FEED.biblioRank()).isGreaterThan(l.biblioRank());
      assertThat(Layer.FEED.accessRank()).isGreaterThan(l.accessRank());
    }
    assertThat(Layer.FEED.enabledProperty()).isEqualTo("garrulus.layers.feed.enabled");
    assertThat(Layer.FEED.adapter()).isEqualTo("FEED");
  }

  @Test
  void htmlLayerRanksWithFeedAndHasItsOwnSwitch() {
    assertThat(Layer.HTML.biblioRank()).isEqualTo(Layer.FEED.biblioRank());
    assertThat(Layer.HTML.accessRank()).isEqualTo(Layer.FEED.accessRank());
    assertThat(Layer.HTML.enabledProperty()).isEqualTo("garrulus.layers.html.enabled");
    assertThat(Layer.HTML.adapter()).isEqualTo("HTML");
  }

  @Test
  void adapterNames() {
    assertThat(Layer.OPENALEX.adapter()).isEqualTo("OPENALEX_LIVE");
    assertThat(Layer.CROSSREF.adapter()).isEqualTo("CROSSREF");
    assertThat(Layer.MAGTECH.enabledProperty()).isEqualTo("garrulus.layers.magtech.enabled");
  }

  @Test
  void newLayersRankBetweenTheOthers() {
    assertThat(Layer.DATACITE.biblioRank()).isLessThan(Layer.OAI.biblioRank());
    assertThat(Layer.JSTAGE.accessRank()).isEqualTo(Layer.OAI.accessRank());
    assertThat(Layer.ZENODO.biblioRank()).isLessThan(Layer.FEED.biblioRank());
    assertThat(Layer.ZENODO.biblioRank()).isEqualTo(Layer.BLR.biblioRank());
    assertThat(Layer.ZENODO.enabledProperty()).isEqualTo("garrulus.layers.zenodo.enabled");
  }
}

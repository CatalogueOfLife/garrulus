package org.catalogueoflife.garrulus.indexer.index;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class MentionEvidenceTest {

  @Test
  void readsGeneratorsAndRankWord() {
    assertThat(MentionEvidence.marked("{\"generators\":[\"GNFINDER\",\"ITALIC\"]}")).isTrue();
    assertThat(MentionEvidence.marked("{\"generators\":[\"TAXON_MARKUP\"]}")).isTrue();
    assertThat(MentionEvidence.marked("{\"generators\":[\"GNFINDER\",\"DICTIONARY\"]}")).isFalse();
    assertThat(MentionEvidence.rankWord("{\"generators\":[],\"rankWord\":true}")).isTrue();
    assertThat(MentionEvidence.rankWord("{\"generators\":[\"ITALIC\"]}")).isFalse();
    assertThat(MentionEvidence.rankWord("{}")).isFalse();
    assertThat(MentionEvidence.marked("{}")).isFalse();
    assertThat(MentionEvidence.marked("not json")).isFalse();
    assertThat(MentionEvidence.rankWord("not json")).isFalse();
    assertThat(MentionEvidence.marked(null)).isFalse();
  }
}

package org.catalogueoflife.garrulus.eval.corpus;

import org.catalogueoflife.garrulus.finder.api.Block;
import org.catalogueoflife.garrulus.finder.api.BlockType;
import org.catalogueoflife.garrulus.finder.api.Document;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

class AbstractOnlyTest {
  @Test
  void keepsTitleAndAbstractWithTheirGold() {
    Document d = new Document("d", "en", List.of(
        new Block("t", BlockType.TITLE, 0, "Carabus nigrus sp. nov.", List.of(), List.of()),
        new Block("a", BlockType.ABSTRACT, 0, "We describe Carabus nigrus.", List.of(), List.of()),
        new Block("p", BlockType.PARAGRAPH, 0, "Rosa canina grows.", List.of(), List.of()),
        new Block("r", BlockType.REFERENCE, 0, "Smith (1900) Rosa.", List.of(), List.of())), Map.of());
    List<GoldName> names = List.of(new GoldName("t", 0, 14, "Carabus nigrus", null, null),
        new GoldName("a", 12, 26, "Carabus nigrus", null, null), new GoldName("p", 0, 11, "Rosa canina", null, null),
        new GoldName("r", 13, 17, "Rosa", null, null));
    GoldDocument g = new GoldDocument("pensoft:x", "pensoft", "train", "CC-BY", true, "h", d, names, List.of(), List.of(),
        Set.of("Carabus nigrus"));
    GoldDocument abs = AbstractOnly.of(g);
    assertThat(abs.docId()).isEqualTo("pensoft:x#abs");
    assertThat(abs.split()).isEqualTo("train");
    assertThat(abs.corpus()).isEqualTo("pensoft");
    assertThat(abs.document().blocks()).extracting(Block::id).containsExactly("t", "a");
    assertThat(abs.names()).extracting(GoldName::blockId).containsExactly("t", "a");
    assertThat(abs.names().get(1).start()).isEqualTo(12);
  }
}

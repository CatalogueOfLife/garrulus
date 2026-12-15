package org.catalogueoflife.garrulus.eval.corpus;

import static org.assertj.core.api.Assertions.assertThat;

import org.catalogueoflife.garrulus.finder.api.Block;
import org.catalogueoflife.garrulus.finder.api.BlockType;
import org.catalogueoflife.garrulus.finder.api.Document;
import org.catalogueoflife.garrulus.finder.api.FinderJson;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

class LiveDocumentsTest {
  private static JsonNode json(String s) {
    return FinderJson.mapper().readTree(s);
  }

  @Test
  void fullTextBlocksWhenTheApiReturnsThem() {
    JsonNode w = json("{\"id\":7,\"language\":\"en\",\"title\":\"T\",\"abstract\":\"A long abstract.\",\"text\":["
        + "{\"id\":\"b1\",\"type\":\"TITLE\",\"level\":0,\"text\":\"T\"},{\"id\":\"b9\",\"type\":\"REFERENCE\",\"level\":0,\"text\":\"Sousa A. 2001.\"}]}");
    Document d = LiveDocuments.fullOrAbstract(w, null);
    assertThat(d.id()).isEqualTo("garrulus:7");
    assertThat(d.language()).isEqualTo("en");
    assertThat(d.blocks()).extracting(Block::id).containsExactly("b1", "b9");
    assertThat(d.blocks().get(1).type()).isEqualTo(BlockType.REFERENCE);
    assertThat(d.blocks().get(1).text()).isEqualTo("Sousa A. 2001.");
  }

  @Test
  void titleAndAbstractWithoutText() {
    JsonNode w = json("{\"id\":7,\"language\":\"en\",\"title\":\"T\",\"abstract\":\"A long abstract.\",\"text\":null}");
    assertThat(LiveDocuments.fullOrAbstract(w, null).blocks()).extracting(Block::type)
        .containsExactly(BlockType.TITLE, BlockType.ABSTRACT);
  }

  @Test
  void anEmptyTextArrayFallsBackToTheAbstract() {
    JsonNode w = json("{\"id\":7,\"title\":\"T\",\"abstract\":\"A long abstract.\",\"text\":[]}");
    assertThat(LiveDocuments.fullOrAbstract(w, null).blocks()).extracting(Block::type)
        .containsExactly(BlockType.TITLE, BlockType.ABSTRACT);
  }
}

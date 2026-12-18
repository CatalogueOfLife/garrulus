package org.catalogueoflife.garrulus.store.docs;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import org.catalogueoflife.garrulus.store.work.Layer;
import org.junit.jupiter.api.Test;

/**
 * Every harvest {@link Layer} is described in the README's "Protocols" section (its code in backticks) and on the web's
 * protocols page (an entry {@code layer: 'CODE'} in {@code ProtocolsPage.tsx}).
 */
class ProtocolsDocTest {

  private static String readmeSection() throws IOException {
    StringBuilder sb = new StringBuilder();
    boolean in = false;
    for (String line : Files.readAllLines(Path.of("..", "README.md"))) {
      if (line.startsWith("## ")) in = line.equals("## Protocols");
      if (in) sb.append(line).append('\n');
    }
    return sb.toString();
  }

  @Test
  void theReadmeDescribesEveryLayer() throws IOException {
    String section = readmeSection();
    assertThat(section).as("README.md has a \"## Protocols\" section").isNotEmpty();
    List<String> missing = Arrays.stream(Layer.values()).map(Layer::name)
        .filter(l -> !section.contains("`" + l + "`")).toList();
    assertThat(missing).as("layers missing from README.md \"Protocols\"").isEmpty();
  }

  @Test
  void theProtocolsPageDescribesEveryLayer() throws IOException {
    String page = Files.readString(Path.of("..", "frontend", "src", "pages", "ProtocolsPage.tsx"));
    List<String> missing = Arrays.stream(Layer.values()).map(Layer::name)
        .filter(l -> !page.contains("layer: '" + l + "'")).toList();
    assertThat(missing).as("layers missing from frontend/src/pages/ProtocolsPage.tsx").isEmpty();
  }

  /** What Garrulus reads from ZOBODAT, at what pace and the challenge exception are said in both places. */
  @Test
  void zobodatIsDescribedWithItsPaceAndTheChallengeException() throws IOException {
    String page = Files.readString(Path.of("..", "frontend", "src", "pages", "ProtocolsPage.tsx"));
    for (String text : List.of(readmeSection(), page)) {
      assertThat(text).contains("ZOBODAT");
      assertThat(text).contains("zobodat.at");
      assertThat(text).containsIgnoringCase("one request per second");
      assertThat(text).containsIgnoringCase("one at a time");
      assertThat(text).containsIgnoringCase("challenge");
    }
  }
}

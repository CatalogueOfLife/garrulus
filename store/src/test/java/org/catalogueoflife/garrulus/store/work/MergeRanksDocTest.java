package org.catalogueoflife.garrulus.store.work;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

/** {@code docs/merge-ranks.md} lists every layer with its ranks as {@link Layer} has them. */
class MergeRanksDocTest {

  private static final Pattern ROW = Pattern.compile("^\\| ([A-Z_]+) \\| (\\d+) \\| (\\d+) \\|");

  @Test
  void docTableMatchesLayerRanks() throws IOException {
    Path doc = Path.of("..", "docs", "merge-ranks.md");
    Map<String, String> documented = new LinkedHashMap<>();
    for (String line : Files.readAllLines(doc)) {
      Matcher m = ROW.matcher(line);
      if (m.find()) documented.put(m.group(1), m.group(2) + "/" + m.group(3));
    }
    Map<String, String> actual = new LinkedHashMap<>();
    for (Layer l : Layer.values()) actual.put(l.name(), l.biblioRank() + "/" + l.accessRank());
    assertThat(documented)
        .as("docs/merge-ranks.md: the layer table must list every Layer with its biblio and access rank")
        .isEqualTo(actual);
  }
}

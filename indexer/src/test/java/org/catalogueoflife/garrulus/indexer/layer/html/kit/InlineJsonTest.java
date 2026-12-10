package org.catalogueoflife.garrulus.indexer.layer.html.kit;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

class InlineJsonTest {

  static final Pattern ISSUES = Pattern.compile("issues=(\\{.*?\\});", Pattern.DOTALL);

  @Test
  void inlineJsonFound() {
    var n = InlineJson.find("<script>var x=1; issues={\"2026\":[{\"vol\":71,\"issue\":\"1\"}]}; foo();</script>", ISSUES);
    assertThat(n).isNotNull();
    assertThat(n.path("2026").get(0).path("vol").asInt()).isEqualTo(71);
    assertThat(n.path("2026").get(0).path("issue").asText()).isEqualTo("1");
  }

  @Test
  void brokenOrAbsentJsonIsNull() {
    assertThat(InlineJson.find("issues={\"2026\":[{\"vol\":}; x", ISSUES)).isNull();
    assertThat(InlineJson.find("nothing here", ISSUES)).isNull();
    assertThat(InlineJson.find(null, ISSUES)).isNull();
  }
}

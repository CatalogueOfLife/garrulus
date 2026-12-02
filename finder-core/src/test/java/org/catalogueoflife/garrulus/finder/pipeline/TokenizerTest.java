package org.catalogueoflife.garrulus.finder.pipeline;

import org.catalogueoflife.garrulus.finder.pipeline.Tokenizer.Token;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;
import java.util.function.Predicate;

import static org.assertj.core.api.Assertions.assertThat;

class TokenizerTest {
  private static final Predicate<String> COL =
      Set.of("glyptostroboxylon", "tenerum", "sequoia", "scutula", "bursa-pastoris", "bursapastoris", "tali", "bana")::contains;

  private static List<String> texts(String text) {
    return Tokenizer.tokens(text.codePoints().toArray(), COL).stream().map(Token::text).toList();
  }

  @Test
  void aWordBrokenByAHyphenIsOneTokenWithTheJoinedTextWhenOnlyTheJoinedWordIsKnown() {
    String text = "Holzarten: Glyptostroboxy‐lon tenerum";
    List<Token> toks = Tokenizer.tokens(text.codePoints().toArray(), COL);
    assertThat(toks).extracting(Token::text).containsExactly("Holzarten", "Glyptostroboxylon", "tenerum");
    assertThat(toks.get(1).start()).isEqualTo(text.indexOf("Glypto"));
    assertThat(toks.get(1).end()).isEqualTo(text.indexOf(" tenerum"));
    assertThat(texts("Glyptostroboxy-lon tenerum")).containsExactly("Glyptostroboxylon", "tenerum");
  }

  @Test
  void aWordKnownWithItsHyphenIsOneTokenWithAPlainHyphen() {
    assertThat(texts("Capsella bursa‐pastoris")).containsExactly("Capsella", "bursa-pastoris");
    assertThat(texts("Capsella bursa-pastoris")).containsExactly("Capsella", "bursa-pastoris");
  }

  @Test
  void otherHyphenatedWordsAreTokenisedAsWithoutTheDictionary() {
    for (String text : List.of("Glyptostrobus/Sequoia‐Typus", "eine Scutula-Art", "species‐level data", "north-east",
        "Dali Fu («Ta-li», Ta-li-fou)", "«Ba‐na», alt. 1400 m", "Glypto‐strobo‑xylon")) {
      assertThat(texts(text)).as(text).isEqualTo(Tokenizer.tokens(text).stream().map(Token::text).toList());
    }
  }
}

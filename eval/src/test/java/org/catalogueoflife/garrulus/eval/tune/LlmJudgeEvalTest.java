package org.catalogueoflife.garrulus.eval.tune;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class LlmJudgeEvalTest {

  @Test
  void promptMarksTheSpanInItsContext() {
    String text = "In the Pushta settlement we found Caucasotachea vindobonensis on walls.";
    int start = text.indexOf("Pushta");
    String p = LlmJudgeEval.prompt(text, start, start + "Pushta".length());
    assertThat(p).startsWith("Text: In the [[Pushta]] settlement we found")
        .endsWith("Is [[Pushta]] a scientific name of an organism or taxon here?");
  }

  @Test
  void contextIsCutToWords() {
    assertThat(LlmJudgeEval.lastWords("a b c d e ", 2)).isEqualTo("d e ");
    assertThat(LlmJudgeEval.firstWords(" a b c d", 2)).isEqualTo(" a ");
  }

  @Test
  void unreadableAnswersNeverAccept() {
    assertThat(LlmJudgeEval.verdict("{\"name\": true}")).isTrue();
    assertThat(LlmJudgeEval.verdict("{\"name\": false}")).isFalse();
    assertThat(LlmJudgeEval.verdict("sure, it is a name")).isFalse();
    assertThat(LlmJudgeEval.verdict(null)).isFalse();
  }
}

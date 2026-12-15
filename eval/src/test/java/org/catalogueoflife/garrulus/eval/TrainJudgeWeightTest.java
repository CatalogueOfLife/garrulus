package org.catalogueoflife.garrulus.eval;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import picocli.CommandLine;

class TrainJudgeWeightTest {

  private static final List<Path> CORPORA = List.of(Path.of("eval/corpus/curated"), Path.of("/x/falsehits/"));
  private static final CommandLine CMD = EvalCli.commandLine();

  private static Map<String, Double> parse(String... w) {
    return EvalCli.TrainJudge.parseWeights(CMD, List.of(w), CORPORA);
  }

  @Test
  void theKeyIsTheDirectoryNameOfACorpus() {
    assertThat(parse("falsehits=20", "curated=1.5")).containsOnly(Map.entry("falsehits", 20.0), Map.entry("curated", 1.5));
    assertThat(EvalCli.TrainJudge.parseWeights(CMD, null, CORPORA)).isEmpty();
  }

  @Test
  void aBadWeightIsAUsageErrorNamingTheValue() {
    assertThatThrownBy(() -> parse("pensoft=5")).isInstanceOf(CommandLine.ParameterException.class)
        .hasMessageContaining("pensoft=5").hasMessageContaining("--corpus");
    assertThatThrownBy(() -> parse("falsehits")).isInstanceOf(CommandLine.ParameterException.class).hasMessageContaining("falsehits");
    assertThatThrownBy(() -> parse("falsehits=")).isInstanceOf(CommandLine.ParameterException.class).hasMessageContaining("falsehits=");
    assertThatThrownBy(() -> parse("=3")).isInstanceOf(CommandLine.ParameterException.class).hasMessageContaining("=3");
    for (String bad : List.of("0", "-2", "abc", "NaN", "Infinity")) {
      assertThatThrownBy(() -> parse("falsehits=" + bad)).as(bad).isInstanceOf(CommandLine.ParameterException.class)
          .hasMessageContaining("falsehits=" + bad);
    }
    assertThatThrownBy(() -> parse("falsehits=2", "falsehits=3")).isInstanceOf(CommandLine.ParameterException.class)
        .hasMessageContaining("falsehits=3");
  }

  @Test
  void theCommandReportsAWeightErrorBeforeLoadingAnything() {
    java.io.ByteArrayOutputStream err = new java.io.ByteArrayOutputStream();
    java.io.PrintStream old = System.err;
    System.setErr(new java.io.PrintStream(err));
    try {
      assertThat(EvalCli.commandLine().execute("train-judge", "--corpus", "eval/corpus/curated", "--weight", "nope=3")).isNotZero();
    } finally {
      System.setErr(old);
    }
    assertThat(err.toString()).contains("nope=3");
  }
}

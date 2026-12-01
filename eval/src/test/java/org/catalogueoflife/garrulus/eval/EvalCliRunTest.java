package org.catalogueoflife.garrulus.eval;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class EvalCliRunTest {
  @Test
  void reportNameAddsTheLabel() {
    assertThat(EvalCli.Run.reportName("pipeline", "nognf")).isEqualTo("pipeline-nognf");
    assertThat(EvalCli.Run.reportName("pipeline", null)).isEqualTo("pipeline");
    assertThat(EvalCli.Run.reportName("pipeline", " ")).isEqualTo("pipeline");
  }
}

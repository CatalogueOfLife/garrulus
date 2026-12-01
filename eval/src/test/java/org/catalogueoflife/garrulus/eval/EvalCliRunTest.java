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

  @Test
  void compareReadsAReportJsonBack(@org.junit.jupiter.api.io.TempDir java.nio.file.Path dir) throws Exception {
    var info = new org.catalogueoflife.garrulus.finder.api.FinderInfo("pipeline", "1", "h", "316691");
    var m = new org.catalogueoflife.garrulus.eval.score.Metrics(3, 1, 2);
    var r = new org.catalogueoflife.garrulus.eval.score.EvalReport("pipeline-x", info, "pensoft", "dev", "A", 1, m,
        java.util.Map.of("kind:BINOMIAL", m), null, java.util.Map.of(), m, m, m, java.util.List.of(), java.util.List.of(),
        org.catalogueoflife.garrulus.eval.score.MatchMode.STRICT, false, java.util.List.of(), 0, java.util.Map.of(), null,
        java.util.Map.of("d1", m), 4);
    var md = org.catalogueoflife.garrulus.eval.score.ReportWriter.write(r, dir);
    var json = dir.resolve(md.getFileName().toString().replace(".md", ".json"));
    var back = EvalCli.Compare.read(json);
    assertThat(back.namesByDocument()).containsExactly(java.util.Map.entry("d1", m));
    assertThat(back.absorbed()).isEqualTo(4);
  }
}

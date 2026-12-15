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
  void splitsAreACommaSeparatedListWithoutTestForTraining() {
    assertThat(EvalCli.splits("dev,train")).containsExactly("dev", "train");
    assertThat(EvalCli.splits("dev")).containsExactly("dev");
    org.assertj.core.api.Assertions.assertThatThrownBy(() -> EvalCli.trainingSplits("dev,test"))
        .isInstanceOf(IllegalArgumentException.class);
    assertThat(EvalCli.trainingSplits("dev,train")).containsExactly("dev", "train");
  }

  @Test
  void thePensoftRulesFollowTheDocumentsCorpus() {
    var d = new org.catalogueoflife.garrulus.finder.api.Document("d", "en", java.util.List.of(), java.util.Map.of());
    var g = new org.catalogueoflife.garrulus.eval.corpus.GoldDocument("pensoft:x", "pensoft", "train", "CC-BY", true, "h", d,
        java.util.List.of(), java.util.List.of(), java.util.List.of(), java.util.Set.of());
    assertThat(EvalCli.isPensoft(java.util.List.of(g))).isTrue();
    var c = new org.catalogueoflife.garrulus.eval.corpus.GoldDocument("openalex:W1", "curated", "dev", "CC-BY", true, "h", d,
        java.util.List.of(), java.util.List.of(), java.util.List.of(), java.util.Set.of());
    assertThat(EvalCli.isPensoft(java.util.List.of(c))).isFalse();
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

  @Test
  void compareRefusesAReportFromBeforePerDocumentCounts(@org.junit.jupiter.api.io.TempDir java.nio.file.Path dir) throws Exception {
    // the shape of a 2026-11-29 report: no namesByDocument, no absorbed
    String old = "{\"finder\":\"pipeline\",\"corpus\":\"pensoft\",\"split\":\"test\",\"mode\":\"A\",\"documents\":1,"
        + "\"names\":{\"tp\":1,\"fp\":0,\"fn\":0},\"acts\":{\"tp\":0,\"fp\":0,\"fn\":0},\"contexts\":{\"tp\":0,\"fp\":0,\"fn\":0},"
        + "\"mainSubject\":{\"tp\":0,\"fp\":0,\"fn\":0},\"matchMode\":\"STRICT\",\"documentLevel\":false,\"otuMentions\":0}";
    var file = dir.resolve("old.json");
    java.nio.file.Files.writeString(file, old);
    org.assertj.core.api.Assertions.assertThatThrownBy(() -> EvalCli.Compare.read(file))
        .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("predates per-document counts");
  }

  @Test
  void explainShowsDevAndTrainDocumentsButRefusesTest(@org.junit.jupiter.api.io.TempDir java.nio.file.Path dir) {
    var block = new org.catalogueoflife.garrulus.finder.api.Block("b1", org.catalogueoflife.garrulus.finder.api.BlockType.ABSTRACT, 0,
        "We searched Scopus.", java.util.List.of(), java.util.List.of());
    java.util.function.BiFunction<String, String, org.catalogueoflife.garrulus.eval.corpus.GoldDocument> doc = (id, split) -> {
      var d = new org.catalogueoflife.garrulus.finder.api.Document(id, "en", java.util.List.of(block), java.util.Map.of());
      return new org.catalogueoflife.garrulus.eval.corpus.GoldDocument(id, "curated", split, "CC-BY", true,
          org.catalogueoflife.garrulus.eval.corpus.GoldDocument.textHash(d), d, java.util.List.of(), java.util.List.of(),
          java.util.List.of(), java.util.Set.of());
    };
    org.catalogueoflife.garrulus.eval.corpus.CorpusStore.write(dir.resolve("gold.jsonl.gz"),
        java.util.List.of(doc.apply("d-dev", "dev"), doc.apply("d-train", "train"), doc.apply("d-test", "test")));
    assertThat(EvalCli.storedDocument(dir, "d-dev").docId()).isEqualTo("d-dev");
    assertThat(EvalCli.storedDocument(dir, "d-train").docId()).isEqualTo("d-train");
    org.assertj.core.api.Assertions.assertThatThrownBy(() -> EvalCli.storedDocument(dir, "d-test"))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessage("d-test is in the test split; explain shows dev and train documents only");
    org.assertj.core.api.Assertions.assertThatThrownBy(() -> EvalCli.storedDocument(dir, "nope"))
        .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("No document nope");
  }
}

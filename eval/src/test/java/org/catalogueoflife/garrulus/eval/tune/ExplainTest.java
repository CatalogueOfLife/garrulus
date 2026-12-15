package org.catalogueoflife.garrulus.eval.tune;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.StringReader;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import org.catalogueoflife.garrulus.finder.api.Block;
import org.catalogueoflife.garrulus.finder.api.BlockType;
import org.catalogueoflife.garrulus.finder.api.Document;
import org.catalogueoflife.garrulus.finder.api.NameKind;
import org.catalogueoflife.garrulus.finder.dict.ColDictionaryBuilder;
import org.catalogueoflife.garrulus.finder.dict.CommonWords;
import org.catalogueoflife.garrulus.finder.pipeline.PipelineConfig;
import org.catalogueoflife.garrulus.finder.pipeline.PipelineNameFinder;
import org.gbif.nameparser.rust.NameParserRust;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

class ExplainTest {
  private static final String TSV = "col:ID\tcol:rank\tcol:uninomial\tcol:genericName\tcol:specificEpithet\tcol:infraspecificEpithet\n"
      + "1\tgenus\tScopus\t\t\t\n2\tspecies\t\tScopus\tumbretta\t\n";
  private static PipelineNameFinder finder;

  @BeforeAll
  static void build() throws Exception {
    var dict = ColDictionaryBuilder.fromNameUsageTsv(new StringReader(TSV), "t1", CommonWords.load(CommonWords.DEFAULT_LANGS));
    finder = new PipelineNameFinder(PipelineConfig.load("{\"enabledGenerators\": [\"DICTIONARY\", \"ITALIC\"]}"), null, dict,
        new NameParserRust());
  }

  private static Document doc(String text) {
    return new Document("d1", "en", List.of(new Block("b1", BlockType.ABSTRACT, 0, text, List.of(), List.of())), Map.of());
  }

  @Test
  void judgedUninomialWithItsContributions() {
    Document d = doc("We searched Scopus for records.");
    List<Explain.Line> lines = Explain.lines(finder, d, Pattern.compile("Scopus"));
    assertThat(lines).hasSize(1);
    Explain.Line l = lines.get(0);
    assertThat(l.verbatim()).isEqualTo("Scopus");
    assertThat(l.kind()).isEqualTo(NameKind.UNINOMIAL);
    assertThat(l.certain()).isFalse();
    double w = finder.config().judgeWeights().get("dictHit.GENUS");
    assertThat(l.contributions()).containsEntry("dictHit.GENUS", w);
    assertThat(l.contributions()).doesNotContainKey("italic");
    assertThat(l.accepted()).isEqualTo(l.score() >= finder.config().judgeThreshold());
  }

  @Test
  void matchFiltersCandidates() {
    assertThat(Explain.lines(finder, doc("Scopus umbretta nests."), Pattern.compile("Carabus"))).isEmpty();
  }

  @Test
  void aLineIsFormattedWithItsContext() {
    String text = "We searched Scopus for records.";
    Explain.Line l = Explain.lines(finder, doc(text), Pattern.compile("Scopus")).get(0);
    String s = Explain.format(l, "We searched [Scopus] for records.");
    assertThat(s).contains("ABSTRACT", "Scopus", "UNINOMIAL", "We searched [Scopus] for records.", "dictHit.GENUS");
    assertThat(s).containsPattern("judged:(ACCEPT|reject)");
  }

  @Test
  void theReportCarriesTheContextWindow() {
    List<String> report = Explain.report(finder, doc("We searched Scopus for records."), Pattern.compile("Scopus"));
    assertThat(report).hasSize(1);
    assertThat(report.get(0)).contains("We searched [Scopus] for records.");
  }
}

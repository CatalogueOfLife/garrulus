package org.catalogueoflife.garrulus.eval.tune;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.StringReader;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.catalogueoflife.garrulus.eval.corpus.GoldDocument;
import org.catalogueoflife.garrulus.eval.corpus.GoldName;
import org.catalogueoflife.garrulus.finder.api.Block;
import org.catalogueoflife.garrulus.finder.api.BlockType;
import org.catalogueoflife.garrulus.finder.api.Document;
import org.catalogueoflife.garrulus.finder.api.FinderOptions;
import org.catalogueoflife.garrulus.finder.api.Style;
import org.catalogueoflife.garrulus.finder.api.StyleSpan;
import org.catalogueoflife.garrulus.finder.dict.ColDictionaryBuilder;
import org.catalogueoflife.garrulus.finder.dict.CommonWords;
import org.catalogueoflife.garrulus.finder.pipeline.PipelineConfig;
import org.catalogueoflife.garrulus.finder.pipeline.PipelineNameFinder;
import org.catalogueoflife.garrulus.finder.pipeline.ThresholdJudge;
import org.gbif.nameparser.rust.NameParserRust;
import org.junit.jupiter.api.Test;

class GoldSuspectsTest {
  private static final String TSV = "col:ID\tcol:rank\tcol:uninomial\tcol:genericName\tcol:specificEpithet\tcol:infraspecificEpithet\n"
      + "1\tgenus\tCarabus\t\t\t\n2\tspecies\t\tCarabus\tnigrus\t\n3\tgenus\tAbax\t\t\t\n4\tspecies\t\tAbax\tater\t\n"
      + "5\tgenus\tYunnan\t\t\t\n";
  private static final String TEXT = "We collected Carabus nigrus and Abax ater in Yunnan.";

  private static int at(String s) {
    return TEXT.indexOf(s);
  }

  private static GoldName gold(String s, int len) {
    return new GoldName("b1", at(s), at(s) + len, s.substring(0, len), null, null);
  }

  @Test
  void theJudgeFindsUntaggedNamesDoubtfulGoldAndBoundaries() throws Exception {
    var dict = ColDictionaryBuilder.fromNameUsageTsv(new StringReader(TSV), "t1", CommonWords.load(CommonWords.DEFAULT_LANGS));
    var finder = new PipelineNameFinder(PipelineConfig.load("{\"enabledGenerators\": [\"DICTIONARY\", \"ITALIC\"]}"), null, dict,
        new NameParserRust());
    Document d = new Document("d1", "en", List.of(new Block("b1", BlockType.ABSTRACT, 0, TEXT,
        List.of(new StyleSpan(at("Abax ater"), at("Abax ater") + 9, Style.ITALIC)), List.of())), Map.of());
    // gold: "Carabus" where the text says "Carabus nigrus", "Yunnan" tagged, "Abax ater" forgotten
    GoldDocument g = new GoldDocument("d1", "curated", "dev", "CC-BY", true, GoldDocument.textHash(d), d,
        List.of(gold("Carabus nigrus", 7), gold("Yunnan", 6)), List.of(), List.of(), Set.of());
    PipelineNameFinder.Prepared p = finder.prepare(d, FinderOptions.defaults());
    ThresholdJudge judge = new ThresholdJudge(Map.of("dictHit.BINOMIAL", 12.0), -6, 0.5);

    List<GoldSuspects.Suspect> s = GoldSuspects.find(g, p, judge, Set.of(), 0.8, 0.2);

    assertThat(s).extracting(x -> x.kind() + " " + x.text() + " / " + x.gold()).containsExactly(
        "UNTAGGED Abax ater / ",
        "BOUNDARY Carabus nigrus / Carabus",
        "DOUBTFUL Yunnan / Yunnan");
    assertThat(s.get(0).context()).isEqualTo("We collected Carabus nigrus and [Abax ater] in Yunnan.");
    assertThat(s.get(2).score()).isLessThan(0.2);
  }
}

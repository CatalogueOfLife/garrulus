package org.catalogueoflife.garrulus.eval.score;

import org.catalogueoflife.garrulus.eval.corpus.GoldDocument;
import org.catalogueoflife.garrulus.eval.corpus.GoldName;
import org.catalogueoflife.garrulus.finder.api.Block;
import org.catalogueoflife.garrulus.finder.api.BlockType;
import org.catalogueoflife.garrulus.finder.api.Document;
import org.catalogueoflife.garrulus.finder.api.Evidence;
import org.catalogueoflife.garrulus.finder.api.FinderInfo;
import org.catalogueoflife.garrulus.finder.api.FinderResult;
import org.catalogueoflife.garrulus.finder.api.Generator;
import org.catalogueoflife.garrulus.finder.api.Mention;
import org.catalogueoflife.garrulus.finder.api.NameKind;
import org.catalogueoflife.garrulus.finder.dict.ColDictionary;
import org.catalogueoflife.garrulus.finder.dict.ColDictionaryBuilder;
import org.catalogueoflife.garrulus.finder.dict.CommonWords;
import org.junit.jupiter.api.Test;

import java.io.StringReader;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

class DictionaryGapTest {
  private static final String TSV = "col:ID\tcol:rank\tcol:uninomial\tcol:genericName\tcol:specificEpithet\tcol:infraspecificEpithet\n"
      + "1\tgenus\tCarabus\t\t\t\n2\tspecies\t\tCarabus\tnigrus\t\n3\tfamily\tCarabidae\t\t\t\n";
  //                                  0         1         2         3         4         5         6         7
  //                                  0123456789012345678901234567890123456789012345678901234567890123456789012345
  private static final String TEXT = "Carabus nigrus and Durabilispora carpatica in CARABIDAE, as C. nigrus is.";

  @Test
  void countsGoldNamesWhoseGenusTheDictionaryLacks() throws Exception {
    ColDictionary dict = ColDictionaryBuilder.fromNameUsageTsv(new StringReader(TSV), "1", CommonWords.of(Set.of()));
    Block b1 = new Block("b1", BlockType.PARAGRAPH, 0, TEXT, List.of(), List.of());
    Block ref = new Block("r1", BlockType.REFERENCE, 1, "Mystax ignotus Smith", List.of(), List.of());
    Document d = new Document("d1", "en", List.of(b1, ref), Map.of());
    List<GoldName> names = List.of(
        new GoldName("b1", 0, 14, "Carabus nigrus", null, null),
        new GoldName("b1", 19, 42, "Durabilispora carpatica", null, null),
        new GoldName("b1", 46, 55, "CARABIDAE", null, null),
        new GoldName("b1", 60, 69, "C. nigrus", "Carabus nigrus", null),
        new GoldName("r1", 0, 14, "Mystax ignotus", null, null));
    GoldDocument g = new GoldDocument("d1", "pensoft", "dev", "CC-BY", true, GoldDocument.textHash(d), d, names, List.of(),
        List.of(), Set.of());
    Mention found = new Mention("m1", "b1", 19, 42, "Durabilispora carpatica", "Durabilispora carpatica", NameKind.BINOMIAL,
        null, null, null, 1, new Evidence(Set.of(Generator.GNFINDER), null, null), null, null, Map.of());
    FinderResult r = new FinderResult(new FinderInfo("gnfinder", "1", "h", null), List.of(found), List.of(), List.of(),
        List.of(), Map.of());
    ScoreOptions opts = new ScoreOptions(MatchMode.STRICT, Set.of(BlockType.REFERENCE), false);

    var res = DictionaryGap.measure(List.of(g), dict, Map.of("d1", r), opts);
    assertThat(res.names()).isEqualTo(4);
    assertThat(res.abbreviated()).isEqualTo(1);
    assertThat(res.known()).isEqualTo(2);          // Carabus nigrus; CARABIDAE read as Carabidae
    assertThat(res.unknown()).isEqualTo(1);
    assertThat(res.unknownFound()).isEqualTo(1);
    assertThat(res.unknownExamples()).containsExactly("Durabilispora");

    var none = DictionaryGap.measure(List.of(g), dict, null, opts);
    assertThat(none.unknownFound()).isZero();
  }
}

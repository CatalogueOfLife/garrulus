package org.catalogueoflife.garrulus.finder.pipeline;

import org.catalogueoflife.garrulus.finder.api.Block;
import org.catalogueoflife.garrulus.finder.api.BlockType;
import org.catalogueoflife.garrulus.finder.api.CodePoints;
import org.catalogueoflife.garrulus.finder.api.Document;
import org.catalogueoflife.garrulus.finder.api.Generator;
import org.catalogueoflife.garrulus.finder.dict.ColDictionary;
import org.catalogueoflife.garrulus.finder.dict.ColDictionaryBuilder;
import org.catalogueoflife.garrulus.finder.dict.CommonWords;
import org.catalogueoflife.garrulus.finder.doc.FlatText;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

class ShapeGeneratorTest {
  static ColDictionary dict;
  static final CommonWords COMMON = CommonWords.load(CommonWords.DEFAULT_LANGS);

  @BeforeAll
  static void load() throws Exception {
    try (Reader r = new InputStreamReader(ShapeGeneratorTest.class.getResourceAsStream("/dict/NameUsage-sample.tsv"), StandardCharsets.UTF_8)) {
      dict = ColDictionaryBuilder.fromNameUsageTsv(r, "9999", COMMON);
    }
  }

  private static List<Candidate> candidates(BlockType type, String text) {
    return candidates(type, text, "en");
  }

  private static List<String> runIn(String language, String text) {
    return candidates(BlockType.PARAGRAPH, text, language).stream().map(Candidate::verbatim).toList();
  }

  private static List<Candidate> candidates(BlockType type, String text, String language) {
    Document d = new Document("d", language, List.of(new Block("b1", type, 0, text, List.of(), List.of())), null);
    List<Candidate> cs = new ShapeGenerator(dict, COMMON).generate(d, FlatText.of(d), new GenerationContext(null));
    for (Candidate c : cs) {
      assertThat(CodePoints.slice(text, c.start(), c.end())).isEqualTo(c.verbatim());
      assertThat(c.generator()).isEqualTo(Generator.SHAPE);
    }
    return cs;
  }

  private static List<String> run(String text) {
    return candidates(BlockType.PARAGRAPH, text).stream().map(Candidate::verbatim).toList();
  }

  private static Map<String, Object> features(String text) {
    return candidates(BlockType.PARAGRAPH, text).get(0).features();
  }

  @Test
  void aNewSpeciesOfAKnownGenus() {
    assertThat(run("Carabus yuelingensis sp. nov. is described")).containsExactly("Carabus yuelingensis");
    // an unknown epithet never vouches: a new species becomes certain through its act marker instead
    assertThat(features("Carabus yuelingensis sp. nov.")).containsEntry("shapeStrong", false)
        .containsEntry("shapeLatinEpithet", true).containsEntry("shapeKnownGenus", true);
  }

  @Test
  void aSpanNeverRunsOverAnOrdinaryOrScienceWord() {
    assertThat(run("Carabus taxa are diverse")).containsExactly("Carabus");
    assertThat(run("Carabus was found")).containsExactly("Carabus");
    assertThat(run("Pestalotiopsis fungi are widespread")).containsExactly("Pestalotiopsis");
  }

  @Test
  void anUnknownGenusAndEpithet() {
    assertThat(run("The beetle Durabilispora carpatica was found")).containsExactly("Durabilispora carpatica");
    assertThat(features("Durabilispora carpatica")).containsEntry("shapeStrong", false)
        .containsEntry("shapeKnownGenus", false).containsEntry("shapeLatinEpithet", true);
  }

  @Test
  void ordinaryWordsAcronymsAndCamelCaseStartNothing() {
    assertThat(run("However, DNA and PCR of CARABIDAE")).containsExactly("CARABIDAE");
    assertThat(candidates(BlockType.PARAGRAPH, "However, DNA and PCR of CARABIDAE").get(0).name()).isEqualTo("Carabidae");
    assertThat(run("GenBank and McDonald")).isEmpty();
  }

  @Test
  void aColGenusThatIsAlsoAWord() {
    assertThat(run("Major minor and Major")).containsExactly("Major minor", "Major");
  }

  @Test
  void anAbbreviationWithAnEpithet() {
    assertThat(run("V. yuelingensis differs")).containsExactly("V. yuelingensis");
    assertThat(features("V. yuelingensis differs")).containsEntry("shapeStrong", false);
    assertThat(features("C. nigrus differs")).containsEntry("shapeStrong", true);
    assertThat(run("In V. the")).isEmpty();
  }

  @Test
  void aVerbAfterTheGenusInOtherLanguages() {
    assertThat(run("Aniba es un género de árboles")).containsExactly("Aniba");
  }

  @Test
  void namedHybridAndHybridFormula() {
    assertThat(run("Salix × fragilis and Mentha aquatica × M. spicata"))
        .containsExactly("Salix × fragilis", "Mentha aquatica", "M. spicata");
  }

  @Test
  void aNameAboveGenusTakesNoEpithet() {
    assertThat(run("Coleoptera larva buried in soil")).containsExactly("Coleoptera");
    assertThat(run("a small Carabidae genome")).containsExactly("Carabidae");
    assertThat(run("The Broscini genus Broscosoma")).containsExactly("Broscini", "Broscosoma");
  }

  @Test
  void scienceWordsAreNoEpithetEvenWhenColListsThem() {
    assertThat(run("the Carabus genus and the Carabus clade")).containsExactly("Carabus", "Carabus");
  }

  @Test
  void anAmbiguousGenusIsNoStrongEvidence() {
    assertThat(features("Major minor")).containsEntry("shapeStrong", false).containsEntry("shapeKnownGenus", true);
  }

  @Test
  void aColBinomialVouches() {
    assertThat(features("Carabus nigrus here")).containsEntry("shapeStrong", true).containsEntry("shapeLatinEpithet", false);
  }

  @Test
  void aCommonWordEpithetNeverVouches() throws Exception {
    String tsv = "col:ID\tcol:rank\tcol:uninomial\tcol:genericName\tcol:specificEpithet\tcol:infraspecificEpithet\n"
        + "1\tgenus\tLinum\t\t\t\n2\tspecies\t\tLinum\tes\t\n";
    ColDictionary withEs = ColDictionaryBuilder.fromNameUsageTsv(new java.io.StringReader(tsv), "1", COMMON);
    Document d = new Document("d", "es", List.of(new Block("b1", BlockType.PARAGRAPH, 0, "L. es un género", List.of(), List.of())), null);
    List<Candidate> cs = new ShapeGenerator(withEs, COMMON).generate(d, FlatText.of(d), new GenerationContext(null));
    assertThat(cs).extracting(Candidate::verbatim).containsExactly("L. es");
    assertThat(cs.get(0).features()).containsEntry("shapeStrong", false);
  }

  @Test
  void unknownEpithetsOnlyInLanguagesWithAWordList() {
    assertThat(runIn("id", "Rafflesia adalah genus tumbuhan")).containsExactly("Rafflesia");
    assertThat(runIn("it", "Drosophila nella foresta")).containsExactly("Drosophila");
    assertThat(runIn("id", "Carabus nigrus di hutan")).containsExactly("Carabus nigrus");
    assertThat(runIn("es", "Elaeis oleifera presenta variabilidad")).containsExactly("Elaeis oleifera");
  }

  @Test
  void moreScienceWordsAreNoEpithet() {
    assertThat(run("Drosophila pupae and Fusarium conidia, Fusarium mycelia, Carabus fauna"))
        .containsExactly("Drosophila", "Fusarium", "Fusarium", "Carabus");
  }

  @Test
  void shortAllCapsWordsAndWordsBesideDigitsAreAcronyms() {
    assertThat(run("ROSA and CARABIDAE but CARABIDAE1 and 2CARABIDAE")).containsExactly("CARABIDAE");
  }

  @Test
  void anAllCapsOrdinaryWordIsNoName() {
    assertThat(run("MAJOR CHANGES IN CARABIDAE")).containsExactly("CARABIDAE");
  }

  @Test
  void referencesAreSkipped() {
    assertThat(candidates(BlockType.REFERENCE, "Carabus nigrus Smith")).isEmpty();
  }
}

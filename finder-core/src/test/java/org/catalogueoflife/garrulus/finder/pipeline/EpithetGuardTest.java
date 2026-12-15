package org.catalogueoflife.garrulus.finder.pipeline;

import org.catalogueoflife.garrulus.finder.api.Block;
import org.catalogueoflife.garrulus.finder.api.BlockType;
import org.catalogueoflife.garrulus.finder.api.CodePoints;
import org.catalogueoflife.garrulus.finder.api.Document;
import org.catalogueoflife.garrulus.finder.api.Generator;
import org.catalogueoflife.garrulus.finder.api.Style;
import org.catalogueoflife.garrulus.finder.api.StyleSpan;
import org.catalogueoflife.garrulus.finder.dict.ColDictionary;
import org.catalogueoflife.garrulus.finder.dict.ColDictionaryBuilder;
import org.catalogueoflife.garrulus.finder.dict.CommonWords;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.StringReader;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class EpithetGuardTest {
  private static final String TSV = "col:ID\tcol:rank\tcol:uninomial\tcol:genericName\tcol:specificEpithet\tcol:infraspecificEpithet\n"
      + "1\tspecies\t\tAphrodes\tbicincta\t\n2\tsubspecies\t\tCarabus\tnigrus\tmontanus\n3\tvariety\t\tRosa\tcanina\tglandulosa\n"
      + "4\tspecies\t\tAus\ts\t\n5\tspecies\t\tAus\tn\t\n6\tspecies\t\tAus\tlarvae\t\n7\tspecies\t\tLupinus\tgrandiflorus\tconfertiflora\n";
  private static final ColDictionary DICT;
  private static final EpithetGuard GUARD;

  static {
    try {
      DICT = ColDictionaryBuilder.fromNameUsageTsv(new StringReader(TSV), "1", CommonWords.of(List.of()));
      GUARD = new EpithetGuard(DICT);
    } catch (IOException e) {
      throw new ExceptionInInitializerError(e);
    }
  }

  /** A gnfinder candidate for the first occurrence of span in text, as gnfinder names it. */
  private static Candidate gn(String text, String span, int cardinality) {
    int s = CodePoints.toCodePoint(text, text.indexOf(span));
    return new Candidate("b1", s, s + CodePoints.length(span), span, span, Generator.GNFINDER,
        Map.of("oddsLog10", 9.5, "cardinality", cardinality));
  }

  private static List<Candidate> guard(String text, Candidate... cs) {
    Document d = new Document("d", "en", List.of(new Block("b1", BlockType.PARAGRAPH, 0, text, List.of(), List.of())), Map.of());
    List<Candidate> out = GUARD.apply(List.of(cs), d).candidates();
    for (Candidate c : out) assertThat(CodePoints.slice(text, c.start(), c.end())).isEqualTo(c.verbatim());
    return out;
  }

  @Test
  void bareThirdWordThatIsNoEpithetIsCut() {
    // dev: gnfinder gave "Aphrodes bicincta nymph" with odds 9.5
    String t = "The Aphrodes bicincta nymph was found.";
    List<Candidate> out = guard(t, gn(t, "Aphrodes bicincta nymph", 3));
    assertThat(out).extracting(Candidate::verbatim).containsExactly("Aphrodes bicincta");
    assertThat(out.get(0).name()).isEqualTo("Aphrodes bicincta");
    assertThat(out.get(0).features()).containsEntry("cardinality", 2).containsEntry("oddsLog10", 9.5);
  }

  @Test
  void stopWordsAndActMarkersAreCutAtAnyPosition() {
    // dev: "Lathraea clandestina has", "Arecophila has", "H. rosae has"; a gnfinder "gen" before "nov."
    String t = "Lathraea clandestina has a host. Arecophila has two. H. rosae has one. Gemenesis gen. nov. too.";
    List<Candidate> out = guard(t, gn(t, "Lathraea clandestina has", 3), gn(t, "Arecophila has", 2), gn(t, "H. rosae has", 3),
        gn(t, "Gemenesis gen", 2));
    assertThat(out).extracting(Candidate::verbatim).containsExactly("Lathraea clandestina", "Arecophila", "H. rosae", "Gemenesis");
    assertThat(out).extracting(Candidate::name).containsExactly("Lathraea clandestina", "Arecophila", "H. rosae", "Gemenesis");
  }

  @Test
  void shortEnglishAndUnknownThirdWordsAreCut() {
    // dev: "N. asper s", "Heteromysoides spongicola n", "Curculio s", "... larvae"; L. g. confertiflora is a valid abbreviation
    String t = "N. asper s.l., Heteromysoides spongicola n.g., Curculio s.l., Aphrodes bicincta larvae, L. g. confertiflora.";
    List<Candidate> out = guard(t, gn(t, "N. asper s", 3), gn(t, "Heteromysoides spongicola n", 3), gn(t, "Curculio s", 2),
        gn(t, "Aphrodes bicincta larvae", 3), gn(t, "L. g. confertiflora", 3));
    assertThat(out).extracting(Candidate::verbatim)
        .containsExactly("N. asper", "Heteromysoides spongicola", "Curculio", "Aphrodes bicincta", "L. g. confertiflora");
  }

  @Test
  void italicEnglishThirdWordIsKept() {
    String t = "Aphrodes bicincta larvae";
    Document d = new Document("d", "en", List.of(new Block("b1", BlockType.PARAGRAPH, 0, t,
        List.of(new StyleSpan(0, 24, Style.ITALIC)), List.of())), Map.of());
    Candidate c = gn(t, t, 3);
    assertThat(GUARD.apply(List.of(c), d).candidates()).containsExactly(c);
  }

  @Test
  void newSubspeciesBeforeItsMarkerIsKept() {
    String t = "Carabus nigrus novella ssp. nov. and Rosa canina rubella var. nov. differ.";
    Candidate[] cs = {gn(t, "Carabus nigrus novella", 3), gn(t, "Rosa canina rubella", 3)};
    assertThat(guard(t, cs)).containsExactly(cs);
  }

  @Test
  void nameRebuiltFromVerbatimWhenGnfinderNamesItDifferently() {
    // gnfinder leaves the subgenus out of its name
    String t = "Carabus (Megodontus) nigrus has wings.";
    int s = 0;
    Candidate c = new Candidate("b1", s, 31, "Carabus (Megodontus) nigrus has", "Carabus nigrus has", Generator.GNFINDER,
        Map.of("cardinality", 3));
    List<Candidate> out = guard(t, c);
    assertThat(out).extracting(Candidate::verbatim).containsExactly("Carabus (Megodontus) nigrus");
    assertThat(out.get(0).name()).isEqualTo("Carabus (Megodontus) nigrus");
  }

  @Test
  void validNamesAreKept() {
    String t = "Carabus nigrus montanus, Rosa canina var. glandulosa, Ophelia yangi and Carabus (Megodontus) nigrus.";
    Candidate[] cs = {gn(t, "Carabus nigrus montanus", 3), gn(t, "Rosa canina var. glandulosa", 3), gn(t, "Ophelia yangi", 2),
        gn(t, "Carabus (Megodontus) nigrus", 2)};
    assertThat(guard(t, cs)).containsExactly(cs);
  }

  @Test
  void gnfinderPairCutToItsGenusLosesTheOdds() {
    String t = "A bibliometric analysis of Scopus data for 2010.";
    Candidate c = guard(t, gn(t, "Scopus data", 2)).get(0);
    assertThat(c.verbatim()).isEqualTo("Scopus");
    assertThat(c.name()).isEqualTo("Scopus");
    assertThat(c.generator()).isEqualTo(Generator.GNFINDER);
    assertThat(c.features()).doesNotContainKey("oddsLog10").containsEntry("cardinality", 1);
  }

  @Test
  void methodWordAfterAnAbbreviationDropsTheCandidate() {
    String t = "Advances in Nutrition. 2015;6:293S–301 S. doi: 10.3945.";
    assertThat(guard(t, gn(t, "S. doi", 2))).isEmpty();
  }

  @Test
  void ruleOffKeepsTheCommonWordPair() {
    String t = "A bibliometric analysis of Scopus data for 2010.";
    Candidate c = gn(t, "Scopus data", 2);
    Document d = new Document("d", "en", List.of(new Block("b1", BlockType.PARAGRAPH, 0, t, List.of(), List.of())), Map.of());
    assertThat(new EpithetGuard(DICT, false).apply(List.of(c), d).candidates()).containsExactly(c);
  }

  @Test
  void loneAbbreviationIsDroppedAndOtherGeneratorsUntouched() {
    String t = "H. has gone, Aus bus nymph stays.";
    Candidate dictionary = new Candidate("b1", 13, 26, "Aus bus nymph", "Aus bus nymph", Generator.DICTIONARY, Map.of());
    EpithetGuard.Result r = GUARD.apply(List.of(gn(t, "H. has", 2), dictionary),
        new Document("d", "en", List.of(new Block("b1", BlockType.PARAGRAPH, 0, t, List.of(), List.of())), Map.of()));
    assertThat(r.candidates()).containsExactly(dictionary);
    assertThat(r.trimmed()).isEqualTo(1);
  }

  @Test
  void anAuthorParticleIsCutToTheGenusEvenWithTheRuleOff() {
    // production: gnfinder read the author "Sousa da Silva, A. W." as the binomial "Sousa da"
    String t = "Sousa da Silva, A. W. wrote it.";
    for (EpithetGuard guard : List.of(GUARD, new EpithetGuard(DICT, false))) {
      Document d = new Document("d", "en", List.of(new Block("b1", BlockType.PARAGRAPH, 0, t, List.of(), List.of())), Map.of());
      List<Candidate> out = guard.apply(List.of(gn(t, "Sousa da", 2)), d).candidates();
      assertThat(out).extracting(Candidate::verbatim).containsExactly("Sousa");
      assertThat(out.get(0).name()).isEqualTo("Sousa");
      assertThat(out.get(0).generator()).isEqualTo(Generator.GNFINDER);
      assertThat(out.get(0).features()).containsEntry("cardinality", 1).doesNotContainKey("oddsLog10");
    }
  }

  @Test
  void anAbbreviatedGenusInsideANumberIsDropped() {
    String t = "Advances in Nutrition. 2015;6:293S\u2013301S. aureus 10.3945. Then S. aureus grew.";
    Candidate page = gn(t, "S. aureus", 2);
    assertThat(guard(t, page)).isEmpty();
    int s = CodePoints.toCodePoint(t, t.indexOf("S. aureus grew"));
    Candidate prose = new Candidate("b1", s, s + 9, "S. aureus", "S. aureus", Generator.GNFINDER, Map.of("cardinality", 2));
    assertThat(guard(t, prose)).containsExactly(prose);
  }
}

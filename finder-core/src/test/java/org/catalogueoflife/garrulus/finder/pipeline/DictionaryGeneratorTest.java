package org.catalogueoflife.garrulus.finder.pipeline;

import org.catalogueoflife.garrulus.finder.api.Block;
import org.catalogueoflife.garrulus.finder.api.BlockType;
import org.catalogueoflife.garrulus.finder.api.CodePoints;
import org.catalogueoflife.garrulus.finder.api.Document;
import org.catalogueoflife.garrulus.finder.api.Generator;
import org.catalogueoflife.garrulus.finder.dict.ColDictionary;
import org.catalogueoflife.garrulus.finder.dict.ColDictionaryBuilder;
import org.catalogueoflife.garrulus.finder.dict.CommonWords;
import org.catalogueoflife.garrulus.finder.dict.DictHit;
import org.catalogueoflife.garrulus.finder.doc.FlatText;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

class DictionaryGeneratorTest {
  static ColDictionary dict;

  @BeforeAll
  static void load() throws Exception {
    try (Reader r = new InputStreamReader(DictionaryGeneratorTest.class.getResourceAsStream("/dict/NameUsage-sample.tsv"), StandardCharsets.UTF_8)) {
      dict = ColDictionaryBuilder.fromNameUsageTsv(r, "9999", CommonWords.load(Set.of("en")));
    }
  }

  static List<Candidate> run(String text) {
    Document d = new Document("d", null, List.of(new Block("b1", BlockType.PARAGRAPH, 0, text, List.of(), List.of())), null);
    return new DictionaryGenerator(dict).generate(d, FlatText.of(d), new GenerationContext(null));
  }

  static void assertSpans(String text, List<Candidate> cs) {
    for (Candidate c : cs) assertThat(CodePoints.slice(text, c.start(), c.end())).isEqualTo(c.verbatim());
  }

  @Test
  void binomialAndAbbreviation() {
    String t = "Carabus nigrus is large; later C. nigrus appears.";
    List<Candidate> cs = run(t);
    assertSpans(t, cs);
    assertThat(cs).extracting(Candidate::verbatim).containsExactly("Carabus nigrus", "C. nigrus");
    assertThat(cs.get(0).features().get("dictHit")).isEqualTo(DictHit.BINOMIAL);
    assertThat(cs.get(1).features().get("dictHit")).isEqualTo(DictHit.EPITHET);
    assertThat(cs.get(0).generator()).isEqualTo(Generator.DICTIONARY);
  }

  @Test
  void binomialHitOnlyForAKnownPair() {
    // nigrus and ater are both COL epithets, but only Carabus nigrus is a COL name
    String t = "Carabus nigrus and Carabus ater differ; Procarabus ater too, as does Carabus nigrus montanus.";
    List<Candidate> cs = run(t);
    assertThat(cs).extracting(Candidate::verbatim)
        .containsExactly("Carabus nigrus", "Carabus ater", "Procarabus ater", "Carabus nigrus montanus");
    assertThat(cs).extracting(c -> c.features().get("dictHit"))
        .containsExactly(DictHit.BINOMIAL, DictHit.EPITHET, DictHit.BINOMIAL, DictHit.BINOMIAL);
  }

  @Test
  void subgenusInParentheses() {
    List<Candidate> cs = run("See Carabus (Megodontus) nigrus here.");
    assertThat(cs).extracting(Candidate::verbatim).containsExactly("Carabus (Megodontus) nigrus");
  }

  @Test
  void trinomialWithMarker() {
    assertThat(run("Carabus nigrus ssp. alpinus is").get(0).verbatim()).isEqualTo("Carabus nigrus ssp. alpinus");
    assertThat(run("Rosa canina var. glandulosa").get(0).verbatim()).isEqualTo("Rosa canina var. glandulosa");
    assertThat(run("Carabus nigrus montanus").get(0).verbatim()).isEqualTo("Carabus nigrus montanus");
  }

  @Test
  void ambiguousWordFlagged() {
    List<Candidate> cs = run("The Major road");
    Candidate major = cs.stream().filter(c -> c.verbatim().equals("Major")).findFirst().orElseThrow();
    assertThat(major.features().get("ambiguousWord")).isEqualTo(true);
    assertThat(run("Carabus nigrus").get(0).features().get("ambiguousWord")).isEqualTo(false);
  }

  @Test
  void lowerCaseWordsNeverStartACandidate() {
    assertThat(run("carabus nigrus and rosa")).isEmpty();
  }

  @Test
  void uninomialAndOffsetsAfterSurrogates() {
    String t = "🪲 Carabidae and Coleoptera";
    List<Candidate> cs = run(t);
    assertSpans(t, cs);
    assertThat(cs).extracting(Candidate::verbatim).containsExactly("Carabidae", "Coleoptera");
    assertThat(cs.get(0).start()).isEqualTo(2);
  }

  @Test
  void spanEndsAfterTwoEpithetsAndStopWords() {
    assertThat(run("Carabus nigrus and").get(0).verbatim()).isEqualTo("Carabus nigrus");
    assertThat(run("Carabus nigrus montanus alpinus").get(0).verbatim()).isEqualTo("Carabus nigrus montanus");
    assertThat(run("Carabus nigrus that was").get(0).verbatim()).isEqualTo("Carabus nigrus");
    assertThat(run("Carabus nigrus sensu lato").get(0).verbatim()).isEqualTo("Carabus nigrus");
  }

  private static final String HEADER = "col:ID\tcol:rank\tcol:uninomial\tcol:genericName\tcol:specificEpithet\tcol:infraspecificEpithet\n";

  private static List<Candidate> runWith(String tsvRows, String text) throws Exception {
    ColDictionary d = ColDictionaryBuilder.fromNameUsageTsv(new java.io.StringReader(HEADER + tsvRows), "1", CommonWords.of(List.of()));
    Document doc = new Document("d", null, List.of(new Block("b1", BlockType.PARAGRAPH, 0, text, List.of(), List.of())), null);
    List<Candidate> cs = new DictionaryGenerator(d).generate(doc, FlatText.of(doc), new GenerationContext(null));
    assertSpans(text, cs);
    return cs;
  }

  @Test
  void actMarkerWordsAreNeverEpithets() throws Exception {
    // "gen" and "comb" are COL epithets, but here they start act markers (dev: "Gemenesis gen. nov.",
    // "Paramphibambusa bambusicola gen. et sp. nov.")
    String rows = "1\tgenus\tGemenesis\t\t\t\n2\tspecies\t\tAus\tgen\t\n3\tspecies\t\tAus\tcomb\t\n"
        + "4\tspecies\t\tParamphibambusa\tbambusicola\t\n5\tspecies\t\tCarabus\tnigrus\t\n";
    String t = "Gemenesis gen. nov. and Paramphibambusa bambusicola gen. et sp. nov. differ; Carabus nigrus comb. nov. is old.";
    assertThat(runWith(rows, t)).extracting(Candidate::verbatim)
        .containsExactly("Gemenesis", "Paramphibambusa bambusicola", "Carabus nigrus");
    // the only "gen" and "spec" epithets in COL are placeholders: never epithets, marker or not
    assertThat(runWith(rows + "6\tspecies\t\tAus\tspec\t\n", "Gemenesis gen is odd, Gemenesis spec too."))
        .extracting(Candidate::verbatim).containsExactly("Gemenesis", "Gemenesis");
  }

  @Test
  void shortAndEnglishThirdWordsAreNoEpithets() throws Exception {
    // dev: "Cistanche phelypaea s" (s.l.), "Heteromysoides spongicola n" (n.g.), "Curculio s",
    // "... recorded", "... larvae": junk or English words that COL has as epithets
    String rows = "1\tspecies\t\tCistanche\tphelypaea\t\n2\tspecies\t\tAus\ts\t\n3\tspecies\t\tAus\tn\t\n"
        + "4\tspecies\t\tAus\trecorded\t\n5\tspecies\t\tAus\tlarvae\t\n6\tgenus\tCurculio\t\t\t\n"
        + "7\tsubspecies\t\tCarabus\tnigrus\tmontanus\n";
    assertThat(runWith(rows, "Cistanche phelypaea s.l. and Curculio s.l. here")).extracting(Candidate::verbatim)
        .containsExactly("Cistanche phelypaea", "Curculio");
    assertThat(runWith(rows, "Carabus nigrus recorded and Carabus nigrus larvae, Carabus nigrus montanus"))
        .extracting(Candidate::verbatim).containsExactly("Carabus nigrus", "Carabus nigrus", "Carabus nigrus montanus");
    // in italics the English word is left to the italics: kept
    String t = "Carabus nigrus larvae";
    ColDictionary d = ColDictionaryBuilder.fromNameUsageTsv(new java.io.StringReader(HEADER + rows), "1", CommonWords.of(List.of()));
    Document doc = new Document("d", null, List.of(new Block("b1", BlockType.PARAGRAPH, 0, t,
        List.of(new org.catalogueoflife.garrulus.finder.api.StyleSpan(0, 21, org.catalogueoflife.garrulus.finder.api.Style.ITALIC)),
        List.of())), null);
    assertThat(new DictionaryGenerator(d).generate(doc, FlatText.of(doc), new GenerationContext(null)))
        .extracting(Candidate::verbatim).containsExactly(t);
  }

  @Test
  void englishParticiplesAreNoEpithets() throws Exception {
    // dev: "China based", "Arecophila based", "Diplatys ridleyi described"; COL has "based" and "described" as epithets
    String rows = "1\tspecies\t\tAus\tbased\t\n2\tspecies\t\tAus\tdescribed\t\n3\tspecies\t\tDiplatys\tridleyi\t\n"
        + "4\tgenus\tArecophila\t\t\t\n";
    assertThat(runWith(rows, "Arecophila based on molecular data")).extracting(Candidate::verbatim).containsExactly("Arecophila");
    assertThat(runWith(rows, "Diplatys ridleyi described by Kirby")).extracting(Candidate::verbatim).containsExactly("Diplatys ridleyi");
  }

  @Test
  void commonWordAfterAGenusIsNoEpithetUnlessTheRuleIsOff() throws Exception {
    // production: "Scopus data"; COL has "data" as an epithet of another genus
    String rows = "1\tgenus\tScopus\t\t\t\n2\tspecies\t\tAus\tdata\t\n";
    String t = "A bibliometric analysis of Scopus data for 2010.";
    List<Candidate> on = runWith(rows, t);
    assertThat(on).extracting(Candidate::verbatim).containsExactly("Scopus");
    assertThat(on.get(0).features().get("dictHit")).isEqualTo(DictHit.GENUS);
    ColDictionary d = ColDictionaryBuilder.fromNameUsageTsv(new java.io.StringReader(HEADER + rows), "1", CommonWords.of(List.of()));
    Document doc = new Document("d", "en", List.of(new Block("b1", BlockType.PARAGRAPH, 0, t, List.of(), List.of())), null);
    List<Candidate> off = new DictionaryGenerator(d, false).generate(doc, FlatText.of(doc), new GenerationContext(null));
    assertThat(off).extracting(Candidate::verbatim).containsExactly("Scopus data");
    assertThat(off.get(0).features().get("dictHit")).isEqualTo(DictHit.EPITHET);
  }

  @Test
  void higherTaxonInParenthesesIsNoSubgenus() throws Exception {
    // dev: "Luperomorpha (Chrysomelidae)", "Mentha (Lamiaceae)", "Zoraptera (Insecta)", "Russia (G)", "Anchieta (PACA)"
    assertThat(run("Carabus (Carabidae) are beetles")).extracting(Candidate::verbatim).containsExactly("Carabus", "Carabidae");
    assertThat(run("Carabus (Coleoptera) nigrus")).extracting(Candidate::verbatim).startsWith("Carabus", "Coleoptera");
    String rows = "1\tgenus\tZoraptera\t\t\t\n2\tclass\tInsecta\t\t\t\n3\tgenus\tRussia\t\t\t\n";
    assertThat(runWith(rows, "Zoraptera (Insecta) of Singapore")).extracting(Candidate::verbatim).containsExactly("Zoraptera", "Insecta");
    assertThat(runWith(rows, "Russia (G) and Russia (PACA)")).extracting(Candidate::verbatim).containsExactly("Russia", "Russia");
    // real subgenera stay
    assertThat(run("Carabus (Tachypus) and Carabus (Megodontus) nigrus")).extracting(Candidate::verbatim)
        .containsExactly("Carabus (Tachypus)", "Carabus (Megodontus) nigrus");
  }

  @Test
  void parenthesisedWordIsNotASubgenus() {
    assertThat(run("Carabus nigrus (see below)").get(0).verbatim()).isEqualTo("Carabus nigrus");
    assertThat(run("Carabus (see below)").get(0).verbatim()).isEqualTo("Carabus");
  }

  @Test
  void sentenceFinalShortGenusKeepsNoDot() throws Exception {
    String tsv = "col:ID\tcol:status\tcol:scientificName\tcol:rank\tcol:uninomial\tcol:genericName\tcol:infragenericEpithet\tcol:specificEpithet\tcol:infraspecificEpithet\tcol:code\n"
        + "1\taccepted\tPoa L.\tgenus\tPoa\t\t\t\t\tbotanical\n";
    ColDictionary d = ColDictionaryBuilder.fromNameUsageTsv(new java.io.StringReader(tsv), "1", CommonWords.of(List.of()));
    String t = "We studied Poa. Then more.";
    Document doc = new Document("d", null, List.of(new Block("b1", BlockType.PARAGRAPH, 0, t, List.of(), List.of())), null);
    List<Candidate> cs = new DictionaryGenerator(d).generate(doc, FlatText.of(doc), new GenerationContext(null));
    assertThat(cs).extracting(Candidate::verbatim).containsExactly("Poa");
    assertSpans(t, cs);
  }

  @Test
  void nonAsciiTokensKeepCodePointOffsets() {
    String t = "\uD83E\uDEB2 Stra\u00dfe \u00c4pfel caf\u00e9 K\u00e4fer";
    List<Tokenizer.Token> toks = Tokenizer.tokens(t);
    assertThat(toks).extracting(Tokenizer.Token::text).containsExactly("Stra\u00dfe", "\u00c4pfel", "caf\u00e9", "K\u00e4fer");
    for (Tokenizer.Token k : toks) assertThat(CodePoints.slice(t, k.start(), k.end())).isEqualTo(k.text());
    assertThat(toks.get(0).start()).isEqualTo(2);
  }

  private static final String PARTICLE_TSV = "col:ID\tcol:rank\tcol:uninomial\tcol:genericName\tcol:specificEpithet\tcol:infraspecificEpithet\n"
      + "1\tgenus\tSousa\t\t\t\n2\tgenus\tStaphylococcus\t\t\t\n3\tspecies\t\tStaphylococcus\taureus\t\n"
      // COL has the particle as an epithet of another genus, and the dictionary alone would take it
      + "4\tspecies\t\tAus\tda\t\n5\tspecies\t\tAus\tde\t\n6\tspecies\t\tAus\tvan\t\n";

  private static List<String> particleNames(boolean speciesEpithetRule, String text) throws Exception {
    ColDictionary d = ColDictionaryBuilder.fromNameUsageTsv(new java.io.StringReader(PARTICLE_TSV), "1", CommonWords.of(List.of()));
    Document doc = new Document("d", "en", List.of(new Block("b1", BlockType.PARAGRAPH, 0, text, List.of(), List.of())), null);
    List<Candidate> cs = new DictionaryGenerator(d, speciesEpithetRule).generate(doc, FlatText.of(doc), new GenerationContext(null));
    assertSpans(text, cs);
    return cs.stream().map(Candidate::verbatim).toList();
  }

  @Test
  void abbreviationNeverStartsInsideANumber() throws Exception {
    // production: the page range "293S\u2013301S. aureus" read as the abbreviated name "S. aureus"
    assertThat(particleNames(true, "Advances in Nutrition. 2015;6:293S\u2013301S. aureus 10.3945.")).isEmpty();
    assertThat(particleNames(true, "Immune evasion by S. aureus was shown.")).containsExactly("S. aureus");
  }

  @Test
  void authorParticleIsNoEpithet() throws Exception {
    for (boolean rule : new boolean[] {true, false}) {
      assertThat(particleNames(rule, "Sousa da Silva, A. W. & Vranken, W. F. wrote it.")).as("rule " + rule).containsExactly("Sousa");
      assertThat(particleNames(rule, "Sousa van Dijk and Sousa de Vries.")).as("rule " + rule).containsExactly("Sousa", "Sousa");
    }
  }
}

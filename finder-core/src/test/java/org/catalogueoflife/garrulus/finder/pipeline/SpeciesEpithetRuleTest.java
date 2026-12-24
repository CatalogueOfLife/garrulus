package org.catalogueoflife.garrulus.finder.pipeline;

import org.catalogueoflife.garrulus.finder.api.Block;
import org.catalogueoflife.garrulus.finder.api.BlockType;
import org.catalogueoflife.garrulus.finder.api.CodePoints;
import org.catalogueoflife.garrulus.finder.api.Document;
import org.catalogueoflife.garrulus.finder.api.Style;
import org.catalogueoflife.garrulus.finder.api.StyleSpan;
import org.catalogueoflife.garrulus.finder.dict.ColDictionary;
import org.catalogueoflife.garrulus.finder.dict.ColDictionaryBuilder;
import org.catalogueoflife.garrulus.finder.dict.CommonWords;
import org.catalogueoflife.garrulus.finder.doc.FlatText;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.StringReader;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** A common or method word right after a genus is no species epithet, unless COL, italics or an act vouch for the pair. */
class SpeciesEpithetRuleTest {
  private static final String TSV = "col:ID\tcol:rank\tcol:uninomial\tcol:genericName\tcol:specificEpithet\tcol:infraspecificEpithet\n"
      + "1\tgenus\tScopus\t\t\t\n2\tgenus\tFraxinus\t\t\t\n3\tgenus\tMultiplex\t\t\t\n4\tgenus\tXus\t\t\t\n5\tgenus\tCarabus\t\t\t\n"
      + "6\tspecies\t\tScopus\tumbretta\t\n7\tspecies\t\tFraxinus\texcelsior\t\n8\tspecies\t\tXus\tmajor\t\n"
      // the ordinary words are COL epithets under other genera, so the dictionary alone would take them
      + "9\tspecies\t\tAus\tdata\t\n10\tspecies\t\tAus\trecords\t\n11\tspecies\t\tAus\tserum\t\n12\tspecies\t\tAus\tshowing\t\n"
      + "13\tspecies\t\tAus\talba\t\n14\tspecies\t\tAus\tdoi\t\n15\tspecies\t\tAus\tviele\t\n";
  private static final ColDictionary DICT;

  static {
    try {
      DICT = ColDictionaryBuilder.fromNameUsageTsv(new StringReader(TSV), "1", CommonWords.of(List.of()));
    } catch (IOException e) {
      throw new ExceptionInInitializerError(e);
    }
  }

  /** A part of a text that is set in italics. */
  private record Italic(String text) {}

  private static Italic italic(String text) {
    return new Italic(text);
  }

  private static Document doc(String language, Object... parts) {
    StringBuilder sb = new StringBuilder();
    List<StyleSpan> styles = new ArrayList<>();
    for (Object p : parts) {
      int start = sb.codePointCount(0, sb.length());
      String s = p instanceof Italic i ? i.text() : (String) p;
      sb.append(s);
      if (p instanceof Italic) styles.add(new StyleSpan(start, start + CodePoints.length(s), Style.ITALIC));
    }
    return new Document("d", language, List.of(new Block("b1", BlockType.PARAGRAPH, 0, sb.toString(), styles, List.of())), null);
  }

  private static List<String> dictionaryNames(String language, Object... parts) {
    Document d = doc(language, parts);
    String text = d.blocks().get(0).text();
    List<Candidate> cs = new DictionaryGenerator(DICT).generate(d, FlatText.of(d), new GenerationContext(null));
    for (Candidate c : cs) assertThat(CodePoints.slice(text, c.start(), c.end())).isEqualTo(c.verbatim());
    return cs.stream().map(Candidate::verbatim).toList();
  }

  private static List<String> dictionaryNames(String text) {
    return dictionaryNames("en", text);
  }

  private static List<String> dictionaryNames(Italic italic, String rest) {
    return dictionaryNames("en", italic, rest);
  }

  @Test
  void commonWordEpithetOfAnUnknownPairIsCut() {
    assertThat(dictionaryNames("A bibliometric analysis of Scopus data for 2010.")).containsExactly("Scopus");
    assertThat(dictionaryNames("Crataegus, and Fraxinus showing the highest reads.")).contains("Fraxinus")
        .doesNotContain("Fraxinus showing");
  }

  @Test
  void methodWordOfAnUnknownPairIsCut() {
    // dev: "Multiplex serum", "Scopus records"; "serum" is a method word whatever the language
    assertThat(dictionaryNames("Multiplex serum assays and Scopus records were used.")).containsExactly("Multiplex", "Scopus");
    assertThat(dictionaryNames("de", "Multiplex serum wurde gemessen.")).containsExactly("Multiplex");
  }

  @Test
  void colPairStays() {
    assertThat(dictionaryNames("Xus major was common.")).containsExactly("Xus major");
  }

  @Test
  void italicPairStays() {
    assertThat(dictionaryNames(italic("Xus alba"), " was common.")).containsExactly("Xus alba");
  }

  @Test
  void newSpeciesStaysAtItsMarkerAndElsewhere() {
    // a new species is no COL pair and its epithet may be a common word ("alba"); its act marker vouches for it, there and
    // wherever else the document names it
    assertThat(dictionaryNames("Xus alba sp. nov. is described. Xus alba differs from Xus major."))
        .containsExactly("Xus alba", "Xus alba", "Xus major");
  }

  @Test
  void newSpeciesStaysWithAnAuthorshipBeforeItsMarker() {
    // review: plain abstracts often put the authorship, or a comma, between the new name and "sp. nov."
    assertThat(dictionaryNames("Xus alba Smith, sp. nov. is described.")).containsExactly("Xus alba");
    assertThat(dictionaryNames("Xus alba, sp. nov. is described.")).containsExactly("Xus alba");
    assertThat(dictionaryNames("Xus alba (Smith) Jones, comb. nov. is proposed.")).containsExactly("Xus alba");
    assertThat(dictionaryNames("Xus alba Smith & de Vries [2020], sp. nov. is described.")).containsExactly("Xus alba");
    // and the act vouches for the plain occurrences elsewhere
    assertThat(dictionaryNames("Xus alba Smith, sp. nov. is described. Xus alba differs.")).containsExactly("Xus alba", "Xus alba");
  }

  @Test
  void anOrdinaryWordBeforeTheMarkerIsNoAuthorship() {
    assertThat(dictionaryNames("Scopus data and Xus major sp. nov. were compared.")).containsExactly("Scopus", "Xus major");
    assertThat(dictionaryNames("Scopus data were used. Xus major sp. nov. is described.")).containsExactly("Scopus", "Xus major");
  }

  @Test
  void initialsAndAbbreviationsInTheAuthorship() {
    assertThat(dictionaryNames("Xus alba J. E. Smith, sp. nov. is described.")).containsExactly("Xus alba");
    assertThat(dictionaryNames("Xus alba Smith f., sp. nov. is described.")).containsExactly("Xus alba");
  }

  @Test
  void aSentenceBreakOrAnotherNameBeforeTheMarkerIsNoAuthorship() {
    // review: "N new species are described." opens many abstracts; a full stop after the pair is no authorship
    for (String t : List.of("We used Scopus data. Two new species are described.", "Scopus data. Xenus gen. nov. is erected.",
        "Scopus data (Xenus gen. nov.)")) {
      assertThat(dictionaryNames(t)).as(t).containsExactly("Scopus");
      assertThat(SpeciesEpithetRule.vouchedPairs(doc("en", t), new BlockActs())).as(t).doesNotContain("Scopus data");
    }
    String t = "We used Scopus data. New species of Xus.";
    assertThat(dictionaryNames(t)).containsExactly("Scopus", "Xus");
    assertThat(SpeciesEpithetRule.vouchedPairs(doc("en", t), new BlockActs())).doesNotContain("Scopus data");
  }

  @Test
  void anItalicPairVouchesForItsPlainOccurrences() {
    assertThat(dictionaryNames("en", italic("Xus alba"), " is new. Plain Xus alba differs.")).containsExactly("Xus alba", "Xus alba");
    // without the italic occurrence the plain one is cut
    assertThat(dictionaryNames("Xus alba is new. Plain Xus alba differs.")).containsExactly("Xus", "Xus");
  }

  @Test
  void methodWordAfterAnAbbreviationLeavesNothing() {
    // a space before "S." on purpose: the page-number case without it is Task 5's
    assertThat(dictionaryNames("Advances in Nutrition. 2015;6:293S–301 S. doi: 10.3945.")).isEmpty();
  }

  @Test
  void commonWordAfterAnAbbreviationStays() {
    // an abbreviated genus cannot be checked against COL: only a method word ends it
    assertThat(dictionaryNames("Then X. alba was seen.")).containsExactly("X. alba");
  }

  @Test
  void theDocumentsLanguageDecides() {
    assertThat(dictionaryNames("de", "Carabus viele Arten sind bekannt.")).containsExactly("Carabus");
    assertThat(dictionaryNames("en", "Carabus viele is a name.")).containsExactly("Carabus viele");
  }

  @Test
  void vouchedPairsAreItalicOrBeforeAnActMarker() {
    Document d = doc("en", italic("Xus alba"), " and ", italic("Carabus"), " data; Fraxinus showing sp. nov., Scopus data.");
    assertThat(SpeciesEpithetRule.vouchedPairs(d, new BlockActs())).containsExactlyInAnyOrder("Xus alba", "Fraxinus showing");
    Document authored = doc("en", "Xus alba (Smith) Jones, comb. nov. and Scopus data, Fraxinus showing sp. nov.");
    assertThat(SpeciesEpithetRule.vouchedPairs(authored, new BlockActs())).containsExactlyInAnyOrder("Xus alba", "Fraxinus showing");
  }

  @Test
  void termWordsAnyCase() {
    assertThat(TermWords.is("PCR")).isTrue();
    assertThat(TermWords.is("Data")).isTrue();
    assertThat(TermWords.is("alba")).isFalse();
    assertThat(TermWords.WORDS).allMatch(w -> w.equals(w.toLowerCase(java.util.Locale.ROOT)));
  }
}

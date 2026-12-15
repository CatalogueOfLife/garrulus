package org.catalogueoflife.garrulus.finder.pipeline;

import org.catalogueoflife.garrulus.finder.api.Block;
import org.catalogueoflife.garrulus.finder.api.BlockType;
import org.catalogueoflife.garrulus.finder.api.Document;
import org.catalogueoflife.garrulus.finder.api.Generator;
import org.catalogueoflife.garrulus.finder.api.NameKind;
import org.catalogueoflife.garrulus.finder.dict.DictHit;
import org.gbif.nameparser.api.Rank;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

class DocumentEvidenceTest {
  private static Block block(String text) {
    return new Block("b1", BlockType.PARAGRAPH, 0, text, List.of(), List.of());
  }

  private static Document doc(Block b) {
    return new Document("d", "en", List.of(b), Map.of());
  }

  /** The candidate at the n-th occurrence (0-based) of its text. */
  private static ParsedCandidate cand(Block b, String text, int occurrence, Set<Generator> gens, Map<String, Object> f) {
    int s = -1;
    for (int i = 0; i <= occurrence; i++) s = b.text().indexOf(text, s + 1);
    MergedCandidate m = new MergedCandidate(b.id(), s, s + text.length(), text, text, gens, f, null, null);
    return new ParsedCandidate(m, text, text.contains(" ") ? NameKind.BINOMIAL : NameKind.UNINOMIAL, Rank.UNRANKED, null);
  }

  private static ParsedCandidate lone(Block b, String text, int occurrence) {
    return cand(b, text, occurrence, Set.of(Generator.DICTIONARY), Map.of("dictHit", DictHit.GENUS));
  }

  @Test
  void aLoneGenusIsSupportedByAVouchedBinomialOfIt() {
    Block b = block("Pilumnus is large. We list Pilumnus vespertilio here.");
    ParsedCandidate loneOne = lone(b, "Pilumnus", 0);
    ParsedCandidate binomial = cand(b, "Pilumnus vespertilio", 0, Set.of(Generator.ITALIC), Map.of());
    DocumentEvidence e = DocumentEvidence.of(doc(b), List.of(loneOne, binomial));
    assertThat(e.supported(loneOne)).isTrue();
  }

  @Test
  void anUnvouchedBinomialIsNoSupport() {
    Block b = block("Pilumnus is large. We list Pilumnus vespertilio here.");
    ParsedCandidate loneOne = lone(b, "Pilumnus", 0);
    ParsedCandidate binomial = cand(b, "Pilumnus vespertilio", 0, Set.of(Generator.SHAPE), Map.of("shapeStrong", false));
    assertThat(DocumentEvidence.of(doc(b), List.of(loneOne, binomial)).supported(loneOne)).isFalse();
  }

  @Test
  void aCandidateIsNotItsOwnSupport() {
    Block b = block("Pilumnus is large.");
    ParsedCandidate italic = cand(b, "Pilumnus", 0, Set.of(Generator.ITALIC), Map.of());
    assertThat(DocumentEvidence.of(doc(b), List.of(italic)).supported(italic)).isFalse();
    Block two = block("Pilumnus is large; Pilumnus is red.");
    ParsedCandidate first = lone(two, "Pilumnus", 0);
    ParsedCandidate italicSecond = cand(two, "Pilumnus", 1, Set.of(Generator.ITALIC), Map.of());
    DocumentEvidence e = DocumentEvidence.of(doc(two), List.of(first, italicSecond));
    assertThat(e.supported(first)).isTrue();
    assertThat(e.supported(italicSecond)).isFalse();
  }

  @Test
  void aWordAlsoWrittenInLowerCase() {
    Block b = block("Peridium black. The peridium is thick.");
    ParsedCandidate p = lone(b, "Peridium", 0);
    assertThat(DocumentEvidence.of(doc(b), List.of(p)).lowercaseElsewhere(p)).isTrue();
  }

  @Test
  void aLowerCaseWordInsideANameDoesNotCount() {
    Block b = block("Nigrus is a word; Carabus nigrus here.");
    ParsedCandidate p = lone(b, "Nigrus", 0);
    ParsedCandidate binomial = cand(b, "Carabus nigrus", 0, Set.of(Generator.DICTIONARY), Map.of("dictHit", DictHit.BINOMIAL));
    assertThat(DocumentEvidence.of(doc(b), List.of(p, binomial)).lowercaseElsewhere(p)).isFalse();
  }

  @Test
  void aBinomialOfANewGenusIsSupported() {
    Block b = block("Longipediperdon Wang gen. nov. is new. Longipediperdon spineum differs.");
    ParsedCandidate genus = cand(b, "Longipediperdon", 0, Set.of(Generator.SHAPE), Map.of());
    ParsedCandidate species = cand(b, "Longipediperdon spineum", 0, Set.of(Generator.SHAPE), Map.of("shapeStrong", false));
    DocumentEvidence e = DocumentEvidence.of(doc(b), List.of(genus, species));
    assertThat(e.supported(species)).isTrue();
    assertThat(e.supported(genus)).as("not by itself").isFalse();
  }

  @Test
  void aNameIntroducedWithAnActSupportsItsOtherOccurrences() {
    Block b = block("Durabilispora carpatica sp. nov. is described. Durabilispora carpatica differs.");
    ParsedCandidate first = cand(b, "Durabilispora carpatica", 0, Set.of(Generator.SHAPE), Map.of());
    ParsedCandidate second = cand(b, "Durabilispora carpatica", 1, Set.of(Generator.SHAPE), Map.of());
    DocumentEvidence e = DocumentEvidence.of(doc(b), List.of(first, second));
    assertThat(e.supported(second)).isTrue();
    assertThat(e.supported(first)).as("its own act is not other support").isFalse();
  }

  @Test
  void aBinomialWithoutSupportIsNotSupported() {
    Block b = block("We found Durabilispora carpatica here.");
    ParsedCandidate species = cand(b, "Durabilispora carpatica", 0, Set.of(Generator.SHAPE), Map.of());
    assertThat(DocumentEvidence.of(doc(b), List.of(species)).supported(species)).isFalse();
  }

  @Test
  void multiWordCandidatesGetNeither() {
    Block b = block("Carabus nigrus and carabus nigrus.");
    ParsedCandidate binomial = cand(b, "Carabus nigrus", 0, Set.of(Generator.ITALIC), Map.of());
    DocumentEvidence e = DocumentEvidence.of(doc(b), List.of(binomial));
    assertThat(e.supported(binomial)).isFalse();
    assertThat(e.lowercaseElsewhere(binomial)).isFalse();
  }

  private static boolean symbol(String text, String span) {
    Block b = block(text);
    ParsedCandidate c = lone(b, span, 0);
    return DocumentEvidence.of(doc(b), List.of(c)).symbolNearby(c);
  }

  @Test
  void symbolNearby() {
    assertThat(symbol("The OSCA family; BpOSCA1.2 interacts.", "OSCA")).isTrue();
    assertThat(symbol("CsOSCA genes and the OSCA family.", "OSCA")).isTrue();
    assertThat(symbol("The OSCA family of Betula.", "OSCA")).isFalse();
    assertThat(symbol("COSCA and OSCA-like and OSCA.", "OSCA")).isFalse();
    assertThat(symbol("Carabus1 and Carabus.", "Carabus")).isFalse();
  }

  @Test
  void symbolNearbyTakesTheSymbolFromItsPunctuationAndOtherShapes() {
    assertThat(symbol("The OSCA family (BpOSCA1.2), and more.", "OSCA")).isTrue();
    assertThat(symbol("The OSCA1 gene and the OSCA family.", "OSCA")).isTrue();
    assertThat(symbol("The AtOSCA gene and the OSCA family.", "OSCA")).isTrue();
    assertThat(symbol("The OSCA family and XxyzzOSCA1.", "OSCA")).as("a prefix of at most four letters").isFalse();
    assertThat(symbol("The OSCA family and OsOSCA-like.", "OSCA")).isFalse();
    assertThat(symbol("The OSCA family and TheOSCA.", "OSCA")).as("a prefix of one to four letters with a lower-case one").isTrue();
    assertThat(symbol("The OS family and BpOS1.", "OS")).as("at least three letters").isFalse();
    assertThat(symbol("The Osca family and BpOsca1.", "Osca")).as("the word is in capitals").isFalse();
  }
}

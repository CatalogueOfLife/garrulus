package org.catalogueoflife.garrulus.finder.pipeline;

import org.catalogueoflife.garrulus.finder.pipeline.Tokenizer.Token;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** The span walker shared by the dictionary, italic and shape generators, here with dictionary-free rules. */
class NameShapeTest {
  private static NameShape.Run follow(String text) {
    int[] cps = text.codePoints().toArray();
    List<Token> toks = Tokenizer.tokens(cps);
    NameShape.Markers markers = new BlockActs().markers(text);
    NameShape.Rules rules = new NameShape.Rules(w -> true, t -> true, NameShape.subgenusRule(null, null), markers::at,
        end -> NameShape.followedBy(cps, end, markers::newInfraspecificAt), NameShape.ANY_SPECIES_EPITHET);
    return NameShape.follow(cps, toks, 0, rules);
  }

  private static String span(String text) {
    int[] cps = text.codePoints().toArray();
    return new String(cps, 0, follow(text).endCp());
  }

  @Test
  void interposedQualifierIsPartOfTheSpan() {
    assertThat(span("Trimeresurus cf. stejnegeri Schmidt")).isEqualTo("Trimeresurus cf. stejnegeri");
    assertThat(span("Solenopsis gr. pygmaea Forel")).isEqualTo("Solenopsis gr. pygmaea");
    assertThat(span("Alpheus aff. crassimanus Heller")).isEqualTo("Alpheus aff. crassimanus");
    assertThat(follow("Trimeresurus cf. stejnegeri Schmidt").qualifier()).isTrue();
    assertThat(follow("Trimeresurus cf. stejnegeri Schmidt").epithets()).isEqualTo(1);
  }

  @Test
  void aQualifierWithoutAnEpithetEndsTheName() {
    assertThat(span("Carabus cf. 1987")).isEqualTo("Carabus");
    assertThat(follow("Carabus cf. 1987").qualifier()).isFalse();
  }

  @Test
  void infragenericRankAndName() {
    assertThat(span("Lepiota sect. Lepiota species")).isEqualTo("Lepiota sect. Lepiota");
    assertThat(span("Scutellaria Ser. Javanicae C. Y. Wu")).isEqualTo("Scutellaria Ser. Javanicae");
    assertThat(span("Conocybe section Pilosellae (Bolbitiaceae)")).isEqualTo("Conocybe section Pilosellae");
    assertThat(span("Entoloma subg. Cubospora based")).isEqualTo("Entoloma subg. Cubospora");
    for (String t : List.of("Lepiota sect. Lepiota species", "Scutellaria Ser. Javanicae C. Y. Wu",
        "Conocybe section Pilosellae (Bolbitiaceae)", "Entoloma subg. Cubospora based")) {
      assertThat(follow(t).infrageneric()).as(t).isTrue();
      assertThat(follow(t).epithets()).as(t).isZero();
    }
  }

  @Test
  void aSentenceEndAfterAWrittenOutRankWordIsNoInfragenericName() {
    assertThat(span("Pinus section. The pines")).isEqualTo("Pinus");
    assertThat(span("Pinus sect. Pinus")).isEqualTo("Pinus sect. Pinus");
  }

  @Test
  void aRankWordWithoutACapitalisedNameIsNoInfragenericName() {
    assertThat(span("Lepiota sect. based on")).isEqualTo("Lepiota");
  }

  @Test
  void namedHybrids() {
    assertThat(span("Salix × fragilis L.")).isEqualTo("Salix × fragilis");
    assertThat(span("Salix ×fragilis")).isEqualTo("Salix ×fragilis");
    assertThat(span("Salix x fragilis")).isEqualTo("Salix x fragilis");
    assertThat(follow("Salix × fragilis L.").hybrid()).isTrue();
    assertThat(follow("Salix ×fragilis").hybrid()).isTrue();
    assertThat(follow("Salix x fragilis").hybrid()).isTrue();
  }

  @Test
  void aHybridFormulaIsTwoNames() {
    assertThat(span("Mentha aquatica × M. spicata")).isEqualTo("Mentha aquatica");
    assertThat(span("Mentha × M. spicata")).isEqualTo("Mentha");
    assertThat(follow("Mentha aquatica × M. spicata").hybrid()).isFalse();
  }

  @Test
  void nothoRanks() {
    assertThat(span("Rosa canina nothovar. glandulosa")).isEqualTo("Rosa canina nothovar. glandulosa");
    assertThat(span("Mentha longifolia nothosubsp. mollissima")).isEqualTo("Mentha longifolia nothosubsp. mollissima");
  }

  @Test
  void aSubgenusAfterAnAbbreviatedGenusAndAnAbbreviatedSubgenus() {
    assertThat(span("C. (Dizygomyza) luctuosa Melander")).isEqualTo("C. (Dizygomyza) luctuosa");
    assertThat(span("P. (Sc.) ghilarovi (Belokobylskij, 1988)")).isEqualTo("P. (Sc.) ghilarovi");
    assertThat(span("Paradelius (Sc.) extremiorientalis")).isEqualTo("Paradelius (Sc.) extremiorientalis");
    assertThat(span("C. (Fig. 2) shows")).isEqualTo("C.");
  }

  @Test
  void unchangedForms() {
    assertThat(span("Carabus (Megodontus) violaceus")).isEqualTo("Carabus (Megodontus) violaceus");
    assertThat(follow("Carabus (Megodontus) violaceus").subgenus()).isTrue();
    assertThat(span("Carabus nigrus montanus Smith")).isEqualTo("Carabus nigrus montanus");
    assertThat(span("Carabus sp. 1")).isEqualTo("Carabus");
  }

  @Test
  void anAbbreviationNeverStartsInsideAWordOrANumber() {
    int[] cps = "pages 301S. aureus, aS. aureus, 12 S. aureus, (S. aureus), S. aureus".codePoints().toArray();
    int digit = "pages 301".length();
    int letter = "pages 301S. aureus, a".length();
    int spaced = "pages 301S. aureus, aS. aureus, 12 ".length();
    int paren = "pages 301S. aureus, aS. aureus, 12 S. aureus, (".length();
    assertThat(NameShape.startsAbbreviation(cps, digit)).isFalse();
    assertThat(NameShape.startsAbbreviation(cps, letter)).isFalse();
    assertThat(NameShape.startsAbbreviation(cps, spaced)).isTrue();
    assertThat(NameShape.startsAbbreviation(cps, paren)).isTrue();
    assertThat(NameShape.startsAbbreviation(cps, 0)).isTrue();
  }

  @Test
  void anAuthorParticleIsNoEpithetEvenWhenTheRulesTakeEveryWord() {
    assertThat(NameShape.PARTICLES).containsExactlyInAnyOrder("de", "van", "von", "der", "den", "di", "da", "du", "le", "la", "del",
        "zu", "ter");
    for (String t : List.of("Sousa da Silva", "Sousa van Dijk", "Sousa den Hartog", "Sousa del Rio", "Sousa ter Braak")) {
      assertThat(span(t)).as(t).isEqualTo("Sousa");
      assertThat(follow(t).epithets()).as(t).isZero();
    }
    assertThat(span("Sousa alba da Silva")).isEqualTo("Sousa alba");
  }
}

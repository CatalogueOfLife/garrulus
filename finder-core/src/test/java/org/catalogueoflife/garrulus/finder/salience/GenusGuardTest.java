package org.catalogueoflife.garrulus.finder.salience;

import static org.assertj.core.api.Assertions.assertThat;
import static org.catalogueoflife.garrulus.finder.salience.GenusGuard.unsupported;

import java.util.List;
import org.catalogueoflife.garrulus.finder.salience.GenusGuard.MentionView;
import org.catalogueoflife.garrulus.finder.salience.GenusGuard.Name;
import org.junit.jupiter.api.Test;

class GenusGuardTest {

  static Name n(String key, String name, String kind, String rank) {
    return new Name(key, name, kind, rank);
  }

  static MentionView m(String key, String blockType, String actType, boolean marked, boolean rankWord) {
    return new MentionView(key, blockType, actType, marked, rankWord, false);
  }

  static MentionView qualified(String key, String blockType) {
    return new MentionView(key, blockType, null, false, false, true);
  }

  @Test
  void aLoneGenusNothingSupportsIsUnsupported() {
    assertThat(unsupported(List.of(n("1", "Scopus", "UNINOMIAL", "GENUS")),
        List.of(m("1", "ABSTRACT", null, false, false)))).containsExactly("1");
  }

  @Test
  void aSpeciesOfTheGenusSupportsIt() {
    for (String species : List.of("Carabus monilis", "Carabus (Morphocarabus) monilis")) {
      assertThat(unsupported(List.of(n("1", "Carabus", "UNINOMIAL", "GENUS"), n("2", species, "BINOMIAL", "SPECIES")),
          List.of(m("1", "TITLE", null, false, false), m("2", "ABSTRACT", null, false, false)))).as(species).isEmpty();
    }
  }

  @Test
  void aSpeciesOnlyInTheReferencesDoesNot() {
    assertThat(unsupported(List.of(n("1", "Sousa", "UNINOMIAL", "GENUS"), n("2", "Sousa chinensis", "BINOMIAL", "SPECIES")),
        List.of(m("1", "ABSTRACT", null, false, false), m("2", "REFERENCE", null, false, false)))).containsExactly("1");
  }

  @Test
  void italicsAnActOrARankWordSupport() {
    for (MentionView mv : List.of(m("1", "ABSTRACT", null, true, false), m("1", "ABSTRACT", "GEN_NOV", false, false),
        m("1", "TITLE", null, false, true))) {
      assertThat(unsupported(List.of(n("1", "Sousa", "UNINOMIAL", "GENUS")), List.of(mv))).as(mv.toString()).isEmpty();
    }
  }

  @Test
  void italicsAnActOrARankWordInTheReferencesDoNotSupport() {
    for (MentionView mv : List.of(m("1", "REFERENCE", null, true, false), m("1", "REFERENCE", "GEN_NOV", false, false),
        m("1", "REFERENCE", null, false, true))) {
      assertThat(unsupported(List.of(n("1", "Sousa", "UNINOMIAL", "GENUS")),
          List.of(m("1", "ABSTRACT", null, false, false), mv))).as(mv.toString()).containsExactly("1");
    }
  }

  @Test
  void otherRanksAndKindsAreNeverChecked() {
    assertThat(unsupported(List.of(n("1", "Carabidae", "UNINOMIAL", "FAMILY"), n("2", "Scopus data", "BINOMIAL", "SPECIES"),
        n("3", "Xus", "UNINOMIAL", null)), List.of(m("1", "TITLE", null, false, false), m("2", "TITLE", null, false, false),
        m("3", "TITLE", null, false, false)))).isEmpty();
  }

  @Test
  void aGenusWhoseNameIsAPrefixOfAnotherGenusIsNotSupportedByIt() {
    assertThat(unsupported(List.of(n("1", "Osca", "UNINOMIAL", "GENUS"), n("2", "Oscarella lobularis", "BINOMIAL", "SPECIES")),
        List.of(m("1", "TITLE", null, false, false), m("2", "TITLE", null, false, false)))).containsExactly("1");
  }

  @Test
  void aQualifiedMentionSupportsALoneGenus() {
    assertThat(unsupported(List.of(n("1", "Gracilaria", "UNINOMIAL", "GENUS")),
        List.of(m("1", "TITLE", null, false, false), qualified("1", "ABSTRACT")))).isEmpty();
  }

  @Test
  void aQualifiedMentionInTheReferencesDoesNot() {
    assertThat(unsupported(List.of(n("1", "Gracilaria", "UNINOMIAL", "GENUS")),
        List.of(m("1", "ABSTRACT", null, false, false), qualified("1", "REFERENCE")))).containsExactly("1");
  }
}

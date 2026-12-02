package org.catalogueoflife.garrulus.finder.doc;

import org.junit.jupiter.api.Test;

import java.util.Set;
import java.util.function.Predicate;

import static org.assertj.core.api.Assertions.assertThat;

class DehyphenatorTest {
  private final Predicate<String> known = Set.of("pterostichus", "northeast")::contains;
  private final Predicate<String> none = w -> false;

  @Test void joinsHyphenatedKnownWord() {
    assertThat(Dehyphenator.join("genus Pterosti-\nchus niger", known)).isEqualTo("genus Pterostichus niger");
  }

  @Test void keepsRealHyphen() {
    assertThat(Dehyphenator.join("the north-\neast coast", none)).isEqualTo("the north-east coast");
  }

  @Test void handlesWhitespaceAndNoMatch() {
    assertThat(Dehyphenator.join("Pterosti- \n  chus", known)).isEqualTo("Pterostichus");
    assertThat(Dehyphenator.join("a well-known fact", known)).isEqualTo("a well-known fact");
    assertThat(Dehyphenator.join("Pterosti-\nChus", known)).isEqualTo("Pterosti-\nChus");
    assertThat(Dehyphenator.join("", known)).isEmpty();
  }

  @Test void joinsAHyphenLeftInsideAWordOfANameWhenOnlyTheJoinedWordIsKnown() {
    // Wiley abstracts keep the hyphen of a line break as U+2010
    Predicate<String> col = Set.of("glyptostroboxylon", "tenerum")::contains;
    assertThat(Dehyphenator.joinInName("Glyptostroboxy\u2010lon tenerum", col)).isEqualTo("Glyptostroboxylon tenerum");
    assertThat(Dehyphenator.joinInName("Glyptostroboxy-lon tenerum", col)).isEqualTo("Glyptostroboxylon tenerum");
  }

  @Test void joinsOnlyWhatALineBreakCanLeave() {
    // a line break splits a word once, leaving at least 2 letters before the hyphen and 3 after (as TeX hyphenates);
    // romanised place names ("Ta-li", "Ba-na" in plant collectors' itineraries) are no broken words
    Predicate<String> col = Set.of("tali", "bana", "glyptostroboxylon", "aus")::contains;
    assertThat(Dehyphenator.joinInName("Ta-li", col)).isEqualTo("Ta-li");
    assertThat(Dehyphenator.joinInName("Ba\u2010na", col)).isEqualTo("Ba-na");
    assertThat(Dehyphenator.joinInName("A-us", col)).isEqualTo("A-us");
    assertThat(Dehyphenator.joinInName("Glypto\u2011strobo\u2010xylon", col)).isEqualTo("Glypto-strobo-xylon");
  }

  @Test void keepsAHyphenTheNameIsKnownWithAsAPlainHyphen() {
    Predicate<String> col = Set.of("capsella", "bursa-pastoris", "bursapastoris")::contains;
    assertThat(Dehyphenator.joinInName("Capsella bursa\u2010pastoris", col)).isEqualTo("Capsella bursa-pastoris");
  }

  @Test void keepsAHyphenWhenTheJoinedWordIsUnknownOrTheSecondPartCapitalised() {
    Predicate<String> col = Set.of("sequoiatypus", "aus")::contains;
    assertThat(Dehyphenator.joinInName("Aus c\u2010album", col)).isEqualTo("Aus c-album");
    assertThat(Dehyphenator.joinInName("Sequoia\u2010Typus", col)).isEqualTo("Sequoia-Typus");
    assertThat(Dehyphenator.joinInName("Aus bus", col)).isEqualTo("Aus bus");
  }
}

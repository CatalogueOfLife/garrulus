package org.catalogueoflife.garrulus.finder.dict;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ProductWordsTest {

  @Test
  void containsIgnoresCase() {
    ProductWords p = ProductWords.load("product-words-v1");
    assertThat(p.contains("Scopus")).isTrue();
    assertThat(p.contains("OSCA")).isTrue();
    assertThat(p.contains("Carabus")).isFalse();
    assertThat(p.contains(null)).isFalse();
  }

  @Test
  void theListHoldsTheReviewedWordsOnly() {
    ProductWords p = ProductWords.load("product-words-v1");
    for (String w : new String[] {"Scopus", "Multiplex", "Osca", "Akoya", "Elyra", "Fasta", "Midea", "Pricella", "Seminis",
        "Simoa", "Tanita", "Tocris"}) {
      assertThat(p.contains(w)).as(w).isTrue();
    }
    assertThat(p.size()).isEqualTo(12);
    // words of the falsehits test split come with a later task
    for (String w : new String[] {"Xenium", "Heraeus", "Zerene"}) assertThat(p.contains(w)).as(w).isFalse();
  }

  @Test
  void emptyHoldsNothing() {
    assertThat(ProductWords.EMPTY.contains("Scopus")).isFalse();
    assertThat(ProductWords.EMPTY.size()).isZero();
  }

  @Test
  void missingResourceNamesIt() {
    assertThatThrownBy(() -> ProductWords.load("nope")).isInstanceOf(IllegalStateException.class).hasMessageContaining("nope.txt");
  }
}

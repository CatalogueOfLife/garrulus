package org.catalogueoflife.garrulus.finder.pipeline;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class EnumerationsTest {

  /** The text of the first words of the neighbours of {@code span}, its first occurrence in {@code text}. */
  private static List<String> firstWords(String text, String span) {
    int[] cps = text.codePoints().toArray();
    int start = text.codePointCount(0, text.indexOf(span));
    int end = start + span.codePointCount(0, span.length());
    return Enumerations.neighbours(cps, start, end).stream().map(w -> new String(cps, w[0], w[1] - w[0])).toList();
  }

  @Test
  void neighboursOfAListItem() {
    assertThat(firstWords("PubMed, Scopus, and Web of Science were searched", "Scopus")).containsExactly("PubMed", "Web");
    assertThat(firstWords("databases (e.g., Scopus, Google Scholar) or", "Scopus")).containsExactly("Google");
    assertThat(firstWords("annonae Sousa, Lofego, and Gondim Jr., with", "Sousa")).containsExactly("Lofego");
    assertThat(firstWords("with Borago, Crataegus, and Fraxinus showing", "Fraxinus")).containsExactly("Crataegus");
    assertThat(firstWords("indexed in Scopus between 2010 and 2025", "Scopus")).isEmpty();
    assertThat(firstWords("Scopus, which is large", "Scopus")).isEmpty();
  }

  @Test
  void separators() {
    assertThat(firstWords("PubMed or Scopus & Embase", "Scopus")).containsExactly("PubMed", "Embase");
    assertThat(firstWords("PubMed, or Scopus and Embase", "Scopus")).containsExactly("PubMed", "Embase");
    assertThat(firstWords("PubMed Scopus Embase", "Scopus")).isEmpty();
    assertThat(firstWords("PubMed; Scopus; Embase", "Scopus")).as("a semicolon is no separator").isEmpty();
  }

  @Test
  void whereTheItemBeforeStarts() {
    assertThat(firstWords("We searched PubMed, Scopus", "Scopus")).as("a lower-case word ends the item").containsExactly("PubMed");
    assertThat(firstWords("in Web of Science, Scopus", "Scopus")).as("a connector between capitals").containsExactly("Web");
    assertThat(firstWords("Gondim Jr., Sousa", "Sousa")).containsExactly("Gondim");
    assertThat(firstWords("of Carabus nigrus, Aus bus, and Xus", "Xus")).as("an epithet ends the item").containsExactly("Aus");
    assertThat(firstWords("of Carabus nigrus, S. aureus, and Xus", "Xus")).as("an abbreviated genus").containsExactly("S");
    assertThat(firstWords("found in the river, Sousa", "Sousa")).isEmpty();
    assertThat(firstWords("in Brazil. Sousa, Lofego", "Lofego")).as("a sentence end ends the item").containsExactly("Sousa");
    assertThat(firstWords("However, Carabus was", "Carabus")).as("a common word that starts the sentence").isEmpty();
  }

  @Test
  void aMultiWordSpanHasNone() {
    assertThat(firstWords("PubMed, Web of Science, and Scopus", "Web of Science")).isEmpty();
    assertThat(firstWords("Aus, Carabus nigrus, and Xus", "Carabus nigrus")).isEmpty();
  }
}

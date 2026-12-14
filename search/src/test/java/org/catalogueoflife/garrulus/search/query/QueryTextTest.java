package org.catalogueoflife.garrulus.search.query;

import static org.assertj.core.api.Assertions.assertThat;

import co.elastic.clients.elasticsearch._types.query_dsl.BoolQuery;
import co.elastic.clients.elasticsearch._types.query_dsl.Query;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.junit.jupiter.api.Test;

/**
 * {@link QueryText} reads {@code websearch_to_tsquery} syntax. The queries it builds are evaluated here against fixed
 * texts by a small interpreter of the query kinds it uses, with a tokenizer that reads these texts as
 * {@code garrulus_text} does (letters and digits, lower-cased, accents kept); {@code WorkSearchIT} runs the same
 * syntax against Elasticsearch.
 */
class QueryTextTest {

  @Test
  void wordsAreAnded() {
    assertThat(matches("carabus nov", "Carabus nitens sp. nov.")).isTrue();
    assertThat(matches("carabus nov", "Carabus nitens")).isFalse();
    assertThat(matches("carabus nov", "sp. nov. from the Alps")).isFalse();
  }

  @Test
  void quotesAreAPhrase() {
    assertThat(matches("\"sp nov\"", "Carabus sp. nov. from the Alps")).isTrue();
    assertThat(matches("\"sp nov\"", "nov. sp. from the Alps")).isFalse();
    assertThat(matches("\"sp nov\"", "sp. and nov.")).isFalse();
    assertThat(matches("carabus \"sp nov\"", "Carabus sp. nov.")).isTrue();
    assertThat(matches("carabus \"sp nov\"", "Bembidion sp. nov.")).isFalse();
  }

  @Test
  void orBetweenTwoItems() {
    assertThat(matches("carabus or bembidion", "Carabus")).isTrue();
    assertThat(matches("carabus or bembidion", "Bembidion")).isTrue();
    assertThat(matches("carabus or bembidion", "Nebria")).isFalse();
    assertThat(matches("carabus OR bembidion", "Bembidion")).isTrue();
    // AND binds tighter than OR: (carabus & alps) | bembidion
    assertThat(matches("carabus alps or bembidion", "Carabus of Spain")).isFalse();
    assertThat(matches("carabus alps or bembidion", "Bembidion of Spain")).isTrue();
    // "or" without an item after it, or before any item, is a word
    assertThat(matches("carabus or", "Carabus")).isFalse();
    assertThat(matches("carabus or", "Carabus or Nebria")).isTrue();
    assertThat(matches("or carabus", "Carabus or Nebria")).isTrue();
    assertThat(matches("or carabus", "Carabus")).isFalse();
  }

  @Test
  void minusExcludes() {
    assertThat(matches("carabus -bembidion", "Carabus")).isTrue();
    assertThat(matches("carabus -bembidion", "Carabus and Bembidion")).isFalse();
    assertThat(matches("carabus -\"sp nov\"", "Carabus sp. nov.")).isFalse();
    assertThat(matches("carabus -\"sp nov\"", "Carabus nov. sp.")).isTrue();
    // only a negation: everything without the word
    assertThat(matches("-bembidion", "Carabus")).isTrue();
    assertThat(matches("-bembidion", "Bembidion")).isFalse();
    assertThat(matches("carabus or -bembidion", "Nebria")).isTrue();
  }

  @Test
  void qWithoutTokensMatchesNothing() {
    for (String q : List.of("-", "\"", "***", "", "   ", "\"\"", "-***", "- \"", "&|!")) {
      assertThat(QueryText.parse(q).isMatchNone()).as(q).isTrue();
      assertThat(matches(q, "anything at all")).as(q).isFalse();
    }
    // an item without a token drops out, the rest stands
    assertThat(matches("carabus ***", "Carabus")).isTrue();
    assertThat(matches("*** or carabus", "Carabus")).isTrue();
    assertThat(matches("carabus -***", "Carabus")).isTrue();
  }

  @Test
  void unbalancedQuoteIsAPhraseToTheEnd() {
    assertThat(QueryText.parse("\"sp nov").toString()).isEqualTo(QueryText.parse("\"sp nov\"").toString());
    assertThat(matches("\"sp nov", "Carabus sp. nov.")).isTrue();
    assertThat(matches("\"sp nov", "nov. sp.")).isFalse();
    assertThat(matches("carabus \"sp nov", "Carabus sp. nov.")).isTrue();
  }

  @Test
  void caseIsFoldedAccentsAreNot() {
    assertThat(matches("Bäume", "bäume und Käfer")).isTrue();
    assertThat(matches("Bäume", "baume")).isFalse();
    assertThat(matches("CARABUS", "carabus")).isTrue();
  }

  @Test
  void punctuationJoinedWordsAreAPhrase() {
    // websearch_to_tsquery reads "sp.nov" or "co-occurrence" as one word whose parts follow each other
    assertThat(matches("co-occurrence", "co occurrence of beetles")).isTrue();
    assertThat(matches("co-occurrence", "occurrence co")).isFalse();
  }

  // --- a small interpreter of the queries QueryText builds

  private static boolean matches(String q, String text) {
    return eval(QueryText.parse(q), tokens(text));
  }

  /** Lower-cased runs of letters and digits: how garrulus_text reads these plain texts. */
  static List<String> tokens(String text) {
    List<String> out = new ArrayList<>();
    StringBuilder cur = new StringBuilder();
    text.codePoints().forEach(cp -> {
      if (Character.isLetterOrDigit(cp)) {
        cur.appendCodePoint(cp);
      } else if (!cur.isEmpty()) {
        out.add(cur.toString().toLowerCase(Locale.ROOT));
        cur.setLength(0);
      }
    });
    if (!cur.isEmpty()) out.add(cur.toString().toLowerCase(Locale.ROOT));
    return out;
  }

  private static boolean eval(Query q, List<String> doc) {
    if (q.isMatchAll()) return true;
    if (q.isMatchNone()) return false;
    if (q.isMatchPhrase()) {
      assertThat(q.matchPhrase().field()).isEqualTo("text");
      List<String> phrase = tokens(q.matchPhrase().query());
      if (phrase.isEmpty()) return false;
      for (int i = 0; i + phrase.size() <= doc.size(); i++) {
        if (doc.subList(i, i + phrase.size()).equals(phrase)) return true;
      }
      return false;
    }
    if (q.isBool()) {
      BoolQuery b = q.bool();
      for (Query c : b.filter()) if (!eval(c, doc)) return false;
      for (Query c : b.must()) if (!eval(c, doc)) return false;
      for (Query c : b.mustNot()) if (eval(c, doc)) return false;
      if (!b.should().isEmpty()) {
        int min = b.minimumShouldMatch() != null ? Integer.parseInt(b.minimumShouldMatch())
            : b.filter().isEmpty() && b.must().isEmpty() ? 1 : 0;
        long hits = b.should().stream().filter(c -> eval(c, doc)).count();
        if (hits < min) return false;
      }
      return true;
    }
    throw new AssertionError("a query kind QueryText should not build: " + q._kind());
  }
}

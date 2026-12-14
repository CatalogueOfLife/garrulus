package org.catalogueoflife.garrulus.search.query;

import co.elastic.clients.elasticsearch._types.query_dsl.Query;
import java.util.ArrayList;
import java.util.List;

/**
 * The free-text search {@code q} in the syntax of Postgres's {@code websearch_to_tsquery}, as a query on the
 * {@code text} field:
 *
 * <ul>
 *   <li>words are AND-ed; a word is what lies between spaces and quotes, and its tokens must follow each other
 *       ({@code co-occurrence}, {@code sp.nov}), as the tokens Postgres reads from one word form a phrase;
 *   <li>{@code "…"} is a phrase; a quote that is not closed runs to the end;
 *   <li>{@code or} (any case) between two items ORs them, AND binding tighter ({@code a b or c} is (a AND b) OR c);
 *       {@code or} at the start, at the end or glued to a word is a word;
 *   <li>{@code -word} and {@code -"phrase"} exclude;
 *   <li>{@code ! & | ( ) <} are skipped.
 * </ul>
 *
 * Tokens are what the field's analyzer {@code garrulus_text} makes of an item: Elasticsearch analyzes each item, so
 * case is folded and accents are kept as in the documents. An item without a letter or digit has no token and drops
 * out with its operator; a {@code q} that leaves no item matches nothing (as an empty tsquery does).
 */
public final class QueryText {

  static final String FIELD = "text";

  private QueryText() {
  }

  /** One word or phrase, possibly negated. */
  private record Item(String text, boolean negated) {}

  public static Query parse(String q) {
    List<List<Item>> groups = read(q == null ? "" : q);
    List<Query> ors = new ArrayList<>();
    for (List<Item> group : groups) {
      List<Query> must = new ArrayList<>();
      List<Query> mustNot = new ArrayList<>();
      for (Item item : group) {
        if (!hasToken(item.text())) continue; // no lexeme: Postgres drops it with its operator
        Query phrase = Query.of(x -> x.matchPhrase(m -> m.field(FIELD).query(item.text())));
        (item.negated() ? mustNot : must).add(phrase);
      }
      if (must.isEmpty() && mustNot.isEmpty()) continue;
      if (must.size() == 1 && mustNot.isEmpty()) {
        ors.add(must.getFirst());
      } else {
        ors.add(Query.of(x -> x.bool(b -> b.filter(must).mustNot(mustNot))));
      }
    }
    if (ors.isEmpty()) return Query.of(x -> x.matchNone(m -> m));
    if (ors.size() == 1) return ors.getFirst();
    return Query.of(x -> x.bool(b -> b.should(ors).minimumShouldMatch("1")));
  }

  /** The items of {@code q}, grouped: the groups are OR-ed, the items of a group AND-ed. */
  private static List<List<Item>> read(String q) {
    List<List<Item>> groups = new ArrayList<>();
    List<Item> group = new ArrayList<>();
    groups.add(group);
    boolean operand = true; // waiting for an item (else for an operator)
    boolean negated = false;
    int i = 0;
    int n = q.length();
    while (i < n) {
      char c = q.charAt(i);
      if (operand) {
        if (Character.isWhitespace(c) || isOperator(c)) {
          i++;
        } else if (c == '-') {
          negated = !negated;
          i++;
        } else if (c == '"') {
          int end = q.indexOf('"', i + 1);
          if (end < 0) end = n;
          group.add(new Item(q.substring(i + 1, end), negated));
          negated = false;
          operand = false;
          i = Math.min(n, end + 1);
        } else {
          int end = i;
          while (end < n && !endsWord(q.charAt(end))) end++;
          group.add(new Item(q.substring(i, end), negated));
          negated = false;
          operand = false;
          i = end;
        }
      } else {
        if (Character.isWhitespace(c)) {
          i++;
        } else if (isOr(q, i)) {
          group = new ArrayList<>();
          groups.add(group);
          operand = true;
          i += 2;
        } else {
          operand = true; // an implicit AND; the character is read as the start of the next item
        }
      }
    }
    return groups;
  }

  /** The characters of tsquery's own syntax, which websearch_to_tsquery skips. */
  private static boolean isOperator(char c) {
    return c == '!' || c == '&' || c == '|' || c == '(' || c == ')' || c == '<';
  }

  private static boolean endsWord(char c) {
    return Character.isWhitespace(c) || c == '"' || isOperator(c);
  }

  /**
   * Whether an {@code or} at {@code i} is the operator: not glued to a letter, digit, {@code -} or {@code _}, and an item
   * follows somewhere after it (Postgres's {@code parse_or_operator}).
   */
  private static boolean isOr(String q, int i) {
    if (!q.regionMatches(true, i, "or", 0, 2)) return false;
    int after = i + 2;
    if (after >= q.length()) return false;
    char c = q.charAt(after);
    if (c == '-' || c == '_' || Character.isLetterOrDigit(c)) return false;
    for (int j = after + 1; j < q.length(); j++) {
      if (!Character.isWhitespace(q.charAt(j))) return true;
    }
    return false;
  }

  /** Whether the analyzer makes at least one token of the text: it has a letter or digit. */
  private static boolean hasToken(String text) {
    return text.codePoints().anyMatch(Character::isLetterOrDigit);
  }
}

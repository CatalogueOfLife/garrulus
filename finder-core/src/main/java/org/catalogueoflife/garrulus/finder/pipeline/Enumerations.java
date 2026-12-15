package org.catalogueoflife.garrulus.finder.pipeline;

import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * The enumeration a one-word span is an item of ("PubMed, Scopus, and Web of Science"): the item before and the item after
 * it, for the judge features {@code listedWithNonNames} and {@code listedWithNames}. Offsets are code points.
 *
 * <p>Items are separated by ",", ", and", ", or", "and", "or" or "&" ("and", "or" and "&" with whitespace on both sides).
 * An item starts with a capitalised word.
 * <ul>
 *   <li>The item after starts right after the separator and whitespace; its first word must be capitalised. It is read
 *       as that word only.</li>
 *   <li>The item before ends right before the separator; closed parentheticals at its end are skipped ("Carabus
 *       (Fabricius), Pterostichus"). Walking back from there, word by word over whitespace, it holds capitalised words
 *       ("Gondim Jr."), the lower-case {@link #CONNECTORS connector} "of" between them ("Web of Science", "Ecology of
 *       Carabus"), and at its end at most two lower-case epithets of three letters or more ("Aus bus", "S. aureus"). A word
 *       that ends in "," ";" ":" or in a dot other than an initial's ("H.", "C.Y."), a separator word, an opening bracket
 *       and any other lower-case word end the walk, so "We searched PubMed" gives PubMed and "in the river, Sousa" gives
 *       nothing. A common word that starts a sentence, written with only its first letter in capitals, is no part of the
 *       item ("However, Carabus" gives nothing, "The Web of Science, Scopus" gives Web; not "PubMed, Scopus").</li>
 * </ul>
 * {@link #items} gives every capitalised word of each item, so a caller can tell "Ecology of Carabus" (a genus in it)
 * from "Web of Science"; {@link #neighbours} gives the first word of each. There is no neighbour on a side without a
 * separator or without a capitalised word; a multi-word span has none.
 */
final class Enumerations {
  private Enumerations() {}

  /**
   * Lower-case words that join the capitalised words of one item: "of", from "Web of Science" and "Ecology of Carabus"
   * (docs/false-hits.md and the review of the list features). Grows from cases and dev documents only.
   */
  static final Set<String> CONNECTORS = Set.of("of");
  /** At most this many lower-case epithets end the item before. */
  private static final int MAX_EPITHETS = 2;
  /** How far back to look for the opening bracket of a parenthetical at the end of the item before. */
  private static final int PARENS_REACH = 200;

  /**
   * @return the {@code [start, end)} of the first word of the item before and of the item after the span, in that order;
   *     empty for a multi-word span
   */
  static List<int[]> neighbours(int[] cps, int start, int end) {
    return items(cps, start, end).stream().map(List::getFirst).toList();
  }

  /**
   * @return the item before and the item after the span, in that order, each as the {@code [start, end)} of its
   *     capitalised words in text order (the first word first; the item after has only that); empty for a multi-word span
   */
  static List<List<int[]>> items(int[] cps, int start, int end) {
    if (start < 0 || end > cps.length || start >= end) return List.of();
    for (int k = start; k < end; k++) {
      if (FeatureExtractor.isSpace(cps[k])) return List.of();
    }
    List<List<int[]>> out = new ArrayList<>(2);
    List<int[]> before = before(cps, start);
    if (!before.isEmpty()) out.add(before);
    int[] after = after(cps, end);
    if (after != null) out.add(List.of(after));
    return out;
  }

  /** The first word of the item after a separator that follows {@code end}. */
  private static int @Nullable [] after(int[] cps, int end) {
    int i = end;
    if (i < cps.length && cps[i] == ',') {
      i = skipSpace(cps, i + 1);
      int c = conjunctionEnd(cps, i);
      if (c > i && c < cps.length && FeatureExtractor.isSpace(cps[c])) i = skipSpace(cps, c);
    } else {
      int j = skipSpace(cps, i);
      if (j == i) return null;
      int c = conjunctionEnd(cps, j);
      if (c == j || c >= cps.length || !FeatureExtractor.isSpace(cps[c])) return null;
      i = skipSpace(cps, c);
    }
    if (i >= cps.length || !Character.isUpperCase(cps[i])) return null;
    return new int[] {i, wordEnd(cps, i)};
  }

  /** The capitalised words of the item before a separator that precedes {@code start}; empty if there is none. */
  private static List<int[]> before(int[] cps, int start) {
    int i = start - 1;
    int ws = 0;
    while (i >= 0 && FeatureExtractor.isSpace(cps[i])) {
      i--;
      ws++;
    }
    if (i < 0) return List.of();
    if (cps[i] == ',') {
      i--;
    } else {
      int c = conjunctionStart(cps, i);
      if (ws == 0 || c < 0) return List.of();
      i = c - 1;
      int ws2 = 0;
      while (i >= 0 && FeatureExtractor.isSpace(cps[i])) {
        i--;
        ws2++;
      }
      if (i < 0) return List.of();
      if (cps[i] == ',') i--;
      else if (ws2 == 0) return List.of();
    }
    while (i >= 0 && FeatureExtractor.isSpace(cps[i])) i--;
    // closed parentheticals at the end of the item ("Carabus (Fabricius), Pterostichus")
    while (i >= 0 && cps[i] == ')') {
      int open = openingBracket(cps, i);
      if (open < 0) return List.of();
      i = open - 1;
      while (i >= 0 && FeatureExtractor.isSpace(cps[i])) i--;
    }
    return i < 0 ? List.of() : capitalisedWordsOfItem(cps, i);
  }

  /** The "(" that the ")" at {@code close} closes, at most {@value #PARENS_REACH} code points back; -1 if there is none. */
  private static int openingBracket(int[] cps, int close) {
    int depth = 0;
    for (int k = close; k >= Math.max(0, close - PARENS_REACH); k--) {
      if (cps[k] == ')') depth++;
      else if (cps[k] == '(' && --depth == 0) return k;
    }
    return -1;
  }

  /** The capitalised words, in text order, of the item whose last code point is at {@code last}, see the class documentation. */
  private static List<int[]> capitalisedWordsOfItem(int[] cps, int last) {
    List<int[]> words = new ArrayList<>();
    int epithets = 0;
    boolean rightmost = true;
    int te = last + 1;
    while (te > 0) {
      int ts = te;
      while (ts > 0 && !FeatureExtractor.isSpace(cps[ts - 1])) ts--;
      if (!rightmost && endsItem(cps, ts, te)) break;
      int cs = ts;
      while (cs < te && FeatureExtractor.OPENERS.contains(cps[cs])) cs++;
      if (cs >= te) break;
      boolean opener = cs > ts;
      if (Character.isUpperCase(cps[cs])) {
        words.add(new int[] {cs, wordEnd(cps, cs)});
      } else if (!Character.isLowerCase(cps[cs])) {
        break;
      } else if (words.isEmpty()) {
        if (!epithet(cps, cs, te) || ++epithets > MAX_EPITHETS) break;
      } else if (!CONNECTORS.contains(new String(cps, cs, wordEnd(cps, cs) - cs))) {
        break;
      }
      if (opener) break;
      rightmost = false;
      te = ts;
      while (te > 0 && FeatureExtractor.isSpace(cps[te - 1])) te--;
    }
    java.util.Collections.reverse(words);
    // a common word capitalised for the start of a sentence is no part of the item; the next capitalised word starts it
    if (!words.isEmpty()) {
      int[] first = words.getFirst();
      String w = new String(cps, first[0], first[1] - first[0]);
      boolean plainCapital = w.codePoints().skip(1).noneMatch(Character::isUpperCase);
      if (plainCapital && FeatureExtractor.ordinaryAtSentenceStart(cps, first[0], w)) words.removeFirst();
    }
    return words;
  }

  /** The token {@code [ts, te)} left of an item's word ends the item before it. */
  private static boolean endsItem(int[] cps, int ts, int te) {
    int c = cps[te - 1];
    if (c == ',' || c == ';' || c == ':') return true;
    if (c == '.' && !initials(cps, ts, te)) return true;
    return conjunctionEnd(cps, ts) == te;
  }

  /** {@code [ts, te)} is one or more capital initials with their dots ("H.", "C.Y."). */
  private static boolean initials(int[] cps, int ts, int te) {
    if ((te - ts) % 2 != 0) return false;
    for (int k = ts; k < te; k += 2) {
      if (!Character.isUpperCase(cps[k]) || cps[k + 1] != '.') return false;
    }
    return true;
  }

  /** {@code [cs, te)} is a lower-case word of three letters or more, hyphens allowed, and no connector. */
  private static boolean epithet(int[] cps, int cs, int te) {
    if (te - cs < 3) return false;
    for (int k = cs; k < te; k++) {
      if (!Character.isLowerCase(cps[k]) && cps[k] != '-') return false;
    }
    return !CONNECTORS.contains(new String(cps, cs, te - cs));
  }

  /** The end of "and", "or" or "&" starting at {@code i} as a whole word, {@code i} if there is none. */
  private static int conjunctionEnd(int[] cps, int i) {
    if (i >= cps.length) return i;
    if (cps[i] == '&') return i + 1;
    int e = wordEnd(cps, i);
    String w = new String(cps, i, e - i);
    return w.equals("and") || w.equals("or") ? e : i;
  }

  /** The start of "and", "or" or "&" ending at {@code i}, as a whole word; -1 if there is none. */
  private static int conjunctionStart(int[] cps, int i) {
    if (cps[i] == '&') return i;
    int s = i;
    while (s > 0 && Character.isLetter(cps[s - 1])) s--;
    String w = new String(cps, s, i + 1 - s);
    return w.equals("and") || w.equals("or") ? s : -1;
  }

  private static int skipSpace(int[] cps, int i) {
    while (i < cps.length && FeatureExtractor.isSpace(cps[i])) i++;
    return i;
  }

  /** The end of the word at {@code i}: letters, digits and hyphens. */
  private static int wordEnd(int[] cps, int i) {
    while (i < cps.length && (Character.isLetterOrDigit(cps[i]) || cps[i] == '-')) i++;
    return i;
  }
}

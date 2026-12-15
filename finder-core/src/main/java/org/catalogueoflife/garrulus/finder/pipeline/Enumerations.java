package org.catalogueoflife.garrulus.finder.pipeline;

import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * The enumeration a one-word span is an item of ("PubMed, Scopus, and Web of Science"): the first word of the item before
 * and of the item after it, for the judge features {@code listedWithNonNames} and {@code listedWithNames}. Offsets are
 * code points.
 *
 * <p>Items are separated by ",", ", and", ", or", "and", "or" or "&" ("and", "or" and "&" with whitespace on both sides).
 * An item starts with a capitalised word.
 * <ul>
 *   <li>The item after starts right after the separator and whitespace; its first word must be capitalised.</li>
 *   <li>The item before ends right before the separator. Walking back from there, word by word over whitespace, it holds
 *       capitalised words ("Gondim Jr."), lower-case {@link #CONNECTORS connectors} between them ("Web of Science"), and
 *       at its end at most two lower-case epithets of three letters or more ("Aus bus", "S. aureus"). Its first word is the
 *       capitalised word furthest back. A word that ends in "," ";" ":" or in a dot other than an initial's ("H.", "C.Y."),
 *       a separator word, an opening bracket and any other lower-case word end the walk, so "We searched PubMed" gives
 *       PubMed and "in the river, Sousa" gives nothing. A common word that starts a sentence, written with only its first
 *       letter in capitals, starts no item ("However, Carabus"; not "PubMed, Scopus").</li>
 * </ul>
 * There is no neighbour on a side without a separator or without the capitalised word; a multi-word span has none.
 */
final class Enumerations {
  private Enumerations() {}

  /** Lower-case words that join the capitalised words of one item ("Web of Science", "Instituto de Biologia"). */
  static final Set<String> CONNECTORS = Set.of("of", "the", "for", "de", "du", "des", "la", "le", "van", "von", "der", "den",
      "da", "di", "del", "y");
  /** At most this many lower-case epithets end the item before. */
  private static final int MAX_EPITHETS = 2;

  /**
   * @return the {@code [start, end)} of the first word of the item before and of the item after the span, in that order;
   *     empty for a multi-word span
   */
  static List<int[]> neighbours(int[] cps, int start, int end) {
    if (start < 0 || end > cps.length || start >= end) return List.of();
    for (int k = start; k < end; k++) {
      if (FeatureExtractor.isSpace(cps[k])) return List.of();
    }
    List<int[]> out = new ArrayList<>(2);
    int[] before = before(cps, start);
    if (before != null) out.add(before);
    int[] after = after(cps, end);
    if (after != null) out.add(after);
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

  /** The first word of the item before a separator that precedes {@code start}. */
  private static int @Nullable [] before(int[] cps, int start) {
    int i = start - 1;
    int ws = 0;
    while (i >= 0 && FeatureExtractor.isSpace(cps[i])) {
      i--;
      ws++;
    }
    if (i < 0) return null;
    if (cps[i] == ',') {
      i--;
    } else {
      int c = conjunctionStart(cps, i);
      if (ws == 0 || c < 0) return null;
      i = c - 1;
      int ws2 = 0;
      while (i >= 0 && FeatureExtractor.isSpace(cps[i])) {
        i--;
        ws2++;
      }
      if (i < 0) return null;
      if (cps[i] == ',') i--;
      else if (ws2 == 0) return null;
    }
    while (i >= 0 && FeatureExtractor.isSpace(cps[i])) i--;
    return i < 0 ? null : firstWordOfItem(cps, i);
  }

  /** The first word of the item whose last code point is at {@code last}, see the class documentation. */
  private static int @Nullable [] firstWordOfItem(int[] cps, int last) {
    int[] first = null;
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
        first = new int[] {cs, wordEnd(cps, cs)};
      } else if (!Character.isLowerCase(cps[cs])) {
        break;
      } else if (first == null) {
        if (!epithet(cps, cs, te) || ++epithets > MAX_EPITHETS) break;
      } else if (!CONNECTORS.contains(new String(cps, cs, wordEnd(cps, cs) - cs))) {
        break;
      }
      if (opener) break;
      rightmost = false;
      te = ts;
      while (te > 0 && FeatureExtractor.isSpace(cps[te - 1])) te--;
    }
    if (first == null) return null;
    String w = new String(cps, first[0], first[1] - first[0]);
    boolean plainCapital = w.codePoints().skip(1).noneMatch(Character::isUpperCase);
    if (plainCapital && FeatureExtractor.ordinaryAtSentenceStart(cps, first[0], w)) return null;
    return first;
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

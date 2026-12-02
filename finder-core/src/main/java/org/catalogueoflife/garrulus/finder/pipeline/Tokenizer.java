package org.catalogueoflife.garrulus.finder.pipeline;

import org.catalogueoflife.garrulus.finder.doc.Dehyphenator;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Predicate;

/**
 * Splits block text into word tokens. Tokens are runs of letters, apostrophes and inner hyphens. A trailing dot is
 * attached to capitalised tokens of 1 to 3 letters (abbreviations such as "C." or "Ch."). All offsets are code points.
 */
public final class Tokenizer {
  private Tokenizer() {}

  /** @param start code-point start, @param end code-point end (exclusive), @param text the token text, including a trailing dot. */
  public record Token(int start, int end, String text) {}

  public static List<Token> tokens(String blockText) {
    return tokens(blockText.codePoints().toArray());
  }

  /**
   * {@link #tokens(int[])} with the words a kept line-break hyphen splits repaired for dictionary lookups: "Glyptostroboxy‐lon"
   * (hyphen U+2010 or U+2011, which split tokens, or a plain one, which does not) is one token with the text
   * "Glyptostroboxylon" when only the joined word is known, and "bursa‐pastoris" one token "bursa-pastoris" when the
   * word is known with its hyphen ({@link Dehyphenator#joinInName} decides which words a line break can leave). Offsets
   * stay those of the word as written, so a span covers it verbatim. Every other word is tokenised as without the
   * dictionary ("Sequoia‐Typus", "species‐level", "Ta-li").
   *
   * @param isKnownWord tested with lower case words (as {@code ColDictionary.isKnownWord})
   */
  static List<Token> tokens(int[] cps, Predicate<String> isKnownWord) {
    List<Token> base = tokens(cps);
    List<Token> out = new ArrayList<>(base.size());
    int i = 0;
    while (i < base.size()) {
      // the longest run of tokens joined by a single typographic hyphen, each next part in lower case
      int j = i;
      while (j + 1 < base.size() && typographicBreak(cps, base.get(j), base.get(j + 1))) j++;
      int k = j;
      Token repaired = null;
      while (k >= i && (repaired = repaired(cps, base.get(i).start(), base.get(k).end(), isKnownWord)) == null) k--;
      if (repaired == null) {
        out.add(base.get(i));
        i++;
      } else {
        out.add(repaired);
        i = k + 1;
      }
    }
    return out;
  }

  private static boolean typographicBreak(int[] cps, Token a, Token b) {
    return b.start() == a.end() + 1 && (cps[a.end()] == '‐' || cps[a.end()] == '‑')
        && Character.isLowerCase(cps[b.start()]) && !a.text().endsWith(".");
  }

  /** The written word start..end as one known token (joined or with a plain hyphen), or null. */
  private static @Nullable Token repaired(int[] cps, int start, int end, Predicate<String> isKnownWord) {
    String written = new String(cps, start, end - start);
    if (written.endsWith(".") || written.chars().noneMatch(c -> c == '-' || c == '‐' || c == '‑')) return null;
    String word = Dehyphenator.joinInName(written, isKnownWord);
    return word.indexOf('-') < 0 || isKnownWord.test(word.toLowerCase(Locale.ROOT)) ? new Token(start, end, word) : null;
  }

  static List<Token> tokens(int[] cps) {
    List<Token> out = new ArrayList<>();
    int n = cps.length;
    int i = 0;
    while (i < n) {
      if (!Character.isLetter(cps[i])) {
        i++;
        continue;
      }
      int s = i;
      int letters = 0;
      while (i < n) {
        int c = cps[i];
        if (Character.isLetter(c)) {
          letters++;
          i++;
        } else if ((c == '\'' || c == '’') && i + 1 < n && Character.isLetter(cps[i + 1])) {
          i++;
        } else if (c == '-' && i + 1 < n && Character.isLetter(cps[i + 1])) {
          i++;
        } else {
          break;
        }
      }
      int e = i;
      if (letters <= 3 && Character.isUpperCase(cps[s]) && e == s + letters && i < n && cps[i] == '.') {
        e = ++i;
      }
      out.add(new Token(s, e, new String(cps, s, e - s)));
    }
    return out;
  }
}

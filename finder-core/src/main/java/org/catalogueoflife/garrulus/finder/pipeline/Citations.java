package org.catalogueoflife.garrulus.finder.pipeline;

import java.util.regex.Pattern;

/**
 * Whether a word stands in a literature citation: what follows it is "et al.", {@code &}, an author-style comma (before
 * a year, an initial or a further author followed by {@code &}, "et al." or a year) or a year. "Sander 1985", "Meigen,
 * 1818" and "Hyde et al." are citations; a genus followed by its authorship ("Pilumnus Leach, 1816") is not, since an
 * author name comes first there.
 */
final class Citations {
  private Citations() {}

  /** A year 1500-2099 that is not part of a longer number. */
  static final String YEAR = "(?:1[5-9]|20)\\d{2}(?!\\d)";
  static final Pattern CITATION = Pattern.compile("\\s*(?:et\\s*al\\b|&|,\\s*(?:\\(?" + YEAR + "|\\p{Lu}\\.|\\p{Lu}[\\p{L}'’-]+"
      + "\\s*(?:&|et\\s*al\\b|,?\\s*\\(?" + YEAR + "))|\\(?" + YEAR + ")");
  static final int LOOKAHEAD = 40;

  /** A citation follows code point {@code end} of the text. */
  static boolean citationFollows(int[] cps, int end) {
    if (end < 0 || end >= cps.length) return false;
    String after = new String(cps, end, Math.min(cps.length, end + LOOKAHEAD) - end);
    return CITATION.matcher(after).lookingAt();
  }
}

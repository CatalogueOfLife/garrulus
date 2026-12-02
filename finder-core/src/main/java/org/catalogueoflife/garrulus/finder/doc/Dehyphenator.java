package org.catalogueoflife.garrulus.finder.doc;

import java.util.Locale;
import java.util.function.Predicate;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Repairs words split across lines by a hyphen, guided by a dictionary: in block text where the line break survives
 * ({@link #join}), and in a name whose text kept only the hyphen ({@link #joinInName}).
 */
public final class Dehyphenator {
  private static final Pattern BREAK = Pattern.compile("(\\p{L}+)-\\s*\\n\\s*(\\p{Ll}+)");
  private static final Pattern HYPHENATED = Pattern.compile("\\p{L}+(?:-\\p{Ll}+)+");
  /** What a line break leaves: one hyphen, at least 2 letters before it and 3 after (TeX's hyphenation minimums). */
  private static final Pattern LINE_BREAK_WORD = Pattern.compile("\\p{L}{2,}-\\p{Ll}{3,}");

  private Dehyphenator() {}

  /**
   * "Pterosti-\nchus" becomes "Pterostichus" if {@code isKnownWord} accepts the lower case joined word, otherwise the
   * hyphen is kept as a real one ("north-east") and only the line break is removed.
   */
  public static String join(String text, Predicate<String> isKnownWord) {
    Matcher m = BREAK.matcher(text);
    StringBuilder sb = new StringBuilder();
    while (m.find()) {
      String joined = m.group(1) + m.group(2);
      String rep = isKnownWord.test(joined.toLowerCase()) ? joined : m.group(1) + "-" + m.group(2);
      m.appendReplacement(sb, Matcher.quoteReplacement(rep));
    }
    m.appendTail(sb);
    return sb.toString();
  }

  /**
   * The name with a hyphen inside a word removed when the word is known only without it: "Glyptostroboxy\u2010lon
   * tenerum", the hyphen of a line break kept in an abstract, becomes "Glyptostroboxylon tenerum". Only a word a line
   * break can leave is joined: one hyphen, at least 2 letters before it and 3 after, so romanised place names ("Ta-li",
   * "Ba-na") stay. A word known with its hyphen ("bursa-pastoris") keeps it, as does one whose joined form is unknown or
   * whose part after the hyphen is capitalised. The typographic hyphens U+2010 and U+2011 become a plain hyphen. Meant
   * for the name only: the span and its verbatim text stay as written.
   *
   * @param isKnownWord tested with lower case words, with and without the hyphens
   */
  public static String joinInName(String name, Predicate<String> isKnownWord) {
    String plain = name.replace('\u2010', '-').replace('\u2011', '-');
    if (plain.indexOf('-') < 0) return plain;
    Matcher m = HYPHENATED.matcher(plain);
    StringBuilder sb = new StringBuilder();
    while (m.find()) {
      String word = m.group();
      String joined = word.replace("-", "");
      boolean join = LINE_BREAK_WORD.matcher(word).matches() && !isKnownWord.test(word.toLowerCase(Locale.ROOT))
          && isKnownWord.test(joined.toLowerCase(Locale.ROOT));
      m.appendReplacement(sb, Matcher.quoteReplacement(join ? joined : word));
    }
    m.appendTail(sb);
    return sb.toString();
  }
}

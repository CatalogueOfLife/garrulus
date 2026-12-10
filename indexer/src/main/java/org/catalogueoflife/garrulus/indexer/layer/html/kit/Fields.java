package org.catalogueoflife.garrulus.indexer.layer.html.kit;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.jspecify.annotations.Nullable;

/** Small parsers for the fields journal pages write as free text. */
public final class Fields {

  private static final Pattern SPACE = Pattern.compile("[\\s\\u00a0]+");
  /** {@code &}, {@code ;} and the lower-case words for "and" (an upper-case Y is an initial). */
  private static final Pattern MAIN_SEPARATOR = Pattern.compile("\\s*(?:&|;)\\s*|\\s+(?:and|und|y|et)\\s+");
  /** One or more initials, each a letter and a dot: N.L., N. L., J.-P., or a lone letter. */
  private static final Pattern INITIALS = Pattern.compile("(?:\\p{Lu}\\.\\s*-?\\s*)+|\\p{Lu}");
  private static final Pattern RANGE = Pattern.compile("(\\d+[A-Za-z]?)\\s*[-\\u2010-\\u2015\\u2212]\\s*(\\d+[A-Za-z]?)");
  private static final Pattern SINGLE = Pattern.compile("(?i)^\\s*(?:pp?\\.?|pages?)?\\s*(\\d+)\\s*$");

  private Fields() {}

  /**
   * Author names out of a byline, verbatim (capitals kept). Separators: {@code &}, {@code ;}, " and ", " und ",
   * " y ", " et " and commas, except a comma followed only by initials, which belongs to a "Surname, N.L." name.
   */
  public static List<String> authors(@Nullable String s) {
    List<String> out = new ArrayList<>();
    if (s == null) {
      return out;
    }
    for (String part : MAIN_SEPARATOR.split(SPACE.matcher(s).replaceAll(" ").strip())) {
      String previous = null;
      for (String token : part.split(",")) {
        String t = token.strip();
        if (t.isEmpty()) {
          continue;
        }
        if (previous != null && INITIALS.matcher(t).matches()) {
          out.set(out.size() - 1, previous + ", " + t);
          previous = null; // initials attach once
        } else {
          out.add(t);
          previous = t;
        }
      }
    }
    return out;
  }

  /** A page range as {@code 1-19} (any dash or minus) or a single page as {@code 7}; null when there is none. */
  public static @Nullable String pages(@Nullable String s) {
    if (s == null) {
      return null;
    }
    Matcher r = RANGE.matcher(s);
    if (r.find()) {
      return r.group(1) + "-" + r.group(2);
    }
    Matcher one = SINGLE.matcher(s);
    return one.matches() ? one.group(1) : null;
  }
}

package org.catalogueoflife.garrulus.indexer.layer.html.kit;

import java.text.Normalizer;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.jspecify.annotations.Nullable;

/** Finds the first date in free text, as complete as the text is: ISO, day-month-year and month-year forms. */
public final class Dates {

  private static final Map<String, Integer> MONTHS = new HashMap<>();

  static {
    // accents are stripped from the text before matching, so the names are written without them
    add(1, "january", "jan", "januar", "enero", "ene", "janvier", "janv");
    add(2, "february", "feb", "februar", "febrero", "fevrier", "fevr");
    add(3, "march", "mar", "marz", "maerz", "mrz", "marzo", "mars");
    add(4, "april", "apr", "abril", "avril", "avr");
    add(5, "may", "mai", "mayo");
    add(6, "june", "jun", "juni", "junio", "juin");
    add(7, "july", "jul", "juli", "julio", "juillet", "juil");
    add(8, "august", "aug", "agosto", "ago", "aout");
    add(9, "september", "sep", "sept", "septiembre", "setiembre", "septembre");
    add(10, "october", "oct", "oktober", "okt", "octubre", "octobre");
    add(11, "november", "nov", "noviembre", "novembre");
    add(12, "december", "dec", "dezember", "dez", "diciembre", "dic", "decembre");
  }

  private static void add(int month, String... names) {
    for (String n : names) {
      MONTHS.put(n, month);
    }
  }

  private static final String YEAR = "(1[6-9]\\d\\d|20\\d\\d)";
  private static final String MONTH = "(?<![a-z])("
      + MONTHS.keySet().stream().sorted(Comparator.comparingInt(String::length).reversed().thenComparing(Comparator.naturalOrder()))
          .collect(Collectors.joining("|"))
      + ")(?![a-z])";
  private static final String DAY = "(\\d{1,2})";
  private static final String DAY_SUFFIX = "(?:st|nd|rd|th|\\.)?";
  private static final int FLAGS = Pattern.CASE_INSENSITIVE;

  /** Pattern, then which group holds the year, month and day (0 = none); more specific forms first. */
  private record Form(Pattern p, int year, int month, int day, boolean monthName) {}

  private static final List<Form> FORMS = List.of(
      new Form(Pattern.compile("(?<!\\d)" + YEAR + "[-/.](\\d{1,2})[-/.](\\d{1,2})(?!\\d)", FLAGS), 1, 2, 3, false),
      new Form(Pattern.compile("(?<!\\d)" + DAY + DAY_SUFFIX + " ?(?:de )? ?" + MONTH + "\\.? ?,? ?(?:de )? ?" + YEAR + "(?!\\d)", FLAGS),
          3, 2, 1, true),
      new Form(Pattern.compile("(?<!\\d)" + YEAR + " " + MONTH + "\\.? " + DAY + "(?!\\d)", FLAGS), 1, 2, 3, true),
      new Form(Pattern.compile(MONTH + "\\.? " + DAY + "(?:st|nd|rd|th)?,? " + YEAR + "(?!\\d)", FLAGS), 3, 1, 2, true),
      new Form(Pattern.compile(MONTH + "\\.?,? " + YEAR + "(?!\\d)", FLAGS), 2, 1, 0, true),
      new Form(Pattern.compile("(?<!\\d)" + YEAR + "(?!\\d)"), 1, 0, 0, false));

  private Dates() {}

  /** The first date in the text (the form that starts earliest; at one position the more specific form), or null. */
  public static @Nullable PartialDate parse(@Nullable String text) {
    if (text == null || text.isBlank()) {
      return null;
    }
    String t = Normalizer.normalize(text, Normalizer.Form.NFD).replaceAll("\\p{M}+", "")
        .replaceAll("[\\s\\u00a0\\u2007\\u202f]+", " ");
    int bestStart = Integer.MAX_VALUE;
    PartialDate best = null;
    for (Form f : FORMS) {
      Matcher m = f.p.matcher(t);
      while (m.find()) {
        PartialDate d = toDate(m, f);
        if (d != null) {
          if (m.start() < bestStart) {
            bestStart = m.start();
            best = d;
          }
          break;
        }
      }
    }
    return best;
  }

  private static @Nullable PartialDate toDate(Matcher m, Form f) {
    int year = Integer.parseInt(m.group(f.year));
    Integer month = null;
    Integer day = null;
    if (f.month > 0) {
      month = f.monthName ? MONTHS.get(m.group(f.month).toLowerCase(java.util.Locale.ROOT)) : Integer.valueOf(m.group(f.month));
      if (month == null || month < 1 || month > 12) {
        return null;
      }
    }
    if (f.day > 0) {
      day = Integer.valueOf(m.group(f.day));
      if (day < 1 || day > 31) {
        return null;
      }
    }
    return new PartialDate(year, month, day);
  }
}

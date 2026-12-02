package org.catalogueoflife.garrulus.indexer.lang;

import com.github.pemistahl.lingua.api.Language;
import com.github.pemistahl.lingua.api.LanguageDetectorBuilder;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Locale;
import java.util.Map;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;
import org.catalogueoflife.garrulus.store.lang.LanguageCodes;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Component;

/**
 * Offline language detection with Lingua over 40 languages. The models are built on first use, once. Low-accuracy
 * mode (the default) uses a fraction of the memory of high-accuracy mode; {@code garrulus.language.high-accuracy}
 * switches it (it did not separate taxonomic titles better, measured 2026-12-01). The scientific names found in a
 * title are masked before it is read ({@link #detectTitle(String, List)}): in a taxonomic title they are a large share
 * and make Lingua guess Spanish, Romanian or Italian for an English title. A body is read paragraph by paragraph
 * ({@link #detectBody}), so a translated summary at its top does not decide the language of the article.
 */
@Component
public class LanguageDetector {

  /**
   * {@code lang} is an ISO 639-1 code, null when nothing was detected. {@code confidence} is Lingua's top value, which
   * is max-normalised (about 1.0 whatever the text); {@code margin} is the top value minus the second best, the
   * measure that says how clear the call is.
   */
  public record Detection(@Nullable String lang, float confidence, float margin) {}

  /**
   * A found name in a title: code point offsets, end exclusive (as {@code Mention} and the stored mentions carry them),
   * and its verbatim text, which must equal the title's text there for the span to be masked.
   */
  public record Span(int start, int end, String verbatim) {}

  /** Letters of a body {@link #detectBody} reads at most. */
  static final int BODY_LETTERS = 20_000;

  private static final Language[] LANGUAGES = {
      Language.ENGLISH, Language.CHINESE, Language.JAPANESE, Language.KOREAN, Language.RUSSIAN, Language.UKRAINIAN,
      Language.BULGARIAN, Language.SERBIAN, Language.SPANISH, Language.PORTUGUESE, Language.FRENCH, Language.GERMAN,
      Language.ITALIAN, Language.DUTCH, Language.POLISH, Language.CZECH, Language.SLOVAK, Language.HUNGARIAN,
      Language.ROMANIAN, Language.CROATIAN, Language.SLOVENE, Language.TURKISH, Language.PERSIAN, Language.ARABIC,
      Language.HEBREW, Language.GREEK, Language.THAI, Language.VIETNAMESE, Language.INDONESIAN, Language.MALAY,
      Language.HINDI, Language.BENGALI, Language.TAMIL, Language.SWEDISH, Language.BOKMAL, Language.DANISH,
      Language.FINNISH, Language.ESTONIAN, Language.LITHUANIAN, Language.CATALAN};

  private static final Set<String> SUPPORTED = new HashSet<>();

  static {
    for (Language l : LANGUAGES) SUPPORTED.add(code(l));
  }

  /** Whether the detector can tell this (normalised) language: the 40 it is built over. */
  public static boolean supports(@Nullable String code) {
    return code != null && SUPPORTED.contains(code);
  }

  /** The codes of the 40 languages, in the form {@link LanguageCodes#normalise} gives. */
  static Set<String> supportedCodes() {
    return Set.copyOf(SUPPORTED);
  }

  private static final Pattern MARKUP = Pattern.compile("<[^>]*>");
  private static final Pattern SPACES = Pattern.compile("\\s+");
  private static final int MIN_SCRIPT_LETTERS = 8;

  private final LanguageProperties props;
  private volatile com.github.pemistahl.lingua.api.LanguageDetector lingua;

  public LanguageDetector(LanguageProperties props) {
    this.props = props;
  }

  private com.github.pemistahl.lingua.api.LanguageDetector lingua() {
    var l = lingua;
    if (l == null) {
      synchronized (this) {
        l = lingua;
        if (l == null) {
          LanguageDetectorBuilder b = LanguageDetectorBuilder.fromLanguages(LANGUAGES);
          if (!props.highAccuracy()) b = b.withLowAccuracyMode();
          lingua = l = b.build();
        }
      }
    }
    return l;
  }

  /** The most likely language of the text as it is, without any length or margin threshold; null language when blank. */
  public Detection detect(@Nullable String text) {
    return scored(text).detection();
  }

  private record Scored(Detection detection, float margin) {}

  private Scored scored(@Nullable String text) {
    String t = clean(text);
    Detection none = new Detection(null, 0f, 0f);
    if (t.isEmpty()) return new Scored(none, 0f);
    Map<Language, Double> values = lingua().computeLanguageConfidenceValues(t);
    var it = values.entrySet().iterator();
    if (!it.hasNext()) return new Scored(none, 0f);
    var top = it.next();
    if (top.getValue() <= 0) return new Scored(none, 0f);
    double second = it.hasNext() ? it.next().getValue() : 0;
    float margin = (float) (top.getValue() - second);
    return new Scored(new Detection(code(top.getKey()), top.getValue().floatValue(), margin), margin);
  }

  /** A detection that is confident and clearly ahead of the second best, else null. */
  private @Nullable Detection decided(@Nullable String text) {
    Scored s = scored(text);
    Detection d = s.detection();
    return d.lang() != null && d.confidence() >= props.minConfidence() && s.margin() >= props.minMargin() ? d : null;
  }

  /** {@link #detect} of an abstract or body, null when it has fewer than {@code min-text-letters} letters. */
  public @Nullable Detection detectText(@Nullable String text) {
    String t = clean(text);
    if (letters(t) < props.minTextLetters()) return null;
    return decided(t);
  }

  /**
   * The language of a title and abstract: parallel texts are removed from the abstract first (exact paragraph
   * matches); the title decides when it is long enough and confident, else the abstract does; else null.
   */
  public @Nullable Detection titleAndAbstract(@Nullable String title, @Nullable String abstractText,
      List<String> parallelTexts) {
    Detection d = detectTitle(title);
    return d != null ? d : detectAbstract(abstractText, parallelTexts);
  }

  /** The language of a title when it is long enough and the call is clear, else null. */
  public @Nullable Detection detectTitle(@Nullable String title) {
    return detectTitle(title, List.of());
  }

  /** As {@link #detectTitle(String)}, with the found names of the title masked first ({@link #mask}). */
  public @Nullable Detection detectTitle(@Nullable String title, List<Span> names) {
    String t = clean(title == null ? null : mask(title, names));
    return titleQualifies(t) ? decided(t) : null;
  }

  /**
   * The title with the code points of each name span replaced by spaces. A span is masked only when the title's text
   * at its offsets is its verbatim (a title cleaned or changed since it was named keeps its words); each span is
   * checked against the title as given, so overlapping spans are fine.
   */
  static String mask(String title, List<Span> names) {
    if (names.isEmpty()) return title;
    int[] cps = title.codePoints().toArray();
    int[] out = cps.clone();
    boolean masked = false;
    for (Span s : names) {
      if (s.start() < 0 || s.end() > cps.length || s.start() >= s.end()) continue;
      if (!new String(cps, s.start(), s.end() - s.start()).equals(s.verbatim())) continue;
      for (int i = s.start(); i < s.end(); i++) out[i] = ' ';
      masked = true;
    }
    return masked ? new String(out, 0, out.length) : title;
  }

  /**
   * The language of a body from its paragraphs, in order, up to {@link #BODY_LETTERS} letters: each paragraph with at
   * least {@code min-text-letters} letters and a clear detection counts its letters for its language (others count for
   * nothing). The language with most letters wins; {@code confidence} is its share of the counted letters,
   * {@code margin} its share minus the second's. Null when no paragraph counted. A translated summary at the top of an
   * English article (Wiley's Japanese 要旨) is then a small share, where one detection over the concatenated text
   * called the article Japanese.
   */
  public @Nullable Detection detectBody(List<String> paragraphs) {
    Map<String, Integer> byLang = new HashMap<>();
    int read = 0;
    int counted = 0;
    for (String p : paragraphs) {
      if (read >= BODY_LETTERS) break;
      String t = clean(p);
      int n = letters(t);
      read += n;
      if (n < props.minTextLetters()) continue;
      Detection d = decided(t);
      if (d == null) continue;
      byLang.merge(d.lang(), n, Integer::sum);
      counted += n;
    }
    if (counted == 0) return null;
    List<Map.Entry<String, Integer>> ranked = new ArrayList<>(byLang.entrySet());
    ranked.sort(Map.Entry.<String, Integer>comparingByValue(Comparator.reverseOrder()));
    float share = ranked.get(0).getValue() / (float) counted;
    float second = ranked.size() > 1 ? ranked.get(1).getValue() / (float) counted : 0f;
    return new Detection(ranked.get(0).getKey(), share, share - second);
  }

  /** The language of an abstract after its parallel texts were removed ({@link #detectText}), null when unclear. */
  public @Nullable Detection detectAbstract(@Nullable String abstractText, List<String> parallelTexts) {
    return detectText(withoutParallels(abstractText, parallelTexts));
  }

  private boolean titleQualifies(String t) {
    if (t.isEmpty()) return false;
    if (scriptLetters(t) >= MIN_SCRIPT_LETTERS) return true;
    return countedWords(t) >= props.minTitleWords();
  }

  /**
   * The words of a title that say something about its language: not numbers, not binomial-shaped (a Capitalised word
   * followed by a lowercase one), not the author and year that follow a binomial ("Linnaeus", "L.", "Smith, 2001").
   */
  static int countedWords(String title) {
    // the first token, a capital followed by a lowercase word, is a binomial only if nothing but name parts follows
    // ("Carabus auratus Linnaeus, 1761"); in "Las aves de Chile" it is an ordinary sentence start
    return countedWords(title, true) == 0 ? 0 : countedWords(title, false);
  }

  private static int countedWords(String title, boolean firstMayBeBinomial) {
    String[] raw = SPACES.split(title);
    String[] w = new String[raw.length];
    for (int i = 0; i < raw.length; i++) w[i] = raw[i].replaceAll("^[^\\p{L}\\p{N}]+|[^\\p{L}\\p{N}.]+$", "");
    int n = 0;
    boolean nameRun = false;
    for (int i = 0; i < w.length; i++) {
      String x = w[i];
      if (x.isEmpty() || hasDigit(x)) continue;
      if (x.endsWith(".") && letters(x) <= 3) continue; // "L.", "Sp."
      if (capitalised(x)) {
        if ((i > 0 || firstMayBeBinomial) && i + 1 < w.length && lower(w[i + 1])) {
          nameRun = true;
          i++;
          continue;
        }
        if (nameRun || (i + 1 < w.length && hasDigit(w[i + 1]))) continue; // author, "Smith, 2001"
      }
      nameRun = false;
      n++;
    }
    return n;
  }

  private static boolean hasDigit(String s) {
    return s.chars().anyMatch(Character::isDigit);
  }

  private static boolean capitalised(String s) {
    return letters(s) >= 2 && Character.isUpperCase(s.codePointAt(0));
  }

  private static boolean lower(String s) {
    return letters(s) >= 3 && Character.isLowerCase(s.codePointAt(0));
  }

  private static String withoutParallels(@Nullable String abstractText, List<String> parallels) {
    if (abstractText == null || abstractText.isBlank()) return "";
    if (parallels.isEmpty()) return abstractText;
    Set<String> drop = new HashSet<>();
    for (String p : parallels) {
      String n = normalise(p);
      if (!n.isEmpty()) drop.add(n);
      for (String para : p.split("\\R+")) {
        n = normalise(para);
        if (!n.isEmpty()) drop.add(n);
      }
    }
    List<String> kept = new ArrayList<>();
    for (String para : abstractText.split("\\R+")) {
      if (!drop.contains(normalise(para))) kept.add(para);
    }
    return String.join("\n", kept);
  }

  private static String normalise(String s) {
    return SPACES.matcher(MARKUP.matcher(s).replaceAll(" ")).replaceAll(" ").strip().toLowerCase(Locale.ROOT);
  }

  private static String clean(@Nullable String s) {
    if (s == null) return "";
    return SPACES.matcher(MARKUP.matcher(s).replaceAll(" ")).replaceAll(" ").strip();
  }

  private static int letters(String s) {
    int n = 0;
    for (int i = 0; i < s.length(); ) {
      int cp = s.codePointAt(i);
      if (Character.isLetter(cp)) n++;
      i += Character.charCount(cp);
    }
    return n;
  }

  /** Letters of a script written without word spaces: Han, Hiragana, Katakana, Hangul, Thai. */
  private static int scriptLetters(String s) {
    int n = 0;
    for (int i = 0; i < s.length(); ) {
      int cp = s.codePointAt(i);
      if (Character.isLetter(cp)) {
        Character.UnicodeScript sc = Character.UnicodeScript.of(cp);
        if (sc == Character.UnicodeScript.HAN || sc == Character.UnicodeScript.HIRAGANA
            || sc == Character.UnicodeScript.KATAKANA || sc == Character.UnicodeScript.HANGUL
            || sc == Character.UnicodeScript.THAI) n++;
      }
      i += Character.charCount(cp);
    }
    return n;
  }

  /** The language's code in the one form of {@link LanguageCodes} (Bokmål is {@code no}, as Nynorsk would be). */
  private static String code(Language l) {
    String iso = l.getIsoCode639_1().toString().toLowerCase(Locale.ROOT);
    String c = LanguageCodes.normalise(iso);
    return c != null ? c : iso;
  }
}

package org.catalogueoflife.garrulus.finder.pipeline;

import org.catalogueoflife.garrulus.finder.api.ActPatterns;

import org.catalogueoflife.garrulus.finder.api.ActType;
import org.catalogueoflife.garrulus.finder.api.Block;
import org.catalogueoflife.garrulus.finder.api.Style;
import org.catalogueoflife.garrulus.finder.api.StyleSpan;
import org.catalogueoflife.garrulus.finder.dict.ColDictionary;
import org.catalogueoflife.garrulus.finder.dict.CommonWords;
import org.catalogueoflife.garrulus.finder.pipeline.Tokenizer.Token;
import org.gbif.nameparser.api.NomCode;
import org.gbif.nameparser.api.Rank;
import org.jspecify.annotations.Nullable;

import java.util.BitSet;
import java.util.List;
import java.util.Set;
import java.util.function.BiPredicate;
import java.util.function.IntPredicate;
import java.util.function.Predicate;
import java.util.regex.Pattern;

/** Shared shape rules for the generators that follow a name over several tokens. */
final class NameShape {
  private NameShape() {}

  static final Set<String> RANK_MARKERS = Set.of("subsp", "ssp", "var", "f", "forma", "fo", "subvar", "subf", "nothosubsp",
      "nothovar");

  /** Qualifiers that may stand between the genus and the specific epithet ("Trimeresurus cf. stejnegeri"). */
  static final Set<String> QUALIFIERS = Set.of("cf", "aff", "nr", "gr");

  /** Rank words of an infrageneric name after the genus ("Lepiota sect. Lepiota"), lower case and without their dot. */
  static final Set<String> INFRAGENERIC_MARKERS = Set.of("sect", "subsect", "ser", "subser", "section", "sectio", "series",
      "subg", "subgen", "subgenus");

  /** The infrageneric rank words that are whole words: a dot after them ends a sentence ("the Pinus section. The"). */
  private static final Set<String> WRITTEN_OUT = Set.of("section", "sectio", "series", "subgenus");

  /** Function words that must never count as an epithet, although a permissive dictionary may know them. */
  static final Set<String> STOP = Set.of("and", "the", "of", "in", "on", "for", "with", "from", "by", "to", "is", "are", "was",
      "as", "at", "or", "et", "der", "die", "das", "und", "von", "de", "la", "le", "les", "du", "des", "el", "los", "las", "en",
      "un", "una", "une", "ein", "eine", "mit", "bei", "sp", "spp", "cf", "aff", "nov", "not", "also", "see",
      "that", "this", "but", "were", "has", "had", "have", "can", "may", "will", "would", "should", "could", "be", "been",
      "which", "who", "when", "where", "than", "then", "these", "those", "its", "their", "into", "over", "under", "between",
      "after", "before", "if", "so", "no", "all", "some", "both", "each", "other", "sensu", "group", "complex", "species",
      // English participles that COL also has as epithets, seen extending names on Pensoft dev ("Arecophila based")
      "based", "described", "known",
      // the only COL epithets "gen" and "spec" are placeholders; as words they abbreviate genus and species
      "gen", "spec");

  private static final class English {
    static final CommonWords WORDS = CommonWords.load(Set.of("en"));
  }

  /** The English common word list, for the bare infraspecific rule. */
  static CommonWords english() {
    return English.WORDS;
  }

  /**
   * The end of a name run that starts at token {@code first}.
   *
   * @param infrageneric the run is a genus, an infrageneric rank word and the infrageneric name ("Lepiota sect. Lepiota")
   * @param qualifier a qualifier stands between the genus and the specific epithet ("Trimeresurus cf. stejnegeri")
   * @param hybrid a hybrid sign stands before the specific epithet ("Salix × fragilis", "Salix x fragilis")
   */
  record Run(int lastToken, int endCp, boolean subgenus, int epithets, int firstEpithetToken, boolean infrageneric,
             boolean qualifier, boolean hybrid) {
    Run(int lastToken, int endCp, boolean subgenus, int epithets, int firstEpithetToken) {
      this(lastToken, endCp, subgenus, epithets, firstEpithetToken, false, false, false);
    }
  }

  /**
   * What may continue a name.
   *
   * @param epithet which lower-case words count as bare epithets; the one after a rank marker is always taken
   * @param bareInfraspecific which tokens of at least three letters may be a second bare epithet (no rank marker before
   *                          it), e.g. only COL epithets, so that "Aphrodes bicincta nymph" stays a binomial
   * @param subgenus which capitalised words in parentheses count as a subgenus, see {@link #subgenusRule}
   * @param markerAt whether a nomenclatural act marker ("gen. nov.", "comb. n.") starts at a code-point offset of the
   *                 token array; a token there is never an epithet, whatever the dictionary says
   * @param newInfraspecificAfter whether, after whitespace, an SSP_NOV or VAR_NOV marker follows the token that ends at an
   *                              offset (the generator looks in its whole text, also past the italics): that bare word is
   *                              the new subspecies or variety and is kept whatever {@code bareInfraspecific} says
   * @param speciesEpithet whether a word that passes {@code epithet} may be the specific epithet after the genus (the text
   *                       of the run's first token), see {@link SpeciesEpithetRule}; the run ends before one it rejects
   */
  record Rules(Predicate<String> epithet, Predicate<Token> bareInfraspecific, Predicate<String> subgenus, IntPredicate markerAt,
               IntPredicate newInfraspecificAfter, BiPredicate<String, Token> speciesEpithet) {}

  /** A {@link Rules#speciesEpithet()} that takes every word: italics, publisher markup and the rule switched off. */
  static final BiPredicate<String, Token> ANY_SPECIES_EPITHET = (genus, epithet) -> true;

  /**
   * Where act markers start in a text, by code-point offset, which of them describe a new subspecies or variety, and which
   * a new name ({@link FeatureExtractor#NEW_ACTS}).
   */
  record Markers(BitSet any, BitSet newInfraspecific, BitSet newName) {
    boolean at(int cp) {
      return cp >= 0 && any.get(cp);
    }

    boolean newInfraspecificAt(int cp) {
      return cp >= 0 && newInfraspecific.get(cp);
    }
  }

  private static final Pattern SUBGENUS_SHAPE = Pattern.compile("\\p{Lu}\\p{Ll}+");
  /** An abbreviated subgenus in parentheses ("P. (Sc.) ghilarovi"). */
  private static final Pattern ABBREVIATED_SUBGENUS = Pattern.compile("\\p{Lu}\\p{Ll}{0,2}\\.");

  /**
   * A subgenus is a capital plus lower-case letters ("Megodontus"; not "G", "PACA", "GoC") and never a family-group or
   * higher name: neither a dictionary uninomial above genus ("Insecta", "Coleoptera") nor a word with a suprageneric
   * rank suffix ("Carabidae", "Lamiaceae"). "Zoraptera (Insecta)" is a genus followed by its class.
   */
  static Predicate<String> subgenusRule(@Nullable ColDictionary dict, @Nullable NomCode code) {
    return w -> SUBGENUS_SHAPE.matcher(w).matches()
        && !(dict != null && dict.uninomialRank(w).map(Rank::isSuprageneric).orElse(false))
        && !SuffixRules.rankFor(w, code).map(Rank::isSuprageneric).orElse(false);
  }

  /** The act markers of a text ({@link ActPatterns#find}, see {@link BlockActs}). */
  static Markers actMarkers(List<ActPatterns.ActMatch> acts) {
    BitSet any = new BitSet();
    BitSet infra = new BitSet();
    BitSet newName = new BitSet();
    for (ActPatterns.ActMatch m : acts) {
      any.set(m.start());
      if (m.type() == ActType.SSP_NOV || m.type() == ActType.VAR_NOV) infra.set(m.start());
      if (FeatureExtractor.NEW_ACTS.contains(m.type())) newName.set(m.start());
    }
    return new Markers(any, infra, newName);
  }

  /** The first non-whitespace offset at or after {@code from} satisfies {@code at}, with at least one whitespace between. */
  static boolean followedBy(int[] cps, int from, IntPredicate at) {
    int p = from;
    while (p < cps.length && (Character.isWhitespace(cps[p]) || Character.isSpaceChar(cps[p]))) p++;
    return p > from && p < cps.length && at.test(p);
  }

  /** Every letter of cps[start, end) lies inside an ITALIC style span of the block; false for a span without letters. */
  static boolean allItalic(Block b, int[] cps, int start, int end) {
    boolean letters = false;
    for (int i = Math.max(0, start); i < Math.min(end, cps.length); i++) {
      if (!Character.isLetter(cps[i])) continue;
      letters = true;
      boolean in = false;
      for (StyleSpan s : b.styles()) {
        if (s.style() == Style.ITALIC && s.start() <= i && i < s.end()) {
          in = true;
          break;
        }
      }
      if (!in) return false;
    }
    return letters;
  }

  /**
   * An acronym or gene name, no taxon name: a token with two or more capital letters that is shorter than five letters,
   * touches a digit ("RPB1", "COI", "TEF1") or mixes capitals into lower case ("CaM", "GenBank"). A long all-caps word
   * ("CARABIDAE") is no acronym.
   */
  static boolean isAcronym(int[] cps, Token t) {
    String w = t.text();
    long upper = w.codePoints().filter(Character::isUpperCase).count();
    if (upper < 2) return false;
    long letters = w.codePoints().filter(Character::isLetter).count();
    boolean allCaps = upper == letters;
    boolean digit = t.start() > 0 && Character.isDigit(cps[t.start() - 1]) || t.end() < cps.length && Character.isDigit(cps[t.end()]);
    return !allCaps || letters < 5 || digit;
  }

  static boolean isCapitalised(String t) {
    return !t.isEmpty() && Character.isUpperCase(t.codePointAt(0));
  }

  /**
   * Particles of author surnames ("Sousa da Silva", "van Dijk"). Never an epithet, even when COL has one of them as an
   * epithet of some genus, and with the species-epithet rule switched off.
   */
  static final Set<String> PARTICLES = Set.of("de", "van", "von", "der", "den", "di", "da", "du", "le", "la", "del", "zu", "ter");

  /**
   * An abbreviated genus ("S.") starts a name only where no letter or digit stands right before it: not in a page range
   * ("293S–301S. aureus"), a locus or a number with a unit.
   */
  static boolean startsAbbreviation(int[] cps, int start) {
    if (start <= 0) return true;
    int before = cps[start - 1];
    return !Character.isLetter(before) && !Character.isDigit(before);
  }

  static boolean isAbbreviation(String t) {
    return t.endsWith(".");
  }

  /** A lower-case word of letters, inner hyphens and apostrophes. */
  static boolean isLowerWord(String t) {
    return !t.isEmpty() && Character.isLowerCase(t.codePointAt(0)) && t.codePoints().noneMatch(Character::isUpperCase);
  }

  /** Only whitespace in cps[from, to), and at least one character. */
  static boolean spaceGap(int[] cps, int from, int to) {
    if (to <= from) return false;
    for (int i = from; i < to; i++) {
      if (!Character.isWhitespace(cps[i]) && !Character.isSpaceChar(cps[i])) return false;
    }
    return true;
  }

  /** Whitespace, exactly one opening parenthesis, whitespace in cps[from, to). */
  private static boolean openGap(int[] cps, int from, int to) {
    int open = 0;
    for (int i = from; i < to; i++) {
      if (cps[i] == '(') open++;
      else if (!Character.isWhitespace(cps[i]) && !Character.isSpaceChar(cps[i])) return false;
    }
    return open == 1;
  }

  /**
   * Follows the name that starts at token {@code i}: an optional "(Subgenus)", then up to two epithets (species and one
   * infraspecific, which may follow a rank marker with its dot). A rank marker never counts as an epithet itself, nor does a
   * word that starts an act marker ("gen. nov."). A bare epithet has at least two letters, a bare infraspecific one at
   * least three ("Curculio s.l.", "Heteromysoides spongicola n.g." are binomials) and must pass
   * {@link Rules#bareInfraspecific()}, unless a new subspecies or variety marker follows it. Runs stop at any gap that is not
   * plain whitespace, with two exceptions before the specific epithet. The subgenus may follow an abbreviated genus too
 * ("C. (Dizygomyza) luctuosa") and may itself be abbreviated ("P. (Sc.) ghilarovi"); an abbreviated one counts only when
 * an epithet follows. The two exceptions: a hybrid sign ("Salix × fragilis", "Salix ×fragilis";
   * also the letter "x" between spaces) and a qualifier of {@link #QUALIFIERS} with an optional dot ("Alpheus cf.
   * crassimanus"); both are taken into the run only when an epithet follows. A hybrid sign before a capitalised word is a
   * hybrid formula ("Mentha aquatica × M. spicata") and ends the run. Right after the genus (no subgenus), a rank word of
   * {@link #INFRAGENERIC_MARKERS} with an optional dot and a capitalised name of three letters or more make an infrageneric
   * name ("Lepiota sect. Lepiota", "Scutellaria Ser. Javanicae"), which ends the run; no epithet follows it. The specific
   * epithet, also after a subgenus, qualifier or hybrid sign, must pass {@link Rules#speciesEpithet()} too.
   */
  static Run follow(int[] cps, List<Token> toks, int i, Rules rules) {
    int n = toks.size();
    int k = i;
    int end = toks.get(i).end();
    String genus = toks.get(i).text();
    boolean sub = false;
    boolean abbreviatedSub = false;
    if (k + 1 < n) {
      Token t = toks.get(k + 1);
      boolean abbr = isAbbreviation(t.text());
      if (isCapitalised(t.text()) && openGap(cps, end, t.start()) && t.end() < cps.length && cps[t.end()] == ')'
          && (abbr ? ABBREVIATED_SUBGENUS.matcher(t.text()).matches() : rules.subgenus().test(t.text()))) {
        sub = true;
        abbreviatedSub = abbr;
        k++;
        end = t.end() + 1;
      }
    }
    if (!sub && k + 2 < n) {
      Token m = toks.get(k + 1);
      Token e = toks.get(k + 2);
      int mEnd = m.end();
      if (!m.text().endsWith(".") && !WRITTEN_OUT.contains(m.text().toLowerCase(java.util.Locale.ROOT)) && mEnd < cps.length
          && cps[mEnd] == '.') {
        mEnd++;
      }
      if (INFRAGENERIC_MARKERS.contains(withoutDot(m.text()).toLowerCase(java.util.Locale.ROOT)) && spaceGap(cps, end, m.start())
          && !rules.markerAt().test(m.start()) && spaceGap(cps, mEnd, e.start()) && !isAbbreviation(e.text())
          && SUBGENUS_SHAPE.matcher(e.text()).matches() && e.text().length() >= 3) {
        return new Run(k + 2, e.end(), false, 0, -1, true, false, false);
      }
    }
    int count = 0;
    int first = -1;
    boolean qualifier = false;
    boolean hybrid = false;
    while (count < 2 && k + 1 < n) {
      Token t = toks.get(k + 1);
      if (count == 0) {
        if (hybridSign(cps, end, t.start()) && specificEpithet(genus, t, rules)) {
          first = k + 1;
          k++;
          end = t.end();
          count++;
          hybrid = true;
          continue;
        }
        if (k + 2 < n && spaceGap(cps, end, t.start())) {
          Token e = toks.get(k + 2);
          int mEnd = t.end();
          boolean qual = QUALIFIERS.contains(t.text());
          if (qual && mEnd < cps.length && cps[mEnd] == '.') mEnd++;
          if ((qual || t.text().equals("x")) && spaceGap(cps, mEnd, e.start()) && specificEpithet(genus, e, rules)) {
            first = k + 2;
            k += 2;
            end = e.end();
            count++;
            qualifier = qual;
            hybrid = !qual;
            continue;
          }
        }
      }
      if (!spaceGap(cps, end, t.start()) || rules.markerAt().test(t.start())) break;
      String w = t.text();
      if (RANK_MARKERS.contains(w)) {
        if (count < 1 || k + 2 >= n) break;
        int mEnd = t.end();
        if (mEnd < cps.length && cps[mEnd] == '.') mEnd++;
        Token e = toks.get(k + 2);
        if (spaceGap(cps, mEnd, e.start()) && isLowerWord(e.text()) && e.text().length() >= 3 && !STOP.contains(e.text())
            && !rules.markerAt().test(e.start())) {
          k += 2;
          end = e.end();
          count++;
          continue;
        }
        break;
      }
      int len = w.codePointCount(0, w.length());
      boolean ok = isLowerWord(w) && !STOP.contains(w) && !notEpithet(w) && len >= 2 && rules.epithet().test(w);
      if (ok && count > 0 && !rules.newInfraspecificAfter().test(t.end())) {
        ok = len >= 3 && rules.bareInfraspecific().test(t);
      } else if (ok && count == 0) {
        ok = rules.speciesEpithet().test(genus, t);
      }
      if (ok) {
        if (first < 0) first = k + 1;
        k++;
        end = t.end();
        count++;
      } else {
        break;
      }
    }
    // an abbreviated subgenus ("(Sc.)") is one only before an epithet: "Carabus (L.)" is a genus and an authorship
    if (abbreviatedSub && count == 0) return new Run(i, toks.get(i).end(), false, 0, -1);
    return new Run(k, end, sub, count, first, false, qualifier, hybrid);
  }

  /**
   * A word that may be the specific epithet after {@code genus}: lower case, not a function word, two letters or more, and
   * passing the rules.
   */
  private static boolean specificEpithet(String genus, Token t, Rules rules) {
    String w = t.text();
    return isLowerWord(w) && !STOP.contains(w) && !notEpithet(w) && w.codePointCount(0, w.length()) >= 2 && rules.epithet().test(w)
        && !rules.markerAt().test(t.start()) && rules.speciesEpithet().test(genus, t);
  }

  /** Whitespace, then one hybrid sign (U+00D7), then optional whitespace in cps[from, to). */
  private static boolean hybridSign(int[] cps, int from, int to) {
    if (to <= from || !(Character.isWhitespace(cps[from]) || Character.isSpaceChar(cps[from]))) return false;
    int signs = 0;
    for (int i = from; i < to; i++) {
      if (cps[i] == '×') signs++;
      else if (!Character.isWhitespace(cps[i]) && !Character.isSpaceChar(cps[i])) return false;
    }
    return signs == 1;
  }

  /**
   * Qualifiers and infrageneric rank words are never an epithet themselves ("Lepiota sect. based on", "Solenopsis gr"),
   * nor are the author {@link #PARTICLES} ("Sousa da Silva").
   */
  private static boolean notEpithet(String w) {
    return QUALIFIERS.contains(w) || INFRAGENERIC_MARKERS.contains(w) || PARTICLES.contains(w);
  }

  private static String withoutDot(String t) {
    return t.endsWith(".") ? t.substring(0, t.length() - 1) : t;
  }

  static String collapse(String s) {
    return s.replaceAll("\\s+", " ");
  }
}

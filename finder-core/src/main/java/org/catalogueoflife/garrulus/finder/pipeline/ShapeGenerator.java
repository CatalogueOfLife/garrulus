package org.catalogueoflife.garrulus.finder.pipeline;

import org.catalogueoflife.garrulus.finder.api.Block;
import org.catalogueoflife.garrulus.finder.api.BlockType;
import org.catalogueoflife.garrulus.finder.api.Document;
import org.catalogueoflife.garrulus.finder.api.Generator;
import org.catalogueoflife.garrulus.finder.dict.ColDictionary;
import org.catalogueoflife.garrulus.finder.dict.CommonWords;
import org.catalogueoflife.garrulus.finder.doc.FlatText;
import org.catalogueoflife.garrulus.finder.pipeline.Tokenizer.Token;
import org.gbif.nameparser.api.NomCode;
import org.gbif.nameparser.api.Rank;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.BiPredicate;
import java.util.function.Predicate;

/**
 * Name-shaped spans that need no COL word: the generator that finds what the dictionary cannot know (new genera, new
 * epithets, misspellings), on the same {@link NameShape#follow walker} as the dictionary and italic generators. Starts:
 * <ul>
 *   <li>a capitalised word of two letters or more whose other letters are lower case (no "GenBank", "McDonald"), unless it
 *       is a common word that COL knows neither as genus nor as uninomial ("The", "However"; "Major" starts). A word COL
 *       does not know that stays alone (no epithet, subgenus or infrageneric name) is proposed only with context: a rank
 *       word before it, a group or rank word after it, or a new-name act after it; places, software and names of people
 *       ("Macaronesia", "Helicon") stay out;</li>
 *   <li>an abbreviated genus "X." / "Xy." followed by an epithet or an infrageneric name;</li>
 *   <li>an all-caps word of five letters or more, no digit right before or after it (gene and other acronyms: "COI",
 *       "RPB1"), whose cased form ("CARABIDAE" as "Carabidae") is a COL genus or
 *       uninomial or carries a suprageneric rank suffix: a one-word candidate named by the cased form. All-caps pairs stay
 *       with {@link AllCapsNames}.</li>
 * </ul>
 * An epithet is a COL epithet, or a word that is {@link LatinShape#epithetLike Latin-shaped} and no common word of the
 * five languages. A bare infraspecific epithet follows the dictionary generator's rule (a COL epithet, outside italics no
 * common English word), so that SHAPE spans never run further than the dictionary's over known words. REFERENCE blocks
 * are skipped. Features (all Boolean): {@code shapeKnownGenus} the first word is a COL genus or uninomial (false for an
 * abbreviation), {@code shapeLatinEpithet} an epithet of the span is no COL epithet, {@code shapeStrong} the span has an
 * epithet, every epithet is a COL epithet and no common word, and it starts with an abbreviation or a COL genus or
 * uninomial that is no ordinary word too (a new species is made certain by its act marker instead). Unknown Latin-shaped
 * epithets are taken only in documents of a language with a common word list (en, de, fr, es, pt, or unknown): in other
 * languages ("Rafflesia adalah") the list cannot tell them from ordinary words. An all-caps word that is an ordinary word
 * as well is no candidate. A name above genus
 * (COL's rank, else a rank suffix: "Carabidae", "Broscini") that is no genus as well takes no epithet ("Carabidae genome").
 * {@link LatinShape#SCIENCE_WORDS} are never an epithet, even when COL lists them. With the {@link SpeciesEpithetRule} on,
 * a specific epithet follows it as in the dictionary generator ("Scopus data" is the genus Scopus).
 */
public class ShapeGenerator implements CandidateGenerator {
  private final ColDictionary dict;
  private final CommonWords common;
  private final CommonWords english = NameShape.english();
  private final boolean speciesEpithetRule;

  /** With the species-epithet rule on. */
  public ShapeGenerator(ColDictionary dict, CommonWords common) {
    this(dict, common, true);
  }

  /**
   * @param common ordinary words, never an unknown epithet nor, unless COL knows them, a start
   * @param speciesEpithetRule whether the {@link SpeciesEpithetRule} applies, with the common words of the document's language
   */
  public ShapeGenerator(ColDictionary dict, CommonWords common, boolean speciesEpithetRule) {
    this.dict = dict;
    this.common = common;
    this.speciesEpithetRule = speciesEpithetRule;
  }

  @Override
  public Generator id() {
    return Generator.SHAPE;
  }

  @Override
  public List<Candidate> generate(Document doc, FlatText flat, GenerationContext ctx) {
    List<Candidate> out = new ArrayList<>();
    NomCode code = ctx == null ? null : ctx.codeHint();
    Predicate<String> subgenus = NameShape.subgenusRule(dict, code);
    // unknown Latin-shaped epithets only where a common word list can tell them from the language's own words
    boolean latin = PipelineNameFinder.hasCommonWords(doc.language());
    BlockActs acts = ctx == null ? new BlockActs() : ctx.acts();
    SpeciesEpithetRule rule = speciesEpithetRule ? SpeciesEpithetRule.of(dict, doc, acts) : null;
    for (Block b : doc.blocks()) {
      if (b.type() != BlockType.REFERENCE) scan(b, acts, subgenus, code, latin, rule, out);
    }
    return out;
  }

  private boolean epithet(String w, boolean latin) {
    return !LatinShape.SCIENCE_WORDS.contains(w)
        && (dict.isEpithet(w) || latin && LatinShape.epithetLike(w) && !common.contains(w));
  }

  /** A name above genus that is no genus too: COL's rank of it, else its rank suffix. Such a name takes no epithet. */
  private boolean suprageneric(String w, @Nullable NomCode code) {
    if (dict.isGenus(w)) return false;
    if (dict.isUninomial(w)) return dict.uninomialRank(w).map(Rank::isSuprageneric).orElse(false);
    return SuffixRules.rankFor(w, code).map(Rank::isSuprageneric).orElse(false);
  }

  private void scan(Block b, BlockActs blockActs, Predicate<String> subgenus, @Nullable NomCode code, boolean latin,
                    @Nullable SpeciesEpithetRule rule, List<Candidate> out) {
    int[] cps = b.text().codePoints().toArray();
    List<Token> toks = Tokenizer.tokens(cps, dict::isKnownWord);
    NameShape.Markers markers = blockActs.markers(b.text());
    List<org.catalogueoflife.garrulus.finder.api.ActPatterns.ActMatch> acts = blockActs.of(b.text());
    BiPredicate<String, Token> species = rule == null ? NameShape.ANY_SPECIES_EPITHET
        : (genus, t) -> rule.keeps(genus, t, b, cps, markers);
    NameShape.Rules rules = new NameShape.Rules(w -> epithet(w, latin),
        t -> dict.isEpithet(t.text()) && !LatinShape.SCIENCE_WORDS.contains(t.text())
            && (!english.contains(t.text()) || NameShape.allItalic(b, cps, t.start(), t.end())),
        subgenus, markers::at, end -> NameShape.followedBy(cps, end, markers::newInfraspecificAt), species);
    int i = 0;
    while (i < toks.size()) {
      Token t = toks.get(i);
      String w = t.text();
      int next = i + 1;
      if (!NameShape.isCapitalised(w)) {
        i = next;
        continue;
      }
      if (allCaps(w)) {
        String cased = cased(w);
        boolean ordinary = dict.isAmbiguousWord(cased) || common.contains(cased);
        if (!NameShape.isAcronym(cps, t) && !ordinary
            && (known(cased) || SuffixRules.rankFor(cased, code).map(Rank::isSuprageneric).orElse(false))) {
          out.add(candidate(b, cps, t.start(), t.end(), cased, known(cased), false, false));
        }
      } else if (NameShape.isAbbreviation(w)) {
        if (!NameShape.startsAbbreviation(cps, t.start())) {
          i = next;
          continue;
        }
        NameShape.Run r = NameShape.follow(cps, toks, i, rules);
        if (r.epithets() > 0 || r.infrageneric()) {
          out.add(run(b, cps, toks, t, r, false, false));
          next = r.lastToken() + 1;
        }
      } else if (properCase(w) && letters(w) >= 2 && (known(w) || !common.contains(w))) {
        if (suprageneric(w, code)) {
          out.add(candidate(b, cps, t.start(), t.end(), w, known(w), false, false));
        } else {
          NameShape.Run r = NameShape.follow(cps, toks, i, rules);
          boolean lone = r.epithets() == 0 && !r.subgenus() && !r.infrageneric();
          if (!lone || known(w) || context(cps, t, acts)) {
            out.add(run(b, cps, toks, t, r, known(w), vouched(w)));
            next = r.lastToken() + 1;
          }
        }
      }
      i = next;
    }
  }

  /**
   * Context that makes an unknown lone word worth judging: a rank word before it ("genus Durabilispora"), a group or rank
   * word after it ("Durabilispora species") or a new-name act after it ("Serralanguria Huang gen. nov.").
   */
  private static boolean context(int[] cps, Token t, List<org.catalogueoflife.garrulus.finder.api.ActPatterns.ActMatch> acts) {
    return FeatureExtractor.rankWordBefore(cps, t.start()) || FeatureExtractor.groupWordFollows(cps, t.end())
        || FeatureExtractor.newActAfter(cps, t.start(), t.end(), acts, NEW_ACT_DISTANCE);
  }

  /** How far after a lone word a new-name act may start, as the default {@code actMaxDistance}. */
  private static final int NEW_ACT_DISTANCE = 40;

  private boolean known(String w) {
    return dict.isGenus(w) || dict.isUninomial(w);
  }

  /** A COL genus or uninomial that is no ordinary word as well ("Major", "The" are both). */
  private boolean vouched(String w) {
    return known(w) && !dict.isAmbiguousWord(w) && !common.contains(w);
  }

  private Candidate run(Block b, int[] cps, List<Token> toks, Token start, NameShape.Run r, boolean knownGenus,
                        boolean vouchedGenus) {
    boolean latin = false;
    boolean vouchedEpithets = true;
    if (r.epithets() > 0) {
      for (int k = r.firstEpithetToken(); k <= r.lastToken(); k++) {
        String e = toks.get(k).text();
        if (!NameShape.isLowerWord(e) || NameShape.RANK_MARKERS.contains(e) || NameShape.QUALIFIERS.contains(e) || e.equals("x")) {
          continue;
        }
        if (!dict.isEpithet(e)) latin = true;
        if (!dict.isEpithet(e) || common.contains(e)) vouchedEpithets = false;
      }
    }
    boolean strong = r.epithets() > 0 && vouchedEpithets && (NameShape.isAbbreviation(start.text()) || vouchedGenus);
    String verbatim = new String(cps, start.start(), r.endCp() - start.start());
    return candidate(b, cps, start.start(), r.endCp(), NameShape.collapse(verbatim), knownGenus, latin, strong);
  }

  private static Candidate candidate(Block b, int[] cps, int start, int end, String name, boolean knownGenus, boolean latin,
                                     boolean strong) {
    Map<String, Object> f = new LinkedHashMap<>();
    f.put("shapeKnownGenus", knownGenus);
    f.put("shapeLatinEpithet", latin);
    f.put("shapeStrong", strong);
    return new Candidate(b.id(), start, end, new String(cps, start, end - start), name, Generator.SHAPE, f);
  }

  private static int letters(String w) {
    return (int) w.codePoints().filter(Character::isLetter).count();
  }

  /** Two letters or more, all upper case. */
  private static boolean allCaps(String w) {
    return letters(w) >= 2 && w.codePoints().filter(Character::isLetter).allMatch(Character::isUpperCase);
  }

  /** Upper-case first letter, every other letter lower case. */
  private static boolean properCase(String w) {
    int first = w.codePointAt(0);
    return Character.isUpperCase(first) && w.substring(Character.charCount(first)).codePoints().filter(Character::isLetter)
        .allMatch(Character::isLowerCase);
  }

  private static String cased(String w) {
    int first = w.offsetByCodePoints(0, 1);
    return w.substring(0, first) + w.substring(first).toLowerCase(Locale.ROOT);
  }
}

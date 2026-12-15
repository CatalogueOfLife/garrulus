package org.catalogueoflife.garrulus.finder.pipeline;

import org.catalogueoflife.garrulus.finder.api.Block;
import org.gbif.nameparser.api.NameParser;
import org.gbif.nameparser.api.ParsedName;
import org.gbif.nameparser.api.Rank;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Attaches an authorship to a merged candidate and splits off qualifiers.
 *
 * <p>Authorship: the up to 80 code points after the span are matched against author patterns, longest first, and a
 * pattern is accepted only if the name parser, given {@code name + " " + authorship}, returns exactly that
 * authorship (compared after dropping whitespace) for the same canonical name. The authorship is a separate field. The
 * span is extended only for an infraspecific name printed with the species' authorship before its rank marker (an
 * autonym, "F. intumescens (Lehm. &amp; Lindenb.) Lehm. &amp; Lindenb. var. intumescens", or a known epithet): it then
 * runs to the epithet and the name leaves the authorship out (GUIDELINES section 2). A bare surname without a year or an abbreviation dot is deliberately not accepted
 * ("Rosa canina Adults were ..." must not yield the author "Adults").
 *
 * <p>Qualifiers: cf., aff., nr., gr., sp., spp., s.l., s.str. (the first four also without their dot) found in the span
 * are removed from the name ("Carabus cf.
 * nigrus" becomes "Carabus nigrus" with qualifier "cf."); the verbatim text and the span are untouched. A "sp." or
 * "spp." directly after a lone genus, even when just outside the span, is recorded as a qualifier as well. "sp. nov."
 * and "sp. n." are nomenclatural act markers and never a qualifier.
 *
 * <p>Deliberately unsupported: "in" citations ("Smith in Jones, 1900"), a combined basionym-plus-year form such as
 * "(Fabricius, 1775) Smith, 1900", a qualifier before the genus, and more than one qualifier (only the first is taken).
 */
public class AuthorshipAttacher {
  static final int LOOKAHEAD = 80;
  private static final Set<String> QUALIFIERS = Set.of("cf.", "aff.", "nr.", "gr.", "sp.", "spp.", "s.l.", "s.str.");
  /** The interposed qualifiers of the name grammar ({@link NameShape#QUALIFIERS}), which may also come without a dot. */
  private static final Set<String> DOTLESS = Set.of("cf", "aff", "nr", "gr");
  private static final Set<String> NOV = Set.of("nov.", "nov", "n.", "nova", "novum", "n.sp.", "sp.nov.");

  private static final String LOWER_PARTICLE = "(?:(?:" + String.join("|", NameShape.PARTICLES) + ")\\s)*";
  private static final String SURNAME = LOWER_PARTICLE + "\\p{Lu}[\\p{L}'’\\-]+";
  // an abbreviated author ending in a dot: "L.", "Benth.", "Hook.f.", "A.Gray"
  private static final String ABBR = "(?:\\p{Lu}\\.\\s?){0,3}" + LOWER_PARTICLE + "\\p{Lu}[\\p{L}'’\\-]*\\.(?:f\\.|fil\\.)?";
  private static final String ANY = "(?:(?:\\p{Lu}\\.\\s?){0,3}" + SURNAME + "\\.?(?:f\\.)?|\\p{Lu}\\.)";
  private static final String SEP = "(?:\\s*&\\s*|\\s+et\\s+|\\s+ex\\s+|,\\s*)";
  private static final String YEAR = "\\d{4}[a-z]?";

  private static final List<Pattern> PATTERNS = List.of(
      // (Linnaeus, 1758) / (Smith & Jones, 1999)
      Pattern.compile("\\(" + ANY + "(?:" + SEP + ANY + ")*,?\\s*" + YEAR + "\\)"),
      // (L.) Benth.
      Pattern.compile("\\(" + ABBR + "(?:" + SEP + ABBR + ")*\\)\\s*" + ABBR + "(?:" + SEP + ABBR + ")*"),
      // Savigny, 1822 / Smith & Jones, 1999
      Pattern.compile(ANY + "(?:" + SEP + ANY + ")*,?\\s*" + YEAR),
      // L. / Benth. / Hook.f. / L. & Benth.
      Pattern.compile(ABBR + "(?:" + SEP + ABBR + ")*"),
      // A. Smith
      Pattern.compile("(?:\\p{Lu}\\.\\s?){1,3}" + SURNAME));

  private static final Pattern TAIL_QUALIFIER = Pattern.compile(
      "^\\s+(sp\\.|spp\\.|s\\.l\\.|s\\.str\\.)(?=$|[\\s,;:)\\]])(\\s+(\\S+))?", Pattern.CASE_INSENSITIVE);
  private static final Pattern LEADING_WS = Pattern.compile("^\\s+");
  /** Abbreviations of the form "Fig." that the parser may take for an author but never are. */
  private static final Set<String> NOT_AUTHORS = Set.of("fig.", "figs.", "tab.", "pl.", "pp.", "p.", "no.", "vol.");
  private static final System.Logger LOG = System.getLogger(AuthorshipAttacher.class.getName());

  private final NameParser parser;

  // ---- an infraspecific name printed with the species' authorship before its rank marker

  /** A word of such an authorship: "(Lehm.", "Lindenb.)", "Hand.-Mazz.", "A.Gray", "Keraudren", "d'Urv.". */
  private static final String AUTHOR_WORD = "\\(?(?:d['’])?\\p{Lu}[\\p{L}'’.\\-]*\\)?,?";
  private static final String AUTHOR_LINK = "(?:&|et|ex|in|f\\.|fil\\.|de|van|von|der|den|di|da|du|le|la|del|zu|ter|\\d{4}[a-z]?\\)?,?)";
  private static final String SPECIES_AUTHORSHIP = AUTHOR_WORD + "(?:\\s+(?:" + AUTHOR_WORD + "|" + AUTHOR_LINK + ")){0,9}";
  private static final String RANK_MARKER = "(?:" + String.join("|", NameShape.RANK_MARKERS) + ")\\.?";
  private static final String EPITHET = "\\p{Ll}[\\p{Ll}\\-]+";
  /** A species name: genus (or its abbreviation), an optional subgenus, an optional hybrid sign, the epithet. */
  private static final String SPECIES = "\\p{Lu}\\S*(?:\\s+\\(\\p{Lu}[^)\\s]*\\))?(?:\\s+×)?\\s+" + EPITHET;
  private static final Pattern SPECIES_NAME = Pattern.compile(SPECIES);
  /** After a species name: its authorship, a rank marker and an infraspecific epithet. */
  private static final Pattern INFRASPECIFIC_AFTER = Pattern.compile(
      "^\\s+(" + SPECIES_AUTHORSHIP + ")\\s+(" + RANK_MARKER + ")\\s+(" + EPITHET + ")(?![\\p{L}\\-])");
  private static final Pattern INSIDE = Pattern.compile(
      "^(" + SPECIES + ")\\s+(" + SPECIES_AUTHORSHIP + ")\\s+(" + RANK_MARKER + "\\s+" + EPITHET + ")$");
  /** How far after a species name its authorship, rank marker and infraspecific epithet may reach. */
  static final int INFRASPECIFIC_LOOKAHEAD = 160;

  private final java.util.function.Predicate<String> isKnownWord;

  /** Continues over a species' authorship only to an autonym ("Aus bus Smith var. bus"), as no epithet is known. */
  public AuthorshipAttacher(NameParser parser) {
    this(parser, w -> false);
  }

  /**
   * @param isKnownWord tested with a lower case infraspecific epithet (as {@code ColDictionary.isKnownWord}): an
   *                    infraspecific name other than an autonym continues over the species' authorship only with a known epithet
   */
  public AuthorshipAttacher(NameParser parser, java.util.function.Predicate<String> isKnownWord) {
    this.parser = parser;
    this.isKnownWord = isKnownWord;
  }

  /** A tagged name without the species' authorship printed inside it, and that authorship. */
  public record InnerAuthorship(String name, String authorship) {}

  /**
   * Splits the species' authorship off a name tagged with it before the rank marker: "F. intumescens (Lehm. &amp; Linden.)
   * Lehm. &amp; Lindenb. var. intumescens" is the name "F. intumescens var. intumescens" with the authorship "(Lehm. &amp;
   * Linden.) Lehm. &amp; Lindenb.". Whitespace is collapsed. Empty for any other name.
   */
  public static Optional<InnerAuthorship> speciesAuthorshipInside(String nameText) {
    Matcher m = INSIDE.matcher(NameShape.collapse(nameText.strip()));
    return m.matches() ? Optional.of(new InnerAuthorship(m.group(1) + " " + m.group(3), m.group(2))) : Optional.empty();
  }

  public MergedCandidate attach(MergedCandidate c, Block block) {
    return attach(c, block.text().codePoints().toArray());
  }

  /**
   * @param blockCodePoints the code points of the candidate's block text, computed once per block by the caller, so that a
   *                        block with many candidates is not scanned again for each of them
   */
  public MergedCandidate attach(MergedCandidate c, int[] blockCodePoints) {
    String tail = tail(c, blockCodePoints);
    MergedCandidate q = qualify(c, tail);
    // a qualifier found after the span ("Carabus sp.") sits where an authorship would be
    boolean tailQualifier = q.qualifier() != null && c.qualifier() == null && q.name().equals(c.name())
        && java.util.Arrays.stream(c.verbatim().split("\\s+")).noneMatch(t -> QUALIFIERS.contains(t.toLowerCase()));
    if (tailQualifier) return q;
    MergedCandidate infra = infraspecificAfterAuthorship(q, blockCodePoints);
    return infra != null ? infra : withAuthorship(q, tail);
  }

  /**
   * The species name continued over its authorship to the rank marker and epithet after it, or null: an autonym ("F.
   * intumescens (Lehm. &amp; Lindenb.) Lehm. &amp; Lindenb. var. intumescens", which has no author of its own) or an
   * infraspecific name with a known epithet ("Arabis alpina L. subsp. caucasica (Willd.) Briq."). The authorship must be
   * the parser's for the species. The name leaves it out; it is the name's authorship unless one follows the epithet.
   */
  private @Nullable MergedCandidate infraspecificAfterAuthorship(MergedCandidate c, int[] cps) {
    if (!SPECIES_NAME.matcher(c.name()).matches()) return null;
    String tail = tail(c, cps, INFRASPECIFIC_LOOKAHEAD);
    Matcher m = INFRASPECIFIC_AFTER.matcher(tail);
    if (!m.find()) return null;
    String auth = m.group(1);
    String epithet = m.group(3);
    String species = c.name().substring(c.name().lastIndexOf(' ') + 1);
    boolean autonym = epithet.equals(species);
    if (NameShape.STOP.contains(epithet) || epithet.codePointCount(0, epithet.length()) < 3
        || !autonym && !isKnownWord.test(epithet.toLowerCase(java.util.Locale.ROOT))) {
      return null;
    }
    Optional<ParsedName> bare = parse(c.name(), null);
    Optional<ParsedName> parsed = parse(c.name(), auth);
    if (bare.isEmpty() || bare.get().hasAuthorship() || parsed.isEmpty() || !parsed.get().hasAuthorship()
        || !bare.get().canonicalNameWithoutAuthorship().equals(parsed.get().canonicalNameWithoutAuthorship())
        || !squash(parsed.get().authorshipComplete()).equals(squash(auth))) {
      return null;
    }
    int end = c.end() + tail.codePointCount(0, m.end());
    MergedCandidate ext = c.extendedTo(end, new String(cps, c.start(), end - c.start()), c.name() + " " + m.group(2) + " " + epithet);
    MergedCandidate own = withAuthorship(ext, tail(ext, cps, LOOKAHEAD));
    return own.authorship() != null ? own : ext.withAuthorship(auth);
  }

  // ---- qualifiers

  private MergedCandidate qualify(MergedCandidate c, String tail) {
    String[] tokens = c.name().split("\\s+");
    String[] vtokens = c.verbatim().split("\\s+");
    String found = null;
    int idx = -1;
    String raw = null;
    for (int i = 1; i < vtokens.length; i++) {
      String t = vtokens[i].toLowerCase();
      String norm = DOTLESS.contains(t) ? t + "." : t;
      if (QUALIFIERS.contains(norm) && !isNov(vtokens, i)) {
        found = norm;
        raw = t;
        idx = i;
        break;
      }
    }
    if (found != null) {
      List<String> keep = new ArrayList<>();
      for (String t : tokens) {
        if (!t.equalsIgnoreCase(raw)) keep.add(t);
      }
      return c.withQualifier(String.join(" ", keep), found);
    }
    // outside the span: "sp." / "spp." after a lone genus, "s.l." / "s.str." after any name
    Matcher m = TAIL_QUALIFIER.matcher(tail);
    if (m.find()) {
      String qual = m.group(1).toLowerCase();
      boolean sp = qual.startsWith("sp");
      if ((!sp || tokens.length == 1) && (m.group(3) == null || !NOV.contains(m.group(3).toLowerCase()))) {
        return c.withQualifier(c.name(), qual);
      }
    }
    return c;
  }

  private static boolean isNov(String[] tokens, int i) {
    if (!tokens[i].toLowerCase().startsWith("sp")) return false;
    return i + 1 < tokens.length && NOV.contains(tokens[i + 1].toLowerCase());
  }

  // ---- authorship

  private MergedCandidate withAuthorship(MergedCandidate c, String tail) {
    Matcher ws = LEADING_WS.matcher(tail);
    if (!ws.find()) return c;
    String rest = tail.substring(ws.end());
    Set<String> options = new LinkedHashSet<>();
    List<String> matches = new ArrayList<>();
    for (Pattern p : PATTERNS) {
      Matcher m = p.matcher(rest);
      if (m.lookingAt()) matches.add(m.group().strip());
    }
    matches.sort((a, b) -> b.length() - a.length());
    options.addAll(matches);
    String name = c.name();
    Optional<ParsedName> bare = parse(name, null);
    if (bare.isEmpty() || bare.get().hasAuthorship()) return c;
    String canonical = bare.get().canonicalNameWithoutAuthorship();
    for (String auth : options) {
      if (NOT_AUTHORS.contains(auth.toLowerCase())) continue;
      var parsed = parse(name, auth);
      if (parsed.isPresent() && canonical.equals(parsed.get().canonicalNameWithoutAuthorship())
          && parsed.get().hasAuthorship()
          && squash(parsed.get().authorshipComplete()).equals(squash(auth))) {
        return c.withAuthorship(auth);
      }
    }
    return c;
  }

  private Optional<ParsedName> parse(String name, String authorship) {
    try {
      return parser.parse(authorship == null ? name : name + " " + authorship, null, Rank.UNRANKED, null).parsed();
    } catch (RuntimeException e) {
      LOG.log(System.Logger.Level.DEBUG, "name parser failed on '" + name + "'", e);
      return Optional.empty();
    }
  }

  private static String squash(String s) {
    return s.replaceAll("\\s+", "");
  }

  /** The up to {@link #LOOKAHEAD} code points after the span. */
  private static String tail(MergedCandidate c, int[] cps) {
    return tail(c, cps, LOOKAHEAD);
  }

  /** The up to max code points after the span. */
  private static String tail(MergedCandidate c, int[] cps, int max) {
    if (c.end() >= cps.length) return "";
    return new String(cps, c.end(), Math.min(cps.length, c.end() + max) - c.end());
  }
}

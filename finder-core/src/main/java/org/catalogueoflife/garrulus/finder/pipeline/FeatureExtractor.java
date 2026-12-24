package org.catalogueoflife.garrulus.finder.pipeline;

import org.catalogueoflife.garrulus.finder.api.Block;
import org.catalogueoflife.garrulus.finder.api.Document;
import org.catalogueoflife.garrulus.finder.api.Generator;
import org.catalogueoflife.garrulus.finder.dict.DictHit;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Computes the {@link CandidateFeatures} of parsed candidates. An instance holds what is shared by all candidates of one
 * document (block lookup, the code points of each block, name density), so the cost per candidate does not grow with the
 * block length; it is immutable, so create one per document and call.
 *
 * <p>Feature definitions:
 * <ul>
 *   <li>{@code italic}: the whole span is italic: the ITALIC generator proposed exactly this span, or every letter of the
 *       span lies inside an ITALIC style span of the block. The second rule keeps the feature when the markup generator is
 *       disabled or the span is not name shaped. A span that only starts in italics ("*Ophiocordyceps* fungi") is not
 *       italic.</li>
 *   <li>{@code taxonMarkup}: the TAXON_MARKUP generator proposed exactly this span (publisher tagged).</li>
 *   <li>{@code rankWordBefore}: the word right before the span, separated from it by whitespace only, is a rank word of
 *       {@link RankWords} ("genus Carabus", "Familie Carabidae"; "families Rosaceae" is not).</li>
 *   <li>{@code gnfinderOdds}: the {@code oddsLog10} candidate feature (the maximum when several gnfinder names merged).</li>
 *   <li>{@code dictHit}: the {@code dictHit} candidate feature of the dictionary generator, NONE when it did not
 *       contribute. For a merged span it is the hit of the longest dictionary candidate inside it.</li>
 *   <li>{@code suffixRule}: the SUFFIX generator saw the span.</li>
 *   <li>{@code ambiguousWord}: the {@code ambiguousWord} candidate feature: the dictionary genus or uninomial the span
 *       starts with is also an ordinary word ("Major", "The", also "Ophelia"). It applies to multi-word spans too, because
 *       the dictionary accepts many ordinary words as epithets ("The baculum"); only independent evidence (strong gnfinder
 *       odds) lets such a span bypass the judge.</li>
 *   <li>{@code docNameDensity}: names per 100 word tokens of the whole document. "Names" is the {@code namesInDoc} the
 *       caller passes; the pipeline passes the number of parsed candidates, because the accepted names are not known
 *       before judging. Tokens are those of {@link Tokenizer} over all blocks (letter runs; numbers and punctuation do not
 *       count). 0 for a document without tokens.</li>
 *   <li>{@code blockType}: the type of the candidate's block.</li>
 *   <li>{@code sentenceInitial}: before the span there is only whitespace and opening brackets or quotes back to either
 *       the block start or a '.', '!' or '?' that is followed by at least one whitespace. So "x. Carabus" and
 *       "x. (Carabus" are sentence initial, "i.e.Carabus" is not. Abbreviation dots ("sp. nov. Carabus") count as a sentence
 *       end too; telling them apart is left to the weights.</li>
 *   <li>{@code authorshipFollows}: the authorship attacher found an authorship after the span.</li>
 *   <li>{@code generatorCount}: the number of distinct generators that saw the span or part of it; the markup generator
 *       counts once per kind (ITALIC, TAXON_MARKUP).</li>
 *   <li>{@code partialSupport}: how many of them saw only a part of the span ({@link MergedCandidate#partialSupport()}),
 *       not counting the dictionary when it saw just the leading genus, as it does for every new species.
 *       {@code gnfinderOdds}, {@code dictHit} and {@code suffixRule} may come from such a part.</li>
 *   <li>{@code placeWordFollows}: the word right after the span, separated from it by whitespace only, is a place word
 *       ({@link #PLACE_WORDS}, any case: "Pushta settlement", "Temnikovsky District", "Karnataka State"), so the span is
 *       probably a place name (issue #1).</li>
 *   <li>{@code shapeStrong}, {@code shapeLatinEpithet}: the {@link ShapeGenerator} features of the same name, only when
 *       SHAPE proposed exactly this span.</li>
 *   <li>{@code capsInMixedCase}: the span's first word has at least two letters and no lower-case letter, and fewer than
 *       half of the block's words of two letters or more are in capitals ({@link #capsInMixedCase(int[], int, int)}).</li>
 *   <li>{@code symbolNearby}: {@link DocumentEvidence#symbolNearby}.</li>
 *   <li>{@code termWordFollows}: the word right after the span, separated from it by whitespace only, is a method word of
 *       {@link TermWords} ("Multiplex PCR", "Scopus database").</li>
 *   <li>{@code listedWithNonNames}, {@code listedWithNames}: a one-word span is an item of an enumeration
 *       ({@link Enumerations}), and the item before or after it is a non-name item, none of whose capitalised words starts
 *       a candidate or is a COL genus or uninomial ("PubMed, Scopus, and Web of Science"), or a name item, one of whose
 *       capitalised words does ("Borago, Crataegus, and Fraxinus"; "Ecology of Carabus, Pterostichus"). Both may hold.
 *       False without a {@link ListContext}.</li>
 *   <li>{@code authorPosition}: a one-word span starts, after whitespace only, where a candidate of more than one word
 *       of the same block ends ("Daidalotarsonemus annonae Sousa"). False without a {@link ListContext}.</li>
 *   <li>{@code product}: the span's first word, unless an abbreviation, is in the reviewed
 *       {@link org.catalogueoflife.garrulus.finder.dict.ProductWords} list ("Scopus", "Scopus umbretta", "OSCA"); evidence,
 *       not a block. False without a list.</li>
 * </ul>
 */
public final class FeatureExtractor {
  /** Opening brackets and quotes. */
  static final Set<Integer> OPENERS = Set.of((int) '(', (int) '[', (int) '{', (int) '"', (int) '\'', (int) '“',
      (int) '‘', (int) '«', (int) '„');

  /** Words that follow a place name (English; the corpora are mostly English). */
  static final Set<String> PLACE_WORDS = Set.of("settlement", "village", "town", "city", "district", "province",
      "region", "county", "municipality", "oblast", "raion", "rayon", "prefecture", "state", "river", "lake", "mountain",
      "mountains", "mts", "island", "islands", "reserve", "park", "valley", "bay", "peninsula", "department", "canton",
      "commune", "governorate", "territory", "forest", "desert", "plateau", "creek", "gorge", "cave", "street", "road");

  /** Words for a group of organisms that follow a name ("Pestalotiopsis fungi", "Xylochrysis clade"), any case. */
  static final Set<String> GROUP_WORDS = Set.of("species", "spp", "sp", "genus", "genera", "clade", "clades", "group", "complex",
      "taxa", "lineage", "lineages", "fungi", "larvae", "populations", "specimens", "sequences", "strains", "isolates", "members",
      "subgenus", "section", "sect");

  /** The acts that create a name: one of them right after a word makes it a new name ("Serralanguria Huang gen. nov."). */
  static final Set<org.catalogueoflife.garrulus.finder.api.ActType> NEW_ACTS = java.util.EnumSet.of(
      org.catalogueoflife.garrulus.finder.api.ActType.SP_NOV, org.catalogueoflife.garrulus.finder.api.ActType.SSP_NOV,
      org.catalogueoflife.garrulus.finder.api.ActType.VAR_NOV, org.catalogueoflife.garrulus.finder.api.ActType.GEN_NOV,
      org.catalogueoflife.garrulus.finder.api.ActType.SUBGEN_NOV, org.catalogueoflife.garrulus.finder.api.ActType.FAM_NOV,
      org.catalogueoflife.garrulus.finder.api.ActType.HIGHER_NOV, org.catalogueoflife.garrulus.finder.api.ActType.COMB_NOV,
      org.catalogueoflife.garrulus.finder.api.ActType.NOM_NOV, org.catalogueoflife.garrulus.finder.api.ActType.STAT_NOV);
  /** Lower-case words an authorship may hold: name particles, "ex", "in", "et al.", "f." (filius). */
  static final Set<String> GAP_PARTICLES = Set.of("de", "van", "von", "der", "den", "da", "du", "la", "le", "del", "di",
      "ex", "in", "et", "al", "f", "fil", "y", "e");
  /** At most this many words between a name and its act marker. */
  private static final int MAX_GAP_WORDS = 8;
  /** How far to look for the parentheses around a span. */
  private static final int PARENS_REACH = 200;

  private final Map<String, Block> blocks;
  private final Map<String, int[]> codePoints;
  private final double density;
  private final int actMaxDistance;
  private final DocumentEvidence evidence;
  private final org.catalogueoflife.garrulus.finder.dict.Lexicon lexicon;
  private final ListContext lists;
  private final org.catalogueoflife.garrulus.finder.dict.ProductWords products;
  /** Per block: where the candidates start, and where those of more than one word end. */
  private final Map<String, Set<Integer>> candidateStarts;
  private final Map<String, Set<Integer>> multiWordEnds;
  private final BlockActs acts;

  /** With the default act distance (40), see {@link #FeatureExtractor(Document, int, int)}. */
  public FeatureExtractor(Document doc, int namesInDoc) {
    this(doc, namesInDoc, 40);
  }

  /**
   * @param namesInDoc the number of names in the document, used for {@code docNameDensity}
   * @param actMaxDistance how far after a span a new-name act marker may start, for {@code newActFollows}
   */
  public FeatureExtractor(Document doc, int namesInDoc, int actMaxDistance) {
    this(doc, namesInDoc, actMaxDistance, DocumentEvidence.EMPTY);
  }

  /** @param evidence what the rest of the document says about one-word candidates, for {@code docSupport} and {@code docLowercase} */
  FeatureExtractor(Document doc, int namesInDoc, int actMaxDistance, DocumentEvidence evidence) {
    this(doc, namesInDoc, actMaxDistance, evidence, org.catalogueoflife.garrulus.finder.dict.Lexicon.EMPTY);
  }

  /**
   * The other candidates of the document and what COL knows, for {@code listedWithNonNames}, {@code listedWithNames} and
   * {@code authorPosition}.
   *
   * @param candidateSpans the {@code [start, end)} of the parsed candidates, by block id
   * @param colName a COL genus or uninomial, as written
   */
  record ListContext(Map<String, List<int[]>> candidateSpans, java.util.function.Predicate<String> colName) {
    /** Nothing known (single calls, tests): the three features are false. */
    static final ListContext EMPTY = new ListContext(Map.of(), w -> false);
  }

  /** @param lexicon author surnames and places, for {@code surname} and {@code place} */
  FeatureExtractor(Document doc, int namesInDoc, int actMaxDistance, DocumentEvidence evidence,
                   org.catalogueoflife.garrulus.finder.dict.Lexicon lexicon) {
    this(doc, namesInDoc, actMaxDistance, evidence, lexicon, ListContext.EMPTY);
  }

  /** @param lists the candidates' spans and the COL names, for the list features and {@code authorPosition} */
  FeatureExtractor(Document doc, int namesInDoc, int actMaxDistance, DocumentEvidence evidence,
                   org.catalogueoflife.garrulus.finder.dict.Lexicon lexicon, ListContext lists) {
    this(doc, namesInDoc, actMaxDistance, evidence, lexicon, lists, org.catalogueoflife.garrulus.finder.dict.ProductWords.EMPTY);
  }

  /** @param products the reviewed product, database and gene-family names, for {@code product} */
  FeatureExtractor(Document doc, int namesInDoc, int actMaxDistance, DocumentEvidence evidence,
                   org.catalogueoflife.garrulus.finder.dict.Lexicon lexicon, ListContext lists,
                   org.catalogueoflife.garrulus.finder.dict.ProductWords products) {
    this(doc, namesInDoc, actMaxDistance, evidence, lexicon, lists, products, new BlockActs());
  }

  /** @param acts the act markers of the document's blocks, for {@code newActFollows} */
  FeatureExtractor(Document doc, int namesInDoc, int actMaxDistance, DocumentEvidence evidence,
                   org.catalogueoflife.garrulus.finder.dict.Lexicon lexicon, ListContext lists,
                   org.catalogueoflife.garrulus.finder.dict.ProductWords products, BlockActs acts) {
    this.acts = acts;
    this.products = products;
    this.actMaxDistance = actMaxDistance;
    this.evidence = evidence;
    this.lexicon = lexicon;
    this.lists = lists;
    Map<String, Block> byId = new HashMap<>();
    Map<String, int[]> cps = new HashMap<>();
    long tokens = 0;
    for (Block b : doc.blocks()) {
      // once per block: the features of every candidate of the block look at these code points
      int[] c = b.text().codePoints().toArray();
      if (byId.putIfAbsent(b.id(), b) == null) cps.put(b.id(), c);
      tokens += Tokenizer.tokens(c).size();
    }
    this.blocks = byId;
    this.codePoints = cps;
    this.density = tokens == 0 ? 0 : 100.0 * namesInDoc / tokens;
    Map<String, Set<Integer>> starts = new HashMap<>();
    Map<String, Set<Integer>> ends = new HashMap<>();
    lists.candidateSpans().forEach((blockId, spans) -> {
      int[] c = cps.get(blockId);
      for (int[] s : spans) {
        starts.computeIfAbsent(blockId, id -> new java.util.HashSet<>()).add(s[0]);
        if (c != null && hasSpace(c, s[0], s[1])) ends.computeIfAbsent(blockId, id -> new java.util.HashSet<>()).add(s[1]);
      }
    });
    this.candidateStarts = starts;
    this.multiWordEnds = ends;
  }

  /** The features of one candidate; convenient for single calls, the pipeline uses one instance per document. */
  public static CandidateFeatures features(ParsedCandidate c, Document doc, int namesInDoc) {
    return new FeatureExtractor(doc, namesInDoc).features(c);
  }

  /** @throws IllegalArgumentException if the candidate's block is not part of the document */
  public CandidateFeatures features(ParsedCandidate p) {
    MergedCandidate c = p.c();
    Block b = blocks.get(c.blockId());
    if (b == null) throw new IllegalArgumentException("Candidate refers to unknown block " + c.blockId());
    int[] cps = codePoints.get(b.id());
    Map<String, Object> f = c.features();
    Set<Generator> gens = c.generators();
    Double odds = f.get("oddsLog10") instanceof Number n ? n.doubleValue() : null;
    DictHit hit = f.get("dictHit") instanceof DictHit h ? h : DictHit.NONE;
    boolean listedWithNonNames = false;
    boolean listedWithNames = false;
    Set<Integer> starts = candidateStarts.getOrDefault(b.id(), Set.of());
    for (List<int[]> item : lists == ListContext.EMPTY ? List.<List<int[]>>of() : Enumerations.items(cps, c.start(), c.end())) {
      // a name item: any of its capitalised words starts a candidate or is a COL name ("Ecology of Carabus")
      boolean name = item.stream()
          .anyMatch(w -> starts.contains(w[0]) || lists.colName().test(new String(cps, w[0], w[1] - w[0])));
      listedWithNames |= name;
      listedWithNonNames |= !name;
    }
    return new CandidateFeatures(
        c.exactGenerators().contains(Generator.ITALIC) || NameShape.allItalic(b, cps, c.start(), c.end()),
        c.exactGenerators().contains(Generator.TAXON_MARKUP),
        rankWordBefore(cps, c.start()),
        odds,
        hit,
        gens.contains(Generator.SUFFIX),
        Boolean.TRUE.equals(f.get("ambiguousWord")),
        density,
        b.type(),
        sentenceInitial(cps, c.start()),
        c.authorship() != null,
        gens.size(),
        c.partialSupport(),
        placeWordFollows(cps, c.end()),
        c.exactGenerators().contains(Generator.SHAPE) && Boolean.TRUE.equals(f.get("shapeStrong")),
        c.exactGenerators().contains(Generator.SHAPE) && Boolean.TRUE.equals(f.get("shapeLatinEpithet")),
        Citations.citationFollows(cps, c.end()),
        initialBefore(cps, c.start()),
        groupWordFollows(cps, c.end()),
        newActFollows(b, cps, c.start(), c.end()),
        classificationParens(cps, c.start(), c.end()),
        evidence.supported(p),
        evidence.lowercaseElsewhere(p),
        firstWord(c) != null && lexicon.isSurname(firstWord(c)),
        firstWord(c) != null && lexicon.isPlace(firstWord(c)),
        rankWordAgrees(cps, c.start(), p.rank()),
        properNounBefore(cps, c.start(), c.end()),
        exampleCueBefore(cps, c.start()),
        capsInMixedCase(b.id(), cps, c.start(), c.end()),
        evidence.symbolNearby(p),
        termWordFollows(cps, c.end()),
        listedWithNonNames,
        listedWithNames,
        authorPosition(cps, c.start(), c.end(), multiWordEnds.getOrDefault(b.id(), Set.of())),
        products.contains(firstWord(c)));
  }

  /** The word right after the span, after whitespace only, is a method word of {@link TermWords} ("Multiplex PCR"). */
  static boolean termWordFollows(int[] cps, int end) {
    String w = wordAfter(cps, end);
    return w != null && TermWords.is(w);
  }

  /**
   * A one-word span starts, after whitespace only, where a candidate of more than one word ends: the place of an author
   * ("Daidalotarsonemus annonae Sousa").
   *
   * @param multiWordEnds the ends of the block's candidates that hold whitespace
   */
  static boolean authorPosition(int[] cps, int start, int end, Set<Integer> multiWordEnds) {
    if (multiWordEnds.isEmpty() || hasSpace(cps, start, end)) return false;
    int i = Math.min(start, cps.length);
    int ws = 0;
    while (i > 0 && isSpace(cps[i - 1])) {
      i--;
      ws++;
    }
    return ws > 0 && multiWordEnds.contains(i);
  }

  /** cps[start, end) holds whitespace. */
  private static boolean hasSpace(int[] cps, int start, int end) {
    for (int k = Math.max(0, start); k < Math.min(end, cps.length); k++) {
      if (isSpace(cps[k])) return true;
    }
    return false;
  }

  /** Per block: most of its words of two letters or more are in capitals, see {@link #capsInMixedCase(int[], int, int)}. */
  private final Map<String, Boolean> mostlyCaps = new HashMap<>();

  private boolean capsInMixedCase(String blockId, int[] cps, int start, int end) {
    return allCapsWord(cps, start, end) && !mostlyCaps.computeIfAbsent(blockId, id -> mostlyAllCaps(cps));
  }

  /**
   * The span's first word has at least two letters and no lower-case letter, and fewer than half of the words of two
   * letters or more in the block {@code cps} are in capitals: one word in capitals in ordinary mixed-case text ("the OSCA
   * family"). The opposite case, a block in capitals, is {@link AllCapsNames}' business.
   */
  static boolean capsInMixedCase(int[] cps, int start, int end) {
    return allCapsWord(cps, start, end) && !mostlyAllCaps(cps);
  }

  /** The first word of the span, a run of letters and digits, has at least two letters and none of them is lower case. */
  private static boolean allCapsWord(int[] cps, int start, int end) {
    int i = Math.max(0, start);
    int to = Math.min(end, cps.length);
    int upper = 0;
    while (i < to && Character.isLetterOrDigit(cps[i])) {
      if (Character.isLowerCase(cps[i])) return false;
      if (Character.isUpperCase(cps[i])) upper++;
      i++;
    }
    return upper >= 2;
  }

  /** At least half of the words of two letters or more, runs of letters and digits, are in capitals. */
  private static boolean mostlyAllCaps(int[] cps) {
    int words = 0;
    int caps = 0;
    int i = 0;
    while (i < cps.length) {
      if (!Character.isLetterOrDigit(cps[i])) {
        i++;
        continue;
      }
      int letters = 0;
      int upper = 0;
      boolean lower = false;
      while (i < cps.length && Character.isLetterOrDigit(cps[i])) {
        if (Character.isLetter(cps[i])) letters++;
        if (Character.isUpperCase(cps[i])) upper++;
        if (Character.isLowerCase(cps[i])) lower = true;
        i++;
      }
      if (letters < 2) continue;
      words++;
      if (!lower && upper >= 2) caps++;
    }
    return words > 0 && 2 * caps >= words;
  }

  /** The first word of the span as printed, null for an abbreviation ("C. nigrus"). */
  private static String firstWord(MergedCandidate c) {
    String w = c.verbatim().strip().split("\\s+", 2)[0];
    return NameShape.isAbbreviation(w) ? null : w;
  }

  private static final class Ordinary {
    static final org.catalogueoflife.garrulus.finder.dict.CommonWords WORDS =
        org.catalogueoflife.garrulus.finder.dict.CommonWords.load(org.catalogueoflife.garrulus.finder.dict.CommonWords.DEFAULT_LANGS);
  }

  /**
   * A one-word span follows, after whitespace only, a capitalised word that is no rank word, no abbreviation and no common
   * word (of the five languages) capitalised for the start of a sentence: the span is part of a multi-word proper name
   * ("Saudi Arabia", "Viti Levu", "Academia Sinica"; not "The Broscini").
   */
  static boolean properNounBefore(int[] cps, int start, int end) {
    for (int k = start; k < end; k++) {
      if (Character.isWhitespace(cps[k])) return false;
    }
    int i = Math.min(start, cps.length) - 1;
    int ws = 0;
    while (i >= 0 && isSpace(cps[i])) {
      i--;
      ws++;
    }
    if (ws == 0 || i < 0 || !Character.isLetter(cps[i])) return false;
    int wordEnd = i + 1;
    while (i > 0 && (Character.isLetter(cps[i - 1]) || cps[i - 1] == '-')) i--;
    String w = new String(cps, i, wordEnd - i);
    return w.length() >= 2 && Character.isUpperCase(w.codePointAt(0)) && !ordinaryAtSentenceStart(cps, i, w)
        && RankWords.rank(w).isEmpty();
  }

  /**
   * The word {@code w} at {@code start} is a common word (of the five languages) at the start of a sentence: capitalised
   * only for that ("The Broscini"); mid-sentence a capitalised word is a name ("Saudi").
   */
  static boolean ordinaryAtSentenceStart(int[] cps, int start, String w) {
    return Ordinary.WORDS.contains(w) && sentenceInitial(cps, start);
  }

  /** A cue that examples follow, at the end of the text before a span. */
  private static final java.util.regex.Pattern EXAMPLE_CUE = java.util.regex.Pattern.compile(
      "(?iu)(?:\\be\\.\\s?g\\.|\\bi\\.\\s?e\\.|\\bsuch as|\\bincluding|\\bespecially|\\bnamely|\\bviz\\.|\\blike|\\bnotably)[,:]?\\s+$");

  /** An example cue stands right before the span ("e.g. Myxococcus", "such as Neisseria", "including Bacillus"). */
  static boolean exampleCueBefore(int[] cps, int start) {
    int from = Math.max(0, start - 24);
    return EXAMPLE_CUE.matcher(new String(cps, from, Math.min(start, cps.length) - from)).find();
  }

  /** A capital initial with its dot right before the span, after whitespace ("H. Milne", "C.Y. Wuana"). */
  static boolean initialBefore(int[] cps, int start) {
    int i = Math.min(start, cps.length) - 1;
    int ws = 0;
    while (i >= 0 && isSpace(cps[i])) {
      i--;
      ws++;
    }
    return ws > 0 && i >= 1 && cps[i] == '.' && Character.isUpperCase(cps[i - 1]) && (i < 2 || !Character.isLetter(cps[i - 2]));
  }

  /** The word before the span, after whitespace only, starts with a capital. */
  private static boolean capitalisedWordBefore(int[] cps, int start) {
    int i = Math.min(start, cps.length) - 1;
    int ws = 0;
    while (i >= 0 && isSpace(cps[i])) {
      i--;
      ws++;
    }
    if (ws == 0 || i < 0 || !Character.isLetter(cps[i])) return false;
    while (i > 0 && Character.isLetter(cps[i - 1])) i--;
    return Character.isUpperCase(cps[i]);
  }

  /** The rank word right before the span names the candidate's rank ("subfamily Lycosinae", "tribe Atrophini"). */
  static boolean rankWordAgrees(int[] cps, int start, org.gbif.nameparser.api.Rank rank) {
    if (rank == null) return false;
    int i = Math.min(start, cps.length) - 1;
    int ws = 0;
    while (i >= 0 && isSpace(cps[i])) {
      i--;
      ws++;
    }
    if (ws == 0 || i < 0 || !Character.isLetter(cps[i])) return false;
    int end = i + 1;
    while (i >= 0 && (Character.isLetter(cps[i]) || cps[i] == '-')) i--;
    return RankWords.rank(new String(cps, i + 1, end - i - 1)).map(r -> r == rank).orElse(false);
  }

  /** The word right after the span, after whitespace only, is a {@link #GROUP_WORDS group word} or a rank word. */
  static boolean groupWordFollows(int[] cps, int end) {
    String w = wordAfter(cps, end);
    return w != null && (GROUP_WORDS.contains(w.toLowerCase(java.util.Locale.ROOT)) || RankWords.rank(w).isPresent());
  }

  /** The word right after the span, a run of letters after whitespace only; null if there is none. */
  private static @org.jspecify.annotations.Nullable String wordAfter(int[] cps, int end) {
    int i = Math.max(0, end);
    int ws = 0;
    while (i < cps.length && isSpace(cps[i])) {
      i++;
      ws++;
    }
    if (ws == 0 || i >= cps.length || !Character.isLetter(cps[i])) return null;
    int start = i;
    while (i < cps.length && Character.isLetter(cps[i])) i++;
    return new String(cps, start, i - start);
  }

  /**
   * A {@link #NEW_ACTS new-name act} marker starts within the act distance after the span, past an authorship at most,
   * and the span is no author between a name and the marker: no capitalised word stands right before it ("Serralanguria
   * Huang gen. nov." gives Serralanguria, not Huang).
   */
  private boolean newActFollows(Block b, int[] cps, int start, int end) {
    return newActAfter(cps, start, end, acts.of(b.text()), actMaxDistance);
  }

  /** {@code newActFollows} on the act markers of the block, see {@link #newActFollows}. */
  static boolean newActAfter(int[] cps, int start, int end, List<org.catalogueoflife.garrulus.finder.api.ActPatterns.ActMatch> acts,
                             int maxDistance) {
    if (capitalisedWordBefore(cps, start) || nameRunBefore(cps, start)) return false;
    for (var m : acts) {
      if (m.start() < end || m.start() - end > maxDistance) continue;
      if (NEW_ACTS.contains(m.type()) && authorshipGap(cps, end, m.start())) return true;
    }
    return false;
  }

  /**
   * cps[from, to) is shaped like an authorship: at most {@value #MAX_GAP_WORDS} words, each capitalised (surnames and
   * initials), a year or a {@link #GAP_PARTICLES particle}, separated by whitespace, "." "," "(" ")" and "&". Empty counts.
   * "Huang", "Smith & Jones, 2020" and "(L.) DC." are; "differs from Xus" is not.
   */
  static boolean authorshipGap(int[] cps, int from, int to) {
    return authorshipGap(cps, from, to, GAP_PARTICLES, false);
  }

  /**
   * {@link #authorshipGap(int[], int, int)} with other lower-case words allowed and, if {@code brackets}, also "[" and "]"
   * between the words ("Smith [1850]").
   */
  static boolean authorshipGap(int[] cps, int from, int to, Set<String> particles, boolean brackets) {
    int words = 0;
    int i = from;
    while (i < to) {
      int c = cps[i];
      if (isSpace(c) || c == ',' || c == '(' || c == ')' || c == '&' || c == '.' || brackets && (c == '[' || c == ']')) {
        i++;
        continue;
      }
      if (!Character.isLetterOrDigit(c)) return false;
      int s = i;
      while (i < to && (Character.isLetterOrDigit(cps[i]) || cps[i] == '\'' || cps[i] == '’' || cps[i] == '-')) i++;
      String w = new String(cps, s, i - s);
      if (++words > MAX_GAP_WORDS) return false;
      boolean ok = Character.isUpperCase(w.codePointAt(0)) || w.matches("\\d{4}[a-z]?")
          || particles.contains(w.toLowerCase(java.util.Locale.ROOT));
      if (!ok) return false;
    }
    return true;
  }

  /** The span follows a name: a lower-case word right before it that itself follows a capitalised word ("Aus bus Huang"). */
  private static boolean nameRunBefore(int[] cps, int start) {
    int i = Math.min(start, cps.length) - 1;
    int ws = 0;
    while (i >= 0 && isSpace(cps[i])) {
      i--;
      ws++;
    }
    if (ws == 0 || i < 0 || !Character.isLowerCase(cps[i])) return false;
    while (i > 0 && Character.isLetter(cps[i - 1])) i--;
    if (!Character.isLowerCase(cps[i])) return false;
    return capitalisedWordBefore(cps, i);
  }

  /**
   * The span lies in one pair of parentheses whose content holds a classification: letters, whitespace and , : ; only,
   * at least one , or :, and capitalised words ("(Hypocreales, Nectriaceae)", "(Crustacea: Mysida)").
   */
  static boolean classificationParens(int[] cps, int start, int end) {
    int open = -1;
    for (int i = start - 1; i >= Math.max(0, start - PARENS_REACH); i--) {
      if (cps[i] == ')') return false;
      if (cps[i] == '(') {
        open = i;
        break;
      }
    }
    int close = -1;
    for (int i = end; i < Math.min(cps.length, end + PARENS_REACH); i++) {
      if (cps[i] == '(') return false;
      if (cps[i] == ')') {
        close = i;
        break;
      }
    }
    if (open < 0 || close < 0) return false;
    boolean separator = false;
    boolean wordStart = true;
    for (int i = open + 1; i < close; i++) {
      int ch = cps[i];
      if (Character.isLetter(ch)) {
        if (wordStart && !Character.isUpperCase(ch)) return false;
        wordStart = false;
      } else if (ch == ',' || ch == ':' || ch == ';') {
        separator |= ch != ';';
        wordStart = true;
      } else if (isSpace(ch)) {
        wordStart = true;
      } else {
        return false;
      }
    }
    return separator;
  }

  static boolean placeWordFollows(int[] cps, int end) {
    String w = wordAfter(cps, end);
    return w != null && PLACE_WORDS.contains(w.toLowerCase(java.util.Locale.ROOT));
  }


  static boolean rankWordBefore(int[] cps, int start) {
    int i = Math.min(start, cps.length) - 1;
    int ws = 0;
    while (i >= 0 && isSpace(cps[i])) {
      i--;
      ws++;
    }
    if (ws == 0 || i < 0 || !Character.isLetter(cps[i])) return false;
    int end = i + 1;
    while (i >= 0 && (Character.isLetter(cps[i]) || cps[i] == '-')) i--;
    return RankWords.rank(new String(cps, i + 1, end - i - 1)).isPresent();
  }

  static boolean sentenceInitial(int[] cps, int start) {
    int i = Math.min(start, cps.length) - 1;
    boolean space = false;
    while (i >= 0) {
      int c = cps[i];
      if (isSpace(c)) space = true;
      else if (!OPENERS.contains(c)) break;
      i--;
    }
    if (i < 0) return true;
    int c = cps[i];
    return space && (c == '.' || c == '!' || c == '?');
  }

  static boolean isSpace(int c) {
    return Character.isWhitespace(c) || Character.isSpaceChar(c);
  }
}

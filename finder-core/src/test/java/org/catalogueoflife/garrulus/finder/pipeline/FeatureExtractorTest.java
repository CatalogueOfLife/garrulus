package org.catalogueoflife.garrulus.finder.pipeline;

import org.catalogueoflife.garrulus.finder.api.Block;
import org.catalogueoflife.garrulus.finder.api.BlockType;
import org.catalogueoflife.garrulus.finder.api.Document;
import org.catalogueoflife.garrulus.finder.api.Generator;
import org.catalogueoflife.garrulus.finder.api.NameKind;
import org.catalogueoflife.garrulus.finder.api.Style;
import org.catalogueoflife.garrulus.finder.api.StyleSpan;
import org.catalogueoflife.garrulus.finder.dict.DictHit;
import org.gbif.nameparser.api.Rank;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

class FeatureExtractorTest {

  private static Block block(String text, StyleSpan... styles) {
    return new Block("b1", BlockType.PARAGRAPH, 0, text, List.of(styles), List.of());
  }

  private static Document doc(Block... blocks) {
    return new Document("d", "en", List.of(blocks), Map.of());
  }

  private static ParsedCandidate cand(Block b, String name, Set<Generator> gens, Map<String, Object> features, String authorship) {
    int s = b.text().indexOf(name);
    MergedCandidate m = new MergedCandidate(b.id(), s, s + name.length(), name, name, gens, features, authorship, null);
    return new ParsedCandidate(m, name, name.contains(" ") ? NameKind.BINOMIAL : NameKind.UNINOMIAL, Rank.UNRANKED, null);
  }

  private static ParsedCandidate cand(Block b, String name) {
    return cand(b, name, Set.of(Generator.GNFINDER), Map.of(), null);
  }

  private static CandidateFeatures f(Block b, ParsedCandidate c) {
    return FeatureExtractor.features(c, doc(b), 1);
  }

  @Test
  void shapeFlagsOnlyWhenShapeSawExactlyTheSpan() {
    Block b = block("We found Carabus yuelingensis here.");
    Map<String, Object> flags = Map.of("shapeStrong", true, "shapeLatinEpithet", true);
    ParsedCandidate exact = cand(b, "Carabus yuelingensis", Set.of(Generator.SHAPE, Generator.DICTIONARY), flags, null);
    assertThat(f(b, exact).shapeStrong()).isTrue();
    assertThat(f(b, exact).shapeLatinEpithet()).isTrue();
    MergedCandidate part = new MergedCandidate(b.id(), 9, 29, "Carabus yuelingensis", "Carabus yuelingensis",
        Set.of(Generator.SHAPE, Generator.ITALIC), Set.of(Generator.ITALIC), flags, null, null);
    ParsedCandidate p = new ParsedCandidate(part, "Carabus yuelingensis", NameKind.BINOMIAL, Rank.SPECIES, null);
    assertThat(f(b, p).shapeStrong()).isFalse();
    assertThat(f(b, p).shapeLatinEpithet()).isFalse();
  }

  @Test
  void italicFromGeneratorOrStyle() {
    Block b = block("We found Carabus and Rosa here.", new StyleSpan(21, 25, Style.ITALIC));
    assertThat(f(b, cand(b, "Carabus", Set.of(Generator.ITALIC, Generator.GNFINDER), Map.of(), null)).italic()).isTrue();
    assertThat(f(b, cand(b, "Rosa")).italic()).isTrue();
    assertThat(f(b, cand(b, "Carabus")).italic()).isFalse();
  }

  @Test
  void italicMeansTheWholeSpan() {
    // italics end before the epithet the dictionary added
    Block b = block("Ophiocordyceps fungi infect ants.", new StyleSpan(0, 14, Style.ITALIC));
    MergedCandidate m = new MergedCandidate("b1", 0, 20, "Ophiocordyceps fungi", "Ophiocordyceps fungi",
        Set.of(Generator.GNFINDER, Generator.ITALIC, Generator.DICTIONARY), Set.of(Generator.DICTIONARY), Map.of(), null, null);
    CandidateFeatures x = f(b, new ParsedCandidate(m, "Ophiocordyceps fungi", NameKind.BINOMIAL, Rank.SPECIES, null));
    assertThat(x.italic()).isFalse();
    assertThat(x.partialSupport()).isEqualTo(2);
    assertThat(x.generatorCount()).isEqualTo(3);
    // two italic spans with a space between still cover every letter
    Block two = block("Carabus nigrus here", new StyleSpan(0, 7, Style.ITALIC), new StyleSpan(8, 14, Style.ITALIC));
    assertThat(f(two, cand(two, "Carabus nigrus")).italic()).isTrue();
    // publisher markup of a part only is no markup of the span
    MergedCandidate mk = new MergedCandidate("b1", 0, 20, "Ophiocordyceps fungi", "Ophiocordyceps fungi",
        Set.of(Generator.TAXON_MARKUP, Generator.DICTIONARY), Set.of(Generator.DICTIONARY), Map.of(), null, null);
    assertThat(f(b, new ParsedCandidate(mk, "Ophiocordyceps fungi", NameKind.BINOMIAL, Rank.SPECIES, null)).taxonMarkup()).isFalse();
  }

  @Test
  void taxonMarkupSuffixAndGeneratorCount() {
    Block b = block("Carabidae are beetles.");
    CandidateFeatures x = f(b, cand(b, "Carabidae", Set.of(Generator.TAXON_MARKUP, Generator.SUFFIX, Generator.DICTIONARY),
        Map.of("suffixRank", Rank.FAMILY), null));
    assertThat(x.taxonMarkup()).isTrue();
    assertThat(x.suffixRule()).isTrue();
    assertThat(x.generatorCount()).isEqualTo(3);
    CandidateFeatures y = f(b, cand(b, "Carabidae"));
    assertThat(y.taxonMarkup()).isFalse();
    assertThat(y.suffixRule()).isFalse();
    assertThat(y.generatorCount()).isEqualTo(1);
  }

  @Test
  void rankWordBefore() {
    Block b = block("The genus Carabus and the family Carabidae, but families Rosaceae and Familie Carabinae.");
    assertThat(f(b, cand(b, "Carabus")).rankWordBefore()).isTrue();
    assertThat(f(b, cand(b, "Carabidae")).rankWordBefore()).isTrue();
    assertThat(f(b, cand(b, "Rosaceae")).rankWordBefore()).isFalse();
    assertThat(f(b, cand(b, "Carabinae")).rankWordBefore()).isTrue();
    Block start = block("Carabus is a genus.");
    assertThat(f(start, cand(start, "Carabus")).rankWordBefore()).isFalse();
  }

  @Test
  void citationFollows() {
    Block b = block("as shown (Bremer and Sander 1985) for Pilumnus Leach, 1816 and Forcipomyia Meigen, 1818.");
    assertThat(f(b, cand(b, "Sander")).citationFollows()).isTrue();
    assertThat(f(b, cand(b, "Meigen")).citationFollows()).isTrue();
    assertThat(f(b, cand(b, "Pilumnus")).citationFollows()).isFalse();
    assertThat(f(b, cand(b, "Forcipomyia")).citationFollows()).isFalse();
  }

  @Test
  void rankWordAgrees() {
    Block b = block("the subfamily Lycosinae, the tribe Atrophini, family Carabidae, but subfamily Rosaceae and genus Carabus.");
    assertThat(f(b, ranked(b, "Lycosinae", Rank.SUBFAMILY)).rankWordAgrees()).isTrue();
    assertThat(f(b, ranked(b, "Atrophini", Rank.TRIBE)).rankWordAgrees()).isTrue();
    assertThat(f(b, ranked(b, "Carabidae", Rank.FAMILY)).rankWordAgrees()).isTrue();
    assertThat(f(b, ranked(b, "Rosaceae", Rank.FAMILY)).rankWordAgrees()).isFalse();
    assertThat(f(b, ranked(b, "Carabus", Rank.GENUS)).rankWordAgrees()).isTrue();
  }

  @Test
  void aRankWordAfterTheNameIsAGroupWord() {
    Block b = block("in Xylariomycetidae family incertae sedis");
    assertThat(f(b, cand(b, "Xylariomycetidae")).groupWordFollows()).isTrue();
  }

  private static ParsedCandidate ranked(Block b, String name, Rank rank) {
    int s = b.text().indexOf(name);
    MergedCandidate m = new MergedCandidate(b.id(), s, s + name.length(), name, name, Set.of(Generator.SUFFIX), Map.of(), null, null);
    return new ParsedCandidate(m, name, NameKind.UNINOMIAL, rank, null);
  }

  @Test
  void exampleCueBefore() {
    Block b = block("bacteria (e.g. Myxococcus, Geobacter), such as Neisseria, including Bacillus, i.e.Thermus, unlike Caldithrix.");
    assertThat(f(b, cand(b, "Myxococcus")).exampleCueBefore()).isTrue();
    assertThat(f(b, cand(b, "Neisseria")).exampleCueBefore()).isTrue();
    assertThat(f(b, cand(b, "Bacillus")).exampleCueBefore()).isTrue();
    assertThat(f(b, cand(b, "Geobacter")).exampleCueBefore()).isFalse();
    assertThat(f(b, cand(b, "Caldithrix")).exampleCueBefore()).as("unlike is no cue").isFalse();
  }

  @Test
  void properNounBefore() {
    Block b = block("in Saudi Arabia and Viti Levu. The Broscini genus, the genus Carabus, Genus Rosa and H. Milne.");
    assertThat(f(b, cand(b, "Arabia")).properNounBefore()).isTrue();
    assertThat(f(b, cand(b, "Levu")).properNounBefore()).isTrue();
    assertThat(f(b, cand(b, "Broscini")).properNounBefore()).as("a common word before").isFalse();
    assertThat(f(b, cand(b, "Carabus")).properNounBefore()).isFalse();
    assertThat(f(b, cand(b, "Rosa")).properNounBefore()).as("a rank word before").isFalse();
    assertThat(f(b, cand(b, "Milne")).properNounBefore()).as("an initial is no proper noun").isFalse();
  }

  @Test
  void initialBefore() {
    Block b = block("Ericthonius difformis H. Milne Edwards, 1830 and C.Y. Wuana and C. nigrus here.");
    assertThat(f(b, cand(b, "Milne")).initialBefore()).isTrue();
    assertThat(f(b, cand(b, "Wuana")).initialBefore()).isTrue();
    assertThat(f(b, cand(b, "C. nigrus")).initialBefore()).isFalse();
    assertThat(f(b, cand(b, "Ericthonius difformis")).initialBefore()).isFalse();
  }

  @Test
  void groupWordFollows() {
    Block b = block("Pestalotiopsis fungi are common, the Xylochrysis clade too, unlike Carabus nigrus.");
    assertThat(f(b, cand(b, "Pestalotiopsis")).groupWordFollows()).isTrue();
    assertThat(f(b, cand(b, "Xylochrysis")).groupWordFollows()).isTrue();
    assertThat(f(b, cand(b, "Carabus nigrus")).groupWordFollows()).isFalse();
  }

  @Test
  void newActFollows() {
    Block b = block("Serralanguria Huang gen. nov. and Longipediperdon gen. nov. differ from Carabus; gen. nov. elsewhere.");
    assertThat(f(b, cand(b, "Serralanguria")).newActFollows()).isTrue();
    assertThat(f(b, cand(b, "Longipediperdon")).newActFollows()).isTrue();
    assertThat(f(b, cand(b, "Carabus")).newActFollows()).as("a semicolon ends the authorship").isFalse();
    assertThat(f(b, cand(b, "Huang")).newActFollows()).as("the author before the marker, after the name").isFalse();
  }

  @Test
  void newActFollowsNeedsAnAuthorshipShapedGap() {
    Block b = block("Carabus differs from Xus gen. nov. and Aus bus Huang, sp. nov. and Aus cus Smith & Jones, 2020 sp. nov.");
    assertThat(f(b, cand(b, "Carabus")).newActFollows()).as("ordinary words before the marker").isFalse();
    assertThat(f(b, cand(b, "Huang")).newActFollows()).as("an author after an epithet").isFalse();
    assertThat(f(b, cand(b, "Aus cus")).newActFollows()).as("authors, ampersand and year").isTrue();
    assertThat(f(b, cand(b, "Xus")).newActFollows()).isTrue();
  }

  @Test
  void classificationParens() {
    Block b = block("Fusarium (Hypocreales, Nectriaceae) and Mysidae (Crustacea: Mysida), see (Fig. 1, Table 2) and (see Smith).");
    assertThat(f(b, cand(b, "Hypocreales")).classificationParens()).isTrue();
    assertThat(f(b, cand(b, "Nectriaceae")).classificationParens()).isTrue();
    assertThat(f(b, cand(b, "Crustacea")).classificationParens()).isTrue();
    assertThat(f(b, cand(b, "Fig")).classificationParens()).isFalse();
    assertThat(f(b, cand(b, "Smith")).classificationParens()).isFalse();
    assertThat(f(b, cand(b, "Fusarium")).classificationParens()).isFalse();
  }

  @Test
  void surnameAndPlaceOfTheFirstWord() throws java.io.IOException {
    java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
    org.catalogueoflife.garrulus.finder.dict.LexiconBuilder.write(Set.of("Sander", "Carabus"), Set.of("Namibia"), out);
    var lex = org.catalogueoflife.garrulus.finder.dict.Lexicon.read(new java.io.ByteArrayInputStream(out.toByteArray()));
    Block b = block("Sander 1985 saw Carabus nigrus in Namibia, and C. nigrus.");
    FeatureExtractor fx = new FeatureExtractor(doc(b), 1, 40, DocumentEvidence.EMPTY, lex);
    assertThat(fx.features(cand(b, "Sander")).surname()).isTrue();
    assertThat(fx.features(cand(b, "Namibia")).place()).isTrue();
    // a surname list that holds a genus word only sets the feature; the judge weighs it, the candidate stays
    assertThat(fx.features(cand(b, "Carabus nigrus")).surname()).isTrue();
    assertThat(fx.features(cand(b, "C. nigrus")).surname()).isFalse();
  }

  @Test
  void placeWordFollows() {
    // issue #1: a village name kept as the genus Pushta
    Block b = block("Reserve (Pushta settlement, Temnikovsky District), with Carabus on walls and Rosa riverbanks.");
    assertThat(f(b, cand(b, "Pushta")).placeWordFollows()).isTrue();
    assertThat(f(b, cand(b, "Temnikovsky")).placeWordFollows()).as("any case").isTrue();
    assertThat(f(b, cand(b, "Carabus")).placeWordFollows()).isFalse();
    assertThat(f(b, cand(b, "Rosa")).placeWordFollows()).as("a whole word only").isFalse();
    Block end = block("found at Pushta");
    assertThat(f(end, cand(end, "Pushta")).placeWordFollows()).isFalse();
  }

  @Test
  void sentenceInitial() {
    Block b = block("Carabus runs. Rosa grows! Major? Minor too, and Procarabus. (Carabidae) ... i.e.Ater");
    assertThat(f(b, cand(b, "Carabus")).sentenceInitial()).as("block start").isTrue();
    assertThat(f(b, cand(b, "Rosa")).sentenceInitial()).as("after '. '").isTrue();
    assertThat(f(b, cand(b, "Major")).sentenceInitial()).as("after '! '").isTrue();
    assertThat(f(b, cand(b, "Minor")).sentenceInitial()).as("after '? '").isTrue();
    assertThat(f(b, cand(b, "Procarabus")).sentenceInitial()).as("mid sentence").isFalse();
    assertThat(f(b, cand(b, "Carabidae")).sentenceInitial()).as("bracket after '. '").isTrue();
    assertThat(f(b, cand(b, "Ater")).sentenceInitial()).as("dot without space").isFalse();
    Block paren = block("(Coleoptera: Carabidae)");
    assertThat(f(paren, cand(paren, "Coleoptera")).sentenceInitial()).as("bracket at block start").isTrue();
  }

  @Test
  void featuresFromCandidate() {
    Block b = block("Major minor Brown, 1850 is here.");
    ParsedCandidate c = cand(b, "Major minor", Set.of(Generator.DICTIONARY, Generator.GNFINDER),
        Map.of("dictHit", DictHit.BINOMIAL, "ambiguousWord", true, "oddsLog10", 7.5), "Brown, 1850");
    CandidateFeatures x = f(b, c);
    assertThat(x.dictHit()).isEqualTo(DictHit.BINOMIAL);
    assertThat(x.ambiguousWord()).as("an ambiguous genus makes the binomial ambiguous too").isTrue();
    assertThat(x.gnfinderOdds()).isEqualTo(7.5);
    assertThat(x.authorshipFollows()).isTrue();
    assertThat(x.blockType()).isEqualTo(BlockType.PARAGRAPH);

    CandidateFeatures word = f(b, cand(b, "Major", Set.of(Generator.DICTIONARY),
        Map.of("dictHit", DictHit.AMBIGUOUS_WORD, "ambiguousWord", true), null));
    assertThat(word.ambiguousWord()).isTrue();
    assertThat(word.dictHit()).isEqualTo(DictHit.AMBIGUOUS_WORD);

    CandidateFeatures bare = f(b, cand(b, "Major"));
    assertThat(bare.dictHit()).isEqualTo(DictHit.NONE);
    assertThat(bare.ambiguousWord()).isFalse();
    assertThat(bare.gnfinderOdds()).isNull();
    assertThat(bare.authorshipFollows()).isFalse();
  }

  @Test
  void blockTypeOfTheCandidateBlock() {
    Block t = new Block("t", BlockType.TITLE, 0, "Carabus of China", List.of(), List.of());
    Block p = block("Nothing here.");
    ParsedCandidate c = cand(t, "Carabus");
    assertThat(FeatureExtractor.features(c, doc(p, t), 1).blockType()).isEqualTo(BlockType.TITLE);
  }

  @Test
  void docNameDensityIsNamesPer100Tokens() {
    // 20 word tokens over two blocks; numbers and punctuation are no tokens
    Block a = new Block("a", BlockType.PARAGRAPH, 0, "one two three four five six seven eight nine ten", List.of(), List.of());
    Block b = new Block("b", BlockType.PARAGRAPH, 0, "one two three, four 5 five six seven eight nine ten.", List.of(), List.of());
    ParsedCandidate c = cand(a, "two");
    assertThat(FeatureExtractor.features(c, doc(a, b), 2).docNameDensity()).isCloseTo(10.0, within(1e-9));
    assertThat(FeatureExtractor.features(c, doc(a, b), 0).docNameDensity()).isZero();
    // the per-document form gives the same features
    assertThat(new FeatureExtractor(doc(a, b), 2).features(c)).isEqualTo(FeatureExtractor.features(c, doc(a, b), 2));
  }

  private static boolean caps(String text, String span) {
    int[] cps = text.codePoints().toArray();
    int start = text.indexOf(span);
    return FeatureExtractor.capsInMixedCase(cps, start, start + span.length());
  }

  @Test
  void capsInMixedCase() {
    assertThat(caps("Genome-wide identification of the OSCA family in Betula platyphylla", "OSCA")).isTrue();
    assertThat(caps("EFFECT OF CARABUS EXTRACTS ON GROWTH", "CARABUS")).isFalse();     // Review Focus 2
    assertThat(caps("Records of Carabus in Europe", "Carabus")).isFalse();
    assertThat(caps("Vitamin C in Rosa", "C")).isFalse();
  }

  @Test
  void capsInMixedCaseCountsHalfOfTheBlockAsCaps() {
    // 2 of 4 words of two letters or more are in capitals: not fewer than half
    assertThat(caps("The OSCA family GENES", "OSCA")).isFalse();
    assertThat(caps("The OSCA family genes", "OSCA")).isTrue();
    // a span that starts in a word with lower-case letters, and a word of capitals and digits
    assertThat(caps("The OsOSCA family of genes", "OsOSCA")).isFalse();
    assertThat(caps("The OSCA1 family of genes", "OSCA1")).isTrue();
  }

  @Test
  void capsInMixedCaseAndSymbolNearbyReachTheFeatures() {
    Block b = block("The OSCA family; BpOSCA1.2 interacts in plants.");
    ParsedCandidate c = cand(b, "OSCA");
    DocumentEvidence e = DocumentEvidence.of(doc(b), List.of(c));
    CandidateFeatures cf = new FeatureExtractor(doc(b), 1, 40, e).features(c);
    assertThat(cf.capsInMixedCase()).isTrue();
    assertThat(cf.symbolNearby()).isTrue();
    assertThat(cf.termWordFollows() || cf.listedWithNonNames() || cf.listedWithNames() || cf.authorPosition() || cf.product())
        .as("none of them applies here").isFalse();
    CandidateFeatures plain = f(block("Records of Carabus in Europe."), cand(block("Records of Carabus in Europe."), "Carabus"));
    assertThat(plain.capsInMixedCase()).isFalse();
    assertThat(plain.symbolNearby()).isFalse();
  }

  /** What COL knows in the list tests. */
  private static final Set<String> COL_NAMES = Set.of("Borago", "Crataegus", "Fraxinus", "Scopus", "Sousa");

  /**
   * The features of {@code span} in a one-block document whose candidates are {@code span} and {@code others}, with
   * {@link #COL_NAMES} as the COL names.
   */
  private static CandidateFeatures features(String text, String span, String... others) {
    Block b = block(text);
    List<int[]> spans = new java.util.ArrayList<>();
    spans.add(new int[] {text.indexOf(span), endOf(text, span)});
    for (String o : others) spans.add(new int[] {text.indexOf(o), endOf(text, o)});
    FeatureExtractor fx = new FeatureExtractor(doc(b), 1, 40, DocumentEvidence.EMPTY,
        org.catalogueoflife.garrulus.finder.dict.Lexicon.EMPTY,
        new FeatureExtractor.ListContext(Map.of(b.id(), spans), COL_NAMES::contains),
        org.catalogueoflife.garrulus.finder.dict.ProductWords.load("product-words-v1"));
    return fx.features(cand(b, span));
  }

  private static int[] cps(String text) {
    return text.codePoints().toArray();
  }

  /** The end of the first {@code word} in {@code text}, which is ASCII here, so chars are code points. */
  private static int endOf(String text, String word) {
    return text.indexOf(word) + word.length();
  }

  @Test
  void listCompany() {
    assertThat(features("PubMed, Scopus, and Web of Science", "Scopus").listedWithNonNames()).isTrue();
    assertThat(features("PubMed, Scopus, and Web of Science", "Scopus").listedWithNames()).isFalse();
    assertThat(features("Borago, Crataegus, and Fraxinus were", "Fraxinus").listedWithNames()).isTrue();
    assertThat(features("Borago, Crataegus, and Fraxinus were", "Fraxinus").listedWithNonNames()).isFalse();
  }

  @Test
  void anItemIsANameItemWhenAnyOfItsCapitalisedWordsIsOne() {
    String title = "Distribution and Ecology of Carabus, Pterostichus and Harpalus";
    CandidateFeatures f = features(title, "Pterostichus", "Carabus", "Harpalus");
    assertThat(f.listedWithNames()).isTrue();
    assertThat(f.listedWithNonNames()).as("Ecology starts the item, but Carabus is in it").isFalse();
    CandidateFeatures larvae = features("Larvae of Carabus, Pterostichus and Harpalus", "Pterostichus", "Carabus", "Harpalus");
    assertThat(larvae.listedWithNames()).isTrue();
    assertThat(larvae.listedWithNonNames()).isFalse();
  }

  @Test
  void listCompanyCountsCandidates() {
    // Lofego is no COL name, but a candidate
    assertThat(features("Sousa, Lofego, and Gondim Jr.", "Sousa", "Lofego").listedWithNames()).isTrue();
    assertThat(features("Sousa, Lofego, and Gondim Jr.", "Sousa", "Lofego").listedWithNonNames()).isFalse();
    assertThat(features("Sousa, Lofego, and Gondim Jr.", "Sousa").listedWithNonNames()).isTrue();
    // both kinds of neighbour
    CandidateFeatures both = features("PubMed, Scopus, and Fraxinus", "Scopus");
    assertThat(both.listedWithNames()).isTrue();
    assertThat(both.listedWithNonNames()).isTrue();
    // without a list context nothing is listed
    Block b = block("PubMed, Scopus, and Web of Science");
    CandidateFeatures none = f(b, cand(b, "Scopus"));
    assertThat(none.listedWithNames() || none.listedWithNonNames()).isFalse();
  }

  @Test
  void termWordFollows() {
    String multiplex = "a Multiplex PCR Pneumonia Panel";
    String database = "the Scopus database, the";
    String umbretta = "Scopus umbretta nests";
    assertThat(FeatureExtractor.termWordFollows(cps(multiplex), endOf(multiplex, "Multiplex"))).isTrue();
    assertThat(FeatureExtractor.termWordFollows(cps(database), endOf(database, "Scopus"))).isTrue();
    assertThat(FeatureExtractor.termWordFollows(cps(umbretta), endOf(umbretta, "Scopus"))).isFalse();
    String glued = "the Scopus-database";
    assertThat(FeatureExtractor.termWordFollows(cps(glued), endOf(glued, "Scopus"))).as("whitespace only").isFalse();
    assertThat(features(database, "Scopus").termWordFollows()).isTrue();
  }

  @Test
  void authorPosition() {
    // candidates: "Daidalotarsonemus annonae" and "Sousa"
    assertThat(features("identified: Daidalotarsonemus annonae Sousa, Lofego, and Gondim Jr.", "Sousa",
        "Daidalotarsonemus annonae").authorPosition()).isTrue();
    assertThat(features("In coastal Sousa populations", "Sousa").authorPosition()).isFalse();
    // after a one-word candidate, or not right after the candidate
    assertThat(features("the genus Delphinus Sousa", "Sousa", "Delphinus").authorPosition()).isFalse();
    assertThat(features("Daidalotarsonemus annonae, Sousa", "Sousa", "Daidalotarsonemus annonae").authorPosition()).isFalse();
    assertThat(features("Daidalotarsonemus annonae Sousa Lofego", "Sousa Lofego", "Daidalotarsonemus annonae").authorPosition())
        .as("a multi-word span").isFalse();
  }

  @Test
  void product() {
    assertThat(features("indexed in Scopus between 2010", "Scopus").product()).isTrue();
    // evidence, not a block: the first word of a binomial counts
    assertThat(features("the hamerkop Scopus umbretta nests", "Scopus umbretta").product()).isTrue();
    assertThat(features("S. umbretta nests", "S. umbretta").product()).isFalse();
    assertThat(features("the OSCA family", "OSCA").product()).as("any case").isTrue();
    assertThat(features("a Carabus nigrus", "Carabus nigrus").product()).isFalse();
    // without a list (single calls, tests) the feature is false
    Block b = block("indexed in Scopus between 2010");
    assertThat(f(b, cand(b, "Scopus")).product()).isFalse();
  }
}

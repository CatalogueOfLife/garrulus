package org.catalogueoflife.garrulus.finder.pipeline;

import org.catalogueoflife.garrulus.finder.api.Act;
import org.catalogueoflife.garrulus.finder.api.ActType;
import org.catalogueoflife.garrulus.finder.api.Block;
import org.catalogueoflife.garrulus.finder.api.BlockType;
import org.catalogueoflife.garrulus.finder.api.ClassificationContext;
import org.catalogueoflife.garrulus.finder.api.CodePoints;
import org.catalogueoflife.garrulus.finder.api.ContextScope;
import org.catalogueoflife.garrulus.finder.api.Document;
import org.catalogueoflife.garrulus.finder.api.FinderInfo;
import org.catalogueoflife.garrulus.finder.api.FinderJson;
import org.catalogueoflife.garrulus.finder.api.FinderOptions;
import org.catalogueoflife.garrulus.finder.api.FinderResult;
import org.catalogueoflife.garrulus.finder.api.Generator;
import org.catalogueoflife.garrulus.finder.api.JudgeVerdict;
import org.catalogueoflife.garrulus.finder.api.Mention;
import org.catalogueoflife.garrulus.finder.api.NameKind;
import org.catalogueoflife.garrulus.finder.api.RankedName;
import org.catalogueoflife.garrulus.finder.api.Style;
import org.catalogueoflife.garrulus.finder.api.StyleSpan;
import org.catalogueoflife.garrulus.finder.dict.ColDictionary;
import org.catalogueoflife.garrulus.finder.dict.ColDictionaryBuilder;
import org.catalogueoflife.garrulus.finder.dict.CommonWords;
import org.catalogueoflife.garrulus.finder.dict.DictHit;
import org.catalogueoflife.garrulus.finder.doc.JatsConverter;
import org.catalogueoflife.garrulus.finder.doc.JatsOptions;
import org.catalogueoflife.garrulus.finder.gnfinder.GnName;
import org.catalogueoflife.garrulus.finder.gnfinder.GnfinderClient;
import org.catalogueoflife.garrulus.finder.gnfinder.GnfinderResponse;
import org.gbif.nameparser.api.Rank;
import org.gbif.nameparser.rust.NameParserRust;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.node.ObjectNode;

import java.io.IOException;
import java.io.InputStream;
import java.io.StringReader;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PipelineNameFinderTest {
  /** The COL rows the ZooKeys excerpt needs, in the column layout of NameUsage-sample.tsv. Ophelia yangi is new, so absent. */
  private static final String EXTRA_ROWS = """
      101\taccepted\tAnnelida\tphylum\tAnnelida\t\t\t\t\tzoological\t\t\t\t\tAnimalia\t
      102\taccepted\tOpheliidae Malmgren, 1867\tfamily\tOpheliidae\t\t\t\t\tzoological\t\t\t\t\tAnimalia\t
      103\taccepted\tOphelia Savigny, 1822\tgenus\tOphelia\t\t\t\t\tzoological\t\tOpheliidae\t\t\tAnimalia\t
      104\taccepted\tOphelia limacina (Rathke, 1843)\tspecies\t\tOphelia\t\tlimacina\t\tzoological\tOphelia\tOpheliidae\t\t\tAnimalia\t
      105\taccepted\tThe Smith, 1900\tgenus\tThe\t\t\t\t\tzoological\t\t\t\t\tAnimalia\t
      106\taccepted\tXenus baculum Smith, 1900\tspecies\t\tXenus\t\tbaculum\t\tzoological\tXenus\t\t\t\tAnimalia\t
      107\taccepted\tOphiocordyceps Petch, 1931\tgenus\tOphiocordyceps\t\t\t\t\tbotanical\t\t\t\t\tFungi\t
      108\taccepted\tXenus fungi Smith, 1900\tspecies\t\tXenus\t\tfungi\t\tzoological\tXenus\t\t\t\tAnimalia\t
      109\taccepted\tParamphibambusa bambusicola Dai, 2024\tspecies\t\tParamphibambusa\t\tbambusicola\t\tbotanical\tParamphibambusa\t\t\t\tFungi\t
      110\taccepted\tViola L.\tgenus\tViola\t\t\t\t\tbotanical\t\tViolaceae\t\t\tPlantae\t
      111\taccepted\tViolaceae\tfamily\tViolaceae\t\t\t\t\tbotanical\t\t\t\t\tPlantae\t
      112\taccepted\tScutellaria L.\tgenus\tScutellaria\t\t\t\t\tbotanical\t\tLamiaceae\t\t\tPlantae\t
      113\taccepted\tScutellaria havanensis Jacq.\tspecies\t\tScutellaria\t\thavanensis\t\tbotanical\tScutellaria\tLamiaceae\t\t\tPlantae\t
      114\taccepted\tLoma es Smith, 1900\tspecies\t\tLoma\t\tes\t\tzoological\tLoma\t\t\t\tAnimalia\t
      115\taccepted\tThemus Motschulsky, 1858\tgenus\tThemus\t\t\t\t\tzoological\t\tCantharidae\t\t\tAnimalia\t
      116\taccepted\tThemus coelestis (Gorham, 1889)\tspecies\t\tThemus\t\tcoelestis\t\tzoological\tThemus\tCantharidae\t\t\tAnimalia\t
      117\taccepted\tPeganum L.\tgenus\tPeganum\t\t\t\t\tbotanical\t\tNitrariaceae\t\t\tPlantae\t
      118\taccepted\tPeganum harmala L.\tspecies\t\tPeganum\t\tharmala\t\tbotanical\tPeganum\tNitrariaceae\t\t\tPlantae\t
      119\tsynonym\tHarmala Mill.\tgenus\tHarmala\t\t\t\t\tbotanical\t\t\t\t\tPlantae\t
      120\taccepted\tGlyptostroboxylon Conwentz\tgenus\tGlyptostroboxylon\t\t\t\t\tbotanical\t\t\t\t\tPlantae\t
      121\taccepted\tGlyptostroboxylon tenerum (Kraus) Conwentz\tspecies\t\tGlyptostroboxylon\t\ttenerum\t\tbotanical\tGlyptostroboxylon\t\t\t\tPlantae\t
      122\taccepted\tFrullania Raddi\tgenus\tFrullania\t\t\t\t\tbotanical\t\t\t\t\tPlantae\t
      123\taccepted\tFrullania intumescens (Lehm. & Lindenb.) Lehm. & Lindenb.\tspecies\t\tFrullania\t\tintumescens\t\tbotanical\tFrullania\t\t\t\tPlantae\t
      124\taccepted\tSousa Gray, 1866\tgenus\tSousa\t\t\t\t\tzoological\t\tDelphinidae\t\t\tAnimalia\t
      125\taccepted\tSaccharomyces cerevisiae Meyen\tspecies\t\tSaccharomyces\t\tcerevisiae\t\tbotanical\tSaccharomyces\t\t\t\tFungi\t
      """;
  private static final ColDictionary DICT;
  private static final NameParserRust PARSER = new NameParserRust();

  static {
    try (InputStream in = PipelineNameFinderTest.class.getResourceAsStream("/dict/NameUsage-sample.tsv")) {
      String tsv = new String(in.readAllBytes(), StandardCharsets.UTF_8);
      if (!tsv.endsWith("\n")) tsv += "\n";
      DICT = ColDictionaryBuilder.fromNameUsageTsv(new StringReader(tsv + EXTRA_ROWS), "fixture-1",
          CommonWords.load(CommonWords.DEFAULT_LANGS));
    } catch (IOException e) {
      throw new ExceptionInInitializerError(e);
    }
  }

  /** A gnfinder test double: answers with recorded responses (gnfinder/NAME.json for the exact text in gnfinder/NAME.txt). */
  static final class RecordedGnfinder extends GnfinderClient {
    private final Map<String, String> byText = new HashMap<>();
    private final Map<String, GnfinderResponse> fixed = new HashMap<>();
    final AtomicInteger calls = new AtomicInteger();

    RecordedGnfinder(String... fixtures) {
      super(URI.create("http://gnfinder.invalid"));
      for (String f : fixtures) byText.put(resource("/gnfinder/" + f + ".txt"), f);
    }

    RecordedGnfinder answer(String text, GnfinderResponse response) {
      fixed.put(text, response);
      return this;
    }

    /** gnfinder finds nothing in this document. */
    RecordedGnfinder nothingIn(Document d) {
      return answer(org.catalogueoflife.garrulus.finder.doc.FlatText.of(d).text(), new GnfinderResponse(Map.of(), List.of()));
    }

    @Override
    public GnfinderResponse find(String text) {
      calls.incrementAndGet();
      if (fixed.containsKey(text)) return fixed.get(text);
      String f = byText.get(text);
      if (f == null) throw new AssertionError("No recorded gnfinder response for text: " + text);
      return FinderJson.mapper().readValue(resource("/gnfinder/" + f + ".json"), GnfinderResponse.class);
    }
  }

  private static String resource(String path) {
    try (InputStream in = PipelineNameFinderTest.class.getResourceAsStream(path)) {
      if (in == null) throw new IllegalStateException("Missing test resource " + path);
      return new String(in.readAllBytes(), StandardCharsets.UTF_8);
    } catch (IOException e) {
      throw new IllegalStateException(e);
    }
  }

  private static PipelineNameFinder finder(RecordedGnfinder gn) {
    return finder(PipelineConfig.defaults(), gn);
  }

  private static PipelineNameFinder finder(PipelineConfig cfg, RecordedGnfinder gn) {
    return new PipelineNameFinder(cfg, gn, DICT, PARSER);
  }

  private static Document zookeys() {
    try (InputStream in = PipelineNameFinderTest.class.getResourceAsStream("/jats/zookeys-218447-excerpt.xml")) {
      // taxon markup stripped, as in the evaluation corpus: the finder must find the names on its own
      return new JatsConverter().convert(in, "zookeys-218447", new JatsOptions(false, true)).document();
    } catch (IOException e) {
      throw new IllegalStateException(e);
    }
  }

  private static Document doc(Block... blocks) {
    return new Document("d", "en", List.of(blocks), Map.of());
  }

  private static Block block(String id, BlockType type, String text, StyleSpan... styles) {
    return new Block(id, type, 0, text, List.of(styles), List.of());
  }

  private static List<Mention> named(FinderResult r, String name) {
    return r.mentions().stream().filter(m -> m.name().equals(name)).toList();
  }

  @Test
  void zookeysExcerptEndToEnd() {
    RecordedGnfinder gn = new RecordedGnfinder("zookeys-218447-excerpt");
    Document d = zookeys();
    FinderResult r = finder(gn).find(d, FinderOptions.defaults());
    assertThat(gn.calls).hasValue(1);

    assertThat(r.mentions()).extracting(Mention::name)
        .contains("Ophelia", "Opheliidae", "Ophelia limacina", "Ophelia yangi", "Annelida")
        .doesNotContain("Introduction", "Norway", "Character", "Material", "Rathke", "Chinese");

    // every mention points at its exact span, ids follow document order
    Map<String, Block> blocks = new LinkedHashMap<>();
    d.blocks().forEach(b -> blocks.put(b.id(), b));
    List<String> blockOrder = new ArrayList<>(blocks.keySet());
    for (int i = 0; i < r.mentions().size(); i++) {
      Mention m = r.mentions().get(i);
      assertThat(m.id()).isEqualTo("m" + (i + 1));
      assertThat(CodePoints.slice(blocks.get(m.blockId()).text(), m.start(), m.end())).isEqualTo(m.verbatim());
      assertThat(m.hints()).containsKey("canonical");
      if (i > 0) {
        Mention prev = r.mentions().get(i - 1);
        int cmp = Integer.compare(blockOrder.indexOf(prev.blockId()), blockOrder.indexOf(m.blockId()));
        assertThat(cmp < 0 || cmp == 0 && prev.start() <= m.start()).as("document order at %s", m.id()).isTrue();
      }
    }

    // the abbreviation is expanded from the full name in the document, and says so
    Mention abbr = r.mentions().stream().filter(m -> m.verbatim().equals("O. limacina")).findFirst().orElseThrow();
    assertThat(abbr.name()).isEqualTo("Ophelia limacina");
    assertThat(abbr.kind()).isEqualTo(NameKind.ABBREVIATED);
    assertThat(abbr.rank()).isEqualTo(Rank.SPECIES);
    assertThat(abbr.authorship()).isEqualTo("(Rathke, 1843)");
    Mention source = r.mentions().stream().filter(m -> m.id().equals(abbr.hints().get("expandedFrom"))).findFirst().orElseThrow();
    assertThat(source.verbatim()).isEqualTo("Ophelia limacina");
    assertThat(source.kind()).isEqualTo(NameKind.BINOMIAL);

    // authorship is a separate field, the span stays the name
    Mention genus = r.mentions().stream().filter(m -> m.name().equals("Ophelia") && "Savigny, 1822".equals(m.authorship()))
        .findFirst().orElseThrow();
    assertThat(genus.verbatim()).isEqualTo("Ophelia");
    assertThat(genus.rank()).isEqualTo(Rank.GENUS);

    // the new species in the title, the treatment heading (not italic) and a caption: certain through the gnfinder odds,
    // although its genus is an ordinary word ("Ophelia" is in the common word lists), so no judge verdict; each carries SP_NOV
    Map<String, Mention> byId = new HashMap<>();
    r.mentions().forEach(m -> byId.put(m.id(), m));
    Map<String, Act> actById = new HashMap<>();
    r.acts().forEach(a -> actById.put(a.id(), a));
    List<Mention> yangi = named(r, "Ophelia yangi");
    assertThat(yangi).hasSize(3).allSatisfy(m -> {
      assertThat(m.evidence().judge()).isNull();
      assertThat(m.evidence().gnfinderOddsLog10()).isGreaterThan(9.0);
      assertThat(m.confidence()).isGreaterThan(0.9);
      assertThat(m.actId()).isNotNull();
      Act a = actById.get(m.actId());
      assertThat(a.type()).isEqualTo(ActType.SP_NOV);
      assertThat(a.marker()).isEqualTo("sp. nov.");
      assertThat(a.mentionId()).isEqualTo(m.id());
      assertThat(a.confidence()).isEqualTo(m.confidence());
    });
    assertThat(yangi).extracting(Mention::blockId).contains(d.blocks().get(0).id());
    assertThat(yangi.get(0).evidence().generators()).contains(Generator.GNFINDER, Generator.ITALIC);
    for (int i = 0; i < r.acts().size(); i++) assertThat(r.acts().get(i).id()).isEqualTo("a" + (i + 1));
    for (Act a : r.acts()) assertThat(byId.get(a.mentionId()).actId()).isEqualTo(a.id());

    // classification contexts: the title chain is the document context, the treatment heading opens a treatment
    assertThat(r.contexts()).isNotEmpty();
    for (int i = 0; i < r.contexts().size(); i++) assertThat(r.contexts().get(i).id()).isEqualTo("c" + (i + 1));
    ClassificationContext title = r.contexts().get(0);
    assertThat(title.scope()).isEqualTo(ContextScope.DOCUMENT);
    assertThat(title.ranks()).containsExactly(new RankedName(Rank.PHYLUM, "Annelida"), new RankedName(Rank.FAMILY, "Opheliidae"));
    assertThat(r.contexts()).anySatisfy(c -> {
      assertThat(c.scope()).isEqualTo(ContextScope.TREATMENT);
      assertThat(c.ranks()).containsExactly(new RankedName(Rank.SPECIES, "Ophelia yangi"));
    });
    Set<String> ctxIds = new java.util.HashSet<>(r.contexts().stream().map(ClassificationContext::id).toList());
    assertThat(r.mentions()).allSatisfy(m -> assertThat(m.contextId()).isNotNull().isIn(ctxIds));

    assertThat(r.rejected()).isEmpty();
    assertThat(r.diagnostics()).containsKeys("candidates", "accepted", "rejected", "actsUnattached", "gnfinderMs", "gnfinderMisaligned",
        "gnfinderTrimmed");
    assertThat(r.diagnostics()).containsEntry("accepted", String.valueOf(r.mentions().size())).containsEntry("gnfinderMisaligned", "0");
  }

  @Test
  void commonWordGenusAtSentenceStartRejected() {
    RecordedGnfinder gn = new RecordedGnfinder("major-sentence");
    Document d = doc(block("b1", BlockType.ABSTRACT, "Major changes in soil fauna were observed."));
    FinderResult r = finder(gn).find(d, FinderOptions.defaults());
    assertThat(r.mentions()).extracting(Mention::name).doesNotContain("Major");
    assertThat(r.rejected()).isEmpty();

    // it was a candidate and the judge turned it down
    FinderResult withRejected = finder(gn).find(d, new FinderOptions(true, null));
    assertThat(withRejected.mentions()).isEmpty();
    Mention major = withRejected.rejected().stream().filter(m -> m.name().equals("Major")).findFirst().orElseThrow();
    assertThat(major.evidence().judge()).isNotNull();
    assertThat(major.evidence().judge().accepted()).isFalse();
    assertThat(major.confidence()).isEqualTo(major.evidence().judge().score());
    assertThat(major.actId()).isNull();
    assertThat(withRejected.diagnostics()).containsEntry("rejected", "1").containsEntry("accepted", "0");
  }

  @Test
  void dictionaryOnlyBinomialOfOrdinaryWordsRejected() {
    // "The" is a COL genus and "baculum" a COL epithet, but not of that genus; nothing else sees the span
    Document d = doc(block("b1", BlockType.PARAGRAPH, "The baculum is long."));
    RecordedGnfinder gn = new RecordedGnfinder().nothingIn(d);
    FinderResult r = finder(gn).find(d, new FinderOptions(true, null));
    assertThat(r.mentions()).isEmpty();
    Mention m = r.rejected().stream().filter(x -> x.verbatim().equals("The baculum")).findFirst().orElseThrow();
    assertThat(m.evidence().generators()).containsExactly(Generator.DICTIONARY);
    assertThat(m.evidence().judge()).isNotNull();
    assertThat(m.evidence().judge().accepted()).isFalse();
  }

  /** The flat-text offsets gnfinder reports for a word of block {@code blockIndex}: blocks are joined by "\n\n". */
  private static GnName gnWord(Document d, int blockIndex, String word, String name, int cardinality, double odds) {
    int offset = 0;
    for (int i = 0; i < blockIndex; i++) offset += d.blocks().get(i).text().codePointCount(0, d.blocks().get(i).text().length()) + 2;
    String text = d.blocks().get(blockIndex).text();
    int start = offset + text.codePointCount(0, text.indexOf(word));
    return new GnName(cardinality, word, name, null, odds, start, start + word.codePointCount(0, word.length()), null, "NO_ANNOT");
  }

  @Test
  void allCapsTitleBinomialIsOneCertainNameNotTwoGenera() {
    // work 45477: gnfinder reads the all-caps title as two uninomials, the synonym genus Harmala among them
    Document d = doc(
        block("t", BlockType.TITLE, "EFFECT OF PEGANUM HARMALA EXTRACTS ON ROOT-KNOT DISEASE OF SUGAR BEET IN EGYPT"),
        block("a", BlockType.ABSTRACT, "The alkaloids of the Harmal plant (Peganum harmala) were tested."));
    RecordedGnfinder gn = new RecordedGnfinder().answer(org.catalogueoflife.garrulus.finder.doc.FlatText.of(d).text(),
        new GnfinderResponse(Map.of(), List.of(gnWord(d, 0, "PEGANUM", "Peganum", 1, 4.66),
            gnWord(d, 0, "HARMALA", "Harmala", 1, 4.16), gnWord(d, 1, "Peganum harmala", "Peganum harmala", 2, 9.5))));
    FinderResult r = finder(gn).find(d, FinderOptions.defaults());

    assertThat(r.mentions()).extracting(Mention::name).containsExactly("Peganum harmala", "Peganum harmala");
    Mention title = r.mentions().getFirst();
    assertThat(title.blockId()).isEqualTo("t");
    assertThat(title.verbatim()).isEqualTo("PEGANUM HARMALA");
    assertThat(title.kind()).isEqualTo(NameKind.BINOMIAL);
    assertThat(title.rank()).isEqualTo(Rank.SPECIES);
    assertThat(title.evidence().judge()).as("certain: a COL pair gnfinder saw word by word").isNull();
    assertThat(title.evidence().generators()).contains(Generator.GNFINDER, Generator.DICTIONARY);
    assertThat(title.hints()).as("joined in the title itself, not copied from the abstract").doesNotContainKey("caseFrom");
  }

  @Test
  void allCapsTitleTakesTheCaseOfANewNameInTheAbstract() {
    // Ophelia yangi is new, so no COL pair: only the abstract tells how the title's words are cased
    Document d = doc(
        block("t", BlockType.TITLE, "OPHELIA YANGI SP. NOV., A NEW SPECIES FROM CHINA"),
        block("a", BlockType.ABSTRACT, "Ophelia yangi sp. nov. is described from the Yellow Sea.",
            new StyleSpan(0, 13, Style.ITALIC)));
    FinderResult r = finder(new RecordedGnfinder().nothingIn(d)).find(d, FinderOptions.defaults());

    List<Mention> yangi = named(r, "Ophelia yangi");
    assertThat(yangi).hasSize(2);
    Mention title = yangi.getFirst();
    Mention abstr = yangi.get(1);
    assertThat(title.blockId()).isEqualTo("t");
    assertThat(title.verbatim()).isEqualTo("OPHELIA YANGI");
    assertThat(title.kind()).isEqualTo(NameKind.BINOMIAL);
    assertThat(title.rank()).isEqualTo(Rank.SPECIES);
    assertThat(title.hints()).containsEntry("caseFrom", abstr.id());
    assertThat(title.confidence()).isEqualTo(abstr.confidence());
    assertThat(r.mentions()).extracting(Mention::blockId, Mention::name).doesNotContain(
        org.assertj.core.groups.Tuple.tuple("t", "Ophelia"));
  }

  @Test
  void allCapsCopyFollowsItsSourceIntoRejection() {
    // "The baculum" is a dictionary candidate the judge rejects; its all-caps title copy must not fare better
    Document d = doc(
        block("t", BlockType.TITLE, "THE BACULUM OF BATS"),
        block("p", BlockType.PARAGRAPH, "The baculum of bats is a bone."));
    FinderResult r = finder(new RecordedGnfinder().nothingIn(d)).find(d, new FinderOptions(true, null));

    assertThat(r.mentions()).extracting(Mention::name).doesNotContain("The baculum");
    Mention source = r.rejected().stream().filter(m -> m.verbatim().equals("The baculum")).findFirst().orElseThrow();
    Mention copy = r.rejected().stream().filter(m -> m.verbatim().equals("THE BACULUM")).findFirst().orElseThrow();
    assertThat(copy.name()).isEqualTo("The baculum");
    assertThat(copy.evidence().judge()).isEqualTo(source.evidence().judge());
    assertThat(Integer.parseInt(r.diagnostics().get("candidates"))).isEqualTo(Integer.parseInt(r.diagnostics().get("unparsed"))
        + Integer.parseInt(r.diagnostics().get("accepted")) + Integer.parseInt(r.diagnostics().get("rejected")));
  }

  @Test
  void overExtendedSpanIsNotCertain() {
    // gnfinder (odds 9) and italics see "Ophiocordyceps"; only the dictionary extends it to "Ophiocordyceps fungi"
    String text = "Ophiocordyceps fungi infect ants.";
    Document d = doc(block("b1", BlockType.PARAGRAPH, text, new StyleSpan(0, 14, Style.ITALIC)));
    GnName gnName = new GnName(1, "Ophiocordyceps", "Ophiocordyceps", null, 9.0, 0, 14, null, "NO_ANNOT");
    RecordedGnfinder gn = new RecordedGnfinder().answer(text, new GnfinderResponse(Map.of(), List.of(gnName)));
    FinderResult r = finder(gn).find(d, new FinderOptions(true, null));
    List<Mention> all = new ArrayList<>(r.mentions());
    all.addAll(r.rejected());
    Mention m = all.stream().filter(x -> x.verbatim().equals("Ophiocordyceps fungi")).findFirst().orElseThrow();
    assertThat(m.evidence().generators()).contains(Generator.GNFINDER, Generator.ITALIC, Generator.DICTIONARY);
    assertThat(m.evidence().judge()).as("judged, not certain").isNotNull();
  }

  @Test
  void goldenContractExampleShape() {
    // the document of finder-api's find-request.json: an expanded abbreviation is ABBREVIATED and points at its source
    Document d = new Document("doc-1", "en", List.of(
        new Block("b0", BlockType.HEADING, 1, "Coleoptera: Carabidae", List.of(), List.of()),
        new Block("b1", BlockType.PARAGRAPH, 0, "Carabus nigrus sp. nov. differs from C. nigrus in size.",
            List.of(new StyleSpan(0, 14, Style.ITALIC), new StyleSpan(37, 46, Style.ITALIC)), List.of("Taxonomy"))), Map.of());
    FinderResult r = finder(new RecordedGnfinder().nothingIn(d)).find(d, FinderOptions.defaults());
    Mention full = r.mentions().stream().filter(m -> m.verbatim().equals("Carabus nigrus")).findFirst().orElseThrow();
    Mention abbr = r.mentions().stream().filter(m -> m.verbatim().equals("C. nigrus")).findFirst().orElseThrow();
    assertThat(full.kind()).isEqualTo(NameKind.BINOMIAL);
    assertThat(full.actId()).isNotNull();
    assertThat(abbr.name()).isEqualTo("Carabus nigrus");
    assertThat(abbr.kind()).isEqualTo(NameKind.ABBREVIATED);
    assertThat(abbr.rank()).isEqualTo(Rank.SPECIES);
    assertThat(abbr.hints()).containsEntry("expandedFrom", full.id()).containsKey("canonical");
    assertThat(abbr.evidence().judge()).as("certain: dictionary epithet on an abbreviation, wholly italic").isNull();
  }

  // ---- the certainty rule, table driven

  private static ParsedCandidate pc(NameKind kind, String verbatim, Set<Generator> gens, Set<Generator> exact) {
    MergedCandidate m = new MergedCandidate("b1", 0, verbatim.length(), verbatim, verbatim, gens, exact, Map.of(), null, null);
    return new ParsedCandidate(m, verbatim, kind, Rank.SPECIES, null);
  }

  private static CandidateFeatures feats(boolean italic, boolean markup, Double odds, DictHit hit, boolean ambiguous,
                                         ParsedCandidate p) {
    return new CandidateFeatures(italic, markup, false, odds, hit, false, ambiguous, 5, BlockType.PARAGRAPH, false, false,
        p.c().generators().size(), p.c().partialSupport());
  }

  static java.util.stream.Stream<org.junit.jupiter.params.provider.Arguments> certainty() {
    Set<Generator> gdi = Set.of(Generator.GNFINDER, Generator.DICTIONARY, Generator.ITALIC);
    Set<Generator> gd = Set.of(Generator.GNFINDER, Generator.DICTIONARY);
    Set<Generator> di = Set.of(Generator.DICTIONARY, Generator.ITALIC);
    Set<Generator> d = Set.of(Generator.DICTIONARY);
    Set<Generator> g = Set.of(Generator.GNFINDER);
    return java.util.stream.Stream.of(
        // label, kind, verbatim, generators, exact, italic, markup, odds, dictHit, ambiguous, certain, confidence
        args("uninomial never", NameKind.UNINOMIAL, "Carabus", gdi, gdi, true, true, 12.0, DictHit.GENUS, false, false, 0),
        args("markup of the span", NameKind.BINOMIAL, "Aus bus", Set.of(Generator.TAXON_MARKUP), Set.of(Generator.TAXON_MARKUP), false, true, null, DictHit.NONE, true, true, 1.0),
        args("pair, gnfinder and dictionary", NameKind.BINOMIAL, "Aus bus", gd, gd, false, false, 5.0, DictHit.BINOMIAL, false, true, 0.95),
        args("pair, dictionary alone", NameKind.BINOMIAL, "Aus bus", d, d, false, false, null, DictHit.BINOMIAL, false, false, 0),
        args("pair, dictionary and italics", NameKind.BINOMIAL, "Aus bus", di, di, true, false, null, DictHit.BINOMIAL, false, true, 0.95),
        args("strong gnfinder, genus only in dictionary", NameKind.BINOMIAL, "Aus bus", gd, g, false, false, 9.0, DictHit.GENUS, false, true, 0.9),
        args("weak gnfinder, genus only in dictionary", NameKind.BINOMIAL, "Aus bus", gd, g, false, false, 5.0, DictHit.GENUS, false, false, 0),
        args("ambiguous genus, pair, weak gnfinder", NameKind.BINOMIAL, "Major minor", gd, gd, false, false, 5.0, DictHit.BINOMIAL, true, false, 0),
        args("ambiguous genus, strong gnfinder (Ophelia yangi)", NameKind.BINOMIAL, "Ophelia yangi", gd, g, false, false, 9.84, DictHit.AMBIGUOUS_WORD, true, true, 0.984),
        args("dictionary extends gnfinder and italics", NameKind.BINOMIAL, "Ophiocordyceps fungi", gdi, d, false, false, 9.0, DictHit.EPITHET, false, false, 0),
        args("pair extends gnfinder and italics", NameKind.BINOMIAL, "Ophiocordyceps fungi", gdi, d, false, false, 9.0, DictHit.BINOMIAL, false, false, 0),
        args("abbreviation with dictionary epithet, italic", NameKind.BINOMIAL, "O. limacina", di, di, true, false, null, DictHit.EPITHET, false, true, 0.95),
        args("full genus with a non-pair epithet", NameKind.BINOMIAL, "Aus bus", gd, gd, false, false, 5.0, DictHit.EPITHET, false, false, 0),
        args("gnfinder covers a trinomial, pair inside", NameKind.TRINOMIAL, "Aus bus cus", gd, g, false, false, 5.0, DictHit.BINOMIAL, false, true, 0.95));
  }

  private static org.junit.jupiter.params.provider.Arguments args(Object... a) {
    return org.junit.jupiter.params.provider.Arguments.of(a);
  }

  @org.junit.jupiter.params.ParameterizedTest(name = "{0}")
  @org.junit.jupiter.params.provider.MethodSource("certainty")
  void certaintyRule(String label, NameKind kind, String verbatim, Set<Generator> gens, Set<Generator> exact, boolean italic,
                     boolean markup, Double odds, DictHit hit, boolean ambiguous, boolean certain, double confidence) {
    ParsedCandidate p = pc(kind, verbatim, gens, exact);
    CandidateFeatures f = feats(italic, markup, odds, hit, ambiguous, p);
    assertThat(PipelineNameFinder.isCertain(p, f, 8.0)).isEqualTo(certain);
    if (certain) assertThat(PipelineNameFinder.certainConfidence(p, f)).isCloseTo(confidence, org.assertj.core.api.Assertions.within(1e-9));
  }

  @Test
  void newNameHintNeedsFullSupportAndSeveralWords() {
    Set<Generator> gd = Set.of(Generator.GNFINDER, Generator.DICTIONARY);
    PipelineNameFinder.Hints newName = new PipelineNameFinder.Hints(true, false);
    ParsedCandidate viola = pc(NameKind.BINOMIAL, "Viola yuelingensis", gd, Set.of(Generator.GNFINDER));
    CandidateFeatures f = feats(false, false, -0.3, DictHit.AMBIGUOUS_WORD, true, viola);
    assertThat(PipelineNameFinder.isCertain(viola, f, 8.0)).isFalse();
    assertThat(PipelineNameFinder.isCertain(viola, f, 8.0, newName)).isTrue();
    assertThat(PipelineNameFinder.certainConfidence(viola, f, newName)).isEqualTo(PipelineNameFinder.NEW_NAME_CONFIDENCE);

    ParsedCandidate dictOnly = pc(NameKind.BINOMIAL, "Viola yuelingensis", Set.of(Generator.DICTIONARY), Set.of(Generator.DICTIONARY));
    assertThat(PipelineNameFinder.isCertain(dictOnly, feats(false, false, null, DictHit.EPITHET, true, dictOnly), 8.0, newName))
        .as("no full support").isFalse();
    ParsedCandidate genus = pc(NameKind.UNINOMIAL, "Viola", gd, gd);
    assertThat(PipelineNameFinder.isCertain(genus, feats(true, false, 9.0, DictHit.GENUS, true, genus), 8.0, newName))
        .as("uninomials are always judged").isFalse();
  }

  @Test
  void aLineBreakHyphenLeftInsideAWordIsJoinedInTheNameButStaysInTheSpan() {
    // Wiley abstracts keep the hyphen of a line break as U+2010 (garrulus:73828)
    String verbatim = "Glyptostroboxy\u2010lon tenerum";
    String text = "neue Holzarten wurden festgestellt: " + verbatim + ", G. rudolphii sp. nova";
    int at = text.indexOf(verbatim);
    Document d = doc(block("b1", BlockType.PARAGRAPH, text, new StyleSpan(at, at + verbatim.length(), Style.ITALIC)));
    FinderResult r = finder(new RecordedGnfinder().nothingIn(d)).find(d, FinderOptions.defaults());
    List<Mention> m = named(r, "Glyptostroboxylon tenerum");
    assertThat(m).hasSize(1);
    assertThat(m.get(0).verbatim()).isEqualTo(verbatim);
    assertThat(m.get(0).start()).isEqualTo(at);
    assertThat(m.get(0).end()).isEqualTo(at + verbatim.length());
    assertThat(m.get(0).kind()).isEqualTo(NameKind.BINOMIAL);
  }

  @Test
  void theDictionaryFindsANameWhoseWordABreakHyphenSplits() {
    String verbatim = "Glyptostroboxy‐lon tenerum";
    String text = "neue Holzarten wurden festgestellt: " + verbatim + " und andere";
    Document d = doc(block("b1", BlockType.PARAGRAPH, text));
    FinderResult r = finder(new RecordedGnfinder().nothingIn(d)).find(d, FinderOptions.defaults());
    assertThat(named(r, "Glyptostroboxylon tenerum")).extracting(Mention::verbatim).containsExactly(verbatim);
  }

  @Test
  void anAutonymPrintedWithTheSpeciesAuthorshipIsOneMentionAndItsAuthorsAreNoNames() {
    // garrulus:111534: the species' authorship stands before "var." in an autonym; gnfinder reads an author as a genus
    String verbatim = "Frullania intumescens (Lehm. & Lindenb.) Lehm. & Lindenb. var. intumescens";
    String text = "Records of " + verbatim + " from Peru.";
    int at = text.indexOf(verbatim);
    Document d = doc(block("b1", BlockType.PARAGRAPH, text, new StyleSpan(at, at + 21, Style.ITALIC),
        new StyleSpan(at + verbatim.length() - 11, at + verbatim.length(), Style.ITALIC)));
    RecordedGnfinder gn = new RecordedGnfinder().answer(org.catalogueoflife.garrulus.finder.doc.FlatText.of(d).text(),
        new GnfinderResponse(Map.of(), List.of(gnWord(d, 0, "Frullania intumescens", "Frullania intumescens", 2, 9.5),
            gnWord(d, 0, "Lindenb", "Lindenb", 1, 9.5))));
    FinderResult r = finder(gn).find(d, FinderOptions.defaults());
    List<Mention> m = named(r, "Frullania intumescens var. intumescens");
    assertThat(m).hasSize(1);
    assertThat(m.get(0).verbatim()).isEqualTo(verbatim);
    assertThat(m.get(0).start()).isEqualTo(at);
    assertThat(m.get(0).end()).isEqualTo(at + verbatim.length());
    assertThat(m.get(0).authorship()).isEqualTo("(Lehm. & Lindenb.) Lehm. & Lindenb.");
    assertThat(m.get(0).kind()).isEqualTo(NameKind.TRINOMIAL);
    assertThat(r.mentions()).extracting(Mention::verbatim).containsExactly(verbatim);
  }

  @Test
  void aNewGenusIntroducedWithItsSpeciesIsAMentionOfItsOwnWithTheGenusAct() {
    // garrulus:4458: the work that first describes a genus must be found by the genus (GUIDELINES section 4)
    String text = "The bradoriid Huoella longispina n. gen. n. sp. is described from 22 specimens.";
    int at = text.indexOf("Huoella");
    Document d = doc(block("b1", BlockType.PARAGRAPH, text, new StyleSpan(at, at + 18, Style.ITALIC)));
    FinderResult r = finder(new RecordedGnfinder().nothingIn(d)).find(d, FinderOptions.defaults());
    assertThat(r.mentions()).extracting(Mention::verbatim).containsExactly("Huoella longispina", "Huoella");
    Mention species = r.mentions().get(0);
    Mention genus = r.mentions().get(1);
    assertThat(genus.start()).isEqualTo(at);
    assertThat(genus.end()).isEqualTo(at + 7);
    assertThat(genus.name()).isEqualTo("Huoella");
    assertThat(genus.kind()).isEqualTo(NameKind.UNINOMIAL);
    assertThat(genus.rank()).isEqualTo(Rank.GENUS);
    assertThat(genus.hints()).containsEntry("genusOf", species.id());
    assertThat(genus.confidence()).isEqualTo(species.confidence());
    Map<String, ActType> actOf = r.acts().stream().collect(java.util.stream.Collectors.toMap(Act::mentionId, Act::type));
    assertThat(actOf).containsEntry(species.id(), ActType.SP_NOV).containsEntry(genus.id(), ActType.GEN_NOV);
    assertThat(r.diagnostics()).containsEntry("actsUnattached", "0");
  }

  @Test
  void rankWordHint() {
    for (String text : List.of("The genus Sousa is revised.", "Sousa is revised.")) {
      int at = text.indexOf("Sousa");
      Document d = doc(block("b1", BlockType.PARAGRAPH, text, new StyleSpan(at, at + 5, Style.ITALIC)));
      PipelineNameFinder f = finder(new RecordedGnfinder().nothingIn(d));
      FinderResult r = f.finish(f.prepare(d, FinderOptions.defaults()), judgeAll(false));
      Mention sousa = named(r, "Sousa").getFirst();
      if (text.startsWith("The genus")) {
        assertThat(sousa.hints()).containsEntry("rankWord", "true");
      } else {
        assertThat(sousa.hints()).doesNotContainKey("rankWord");
      }
    }
  }

  @Test
  void compoundActWithDottedEt() {
    // the exact dev string; the compound "gen. et. sp. nov." is GEN_NOV for the genus word and SP_NOV for the species,
    // and "gen" is no epithet
    String text = "Paramphibambusa bambusicola gen. et. sp. nov.";
    Document d = doc(block("b1", BlockType.PARAGRAPH, text, new StyleSpan(0, 27, Style.ITALIC)));
    FinderResult r = finder(new RecordedGnfinder().nothingIn(d)).find(d, FinderOptions.defaults());
    assertThat(r.mentions()).extracting(Mention::name).containsExactly("Paramphibambusa bambusicola", "Paramphibambusa");
    assertThat(r.acts()).extracting(Act::type, Act::marker, Act::mentionId).containsExactlyInAnyOrder(
        org.assertj.core.groups.Tuple.tuple(ActType.SP_NOV, "gen. et. sp. nov.", r.mentions().get(0).id()),
        org.assertj.core.groups.Tuple.tuple(ActType.GEN_NOV, "gen. et. sp. nov.", r.mentions().get(1).id()));
  }

  @Test
  void newSubspeciesKeepsItsTrinomialAndAct() {
    // "novella" is no COL epithet; gnfinder and italics both see the trinomial
    String text = "Carabus nigrus novella ssp. nov. is described.";
    Document d = doc(block("b1", BlockType.PARAGRAPH, text, new StyleSpan(0, 22, Style.ITALIC)));
    GnName gnName = new GnName(3, "Carabus nigrus novella", "Carabus nigrus novella", null, 11.0, 0, 22, "ssp. nov.", "SUBSP_NOV");
    RecordedGnfinder gn = new RecordedGnfinder().answer(text, new GnfinderResponse(Map.of(), List.of(gnName)));
    FinderResult r = finder(gn).find(d, FinderOptions.defaults());
    Mention m = r.mentions().stream().filter(x -> x.verbatim().equals("Carabus nigrus novella")).findFirst().orElseThrow();
    assertThat(m.kind()).isEqualTo(NameKind.TRINOMIAL);
    assertThat(m.actId()).isNotNull();
    assertThat(r.acts()).singleElement().satisfies(a -> assertThat(a.type()).isEqualTo(ActType.SSP_NOV));
  }

  // ---- new names (Ruling Z6): a new species is never a COL pair, and "Viola" is also an ordinary word

  /** gnfinder sees "Viola yuelingensis" exactly, with the odds it gave in the PhytoKeys spot-check. */
  private static RecordedGnfinder violaGnfinder(String text, String annotationType) {
    int at = text.indexOf("Viola yuelingensis");
    return new RecordedGnfinder().answer(text, new GnfinderResponse(Map.of(), List.of(
        new GnName(2, "Viola yuelingensis", "Viola yuelingensis", null, -0.3, at, at + 18, null, annotationType))));
  }

  private static Document violaDoc(BlockType type, String text, boolean italic) {
    int at = text.indexOf("Viola yuelingensis");
    StyleSpan[] styles = italic ? new StyleSpan[] {new StyleSpan(at, at + 18, Style.ITALIC)} : new StyleSpan[0];
    return doc(block("b1", type, text, styles));
  }

  static java.util.stream.Stream<org.junit.jupiter.params.provider.Arguments> newSpeciesOfAnOrdinaryWordGenus() {
    return java.util.stream.Stream.of(
        args("title, italic", BlockType.TITLE, "Viola yuelingensis (Violaceae), a new species from Guangxi, China", true,
            "new species"),
        args("treatment heading", BlockType.HEADING, "Viola yuelingensis Y.S.Chen & Ju H.Huang sp. nov.", false, "sp. nov."),
        args("abstract without italics", BlockType.ABSTRACT,
            "This study describes Viola yuelingensis Y.S.Chen & Ju H.Huang, sp. nov., from Guangxi, China.", false, "sp. nov."));
  }

  @org.junit.jupiter.params.ParameterizedTest(name = "{0}")
  @org.junit.jupiter.params.provider.MethodSource
  void newSpeciesOfAnOrdinaryWordGenus(String label, BlockType type, String text, boolean italic, String marker) {
    Document d = violaDoc(type, text, italic);
    FinderResult r = finder(violaGnfinder(text, "NO_ANNOT")).find(d, new FinderOptions(true, null));
    List<Mention> viola = named(r, "Viola yuelingensis");
    assertThat(viola).as("accepted").hasSize(1);
    Mention m = viola.get(0);
    assertThat(m.evidence().judge()).as("certain, not judged").isNull();
    assertThat(m.confidence()).isEqualTo(PipelineNameFinder.NEW_NAME_CONFIDENCE);
    assertThat(m.actId()).isNotNull();
    Act a = r.acts().stream().filter(x -> x.id().equals(m.actId())).findFirst().orElseThrow();
    assertThat(a.type()).isEqualTo(ActType.SP_NOV);
    assertThat(a.marker()).isEqualTo(marker);
    assertThat(a.mentionId()).isEqualTo(m.id());
  }

  @Test
  void gnfinderNovAnnotationMakesANewNameCertain() {
    // no marker within reach of the name, but gnfinder annotated it as a new species
    String text = "Viola yuelingensis Y.S.Chen & Ju H.Huang is described and illustrated from Guangxi, China.";
    Document d = violaDoc(BlockType.ABSTRACT, text, false);
    Mention m = named(finder(violaGnfinder(text, "SP_NOV")).find(d, FinderOptions.defaults()), "Viola yuelingensis").get(0);
    assertThat(m.evidence().judge()).isNull();
    assertThat(m.confidence()).isEqualTo(PipelineNameFinder.NEW_NAME_CONFIDENCE);
  }

  @Test
  void otherActsOrNoFullSupportStayJudged() {
    // a new synonymy is no new name, so the ambiguous genus is judged as before
    String syn = "Viola yuelingensis Y.S.Chen, syn. nov.";
    FinderResult r = finder(violaGnfinder(syn, "NO_ANNOT")).find(violaDoc(BlockType.PARAGRAPH, syn, false),
        new FinderOptions(true, null));
    List<Mention> all = new ArrayList<>(r.mentions());
    all.addAll(r.rejected());
    assertThat(all).filteredOn(x -> x.verbatim().equals("Viola yuelingensis")).singleElement()
        .satisfies(x -> assertThat(x.evidence().judge()).isNotNull());

    // without gnfinder on the span and without italics the marker certifies nothing
    String text = "Viola yuelingensis sp. nov. grows on limestone.";
    Document d = violaDoc(BlockType.PARAGRAPH, text, false);
    FinderResult plain = finder(new RecordedGnfinder().nothingIn(d)).find(d, new FinderOptions(true, null));
    assertThat(plain.mentions()).extracting(Mention::verbatim).doesNotContain("Viola yuelingensis");
  }

  // ---- "L. es": the authority "L." plus a Spanish verb read as an abbreviated binomial

  private static FinderResult spanish(String language) {
    return spanish(language, List.of("Scutellaria", "L. es", "S. havanensis"));
  }

  private static FinderResult spanish(String language, List<String> gnfinderSees) {
    String text = "Scutellaria L. es un género de Lamiaceae. S. havanensis crece en Cuba.";
    List<GnName> names = new ArrayList<>();
    for (String v : gnfinderSees) {
      int at = text.indexOf(v);
      names.add(new GnName(v.contains(" ") ? 2 : 1, v, v, null, 1.0, at, at + v.length(), null, "NO_ANNOT"));
    }
    RecordedGnfinder gn = new RecordedGnfinder().answer(text, new GnfinderResponse(Map.of(), names));
    Document d = new Document("d", language, List.of(block("b1", BlockType.PARAGRAPH, text)), Map.of());
    return finder(gn).find(d, new FinderOptions(true, null));
  }

  private static Mention candidate(FinderResult r, String verbatim) {
    List<Mention> all = new ArrayList<>(r.mentions());
    all.addAll(r.rejected());
    return all.stream().filter(m -> m.verbatim().equals(verbatim)).findFirst().orElseThrow();
  }

  @Test
  void abbreviationWithACommonWordEpithetIsNotDictionaryCertain() {
    for (String language : java.util.Arrays.asList("es", "spa", null)) { // null: English, where "es" is listed too
      FinderResult r = spanish(language);
      assertThat(candidate(r, "L. es").evidence().judge()).as("judged, language %s", language).isNotNull();
      // an epithet that is no common word stays certain
      Mention s = candidate(r, "S. havanensis");
      assertThat(s.evidence().judge()).isNull();
      assertThat(s.name()).isEqualTo("Scutellaria havanensis");
    }
  }

  @Test
  void abbreviationWithACommonWordEpithetSeenOnlyByTheDictionaryIsDropped() {
    // the Rodriguésia spot-check: gnfinder does not see "L. es", the dictionary alone proposes it
    FinderResult r = spanish("es", List.of("Scutellaria", "S. havanensis"));
    List<Mention> all = new ArrayList<>(r.mentions());
    all.addAll(r.rejected());
    assertThat(all).extracting(Mention::verbatim).doesNotContain("L. es").contains("S. havanensis");
  }

  @Test
  void italicAmbiguousGenusIsJudgedOnMoreThanItsItalics() {
    // sentence initial, and gnfinder gives it negative odds: with the tuned judge weights, italics and the dictionary alone
    // do not carry it
    RecordedGnfinder gn = new RecordedGnfinder("major-italic");
    Document d = doc(block("b1", BlockType.PARAGRAPH, "Major sp. was collected.", new StyleSpan(0, 5, Style.ITALIC)));
    FinderResult r = finder(gn).find(d, new FinderOptions(true, null));
    assertThat(named(r, "Major")).isEmpty();
    assertThat(r.rejected()).extracting(Mention::verbatim).containsExactly("Major");
    assertThat(r.rejected().get(0).evidence().generators()).contains(Generator.ITALIC, Generator.DICTIONARY);

    // inside a sentence and with positive gnfinder odds it is accepted
    String text = "In the litter Major sp. was collected.";
    int at = text.indexOf("Major");
    RecordedGnfinder gn2 = new RecordedGnfinder().answer(text, new GnfinderResponse(Map.of(),
        List.of(new GnName(1, "Major", "Major", null, 4.0, at, at + 5, null, "NO_ANNOT"))));
    FinderResult r2 = finder(gn2).find(doc(block("b1", BlockType.PARAGRAPH, text, new StyleSpan(at, at + 5, Style.ITALIC))),
        FinderOptions.defaults());
    List<Mention> major = named(r2, "Major");
    assertThat(major).hasSize(1);
    Mention m = major.get(0);
    assertThat(m.verbatim()).isEqualTo("Major");
    assertThat(m.qualifier()).isEqualTo("sp.");
    assertThat(m.evidence().generators()).contains(Generator.ITALIC, Generator.DICTIONARY, Generator.GNFINDER);
    assertThat(m.evidence().judge()).isNotNull();
    assertThat(m.evidence().judge().accepted()).isTrue();
    assertThat(m.confidence()).isEqualTo(m.evidence().judge().score());
  }

  @Test
  void prepareThenFinishWithTheConfiguredJudgeEqualsFind() {
    RecordedGnfinder gn = new RecordedGnfinder("zookeys-218447-excerpt");
    PipelineNameFinder f = finder(gn);
    Document d = zookeys();
    FinderOptions o = new FinderOptions(true, null);
    PipelineNameFinder.Prepared p = f.prepare(d, o);
    assertThat(gn.calls).hasValue(1);
    PipelineConfig c = f.config();
    FinderResult viaParts = f.finish(p, new ThresholdJudge(c.judgeWeights(), c.judgeBias(), c.judgeThreshold()));
    assertThat(gn.calls).as("finish must not call gnfinder").hasValue(1);
    FinderResult direct = f.find(d, o);
    // gnfinderMs is a timing
    assertThat(withoutTiming(viaParts)).isEqualTo(withoutTiming(direct));
  }

  @Test
  void preparedCandidatesShowWhatTheJudgeDecidesOn() {
    PipelineNameFinder f = finder(new RecordedGnfinder("zookeys-218447-excerpt"));
    PipelineNameFinder.Prepared p = f.prepare(zookeys(), FinderOptions.defaults());
    List<PipelineNameFinder.PreparedCandidate> cs = p.candidates();
    assertThat(cs).isNotEmpty();
    assertThat(cs).anyMatch(PipelineNameFinder.PreparedCandidate::certain).anyMatch(c -> !c.certain());
    for (PipelineNameFinder.PreparedCandidate c : cs) {
      Block b = p.document().blocks().stream().filter(x -> x.id().equals(c.blockId())).findFirst().orElseThrow();
      assertThat(CodePoints.slice(b.text(), c.start(), c.end())).isEqualTo(c.verbatim());
    }

    // a judge that rejects everything leaves exactly the certain names, in candidate order
    CandidateJudge no = new CandidateJudge() {
      @Override
      public String name() {
        return "no";
      }

      @Override
      public JudgeVerdict judge(ParsedCandidate c, CandidateFeatures feat) {
        return new JudgeVerdict("no", 0, false, null);
      }
    };
    FinderResult r = f.finish(p, no);
    assertThat(r.mentions()).extracting(Mention::verbatim)
        .containsExactlyElementsOf(cs.stream().filter(PipelineNameFinder.PreparedCandidate::certain)
            .map(PipelineNameFinder.PreparedCandidate::verbatim).toList());
    assertThat(r.mentions()).extracting(Mention::name)
        .containsExactlyElementsOf(cs.stream().filter(PipelineNameFinder.PreparedCandidate::certain)
            .map(PipelineNameFinder.PreparedCandidate::name).toList());
  }

  /** A judge that accepts every candidate, or every candidate but the uninomials. */
  private static CandidateJudge judgeAll(boolean rejectUninomials) {
    return rejecting(c -> rejectUninomials && c.kind() == NameKind.UNINOMIAL);
  }

  /** A judge that rejects exactly the candidates {@code reject} picks. */
  private static CandidateJudge rejecting(java.util.function.Predicate<ParsedCandidate> reject) {
    return new CandidateJudge() {
      @Override
      public String name() {
        return "rejecting";
      }

      @Override
      public JudgeVerdict judge(ParsedCandidate c, CandidateFeatures feat) {
        boolean ok = !reject.test(c);
        return new JudgeVerdict(name(), ok ? 1 : 0, ok, null);
      }
    };
  }

  /** A block whose spans of {@code italics} are italic, each at its first occurrence. */
  private static Block italicBlock(String id, String text, String... italics) {
    List<StyleSpan> spans = new ArrayList<>();
    for (String w : italics) spans.add(new StyleSpan(text.indexOf(w), text.indexOf(w) + w.length(), Style.ITALIC));
    return new Block(id, BlockType.PARAGRAPH, 0, text, spans, List.of());
  }

  @Test
  void expansionFromARejectedSourceStaysWhenTheGenusIsVouchedForElsewhere() {
    // the nearest source "Sousa plumbea" is rejected, but the document has the accepted "Sousa chinensis"
    Document d = doc(italicBlock("b1", "Sousa chinensis lives in rivers.", "Sousa chinensis"),
        italicBlock("b2", "Unlike Sousa plumbea, it eats S. cerevisiae.", "Sousa plumbea", "S. cerevisiae"));
    PipelineNameFinder f = finder(new RecordedGnfinder().nothingIn(d));
    FinderResult r = f.finish(f.prepare(d, FinderOptions.defaults()), rejecting(c -> c.c().verbatim().equals("Sousa plumbea")));
    assertThat(r.mentions()).extracting(Mention::verbatim).contains("Sousa chinensis").doesNotContain("Sousa plumbea");
    Mention m = r.mentions().stream().filter(x -> x.verbatim().equals("S. cerevisiae")).findFirst().orElseThrow();
    assertThat(m.name()).isEqualTo("Sousa cerevisiae");
    assertThat(m.kind()).isEqualTo(NameKind.ABBREVIATED);
    assertThat(m.hints()).as("its source is no mention").doesNotContainKey("expandedFrom");
  }

  @Test
  void expansionsDoNotVouchForEachOther() {
    // both abbreviations take the rejected lone "Sousa"; neither expansion vouches for the other's genus
    String text = "Yeast (S. cerevisiae) was grown, as Sousa recommends. Again S. cerevisiae grew.";
    int second = text.lastIndexOf("S. cerevisiae");
    Document d = doc(block("b1", BlockType.PARAGRAPH, text, new StyleSpan(7, 20, Style.ITALIC),
        new StyleSpan(text.indexOf("Sousa"), text.indexOf("Sousa") + 5, Style.ITALIC),
        new StyleSpan(second, second + 13, Style.ITALIC)));
    PipelineNameFinder f = finder(new RecordedGnfinder().nothingIn(d));
    FinderResult r = f.finish(f.prepare(d, FinderOptions.defaults()), judgeAll(true));
    List<Mention> abbrs = r.mentions().stream().filter(x -> x.verbatim().equals("S. cerevisiae")).toList();
    assertThat(abbrs).hasSize(2).allSatisfy(m -> {
      assertThat(m.name()).isEqualTo("S. cerevisiae");
      assertThat(m.hints()).doesNotContainKey("expandedFrom");
    });
  }

  @Test
  void expansionFromARejectedSourceIsUndone() {
    // production: "S. cerevisiae" became "Sousa cerevisiae" after the surname Sousa; here the source follows the abbreviation
    String text = "Yeast (S. cerevisiae) was grown, as Sousa recommends.";
    Document d = doc(block("b1", BlockType.PARAGRAPH, text, new StyleSpan(7, 20, Style.ITALIC),
        new StyleSpan(text.indexOf("Sousa"), text.indexOf("Sousa") + 5, Style.ITALIC)));
    PipelineNameFinder f = finder(new RecordedGnfinder().nothingIn(d));
    PipelineNameFinder.Prepared prepared = f.prepare(d, FinderOptions.defaults());
    assertThat(prepared.candidates()).extracting(PipelineNameFinder.PreparedCandidate::name)
        .as("the italic lone genus is a source").contains("Sousa", "Sousa cerevisiae");

    FinderResult r = f.finish(prepared, judgeAll(true));
    assertThat(r.mentions()).extracting(Mention::name).doesNotContain("Sousa");
    Mention m = r.mentions().stream().filter(x -> x.verbatim().equals("S. cerevisiae")).findFirst().orElseThrow();
    assertThat(m.name()).isEqualTo("S. cerevisiae");
    assertThat(m.hints()).containsEntry("canonical", "S. cerevisiae").doesNotContainKey("expandedFrom");
    assertThat(m.kind()).isEqualTo(NameKind.ABBREVIATED);
    // just as an abbreviation that never had a source
    Document alone = doc(block("b1", BlockType.PARAGRAPH, "Yeast (S. cerevisiae) was grown.", new StyleSpan(7, 20, Style.ITALIC)));
    Mention never = finder(new RecordedGnfinder().nothingIn(alone)).find(alone, FinderOptions.defaults()).mentions().getFirst();
    assertThat(List.of(m.name(), m.hints(), m.kind(), m.rank())).isEqualTo(List.of(never.name(), never.hints(), never.kind(), never.rank()));

    // an accepted source keeps the expansion
    FinderResult kept = f.finish(prepared, judgeAll(false));
    Mention source = kept.mentions().stream().filter(x -> x.verbatim().equals("Sousa")).findFirst().orElseThrow();
    Mention expanded = kept.mentions().stream().filter(x -> x.verbatim().equals("S. cerevisiae")).findFirst().orElseThrow();
    assertThat(expanded.name()).isEqualTo("Sousa cerevisiae");
    assertThat(expanded.hints()).containsEntry("expandedFrom", source.id());
  }

  private static FinderResult withoutTiming(FinderResult r) {
    Map<String, String> d = new java.util.LinkedHashMap<>(r.diagnostics());
    d.remove("gnfinderMs");
    return new FinderResult(r.info(), r.mentions(), r.acts(), r.contexts(), r.rejected(), d);
  }

  @Test
  void emptyDocumentYieldsEmptyResult() {
    RecordedGnfinder gn = new RecordedGnfinder();
    PipelineNameFinder f = finder(gn);
    for (Document d : List.of(doc(), doc(block("b1", BlockType.PARAGRAPH, "")),
        doc(block("b1", BlockType.PARAGRAPH, ""), block("b2", BlockType.PARAGRAPH, "  ")))) {
      FinderResult r = f.find(d, new FinderOptions(true, null));
      assertThat(r.mentions()).isEmpty();
      assertThat(r.acts()).isEmpty();
      assertThat(r.contexts()).isEmpty();
      assertThat(r.rejected()).isEmpty();
      assertThat(r.info()).isEqualTo(f.info());
    }
    assertThat(gn.calls).as("gnfinder must not be called").hasValue(0);
  }

  @Test
  void configHashIsStableAndSensitive() {
    PipelineConfig a = PipelineConfig.defaults();
    PipelineConfig b = PipelineConfig.defaults();
    assertThat(a.configHash()).isEqualTo(b.configHash()).matches("[0-9a-f]{64}");

    // the same weights given in another key order hash the same
    ObjectNode weights = FinderJson.mapper().createObjectNode();
    List<String> keys = new ArrayList<>(a.judgeWeights().keySet());
    java.util.Collections.reverse(keys);
    keys.forEach(k -> weights.put(k, a.judgeWeights().get(k)));
    ObjectNode override = FinderJson.mapper().createObjectNode();
    override.set("judgeWeights", weights);
    assertThat(a.withOverrides(override.toString()).configHash()).isEqualTo(a.configHash());

    PipelineConfig c = a.withOverrides("{\"judgeThreshold\": 0.6}");
    assertThat(a.judgeThreshold()).isNotEqualTo(0.6);
    assertThat(c.judgeThreshold()).isEqualTo(0.6);
    assertThat(c.configHash()).isNotEqualTo(a.configHash());
    assertThat(a.withOverrides("{\"judgeWeights\": {\"italic\": 1.25}}").configHash()).isNotEqualTo(a.configHash());

    PipelineNameFinder f = finder(new RecordedGnfinder());
    FinderInfo info = f.info();
    assertThat(info.name()).isEqualTo("pipeline").isEqualTo(PipelineNameFinder.NAME);
    assertThat(info.version()).isEqualTo("dev"); // no jar manifest on the test class path
    assertThat(info.configHash()).isEqualTo(a.configHash());
    assertThat(info.dictionaryKey()).isEqualTo("fixture-1");
  }

  @Test
  void overridesMergeIntoDefaultsAndRejectTypos() {
    PipelineConfig c = PipelineConfig.load("{\"judgeWeights\": {\"italic\": 1.25}, \"actMaxDistance\": 10}");
    PipelineConfig d = PipelineConfig.defaults();
    assertThat(c.judgeWeights()).containsEntry("italic", 1.25).hasSameSizeAs(d.judgeWeights());
    assertThat(c.actMaxDistance()).isEqualTo(10);
    assertThat(c.judgeBias()).isEqualTo(d.judgeBias());
    assertThat(d.actMaxDistance()).isEqualTo(40);
    // SHAPE stays off in the defaults until it replaces GNFINDER (docs/archive/replace-gnfinder-results.md)
    assertThat(d.enabledGenerators()).containsExactlyInAnyOrder(Generator.OTU, Generator.GNFINDER, Generator.DICTIONARY,
        Generator.SUFFIX, Generator.ITALIC, Generator.TAXON_MARKUP);
    assertThat(d.llmJudgeEnabled()).isFalse();
    assertThatThrownBy(() -> PipelineConfig.load("{\"judgeTreshold\": 0.6}")).isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("judgeTreshold");
    assertThatThrownBy(() -> new PipelineNameFinder(d.withOverrides("{\"judgeWeights\": {\"itallic\": 1}}"), new RecordedGnfinder(), DICT, PARSER))
        .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("itallic");
  }

  @Test
  void llmJudgeEnabledFailsFast() {
    PipelineConfig d = PipelineConfig.defaults();
    assertThatThrownBy(() -> d.withOverrides("{\"llmJudgeEnabled\": true}"))
        .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("LLM judge not implemented");
    assertThatThrownBy(() -> d.withOverrides("{\"llmJudgeEnabled\": \"yes\"}"))
        .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("LLM judge not implemented");
    assertThatThrownBy(() -> d.withOverrides("{\"llmJudgeEnabled\": null}"))
        .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("LLM judge not implemented");
    assertThatThrownBy(() -> new PipelineConfig(d.judgeWeights(), d.judgeBias(), d.judgeThreshold(), d.certainOdds(),
        d.maxChunkCodePoints(), d.actMaxDistance(), d.enabledGenerators(), true, d.epoch(), d.lexicon(),
        d.speciesEpithetRule(), d.products()))
        .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("LLM judge not implemented");
  }

  @Test
  void enabledGeneratorsFilterByEmittedGenerator() {
    // MarkupGenerator emits ITALIC and TAXON_MARKUP: it runs if either is enabled and only enabled kinds pass
    Block b = block("b1", BlockType.PARAGRAPH, "We saw Ophelia and Opheliidae today.",
        new StyleSpan(7, 14, Style.ITALIC), new StyleSpan(19, 29, Style.TAXON_NAME));
    RecordedGnfinder gn = new RecordedGnfinder();
    PipelineConfig markupOnly = PipelineConfig.defaults().withOverrides("{\"enabledGenerators\": [\"TAXON_MARKUP\"]}");
    FinderResult r = finder(markupOnly, gn).find(doc(b), FinderOptions.defaults());
    assertThat(r.mentions()).extracting(Mention::verbatim).containsExactly("Opheliidae");
    assertThat(r.mentions().get(0).evidence().generators()).containsExactly(Generator.TAXON_MARKUP);

    // an italic-only uninomial is rejected by the tuned judge, so look at the rejected candidates too
    PipelineConfig italicOnly = PipelineConfig.defaults().withOverrides("{\"enabledGenerators\": [\"ITALIC\"]}");
    r = finder(italicOnly, gn).find(doc(b), new FinderOptions(true, null));
    List<Mention> all = new ArrayList<>(r.mentions());
    all.addAll(r.rejected());
    assertThat(all).extracting(Mention::verbatim).containsExactly("Ophelia");
    assertThat(all.get(0).evidence().generators()).containsExactly(Generator.ITALIC);
    assertThat(gn.calls).as("gnfinder disabled").hasValue(0);
    assertThat(r.diagnostics()).containsEntry("gnfinderMs", "0");
  }

  @Test
  void misalignedGnfinderNamesAreCountedAndDropped() {
    String text = "Ophelia limacina lives here.";
    GnName wrong = new GnName(2, "Ophelia limacinx", "Ophelia limacinx", null, 11.0, 0, 16, null, "NO_ANNOT");
    RecordedGnfinder gn = new RecordedGnfinder().answer(text, new GnfinderResponse(Map.of(), List.of(wrong)));
    PipelineConfig gnOnly = PipelineConfig.defaults().withOverrides("{\"enabledGenerators\": [\"GNFINDER\"]}");
    FinderResult r = finder(gnOnly, gn).find(doc(block("b1", BlockType.PARAGRAPH, text)), FinderOptions.defaults());
    assertThat(r.mentions()).isEmpty();
    assertThat(r.diagnostics()).containsEntry("gnfinderMisaligned", "1").containsEntry("candidates", "0");
  }

  @Test
  void concurrentCallsGiveTheSameResults() throws Exception {
    RecordedGnfinder gn = new RecordedGnfinder("zookeys-218447-excerpt", "major-italic", "major-sentence");
    PipelineNameFinder f = finder(gn);
    List<Document> docs = List.of(zookeys(),
        doc(block("b1", BlockType.PARAGRAPH, "Major sp. was collected.", new StyleSpan(0, 5, Style.ITALIC))),
        doc(block("b1", BlockType.ABSTRACT, "Major changes in soil fauna were observed.")));
    List<FinderResult> expected = docs.stream().map(d -> f.find(d, new FinderOptions(true, null))).toList();
    ExecutorService pool = Executors.newFixedThreadPool(6);
    try {
      List<Future<Boolean>> runs = new ArrayList<>();
      for (int i = 0; i < 30; i++) {
        int k = i % docs.size();
        runs.add(pool.submit(() -> same(expected.get(k), f.find(docs.get(k), new FinderOptions(true, null)))));
      }
      for (Future<Boolean> run : runs) assertThat(run.get()).isTrue();
    } finally {
      pool.shutdownNow();
    }
  }

  /** Equal apart from the timing diagnostic. */
  private static boolean same(FinderResult a, FinderResult b) {
    Map<String, String> da = new HashMap<>(a.diagnostics());
    Map<String, String> db = new HashMap<>(b.diagnostics());
    da.remove("gnfinderMs");
    db.remove("gnfinderMs");
    return a.mentions().equals(b.mentions()) && a.acts().equals(b.acts()) && a.contexts().equals(b.contexts())
        && a.rejected().equals(b.rejected()) && da.equals(db);
  }

  /** The finder without gnfinder: the dictionary, suffix and markup generators only. */
  private static PipelineNameFinder withoutGnfinder() {
    PipelineConfig cfg = PipelineConfig.defaults().withOverrides(
        "{\"enabledGenerators\": [\"OTU\", \"DICTIONARY\", \"SUFFIX\", \"ITALIC\", \"TAXON_MARKUP\"]}");
    return new PipelineNameFinder(cfg, null, DICT, PARSER);
  }

  /** The one candidate of an italic name in plain text, accepted or not: what the parser made of the span. */
  private static Mention onlyItalicMention(String text) {
    Document d = doc(block("b1", BlockType.PARAGRAPH, "We studied " + text + " here.",
        new StyleSpan(11, 11 + text.codePointCount(0, text.length()), Style.ITALIC)));
    FinderResult r = withoutGnfinder().find(d, new FinderOptions(true, null));
    assertThat(r.diagnostics()).containsEntry("unparsed", "0");
    List<Mention> all = new ArrayList<>(r.mentions());
    all.addAll(r.rejected());
    assertThat(all).as(text).hasSize(1);
    Mention m = all.get(0);
    assertThat(m.verbatim()).isEqualTo(text);
    return m;
  }

  @Test
  void infragenericQualifiedAndHybridNamesSurviveTheParser() {
    assertThat(onlyItalicMention("Lepiota sect. Lepiota").kind()).isEqualTo(NameKind.INFRAGENERIC);
    Mention cf = onlyItalicMention("Trimeresurus cf. stejnegeri");
    assertThat(cf.name()).isEqualTo("Trimeresurus stejnegeri");
    assertThat(cf.qualifier()).isEqualTo("cf.");
    assertThat(onlyItalicMention("Salix × fragilis").name()).isEqualTo("Salix × fragilis");
  }

  @Test
  void everyNewGrammarFormSurvivesTheParser() {
    assertThat(onlyItalicMention("Solenopsis gr. pygmaea").qualifier()).isEqualTo("gr.");
    assertThat(onlyItalicMention("Solenopsis gr. pygmaea").name()).isEqualTo("Solenopsis pygmaea");
    assertThat(onlyItalicMention("Trimeresurus cf stejnegeri").name()).isEqualTo("Trimeresurus stejnegeri");
    assertThat(onlyItalicMention("Scutellaria Ser. Javanicae").kind()).isEqualTo(NameKind.INFRAGENERIC);
    assertThat(onlyItalicMention("Conocybe section Pilosellae").kind()).isEqualTo(NameKind.INFRAGENERIC);
    assertThat(onlyItalicMention("Entoloma subg. Cubospora").kind()).isEqualTo(NameKind.INFRAGENERIC);
    assertThat(onlyItalicMention("Salix x fragilis").name()).isEqualTo("Salix x fragilis");
    assertThat(onlyItalicMention("Rosa canina nothovar. glandulosa").kind()).isEqualTo(NameKind.TRINOMIAL);
    assertThat(onlyItalicMention("C. subgenus Telamonia").verbatim()).isEqualTo("C. subgenus Telamonia");
    assertThat(onlyItalicMention("C. (Dizygomyza) luctuosa").kind()).isEqualTo(NameKind.ABBREVIATED);
  }

  @Test
  void newGrammarFormsInPlainTextThroughTheDictionary() {
    for (String text : List.of("Carabus cf. nigrus", "Carabus cf nigrus", "Rosa canina nothovar. glandulosa")) {
      Document d = doc(block("b1", BlockType.PARAGRAPH, "We studied " + text + " here."));
      FinderResult r = withoutGnfinder().find(d, new FinderOptions(true, null));
      assertThat(r.diagnostics()).as(text).containsEntry("unparsed", "0");
      List<Mention> all = new ArrayList<>(r.mentions());
      all.addAll(r.rejected());
      assertThat(all).as(text).extracting(Mention::verbatim).containsExactly(text);
    }
  }

  /** The finder with SHAPE instead of gnfinder. */
  private static PipelineNameFinder withShape() {
    PipelineConfig cfg = PipelineConfig.defaults().withOverrides(
        "{\"enabledGenerators\": [\"OTU\", \"SHAPE\", \"DICTIONARY\", \"SUFFIX\", \"ITALIC\", \"TAXON_MARKUP\"]}");
    return new PipelineNameFinder(cfg, null, DICT, PARSER);
  }

  /** The names of the mentions that bypassed the judge. */
  private static List<String> certainNames(FinderResult r) {
    return r.mentions().stream().filter(m -> m.evidence().judge() == null).map(Mention::name).toList();
  }

  private static FinderResult shapeRun(String text) {
    return withShape().find(doc(block("b1", BlockType.PARAGRAPH, text)), FinderOptions.defaults());
  }

  @Test
  void shapeGivesFullSupportToANewSpeciesOfAKnownGenus() {
    FinderResult r = shapeRun("Carabus yuelingensis sp. nov. (Coleoptera: Carabidae) is new.");
    assertThat(certainNames(r)).contains("Carabus yuelingensis");
    Mention m = named(r, "Carabus yuelingensis").get(0);
    assertThat(r.acts()).anyMatch(a -> a.type() == ActType.SP_NOV && a.mentionId().equals(m.id()));
  }

  @Test
  void shapeAndTheDictionaryTogetherCertifyAColBinomial() {
    assertThat(certainNames(shapeRun("We found Carabus nigrus here."))).contains("Carabus nigrus");
  }

  @Test
  void anAbbreviationWithACommonWordEpithetIsDroppedWithShapeToo() {
    Document d = new Document("d", "es", List.of(block("b1", BlockType.PARAGRAPH, "Nombre propuesto por L. es un género.")),
        Map.of());
    FinderResult r = withShape().find(d, new FinderOptions(true, null));
    assertThat(r.mentions()).extracting(Mention::verbatim).doesNotContain("L. es");
    assertThat(r.rejected()).extracting(Mention::verbatim).doesNotContain("L. es");
  }

  @Test
  void anUnknownBinomialIsJudgedUnlessANewNameActFollows() {
    assertThat(certainNames(shapeRun("We found Durabilispora carpatica here."))).doesNotContain("Durabilispora carpatica");
    assertThat(certainNames(shapeRun("Durabilispora carpatica gen. et sp. nov. is new."))).contains("Durabilispora carpatica");
  }

  @Test
  void aLoneGenusGetsDocumentSupportFromABinomialOfIt() {
    Document d = doc(block("b1", BlockType.PARAGRAPH, "Carabus is a genus. We found Carabus nigrus here, in a carabus case."));
    PipelineNameFinder.PreparedCandidate lone = withShape().prepare(d, FinderOptions.defaults()).candidates().stream()
        .filter(c -> c.verbatim().equals("Carabus")).findFirst().orElseThrow();
    assertThat(lone.features().docSupport()).isTrue();
    assertThat(lone.features().docLowercase()).isTrue();
    assertThat(ThresholdJudge.FEATURES).contains("docSupport", "docLowercase");
  }

  @Test
  void shapeOnlyCandidatesDoNotCountForTheNameDensity() {
    Document d = doc(block("b1", BlockType.PARAGRAPH,
        "Zorblax species, Quimbly species, Frandor species and Plinthar species met Carabus nigrus there."));
    double without = withoutGnfinder().prepare(d, FinderOptions.defaults()).candidates().stream()
        .filter(c -> c.name().equals("Carabus nigrus")).findFirst().orElseThrow().features().docNameDensity();
    List<PipelineNameFinder.PreparedCandidate> withShape = withShape().prepare(d, FinderOptions.defaults()).candidates();
    assertThat(withShape).hasSizeGreaterThan(1);
    double with = withShape.stream().filter(c -> c.name().equals("Carabus nigrus")).findFirst().orElseThrow().features()
        .docNameDensity();
    assertThat(with).isEqualTo(without);
  }

  @Test
  void enabledGeneratorsSetIsNormalised() {
    PipelineConfig c = PipelineConfig.defaults().withOverrides("{\"enabledGenerators\": [\"SUFFIX\", \"DICTIONARY\"]}");
    assertThat(c.enabledGenerators()).isEqualTo(EnumSet.of(Generator.DICTIONARY, Generator.SUFFIX));
    assertThat(PipelineConfig.defaults().withOverrides("{\"enabledGenerators\": [\"DICTIONARY\", \"SUFFIX\"]}").configHash())
        .isEqualTo(c.configHash());
  }

  @Test
  void otuMentionsAreCertainAndUnjudged() {
    Document d = doc(block("b1", BlockType.PARAGRAPH, "Specimens of BOLD: AAB2345 and SH1556109.08FU occur."),
        block("b2", BlockType.REFERENCE, "UNITE https://doi.org/10.15156/BIO/SH1556109.08FU"));
    FinderResult r = finder(new RecordedGnfinder().nothingIn(d)).find(d, new FinderOptions(true, null));
    List<Mention> otu = r.mentions().stream().filter(m -> m.kind() == NameKind.OTU).toList();
    assertThat(otu).extracting(Mention::name).containsExactly("BOLD:AAB2345", "SH1556109.08FU", "SH1556109.08FU");
    assertThat(otu).extracting(m -> m.hints().get("scheme")).containsExactly("BOLD_BIN", "UNITE_SH", "UNITE_SH");
    assertThat(otu).extracting(Mention::blockId).containsExactly("b1", "b1", "b2");
    assertThat(otu).allSatisfy(m -> {
      assertThat(m.confidence()).isEqualTo(1.0);
      assertThat(m.rank()).isNull();
      assertThat(m.authorship()).isNull();
      assertThat(m.qualifier()).isNull();
      assertThat(m.evidence().judge()).isNull();
      assertThat(m.evidence().generators()).containsExactly(Generator.OTU);
      assertThat(m.actId()).isNull();
    });
    assertThat(otu.get(0).verbatim()).isEqualTo("BOLD: AAB2345");
    assertThat(r.rejected().stream().filter(m -> m.kind() == NameKind.OTU)).isEmpty();
    assertThat(r.mentions()).extracting(Mention::id).containsExactly("m1", "m2", "m3");
  }

  @Test
  void binNextToANameLeavesTheNameAlone() {
    String plain = "Carabus sp. here.";
    String withBin = "Carabus sp. BOLD:AAB2345 here.";
    GnName gnName = new GnName(1, "Carabus", "Carabus", null, 9.0, 0, 7, null, "NO_ANNOT");
    Document d1 = doc(block("b1", BlockType.PARAGRAPH, plain, new StyleSpan(0, 7, Style.ITALIC)));
    Document d2 = doc(block("b1", BlockType.PARAGRAPH, withBin, new StyleSpan(0, 7, Style.ITALIC)));
    FinderResult r1 = finder(new RecordedGnfinder().answer(plain, new GnfinderResponse(Map.of(), List.of(gnName)))).find(d1, FinderOptions.defaults());
    FinderResult r2 = finder(new RecordedGnfinder().answer(withBin, new GnfinderResponse(Map.of(), List.of(gnName)))).find(d2, FinderOptions.defaults());
    assertThat(r1.mentions()).extracting(Mention::name).contains("Carabus");
    List<Mention> names = r2.mentions().stream().filter(m -> m.kind() != NameKind.OTU).toList();
    assertThat(names).extracting(m -> m.verbatim() + "|" + m.name() + "|" + m.kind() + "|" + m.confidence())
        .containsExactlyElementsOf(r1.mentions().stream().map(m -> m.verbatim() + "|" + m.name() + "|" + m.kind() + "|" + m.confidence()).toList());
    assertThat(r2.mentions().stream().filter(m -> m.kind() == NameKind.OTU)).hasSize(1);
  }

  // ---- ZooKeys label transcriptions: " \ " separates the lines of a label (doi:10.3897/zookeys.340.5470)

  /** The label excerpt as the TEI converter gives it; gnfinder's recorded answer is for the text with spaces instead. */
  private static final String LABEL = "Telephorus coelestis: Lectotype ♂ (NHMB): without locality information, [h]\"coelestis ♂\", "
      + "[h]\"♂\", [h]\"Themus \\ (Telephorops) \\ coelestis \\";

  @Test
  void labelBackslashesAreSpacesForTheGeneratorsOnly() {
    String masked = LABEL.replace('\\', ' ');
    // gnfinder v1.4.0 on the masked text: the quote before "Themus" hides the name from it, the dictionary finds it
    RecordedGnfinder gn = new RecordedGnfinder().answer(masked, new GnfinderResponse(Map.of(), List.of(
        new GnName(2, "Telephorus coelestis:", "Telephorus coelestis", null, 12.219, 0, 21, null, "NO_ANNOT"),
        new GnName(1, "(Telephorops)", "Telephorops", null, 4.957, 111, 124, null, "NO_ANNOT"))));
    FinderResult r = finder(gn).find(doc(block("b1", BlockType.CAPTION, LABEL)), new FinderOptions(true, null));
    assertThat(gn.calls.get()).as("gnfinder got the masked text of the same length").isEqualTo(1);
    List<Mention> all = new ArrayList<>(r.mentions());
    all.addAll(r.rejected());
    Mention m = all.stream().filter(x -> x.verbatim().startsWith("Themus")).findFirst().orElseThrow();
    assertThat(m.verbatim()).isEqualTo("Themus \\ (Telephorops) \\ coelestis");
    assertThat(CodePoints.slice(LABEL, m.start(), m.end())).isEqualTo(m.verbatim());
    assertThat(m.name()).isEqualTo("Themus (Telephorops) coelestis");
    assertThat(m.kind()).isEqualTo(NameKind.BINOMIAL);
    assertThat(r.mentions()).as("accepted").contains(m);
    assertThat(all).allSatisfy(x -> {
      assertThat(CodePoints.slice(LABEL, x.start(), x.end())).isEqualTo(x.verbatim());
      assertThat(x.name()).doesNotContain("\\");
    });
  }

  @Test
  void labelNameSeenByGnfinderIsCertain() {
    String text = "Lectotype of Themus \\ (Telephorops) \\ coelestis \\ Gorh. \\ det. W. Wittmer";
    String masked = text.replace('\\', ' ');
    // gnfinder v1.4.0 on the masked text
    RecordedGnfinder gn = new RecordedGnfinder().answer(masked, new GnfinderResponse(Map.of(), List.of(
        new GnName(2, "Themus   (Telephorops)   coelestis", "Themus coelestis", null, 11.337, 13, 47, null, "NO_ANNOT"),
        new GnName(1, "(Telephorops)", "Telephorops", null, 4.957, 22, 35, null, "NO_ANNOT"))));
    FinderResult r = finder(gn).find(doc(block("b1", BlockType.CAPTION, text)), FinderOptions.defaults());
    Mention m = r.mentions().stream().filter(x -> x.verbatim().startsWith("Themus")).findFirst().orElseThrow();
    assertThat(m.verbatim()).isEqualTo("Themus \\ (Telephorops) \\ coelestis");
    assertThat(m.start()).isEqualTo(13);
    assertThat(m.end()).isEqualTo(47);
    assertThat(m.name()).doesNotContain("\\").startsWith("Themus").endsWith("coelestis");
    assertThat(m.evidence().judge()).as("certain").isNull();
    assertThat(m.evidence().generators()).contains(Generator.GNFINDER, Generator.DICTIONARY);
    assertThat(m.authorship()).isEqualTo("Gorh.");
  }

  @Test
  void preparedCandidatesKeepTheSourceVerbatim() {
    String masked = LABEL.replace('\\', ' ');
    RecordedGnfinder gn = new RecordedGnfinder().answer(masked, new GnfinderResponse(Map.of(), List.of()));
    PipelineNameFinder.Prepared p = finder(gn).prepare(doc(block("b1", BlockType.CAPTION, LABEL)), FinderOptions.defaults());
    assertThat(p.document().blocks().get(0).text()).isEqualTo(LABEL);
    assertThat(p.candidates()).filteredOn(c -> c.verbatim().startsWith("Themus")).singleElement().satisfies(c -> {
      assertThat(c.verbatim()).isEqualTo("Themus \\ (Telephorops) \\ coelestis");
      assertThat(c.name()).isEqualTo("Themus (Telephorops) coelestis");
    });
  }
}

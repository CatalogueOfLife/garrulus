package org.catalogueoflife.garrulus.finder.pipeline;

import org.catalogueoflife.garrulus.finder.api.Block;
import org.catalogueoflife.garrulus.finder.api.BlockType;
import org.catalogueoflife.garrulus.finder.api.Document;
import org.catalogueoflife.garrulus.finder.api.Generator;
import org.catalogueoflife.garrulus.finder.api.NameKind;
import org.catalogueoflife.garrulus.finder.dict.ColDictionary;
import org.catalogueoflife.garrulus.finder.dict.ColDictionaryBuilder;
import org.catalogueoflife.garrulus.finder.dict.CommonWords;
import org.catalogueoflife.garrulus.finder.dict.DictHit;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.io.StringReader;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

class AllCapsNamesTest {
  private static final String HEADER = "col:ID\tcol:status\tcol:scientificName\tcol:rank\tcol:uninomial\tcol:genericName\t"
      + "col:infragenericEpithet\tcol:specificEpithet\tcol:infraspecificEpithet\tcol:code\tcol:genus\tcol:family\tcol:order\t"
      + "col:class\tcol:kingdom\tclb:taxGroup\n";
  private static final String ROWS = """
      1\taccepted\tPeganum L.\tgenus\tPeganum\t\t\t\t\tbotanical\t\tNitrariaceae\t\t\tPlantae\t
      2\taccepted\tPeganum harmala L.\tspecies\t\tPeganum\t\tharmala\t\tbotanical\tPeganum\tNitrariaceae\t\t\tPlantae\t
      3\tsynonym\tHarmala Mill.\tgenus\tHarmala\t\t\t\t\tbotanical\t\t\t\t\tPlantae\t
      4\taccepted\tCarabus Linnaeus, 1758\tgenus\tCarabus\t\t\t\t\tzoological\t\tCarabidae\t\t\tAnimalia\t
      5\taccepted\tCarabus nigrus Smith, 1900\tspecies\t\tCarabus\t\tnigrus\t\tzoological\tCarabus\tCarabidae\t\t\tAnimalia\t
      """;
  private static ColDictionary dict;

  @BeforeAll
  static void load() throws Exception {
    dict = ColDictionaryBuilder.fromNameUsageTsv(new StringReader(HEADER + ROWS), "t", CommonWords.load(Set.of("en")));
  }

  private static Document doc(String text) {
    return new Document("d", "en", List.of(new Block("b1", BlockType.TITLE, 0, text, List.of(), List.of())), Map.of());
  }

  /** A gnfinder candidate of the word at {@code start} of the text, as gnfinder reads an all-caps word: capitalised. */
  private static Candidate gn(String text, String word, double odds) {
    int start = text.indexOf(word);
    String name = word.charAt(0) + word.substring(1).toLowerCase(java.util.Locale.ROOT);
    return new Candidate("b1", start, start + word.length(), word, name, Generator.GNFINDER,
        Map.of("oddsLog10", odds, "cardinality", 1, "annotationNomenType", "NO_ANNOT"));
  }

  private static List<Candidate> join(String text, Candidate... cands) {
    return new AllCapsNames(dict).join(new ArrayList<>(List.of(cands)), doc(text), EnumSet.allOf(Generator.class));
  }

  @Test
  void anAllCapsColPairThatGnfinderSplitIsJoined() {
    String t = "EFFECT OF PEGANUM HARMALA EXTRACTS";
    List<Candidate> out = join(t, gn(t, "PEGANUM", 4.66), gn(t, "HARMALA", 4.16));

    assertThat(out).hasSize(2).allSatisfy(c -> {
      assertThat(c.start()).isEqualTo(10);
      assertThat(c.end()).isEqualTo(25);
      assertThat(c.verbatim()).isEqualTo("PEGANUM HARMALA");
      assertThat(c.name()).isEqualTo("Peganum harmala");
    });
    assertThat(out).extracting(Candidate::generator).containsExactlyInAnyOrder(Generator.GNFINDER, Generator.DICTIONARY);
    Candidate g = out.stream().filter(c -> c.generator() == Generator.GNFINDER).findFirst().orElseThrow();
    assertThat(g.features()).containsEntry("oddsLog10", 4.16).containsEntry("cardinality", 2);
    Candidate d = out.stream().filter(c -> c.generator() == Generator.DICTIONARY).findFirst().orElseThrow();
    assertThat(d.features()).containsEntry("dictHit", DictHit.BINOMIAL).containsEntry("ambiguousWord", false);
  }

  @Test
  void aPairGnfinderSawOnlyInPartIsTheDictionarysAlone() {
    String t = "EFFECT OF PEGANUM HARMALA EXTRACTS";
    List<Candidate> out = join(t, gn(t, "PEGANUM", 4.66));

    assertThat(out).singleElement().satisfies(c -> {
      assertThat(c.generator()).isEqualTo(Generator.DICTIONARY);
      assertThat(c.verbatim()).isEqualTo("PEGANUM HARMALA");
    });
  }

  @Test
  void allCapsWordsThatAreNoColPairStayApart() {
    String t = "PEGANUM AND CARABUS NIGRUS? NO: PEGANUM NIGRUS";
    Candidate peganum = gn(t, "PEGANUM", 4.66);
    List<Candidate> out = join(t, peganum);

    // Carabus nigrus is a pair, Peganum nigrus is not
    assertThat(out).extracting(Candidate::verbatim).containsExactlyInAnyOrder("PEGANUM", "CARABUS NIGRUS");
  }

  @Test
  void textThatIsNotAllCapsIsLeftToTheGenerators() {
    String t = "Peganum harmala, Peganum Harmala and PEGANUM harmala";
    assertThat(join(t)).isEmpty();
  }

  private static Document doc2(String title, String body) {
    return new Document("d", "en", List.of(new Block("t", BlockType.TITLE, 0, title, List.of(), List.of()),
        new Block("p", BlockType.PARAGRAPH, 0, body, List.of(), List.of())), Map.of());
  }

  /** A parsed candidate of {@code verbatim} in the block's text, named {@code name}. */
  private static ParsedCandidate parsed(Document d, String blockId, String verbatim, String name, NameKind kind) {
    String text = d.blocks().stream().filter(b -> b.id().equals(blockId)).findFirst().orElseThrow().text();
    int start = text.codePointCount(0, text.indexOf(verbatim));
    MergedCandidate c = new MergedCandidate(blockId, start, start + verbatim.codePointCount(0, verbatim.length()), verbatim, name,
        Set.of(Generator.GNFINDER), Map.of(), null, null);
    return new ParsedCandidate(c, name, kind, null, null);
  }

  private static final CandidateFeatures F = new CandidateFeatures(false, false, false, 9.0, DictHit.NONE, false, false, 1.0,
      BlockType.PARAGRAPH, false, false, 1, 0, false);

  private static AllCapsNames.Copies copy(Document d, ParsedCandidate... ps) {
    List<CandidateFeatures> fs = new ArrayList<>();
    for (int i = 0; i < ps.length; i++) fs.add(F);
    return new AllCapsNames(dict).copy(List.of(ps), fs, d);
  }

  @Test
  void copiesTakeTheLongestNameAndReadRankMarkersAndSubgenera() {
    Document d = doc2("CARABUS NIGRUS VAR. MONTANUS AND CARABUS (MEGODONTUS) VIOLACEUS",
        "Carabus nigrus, Carabus nigrus var. montanus and Carabus (Megodontus) violaceus.");
    AllCapsNames.Copies r = copy(d,
        parsed(d, "p", "Carabus nigrus", "Carabus nigrus", NameKind.BINOMIAL),
        parsed(d, "p", "Carabus nigrus var. montanus", "Carabus nigrus var. montanus", NameKind.TRINOMIAL),
        parsed(d, "p", "Carabus (Megodontus) violaceus", "Carabus (Megodontus) violaceus", NameKind.BINOMIAL));

    List<ParsedCandidate> title = r.parsed().stream().filter(p -> p.c().blockId().equals("t")).toList();
    assertThat(title).extracting(p -> p.c().verbatim(), p -> p.c().name()).containsExactly(
        org.assertj.core.groups.Tuple.tuple("CARABUS NIGRUS VAR. MONTANUS", "Carabus nigrus var. montanus"),
        org.assertj.core.groups.Tuple.tuple("CARABUS (MEGODONTUS) VIOLACEUS", "Carabus (Megodontus) violaceus"));
    assertThat(r.added()).isEqualTo(2);
    // document order, and each copy points at its source
    assertThat(r.parsed().getFirst().c().verbatim()).isEqualTo("CARABUS NIGRUS VAR. MONTANUS");
    assertThat(r.parsed().get(r.sourceOf()[0]).c().verbatim()).isEqualTo("Carabus nigrus var. montanus");
    assertThat(r.parsed().getFirst().c().features()).containsKey(AllCapsNames.CASE_FROM_SPAN);
  }

  @Test
  void aCopyReplacesTheWordCandidatesInsideItButNotAnIdenticalJoinedPair() {
    Document d = doc2("PEGANUM HARMALA AND OPHELIA YANGI", "Peganum harmala and Ophelia yangi.");
    ParsedCandidate joined = parsed(d, "t", "PEGANUM HARMALA", "Peganum harmala", NameKind.BINOMIAL);
    ParsedCandidate ophelia = parsed(d, "t", "OPHELIA", "Ophelia", NameKind.UNINOMIAL);
    AllCapsNames.Copies r = copy(d, joined, ophelia,
        parsed(d, "p", "Peganum harmala", "Peganum harmala", NameKind.BINOMIAL),
        parsed(d, "p", "Ophelia yangi", "Ophelia yangi", NameKind.BINOMIAL));

    assertThat(r.parsed()).extracting(p -> p.c().verbatim())
        .containsExactly("PEGANUM HARMALA", "OPHELIA YANGI", "Peganum harmala", "Ophelia yangi");
    assertThat(r.parsed().getFirst()).isSameAs(joined);
    assertThat(r.sourceOf()).containsExactly(-1, 3, -1, -1);
    assertThat(r.added()).isEqualTo(1);
    assertThat(r.removed()).isEqualTo(1);
  }

  @Test
  void onlyMixedCaseFullNamesAreSources() {
    Document d = doc2("PEGANUM HARMALA, P. HARMALA", "PEGANUM HARMALA again, and P. harmala.");
    AllCapsNames.Copies r = copy(d,
        parsed(d, "p", "PEGANUM HARMALA", "Peganum harmala", NameKind.BINOMIAL),
        parsed(d, "p", "P. harmala", "Peganum harmala", NameKind.ABBREVIATED));
    assertThat(r.added()).isZero();
    assertThat(r.sourceOf()).containsOnly(-1);
  }

  @Test
  void theDictionaryCandidateNeedsTheDictionaryGenerator() {
    String t = "PEGANUM HARMALA";
    List<Candidate> out = new AllCapsNames(dict).join(new ArrayList<>(List.of(gn(t, "PEGANUM", 4.66), gn(t, "HARMALA", 4.16))),
        doc(t), EnumSet.of(Generator.GNFINDER));
    assertThat(out).singleElement().satisfies(c -> {
      assertThat(c.generator()).isEqualTo(Generator.GNFINDER);
      assertThat(c.name()).isEqualTo("Peganum harmala");
    });
  }
}

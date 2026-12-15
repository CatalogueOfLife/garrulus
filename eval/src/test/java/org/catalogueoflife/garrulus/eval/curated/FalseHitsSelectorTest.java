package org.catalogueoflife.garrulus.eval.curated;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.catalogueoflife.garrulus.eval.curated.FalseHitsSelector.Role;
import org.catalogueoflife.garrulus.eval.curated.FalseHitsSelector.Row;
import org.catalogueoflife.garrulus.finder.api.Block;
import org.catalogueoflife.garrulus.finder.api.BlockType;
import org.catalogueoflife.garrulus.finder.api.Document;
import org.catalogueoflife.garrulus.finder.api.Evidence;
import org.catalogueoflife.garrulus.finder.api.FinderInfo;
import org.catalogueoflife.garrulus.finder.api.FinderResult;
import org.catalogueoflife.garrulus.finder.api.FinderJson;
import org.catalogueoflife.garrulus.finder.api.Generator;
import org.catalogueoflife.garrulus.finder.api.Mention;
import org.catalogueoflife.garrulus.finder.api.NameKind;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

class FalseHitsSelectorTest {
  /** The API's work: b1 TITLE, b2 ABSTRACT, b3 "Methods.", b4 "Indexed in Scopus.", b5 CAPTION, then REFERENCE b6..b45. */
  private static ObjectNode work(String licence) {
    ObjectNode w = FinderJson.mapper().createObjectNode();
    w.put("id", 77);
    w.put("doi", "10.1/x");
    w.put("title", "A survey of fruit crops");
    w.put("abstract", "We surveyed fruit crops in many orchards over three seasons.");
    w.put("language", "en");
    w.put("licence", licence);
    w.put("textLevel", "FULLTEXT");
    ArrayNode text = w.putArray("text");
    block(text, "b1", "TITLE", "A survey of fruit crops");
    block(text, "b2", "ABSTRACT", "We surveyed fruit crops in many orchards over three seasons.");
    block(text, "b3", "PARAGRAPH", "Methods.");
    block(text, "b4", "PARAGRAPH", "Indexed in Scopus.");
    block(text, "b5", "CAPTION", "A map.");
    for (int i = 6; i <= 45; i++) block(text, "b" + i, "REFERENCE", i == 40 ? "A review of Scopus records." : "Ref " + i + ".");
    return w;
  }

  private static void block(ArrayNode text, String id, String type, String s) {
    text.addObject().put("id", id).put("type", type).put("level", 0).put("text", s);
  }

  @Test
  void excerptKeepsCaseBlocksAndCapsReferences() {
    Document d = FalseHitsSelector.excerpt(work("cc-by"), "Scopus", 30);
    List<String> ids = d.blocks().stream().map(Block::id).toList();
    assertThat(d.id()).isEqualTo("garrulus:77");
    assertThat(ids).startsWith("b1", "b2", "b4");
    assertThat(ids).doesNotContain("b3", "b5");
    assertThat(ids.stream().filter(i -> Integer.parseInt(i.substring(1)) >= 6)).hasSize(30).contains("b40", "b6", "b34")
        .doesNotContain("b35");
    assertThat(ids).isSortedAccordingTo(Comparator.comparingInt(i -> Integer.parseInt(i.substring(1))));
    assertThat(d.blocks().get(0).type()).isEqualTo(BlockType.TITLE);
    assertThat(d.blocks().get(1).type()).isEqualTo(BlockType.ABSTRACT);
  }

  @Test
  void theWordMatchesAsAWholeWordInAnyCaseOnly() {
    ObjectNode w = work("cc0");
    ArrayNode text = (ArrayNode) w.get("text");
    ((ObjectNode) text.get(2)).put("text", "Scopusx and xScopus are not it.");
    ((ObjectNode) text.get(4)).put("text", "SCOPUS counts.");
    List<String> ids = FalseHitsSelector.excerpt(w, "Scopus", 0).blocks().stream().map(Block::id).toList();
    assertThat(ids).containsExactly("b1", "b2", "b4", "b5");
  }

  @Test
  void closedLicenceGivesTitleAndAbstractOnly() {
    Document d = FalseHitsSelector.excerpt(work("cc-by-nc-nd"), "Scopus", 30);
    assertThat(d.blocks()).extracting(Block::type).containsExactly(BlockType.TITLE, BlockType.ABSTRACT);
    assertThat(d.blocks().get(0).text()).isEqualTo("A survey of fruit crops");
    assertThat(d.id()).isEqualTo("garrulus:77");
  }

  @Test
  void aWorkWithoutTextIsItsTitleAndAbstract() {
    ObjectNode w = work("cc-by");
    w.remove("text");
    Document d = FalseHitsSelector.excerpt(w, "Scopus", 30);
    assertThat(d.blocks()).extracting(Block::type).containsExactly(BlockType.TITLE, BlockType.ABSTRACT);
  }

  @Test
  void aWorkWithNothingToReadHasNoExcerpt() {
    ObjectNode w = work("cc-by");
    w.remove("text");
    w.remove("abstract");
    assertThat(FalseHitsSelector.excerpt(w, "Scopus", 30)).isNull();
  }

  private static Mention mention(String name, String verbatim) {
    return new Mention("m-" + name, "b1", 0, verbatim.length(), verbatim, name, NameKind.BINOMIAL, null, null, null, 0.9,
        new Evidence(Set.of(Generator.DICTIONARY), null, null), null, null, Map.of());
  }

  @Test
  void draftDropsTheWrongWordOfACase() {
    List<Mention> ms = List.of(mention("Scopus", "Scopus"), mention("Scopus data", "Scopus data"), mention("Betula pendula", "Betula pendula"));
    assertThat(FalseHitsSelector.draft(ms, new Row(1, "Scopus", Role.CASE, "dev", ""))).extracting(Mention::name)
        .containsExactly("Betula pendula");
    assertThat(FalseHitsSelector.draft(ms, new Row(1, "Scopus", Role.COUNTER, "dev", ""))).hasSize(3);
  }

  @Test
  void allCapsVerbatimIsMatchedByItsStoredName() {
    List<Mention> ms = List.of(mention("Osca", "OSCA"), mention("Osca gene", "OSCA gene"), mention("Oscar wilde", "Oscar wilde"));
    assertThat(FalseHitsSelector.draft(ms, new Row(1, "Osca", Role.CASE, "dev", ""))).extracting(Mention::name)
        .containsExactly("Oscar wilde");
    assertThat(FalseHitsSelector.draft(ms, new Row(1, "OSCA", Role.CASE, "dev", ""))).hasSize(1);
  }

  @Test
  void draftMainSubjectsLoseTheWrongWordOfACase() {
    Set<String> main = Set.of("Scopus", "Scopus data", "Betula pendula");
    assertThat(FalseHitsSelector.draftMainSubjects(main, new Row(1, "scopus", Role.CASE, "dev", ""))).containsExactly("Betula pendula");
    assertThat(FalseHitsSelector.draftMainSubjects(main, new Row(1, "Scopus", Role.COUNTER, "dev", ""))).hasSize(3);
  }

  @Test
  void draftTagsKeepOnlyTheRightNamesAndTheirMainSubjects() {
    String text = "Scopus data and Betula pendula.";
    Document doc = new Document("garrulus:5", "en", List.of(new Block("b1", BlockType.TITLE, 0, text, List.of(), List.of())), Map.of());
    Mention scopus = new Mention("m1", "b1", 0, 11, "Scopus data", "Scopus data", NameKind.BINOMIAL, null, null, null, 0.9,
        new Evidence(Set.of(Generator.DICTIONARY), null, null), null, null, Map.of());
    Mention betula = new Mention("m2", "b1", 16, 30, "Betula pendula", "Betula pendula", NameKind.BINOMIAL, null, null, null, 0.9,
        new Evidence(Set.of(Generator.DICTIONARY), null, null), null, null, Map.of());
    FinderResult result = new FinderResult(new FinderInfo("t", "1", "h", null), List.of(scopus, betula), List.of(), List.of(),
        List.of(), Map.of());
    var draft = FalseHitsSelector.draftTags(doc, result, new Row(5, "Scopus", Role.CASE, "dev", ""), Set.of("Scopus data", "Betula pendula"));
    assertThat(draft.names()).extracting(t -> t.mention().name()).containsExactly("Betula pendula");
    assertThat(draft.extras().mainSubjects()).containsExactly("Betula pendula");
  }

  @Test
  void pickCarriesTheStratumSplitAndLicenceOfItsRow() {
    CuratedSelector.Pick open = FalseHitsSelector.pick(work("cc-by"), new Row(77, "Scopus", Role.CASE, "dev", ""), "https://garrulus.app/", 30);
    assertThat(open.docId()).isEqualTo("garrulus:77");
    assertThat(open.stratum()).isEqualTo("FALSEHIT_CASE");
    assertThat(open.split()).isEqualTo("dev");
    assertThat(open.license()).isEqualTo("CC-BY");
    assertThat(open.textRetained()).isTrue();
    assertThat(open.source()).isEqualTo("https://garrulus.app/api/works/77");
    assertThat(open.document().meta()).containsEntry("stratum", "FALSEHIT_CASE");
    assertThat(open.textSha256()).isNotBlank();

    CuratedSelector.Pick closed = FalseHitsSelector.pick(work("cc-by-nc-nd"), new Row(77, "Xenium", Role.COUNTER, "test", ""), "https://garrulus.app", 30);
    assertThat(closed.stratum()).isEqualTo("FALSEHIT_COUNTER");
    assertThat(closed.split()).isEqualTo("test");
    assertThat(closed.license()).isEqualTo("cc-by-nc-nd");
    assertThat(closed.textRetained()).isFalse();
  }

  private static List<Row> read(Path dir, String... lines) throws IOException {
    Path f = dir.resolve("works.tsv");
    Files.write(f, List.of(lines));
    return FalseHitsSelector.read(f);
  }

  private static final String HEADER = "workId\tword\trole\tsplit\tnote";

  @Test
  void readParsesTheRows(@TempDir Path dir) throws IOException {
    List<Row> rows = read(dir, HEADER, "2221327\tMultiplex\tCASE\tdev\tmultiplex PCR panel", "647\tScopus\tCOUNTER\tdev\t", "");
    assertThat(rows).containsExactly(new Row(2221327, "Multiplex", Role.CASE, "dev", "multiplex PCR panel"),
        new Row(647, "Scopus", Role.COUNTER, "dev", ""));
  }

  @Test
  void readRefusesWhatCannotBeRight(@TempDir Path dir) throws IOException {
    assertThatThrownBy(() -> read(dir, HEADER, "1\tA\tMAYBE\tdev\t")).hasMessageContaining("role");
    assertThatThrownBy(() -> read(dir, HEADER, "1\tA\tCASE\ttrain\t")).hasMessageContaining("split");
    assertThatThrownBy(() -> read(dir, HEADER, "x\tA\tCASE\tdev\t")).hasMessageContaining("work id");
    assertThatThrownBy(() -> read(dir, HEADER, "1\tA\tCASE")).hasMessageContaining("5 columns");
    assertThatThrownBy(() -> read(dir, "workId\tword", "1\tA")).hasMessageContaining("header");
    assertThatThrownBy(() -> read(dir, HEADER, "1\tA\tCASE\tdev\t", "1\tB\tCASE\tdev\t")).hasMessageContaining("twice");
    assertThatThrownBy(() -> read(dir, HEADER, "1\tScopus\tCASE\tdev\t", "2\tscopus\tCOUNTER\ttest\t"))
        .hasMessageContaining("one split");
  }
}

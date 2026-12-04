package org.catalogueoflife.garrulus.eval.corpus;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.StringReader;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.catalogueoflife.garrulus.finder.api.ActType;
import org.catalogueoflife.garrulus.finder.api.Block;
import org.catalogueoflife.garrulus.finder.api.BlockType;
import org.catalogueoflife.garrulus.finder.api.Document;
import org.junit.jupiter.api.Test;

class GoldFixesTest {
  // "é" before the names: offsets are code points, and "𝔄" (two UTF-16 units) checks that too
  private static final String TEXT = "𝔄é Aus bus Smith, 1900 sp. nov. (Diptera: Culicidae). Culicidae larvae, Culicidaeformes, "
      + "the subgenus Bus Jones and Virginia opossum (Aus cus) .";

  private static int at(String s, int occ) {
    int i = -1;
    for (int k = 0; k < occ; k++) i = TEXT.indexOf(s, i + 1);
    return TEXT.codePointCount(0, i);
  }

  private static GoldName name(String s, int occ) {
    return new GoldName("b1", at(s, occ), at(s, occ) + s.length(), s, null, null);
  }

  private static GoldDocument doc(List<GoldName> names, List<GoldAct> acts, Set<String> main) {
    Document d = new Document("d1", "en", List.of(new Block("b1", BlockType.ABSTRACT, 0, TEXT, List.of(), List.of())), Map.of());
    return new GoldDocument("d1", "curated", "dev", "CC-BY", true, GoldDocument.textHash(d), d, names, acts, List.of(), main);
  }

  private static GoldDocument apply(GoldDocument d, String tsv) {
    return GoldFixes.apply(List.of(d), GoldFixes.read(new StringReader(tsv))).docs().getFirst();
  }

  private static List<String> spans(GoldDocument d) {
    return d.names().stream().map(n -> n.start() + ":" + n.text() + (n.authorship() == null ? "" : " / " + n.authorship())).toList();
  }

  @Test
  void addWithoutOccurrenceTagsEveryUntaggedWordBoundedOccurrenceInTheBlock() {
    GoldDocument d = doc(List.of(name("Aus bus", 1)), List.of(), Set.of());

    GoldDocument f = apply(d, "docId\top\tblockId\ttext\tocc\tvalue\tnote\n"
        + "# names inside classification parentheses (GUIDELINES §5)\n"
        + "d1\tadd\tb1\tDiptera\t\t\tclassification\n"
        + "d1\tadd\tb1\tCulicidae\t\t\tclassification\n");

    assertThat(spans(f)).containsExactly(at("Aus bus", 1) + ":Aus bus", at("Diptera", 1) + ":Diptera",
        at("Culicidae", 1) + ":Culicidae", at("Culicidae", 2) + ":Culicidae");
  }

  @Test
  void addOfOneOccurrenceCarriesItsAuthorshipAndASecondRunChangesNothing() {
    GoldDocument d = doc(List.of(), List.of(), Set.of());
    String fixes = "d1\tadd\tb1\tBus\t1\tJones\tsubgenus without its rank word\n";

    GoldDocument once = apply(d, fixes);
    GoldFixes.Result twice = GoldFixes.apply(List.of(once), GoldFixes.read(new StringReader(fixes)));

    assertThat(spans(once)).containsExactly(at("Bus", 1) + ":Bus / Jones");
    assertThat(twice.docs().getFirst()).isEqualTo(once);
    assertThat(twice.applied()).isEmpty();
    assertThat(twice.skipped()).hasSize(1);
  }

  @Test
  void addOfAnOccurrenceInsideAnotherGoldNameFails() {
    GoldDocument d = doc(List.of(name("Aus bus", 1)), List.of(), Set.of());

    assertThatThrownBy(() -> apply(d, "d1\tadd\tb1\tbus\t1\t\t\n")).hasMessageContaining("overlaps the gold name \"Aus bus\"");
  }

  @Test
  void genusTagsTheGenusWordOfABinomialAsANameOfItsOwnAndASecondRunChangesNothing() {
    // a new genus introduced together with its species (GUIDELINES section 4): its genus is a name inside the binomial
    GoldDocument d = doc(List.of(name("Aus bus", 1)), List.of(), Set.of());
    String fix = "docId\top\tblockId\ttext\tocc\tvalue\tnote\nd1\tgenus\tb1\tAus bus\t1\t\tgen. et sp. nov.\n";

    GoldDocument f = apply(d, fix);

    assertThat(spans(f)).containsExactly(at("Aus bus", 1) + ":Aus", at("Aus bus", 1) + ":Aus bus");
    assertThat(apply(f, fix)).isEqualTo(f);
    assertThatThrownBy(() -> apply(doc(List.of(), List.of(), Set.of()), fix)).hasMessageContaining("no gold name");
  }

  @Test
  void respanKeepsTheAuthorshipAndRenamesTheActsAndMainSubjectsOfTheOldText() {
    GoldName wide = new GoldName("b1", at("subgenus Bus", 1), at("subgenus Bus", 1) + 12, "subgenus Bus", null, null, "Jones");
    GoldDocument d = doc(List.of(wide), List.of(new GoldAct("b1", at("sp. nov.", 1), at("sp. nov.", 1) + 8, ActType.SP_NOV,
        "subgenus Bus")), Set.of("subgenus Bus"));

    GoldDocument f = apply(d, "d1\trespan\tb1\tsubgenus Bus\t1\tBus\trank word outside the name\n");

    assertThat(spans(f)).containsExactly(at("Bus", 1) + ":Bus / Jones");
    assertThat(f.acts()).extracting(GoldAct::nameText).containsExactly("Bus");
    assertThat(f.mainSubjectNames()).containsExactly("Bus");
  }

  @Test
  void removeDropsEveryGoldNameWithThatTextAndSetsAnAuthorshipOrClearsIt() {
    GoldDocument d = doc(List.of(name("Virginia opossum", 1), name("Aus cus", 1).withAuthorship("sensu Smith")), List.of(), Set.of());

    GoldDocument f = apply(d, "d1\tremove\tb1\tVirginia opossum\t\t\tvernacular\n"
        + "d1\tauthorship\tb1\tAus cus\t1\t\tsensu is no authorship\n");

    assertThat(spans(f)).containsExactly(at("Aus cus", 1) + ":Aus cus");
  }

  @Test
  void removingANameAnActStillPointsAtFails() {
    GoldDocument d = doc(List.of(name("Aus bus", 1)), List.of(new GoldAct("b1", at("sp. nov.", 1), at("sp. nov.", 1) + 8,
        ActType.SP_NOV, "Aus bus")), Set.of());

    assertThatThrownBy(() -> apply(d, "d1\tremove\tb1\tAus bus\t\t\t\n")).hasMessageContaining("act");
  }

  @Test
  void aFixForAnUnknownDocumentOrMissingTextFails() {
    GoldDocument d = doc(List.of(), List.of(), Set.of());

    assertThatThrownBy(() -> apply(d, "d2\tadd\tb1\tDiptera\t\t\t\n")).hasMessageContaining("d2");
    assertThatThrownBy(() -> apply(d, "d1\tadd\tb1\tColeoptera\t\t\t\n")).hasMessageContaining("Coleoptera");
  }
}

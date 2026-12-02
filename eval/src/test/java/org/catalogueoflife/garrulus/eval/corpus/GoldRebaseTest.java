package org.catalogueoflife.garrulus.eval.corpus;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.catalogueoflife.garrulus.finder.api.ActType;
import org.catalogueoflife.garrulus.finder.api.Block;
import org.catalogueoflife.garrulus.finder.api.BlockType;
import org.catalogueoflife.garrulus.finder.api.Document;
import org.catalogueoflife.garrulus.finder.api.RankedName;
import org.junit.jupiter.api.Test;

class GoldRebaseTest {
  private static final String TITLE = "Aus bus sp. nov. (Diptera)";
  // the annotated text: no space after full stops, a keyword line at the end; "𝔄" checks code point offsets
  private static final String OLD = "𝔄 new species, Aus bus sp. nov., was found.It differs from Cus dus.Keywords: Aus";
  private static final String NEW = "𝔄 new species, Aus bus sp. nov., was found. It differs from Cus dus and Eus fus.";

  private static int cp(String text, String s, int occ) {
    int i = -1;
    for (int k = 0; k < occ; k++) i = text.indexOf(s, i + 1);
    return text.codePointCount(0, i);
  }

  private static GoldName name(String block, String text, String s, int occ) {
    return new GoldName(block, cp(text, s, occ), cp(text, s, occ) + s.length(), s, null, null);
  }

  private static GoldDocument annotated(String abstractText, List<GoldName> names) {
    Document d = new Document("d1", "en", List.of(new Block("b1", BlockType.TITLE, 0, TITLE, List.of(), List.of()),
        new Block("b2", BlockType.ABSTRACT, 0, abstractText, List.of(), List.of())), Map.of());
    return new GoldDocument("d1", "curated", "test", "CC-BY-NC", true, GoldDocument.textHash(d), d, names,
        List.of(new GoldAct("b2", cp(abstractText, "sp. nov.", 1), cp(abstractText, "sp. nov.", 1) + 8, ActType.SP_NOV, "Aus bus")),
        List.of(new GoldContext("b1", List.of(new RankedName(org.gbif.nameparser.api.Rank.ORDER, "Diptera")))), Set.of("Aus bus"));
  }

  private static List<GoldName> oldNames() {
    return List.of(name("b1", TITLE, "Aus bus", 1), name("b2", OLD, "Aus bus", 1), name("b2", OLD, "Cus dus", 1),
        name("b2", OLD, "Aus", 2));
  }

  @Test
  void namesAndActsFollowTheTextWhenSpacesAreInsertedAndTheKeywordLineIsDropped() {
    GoldRebase.Rebased r = GoldRebase.rebase(annotated(OLD, oldNames()), TITLE + "\n\n" + NEW);

    GoldDocument d = r.doc();
    assertThat(d.names()).containsExactly(name("b1", TITLE, "Aus bus", 1), name("b2", NEW, "Aus bus", 1),
        name("b2", NEW, "Cus dus", 1));
    assertThat(d.acts()).extracting(GoldAct::start).containsExactly(cp(NEW, "sp. nov.", 1));
    assertThat(d.textSha256()).isEqualTo(GoldDocument.sha256(TITLE + "\n\n" + NEW));
    assertThat(d.document().blocks().get(1).text()).isEqualTo(NEW);
    assertThat(d.contexts()).isEqualTo(annotated(OLD, oldNames()).contexts());
    assertThat(d.mainSubjectNames()).containsExactly("Aus bus");
    assertThat(r.lost()).containsExactly("b2 \"Aus\"");
  }

  @Test
  void insertedTextIsReportedForReview() {
    GoldRebase.Rebased r = GoldRebase.rebase(annotated(OLD, oldNames()), TITLE + "\n\n" + NEW);

    assertThat(r.inserted()).containsExactly("b2 \"and Eus fus\"");
  }

  @Test
  void aNewTextWithOtherBlocksFails() {
    assertThatThrownBy(() -> GoldRebase.rebase(annotated(OLD, oldNames()), NEW)).hasMessageContaining("d1");
  }

  @Test
  void driftedDocumentsAreRebasedFromTheirAnnotatedTextAndLeftOutWithoutIt() {
    GoldDocument stored = annotated(OLD, oldNames()).withoutText();
    GoldDocument other = new GoldDocument("d2", "curated", "test", "CC-BY-NC", true, stored.textSha256(), stored.document(),
        List.of(), List.of(), List.of(), Set.of()).withoutText();
    List<String> log = new ArrayList<>();

    List<GoldDocument> docs = GoldRebase.withTexts(List.of(stored, other), s -> TITLE + "\n\n" + NEW,
        Map.of("d1", TITLE + "\n\n" + OLD), log::add);

    assertThat(docs).extracting(GoldDocument::docId).containsExactly("d1");
    assertThat(docs.getFirst().document().blocks().get(1).text()).isEqualTo(NEW);
    assertThat(docs.getFirst().names()).hasSize(3);
    assertThat(log).anySatisfy(l -> assertThat(l).contains("d1").contains("rebased").contains("lost b2 \"Aus\""))
        .anySatisfy(l -> assertThat(l).contains("d2").contains("left out"));
  }
}

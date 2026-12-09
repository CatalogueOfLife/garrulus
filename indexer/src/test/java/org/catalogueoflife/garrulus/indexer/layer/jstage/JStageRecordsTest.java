package org.catalogueoflife.garrulus.indexer.layer.jstage;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import java.util.List;
import org.catalogueoflife.garrulus.finder.api.FinderJson;
import org.catalogueoflife.garrulus.indexer.layer.HarvestedWork;
import org.catalogueoflife.garrulus.indexer.layer.PageMeta;
import org.catalogueoflife.garrulus.indexer.layer.TextIn;
import org.catalogueoflife.garrulus.indexer.layer.jstage.JStageClient.JStageEntry;
import org.catalogueoflife.garrulus.store.ident.Identifier;
import org.catalogueoflife.garrulus.store.work.Layer;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

class JStageRecordsTest {

  static final String ABSTRACT = "A made-up weevil from an imaginary valley is recorded from the island for the first "
      + "time. The female is described and figured, and its habitat, host plants and the invented measurements of the "
      + "specimens are given in a short table.";
  static final String LINK = "https://www.jstage.jst.go.jp/article/jjsystent/30/1/30_1/_article";

  static JStageEntry english() {
    return new JStageEntry("A New Record of Carponinus castaneus Notsu, 2013", null, LINK, "10.69343/jjsystent.30.1_1",
        "30", "1", "1", "3", "2024", List.of("Yutaka NOTSU"), "jjsystent");
  }

  static JStageEntry both() {
    return new JStageEntry("Reallocation of Teinostoma pusillum to the Genus Neritilia", "Teinostoma pusillum の所属変更",
        "https://www.jstage.jst.go.jp/article/venus/60/1/60_KJ00000001/_article", "10.18941/venusjjm.60.1_1", "60",
        "1", "1", "10", "2001", List.of("Yasunori Kano", "Tomoki Kase"), "venus");
  }

  static JStageEntry japanese() {
    return new JStageEntry(null, "土壌小型節足動物の抽出装置について",
        "https://www.jstage.jst.go.jp/article/edaphologia/1/0/1_10/_article", "10.20695/edaphologia.1.0_10", "1", "0",
        "10", "16", "1967", List.of("新島 渓子"), "edaphologia");
  }

  static PageMeta page(String language, String abstractHtml, LocalDate date) {
    return page(language, abstractHtml, date, date);
  }

  /** {@code date} is any date the page has, {@code publicationDate} the part that is its publication date. */
  static PageMeta page(String language, String abstractHtml, LocalDate date, LocalDate publicationDate) {
    return new PageMeta(null, date, publicationDate, language, null, null, abstractHtml, "https://www.jstage.jst.go.jp/article/x/_pdf",
        List.of(), List.of(), null, false);
  }

  @Test
  void englishTitleWithJapaneseParallel() {
    HarvestedWork hw = JStageRecords.toHarvested(both(), null, 7L);

    assertThat(hw.layer()).isEqualTo(Layer.JSTAGE);
    assertThat(hw.ids()).containsExactly(new Identifier("DOI", "10.18941/venusjjm.60.1_1"),
        new Identifier("JSTAGE", "venus/60/1/60_KJ00000001"),
        new Identifier("URL", "https://www.jstage.jst.go.jp/article/venus/60/1/60_KJ00000001/_article"));
    var w = hw.work();
    assertThat(w.sourceId()).isEqualTo(7L);
    assertThat(w.doi()).isEqualTo("10.18941/venusjjm.60.1_1");
    assertThat(w.title()).isEqualTo("Reallocation of Teinostoma pusillum to the Genus Neritilia");
    assertThat(hw.titleLang()).isEqualTo("en");
    // J-STAGE gives English articles a Japanese title too: without the page saying ja it is no original
    assertThat(hw.texts()).containsExactly(new TextIn("TITLE", "ja", "PARALLEL", "Teinostoma pusillum の所属変更"));
    assertThat(w.year()).isEqualTo((short) 2001);
    assertThat(w.publicationDate()).isNull(); // the API has the year only
    assertThat(w.volume()).isEqualTo("60");
    assertThat(w.issue()).isEqualTo("1");
    assertThat(w.pages()).isEqualTo("1-10");
    assertThat(w.type()).isEqualTo("article");
    assertThat(w.license()).isNull(); // J-STAGE states none in the API
    assertThat(w.bestOaUrl()).isNull(); // and no PDF link: its _pdf pages are disallowed by robots.txt
    assertThat(w.abstractJats()).isNull();
    assertThat(w.abstractJatsSource()).isNull();
    assertThat(hw.declaredLanguage()).isNull();
    JsonNode authors = FinderJson.mapper().readTree(w.authors());
    assertThat(authors).hasSize(2);
    assertThat(authors.get(0).path("name").asString()).isEqualTo("Yasunori Kano");
  }

  @Test
  void japaneseTitleIsTheOriginalOnlyWhenThePageDeclaresJapanese() {
    HarvestedWork ja = JStageRecords.toHarvested(both(), page("ja", null, null), 7L);
    assertThat(ja.texts()).containsExactly(new TextIn("TITLE", "ja", "ORIGINAL", "Teinostoma pusillum の所属変更"));
    HarvestedWork en = JStageRecords.toHarvested(both(), page("en", null, null), 7L);
    assertThat(en.texts()).containsExactly(new TextIn("TITLE", "ja", "PARALLEL", "Teinostoma pusillum の所属変更"));
    HarvestedWork none = JStageRecords.toHarvested(both(), page(null, null, null), 7L);
    assertThat(none.texts()).containsExactly(new TextIn("TITLE", "ja", "PARALLEL", "Teinostoma pusillum の所属変更"));
  }

  @Test
  void onlyThePublicationDateOfTheEntrysYearIsTaken() {
    // the page has only an online date (a reissue years later): the API's year stays, no date
    HarvestedWork online = JStageRecords.toHarvested(both(),
        page("en", ABSTRACT, LocalDate.of(2025, 3, 1), null), 7L);
    assertThat(online.work().year()).isEqualTo((short) 2001);
    assertThat(online.work().publicationDate()).isNull();
    // a publication date of another year than the entry's pubyear is not believed either
    HarvestedWork other = JStageRecords.toHarvested(both(),
        page("en", ABSTRACT, LocalDate.of(2025, 3, 1), LocalDate.of(2025, 3, 1)), 7L);
    assertThat(other.work().year()).isEqualTo((short) 2001);
    assertThat(other.work().publicationDate()).isNull();
    // the same year: the day is taken
    HarvestedWork same = JStageRecords.toHarvested(both(),
        page("en", ABSTRACT, LocalDate.of(2001, 3, 1), LocalDate.of(2001, 3, 1)), 7L);
    assertThat(same.work().publicationDate()).isEqualTo(LocalDate.of(2001, 3, 1));
  }

  @Test
  void japaneseOnly() {
    HarvestedWork hw = JStageRecords.toHarvested(japanese(), null, 3L);

    var w = hw.work();
    assertThat(w.title()).isEqualTo("土壌小型節足動物の抽出装置について");
    assertThat(hw.titleLang()).isEqualTo("ja");
    assertThat(hw.texts()).isEmpty();
    assertThat(w.year()).isEqualTo((short) 1967);
    assertThat(w.pages()).isEqualTo("10-16");
    assertThat(w.issue()).isEqualTo("0");
    assertThat(hw.ids()).extracting(Identifier::scheme).containsExactly("DOI", "JSTAGE", "URL");
    assertThat(FinderJson.mapper().readTree(w.authors()).get(0).path("name").asString()).isEqualTo("新島 渓子");
  }

  @Test
  void pageAbstractAndLanguage() {
    HarvestedWork hw = JStageRecords.toHarvested(english(), page("en", ABSTRACT, LocalDate.of(2024, 7, 15)), 7L);

    var w = hw.work();
    assertThat(w.abstractJats()).contains("A made-up weevil from an imaginary valley");
    assertThat(w.abstractJatsSource()).isEqualTo("JSTAGE");
    assertThat(w.abstractText()).isNull();
    assertThat(hw.abstractLang()).isNull(); // the page declares the article's language, not the abstract's
    assertThat(hw.declaredLanguage()).isEqualTo("en");
    assertThat(w.language()).isEqualTo("en");
    assertThat(w.publicationDate()).isEqualTo(LocalDate.of(2024, 7, 15)); // the page has the day
    assertThat(w.year()).isEqualTo((short) 2024);
    assertThat(w.bestOaUrl()).isNull(); // citation_pdf_url is never taken
  }

  @Test
  void pageWithoutALanguageDeclaresNone() {
    HarvestedWork hw = JStageRecords.toHarvested(english(), page(null, ABSTRACT, null), 7L);
    assertThat(hw.declaredLanguage()).isNull();
    assertThat(hw.abstractLang()).isNull();
    assertThat(hw.work().abstractJats()).isNotNull();
    assertThat(hw.work().publicationDate()).isNull();
    assertThat(hw.work().year()).isEqualTo((short) 2024);
  }

  @Test
  void aTeaserOrTitleRepeatIsNoAbstract() {
    HarvestedWork hw = JStageRecords.toHarvested(english(), page("en", "Short.", null), 7L);
    assertThat(hw.work().abstractJats()).isNull();
    assertThat(hw.abstractLang()).isNull();
    HarvestedWork repeat = JStageRecords.toHarvested(english(),
        page("en", english().titleEn(), null), 7L);
    assertThat(repeat.work().abstractJats()).isNull();
  }

  @Test
  void entryWithoutTitleOrIdentifierIsNull() {
    JStageEntry empty = new JStageEntry(null, null, null, null, null, null, null, null, null, List.of(), null);
    assertThat(JStageRecords.toHarvested(empty, null, 1L)).isNull();
    JStageEntry noTitle = new JStageEntry(null, null, LINK, "10.1/x", null, null, null, null, "2024", List.of(), null);
    assertThat(JStageRecords.toHarvested(noTitle, null, 1L)).isNull();
    // no usable link and no DOI: nothing identifies it
    JStageEntry noIds = new JStageEntry("A title", null, "https://example.org/x", null, null, null, null, null, "2024",
        List.of(), null);
    assertThat(JStageRecords.toHarvested(noIds, null, 1L)).isNull();
  }

  @Test
  void entryWithoutDoiKeepsItsJstageId() {
    JStageEntry e = new JStageEntry("A title of a paper", null, LINK, null, "30", "1", "5", "5", "2024", List.of(),
        "jjsystent");
    HarvestedWork hw = JStageRecords.toHarvested(e, null, 1L);
    assertThat(hw.ids()).extracting(Identifier::scheme).containsExactly("JSTAGE", "URL");
    assertThat(hw.work().doi()).isNull();
    assertThat(hw.work().pages()).isEqualTo("5"); // one page
  }

  @Test
  void articleIdFromTheEntryLink() {
    assertThat(JStageRecords.articleId(english())).isEqualTo("jjsystent/30/1/30_1");
    assertThat(JStageRecords.articleId(both())).isEqualTo("venus/60/1/60_KJ00000001");
    JStageEntry onlyJa = new JStageEntry("T", null,
        "https://www.jstage.jst.go.jp/article/venus/83/1-2/83_KJ1/_article/-char/ja/", null, null, null, null, null,
        "2024", List.of(), null);
    assertThat(JStageRecords.articleId(onlyJa)).isEqualTo("venus/83/1-2/83_KJ1");
    JStageEntry foreign = new JStageEntry("T", null, "https://evil.org/article/venus/83/1-2/83_KJ1/_article", null,
        null, null, null, null, "2024", List.of(), null);
    assertThat(JStageRecords.articleId(foreign)).isNull();
  }
}

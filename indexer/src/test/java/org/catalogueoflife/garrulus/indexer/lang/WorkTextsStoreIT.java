package org.catalogueoflife.garrulus.indexer.lang;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.catalogueoflife.garrulus.indexer.AbstractPostgresIT;
import org.catalogueoflife.garrulus.indexer.harvest.WorksPager;
import org.catalogueoflife.garrulus.indexer.layer.TextIn;
import org.catalogueoflife.garrulus.store.ident.IdScheme;
import org.catalogueoflife.garrulus.store.task.TaskPriority;
import org.catalogueoflife.garrulus.store.work.Layer;
import org.catalogueoflife.garrulus.store.work.Work;
import org.catalogueoflife.garrulus.store.work.WorkMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

/** Parallel and original titles and abstracts of the layers: what the pager stores and sets. */
class WorkTextsStoreIT extends AbstractPostgresIT {

  static final String EN = "Two new species of cockroaches from southwestern China";
  static final String ES = "Dos especies nuevas de cucarachas del suroeste de China";
  static final String ZH = "中国西南地区蜚蠊科两新属";

  @Autowired WorksPager pager;
  @Autowired WorkMapper works;
  @Autowired org.catalogueoflife.garrulus.store.lang.WorkTextMapper textMapper;
  @Autowired JdbcTemplate jdbc;

  @BeforeEach
  void clean() {
    jdbc.update("DELETE FROM task");
    jdbc.update("DELETE FROM work");
  }

  private static Work work(String doi, String title, String abs) {
    return new Work(null, null, doi, null, title, null, null, null, null, null, null, "article", null, null, null,
        null, abs, abs == null ? null : "OAI", "LIVE", null, null, null, null, null, null, null, null, null, null,
        null, null, null, null);
  }

  private long store(String doi, String title, String abs, Layer layer, List<TextIn> texts, String titleLang,
      String abstractLang) {
    pager.store(work(doi, title, abs), layer, List.of(IdScheme.id(IdScheme.DOI, doi)), TaskPriority.LIVE, null, null,
        texts, titleLang, abstractLang);
    return jdbc.queryForObject("SELECT id FROM work WHERE doi = ?", Long.class, doi);
  }

  @Test
  void parallelVersionsStoredWithLayerAsSourceAndTitleEnRefreshed() {
    long id = store("10.1234/a", ES, "Se describen especies.", Layer.OAI, List.of(
        new TextIn("TITLE", "en", "PARALLEL", EN), new TextIn("TITLE", "es", "PARALLEL", ES),
        new TextIn("ABSTRACT", "en", "PARALLEL", "Species are described."),
        new TextIn("TITLE", null, "PARALLEL", "Notes")), "es", "es");
    assertThat(jdbc.queryForList("SELECT field || '|' || lang || '|' || kind || '|' || source FROM work_text "
        + "WHERE work_id = ? ORDER BY field, lang", String.class, id))
        .containsExactly("ABSTRACT|en|PARALLEL|OAI", "TITLE|en|PARALLEL|OAI");
    assertThat(jdbc.queryForMap("SELECT title, title_lang, abstract_lang, title_en, title_en_kind FROM work WHERE id = "
        + id)).containsEntry("title", ES).containsEntry("title_lang", "es").containsEntry("abstract_lang", "es")
        .containsEntry("title_en", EN).containsEntry("title_en_kind", "PARALLEL");
  }

  @Test
  void crossrefOriginalTitleGivesTitleLang() {
    long id = store("10.1234/b", EN, null, Layer.CROSSREF, List.of(new TextIn("TITLE", null, "ORIGINAL", ZH)), null, null);
    assertThat(jdbc.queryForMap("SELECT title, title_lang FROM work WHERE id = " + id))
        .containsEntry("title", EN).containsEntry("title_lang", "en");
    assertThat(jdbc.queryForList("SELECT lang || '|' || kind || '|' || source FROM work_text WHERE work_id = ?",
        String.class, id)).containsExactly("zh|ORIGINAL|CROSSREF");
  }

  @Test
  void crossrefOriginalInTheTitlesLanguageOrNotConfidentStoresNothing() {
    long same = store("10.1234/c", EN, null, Layer.CROSSREF, List.of(new TextIn("TITLE", null, "ORIGINAL",
        "Two new species of cockroaches from south-western China")), null, null);
    long unsure = store("10.1234/d", EN, null, Layer.CROSSREF, List.of(new TextIn("TITLE", null, "ORIGINAL", "Notes")),
        null, null);
    assertThat(jdbc.queryForObject("SELECT count(*) FROM work_text", Long.class)).isZero();
    assertThat(jdbc.queryForList("SELECT title_lang FROM work WHERE id IN (" + same + "," + unsure + ")",
        String.class)).containsOnlyNulls();
  }

  @Test
  void textLangsNeverOverwriteWithNull() {
    long id = store("10.1234/e", EN, "An abstract.", Layer.MAGTECH, List.of(), "en", "en");
    assertThat(works.setTextLangs(id, null, null)).isZero();
    assertThat(works.setTextLangs(id, null, "fr")).isEqualTo(1);
    assertThat(jdbc.queryForMap("SELECT title_lang, abstract_lang FROM work WHERE id = " + id))
        .containsEntry("title_lang", "en").containsEntry("abstract_lang", "fr");
  }

  @Test
  void fillAbstractOnlyWhenNone() {
    long id = store("10.1234/f", EN, null, Layer.OAI, List.of(), null, null);
    assertThat(works.fillAbstract(id, "First.", null, "EUROPEPMC")).isEqualTo(1);
    assertThat(works.fillAbstract(id, "Second.", null, "OAI")).isZero();
    assertThat(jdbc.queryForMap("SELECT abstract, abstract_source FROM work WHERE id = " + id))
        .containsEntry("abstract", "First.").containsEntry("abstract_source", "EUROPEPMC");
  }

  @Test
  void fillAbstractReplacesAFeedAbstractOnly() {
    long id = store("10.1234/feed", EN, null, Layer.OAI, List.of(), null, null);
    jdbc.update("UPDATE work SET abstract_jats = '<jats:p>teaser</jats:p>', abstract_jats_source = 'FEED' WHERE id = ?", id);
    assertThat(works.fillAbstract(id, "Real.", null, "EUROPEPMC")).isEqualTo(1);
    assertThat(jdbc.queryForMap("SELECT abstract, abstract_source, abstract_jats, abstract_jats_source FROM work WHERE id = " + id))
        .containsEntry("abstract", "Real.").containsEntry("abstract_source", "EUROPEPMC")
        .containsEntry("abstract_jats", null).containsEntry("abstract_jats_source", null);
    assertThat(works.fillAbstract(id, "Again.", null, "OAI")).isZero();
    // JATS of another source is not replaced
    long other = store("10.1234/oaijats", EN, null, Layer.OAI, List.of(), null, null);
    jdbc.update("UPDATE work SET abstract_jats = '<jats:p>real</jats:p>', abstract_jats_source = 'OAI' WHERE id = ?", other);
    assertThat(works.fillAbstract(other, "Other.", null, "EUROPEPMC")).isZero();
  }

  @Test
  void unsureTitleLanguageDropsTheOriginal() {
    long id = store("10.1234/g", "Notes", null, Layer.CROSSREF, List.of(new TextIn("TITLE", null, "ORIGINAL", ZH)),
        null, null);
    assertThat(jdbc.queryForObject("SELECT count(*) FROM work_text WHERE work_id = " + id, Long.class)).isZero();
    assertThat(jdbc.queryForObject("SELECT title_lang FROM work WHERE id = " + id, String.class)).isNull();
  }

  @Test
  void lateLowerRankedLayerDoesNotRelabelOrOverwrite() {
    long id = store("10.1234/h", EN, "An abstract.", Layer.CROSSREF, List.of(
        new TextIn("TITLE", "zh", "PARALLEL", ZH)), "en", "en");
    long better = store("10.1234/i", EN, null, Layer.OPENALEX, List.of(new TextIn("TITLE", "es", "PARALLEL", ES)),
        null, null);
    // a later OAI record: another title (not kept by the merge), another parallel of the same language, a claimed lang
    store("10.1234/h", "Dos especies nuevas", null, Layer.OAI, List.of(new TextIn("TITLE", "zh", "PARALLEL", "其他")),
        "es", "es");
    store("10.1234/i", "Dos especies", null, Layer.OAI, List.of(new TextIn("TITLE", "es", "PARALLEL", "Otro título")),
        "fr", null);
    assertThat(jdbc.queryForMap("SELECT title, title_lang, abstract_lang FROM work WHERE id = " + id))
        .containsEntry("title", EN).containsEntry("title_lang", "en").containsEntry("abstract_lang", "en");
    assertThat(jdbc.queryForMap("SELECT text, source FROM work_text WHERE work_id = " + id))
        .containsEntry("text", ZH).containsEntry("source", "CROSSREF");
    // the OpenAlex work had no title_lang: a lower-ranked layer may fill it, but not replace the better row
    assertThat(jdbc.queryForMap("SELECT text, source FROM work_text WHERE work_id = " + better))
        .containsEntry("text", ES).containsEntry("source", "OPENALEX");
  }

  @Test
  void reharvestIsIdempotentAndAHigherRankReplaces() {
    List<TextIn> v = List.of(new TextIn("TITLE", "es", "PARALLEL", ES));
    long id = store("10.1234/j", EN, null, Layer.OAI, v, "en", null);
    store("10.1234/j", EN, null, Layer.OAI, v, "en", null);
    assertThat(jdbc.queryForObject("SELECT count(*) FROM work_text WHERE work_id = " + id, Long.class)).isEqualTo(1);
    store("10.1234/j", EN, null, Layer.OPENALEX, List.of(new TextIn("TITLE", "es", "PARALLEL", "Otro título de especies")),
        null, null);
    assertThat(jdbc.queryForMap("SELECT text, source FROM work_text WHERE work_id = " + id))
        .containsEntry("text", "Otro título de especies").containsEntry("source", "OPENALEX");
  }

  @Test
  void textKeepsItsOriginatingLayer() {
    long id = store("10.1234/k", EN, null, Layer.OPENALEX, List.of(
        new TextIn("TITLE", null, "ORIGINAL", ZH, Layer.CROSSREF)), null, null);
    assertThat(jdbc.queryForList("SELECT source FROM work_text WHERE work_id = ?", String.class, id))
        .containsExactly("CROSSREF");
  }

  @Test
  void langOfALayerWhoseTitleWasNotKeptIsNotSetEvenWhenNull() {
    long id = store("10.1234/l", EN, null, Layer.OPENALEX, List.of(), null, null);
    store("10.1234/l", "Un titre en français", null, Layer.OAI, List.of(), "fr", "fr");
    assertThat(jdbc.queryForMap("SELECT title, title_lang, abstract_lang FROM work WHERE id = " + id))
        .containsEntry("title", EN).containsEntry("title_lang", null).containsEntry("abstract_lang", null);
  }

  @Test
  void rankedUpsertAgreesWithLayerBiblioRankForEveryPair() {
    long id = store("10.1234/m", EN, null, Layer.OPENALEX, List.of(), null, null);
    int n = 0;
    for (Layer stored : Layer.values()) {
      for (Layer in : Layer.values()) {
        String lang = "x" + (n++);
        textMapper.upsert(new org.catalogueoflife.garrulus.store.lang.WorkText(id, "TITLE", lang, "PARALLEL", "old",
            stored.name(), null, null));
        textMapper.upsertRanked(new org.catalogueoflife.garrulus.store.lang.WorkText(id, "TITLE", lang, "PARALLEL",
            "new", in.name(), null, null), in.biblioRank());
        String text = jdbc.queryForObject("SELECT text FROM work_text WHERE work_id = ? AND lang = ?", String.class,
            id, lang);
        assertThat(text).as(stored + " row, incoming " + in).isEqualTo(in.biblioRank() <= stored.biblioRank() ? "new"
            : "old");
      }
    }
  }
}

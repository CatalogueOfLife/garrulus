package org.catalogueoflife.garrulus.indexer.licence;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import org.catalogueoflife.garrulus.indexer.AbstractPostgresIT;
import org.catalogueoflife.garrulus.indexer.content.LicencePolicy;
import org.catalogueoflife.garrulus.store.blob.BlobStore;
import org.catalogueoflife.garrulus.store.task.Task;
import org.catalogueoflife.garrulus.store.task.TaskPriority;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

class LicenceApplyHandlerIT extends AbstractPostgresIT {

  private static final String PAGE = "https://applytest.elpub.ru/jour/about/editorialPolicies#openAccessPolicy";
  private static final String KEY = "applytest.elpub.ru/jour/about/editorialpolicies";

  @Autowired LicenceApplyHandler handler;
  @Autowired JdbcTemplate jdbc;
  @Autowired BlobStore blobs;

  private int n;

  @BeforeEach
  void clean() {
    jdbc.update("DELETE FROM task");
    jdbc.update("DELETE FROM content");
    jdbc.update("DELETE FROM work_pdf");
    jdbc.update("DELETE FROM work_pdf_link");
    jdbc.update("DELETE FROM work_licence");
    jdbc.update("DELETE FROM work");
    page(false);
  }

  @AfterEach
  void noPages() {
    LicencePolicy.setPages(Map.of());
  }

  private static void page(boolean suspended) {
    LicencePolicy.setPages(Map.of(KEY, new LicencePolicy.PageState("boai", suspended)));
  }

  private long work(String licence, String accessLayer) {
    n++;
    return jdbc.queryForObject("INSERT INTO work (doi, title, origin, state, text_level, license, access_layer) "
        + "VALUES (?, 'A title', 'LIVE', 'INDEXED', 'FULLTEXT', ?, ?) RETURNING id", Long.class,
        "10.5555/apply" + n, licence, accessLayer);
  }

  private void value(long work, String layer, int ord, String value) {
    int id = jdbc.queryForObject("INSERT INTO licence_value (value) VALUES (?) ON CONFLICT (value) DO UPDATE "
        + "SET value = EXCLUDED.value RETURNING id", Integer.class, value);
    jdbc.update("INSERT INTO work_licence (work_id, layer, ord, value_id) VALUES (?, ?, ?, ?)", work, layer, ord, id);
  }

  /** A retained content row with real blobs; returns {raw, doc}. */
  private String[] retained(long work, String route, String licence, String text) {
    String raw = blobs.put(("raw " + text).getBytes(StandardCharsets.UTF_8));
    String doc = blobs.put(("doc " + text).getBytes(StandardCharsets.UTF_8));
    jdbc.update("INSERT INTO content (work_id, route, kind, license, retained, raw_sha256, doc_sha256) "
        + "VALUES (?, ?, 'TEI', ?, true, ?, ?)", work, route, licence, raw, doc);
    return new String[] {raw, doc};
  }

  private void apply(boolean withhold, long... works) throws Exception {
    StringBuilder ids = new StringBuilder();
    for (long w : works) ids.append(ids.isEmpty() ? "" : ",").append(w);
    handler.handle(new Task(1, LicenceApplyHandler.TYPE, "{\"workIds\":[" + ids + "],\"withhold\":" + withhold + "}",
        TaskPriority.REPROCESS, null, 1, Instant.now().minusSeconds(60).truncatedTo(ChronoUnit.MICROS), null, null,
        null, "k", null));
  }

  private void apply(boolean withhold, String from, long work) throws Exception {
    handler.handle(new Task(1, LicenceApplyHandler.TYPE, LicenceApplyHandler.payload(List.of(work), withhold, from),
        TaskPriority.REPROCESS, null, 1, Instant.now().minusSeconds(60).truncatedTo(ChronoUnit.MICROS), null, null,
        null, "k", null));
  }

  private String licence(long work) {
    return jdbc.queryForObject("SELECT license FROM work WHERE id = ?", String.class, work);
  }

  private boolean isRetained(long work, String route) {
    return jdbc.queryForObject("SELECT retained FROM content WHERE work_id = ? AND route = ?", Boolean.class, work,
        route);
  }

  private List<String> queued(String type) {
    return jdbc.queryForList("SELECT payload::text FROM task WHERE type = ? AND state = 'QUEUED'", String.class, type);
  }

  @Test
  void aSuspendedPageWithholdsAndAConfirmedOneRestores() throws Exception {
    long w = work("boai", "CROSSREF");
    value(w, "CROSSREF", 0, PAGE);
    String[] shas = retained(w, "OPENALEX_TEI", "boai", "a");
    page(true);
    apply(true, w);
    assertThat(licence(w)).isNull();
    assertThat(isRetained(w, "OPENALEX_TEI")).isFalse();
    assertThat(blobs.exists(shas[0])).isTrue();
    assertThat(blobs.exists(shas[1])).isTrue();

    page(false);
    apply(false, w);
    assertThat(licence(w)).isEqualTo("boai");
    assertThat(isRetained(w, "OPENALEX_TEI")).isTrue();
    assertThat(queued("RESOLVE_CONTENT")).isEmpty();
  }

  @Test
  void aSuspensionClosesAWorkWhoseAccessLayerHadNoLicence() throws Exception {
    // OpenAlex (rank 0) set access_layer but gave no licence; the page's boai came through Crossref
    for (String access : new String[] {"OPENALEX", null}) {
      page(false);
      long w = work("boai", access);
      value(w, "CROSSREF", 0, PAGE);
      retained(w, "OPENALEX_TEI", "boai", "c1" + access);
      page(true);
      apply(true, "boai", w);
      assertThat(licence(w)).as("access layer %s", access).isNull();
      assertThat(isRetained(w, "OPENALEX_TEI")).isFalse();
    }
  }

  @Test
  void aWithheldRowLosesItsBlobsOnceTheClosureIsConfirmed() throws Exception {
    long w = work("boai", "CROSSREF");
    value(w, "CROSSREF", 0, PAGE);
    String[] shas = retained(w, "OPENALEX_TEI", "boai", "c2");
    page(true);
    apply(true, "boai", w);
    assertThat(blobs.exists(shas[0])).isTrue();
    // remapped to a closed code
    LicencePolicy.setPages(Map.of(KEY, new LicencePolicy.PageState("cc-by-nc", false)));
    apply(false, null, w);
    assertThat(licence(w)).isEqualTo("cc-by-nc");
    assertThat(blobs.exists(shas[0])).isFalse();
    assertThat(blobs.exists(shas[1])).isFalse();
  }

  @Test
  void aWithheldRowLosesItsBlobsWhenThePageIsRemoved() throws Exception {
    long w = work("boai", "CROSSREF");
    value(w, "CROSSREF", 0, PAGE);
    String[] shas = retained(w, "ABSTRACT", "boai", "c3");
    page(true);
    apply(true, "boai", w);
    LicencePolicy.setPages(Map.of());
    // the licence stays null: nothing changes but the withheld blobs go (also on a redelivered task)
    apply(false, null, w);
    assertThat(licence(w)).isNull();
    assertThat(blobs.exists(shas[0])).isFalse();
    assertThat(blobs.exists(shas[1])).isFalse();
  }

  @Test
  void withoutWithholdTheBlobsGo() throws Exception {
    long w = work("boai", "CROSSREF");
    value(w, "CROSSREF", 0, PAGE);
    String[] shas = retained(w, "ABSTRACT", "boai", "b");
    page(true);
    apply(false, w);
    assertThat(isRetained(w, "ABSTRACT")).isFalse();
    assertThat(blobs.exists(shas[0])).isFalse();
    assertThat(blobs.exists(shas[1])).isFalse();
  }

  @Test
  void aBlobAnotherRowKeepsStays() throws Exception {
    long w = work("boai", "CROSSREF");
    value(w, "CROSSREF", 0, PAGE);
    String[] shas = retained(w, "OPENALEX_TEI", "boai", "c");
    long other = work("cc-by", "OPENALEX");
    jdbc.update("INSERT INTO content (work_id, route, kind, license, retained, raw_sha256, doc_sha256) "
        + "VALUES (?, 'PMC', 'JATS', 'cc-by', true, ?, ?)", other, shas[0], shas[1]);
    page(true);
    apply(false, w);
    assertThat(isRetained(w, "OPENALEX_TEI")).isFalse();
    assertThat(blobs.exists(shas[0])).isTrue();
    assertThat(blobs.exists(shas[1])).isTrue();
  }

  @Test
  void aClosedWorkThatOpensIsFetchedAgain() throws Exception {
    long w = work(null, "CROSSREF");
    value(w, "CROSSREF", 0, PAGE);
    apply(false, w);
    assertThat(licence(w)).isEqualTo("boai");
    assertThat(queued("RESOLVE_CONTENT")).singleElement().satisfies(p -> {
      assertThat(p).contains("\"workId\": " + w).contains("\"freeOnly\": true");
    });
    assertThat(jdbc.queryForObject("SELECT priority FROM task WHERE type = 'RESOLVE_CONTENT'", Integer.class))
        .isEqualTo(TaskPriority.REPROCESS.code());
  }

  @Test
  void aWorkWithAStoredPdfQueuesOneStoreSync() throws Exception {
    long a = work("boai", "CROSSREF");
    long b = work("boai", "CROSSREF");
    for (long w : new long[] {a, b}) {
      value(w, "CROSSREF", 0, PAGE);
      jdbc.update("INSERT INTO work_pdf (work_id, sha256, url, bytes, store, licence) "
          + "VALUES (?, ?, 'https://x.example/a.pdf', 10, 'OPEN', 'boai')", w, "e".repeat(63) + (w % 10));
    }
    page(true);
    apply(true, a);
    apply(true, b);
    assertThat(queued("PDF_STORE_SYNC")).hasSize(1);
  }

  @Test
  void pdfLinksOfTheLayerTakeItsNewLicence() throws Exception {
    long w = work("cc-by", "OPENALEX");
    value(w, "OPENALEX", 0, "cc-by");
    value(w, "CROSSREF", 0, PAGE);
    jdbc.update("INSERT INTO work_pdf_link (work_id, url, origin, licence) VALUES (?, 'https://x.example/c.pdf', "
        + "'CROSSREF', 'boai'), (?, 'https://x.example/o.pdf', 'OPENALEX', 'cc-by-nc')", w, w);
    page(true);
    apply(true, w);
    assertThat(licence(w)).isEqualTo("cc-by");
    assertThat(jdbc.queryForObject("SELECT licence FROM work_pdf_link WHERE work_id = ? AND origin = 'CROSSREF'",
        String.class, w)).isNull();
    // OpenAlex links carry their location's licence, not the work's
    assertThat(jdbc.queryForObject("SELECT licence FROM work_pdf_link WHERE work_id = ? AND origin = 'OPENALEX'",
        String.class, w)).isEqualTo("cc-by-nc");
  }

  @Test
  void aLicenceTheHarvestWroteAlreadyClosesTheRows() throws Exception {
    long w = work("cc-by-nc", "OPENALEX"); // the harvest closed the work; its full text was resolved as cc-by
    value(w, "OPENALEX", 0, "cc-by-nc");
    String[] tei = retained(w, "OPENALEX_TEI", "cc-by", "h1");
    String[] abs = retained(w, "ABSTRACT", "cc-by", "h2");
    String[] pmc = retained(w, "PMC", "cc-by", "h3"); // carries its own licence
    jdbc.update("INSERT INTO work_pdf (work_id, sha256, url, bytes, store, licence) "
        + "VALUES (?, ?, 'https://x.example/h.pdf', 10, 'OPEN', null)", w, "f".repeat(64));
    apply(false, w);
    assertThat(licence(w)).isEqualTo("cc-by-nc");
    assertThat(isRetained(w, "OPENALEX_TEI")).isFalse();
    assertThat(isRetained(w, "ABSTRACT")).isFalse();
    assertThat(isRetained(w, "PMC")).isTrue();
    assertThat(jdbc.queryForObject("SELECT license FROM content WHERE work_id = ? AND route = 'OPENALEX_TEI'",
        String.class, w)).isEqualTo("cc-by-nc");
    assertThat(blobs.exists(tei[0])).isFalse();
    assertThat(blobs.exists(tei[1])).isFalse();
    assertThat(blobs.exists(abs[0])).isFalse();
    assertThat(blobs.exists(pmc[0])).isTrue();
    assertThat(queued("PDF_STORE_SYNC")).hasSize(1);
    assertThat(queued("RESOLVE_CONTENT")).isEmpty();
  }

  @Test
  void aLicenceTheHarvestOpenedFetchesTheFullTextAgainOnce() throws Exception {
    long w = work("cc-by", "OPENALEX");
    value(w, "OPENALEX", 0, "cc-by");
    jdbc.update("INSERT INTO content (work_id, route, kind, license, retained, raw_sha256, doc_sha256) "
        + "VALUES (?, 'ABSTRACT', 'ABSTRACT', 'cc-by-nc', false, ?, ?)", w, "1".repeat(64), "2".repeat(64));
    apply(false, w);
    assertThat(queued("RESOLVE_CONTENT")).as("an abstract only").isEmpty();

    jdbc.update("INSERT INTO content (work_id, route, kind, license, retained, raw_sha256, doc_sha256) "
        + "VALUES (?, 'OPENALEX_TEI', 'TEI', 'cc-by-nc', false, ?, ?)", w, "3".repeat(64), "4".repeat(64));
    apply(false, w);
    assertThat(queued("RESOLVE_CONTENT")).hasSize(1);
    jdbc.update("DELETE FROM task");
    apply(false, w); // the row has the licence now
    assertThat(queued("RESOLVE_CONTENT")).isEmpty();
  }

  @Test
  void anUnchangedLicenceWritesNothing() throws Exception {
    long w = work("cc-by", "OPENALEX");
    value(w, "OPENALEX", 0, "cc-by");
    retained(w, "OPENALEX_TEI", "cc-by", "g");
    Instant modified = jdbc.queryForObject("SELECT modified FROM work WHERE id = ?", Instant.class, w);
    apply(false, w);
    assertThat(jdbc.queryForObject("SELECT modified FROM work WHERE id = ?", Instant.class, w)).isEqualTo(modified);
    assertThat(isRetained(w, "OPENALEX_TEI")).isTrue();
    assertThat(jdbc.queryForObject("SELECT count(*) FROM task", Integer.class)).isZero();
  }
}

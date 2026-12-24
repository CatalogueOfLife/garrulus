package org.catalogueoflife.garrulus.indexer.layer;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import org.catalogueoflife.garrulus.indexer.AbstractPostgresIT;
import org.catalogueoflife.garrulus.store.ident.IdScheme;
import org.catalogueoflife.garrulus.store.task.TaskPriority;
import org.catalogueoflife.garrulus.store.work.Layer;
import org.catalogueoflife.garrulus.store.work.Work;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

class LayerWriterIT extends AbstractPostgresIT {

  @Autowired LayerWriter writer;
  @Autowired org.catalogueoflife.garrulus.indexer.harvest.WorksPager pager;
  @Autowired JdbcTemplate jdbc;
  @Autowired org.catalogueoflife.garrulus.indexer.content.ResolveContentHandler resolve;
  @Autowired org.catalogueoflife.garrulus.store.work.WorkMapper works;
  @Autowired org.catalogueoflife.garrulus.store.source.SourceMapper sources;
  @Autowired org.catalogueoflife.garrulus.store.content.ContentMapper contents;
  @Autowired org.catalogueoflife.garrulus.store.blob.BlobStore blobs;
  @Autowired org.catalogueoflife.garrulus.indexer.content.LicencePolicy policy;
  @Autowired org.catalogueoflife.garrulus.indexer.finder.Spool spool;
  @Autowired org.catalogueoflife.garrulus.store.index.IndexMapper index;
  @Autowired org.catalogueoflife.garrulus.store.task.TaskQueue queue;
  @Autowired org.springframework.transaction.support.TransactionTemplate tx;
  @Autowired java.time.Clock clock;

  @BeforeEach
  void clean() {
    jdbc.update("DELETE FROM task");
    jdbc.update("DELETE FROM work");
  }

  static Work work(String doi, String title, @Nullable LocalDate published, @Nullable Integer year) {
    return new Work(null, null, doi, null, title, published,
        year != null ? Short.valueOf(year.shortValue()) : published == null ? null : (short) published.getYear(),
        null, null, null, null, "article", null, null, null, null, "An abstract.", "OAI", null, null, null, null, null,
        null, null, null, null, null, null, null, null, null, null);
  }

  static HarvestedWork harvested(String doi, @Nullable LocalDate published) {
    return new HarvestedWork(work(doi, "Title of " + doi, published, null), Layer.OAI,
        List.of(IdScheme.id(IdScheme.DOI, doi)));
  }

  private static LocalDate today() {
    return LocalDate.now(ZoneOffset.UTC);
  }

  private String origin(String doi) {
    return jdbc.queryForObject("SELECT origin FROM work WHERE doi = ?", String.class, doi);
  }

  private int contentPriority(String doi) {
    return jdbc.queryForObject("SELECT t.priority FROM task t JOIN work w ON t.dedup_key = 'content:' || w.id "
        + "WHERE w.doi = ?", Integer.class, doi);
  }

  private long count(String sql, Object... args) {
    return jdbc.queryForObject(sql, Long.class, args);
  }

  @Test
  void layerWriterStoresTheRawLicenceValues() {
    // a copyright statement names no licence and is left out; a publisher's terms page is kept (it may be mapped)
    HarvestedWork hw = harvested("10.5555/lic1", today().minusDays(3)).withLicenceValues(List.of(
        "Copyright (c) 2026 A", "https://publisher.example/terms", " https://creativecommons.org/licenses/by/4.0/ "));
    writer.store(hw, LayerMode.LIVE, TaskPriority.LIVE);
    long id = count("SELECT id FROM work WHERE doi = '10.5555/lic1'");
    assertThat(jdbc.queryForList("SELECT l.layer || ' ' || l.ord || ' ' || v.value FROM work_licence l "
        + "JOIN licence_value v ON v.id = l.value_id WHERE l.work_id = ? ORDER BY l.ord", String.class, id))
        .containsExactly("OAI 0 https://publisher.example/terms", "OAI 1 https://creativecommons.org/licenses/by/4.0/");
    java.sql.Timestamp seen = jdbc.queryForObject("SELECT max(seen) FROM work_licence WHERE work_id = ?",
        java.sql.Timestamp.class, id);
    writer.store(hw, LayerMode.LIVE, TaskPriority.LIVE); // unchanged: not rewritten
    assertThat(jdbc.queryForObject("SELECT max(seen) FROM work_licence WHERE work_id = ?", java.sql.Timestamp.class,
        id)).isEqualTo(seen);
  }

  private static HarvestedWork licensed(String doi, String licence, String url) {
    Work w = new Work(null, null, doi, null, "Title of " + doi, today().minusDays(3), null, null, null, null, null,
        "article", null, null, licence, null, "An abstract.", "OAI", null, null, null, null, null, null, null, null, null,
        null, null, null, null, null, null);
    return new HarvestedWork(w, Layer.OAI, List.of(IdScheme.id(IdScheme.DOI, doi))).withLicenceValues(List.of(url));
  }

  /** The full text kept as cc-by must not stay public when the next harvest says the work is cc-by-nc. */
  @Test
  void aChangedLicenceOfAResolvedWorkIsApplied() {
    String by = "https://creativecommons.org/licenses/by/4.0/";
    String nc = "https://creativecommons.org/licenses/by-nc/4.0/";
    writer.store(licensed("10.5555/lic2", "cc-by", by), LayerMode.LIVE, TaskPriority.LIVE);
    writer.store(licensed("10.5555/lic2", "cc-by-nc", nc), LayerMode.LIVE, TaskPriority.LIVE);
    assertThat(count("SELECT count(*) FROM task WHERE type = 'LICENCE_APPLY'")).as("not resolved yet").isZero();

    long id = count("SELECT id FROM work WHERE doi = '10.5555/lic2'");
    jdbc.update("UPDATE work SET state = 'INDEXED' WHERE id = ?", id);
    writer.store(licensed("10.5555/lic2", "cc-by-nc", nc), LayerMode.LIVE, TaskPriority.LIVE);
    assertThat(count("SELECT count(*) FROM task WHERE type = 'LICENCE_APPLY'")).as("the same licence").isZero();

    writer.store(licensed("10.5555/lic2", "cc-by", by), LayerMode.LIVE, TaskPriority.LIVE);
    Map<String, Object> t = jdbc.queryForMap("SELECT payload::text AS payload, priority, dedup_key FROM task "
        + "WHERE type = 'LICENCE_APPLY'");
    assertThat(t.get("dedup_key")).isEqualTo("licence-apply:" + id);
    assertThat(t.get("payload").toString().replace(" ", "")).isEqualTo("{\"workIds\":[" + id + "],\"withhold\":false}");
    assertThat(((Number) t.get("priority")).intValue()).isEqualTo(TaskPriority.LIVE.code());
  }

  @Test
  void layerWriterStoresCandidates() {
    HarvestedWork hw = harvested("10.5555/pdf1", today().minusDays(3));
    HarvestedWork with = new HarvestedWork(hw.work(), hw.layer(), hw.ids(), null, List.of(), null, null, List.of(
        new org.catalogueoflife.garrulus.store.content.PdfCandidate("https://pub.example/a.pdf#top", "OAI", "cc-by",
            false)));
    assertThat(writer.store(with, LayerMode.LIVE, TaskPriority.LIVE)).isEqualTo(LayerWriter.Stored.CREATED);
    long id = count("SELECT id FROM work WHERE doi = '10.5555/pdf1'");
    assertThat(jdbc.queryForList("SELECT url || ' ' || origin || ' ' || licence FROM work_pdf_link WHERE work_id = ?",
        String.class, id)).containsExactly("https://pub.example/a.pdf OAI cc-by");

    // a known work gets a further link; the record without candidates changes nothing
    HarvestedWork more = new HarvestedWork(hw.work(), hw.layer(), hw.ids(), null, List.of(), null, null, List.of(
        new org.catalogueoflife.garrulus.store.content.PdfCandidate("https://repo.example/b.pdf", "ZENODO", null, true)));
    assertThat(writer.store(more, LayerMode.LIVE, TaskPriority.LIVE)).isEqualTo(LayerWriter.Stored.MERGED);
    assertThat(writer.store(hw, LayerMode.LIVE, TaskPriority.LIVE)).isEqualTo(LayerWriter.Stored.MERGED);
    assertThat(count("SELECT count(*) FROM work_pdf_link WHERE work_id = ?", id)).isEqualTo(2);
  }

  @Test
  void createsThenMergesAndQueuesContentOnce() {
    HarvestedWork hw = harvested("10.5555/w1", today().minusDays(3));
    assertThat(writer.store(hw, LayerMode.LIVE, TaskPriority.LIVE)).isEqualTo(LayerWriter.Stored.CREATED);
    assertThat(writer.store(hw, LayerMode.LIVE, TaskPriority.LIVE)).isEqualTo(LayerWriter.Stored.MERGED);

    long id = count("SELECT id FROM work WHERE doi = '10.5555/w1'");
    assertThat(origin("10.5555/w1")).isEqualTo("LIVE");
    Map<String, Object> t = jdbc.queryForMap("SELECT payload::text AS payload, priority, dedup_key FROM task "
        + "WHERE type = 'RESOLVE_CONTENT'");
    assertThat(t.get("dedup_key")).isEqualTo("content:" + id);
    assertThat(((Number) t.get("priority")).intValue()).isEqualTo(TaskPriority.LIVE.code());
    assertThat(count("SELECT count(*) FROM work_sighting WHERE work_id = ? AND layer = 'OAI'", id)).isEqualTo(1);
  }

  @Test
  void placeholderRecordsAreNeitherStoredNorMerged() {
    HarvestedWork pending = new HarvestedWork(work("10.22175/mmb.26137", "Title Pending 26137",
        LocalDate.of(2036, 12, 2), null), Layer.OAI, List.of(IdScheme.id(IdScheme.DOI, "10.22175/mmb.26137")));
    assertThat(writer.store(pending, LayerMode.LIVE, TaskPriority.LIVE))
        .isEqualTo(LayerWriter.Stored.SKIPPED_PLACEHOLDER);
    // the store every harvest shares refuses it too, also for a work that is already there
    assertThat(pager.store(pending.work(), Layer.OPENALEX, pending.ids(), TaskPriority.LIVE)).isFalse();
    assertThat(count("SELECT count(*) FROM work")).isZero();
    assertThat(count("SELECT count(*) FROM task")).isZero();

    HarvestedWork real = harvested("10.22175/mmb.26137", today().minusDays(1));
    assertThat(writer.store(real, LayerMode.LIVE, TaskPriority.LIVE)).isEqualTo(LayerWriter.Stored.CREATED);
    assertThat(pager.store(pending.work(), Layer.OPENALEX, pending.ids(), TaskPriority.LIVE)).isFalse();
    assertThat(jdbc.queryForMap("SELECT title, publication_date FROM work"))
        .containsEntry("title", "Title of 10.22175/mmb.26137")
        .containsEntry("publication_date", java.sql.Date.valueOf(today().minusDays(1)));
    assertThat(count("SELECT count(*) FROM work_sighting WHERE layer = 'OPENALEX'")).isZero();
  }

  @Test
  void liveModeOldPaperGetsBackfillOrigin() {
    writer.store(harvested("10.5555/old", today().minusDays(121)), LayerMode.LIVE, TaskPriority.LIVE);
    writer.store(harvested("10.5555/recent", today().minusDays(119)), LayerMode.LIVE, TaskPriority.LIVE);
    writer.store(harvested("10.5555/undated", null), LayerMode.LIVE, TaskPriority.LIVE);
    // a year alone counts as its last day: this year is recent, the year before last is not
    writer.store(new HarvestedWork(work("10.5555/thisyear", "This year", null, today().getYear()), Layer.OAI,
        List.of(IdScheme.id(IdScheme.DOI, "10.5555/thisyear"))), LayerMode.LIVE, TaskPriority.LIVE);
    writer.store(new HarvestedWork(work("10.5555/oldyear", "Old year", null, today().getYear() - 2), Layer.OAI,
        List.of(IdScheme.id(IdScheme.DOI, "10.5555/oldyear"))), LayerMode.LIVE, TaskPriority.LIVE);

    assertThat(origin("10.5555/old")).isEqualTo("BACKFILL");
    assertThat(origin("10.5555/recent")).isEqualTo("LIVE");
    assertThat(origin("10.5555/undated")).isEqualTo("LIVE");
    assertThat(origin("10.5555/thisyear")).isEqualTo("LIVE");
    assertThat(origin("10.5555/oldyear")).isEqualTo("BACKFILL");
    // the content of an old paper waits behind the live work
    assertThat(contentPriority("10.5555/old")).isEqualTo(TaskPriority.BACKFILL.code());
    assertThat(contentPriority("10.5555/recent")).isEqualTo(TaskPriority.LIVE.code());
  }

  @Test
  void onboardingAndBackfillModesSetTheirOrigin() {
    writer.store(harvested("10.5555/onb", today().minusDays(3)), LayerMode.ONBOARDING, TaskPriority.REPROCESS);
    writer.store(harvested("10.5555/bf", today().minusDays(3)), LayerMode.BACKFILL, TaskPriority.BACKFILL);
    writer.store(harvested("10.5555/onbold", today().minusYears(3)), LayerMode.ONBOARDING, TaskPriority.REPROCESS);
    assertThat(origin("10.5555/onb")).isEqualTo("ONBOARDING");
    assertThat(origin("10.5555/onbold")).isEqualTo("ONBOARDING");
    assertThat(origin("10.5555/bf")).isEqualTo("BACKFILL");
  }

  @Test
  void pre2000Skipped() {
    assertThat(writer.store(harvested("10.5555/y1999", LocalDate.of(1999, 12, 31)), LayerMode.BACKFILL,
        TaskPriority.BACKFILL)).isEqualTo(LayerWriter.Stored.SKIPPED_TOO_OLD);
    assertThat(writer.store(new HarvestedWork(work("10.5555/yonly", "Year only", null, 1987), Layer.OAI,
        List.of(IdScheme.id(IdScheme.DOI, "10.5555/yonly"))), LayerMode.LIVE, TaskPriority.LIVE))
        .isEqualTo(LayerWriter.Stored.SKIPPED_TOO_OLD);
    assertThat(writer.store(harvested("10.5555/y2000", LocalDate.of(2000, 1, 1)), LayerMode.BACKFILL,
        TaskPriority.BACKFILL)).isEqualTo(LayerWriter.Stored.CREATED);

    assertThat(count("SELECT count(*) FROM work")).isEqualTo(1);
    assertThat(count("SELECT count(*) FROM task")).isEqualTo(1);
  }

  private org.catalogueoflife.garrulus.store.task.Task queued(String type) {
    Map<String, Object> t = jdbc.queryForMap("SELECT id, payload::text AS payload, dedup_key FROM task "
        + "WHERE type = ? AND state = 'QUEUED' ORDER BY id DESC LIMIT 1", type);
    return new org.catalogueoflife.garrulus.store.task.Task(((Number) t.get("id")).longValue(), type,
        (String) t.get("payload"), TaskPriority.LIVE, org.catalogueoflife.garrulus.store.task.TaskState.RUNNING, 1,
        java.time.Instant.now(), null, null, null, (String) t.get("dedup_key"), java.time.Instant.now());
  }

  @Test
  void aLateAbstractOfANamedWorkIsNamedAgain() throws Exception {
    // Crossref (or OpenAlex) brings the paper without an abstract; it is resolved and named on its title alone
    Work titleOnly = new Work(null, null, "10.5555/late-abs", null, "A new species of Aus from the Andes of Chile",
        today().minusDays(2), null, null, null, null, null, "article", null, null, null, null, null, null, null, null,
        null, null, null, null, null, null, null, null, null, null, null, null, null);
    writer.store(new HarvestedWork(titleOnly, Layer.CROSSREF, List.of(IdScheme.id(IdScheme.DOI, "10.5555/late-abs"))),
        LayerMode.LIVE, TaskPriority.LIVE);
    long id = count("SELECT id FROM work WHERE doi = '10.5555/late-abs'");
    resolve.handle(queued("RESOLVE_CONTENT"));
    String named = org.catalogueoflife.garrulus.indexer.finder.DocumentLoader.abstractSha(works.get(id));
    jdbc.update("UPDATE work SET state = 'INDEXED', names_doc_sha = ? WHERE id = ?", named, id);
    jdbc.update("UPDATE task SET state = 'DONE', finished = now()");

    // the OAI layer brings the abstract later that night
    assertThat(writer.store(harvested("10.5555/late-abs", today().minusDays(2)), LayerMode.LIVE, TaskPriority.LIVE))
        .isEqualTo(LayerWriter.Stored.MERGED);
    org.catalogueoflife.garrulus.store.task.Task again = queued("RESOLVE_CONTENT");
    assertThat(again.dedupKey()).startsWith("content:" + id + ":abs:");
    // the work was resolved before: a re-resolve uses the free routes only
    assertThat(again.payload().replace(" ", "")).contains("\"freeOnly\":true");
    java.util.concurrent.atomic.AtomicInteger paidCalls = new java.util.concurrent.atomic.AtomicInteger();
    org.catalogueoflife.garrulus.indexer.content.ContentRoute paid =
        new org.catalogueoflife.garrulus.indexer.content.ContentRoute() {
          @Override public String route() {
            return "PAID";
          }

          @Override public boolean applies(Work w, org.catalogueoflife.garrulus.store.source.Source s) {
            return true;
          }

          @Override public java.util.Optional<org.catalogueoflife.garrulus.indexer.content.FetchedContent> fetch(
              Work w, org.catalogueoflife.garrulus.store.source.Source s) {
            paidCalls.incrementAndGet();
            return java.util.Optional.empty();
          }

          @Override public boolean paid() {
            return true;
          }
        };
    new org.catalogueoflife.garrulus.indexer.content.ResolveContentHandler(List.of(paid), works, sources, contents,
        blobs, policy, spool, index, queue, tx, clock).handle(again);
    assertThat(paidCalls).hasValue(0);
    resolve.handle(again);
    String now = org.catalogueoflife.garrulus.indexer.finder.DocumentLoader.abstractSha(works.get(id));
    assertThat(now).isNotEqualTo(named);
    assertThat(queued("FIND_NAMES").dedupKey()).isEqualTo("names:" + id + ":" + now.substring(0, 12));
  }
}

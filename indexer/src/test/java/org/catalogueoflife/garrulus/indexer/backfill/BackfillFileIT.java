package org.catalogueoflife.garrulus.indexer.backfill;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.stubFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.catalogueoflife.garrulus.indexer.backfill.SnapshotFixtures.cut;
import static org.catalogueoflife.garrulus.indexer.backfill.SnapshotFixtures.gzip;
import static org.catalogueoflife.garrulus.indexer.backfill.SnapshotFixtures.record;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import org.catalogueoflife.garrulus.indexer.harvest.HarvestOutage;
import org.catalogueoflife.garrulus.indexer.task.ServiceOutageException;
import org.catalogueoflife.garrulus.store.backfill.BackfillFile;
import org.catalogueoflife.garrulus.store.task.Task;
import org.junit.jupiter.api.Test;

class BackfillFileIT extends AbstractBackfillIT {

  @org.springframework.beans.factory.annotation.Autowired org.catalogueoflife.garrulus.indexer.lang.LanguageService languages;
  @org.springframework.beans.factory.annotation.Autowired org.catalogueoflife.garrulus.store.work.WorkMapper works;

  static final String FILE = "data/jsonl/works/updated_date=2026-10-01/part_0000.gz";
  static final int N = 1200;

  /** Runs the BACKFILL task and claims the one file task. */
  private Task fileTask() throws Exception {
    manifest(file(FILE, N));
    enqueueBackfill("{\"fromYear\":2000,\"toYear\":2026}");
    assertThat(step()).isTrue();
    Task t = claim();
    assertThat(t.type()).isEqualTo(BackfillFileHandler.TYPE);
    return t;
  }

  @Test
  void truncatedFileFailsAndRetryIsIdempotent() throws Exception {
    source("S1", "FOLLOWED");
    List<String> lines = new ArrayList<>();
    for (int i = 0; i < N; i++) lines.add(record("W" + i, "S1", 2005 + i % 20, i % 2 == 0 ? "article" : "review"));
    byte[] whole = gzip(lines);
    serve(FILE, cut(whole, 0.8));

    Task t = fileTask();
    Throwable e = catchThrowable(() -> files.handle(t));
    assertThat(e).isNotNull().isNotInstanceOf(ServiceOutageException.class);
    assertThat(HarvestOutage.retryable(e)).isNull(); // a failure that uses an attempt, not an outage
    assertThat(queue.fail(t.id(), t.attempts(), e.toString(), 5, Duration.ZERO)).isTrue();

    long run = onlyRun();
    assertThat(runs.getFile(run, 0).doneAt()).isNull();
    assertThat(runs.getRun(run).state()).isEqualTo("RUNNING");
    long partial = count("SELECT count(*) FROM work");
    assertThat(partial).as("the chunks before the cut are committed").isBetween(500L, (long) N - 1);
    assertThat(count("SELECT count(*) FROM task WHERE type = 'RESOLVE_CONTENT'")).isEqualTo(partial);
    assertThat(runs.getFile(run, 0).worksCreated()).isEqualTo(partial); // committed with the works

    serve(FILE, whole);
    Task retry = claim();
    assertThat(retry.id()).isEqualTo(t.id());
    assertThat(retry.attempts()).isEqualTo(2);
    files.handle(retry);
    queue.complete(retry.id(), retry.attempts());

    assertThat(count("SELECT count(*) FROM work")).isEqualTo(N);
    assertThat(count("SELECT count(DISTINCT openalex_id) FROM work WHERE origin = 'BACKFILL'")).isEqualTo(N);
    assertThat(count("SELECT count(*) FROM task WHERE type = 'RESOLVE_CONTENT'")).isEqualTo(N);
    assertThat(count("SELECT count(DISTINCT dedup_key) FROM task WHERE type = 'RESOLVE_CONTENT'")).isEqualTo(N);
    BackfillFile f = runs.getFile(run, 0);
    assertThat(f.doneAt()).isNotNull();
    assertThat(f.recordsRead()).isEqualTo(N);
    assertThat(f.recordsKept()).isEqualTo(N);
    assertThat(f.worksCreated()).isEqualTo(N); // over both passes: the chunks of the broken pass count too
    assertThat(runs.getRun(run).state()).isEqualTo("DONE");
  }

  @Test
  void backfillFilesAnAliasWorkUnderItsJournal() throws Exception {
    long kept = source("S1", "FOLLOWED");
    jdbc.update("INSERT INTO source_openalex_alias (openalex_id, source_id) VALUES ('S2', ?)", kept);
    serve(FILE, gzip(List.of(record("W1", "S1", 2020, "article"), record("W2", "S2", 2021, "article"),
        record("W3", "S3", 2021, "article"))));
    Task t = fileTask();
    files.handle(t);
    queue.complete(t.id(), t.attempts());

    assertThat(count("SELECT count(*) FROM work")).isEqualTo(2); // S3 is nobody's journal
    assertThat(count("SELECT count(*) FROM work WHERE openalex_id = 'W2' AND source_id = " + kept)).isEqualTo(1);
    assertThat(count("SELECT count(*) FROM work WHERE openalex_id = 'W1' AND source_id = " + kept)).isEqualTo(1);
  }

  @Test
  void backfillWritesCandidates() throws Exception {
    source("S1", "FOLLOWED");
    serve(FILE, gzip(List.of(record("W1", "S1", 2020, "article").replaceFirst("\\}$",
        ",\"locations\":[{\"pdf_url\":\"https://pub.example/w1.pdf\",\"license\":\"cc-by\","
            + "\"source\":{\"type\":\"journal\"}},{\"pdf_url\":null,\"landing_page_url\":\"https://pub.example/w1\"}]}"),
        record("W2", "S1", 2021, "article"))));
    Task t = fileTask();
    files.handle(t);
    queue.complete(t.id(), t.attempts());

    long w1 = count("SELECT id FROM work WHERE openalex_id = 'W1'");
    assertThat(jdbc.queryForList("SELECT url || ' ' || origin || ' ' || licence || ' ' || repository FROM work_pdf_link "
        + "WHERE work_id = ?", String.class, w1)).containsExactly("https://pub.example/w1.pdf OPENALEX cc-by false");
    assertThat(count("SELECT count(*) FROM work_pdf_link")).isEqualTo(1);
  }

  @Test
  void placeholderRecordsAreNotKept() throws Exception {
    source("S1", "FOLLOWED");
    serve(FILE, gzip(List.of(record("W1", "S1", 2020, "article"),
        record("W2", "S1", 2025, "article").replace("Title of W2 &amp; more", "Title Pending 20154"))));
    Task t = fileTask();
    files.handle(t);
    queue.complete(t.id(), t.attempts());

    assertThat(count("SELECT count(*) FROM work")).isEqualTo(1);
    assertThat(count("SELECT count(*) FROM work WHERE openalex_id = 'W1'")).isEqualTo(1);
    BackfillFile f = runs.getFile(onlyRun(), 0);
    assertThat(f.recordsRead()).isEqualTo(2);
    assertThat(f.recordsKept()).isEqualTo(1);
  }

  @Test
  void backfilledOpenAlexLanguageIsEvidenceAndSurvivesNaming() throws Exception {
    source("S1", "FOLLOWED");
    serve(FILE, gzip(List.of(record("W1", "S1", 2020, "article").replaceFirst("\\}$", ",\"language\":\"de\"}"))));
    Task t = fileTask();
    files.handle(t);
    queue.complete(t.id(), t.attempts());

    long id = count("SELECT id FROM work");
    assertThat(jdbc.queryForMap("SELECT language, language_source FROM work WHERE id = ?", id))
        .containsEntry("language", "de").containsEntry("language_source", "OPENALEX");
    assertThat(count("SELECT count(*) FROM work_language_evidence WHERE work_id = " + id
        + " AND kind = 'OPENALEX' AND lang = 'de'")).isEqualTo(1);
    // naming: the title is too unclear to detect, the OpenAlex language stays
    languages.detectFromWork(works.get(id));
    languages.decide(id);
    assertThat(jdbc.queryForMap("SELECT language, language_source FROM work WHERE id = ?", id))
        .containsEntry("language", "de").containsEntry("language_source", "OPENALEX");
  }

  @Test
  void unavailableFileIsDeferredAsOutage() throws Exception {
    source("S1", "FOLLOWED");
    stubFor(get(urlPathEqualTo("/" + FILE)).willReturn(aResponse().withStatus(503)));

    Task t = fileTask();
    Throwable e = catchThrowable(() -> files.handle(t));
    assertThat(e).isInstanceOf(ServiceOutageException.class);
    assertThat(runs.getFile(onlyRun(), 0).doneAt()).isNull();
    assertThat(count("SELECT count(*) FROM work")).isZero();
  }
}

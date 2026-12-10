package org.catalogueoflife.garrulus.indexer.content.pdf;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.ok;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.stubFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static com.github.tomakehurst.wiremock.client.WireMock.verify;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.github.tomakehurst.wiremock.junit5.WireMockRuntimeInfo;
import com.github.tomakehurst.wiremock.junit5.WireMockTest;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import org.catalogueoflife.garrulus.indexer.AbstractPostgresIT;
import org.catalogueoflife.garrulus.indexer.content.LicencePolicy;
import org.catalogueoflife.garrulus.indexer.http.CrawlPolicy;
import org.catalogueoflife.garrulus.indexer.task.ServiceOutageException;
import org.catalogueoflife.garrulus.store.blob.BlobStore;
import org.catalogueoflife.garrulus.store.content.PdfCandidate;
import org.catalogueoflife.garrulus.store.content.PdfLinkMapper;
import org.catalogueoflife.garrulus.store.content.WorkPdf;
import org.catalogueoflife.garrulus.store.content.WorkPdfMapper;
import org.catalogueoflife.garrulus.store.crawl.CrawlHostMapper;
import org.catalogueoflife.garrulus.store.task.Task;
import org.catalogueoflife.garrulus.store.task.TaskPriority;
import org.catalogueoflife.garrulus.store.task.TaskQueue;
import org.catalogueoflife.garrulus.store.task.TaskState;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

/** The store lifecycle tasks: PDF_STORE_SYNC, PDF_PENDING and PDF_REGROBID. WireMock plays GROBID; never a real site. */
@WireMockTest
class PdfLifecycleIT extends AbstractPostgresIT {

  private static final String PROCESS = "/grobid/api/processFulltextDocument";
  private static final String VERSION = "/grobid/api/version";

  @TempDir Path blobs;

  @Autowired WorkPdfMapper pdfs;
  @Autowired PdfLinkMapper links;
  @Autowired CrawlHostMapper crawlHosts;
  @Autowired LicencePolicy policy;
  @Autowired TaskQueue queue;
  @Autowired JdbcTemplate jdbc;

  private PdfStore store;
  private PdfStoreSyncHandler sync;

  @BeforeEach
  void clean() {
    jdbc.update("DELETE FROM task");
    jdbc.update("DELETE FROM work_pdf");
    jdbc.update("DELETE FROM work_pdf_link");
    jdbc.update("DELETE FROM content");
    jdbc.update("DELETE FROM work");
    jdbc.update("DELETE FROM crawl_host");
    store = new PdfStore(blobs);
    sync = new PdfStoreSyncHandler(pdfs, crawlHosts, store, policy);
  }

  // ---- helpers

  private long work(String licence) {
    return jdbc.queryForObject("INSERT INTO work (doi, title, license, origin) VALUES (NULL, 'A title', ?, 'LIVE') "
        + "RETURNING id", Long.class, licence);
  }

  /** Stores the PDF in its tree and the row for the work; returns the sha. */
  private String stored(long workId, String variant, boolean open, String url, String licence) {
    byte[] bytes = PdfStoreTest.pdf(variant);
    String sha = store.put(bytes, open);
    pdfs.insert(new WorkPdf(workId, sha, url, bytes.length, open ? "OPEN" : "CLOSED", licence, null));
    return sha;
  }

  private static Task task(String type, String payload) {
    return new Task(0, type, payload, TaskPriority.REPROCESS, TaskState.RUNNING, 1, Instant.now(), null, null, null,
        null, null);
  }

  private String storeOf(long workId, String sha) {
    return pdfs.forWork(workId).stream().filter(p -> p.sha256().equals(sha)).findFirst().orElseThrow().store();
  }

  private Path file(String tree, String sha, String suffix) {
    return blobs.resolve(tree).resolve(sha.substring(0, 2)).resolve(sha + suffix);
  }

  private List<Map<String, Object>> tasks(String type) {
    return jdbc.queryForList("SELECT payload::text AS payload, priority, dedup_key FROM task WHERE type = ? "
        + "ORDER BY id", type);
  }

  private static void grobid(String version) {
    stubFor(get(urlPathEqualTo(VERSION)).willReturn(ok("{\"version\":\"" + version + "\",\"revision\":\"x\"}")
        .withHeader("Content-Type", "application/json")));
    stubFor(post(urlPathEqualTo(PROCESS)).willReturn(aResponse().withHeader("Content-Type", "application/xml")
        .withBody(PdfRouteIT.tei())));
  }

  private PdfRegrobidHandler regrobid(WireMockRuntimeInfo w) {
    return new PdfRegrobidHandler(new PdfProperties(true, w.getHttpBaseUrl() + "/grobid", 104_857_600L, 5000, 5, ""),
        store, pdfs, queue, Clock.systemUTC());
  }

  private static void deleteTree(Path dir) throws IOException {
    if (!Files.isDirectory(dir)) return;
    try (Stream<Path> s = Files.walk(dir)) {
      for (Path p : s.sorted(Comparator.reverseOrder()).toList()) Files.delete(p);
    }
  }

  // ---- PDF_STORE_SYNC

  @Test
  void licenceChangeMovesTheFile() {
    long becameOpen = work("cc-by"); // was closed
    long becameClosed = work("cc-by-nc"); // was open
    String s1 = stored(becameOpen, "lc1", false, "https://lc.example/1.pdf", null);
    String s2 = stored(becameClosed, "lc2", true, "https://lc.example/2.pdf", "cc-by");

    sync.handle(task(PdfStoreSyncHandler.TYPE, "{}"));

    assertThat(storeOf(becameOpen, s1)).isEqualTo("OPEN");
    assertThat(file("pdf-open", s1, ".pdf")).exists();
    assertThat(file("pdf-closed", s1, ".pdf")).doesNotExist();
    assertThat(storeOf(becameClosed, s2)).isEqualTo("CLOSED");
    assertThat(file("pdf-closed", s2, ".pdf")).exists();
    assertThat(file("pdf-open", s2, ".pdf")).doesNotExist();
    // nothing left to do: a second run changes nothing
    PdfStoreSyncHandler.Result again = sync.run();
    assertThat(again.moved() + again.copied() + again.deleted() + again.missing()).isZero();
  }

  @Test
  void aPdfFetchedUnderAClosedLicenceStaysClosedWhenTheWorkOpens() {
    long w = work("cc-by");
    String sha = stored(w, "fetched-nc", false, "https://lc.example/nc.pdf", "cc-by-nc");

    PdfStoreSyncHandler.Result r = sync.run();

    assertThat(r.moved() + r.copied()).isZero();
    assertThat(storeOf(w, sha)).isEqualTo("CLOSED");
    assertThat(file("pdf-open", sha, ".pdf")).doesNotExist();
  }

  @Test
  void licenceChangeMovesTheTeiWithThePdf() {
    long w = work("cc0");
    String sha = stored(w, "tei1", false, "https://lc.example/t.pdf", null);
    store.putTei(sha, false, "0.8.2", "<TEI>old</TEI>".getBytes(StandardCharsets.UTF_8));
    store.putTei(sha, false, "0.9.0", "<TEI>new</TEI>".getBytes(StandardCharsets.UTF_8));
    store.markUnreadable(sha, false, "0.7.0");

    sync.handle(task(PdfStoreSyncHandler.TYPE, "{}"));

    assertThat(store.getTei(sha, true, "0.8.2")).isPresent();
    assertThat(store.getTei(sha, true, "0.9.0")).isPresent();
    assertThat(store.unreadable(sha, true, "0.7.0")).isTrue();
    assertThat(file("pdf-closed", sha, ".0.8.2.tei.xml.gz")).doesNotExist();
    assertThat(file("pdf-closed", sha, ".0.9.0.tei.xml.gz")).doesNotExist();
    assertThat(file("pdf-closed", sha, ".0.7.0.unreadable")).doesNotExist();
  }

  @Test
  void reservedHostsClosedPdfsAreDeleted() {
    // the host key as the crawler records it, from a URL that carries credentials
    String reserved = "https://tok:secret@Reserved.Example/files/a.pdf";
    crawlHosts.markTdmReserved(CrawlPolicy.hostKey(java.net.URI.create(reserved)), Instant.now());
    long closedOnHost = work(null);
    long openOnHost = work("cc-by");
    long closedElsewhere = work(null);
    String gone = stored(closedOnHost, "rh1", false, reserved, null);
    store.putTei(gone, false, "0.8.2", "<TEI/>".getBytes(StandardCharsets.UTF_8));
    String keptOpen = stored(openOnHost, "rh2", true, "https://reserved.example/files/b.pdf", "cc-by");
    String keptElsewhere = stored(closedElsewhere, "rh3", false, "https://free.example/c.pdf", null);

    sync.handle(task(PdfStoreSyncHandler.TYPE, "{}"));

    assertThat(pdfs.forWork(closedOnHost)).isEmpty();
    assertThat(file("pdf-closed", gone, ".pdf")).doesNotExist();
    assertThat(file("pdf-closed", gone, ".0.8.2.tei.xml.gz")).doesNotExist();
    assertThat(pdfs.forWork(openOnHost)).hasSize(1);
    assertThat(file("pdf-open", keptOpen, ".pdf")).exists();
    assertThat(pdfs.forWork(closedElsewhere)).hasSize(1);
    assertThat(file("pdf-closed", keptElsewhere, ".pdf")).exists();
  }

  @Test
  void reservationOverHttpsDeletesAPdfFetchedOverHttp() {
    crawlHosts.markTdmReserved("https://res-scheme.example", Instant.now());
    long w = work(null);
    String sha = stored(w, "rs1", false, "http://res-scheme.example:8080/a.pdf", null);

    assertThat(sync.run().deleted()).isEqualTo(1);

    assertThat(pdfs.forWork(w)).isEmpty();
    assertThat(file("pdf-closed", sha, ".pdf")).doesNotExist();
  }

  @Test
  void reservationOfTheHostThatServedThePdfDeletesIt() {
    crawlHosts.markTdmReserved("https://served.example", Instant.now());
    long w = work(null);
    byte[] bytes = PdfStoreTest.pdf("served");
    String sha = store.put(bytes, false);
    pdfs.insert(new WorkPdf(w, sha, "https://asked.example/a.pdf", bytes.length, "CLOSED", null, null,
        "https://served.example/files/a.pdf"));

    assertThat(sync.run().deleted()).isEqualTo(1);

    assertThat(file("pdf-closed", sha, ".pdf")).doesNotExist();
  }

  @Test
  void sharedFileKeptWhileAnotherRowHoldsIt() {
    // one file, two works in the open tree; the second work's licence is not open
    long a = work("cc-by");
    long b = work("cc-by-nc");
    String sha = stored(a, "shared", true, "https://s.example/x.pdf", "cc-by");
    pdfs.insert(new WorkPdf(b, sha, "https://s.example/x.pdf", 1, "OPEN", "cc-by", null));
    store.putTei(sha, true, "0.8.2", "<TEI/>".getBytes(StandardCharsets.UTF_8));

    sync.handle(task(PdfStoreSyncHandler.TYPE, "{}"));

    assertThat(storeOf(a, sha)).isEqualTo("OPEN");
    assertThat(storeOf(b, sha)).isEqualTo("CLOSED");
    assertThat(file("pdf-open", sha, ".pdf")).exists(); // a still needs it
    assertThat(file("pdf-open", sha, ".0.8.2.tei.xml.gz")).exists();
    assertThat(file("pdf-closed", sha, ".pdf")).exists(); // copied for b
    assertThat(file("pdf-closed", sha, ".0.8.2.tei.xml.gz")).exists();

    // a's licence closes too: the last row leaves the open tree, which then drops its copy
    jdbc.update("UPDATE work SET license = 'cc-by-nc' WHERE id = ?", a);
    sync.handle(task(PdfStoreSyncHandler.TYPE, "{}"));
    assertThat(storeOf(a, sha)).isEqualTo("CLOSED");
    assertThat(file("pdf-open", sha, ".pdf")).doesNotExist();
    assertThat(file("pdf-open", sha, ".0.8.2.tei.xml.gz")).doesNotExist();
    assertThat(file("pdf-closed", sha, ".pdf")).exists();
  }

  @Test
  void sharedFileBothDirectionsAtOnce() {
    // a's open row should close, b's closed row should open: both trees end up with the file
    long a = work("cc-by-nc");
    long b = work("cc0");
    String sha = stored(a, "mixed", true, "https://m.example/x.pdf", "cc-by");
    pdfs.insert(new WorkPdf(b, sha, "https://m.example/x.pdf", 1, "CLOSED", null, null));

    sync.handle(task(PdfStoreSyncHandler.TYPE, "{}"));

    assertThat(storeOf(a, sha)).isEqualTo("CLOSED");
    assertThat(storeOf(b, sha)).isEqualTo("OPEN");
    assertThat(file("pdf-open", sha, ".pdf")).exists();
    assertThat(file("pdf-closed", sha, ".pdf")).exists();
  }

  @Test
  void reservedHostDeletionKeepsAFileAnotherClosedRowHolds() {
    crawlHosts.markTdmReserved("https://res2.example", Instant.now());
    long a = work(null);
    long b = work(null);
    String sha = stored(a, "keep", false, "https://res2.example/k.pdf", null);
    pdfs.insert(new WorkPdf(b, sha, "https://mirror.example/k.pdf", 1, "CLOSED", null, null));

    sync.handle(task(PdfStoreSyncHandler.TYPE, "{}"));

    assertThat(pdfs.forWork(a)).isEmpty();
    assertThat(pdfs.forWork(b)).hasSize(1);
    assertThat(file("pdf-closed", sha, ".pdf")).exists();
  }

  @Test
  void missingClosedFileIsSkipped() throws IOException {
    crawlHosts.markTdmReserved("https://res3.example", Instant.now());
    long moves = work("cc-by"); // closed row whose licence is open: would move
    long reserved = work(null); // closed row on a reserved host: would be deleted
    long fine = work(null);
    String s1 = stored(moves, "miss1", false, "https://free.example/1.pdf", null);
    String s2 = stored(reserved, "miss2", false, "https://res3.example/2.pdf", null);
    String s3 = stored(fine, "miss3", false, "https://free.example/3.pdf", null);
    deleteTree(blobs.resolve("pdf-closed")); // by hand, the emergency

    PdfStoreSyncHandler.Result r = sync.run();
    sync.handle(task(PdfStoreSyncHandler.TYPE, "{}")); // and through the task: no error

    assertThat(r.missing()).isEqualTo(2);
    assertThat(storeOf(moves, s1)).isEqualTo("CLOSED");
    assertThat(storeOf(reserved, s2)).isEqualTo("CLOSED");
    assertThat(storeOf(fine, s3)).isEqualTo("CLOSED");
    assertThat(file("pdf-open", s1, ".pdf")).doesNotExist();
  }

  // ---- PDF_PENDING

  private PdfPendingHandler pending(WireMockRuntimeInfo w) {
    return new PdfPendingHandler(links, pdfs, store, new PdfProperties(true, w.getHttpBaseUrl() + "/grobid",
        104_857_600L, 5000, 5, ""), queue, Clock.systemUTC(), 2000);
  }

  @Test
  void pendingQueuesUntriedRetryDueAndUnconvertedWorksLiveFirst(WireMockRuntimeInfo w) throws Exception {
    grobid("0.9.0");
    long backfill = jdbc.queryForObject("INSERT INTO work (title, origin) VALUES ('B', 'BACKFILL') RETURNING id",
        Long.class);
    long untried = work("cc-by");
    long downOld = work(null);
    long downNew = work(null);
    long tried = work(null);
    long unconverted = work(null);
    long converted = work(null);
    long unreadable = work(null);
    long full = work(null);
    links.add(backfill, new PdfCandidate("https://p.example/b.pdf", "OPENALEX", null, false));
    links.add(untried, new PdfCandidate("https://p.example/1.pdf", "OPENALEX", null, false));
    links.add(downOld, new PdfCandidate("https://p.example/d.pdf", "OAI", null, true));
    links.setOutcome(downOld, "https://p.example/d.pdf", "DOWN");
    jdbc.update("UPDATE work_pdf_link SET last_try = now() - interval '2 days' WHERE work_id = ?", downOld);
    links.add(downNew, new PdfCandidate("https://p.example/n.pdf", "OAI", null, true));
    links.setOutcome(downNew, "https://p.example/n.pdf", "CAPPED");
    links.add(tried, new PdfCandidate("https://p.example/3.pdf", "OAI", null, true));
    links.setOutcome(tried, "https://p.example/3.pdf", "NOT_PDF");
    stored(unconverted, "pending-u", false, "https://p.example/u.pdf", null);
    String c = stored(converted, "pending-c", false, "https://p.example/c.pdf", null);
    store.putTei(c, false, "0.8.0", "<TEI/>".getBytes(StandardCharsets.UTF_8));
    String u = stored(unreadable, "pending-x", true, "https://p.example/x.pdf", "cc-by");
    store.markUnreadable(u, true, "0.9.0");
    links.add(full, new PdfCandidate("https://p.example/f.pdf", "OAI", null, true));
    jdbc.update("UPDATE work SET text_level = 'FULLTEXT' WHERE id = ?", full);

    pending(w).handle(task(PdfPendingHandler.TYPE, "{}"));

    List<Map<String, Object>> resolve = tasks("RESOLVE_CONTENT");
    assertThat(resolve).extracting(m -> m.get("dedup_key")).containsExactly("resolve:pdf:" + untried,
        "resolve:pdf:" + downOld, "resolve:pdf:" + unconverted, "resolve:pdf:" + backfill);
    assertThat(resolve).extracting(m -> ((Number) m.get("priority")).intValue())
        .containsOnly(TaskPriority.REPROCESS.code());
    assertThat(resolve.get(0).get("payload").toString()).contains("\"workId\"").contains("" + untried)
        .contains("\"freeOnly\"");
    assertThat(tasks(PdfPendingHandler.TYPE)).isEmpty(); // no continuation: the next run starts again
  }

  @Test
  void pendingQueuesAtMostItsLimit(WireMockRuntimeInfo w) throws Exception {
    grobid("0.9.0");
    long a = work(null);
    long b = work(null);
    String sa = stored(a, "limit-a", false, "https://p.example/a.pdf", null);
    store.putTei(sa, false, "0.9.0", "<TEI/>".getBytes(StandardCharsets.UTF_8)); // converted: skipped
    links.add(b, new PdfCandidate("https://p.example/b.pdf", "OAI", null, true));
    long c = work(null);
    links.add(c, new PdfCandidate("https://p.example/c.pdf", "OAI", null, true));

    pending(w).handle(task(PdfPendingHandler.TYPE, "{\"limit\":1}"));

    assertThat(tasks("RESOLVE_CONTENT")).extracting(m -> m.get("dedup_key")).containsExactly("resolve:pdf:" + b);
    assertThat(tasks(PdfPendingHandler.TYPE)).isEmpty();
  }

  @Test
  void pendingDefersWhileGrobidIsDown(WireMockRuntimeInfo w) {
    long a = work(null);
    links.add(a, new PdfCandidate("https://p.example/a.pdf", "OAI", null, true));
    stubFor(get(urlPathEqualTo(VERSION)).willReturn(aResponse().withStatus(503)));

    assertThrows(ServiceOutageException.class, () -> pending(w).handle(task(PdfPendingHandler.TYPE, "{}")));

    assertThat(tasks("RESOLVE_CONTENT")).isEmpty();
  }

  @Test
  void pendingIsScheduledDailyBehindTheHarvestSwitch() {
    org.springframework.mock.env.MockEnvironment env = new org.springframework.mock.env.MockEnvironment();
    PdfScheduler s = new PdfScheduler(queue, Clock.systemUTC(), env, 2000);
    s.pending();
    assertThat(tasks(PdfPendingHandler.TYPE)).isEmpty();
    env.setProperty("garrulus.harvest.enabled", "true");
    s.pending();
    s.pending();
    List<Map<String, Object>> t = tasks(PdfPendingHandler.TYPE);
    assertThat(t).hasSize(1);
    assertThat(t.get(0).get("dedup_key").toString()).startsWith("pdf-pending:");
    assertThat(t.get(0).get("payload").toString()).contains("\"limit\": 2000");
  }

  // ---- PDF_REGROBID

  @Test
  void regrobidWritesNewTeiAndEnqueuesResolveForTheWorks(WireMockRuntimeInfo w) throws Exception {
    grobid("0.9.0");
    long a = work("cc-by");
    long b = work("cc-by");
    String sha = stored(a, "rg1", true, "https://rg.example/1.pdf", "cc-by");
    pdfs.insert(new WorkPdf(b, sha, "https://rg.example/1.pdf", 1, "OPEN", "cc-by", null)); // shares the file
    store.putTei(sha, true, "0.8.2", "<TEI>old</TEI>".getBytes(StandardCharsets.UTF_8));

    regrobid(w).handle(task(PdfRegrobidHandler.TYPE, "{\"afterId\":" + (a - 1) + ",\"batch\":200}"));

    assertThat(file("pdf-open", sha, ".0.9.0.tei.xml.gz")).exists();
    assertThat(store.getTei(sha, true, "0.9.0").map(x -> new String(x, StandardCharsets.UTF_8)))
        .contains(PdfRouteIT.tei());
    assertThat(file("pdf-open", sha, ".0.8.2.tei.xml.gz")).exists(); // the old TEI stays
    List<Map<String, Object>> resolve = tasks("RESOLVE_CONTENT");
    assertThat(resolve).extracting(m -> m.get("dedup_key"))
        .containsExactlyInAnyOrder("resolve:regrobid:" + a + ":0.9.0", "resolve:regrobid:" + b + ":0.9.0");
    assertThat(resolve.get(0).get("payload").toString()).contains("\"reprocess\"").contains("true");
    assertThat(((Number) resolve.get(0).get("priority")).intValue()).isEqualTo(TaskPriority.REPROCESS.code());
    verify(1, postRequestedFor(urlPathEqualTo(PROCESS)));
    assertThat(tasks(PdfRegrobidHandler.TYPE)).isEmpty();
  }

  @Test
  void regrobidSkipsWorksWithCurrentTei(WireMockRuntimeInfo w) throws Exception {
    grobid("0.9.0");
    long id = work("cc-by");
    String sha = stored(id, "rg2", true, "https://rg.example/2.pdf", "cc-by");
    store.putTei(sha, true, "0.9.0", "<TEI/>".getBytes(StandardCharsets.UTF_8));
    long unreadable = work(null);
    String sha2 = stored(unreadable, "rg3", false, "https://rg.example/3.pdf", null);
    store.markUnreadable(sha2, false, "0.9.0");

    regrobid(w).handle(task(PdfRegrobidHandler.TYPE, "{\"afterId\":" + (id - 1) + "}"));

    verify(0, postRequestedFor(urlPathEqualTo(PROCESS)));
    assertThat(tasks("RESOLVE_CONTENT")).isEmpty();
  }

  @Test
  void regrobidMarksUnreadableAndSkipsMissingFiles(WireMockRuntimeInfo w) throws Exception {
    grobid("0.9.0");
    stubFor(post(urlPathEqualTo(PROCESS)).willReturn(aResponse().withStatus(500)));
    long bad = work(null);
    long missing = work("cc-by");
    String sha = stored(bad, "rg4", false, "https://rg.example/4.pdf", null);
    String gone = stored(missing, "rg5", true, "https://rg.example/5.pdf", "cc-by");
    try {
      Files.delete(file("pdf-open", gone, ".pdf"));
    } catch (IOException e) {
      throw new IllegalStateException(e);
    }

    regrobid(w).handle(task(PdfRegrobidHandler.TYPE, "{\"afterId\":" + (bad - 1) + "}"));

    assertThat(store.unreadable(sha, false, "0.9.0")).isTrue();
    assertThat(store.getTei(sha, false, "0.9.0")).isEmpty();
    assertThat(tasks("RESOLVE_CONTENT")).isEmpty();
    verify(1, postRequestedFor(urlPathEqualTo(PROCESS))); // the missing one was not sent
  }

  @Test
  void regrobidMovesPastAPdfGrobidCannotFinish(WireMockRuntimeInfo w) throws Exception {
    grobid("0.9.0");
    stubFor(post(urlPathEqualTo(PROCESS)).willReturn(aResponse().withHeader("Content-Type", "application/xml")
        .withBody(PdfRouteIT.tei()).withFixedDelay(3000)));
    long id = work(null);
    String sha = stored(id, "rg-slow", false, "https://rg.example/slow.pdf", null);
    PdfRegrobidHandler h = new PdfRegrobidHandler(new PdfProperties(true, w.getHttpBaseUrl() + "/grobid",
        104_857_600L, 5000, 5, "").withGrobidTimeout(java.time.Duration.ofMillis(300)), store, pdfs, queue,
        Clock.systemUTC());

    h.handle(task(PdfRegrobidHandler.TYPE, "{\"afterId\":" + (id - 1) + "}")); // no outage: the batch goes on

    assertThat(store.unreadable(sha, false, "0.9.0")).isTrue();
    assertThat(tasks("RESOLVE_CONTENT")).isEmpty();
  }

  @Test
  void regrobidDefersWithoutAnAttemptWhenGrobidIsDown(WireMockRuntimeInfo w) {
    grobid("0.9.0");
    stubFor(post(urlPathEqualTo(PROCESS)).willReturn(aResponse().withStatus(503)));
    long id = work(null);
    stored(id, "rg6", false, "https://rg.example/6.pdf", null);

    ServiceOutageException e = assertThrows(ServiceOutageException.class,
        () -> regrobid(w).handle(task(PdfRegrobidHandler.TYPE, "{\"afterId\":" + (id - 1) + "}")));

    assertThat(e.service()).isEqualTo("GROBID");
    assertThat(e.retryAt()).isAfter(Instant.now().plusSeconds(25 * 60));
    assertThat(tasks("RESOLVE_CONTENT")).isEmpty();
  }

  @Test
  void regrobidContinuesPerBatch(WireMockRuntimeInfo w) throws Exception {
    grobid("0.9.0");
    long a = work(null);
    long b = work(null);
    stored(a, "rg7", false, "https://rg.example/7.pdf", null);
    stored(b, "rg8", false, "https://rg.example/8.pdf", null);

    regrobid(w).handle(task(PdfRegrobidHandler.TYPE, "{\"afterId\":" + (a - 1) + ",\"batch\":1}"));

    List<Map<String, Object>> next = tasks(PdfRegrobidHandler.TYPE);
    assertThat(next).hasSize(1);
    assertThat(next.get(0).get("payload").toString()).contains("\"afterId\"").contains("" + a).contains("\"batch\"");
    assertThat(((Number) next.get(0).get("priority")).intValue()).isEqualTo(TaskPriority.REPROCESS.code());
    assertThat(BlobStore.sha256(PdfStoreTest.pdf("rg7"))).isNotEmpty();
  }

  @Test
  void schedulerEnqueuesTheDailySyncOnce() {
    PdfScheduler scheduler = new PdfScheduler(queue, Clock.systemUTC(),
        new org.springframework.mock.env.MockEnvironment(), 2000);
    scheduler.enqueue();
    scheduler.enqueue();
    List<Map<String, Object>> t = tasks(PdfStoreSyncHandler.TYPE);
    assertThat(t).hasSize(1);
    assertThat(t.get(0).get("dedup_key").toString()).startsWith("pdf-store-sync:");
  }
}

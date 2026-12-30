package org.catalogueoflife.garrulus.indexer.content.pdf;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.anyRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.anyUrl;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.ok;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.stubFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static com.github.tomakehurst.wiremock.client.WireMock.verify;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.github.tomakehurst.wiremock.junit5.WireMockRuntimeInfo;
import com.github.tomakehurst.wiremock.junit5.WireMockTest;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import org.catalogueoflife.garrulus.indexer.AbstractPostgresIT;
import org.catalogueoflife.garrulus.indexer.TestHttpClients;
import org.catalogueoflife.garrulus.indexer.content.ContentRoute;
import org.catalogueoflife.garrulus.indexer.content.FetchedContent;
import org.catalogueoflife.garrulus.indexer.content.LicencePolicy;
import org.catalogueoflife.garrulus.indexer.content.ResolveContentHandler;
import org.catalogueoflife.garrulus.indexer.finder.Spool;
import org.catalogueoflife.garrulus.indexer.http.CrawlPolicy;
import org.catalogueoflife.garrulus.indexer.http.PoliteHttp;
import org.catalogueoflife.garrulus.indexer.http.TdmRep;
import org.catalogueoflife.garrulus.indexer.http.TrustedAuthorities;
import org.catalogueoflife.garrulus.indexer.task.ServiceOutageException;
import org.catalogueoflife.garrulus.indexer.zobodat.ZobodatProperties;
import org.catalogueoflife.garrulus.store.blob.BlobStore;
import org.catalogueoflife.garrulus.store.content.ContentMapper;
import org.catalogueoflife.garrulus.store.content.PdfCandidate;
import org.catalogueoflife.garrulus.store.content.PdfLinkMapper;
import org.catalogueoflife.garrulus.store.content.WorkPdfLink;
import org.catalogueoflife.garrulus.store.content.WorkPdfMapper;
import org.catalogueoflife.garrulus.store.crawl.CrawlHostMapper;
import org.catalogueoflife.garrulus.store.crawl.TdmRepMapper;
import org.catalogueoflife.garrulus.store.index.IndexMapper;
import org.catalogueoflife.garrulus.store.net.PublicHost;
import org.catalogueoflife.garrulus.store.notice.AdminNoticeMapper;
import org.catalogueoflife.garrulus.store.source.Source;
import org.catalogueoflife.garrulus.store.source.SourceMapper;
import org.catalogueoflife.garrulus.store.task.Task;
import org.catalogueoflife.garrulus.store.task.TaskMapper;
import org.catalogueoflife.garrulus.store.task.TaskPriority;
import org.catalogueoflife.garrulus.store.task.TaskQueue;
import org.catalogueoflife.garrulus.store.task.TaskState;
import org.catalogueoflife.garrulus.store.usage.ApiUsageMapper;
import org.catalogueoflife.garrulus.store.work.Work;
import org.catalogueoflife.garrulus.store.work.WorkMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * The PDFs of the history: RESOLVE_CONTENT leaves them out, PDF_PENDING queues them, PDF_FETCH stores one and PDF_READ
 * has GROBID read it. WireMock plays the sites and GROBID; never a real site.
 */
@WireMockTest
class PdfTasksIT extends AbstractPostgresIT {

  private static final PublicHost SITES = new PublicHost(PublicHost.DNS, Set.of("127.0.0.1", "localhost"));
  private static final String PROCESS = "/grobid/api/processFulltextDocument";
  private static final String VERSION = "/grobid/api/version";
  /** The run_after of a task under test: its follow-ups take it over. */
  private static final Instant RUN_AFTER = Instant.now().minus(Duration.ofDays(3)).truncatedTo(ChronoUnit.SECONDS);

  @TempDir Path blobs;

  @Autowired WorkMapper works;
  @Autowired SourceMapper sources;
  @Autowired ContentMapper contents;
  @Autowired BlobStore blobStore;
  @Autowired LicencePolicy policy;
  @Autowired Spool spool;
  @Autowired IndexMapper index;
  @Autowired TransactionTemplate tx;
  @Autowired WorkPdfMapper pdfs;
  @Autowired PdfLinkMapper links;
  @Autowired CrawlHostMapper crawlHosts;
  @Autowired TdmRepMapper tdmRows;
  @Autowired ApiUsageMapper usage;
  @Autowired AdminNoticeMapper notices;
  @Autowired TaskQueue queue;
  @Autowired TaskMapper taskRows;
  @Autowired JdbcTemplate jdbc;

  private PdfStore store;
  private PoliteHttp http;

  @BeforeEach
  void clean() {
    jdbc.update("DELETE FROM task");
    jdbc.update("DELETE FROM work_pdf");
    jdbc.update("DELETE FROM work_pdf_link");
    jdbc.update("DELETE FROM content");
    jdbc.update("DELETE FROM work");
    jdbc.update("DELETE FROM crawl_host");
    jdbc.update("DELETE FROM api_usage WHERE service LIKE 'PDF%'");
    jdbc.update("DELETE FROM admin_notice WHERE kind = 'PDF_STORE_FULL'");
    store = new PdfStore(blobs);
    http = http(Map.of());
  }

  // ---- set up

  /** {@code spacing}: the least time between two requests to a host. */
  private PoliteHttp http(Map<String, Duration> spacing) {
    CrawlPolicy crawl = new CrawlPolicy(crawlHosts, Clock.systemUTC(), Duration.ZERO, Map.of());
    return new PoliteHttp(TestHttpClients.production(), spacing, PoliteHttp.userAgent(), Clock.systemUTC(), d -> { },
        PoliteHttp.DEFAULT_MAX_RESPONSE_BYTES, SITES, TrustedAuthorities.NONE, crawl);
  }

  private static PdfProperties props(WireMockRuntimeInfo w) {
    return new PdfProperties(true, w.getHttpBaseUrl() + "/grobid", 104_857_600L, 5000, 5, "");
  }

  private PdfRoute route(PdfProperties p) {
    return new PdfRoute(p, store, http, new TdmRep(http, tdmRows, Clock.systemUTC()), links, pdfs, crawlHosts, usage,
        notices, contents, policy, Clock.systemUTC(), word -> false, null);
  }

  private ResolveContentHandler resolve(ContentRoute... routes) {
    return new ResolveContentHandler(List.of(routes), works, sources, contents, blobStore, policy, spool, index, queue,
        tx, Clock.systemUTC());
  }

  private void fetch(PdfRoute r, long id) throws Exception {
    new PdfFetchHandler(r, works, queue, Clock.systemUTC()).handle(task(PdfFetchHandler.TYPE, id, Instant.now()));
  }

  private void read(PdfRoute r, long id) throws Exception {
    new PdfReadHandler(r, resolve(r), works, queue).handle(task(PdfReadHandler.TYPE, id, Instant.now()));
  }

  private void pending(PdfRoute r, int limit) throws Exception {
    new PdfPendingHandler(r, links, taskRows, queue, Clock.systemUTC(), limit, ZobodatProperties.OFF)
        .handle(new Task(0, PdfPendingHandler.TYPE, "{}", TaskPriority.REPROCESS, TaskState.RUNNING, 1, Instant.now(),
            null, null, null, null, null));
  }

  private static Task task(String type, long workId, Instant created) {
    return new Task(0, type, "{\"workId\":" + workId + "}", TaskPriority.BACKFILL, TaskState.RUNNING, 1, RUN_AFTER, null,
        null, null, null, created);
  }

  private static void grobid() {
    stubFor(get(urlPathEqualTo(VERSION)).willReturn(ok("{\"version\":\"0.9.0\"}")
        .withHeader("Content-Type", "application/json")));
    stubFor(post(urlPathEqualTo(PROCESS)).willReturn(aResponse().withHeader("Content-Type", "application/xml")
        .withBody(PdfRouteIT.tei())));
  }

  private static void grobidDown() {
    stubFor(get(urlPathEqualTo(VERSION)).willReturn(aResponse().withStatus(503)));
    stubFor(post(urlPathEqualTo(PROCESS)).willReturn(aResponse().withStatus(503)));
  }

  private static void pdfAt(String path, String variant) {
    stubFor(get(urlEqualTo(path)).willReturn(aResponse().withHeader("Content-Type", "application/pdf")
        .withBody(PdfStoreTest.pdf(variant))));
  }

  /** A work that RESOLVE_CONTENT left with its abstract. */
  private long work(String origin) {
    return jdbc.queryForObject("INSERT INTO work (title, abstract, license, origin, text_level, state) "
        + "VALUES ('A title', 'An abstract.', 'cc-by', ?, 'ABSTRACT_ONLY', 'CONTENT_RESOLVED') RETURNING id", Long.class,
        origin);
  }

  private String candidate(long workId, WireMockRuntimeInfo w, String path) {
    String url = "http://127.0.0.1:" + w.getHttpPort() + path;
    links.add(workId, new PdfCandidate(url, "OPENALEX", null, false));
    jdbc.update("UPDATE work_pdf_link SET first_seen = clock_timestamp() WHERE work_id = ? AND url = ?", workId, url);
    return url;
  }

  private String outcome(long workId, String url) {
    return links.forWork(workId).stream().filter(l -> l.url().equals(url)).findFirst().map(WorkPdfLink::outcome)
        .orElse(null);
  }

  private void tried(long workId, String url, String outcome, String ago) {
    links.setOutcome(workId, url, outcome);
    jdbc.update("UPDATE work_pdf_link SET last_try = now() - ?::interval WHERE work_id = ? AND url = ?", ago, workId, url);
  }

  private int used(String service) {
    Map<String, Object> row = usage.get(service, LocalDate.now(ZoneOffset.UTC));
    return row == null ? 0 : ((Number) row.get("calls")).intValue();
  }

  private List<String> keys(String type) {
    return jdbc.queryForList("SELECT dedup_key FROM task WHERE type = ? ORDER BY id", String.class, type);
  }

  private List<Integer> priorities(String type) {
    return jdbc.queryForList("SELECT priority FROM task WHERE type = ? ORDER BY id", Integer.class, type);
  }

  // ---- RESOLVE_CONTENT and the history

  @Test
  void anArticleOfTheHistoryIsNotKeptWaitingForItsPdf(WireMockRuntimeInfo w) throws Exception {
    grobid();
    pdfAt("/a.pdf", "a");
    long id = jdbc.queryForObject("INSERT INTO work (title, abstract, origin) VALUES ('T', 'An abstract.', 'BACKFILL') "
        + "RETURNING id", Long.class);
    String url = candidate(id, w, "/a.pdf");
    PdfRoute r = route(props(w));

    resolve(r).handle(task(ResolveContentHandler.TYPE, id, Instant.now()));

    assertThat(works.get(id).textLevel()).isEqualTo("ABSTRACT_ONLY");
    assertThat(works.get(id).state()).isEqualTo("CONTENT_RESOLVED");
    assertThat(keys("FIND_NAMES")).hasSize(1); // named from its abstract at once
    assertThat(keys(ResolveContentHandler.TYPE)).isEmpty(); // and not repeated
    verify(0, anyRequestedFor(anyUrl()));
    assertThat(outcome(id, url)).isNull();
    assertThat(r.later(works.get(id))).isTrue();
  }

  @Test
  void aNewArticleStillGetsItsPdfAtOnce(WireMockRuntimeInfo w) throws Exception {
    grobid();
    pdfAt("/live.pdf", "live");
    long id = work("LIVE");
    candidate(id, w, "/live.pdf");
    PdfRoute r = route(props(w));

    resolve(r).handle(task(ResolveContentHandler.TYPE, id, Instant.now()));

    assertThat(works.get(id).textLevel()).isEqualTo("FULLTEXT");
    assertThat(used("PDF")).isEqualTo(1);
    assertThat(used("PDF_BACKFILL")).isZero();
    assertThat(keys(PdfFetchHandler.TYPE)).isEmpty();
    assertThat(r.later(works.get(id))).isFalse();
  }

  @Test
  void theHistoryTakesAStoredPdfOnlyWithItsTei(WireMockRuntimeInfo w) throws Exception {
    grobid();
    pdfAt("/k.pdf", "kept");
    long id = work("BACKFILL");
    candidate(id, w, "/k.pdf");
    PdfRoute r = route(props(w));
    fetch(r, id);

    assertThat(r.fetch(works.get(id), null)).isEmpty(); // stored, not read yet: PDF_READ's
    verify(0, postRequestedFor(urlPathEqualTo(PROCESS)));

    read(r, id);
    assertThat(r.fetch(works.get(id), null)).isPresent();
    grobidDown();
    assertThat(route(props(w)).fetch(works.get(id), null)).isPresent();
    verify(1, postRequestedFor(urlPathEqualTo(PROCESS)));
  }

  /** A forced FIND_NAMES whose full text is gone needs the answer in this run. */
  @Test
  void aRefetchOfALostFullTextDoesWait(WireMockRuntimeInfo w) {
    grobid();
    pdfAt("/r.pdf", "refetch");
    long id = work("BACKFILL");
    candidate(id, w, "/r.pdf");
    PdfRoute r = route(props(w));

    assertThat(r.applies(works.get(id), null, false)).isFalse();
    assertThat(r.applies(works.get(id), null, true)).isTrue();
    assertThat(r.fetch(works.get(id), null, true)).isPresent();
  }

  /** The institutional route is for works no open source has: not asked before the PDF was. */
  @Test
  void theLastResortWaitsForThePdf(WireMockRuntimeInfo w) throws Exception {
    AtomicInteger asked = new AtomicInteger();
    ContentRoute last = new ContentRoute() {
      @Override public String route() { return "INSTITUTIONAL"; }
      @Override public boolean applies(Work x, Source s) { return true; }
      @Override public boolean lastResort() { return true; }
      @Override public Optional<FetchedContent> fetch(Work x, Source s) {
        asked.incrementAndGet();
        return Optional.empty();
      }
    };
    long id = work("BACKFILL");
    String url = candidate(id, w, "/l.pdf");
    PdfRoute r = route(props(w));

    resolve(r, last).handle(task(ResolveContentHandler.TYPE, id, Instant.now()));
    assertThat(asked.get()).isZero();

    links.setOutcome(id, url, "NOT_PDF");
    resolve(r, last).handle(task(ResolveContentHandler.TYPE, id, Instant.now()));
    assertThat(asked.get()).isEqualTo(1);
  }

  // ---- PDF_FETCH

  @Test
  void aPdfIsStoredWhileGrobidIsDown(WireMockRuntimeInfo w) throws Exception {
    grobidDown();
    pdfAt("/a.pdf", "a");
    long id = work("BACKFILL");
    String url = candidate(id, w, "/a.pdf");
    PdfRoute r = route(props(w));

    fetch(r, id);

    assertThat(outcome(id, url)).isEqualTo("STORED");
    assertThat(pdfs.forWork(id)).hasSize(1);
    assertThat(store.exists(BlobStore.sha256(PdfStoreTest.pdf("a")), true)).isTrue();
    verify(0, anyRequestedFor(urlPathEqualTo(VERSION)));
    assertThat(keys(PdfReadHandler.TYPE)).containsExactly("pdf:read:" + id);
    // the follow-up takes its place in the queue
    assertThat(priorities(PdfReadHandler.TYPE)).containsExactly(TaskPriority.BACKFILL.code());
    assertThat(jdbc.queryForObject("SELECT run_after FROM task WHERE type = 'PDF_READ'", java.sql.Timestamp.class)
        .toInstant()).isEqualTo(RUN_AFTER);

    // delivered again: nothing is downloaded twice, the reading is queued again should it have been lost
    jdbc.update("DELETE FROM task");
    fetch(r, id);
    verify(1, getRequestedFor(urlEqualTo("/a.pdf")));
    assertThat(keys(PdfReadHandler.TYPE)).hasSize(1);
    // as when the task ended right after storing the file
    jdbc.update("UPDATE work_pdf_link SET outcome = NULL, last_try = NULL");
    fetch(r, id);
    verify(1, getRequestedFor(urlEqualTo("/a.pdf")));
  }

  /** The catch-up of a work that is not of the history must not use up the new articles' downloads. */
  @Test
  void everyDownloadOfPdfFetchCountsForTheHistory(WireMockRuntimeInfo w) throws Exception {
    pdfAt("/a.pdf", "a");
    pdfAt("/b.pdf", "b");
    long live = work("LIVE");
    long old = work("BACKFILL");
    candidate(live, w, "/a.pdf");
    String capped = candidate(old, w, "/b.pdf");
    PdfRoute r = route(props(w).withBackfillDailyCap(1));

    assertThat(r.downloadsLeft()).isTrue();
    fetch(r, live);
    assertThat(r.downloadsLeft()).isFalse();
    fetch(r, old); // ends quietly: PDF_PENDING comes back to it

    assertThat(used("PDF_BACKFILL")).isEqualTo(1);
    assertThat(used("PDF")).isZero();
    assertThat(outcome(old, capped)).isEqualTo("CAPPED");
    assertThat(keys(PdfReadHandler.TYPE)).containsExactly("pdf:read:" + live);
  }

  @Test
  void hostsThatAreDownEndTheTask(WireMockRuntimeInfo w) throws Exception {
    stubFor(get(urlEqualTo("/d.pdf")).willReturn(aResponse().withStatus(502)));
    long id = work("BACKFILL");
    String url = candidate(id, w, "/d.pdf");

    fetch(route(props(w)), id);

    assertThat(outcome(id, url)).isEqualTo("DOWN");
    assertThat(keys(PdfReadHandler.TYPE)).isEmpty();
  }

  @Test
  void aBusyHostIsWaitedForAtMostADay(WireMockRuntimeInfo w) throws Exception {
    pdfAt("/q.pdf", "q");
    http = http(Map.of("127.0.0.1", Duration.ofSeconds(40)));
    long id = work("BACKFILL");
    String url = candidate(id, w, "/q.pdf");
    PdfRoute r = route(props(w));
    for (int i = 0; i < 4; i++) http.space("127.0.0.1"); // four other requests are in line
    Instant now = Instant.now();

    assertThatThrownBy(() -> fetch(r, id)).isInstanceOfSatisfying(ServiceOutageException.class, e -> {
      assertThat(e.service()).isEqualTo(PdfRoute.HOST_BUSY);
      assertThat(e.retryAt()).isAfter(now.plusSeconds(150));
    });
    assertThat(outcome(id, url)).isEqualTo("BUSY");

    // queued two days ago: it ends, PDF_PENDING takes the work up again
    new PdfFetchHandler(r, works, queue, Clock.systemUTC())
        .handle(task(PdfFetchHandler.TYPE, id, now.minus(Duration.ofDays(2))));
    assertThat(outcome(id, url)).isEqualTo("BUSY");
    verify(0, getRequestedFor(urlEqualTo("/q.pdf")));
    assertThat(used("PDF_BACKFILL")).isZero();
  }

  @Test
  void aFullStoreDefersTheDownloads(WireMockRuntimeInfo w) throws Exception {
    pdfAt("/a.pdf", "a");
    pdfAt("/b.pdf", "b");
    long a = work("BACKFILL");
    long b = work("BACKFILL");
    candidate(a, w, "/a.pdf");
    candidate(b, w, "/b.pdf");
    PdfProperties full = new PdfProperties(true, w.getHttpBaseUrl() + "/grobid", 104_857_600L, 5000, 5, "10B");
    fetch(route(full), a);

    assertThatThrownBy(() -> fetch(route(full), b)).isInstanceOf(ServiceOutageException.class)
        .hasMessageContaining("PDF store full");
    assertThatThrownBy(() -> pending(route(full), 10)).hasMessageContaining("PDF store full");
    verify(0, getRequestedFor(urlEqualTo("/b.pdf")));
  }

  // ---- PDF_READ

  @Test
  void theTextOfAStoredPdfIsStoredAndNamed(WireMockRuntimeInfo w) throws Exception {
    grobid();
    pdfAt("/a.pdf", "a");
    long id = work("BACKFILL");
    String url = candidate(id, w, "/a.pdf");
    PdfRoute r = route(props(w));
    fetch(r, id);

    read(r, id);

    assertThat(outcome(id, url)).isEqualTo("OK");
    assertThat(works.get(id).textLevel()).isEqualTo("FULLTEXT");
    assertThat(contents.listByWork(id)).extracting("route").containsExactlyInAnyOrder("PDF", "ABSTRACT");
    assertThat(keys("FIND_NAMES")).hasSize(1);
    assertThat(priorities("FIND_NAMES")).containsExactly(TaskPriority.BACKFILL.code());

    read(r, id); // delivered again
    verify(1, postRequestedFor(urlPathEqualTo(PROCESS)));
    assertThat(keys("FIND_NAMES")).hasSize(1);
  }

  @Test
  void aStoredPdfWaitsForGrobid(WireMockRuntimeInfo w) throws Exception {
    grobidDown();
    pdfAt("/a.pdf", "a");
    long id = work("BACKFILL");
    String url = candidate(id, w, "/a.pdf");
    PdfRoute r = route(props(w));
    fetch(r, id);

    assertThatThrownBy(() -> read(r, id)).isInstanceOfSatisfying(ServiceOutageException.class,
        e -> assertThat(e.service()).isEqualTo("GROBID"));

    assertThat(outcome(id, url)).isEqualTo("STORED");
    assertThat(works.get(id).textLevel()).isEqualTo("ABSTRACT_ONLY");
    grobid();
    read(r, id);
    assertThat(works.get(id).textLevel()).isEqualTo("FULLTEXT");
  }

  @Test
  void aPdfWithoutTextSendsTheWorkToItsNextCandidate(WireMockRuntimeInfo w) throws Exception {
    grobid();
    stubFor(post(urlPathEqualTo(PROCESS)).willReturn(aResponse().withStatus(500)));
    pdfAt("/1.pdf", "one");
    pdfAt("/2.pdf", "two");
    long id = work("BACKFILL");
    String first = candidate(id, w, "/1.pdf");
    String second = candidate(id, w, "/2.pdf");
    PdfRoute r = route(props(w));

    fetch(r, id);
    verify(0, getRequestedFor(urlEqualTo("/2.pdf"))); // one PDF at a time
    read(r, id);
    assertThat(outcome(id, first)).isEqualTo("UNREADABLE");
    assertThat(keys(PdfFetchHandler.TYPE)).containsExactly("pdf:fetch:" + id);

    jdbc.update("DELETE FROM task");
    fetch(r, id);
    assertThat(outcome(id, second)).isEqualTo("STORED");
    read(r, id);
    assertThat(outcome(id, second)).isEqualTo("UNREADABLE");
    assertThat(keys(PdfFetchHandler.TYPE)).isEmpty(); // no candidate is left: the work keeps its abstract
    assertThat(works.get(id).textLevel()).isEqualTo("ABSTRACT_ONLY");
    fetch(r, id);
    verify(1, getRequestedFor(urlEqualTo("/1.pdf")));
    verify(1, getRequestedFor(urlEqualTo("/2.pdf")));
  }

  /** The second address has no work_pdf row of its own: it must not look unread, or both tasks go round for ever. */
  @Test
  void theSameUnreadableFileAtTwoAddressesIsFetchedOnceFromEach(WireMockRuntimeInfo w) throws Exception {
    grobid();
    stubFor(post(urlPathEqualTo(PROCESS)).willReturn(aResponse().withStatus(500)));
    pdfAt("/1.pdf", "same");
    pdfAt("/2.pdf", "same");
    long id = work("BACKFILL");
    String first = candidate(id, w, "/1.pdf");
    String second = candidate(id, w, "/2.pdf");
    PdfRoute r = route(props(w));

    int runs = 0;
    fetch(r, id);
    while (runs++ < 10 && jdbc.queryForObject("SELECT count(*) FROM task", Long.class) > 0) {
      boolean reading = !keys(PdfReadHandler.TYPE).isEmpty();
      jdbc.update("DELETE FROM task");
      if (reading) read(r, id);
      else fetch(r, id);
    }

    assertThat(runs).isLessThan(10);
    assertThat(outcome(id, first)).isEqualTo("UNREADABLE");
    assertThat(outcome(id, second)).isEqualTo("UNREADABLE");
    verify(1, getRequestedFor(urlEqualTo("/1.pdf")));
    verify(1, getRequestedFor(urlEqualTo("/2.pdf")));
    verify(1, postRequestedFor(urlPathEqualTo(PROCESS)));
  }

  /** A file that is gone from the store must not bring its work back every hour. */
  @Test
  void aPdfRemovedFromTheStoreIsNotQueuedForEver(WireMockRuntimeInfo w) throws Exception {
    grobid();
    pdfAt("/open.pdf", "open");
    pdfAt("/closed.pdf", "closed");
    long open = work("BACKFILL");
    long closed = work("BACKFILL");
    jdbc.update("UPDATE work SET license = NULL WHERE id = ?", closed);
    String a = candidate(open, w, "/open.pdf");
    String b = candidate(closed, w, "/closed.pdf");
    PdfRoute r = route(props(w));
    fetch(r, open);
    fetch(r, closed);
    String other = candidate(closed, w, "/other.pdf");
    assertThat(pdfs.forWork(closed).get(0).store()).isEqualTo("CLOSED");
    for (long id : new long[] {open, closed}) removeFile(id);
    jdbc.update("UPDATE work_pdf_link SET last_try = now() - interval '2 days' WHERE last_try IS NOT NULL");
    jdbc.update("DELETE FROM task");

    read(r, open);
    read(r, closed);
    assertThat(jdbc.queryForObject("SELECT count(*) FROM task", Long.class)).isZero();
    pending(r, 10);
    assertThat(keys(PdfFetchHandler.TYPE)).containsExactlyInAnyOrder("pdf:fetch:" + open, "pdf:fetch:" + closed);
    jdbc.update("DELETE FROM task");
    fetch(r, open);
    fetch(r, closed);

    assertThat(List.of(outcome(open, a), outcome(closed, b), outcome(closed, other))).containsOnly("LOST");
    jdbc.update("UPDATE work_pdf_link SET last_try = now() - interval '2 days'");
    pending(r, 10);
    assertThat(jdbc.queryForObject("SELECT count(*) FROM task", Long.class)).isZero();
    verify(1, getRequestedFor(urlEqualTo("/open.pdf")));
    verify(1, getRequestedFor(urlEqualTo("/closed.pdf")));
    verify(0, getRequestedFor(urlEqualTo("/other.pdf")));
  }

  /** Its PDF_READ failed for good: the work comes back once a day. */
  @Test
  void aStoredPdfThatIsNeverReadComesBackDaily(WireMockRuntimeInfo w) throws Exception {
    grobidDown();
    pdfAt("/a.pdf", "a");
    long id = work("BACKFILL");
    candidate(id, w, "/a.pdf");
    PdfRoute r = route(props(w));
    fetch(r, id);
    jdbc.update("UPDATE work_pdf_link SET last_try = now() - interval '2 days'");
    jdbc.update("UPDATE task SET state = 'DEAD'");

    pending(r, 10);
    assertThat(keys(PdfFetchHandler.TYPE)).hasSize(1);
    fetch(r, id);
    assertThat(keys(PdfReadHandler.TYPE)).hasSize(2);

    jdbc.update("UPDATE task SET state = 'DEAD'");
    pending(r, 10);
    assertThat(keys(PdfFetchHandler.TYPE)).hasSize(1); // not again within the day
    verify(1, getRequestedFor(urlEqualTo("/a.pdf")));
  }

  private void removeFile(long workId) throws Exception {
    String sha = pdfs.forWork(workId).get(0).sha256();
    try (java.util.stream.Stream<Path> files = java.nio.file.Files.walk(blobs)) {
      for (Path f : files.filter(x -> x.getFileName().toString().startsWith(sha)).toList()) {
        java.nio.file.Files.delete(f);
      }
    }
    assertThat(store.exists(sha, "OPEN".equals(pdfs.forWork(workId).get(0).store()))).isFalse();
  }

  @Test
  void aFullTextThatCameAnotherWayIsKept(WireMockRuntimeInfo w) throws Exception {
    grobid();
    pdfAt("/a.pdf", "a");
    long id = work("BACKFILL");
    candidate(id, w, "/a.pdf");
    PdfRoute r = route(props(w));
    fetch(r, id);
    jdbc.update("INSERT INTO content (work_id, route, kind, retained, raw_sha256, doc_sha256) "
        + "VALUES (?, 'PMC', 'JATS', false, repeat('a', 64), repeat('b', 64))", id);
    jdbc.update("DELETE FROM task");

    read(r, id);
    fetch(r, id);

    verify(0, postRequestedFor(urlPathEqualTo(PROCESS)));
    assertThat(jdbc.queryForObject("SELECT count(*) FROM task", Long.class)).isZero();
  }

  // ---- PDF_PENDING

  @Test
  void pendingQueuesWhatIsDueTheHistoryLast(WireMockRuntimeInfo w) throws Exception {
    grobidDown(); // not asked
    long oldRetry = work("BACKFILL");
    long untried = work("BACKFILL");
    long liveRetry = work("LIVE");
    long liveUntried = work("LIVE");
    long unread = work("BACKFILL");
    long justDown = work("LIVE");
    long given = work("LIVE");
    long full = work("BACKFILL");
    long unresolved = work("BACKFILL");
    jdbc.update("UPDATE work SET text_level = 'FULLTEXT' WHERE id = ?", full);
    jdbc.update("UPDATE work SET text_level = NULL, state = 'DISCOVERED' WHERE id = ?", unresolved);
    tried(oldRetry, candidate(oldRetry, w, "/1.pdf"), "CAPPED", "2 days");
    candidate(untried, w, "/2.pdf");
    tried(liveRetry, candidate(liveRetry, w, "/3.pdf"), "DOWN", "2 days");
    candidate(liveUntried, w, "/4.pdf");
    tried(unread, candidate(unread, w, "/5.pdf"), "STORED", "3 days");
    tried(justDown, candidate(justDown, w, "/6.pdf"), "DOWN", "1 hour");
    tried(given, candidate(given, w, "/7.pdf"), "NOT_PDF", "2 days");
    candidate(full, w, "/8.pdf");
    candidate(unresolved, w, "/9.pdf"); // its other routes were not asked yet: they may have the text

    pending(route(props(w)), 100);

    assertThat(keys(PdfFetchHandler.TYPE)).containsExactly("pdf:fetch:" + liveRetry, "pdf:fetch:" + untried,
        "pdf:fetch:" + liveUntried, "pdf:fetch:" + unread, "pdf:fetch:" + oldRetry);
    int again = TaskPriority.REPROCESS.code();
    int history = TaskPriority.BACKFILL.code();
    assertThat(priorities(PdfFetchHandler.TYPE)).containsExactly(again, history, again, history, history);
    assertThat(keys(ResolveContentHandler.TYPE)).isEmpty();
    verify(0, anyRequestedFor(anyUrl()));
  }

  @Test
  void pendingFillsTheQueueUpToItsLimit(WireMockRuntimeInfo w) throws Exception {
    long[] ids = new long[6];
    for (int i = 0; i < ids.length; i++) {
      ids[i] = work("BACKFILL");
      candidate(ids[i], w, "/" + i + ".pdf");
    }
    PdfRoute r = route(props(w));

    pending(r, 2);
    assertThat(keys(PdfFetchHandler.TYPE)).containsExactly("pdf:fetch:" + ids[0], "pdf:fetch:" + ids[1]);
    pending(r, 2); // still full
    assertThat(keys(PdfFetchHandler.TYPE)).hasSize(2);

    // one waits for a slow site's turn, one is stored and waits for GROBID: both places are free for others
    jdbc.update("UPDATE task SET run_after = now() + interval '1 hour' WHERE dedup_key = ?", "pdf:fetch:" + ids[0]);
    jdbc.update("UPDATE task SET type = 'PDF_READ', dedup_key = ? WHERE dedup_key = ?", "pdf:read:" + ids[1],
        "pdf:fetch:" + ids[1]);
    pending(r, 2);
    assertThat(keys(PdfFetchHandler.TYPE)).containsExactly("pdf:fetch:" + ids[0], "pdf:fetch:" + ids[2],
        "pdf:fetch:" + ids[3]);
  }

  @Test
  void pendingQueuesNothingOnceTheDaysDownloadsAreSpent(WireMockRuntimeInfo w) throws Exception {
    long id = work("BACKFILL");
    candidate(id, w, "/a.pdf");
    usage.reserve(PdfRoute.BACKFILL_USAGE, LocalDate.now(ZoneOffset.UTC), 3);

    pending(route(props(w).withBackfillDailyCap(3)), 10);
    pending(route(new PdfProperties(true, "", 104_857_600L, 5000, 5, "")), 10); // no GROBID: the route is off
    assertThat(keys(PdfFetchHandler.TYPE)).isEmpty();

    pending(route(props(w).withBackfillDailyCap(4)), 10);
    assertThat(keys(PdfFetchHandler.TYPE)).hasSize(1);
  }
}

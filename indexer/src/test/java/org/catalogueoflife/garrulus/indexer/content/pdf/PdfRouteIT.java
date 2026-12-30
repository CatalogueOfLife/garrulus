package org.catalogueoflife.garrulus.indexer.content.pdf;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.anyRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.anyUrl;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.getAllServeEvents;
import static com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.ok;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.stubFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathMatching;
import static com.github.tomakehurst.wiremock.client.WireMock.verify;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.github.tomakehurst.wiremock.junit5.WireMockRuntimeInfo;
import com.github.tomakehurst.wiremock.junit5.WireMockTest;
import com.github.tomakehurst.wiremock.stubbing.Scenario;
import com.github.tomakehurst.wiremock.stubbing.ServeEvent;
import java.io.IOException;
import java.io.InputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ProxySelector;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneOffset;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;
import org.catalogueoflife.garrulus.finder.api.BlockType;
import org.catalogueoflife.garrulus.indexer.AbstractPostgresIT;
import org.catalogueoflife.garrulus.indexer.TestHttpClients;
import org.catalogueoflife.garrulus.indexer.content.FetchedContent;
import org.catalogueoflife.garrulus.indexer.content.LicencePolicy;
import org.catalogueoflife.garrulus.indexer.cost.BudgetExhaustedException;
import org.catalogueoflife.garrulus.indexer.http.CrawlPolicy;
import org.catalogueoflife.garrulus.indexer.http.PoliteHttp;
import org.catalogueoflife.garrulus.indexer.http.TdmRep;
import org.catalogueoflife.garrulus.indexer.http.TrustedAuthorities;
import org.catalogueoflife.garrulus.indexer.lookup.ExcludedHosts;
import org.catalogueoflife.garrulus.indexer.task.ServiceOutageException;
import org.catalogueoflife.garrulus.indexer.zobodat.ZobodatProperties;
import org.catalogueoflife.garrulus.store.blob.BlobStore;
import org.catalogueoflife.garrulus.store.content.ContentMapper;
import org.catalogueoflife.garrulus.store.content.PdfCandidate;
import org.catalogueoflife.garrulus.store.content.PdfLinkMapper;
import org.catalogueoflife.garrulus.store.content.WorkPdf;
import org.catalogueoflife.garrulus.store.content.WorkPdfLink;
import org.catalogueoflife.garrulus.store.content.WorkPdfMapper;
import org.catalogueoflife.garrulus.store.crawl.CrawlHostMapper;
import org.catalogueoflife.garrulus.store.crawl.TdmRepMapper;
import org.catalogueoflife.garrulus.store.net.PublicHost;
import org.catalogueoflife.garrulus.store.notice.AdminNoticeMapper;
import org.catalogueoflife.garrulus.store.usage.ApiUsageMapper;
import org.catalogueoflife.garrulus.store.work.Work;
import org.catalogueoflife.garrulus.store.work.WorkMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * The PDF route against WireMock: 127.0.0.1 and localhost play two public journal sites (the crawling policy applies,
 * nothing is trusted) and {@code /grobid} plays the local GROBID. Never a real site.
 */
@WireMockTest
class PdfRouteIT extends AbstractPostgresIT {

  private static final PublicHost SITES = new PublicHost(PublicHost.DNS, Set.of("127.0.0.1", "localhost"));
  private static final String PROCESS = "/grobid/api/processFulltextDocument";
  private static final String VERSION = "/grobid/api/version";

  @TempDir Path blobs;

  @Autowired WorkMapper works;
  @Autowired WorkPdfMapper pdfs;
  @Autowired PdfLinkMapper links;
  @Autowired CrawlHostMapper crawlHosts;
  @Autowired TdmRepMapper tdmRows;
  @Autowired ApiUsageMapper usage;
  @Autowired AdminNoticeMapper notices;
  @Autowired ContentMapper contents;
  @Autowired LicencePolicy policy;
  @Autowired PdfRoute contextRoute;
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
    jdbc.update("DELETE FROM api_usage WHERE service = 'PDF' OR service LIKE 'PDF_HOST:%'");
    jdbc.update("DELETE FROM admin_notice WHERE kind = 'PDF_STORE_FULL'");
    store = new PdfStore(blobs);
    http = newHttp();
  }

  // ---- set up

  private PoliteHttp newHttp() {
    CrawlPolicy crawl = new CrawlPolicy(crawlHosts, Clock.systemUTC(), Duration.ZERO, Map.of());
    return new PoliteHttp(TestHttpClients.production(), Map.of(), PoliteHttp.userAgent(), Clock.systemUTC(), d -> { },
        PoliteHttp.DEFAULT_MAX_RESPONSE_BYTES, SITES, TrustedAuthorities.NONE, crawl);
  }

  private static PdfProperties props(WireMockRuntimeInfo w) {
    return props(w.getHttpBaseUrl() + "/grobid", 104_857_600L, 5000, "");
  }

  private static PdfProperties props(String grobid, long maxBytes, int cap, String maxStore) {
    return new PdfProperties(true, grobid, maxBytes, cap, 5, maxStore);
  }

  private PdfRoute route(PdfProperties p) {
    return new PdfRoute(p, store, http, new TdmRep(http, tdmRows, Clock.systemUTC()), links, pdfs, crawlHosts, usage,
        notices, contents, policy, Clock.systemUTC(), word -> false, null);
  }

  static byte[] pdf(String variant) {
    return PdfStoreTest.pdf(variant);
  }

  static String tei() {
    try (InputStream in = PdfRouteIT.class.getResourceAsStream("/pdf/grobid-tei.xml")) {
      return new String(in.readAllBytes(), StandardCharsets.UTF_8);
    } catch (IOException e) {
      throw new IllegalStateException(e);
    }
  }

  private static void grobid(String version) {
    stubFor(get(urlPathEqualTo(VERSION)).willReturn(ok("{\"version\":\"" + version + "\",\"revision\":\"x\"}")
        .withHeader("Content-Type", "application/json")));
    stubFor(post(urlPathEqualTo(PROCESS)).willReturn(aResponse().withHeader("Content-Type", "application/xml")
        .withBody(tei())));
  }

  private static void pdfAt(String path, byte[] body) {
    stubFor(get(urlEqualTo(path)).willReturn(aResponse().withHeader("Content-Type", "application/pdf").withBody(body)));
  }

  private static String site(WireMockRuntimeInfo w) {
    return "http://127.0.0.1:" + w.getHttpPort();
  }

  private static String other(WireMockRuntimeInfo w) {
    return "http://localhost:" + w.getHttpPort();
  }

  private long work(String licence) {
    return jdbc.queryForObject("INSERT INTO work (doi, title, license, origin) VALUES (NULL, 'A title', ?, 'LIVE') "
        + "RETURNING id", Long.class, licence);
  }

  private void candidate(long workId, String url, String origin, String licence, boolean repository) {
    links.add(workId, new PdfCandidate(url, origin, licence, repository));
    // first_seen orders the candidates of a work: keep the insertion order visible
    jdbc.update("UPDATE work_pdf_link SET first_seen = clock_timestamp() WHERE work_id = ? AND url = ?", workId, url);
  }

  private Work w(long id) {
    return works.get(id);
  }

  private String outcome(long workId, String url) {
    return links.forWork(workId).stream().filter(l -> l.url().equals(url)).findFirst().map(WorkPdfLink::outcome)
        .orElse(null);
  }

  private long files(String tree) throws IOException {
    Path t = blobs.resolve(tree);
    if (!Files.isDirectory(t)) return 0;
    try (Stream<Path> s = Files.walk(t)) {
      return s.filter(f -> Files.isRegularFile(f) && f.toString().endsWith(".pdf")).count();
    }
  }

  private int pdfUsage() {
    Map<String, Object> row = usage.get("PDF", LocalDate.now(ZoneOffset.UTC));
    return row == null ? 0 : ((Number) row.get("calls")).intValue();
  }

  private int refusals(String hostKey) {
    List<Integer> n = jdbc.queryForList("SELECT pdf_refusals FROM crawl_host WHERE host_key = ?", Integer.class,
        hostKey);
    return n.isEmpty() ? 0 : n.get(0);
  }

  private static List<String> requestedPaths() {
    return getAllServeEvents().stream().sorted(Comparator.comparing(e -> e.getRequest().getLoggedDate()))
        .map(e -> e.getRequest().getUrl()).filter(u -> u.endsWith(".pdf")).toList();
  }

  // ---- tests

  @Test
  void fetchesStoresConvertsAndReturnsTei(WireMockRuntimeInfo w) throws IOException {
    grobid("0.8.2");
    byte[] body = pdf("a");
    pdfAt("/pdf/a.pdf", body);
    long id = work("cc-by");
    String url = site(w) + "/pdf/a.pdf";
    candidate(id, url, "OPENALEX", null, false);
    PdfRoute r = route(props(w));

    assertThat(r.applies(w(id), null)).isTrue();
    Optional<FetchedContent> got = r.fetch(w(id), null);

    assertThat(got).isPresent();
    FetchedContent f = got.get();
    assertThat(f.route()).isEqualTo("PDF");
    assertThat(f.kind()).isEqualTo("TEI");
    assertThat(f.fulltext()).isTrue();
    assertThat(f.license()).isEqualTo("cc-by");
    assertThat(f.sourceUrl()).isEqualTo(url);
    assertThat(new String(f.raw(), StandardCharsets.UTF_8)).isEqualTo(tei());
    assertThat(f.document().blocks()).anyMatch(b -> b.type() == BlockType.PARAGRAPH && b.text().contains("Aus cus"));

    String sha = BlobStore.sha256(body);
    List<WorkPdf> rows = pdfs.forWork(id);
    assertThat(rows).hasSize(1);
    assertThat(rows.get(0).sha256()).isEqualTo(sha);
    assertThat(rows.get(0).store()).isEqualTo("OPEN");
    assertThat(rows.get(0).bytes()).isEqualTo(body.length);
    assertThat(rows.get(0).licence()).isEqualTo("cc-by");
    assertThat(rows.get(0).url()).isEqualTo(url);
    assertThat(store.get(sha, true)).contains(body);
    assertThat(blobs.resolve("pdf-open").resolve(sha.substring(0, 2)).resolve(sha + ".0.8.2.tei.xml.gz")).exists();
    assertThat(outcome(id, url)).isEqualTo("OK");
    assertThat(pdfUsage()).isEqualTo(1);
    verify(1, getRequestedFor(urlEqualTo("/pdf/a.pdf")).withHeader("Accept",
        com.github.tomakehurst.wiremock.client.WireMock.containing("application/pdf")));
  }

  @Test
  void closedLicenceGoesToTheClosedTree(WireMockRuntimeInfo w) throws IOException {
    grobid("0.8.2");
    byte[] body = pdf("closed");
    pdfAt("/pdf/c.pdf", body);
    long id = work(null);
    candidate(id, site(w) + "/pdf/c.pdf", "CROSSREF", "cc-by-nc-nd", false);

    FetchedContent f = route(props(w)).fetch(w(id), null).orElseThrow();

    assertThat(f.license()).isEqualTo("cc-by-nc-nd");
    assertThat(pdfs.forWork(id).get(0).store()).isEqualTo("CLOSED");
    assertThat(files("pdf-closed")).isEqualTo(1);
    assertThat(files("pdf-open")).isZero();
  }

  @Test
  void anOpenCandidateOfAWorkWhoseLicenceIsNotOpenIsStoredClosed(WireMockRuntimeInfo w) throws IOException {
    grobid("0.8.2");
    pdfAt("/pdf/nc.pdf", pdf("open-candidate-closed-work"));
    pdfAt("/pdf/none.pdf", pdf("open-candidate-no-licence"));
    long nc = work("cc-by-nc");
    long none = work(null);
    candidate(nc, site(w) + "/pdf/nc.pdf", "CROSSREF", "cc-by", false);
    candidate(none, site(w) + "/pdf/none.pdf", "CROSSREF", "cc-by", false);

    FetchedContent a = route(props(w)).fetch(w(nc), null).orElseThrow();
    FetchedContent b = route(props(w)).fetch(w(none), null).orElseThrow();

    // open only when both the licence it was fetched under and the work's are open
    assertThat(pdfs.forWork(nc).get(0).store()).isEqualTo("CLOSED");
    assertThat(pdfs.forWork(nc).get(0).licence()).isEqualTo("cc-by");
    assertThat(a.license()).isEqualTo("cc-by-nc");
    assertThat(pdfs.forWork(none).get(0).store()).isEqualTo("CLOSED");
    assertThat(b.license()).isNull();
    assertThat(files("pdf-open")).isZero();
  }

  @Test
  void aStoredCopyServesTheWorksClosedLicence(WireMockRuntimeInfo w) {
    grobid("0.8.2");
    long id = work("cc-by");
    byte[] body = pdf("stored-open");
    String sha = store.put(body, true);
    pdfs.insert(new WorkPdf(id, sha, "https://s.example/a.pdf", body.length, "OPEN", "cc-by", null));
    jdbc.update("UPDATE work SET license = 'cc-by-nd' WHERE id = ?", id); // before the sweep moved it

    FetchedContent f = route(props(w)).fetch(w(id), null).orElseThrow();

    assertThat(f.license()).isEqualTo("cc-by-nd");
  }

  @Test
  void htmlAnswerIsNoPdf(WireMockRuntimeInfo w) throws IOException {
    grobid("0.8.2");
    stubFor(get(urlEqualTo("/login/a.pdf")).willReturn(ok("<html><body>Sign in</body></html>")
        .withHeader("Content-Type", "text/html; charset=utf-8")));
    pdfAt("/pdf/b.pdf", pdf("b"));
    long id = work(null);
    candidate(id, site(w) + "/login/a.pdf", "OPENALEX", null, false);
    candidate(id, other(w) + "/pdf/b.pdf", "OPENALEX", null, false);

    Optional<FetchedContent> got = route(props(w)).fetch(w(id), null);

    assertThat(got).isPresent();
    assertThat(outcome(id, site(w) + "/login/a.pdf")).isEqualTo("NOT_PDF");
    assertThat(outcome(id, other(w) + "/pdf/b.pdf")).isEqualTo("OK");
    assertThat(refusals(site(w))).isEqualTo(1);
    assertThat(pdfs.forWork(id)).hasSize(1);
    assertThat(files("pdf-closed")).isEqualTo(1);
  }

  @Test
  void octetStreamThatIsAPdfIsAccepted(WireMockRuntimeInfo w) {
    grobid("0.8.2");
    stubFor(get(urlEqualTo("/records/1/files/a.pdf")).willReturn(aResponse()
        .withHeader("Content-Type", "application/octet-stream").withBody(pdf("zenodo"))));
    long id = work(null);
    candidate(id, site(w) + "/records/1/files/a.pdf", "ZENODO", null, true);

    assertThat(route(props(w)).fetch(w(id), null)).isPresent();
  }

  @Test
  void reservationOnTheResponseDiscardsThePdf(WireMockRuntimeInfo w) throws IOException {
    grobid("0.8.2");
    stubFor(get(urlEqualTo("/pdf/r.pdf")).willReturn(aResponse().withHeader("Content-Type", "application/pdf")
        .withHeader("tdm-reservation", "1").withBody(pdf("reserved"))));
    long id = work("cc-by");
    candidate(id, site(w) + "/pdf/r.pdf", "OPENALEX", null, false);
    PdfRoute r = route(props(w));

    assertThat(r.fetch(w(id), null)).isEmpty();

    assertThat(outcome(id, site(w) + "/pdf/r.pdf")).isEqualTo("TDM_RESERVED");
    assertThat(pdfs.forWork(id)).isEmpty();
    assertThat(files("pdf-open") + files("pdf-closed")).isZero();
    verify(0, postRequestedFor(urlPathEqualTo(PROCESS)));
    // the host is skipped from then on
    long other = work("cc-by");
    candidate(other, site(w) + "/pdf/r2.pdf", "OPENALEX", null, false);
    assertThat(r.fetch(w(other), null)).isEmpty();
    verify(0, getRequestedFor(urlEqualTo("/pdf/r2.pdf")));
    assertThat(outcome(other, site(w) + "/pdf/r2.pdf")).isEqualTo("TDM_RESERVED");
  }

  @Test
  void reservedHostIsNeverAsked(WireMockRuntimeInfo w) {
    crawlHosts.markTdmReserved(site(w), Instant.now());
    long id = work("cc-by");
    candidate(id, site(w) + "/pdf/x.pdf", "OPENALEX", null, false);

    assertThat(route(props(w)).fetch(w(id), null)).isEmpty();

    verify(0, anyRequestedFor(anyUrl())); // not even robots.txt or GROBID
    assertThat(outcome(id, site(w) + "/pdf/x.pdf")).isEqualTo("TDM_RESERVED");
    assertThat(pdfUsage()).isZero();
  }

  @Test
  void robotsDisallowSkipsTheCandidate(WireMockRuntimeInfo w) {
    grobid("0.8.2");
    stubFor(get(urlEqualTo("/robots.txt")).willReturn(ok("User-agent: *\nDisallow: /blocked/\n")
        .withHeader("Content-Type", "text/plain")));
    pdfAt("/blocked/a.pdf", pdf("blocked"));
    pdfAt("/pdf/b.pdf", pdf("allowed"));
    long id = work(null);
    candidate(id, site(w) + "/blocked/a.pdf", "OPENALEX", null, false);
    candidate(id, site(w) + "/pdf/b.pdf", "OPENALEX", null, false);

    assertThat(route(props(w)).fetch(w(id), null)).isPresent();

    verify(0, getRequestedFor(urlEqualTo("/blocked/a.pdf")));
    assertThat(outcome(id, site(w) + "/blocked/a.pdf")).isEqualTo("ROBOTS");
    assertThat(outcome(id, site(w) + "/pdf/b.pdf")).isEqualTo("OK");
    assertThat(pdfUsage()).isEqualTo(1); // the refused one was not downloaded
  }

  @Test
  void rankingTriesOpenThenRepositoryFirst(WireMockRuntimeInfo w) {
    grobid("0.8.2");
    long id = work(null);
    // stored in the worst order; nothing answers a PDF (WireMock: 404)
    candidate(id, site(w) + "/landing.pdf", "LANDING", null, false);
    candidate(id, site(w) + "/publisher.pdf", "CROSSREF", null, false);
    candidate(id, site(w) + "/repository.pdf", "EUROPEPMC", null, true);
    candidate(id, site(w) + "/open.pdf", "OPENALEX", "cc-by", false);

    assertThat(route(props(w)).fetch(w(id), null)).isEmpty();

    assertThat(requestedPaths()).containsExactly("/open.pdf", "/repository.pdf", "/publisher.pdf", "/landing.pdf");
    assertThat(links.forWork(id)).allMatch(l -> "NOT_PDF".equals(l.outcome()));
    assertThat(refusals(site(w))).isZero(); // a 404 is no refusal
  }

  @Test
  void notFoundPageIsNoRefusal(WireMockRuntimeInfo w) {
    grobid("0.8.2");
    stubFor(get(urlPathMatching("/gone/.*")).willReturn(aResponse().withStatus(404)
        .withHeader("Content-Type", "text/html").withBody("<html><body>Not found</body></html>")));
    long id = work(null);
    candidate(id, site(w) + "/gone/1.pdf", "OPENALEX", null, false);

    assertThat(route(props(w)).fetch(w(id), null)).isEmpty();

    assertThat(outcome(id, site(w) + "/gone/1.pdf")).isEqualTo("NOT_PDF");
    assertThat(refusals(site(w))).isZero();
  }

  /** 400 is what api.wiley.com answers a request without a token. */
  @ParameterizedTest
  @ValueSource(ints = {400, 401, 403})
  void refusalsSkipTheHostAfterFive(int status, WireMockRuntimeInfo w) {
    grobid("0.8.2");
    stubFor(get(urlPathMatching("/r/.*")).willReturn(aResponse().withStatus(status)));
    long id = work(null);
    for (int i = 1; i <= 6; i++) candidate(id, site(w) + "/r/" + i + ".pdf", "OPENALEX", null, false);

    assertThat(route(props(w)).fetch(w(id), null)).isEmpty();

    verify(5, getRequestedFor(urlPathMatching("/r/.*")));
    assertThat(outcome(id, site(w) + "/r/1.pdf")).isEqualTo("NOT_PDF");
    assertThat(outcome(id, site(w) + "/r/6.pdf")).isEqualTo("HOST_SKIPPED");
    Instant skip = crawlHosts.pdfSkipUntil(site(w));
    assertThat(skip).isAfter(Instant.now().plus(Duration.ofDays(29)));
    // another work's candidate on that host is not asked either
    long other = work(null);
    candidate(other, site(w) + "/r/7.pdf", "OPENALEX", null, false);
    route(props(w)).fetch(w(other), null);
    verify(5, getRequestedFor(urlPathMatching("/r/.*")));
  }

  @Test
  void unreadablePdfKeptAndNextTried(WireMockRuntimeInfo w) {
    stubFor(get(urlPathEqualTo(VERSION)).willReturn(ok("0.8.2")));
    stubFor(post(urlPathEqualTo(PROCESS)).inScenario("g").whenScenarioStateIs(Scenario.STARTED)
        .willReturn(aResponse().withStatus(500)).willSetStateTo("second"));
    stubFor(post(urlPathEqualTo(PROCESS)).inScenario("g").whenScenarioStateIs("second")
        .willReturn(aResponse().withHeader("Content-Type", "application/xml").withBody(tei())));
    byte[] first = pdf("unreadable");
    pdfAt("/pdf/1.pdf", first);
    pdfAt("/pdf/2.pdf", pdf("readable"));
    long id = work(null);
    candidate(id, site(w) + "/pdf/1.pdf", "OPENALEX", null, false);
    candidate(id, other(w) + "/pdf/2.pdf", "OPENALEX", null, false);

    assertThat(route(props(w)).fetch(w(id), null)).isPresent();

    assertThat(outcome(id, site(w) + "/pdf/1.pdf")).isEqualTo("UNREADABLE");
    assertThat(outcome(id, other(w) + "/pdf/2.pdf")).isEqualTo("OK");
    assertThat(pdfs.forWork(id)).hasSize(2);
    assertThat(store.get(BlobStore.sha256(first), false)).isPresent(); // kept for a better GROBID
  }

  @Test
  void grobidDownDownloadsNothing(WireMockRuntimeInfo w) {
    byte[] body = pdf("down");
    pdfAt("/pdf/d.pdf", body);
    long id = work(null);
    candidate(id, site(w) + "/pdf/d.pdf", "OPENALEX", null, false);
    Instant before = Instant.now();

    ServiceOutageException e = assertThrows(ServiceOutageException.class,
        () -> route(props(AbstractPostgresIT.UNROUTABLE, 104_857_600L, 5000, "")).fetch(w(id), null));

    assertThat(e.service()).isEqualTo("GROBID");
    assertThat(e.retryAt()).isAfter(before.plus(Duration.ofMinutes(29)));
    // GROBID is asked before the download: nothing fetched, the candidate stays untried
    verify(0, getRequestedFor(urlEqualTo("/pdf/d.pdf")));
    assertThat(pdfs.forWork(id)).isEmpty();
    assertThat(outcome(id, site(w) + "/pdf/d.pdf")).isNull();
    assertThat(pdfUsage()).isZero();
    grobid("0.8.2");
    assertThat(route(props(w)).fetch(w(id), null)).isPresent();
    verify(1, getRequestedFor(urlEqualTo("/pdf/d.pdf")));
  }

  @Test
  void grobidDownAfterTheDownloadLeavesThePdfStored(WireMockRuntimeInfo w) {
    stubFor(get(urlPathEqualTo(VERSION)).willReturn(ok("0.8.2")));
    stubFor(post(urlPathEqualTo(PROCESS)).willReturn(aResponse().withStatus(503)));
    pdfAt("/pdf/s.pdf", pdf("stored-unconverted"));
    long id = work(null);
    candidate(id, site(w) + "/pdf/s.pdf", "OPENALEX", null, false);

    ServiceOutageException e = assertThrows(ServiceOutageException.class, () -> route(props(w)).fetch(w(id), null));

    assertThat(e.service()).isEqualTo("GROBID");
    assertThat(outcome(id, site(w) + "/pdf/s.pdf")).isEqualTo("STORED"); // not OK before it is converted
    assertThat(pdfs.forWork(id)).hasSize(1);
    grobid("0.8.2");
    assertThat(route(props(w)).fetch(w(id), null)).isPresent();
    verify(1, getRequestedFor(urlEqualTo("/pdf/s.pdf")));
    assertThat(outcome(id, site(w) + "/pdf/s.pdf")).isEqualTo("OK"); // converted from the stored copy
  }

  @Test
  void noPdfIsDownloadedOnceGrobidRefusedAConversion(WireMockRuntimeInfo w) {
    stubFor(get(urlPathEqualTo(VERSION)).willReturn(ok("0.8.2")));
    stubFor(post(urlPathEqualTo(PROCESS)).willReturn(aResponse().withStatus(503)));
    pdfAt("/pdf/one.pdf", pdf("one"));
    pdfAt("/pdf/two.pdf", pdf("two"));
    long first = work(null);
    candidate(first, site(w) + "/pdf/one.pdf", "OPENALEX", null, false);
    long second = work(null);
    candidate(second, site(w) + "/pdf/two.pdf", "OPENALEX", null, false);
    PdfRoute r = route(props(w));

    // GROBID answers its version (cached for an hour), then dies while converting the first PDF
    assertThrows(ServiceOutageException.class, () -> r.fetch(w(first), null));
    verify(1, getRequestedFor(urlEqualTo("/pdf/one.pdf")));
    stubFor(get(urlPathEqualTo(VERSION)).willReturn(aResponse().withStatus(503)));

    ServiceOutageException e = assertThrows(ServiceOutageException.class, () -> r.fetch(w(second), null));

    assertThat(e.service()).isEqualTo("GROBID");
    verify(0, getRequestedFor(urlEqualTo("/pdf/two.pdf"))); // the cached version is not believed any more
    assertThat(outcome(second, site(w) + "/pdf/two.pdf")).isNull();
  }

  @Test
  void aPdfGrobidCannotFinishIsUnreadableNotAnOutage(WireMockRuntimeInfo w) {
    stubFor(get(urlPathEqualTo(VERSION)).willReturn(ok("0.8.2")));
    stubFor(post(urlPathEqualTo(PROCESS)).willReturn(aResponse().withHeader("Content-Type", "application/xml")
        .withBody(tei()).withFixedDelay(3000)));
    byte[] body = pdf("monograph");
    pdfAt("/pdf/m.pdf", body);
    long id = work(null);
    candidate(id, site(w) + "/pdf/m.pdf", "OPENALEX", null, false);
    PdfRoute r = route(props(w).withGrobidTimeout(Duration.ofMillis(300)));

    assertThat(r.fetch(w(id), null)).isEmpty();

    assertThat(outcome(id, site(w) + "/pdf/m.pdf")).isEqualTo("UNREADABLE");
    assertThat(store.unreadable(BlobStore.sha256(body), false, "0.8.2")).isTrue();
    assertThat(r.fetch(w(id), null)).isEmpty(); // not sent to GROBID again
    verify(1, postRequestedFor(urlPathEqualTo(PROCESS)));
  }

  @Test
  void dailyCapRecordsCappedAndGoesOn(WireMockRuntimeInfo w) {
    grobid("0.8.2");
    pdfAt("/pdf/1.pdf", pdf("one"));
    pdfAt("/pdf/2.pdf", pdf("two"));
    long a = work(null);
    long b = work(null);
    candidate(a, site(w) + "/pdf/1.pdf", "OPENALEX", null, false);
    candidate(b, site(w) + "/pdf/2.pdf", "OPENALEX", null, false);
    PdfRoute r = route(props(w.getHttpBaseUrl() + "/grobid", 104_857_600L, 1, ""));

    assertThat(r.fetch(w(a), null)).isPresent();
    // a spent cap is no budget wait of the whole task: the candidate is CAPPED (PDF_PENDING asks it again)
    assertThat(r.fetch(w(b), null)).isEmpty();

    verify(0, getRequestedFor(urlEqualTo("/pdf/2.pdf")));
    assertThat(pdfUsage()).isEqualTo(1);
    assertThat(outcome(b, site(w) + "/pdf/2.pdf")).isEqualTo("CAPPED");
    assertThat(r.fetch(w(b), null)).isEmpty(); // still capped, still not asked
    verify(0, getRequestedFor(urlEqualTo("/pdf/2.pdf")));
  }

  @Test
  void backfillWorksHaveACapOfTheirOwn(WireMockRuntimeInfo w) {
    grobid("0.8.2");
    pdfAt("/pdf/l.pdf", pdf("live"));
    pdfAt("/pdf/b1.pdf", pdf("backfill-1"));
    pdfAt("/pdf/b2.pdf", pdf("backfill-2"));
    long live = work(null);
    long b1 = backfillWork();
    long b2 = backfillWork();
    candidate(live, site(w) + "/pdf/l.pdf", "OPENALEX", null, false);
    candidate(b1, site(w) + "/pdf/b1.pdf", "OPENALEX", null, false);
    candidate(b2, site(w) + "/pdf/b2.pdf", "OPENALEX", null, false);
    PdfRoute r = route(props(w.getHttpBaseUrl() + "/grobid", 104_857_600L, 1, "").withBackfillDailyCap(1));

    assertThat(r.download(w(b1)).stored()).isTrue();
    assertThat(r.download(w(b2)).stored()).isFalse(); // the backfill cap is spent
    assertThat(r.fetch(w(live), null)).isPresent(); // the live cap is not

    assertThat(outcome(b2, site(w) + "/pdf/b2.pdf")).isEqualTo("CAPPED");
    assertThat(pdfUsage()).isEqualTo(1);
    Map<String, Object> row = usage.get(PdfRoute.BACKFILL_USAGE, LocalDate.now(ZoneOffset.UTC));
    assertThat(((Number) row.get("calls")).intValue()).isEqualTo(1);
  }

  private long backfillWork() {
    return jdbc.queryForObject("INSERT INTO work (title, origin) VALUES ('A backfill title', 'BACKFILL') RETURNING id",
        Long.class);
  }

  @Test
  void tooLargeIsSkipped(WireMockRuntimeInfo w) {
    grobid("0.8.2");
    byte[] small = pdf("small");
    byte[] big = new byte[small.length + 5000];
    System.arraycopy(small, 0, big, 0, small.length);
    pdfAt("/pdf/big.pdf", big);
    pdfAt("/pdf/small.pdf", small);
    long id = work(null);
    candidate(id, site(w) + "/pdf/big.pdf", "OPENALEX", null, false);
    candidate(id, site(w) + "/pdf/small.pdf", "OPENALEX", null, false);

    Optional<FetchedContent> got = route(props(w.getHttpBaseUrl() + "/grobid", small.length + 100, 5000, ""))
        .fetch(w(id), null);

    assertThat(got).isPresent();
    assertThat(outcome(id, site(w) + "/pdf/big.pdf")).isEqualTo("TOO_LARGE");
    assertThat(pdfs.forWork(id)).singleElement().extracting(WorkPdf::bytes).isEqualTo((long) small.length);
  }

  @Test
  void allHostsDownDefers(WireMockRuntimeInfo w) {
    grobid("0.8.2");
    stubFor(get(urlPathMatching("/down/.*")).willReturn(aResponse().withStatus(502)));
    long id = work(null);
    candidate(id, site(w) + "/down/1.pdf", "OPENALEX", null, false);
    candidate(id, other(w) + "/down/2.pdf", "OPENALEX", null, false);

    ServiceOutageException e = assertThrows(ServiceOutageException.class,
        () -> route(props(w)).fetch(w(id), null));

    assertThat(e.service()).isEqualTo("PDF hosts");
    assertThat(outcome(id, site(w) + "/down/1.pdf")).isEqualTo("DOWN");
    assertThat(outcome(id, other(w) + "/down/2.pdf")).isEqualTo("DOWN");
    assertThat(refusals(site(w))).isZero();
    // a DOWN candidate is tried again on the next run (not left for 30 days)
    assertThrows(ServiceOutageException.class, () -> route(props(w)).fetch(w(id), null));
  }

  /** A client whose site {@code paused} has just failed often enough to be left alone; its robots.txt is not asked for. */
  static PoliteHttp pausedAt(java.net.URI paused, PublicHost sites) {
    java.util.concurrent.atomic.AtomicReference<java.time.Instant> now =
        new java.util.concurrent.atomic.AtomicReference<>(java.time.Instant.now());
    Clock clock = new Clock() {
      @Override public java.time.ZoneId getZone() { return ZoneOffset.UTC; }
      @Override public Clock withZone(java.time.ZoneId z) { return this; }
      @Override public java.time.Instant instant() { return now.get(); }
    };
    PoliteHttp h = new PoliteHttp(TestHttpClients.production(), Map.of(), PoliteHttp.userAgent(), clock,
        d -> now.updateAndGet(t -> t.plus(d)), PoliteHttp.DEFAULT_MAX_RESPONSE_BYTES, sites, TrustedAuthorities.NONE,
        CrawlPolicy.OFF, org.catalogueoflife.garrulus.indexer.service.ServiceRegister.NONE, Map.of(),
        org.catalogueoflife.garrulus.indexer.http.challenge.Challenges.NONE, u -> false,
        PoliteHttp.DEFAULT_RESPONSE_TIMEOUT, Duration.ofMinutes(30));
    for (int i = 0; i < 3; i++) {
      assertThatThrownBy(() -> h.get(paused, Map.of())).hasMessageContaining("HTTP 502");
      now.updateAndGet(t -> t.plus(Duration.ofMinutes(4)));
    }
    return h;
  }

  @Test
  void aPausedSiteIsDownWithoutADownload(WireMockRuntimeInfo w) {
    grobid("0.8.2");
    stubFor(get(urlEqualTo("/down/0.pdf")).willReturn(aResponse().withStatus(502)));
    pdfAt("/pdf/1.pdf", pdf("one"));
    stubFor(get(urlEqualTo("/go/1.pdf")).willReturn(aResponse().withStatus(302)
        .withHeader("Location", other(w) + "/pdf/1.pdf")));
    PoliteHttp h = pausedAt(java.net.URI.create(other(w) + "/down/0.pdf"), SITES);
    PdfRoute r = route(props(w), h, ExcludedHosts.of(), false);
    long id = work(null);
    candidate(id, other(w) + "/pdf/1.pdf", "OPENALEX", null, false); // stopped at its TDMRep file
    candidate(id, site(w) + "/go/1.pdf", "OPENALEX", null, false); // stopped at the hop into the paused site

    ServiceOutageException e = assertThrows(ServiceOutageException.class, () -> r.fetch(w(id), null));

    assertThat(e.service()).isEqualTo(PdfRoute.HOSTS_DOWN);
    assertThat(outcome(id, other(w) + "/pdf/1.pdf")).isEqualTo("DOWN");
    assertThat(outcome(id, site(w) + "/go/1.pdf")).isEqualTo("DOWN");
    verify(0, getRequestedFor(urlEqualTo("/pdf/1.pdf")));
    assertThat(pdfUsage()).isZero();
    assertThat(refusals(other(w))).isZero();
  }

  @Test
  void storeFullDefersAndWritesOneNotice(WireMockRuntimeInfo w) {
    long old = work(null);
    pdfs.insert(new WorkPdf(old, "ab".repeat(32), "http://example.org/x.pdf", 2000, "CLOSED", null, null));
    pdfAt("/pdf/1.pdf", pdf("one"));
    long a = work(null);
    long b = work(null);
    candidate(a, site(w) + "/pdf/1.pdf", "OPENALEX", null, false);
    candidate(b, site(w) + "/pdf/1.pdf", "OPENALEX", null, false);
    PdfRoute r = route(props(w.getHttpBaseUrl() + "/grobid", 104_857_600L, 5000, "1000"));
    Instant before = Instant.now();

    ServiceOutageException e = assertThrows(ServiceOutageException.class, () -> r.fetch(w(a), null));
    assertThrows(ServiceOutageException.class, () -> r.fetch(w(b), null));

    assertThat(e.service()).isEqualTo("PDF store full");
    assertThat(e.retryAt()).isAfter(before.plus(Duration.ofHours(23)));
    verify(0, anyRequestedFor(anyUrl()));
    assertThat(jdbc.queryForObject("SELECT count(*) FROM admin_notice WHERE kind = 'PDF_STORE_FULL'", Long.class))
        .isEqualTo(1);
  }

  /** The sum over all PDFs is taken once a minute, not for every work. */
  @Test
  void theStoreSizeIsReadOnceAMinute(WireMockRuntimeInfo w) {
    grobid("0.8.2");
    pdfAt("/pdf/1.pdf", pdf("one"));
    java.util.concurrent.atomic.AtomicReference<Instant> now = new java.util.concurrent.atomic.AtomicReference<>(
        Instant.now());
    Clock clock = new Clock() {
      @Override public Instant instant() { return now.get(); }
      @Override public java.time.ZoneId getZone() { return ZoneOffset.UTC; }
      @Override public Clock withZone(java.time.ZoneId z) { return this; }
    };
    PdfRoute r = new PdfRoute(props(w.getHttpBaseUrl() + "/grobid", 104_857_600L, 5000, "1000000"), store, http,
        new TdmRep(http, tdmRows, Clock.systemUTC()), links, pdfs, crawlHosts, usage, notices, contents, policy, clock,
        word -> false, null);
    long a = work(null);
    long b = work(null);
    long c = work(null);
    for (long id : new long[] {a, b, c}) candidate(id, site(w) + "/pdf/1.pdf", "OPENALEX", null, false);

    assertThat(r.fetch(w(a), null)).isPresent();
    pdfs.insert(new WorkPdf(work(null), "ab".repeat(32), "http://example.org/x.pdf", 2_000_000, "CLOSED", null, null));
    assertThat(r.fetch(w(b), null)).isPresent();
    now.set(now.get().plusSeconds(61));
    assertThat(assertThrows(ServiceOutageException.class, () -> r.fetch(w(c), null)).service())
        .isEqualTo("PDF store full");
  }

  @Test
  void samePdfTwoWorksOneFile(WireMockRuntimeInfo w) throws IOException {
    grobid("0.8.2");
    byte[] body = pdf("issue");
    pdfAt("/pdf/issue.pdf", body);
    long a = work(null);
    long b = work(null);
    candidate(a, site(w) + "/pdf/issue.pdf", "OPENALEX", null, false);
    candidate(b, site(w) + "/pdf/issue.pdf", "CROSSREF", null, false);
    PdfRoute r = route(props(w));

    assertThat(r.fetch(w(a), null)).isPresent();
    assertThat(r.fetch(w(b), null)).isPresent();

    assertThat(files("pdf-closed")).isEqualTo(1);
    assertThat(pdfs.countSha(BlobStore.sha256(body), "CLOSED")).isEqualTo(2);
    verify(1, postRequestedFor(urlPathEqualTo(PROCESS))); // the stored TEI serves the second work
  }

  @Test
  void offWithoutGrobidUrl(WireMockRuntimeInfo w) {
    pdfAt("/pdf/a.pdf", pdf("off"));
    long id = work("cc-by");
    candidate(id, site(w) + "/pdf/a.pdf", "OPENALEX", null, false);

    PdfRoute noGrobid = route(props("", 104_857_600L, 5000, ""));
    PdfRoute disabled = route(new PdfProperties(false, w.getHttpBaseUrl() + "/grobid", 104_857_600L, 5000, 5, ""));

    assertThat(noGrobid.applies(w(id), null)).isFalse();
    assertThat(noGrobid.fetch(w(id), null)).isEmpty();
    assertThat(disabled.applies(w(id), null)).isFalse();
    assertThat(disabled.fetch(w(id), null)).isEmpty();
    // the application's own bean: no GROBID URL in the test configuration
    assertThat(contextRoute.applies(w(id), null)).isFalse();
    verify(0, anyRequestedFor(anyUrl()));
  }

  @Test
  void storedPdfIsNotDownloadedAgain(WireMockRuntimeInfo w) {
    grobid("0.8.2");
    pdfAt("/pdf/s.pdf", pdf("stored"));
    long id = work(null);
    candidate(id, site(w) + "/pdf/s.pdf", "OPENALEX", null, false);
    assertThat(route(props(w)).fetch(w(id), null)).isPresent();
    // the candidate looks untried again, and the work has no other candidate: the stored copy still serves it
    jdbc.update("UPDATE work_pdf_link SET outcome = NULL, last_try = NULL");
    PdfRoute r = route(props(w));

    assertThat(r.fetch(w(id), null)).isPresent();
    jdbc.update("DELETE FROM work_pdf_link");
    assertThat(r.applies(w(id), null, true)).isTrue(); // reprocess, a stored PDF only
    assertThat(r.fetch(w(id), null)).isPresent();

    verify(1, getRequestedFor(urlEqualTo("/pdf/s.pdf")));
    assertThat(pdfUsage()).isEqualTo(1); // reuse is no download
  }

  @Test
  void storedTeiSkipsGrobid(WireMockRuntimeInfo w) {
    grobid("0.8.2");
    pdfAt("/pdf/t.pdf", pdf("tei"));
    long id = work("cc-by");
    candidate(id, site(w) + "/pdf/t.pdf", "OPENALEX", null, false);
    assertThat(route(props(w)).fetch(w(id), null)).isPresent();

    FetchedContent again = route(props(w)).fetch(w(id), null).orElseThrow(); // a new route, same GROBID version

    verify(1, postRequestedFor(urlPathEqualTo(PROCESS)));
    assertThat(new String(again.raw(), StandardCharsets.UTF_8)).isEqualTo(tei());
    assertThat(again.license()).isEqualTo("cc-by");
  }

  @Test
  void storedTeiServesWhileGrobidIsDown(WireMockRuntimeInfo w) {
    grobid("0.8.2");
    pdfAt("/pdf/g.pdf", pdf("grobid-down"));
    long id = work(null);
    candidate(id, site(w) + "/pdf/g.pdf", "OPENALEX", null, false);
    assertThat(route(props(w)).fetch(w(id), null)).isPresent();

    // a restart while GROBID is down: the kept TEI still serves the reprocessing
    assertThat(route(props(AbstractPostgresIT.UNROUTABLE, 104_857_600L, 5000, "")).fetch(w(id), null)).isPresent();
    verify(1, getRequestedFor(urlEqualTo("/pdf/g.pdf")));
  }

  @Test
  void olderTeiIsUsedWithoutGrobid(WireMockRuntimeInfo w) {
    grobid("0.8.1");
    byte[] body = pdf("version");
    pdfAt("/pdf/v.pdf", body);
    long id = work(null);
    candidate(id, site(w) + "/pdf/v.pdf", "OPENALEX", null, false);
    assertThat(route(props(w)).fetch(w(id), null)).isPresent();
    grobid("0.8.2"); // GROBID upgraded

    FetchedContent again = route(props(w)).fetch(w(id), null).orElseThrow(); // a new route reads the new version

    verify(1, postRequestedFor(urlPathEqualTo(PROCESS))); // a new version re-runs nothing by itself (PDF_REGROBID does)
    verify(1, getRequestedFor(urlEqualTo("/pdf/v.pdf")));
    assertThat(new String(again.raw(), StandardCharsets.UTF_8)).isEqualTo(tei());
    String sha = BlobStore.sha256(body);
    assertThat(store.getTei(sha, false, "0.8.1")).isPresent();
    assertThat(store.getTei(sha, false, "0.8.2")).isEmpty();
  }

  @Test
  void storedPdfWithoutTeiRunsGrobidOnce(WireMockRuntimeInfo w) throws IOException {
    grobid("0.8.2");
    byte[] body = pdf("no-tei");
    pdfAt("/pdf/n.pdf", body);
    long id = work(null);
    candidate(id, site(w) + "/pdf/n.pdf", "OPENALEX", null, false);
    assertThat(route(props(w)).fetch(w(id), null)).isPresent();
    String sha = BlobStore.sha256(body);
    Files.delete(blobs.resolve("pdf-closed").resolve(sha.substring(0, 2)).resolve(sha + ".0.8.2.tei.xml.gz"));

    assertThat(route(props(w)).fetch(w(id), null)).isPresent();
    assertThat(route(props(w)).fetch(w(id), null)).isPresent();

    verify(2, postRequestedFor(urlPathEqualTo(PROCESS))); // the first fetch and one run on the stored PDF
    verify(1, getRequestedFor(urlEqualTo("/pdf/n.pdf")));
    assertThat(store.getTei(sha, false, "0.8.2")).isPresent();
  }

  @Test
  void unreadableStoredPdfIsNotSentToGrobidAgain(WireMockRuntimeInfo w) {
    stubFor(get(urlPathEqualTo(VERSION)).willReturn(ok("0.8.2")));
    stubFor(post(urlPathEqualTo(PROCESS)).willReturn(aResponse().withStatus(500)));
    byte[] body = pdf("scanned");
    pdfAt("/pdf/u.pdf", body);
    long id = work(null);
    candidate(id, site(w) + "/pdf/u.pdf", "OPENALEX", null, false);
    PdfRoute r = route(props(w));

    assertThat(r.fetch(w(id), null)).isEmpty();
    assertThat(r.applies(w(id), null)).isTrue(); // the stored PDF
    assertThat(r.fetch(w(id), null)).isEmpty();

    verify(1, postRequestedFor(urlPathEqualTo(PROCESS)));
    verify(1, getRequestedFor(urlEqualTo("/pdf/u.pdf")));
    assertThat(outcome(id, site(w) + "/pdf/u.pdf")).isEqualTo("UNREADABLE");
    assertThat(store.unreadable(BlobStore.sha256(body), false, "0.8.2")).isTrue();
  }

  @Test
  void misconfiguredGrobidSwitchesTheRouteOff(WireMockRuntimeInfo w) {
    stubFor(get(urlPathEqualTo("/wrong/api/version")).willReturn(aResponse().withStatus(404)));
    pdfAt("/pdf/x.pdf", pdf("wrong-grobid"));
    long id = work(null);
    candidate(id, site(w) + "/pdf/x.pdf", "OPENALEX", null, false);
    PdfRoute r = route(props(w.getHttpBaseUrl() + "/wrong", 104_857_600L, 5000, ""));

    assertThrows(org.catalogueoflife.garrulus.indexer.http.HttpProblem.class, () -> r.fetch(w(id), null));

    assertThat(r.applies(w(id), null)).isFalse();
    assertThat(r.fetch(w(id), null)).isEmpty();
    verify(0, getRequestedFor(urlEqualTo("/pdf/x.pdf"))); // GROBID is asked before any download
    assertThat(pdfs.forWork(id)).isEmpty();
  }

  @Test
  void grobidServerErrorOnItsVersionIsAnOutageNotRouteOff(WireMockRuntimeInfo w) {
    pdfAt("/pdf/e.pdf", pdf("grobid-5xx"));
    long id = work(null);
    candidate(id, site(w) + "/pdf/e.pdf", "OPENALEX", null, false);
    PdfRoute r = route(props(w));
    for (int status : new int[] {500, 502, 503}) {
      stubFor(get(urlPathEqualTo(VERSION)).willReturn(aResponse().withStatus(status)));
      Instant before = Instant.now();

      ServiceOutageException e = assertThrows(ServiceOutageException.class, () -> r.fetch(w(id), null));

      assertThat(e.service()).isEqualTo("GROBID");
      assertThat(e.retryAt()).isAfter(before.plus(Duration.ofMinutes(29)));
      assertThat(r.applies(w(id), null)).isTrue(); // not switched off
    }
    // GROBID is back: the same route instance goes on, the PDF kept from the first try
    grobid("0.8.2");
    assertThat(r.fetch(w(id), null)).isPresent();
    verify(1, getRequestedFor(urlEqualTo("/pdf/e.pdf")));
  }

  @Test
  void aNonGrobidAnswerOnItsVersionSwitchesTheRouteOff(WireMockRuntimeInfo w) {
    stubFor(get(urlPathEqualTo("/web/api/version")).willReturn(ok("<html>Welcome</html>")
        .withHeader("Content-Type", "text/html")));
    pdfAt("/pdf/h.pdf", pdf("not-grobid"));
    long id = work(null);
    candidate(id, site(w) + "/pdf/h.pdf", "OPENALEX", null, false);
    PdfRoute r = route(props(w.getHttpBaseUrl() + "/web", 104_857_600L, 5000, ""));

    assertThrows(org.catalogueoflife.garrulus.indexer.http.HttpProblem.class, () -> r.fetch(w(id), null));

    assertThat(r.applies(w(id), null)).isFalse();
  }

  @Test
  void redirectIntoAReservedHostIsNotFollowed(WireMockRuntimeInfo w) {
    grobid("0.8.2");
    crawlHosts.markTdmReserved(other(w), Instant.now());
    stubFor(get(urlEqualTo("/go/a.pdf")).willReturn(aResponse().withStatus(302)
        .withHeader("Location", other(w) + "/pdf/target.pdf")));
    pdfAt("/pdf/target.pdf", pdf("reserved-target"));
    long id = work("cc-by");
    candidate(id, site(w) + "/go/a.pdf", "OPENALEX", null, false);

    assertThat(route(props(w)).fetch(w(id), null)).isEmpty();

    verify(1, getRequestedFor(urlEqualTo("/go/a.pdf")));
    verify(0, getRequestedFor(urlEqualTo("/pdf/target.pdf")));
    assertThat(outcome(id, site(w) + "/go/a.pdf")).isEqualTo("TDM_RESERVED");
    assertThat(pdfUsage()).isZero();
    assertThat(pdfs.forWork(id)).isEmpty();
  }

  @Test
  void redirectIntoASkippedHostIsNotFollowed(WireMockRuntimeInfo w) {
    grobid("0.8.2");
    crawlHosts.pdfRefused(other(w), 1, Instant.now().plus(Duration.ofDays(30)));
    stubFor(get(urlEqualTo("/go/b.pdf")).willReturn(aResponse().withStatus(302)
        .withHeader("Location", other(w) + "/sso/login.pdf")));
    stubFor(get(urlEqualTo("/sso/login.pdf")).willReturn(ok("<html>Sign in</html>")
        .withHeader("Content-Type", "text/html")));
    long id = work(null);
    candidate(id, site(w) + "/go/b.pdf", "OPENALEX", null, false);

    assertThat(route(props(w)).fetch(w(id), null)).isEmpty();

    verify(0, getRequestedFor(urlEqualTo("/sso/login.pdf")));
    assertThat(outcome(id, site(w) + "/go/b.pdf")).isEqualTo("HOST_SKIPPED");
    assertThat(pdfUsage()).isZero();
  }

  @Test
  void throttlingCountsOnTheHostThatAnswered(WireMockRuntimeInfo w) {
    grobid("0.8.2");
    stubFor(get(urlEqualTo("/go/c.pdf")).willReturn(aResponse().withStatus(302)
        .withHeader("Location", other(w) + "/busy/c.pdf")));
    stubFor(get(urlEqualTo("/busy/c.pdf")).willReturn(aResponse().withStatus(429).withHeader("Retry-After", "0")));
    long id = work(null);
    candidate(id, site(w) + "/go/c.pdf", "OPENALEX", null, false);

    assertThat(route(props(w)).fetch(w(id), null)).isEmpty();

    assertThat(outcome(id, site(w) + "/go/c.pdf")).isEqualTo("NOT_PDF");
    assertThat(refusals(other(w))).isEqualTo(1);
    assertThat(refusals(site(w))).isZero();
  }

  @Test
  void fullStoreAsksNotEvenTheFallback(WireMockRuntimeInfo w) {
    pdfs.insert(new WorkPdf(work(null), "cd".repeat(32), "http://example.org/y.pdf", 5000, "CLOSED", null, null));
    long id = work(null);
    java.util.concurrent.atomic.AtomicInteger asked = new java.util.concurrent.atomic.AtomicInteger();
    PdfCandidateFallback landing = new PdfCandidateFallback() {
      @Override
      public boolean applies(Work work) {
        return true;
      }

      @Override
      public List<WorkPdfLink> find(Work work) {
        asked.incrementAndGet();
        return List.of();
      }
    };
    PdfRoute r = new PdfRoute(props(w.getHttpBaseUrl() + "/grobid", 104_857_600L, 5000, "1000"), store, http,
        new TdmRep(http, tdmRows, Clock.systemUTC()), links, pdfs, crawlHosts, usage, notices, contents, policy,
        Clock.systemUTC(), word -> false, landing);

    assertThat(r.applies(w(id), null)).isTrue();
    assertThrows(ServiceOutageException.class, () -> r.fetch(w(id), null));

    assertThat(asked.get()).isZero();
    verify(0, anyRequestedFor(anyUrl()));
  }

  @Test
  void missingStoredPdfFallsBackToCandidates(WireMockRuntimeInfo w) throws IOException {
    grobid("0.8.2");
    byte[] body = pdf("missing");
    pdfAt("/pdf/m.pdf", body);
    long id = work("cc-by");
    candidate(id, site(w) + "/pdf/m.pdf", "OPENALEX", null, false);
    assertThat(route(props(w)).fetch(w(id), null)).isPresent();
    // the open tree lost the file: a repair fetches it again
    try (Stream<Path> s = Files.walk(blobs.resolve("pdf-open"))) {
      s.sorted(Comparator.reverseOrder()).forEach(f -> f.toFile().delete());
    }
    jdbc.update("UPDATE work_pdf_link SET outcome = NULL, last_try = NULL");

    assertThat(route(props(w)).applies(w(id), null)).isTrue();
    assertThat(route(props(w)).fetch(w(id), null)).isPresent();

    verify(2, getRequestedFor(urlEqualTo("/pdf/m.pdf")));
    assertThat(store.get(BlobStore.sha256(body), true)).contains(body);
    assertThat(pdfs.forWork(id)).hasSize(1);
  }

  @Test
  void deletedClosedPdfIsNeverFetchedAgain(WireMockRuntimeInfo w) throws IOException {
    grobid("0.8.2");
    pdfAt("/pdf/c.pdf", pdf("closed-gone"));
    pdfAt("/pdf/other.pdf", pdf("closed-other"));
    long id = work(null);
    candidate(id, site(w) + "/pdf/c.pdf", "OPENALEX", null, false);
    assertThat(route(props(w)).fetch(w(id), null)).isPresent();
    // the emergency removal: the closed tree deleted by hand; candidates look untried, a new one appears
    try (Stream<Path> s = Files.walk(blobs.resolve("pdf-closed"))) {
      s.sorted(Comparator.reverseOrder()).forEach(f -> f.toFile().delete());
    }
    jdbc.update("UPDATE work_pdf_link SET outcome = NULL, last_try = NULL");
    candidate(id, other(w) + "/pdf/other.pdf", "CROSSREF", null, true);
    com.github.tomakehurst.wiremock.client.WireMock.resetAllRequests();
    PdfRoute r = route(props(w));

    assertThat(r.applies(w(id), null)).isFalse();
    assertThat(r.applies(w(id), null, true)).isFalse();
    assertThat(r.fetch(w(id), null)).isEmpty();

    verify(0, anyRequestedFor(anyUrl()));
    assertThat(pdfs.forWork(id)).hasSize(1); // the row stays
    assertThat(files("pdf-closed")).isZero();
  }

  // ---- TDM reservations: per host, and the TDMRep file

  private static final String TDMREP = "/.well-known/tdmrep.json";

  private static void tdmrep(String json) {
    stubFor(get(urlEqualTo(TDMREP)).willReturn(ok(json).withHeader("Content-Type", "application/json")));
  }

  @Test
  void reservationOverHttpsHoldsForAnHttpCandidate(WireMockRuntimeInfo w) {
    crawlHosts.markTdmReserved("https://127.0.0.1", Instant.now());
    long id = work("cc-by");
    candidate(id, site(w) + "/pdf/x.pdf", "OPENALEX", null, false);

    assertThat(route(props(w)).fetch(w(id), null)).isEmpty();

    verify(0, anyRequestedFor(anyUrl())); // not the TDMRep file, robots.txt, the PDF or GROBID
    assertThat(outcome(id, site(w) + "/pdf/x.pdf")).isEqualTo("TDM_RESERVED");
  }

  @Test
  void tdmRepFileReservesTheMatchingPathsOnly(WireMockRuntimeInfo w) {
    grobid("0.8.2");
    tdmrep("[{\"location\":\"/closed/*\",\"tdm-reservation\":1,\"tdm-policy\":\"https://p.example/policy\"},"
        + "{\"location\":\"/*\",\"tdm-reservation\":0}]");
    pdfAt("/closed/a.pdf", pdf("tdmrep-closed"));
    pdfAt("/open/b.pdf", pdf("tdmrep-open"));
    long id = work(null);
    candidate(id, site(w) + "/closed/a.pdf", "OPENALEX", "cc-by", false);
    candidate(id, site(w) + "/open/b.pdf", "OPENALEX", null, false);

    assertThat(route(props(w)).fetch(w(id), null)).isPresent();

    verify(0, getRequestedFor(urlEqualTo("/closed/a.pdf")));
    verify(1, getRequestedFor(urlEqualTo("/open/b.pdf")));
    verify(1, getRequestedFor(urlEqualTo(TDMREP)));
    assertThat(outcome(id, site(w) + "/closed/a.pdf")).isEqualTo("TDM_RESERVED");
    assertThat(crawlHosts.get(site(w)).tdmReservedAt()).isNull(); // a reservation of some paths is no host's
    // kept a day, also across a restart (a new reader finds the stored reading)
    long other = work(null);
    candidate(other, site(w) + "/closed/c.pdf", "OPENALEX", null, false);
    assertThat(route(props(w)).fetch(w(other), null)).isEmpty();
    verify(1, getRequestedFor(urlEqualTo(TDMREP)));
    assertThat(outcome(other, site(w) + "/closed/c.pdf")).isEqualTo("TDM_RESERVED");
  }

  @Test
  void tdmRepFileReservingEverythingMarksTheHost(WireMockRuntimeInfo w) {
    tdmrep("[{\"location\":\"/*\",\"tdm-reservation\":1}]");
    pdfAt("/pdf/all.pdf", pdf("tdmrep-all"));
    long id = work("cc-by");
    candidate(id, site(w) + "/pdf/all.pdf", "OPENALEX", null, false);

    assertThat(route(props(w)).fetch(w(id), null)).isEmpty();

    verify(0, getRequestedFor(urlEqualTo("/pdf/all.pdf")));
    assertThat(outcome(id, site(w) + "/pdf/all.pdf")).isEqualTo("TDM_RESERVED");
    assertThat(crawlHosts.get(site(w)).tdmReservedAt()).isNotNull(); // the sweep deletes its closed PDFs
    assertThat(http.tdmReservedHost(java.net.URI.create("https://127.0.0.1/any.pdf"))).isTrue();
  }

  @Test
  void tdmRepFileDownIsAnOutageOfTheCandidate(WireMockRuntimeInfo w) {
    grobid("0.8.2");
    stubFor(get(urlEqualTo(TDMREP)).willReturn(aResponse().withStatus(503)));
    pdfAt("/pdf/d.pdf", pdf("tdmrep-down"));
    long id = work(null);
    candidate(id, site(w) + "/pdf/d.pdf", "OPENALEX", null, false);

    ServiceOutageException e = assertThrows(ServiceOutageException.class, () -> route(props(w)).fetch(w(id), null));

    assertThat(e.service()).isEqualTo("PDF hosts");
    verify(0, getRequestedFor(urlEqualTo("/pdf/d.pdf")));
    assertThat(outcome(id, site(w) + "/pdf/d.pdf")).isEqualTo("DOWN");
    assertThat(refusals(site(w))).isZero();
  }

  @Test
  void missingOrBrokenTdmRepFileReservesNothing(WireMockRuntimeInfo w) {
    grobid("0.8.2");
    stubFor(get(urlEqualTo(TDMREP)).willReturn(aResponse().withStatus(404)));
    pdfAt("/pdf/n.pdf", pdf("tdmrep-none"));
    long a = work(null);
    candidate(a, site(w) + "/pdf/n.pdf", "OPENALEX", null, false);
    assertThat(route(props(w)).fetch(w(a), null)).isPresent();

    tdmrep("{not json");
    long b = work(null);
    candidate(b, other(w) + "/pdf/n.pdf", "OPENALEX", null, false);
    assertThat(route(props(w)).fetch(w(b), null)).isPresent();

    verify(2, getRequestedFor(urlEqualTo("/pdf/n.pdf")));
  }

  @Test
  void redirectIntoAHostWhoseTdmRepFileReservesIsNotFollowed(WireMockRuntimeInfo w) {
    grobid("0.8.2");
    stubFor(get(urlEqualTo("/go/t.pdf")).willReturn(aResponse().withStatus(302)
        .withHeader("Location", other(w) + "/reserved/t.pdf")));
    stubFor(get(urlEqualTo(TDMREP)).willReturn(ok("[{\"location\":\"/reserved/\",\"tdm-reservation\":1}]")));
    pdfAt("/reserved/t.pdf", pdf("tdmrep-redirect"));
    long id = work(null);
    candidate(id, site(w) + "/go/t.pdf", "OPENALEX", null, false);

    assertThat(route(props(w)).fetch(w(id), null)).isEmpty();

    verify(0, getRequestedFor(urlEqualTo("/reserved/t.pdf")));
    assertThat(outcome(id, site(w) + "/go/t.pdf")).isEqualTo("TDM_RESERVED");
    assertThat(pdfUsage()).isZero();
  }

  @Test
  void theUrlThatServedThePdfIsKept(WireMockRuntimeInfo w) {
    grobid("0.8.2");
    stubFor(get(urlEqualTo("/go/s.pdf")).willReturn(aResponse().withStatus(302)
        .withHeader("Location", other(w) + "/files/s.pdf")));
    pdfAt("/files/s.pdf", pdf("served"));
    long id = work(null);
    candidate(id, site(w) + "/go/s.pdf", "OPENALEX", null, false);

    assertThat(route(props(w)).fetch(w(id), null)).isPresent();

    WorkPdf row = pdfs.forWork(id).get(0);
    assertThat(row.url()).isEqualTo(site(w) + "/go/s.pdf");
    assertThat(row.finalUrl()).isEqualTo(other(w) + "/files/s.pdf");
  }

  // ---- the download deadline

  @Test
  void aSlowBodyIsCutAtTheDownloadDeadline(WireMockRuntimeInfo w) {
    grobid("0.8.2");
    stubFor(get(urlEqualTo("/slow/a.pdf")).willReturn(aResponse().withHeader("Content-Type", "application/pdf")
        .withBody(pdf("slow")).withChunkedDribbleDelay(20, 20_000)));
    pdfAt("/pdf/fast.pdf", pdf("fast"));
    long id = work(null);
    candidate(id, site(w) + "/slow/a.pdf", "OPENALEX", null, false);
    candidate(id, other(w) + "/pdf/fast.pdf", "OPENALEX", null, false);
    PdfRoute r = route(props(w).withDownloadTimeout(Duration.ofSeconds(1)));
    long t0 = System.nanoTime();

    assertThat(r.fetch(w(id), null)).isPresent();

    assertThat(Duration.ofNanos(System.nanoTime() - t0)).isLessThan(Duration.ofSeconds(10));
    verify(1, getRequestedFor(urlEqualTo("/slow/a.pdf"))); // not asked again within the run
    assertThat(outcome(id, site(w) + "/slow/a.pdf")).isEqualTo("DOWN");
    assertThat(refusals(site(w))).isZero();
    assertThat(outcome(id, other(w) + "/pdf/fast.pdf")).isEqualTo("OK");
  }

  /** The task's time limit cuts the download off: that says nothing about the candidate, which is tried again. */
  @Test
  void anInterruptedDownloadLeavesTheCandidateUntried(WireMockRuntimeInfo w) throws Exception {
    grobid("0.8.2");
    stubFor(get(urlEqualTo("/slow/a.pdf")).willReturn(aResponse().withHeader("Content-Type", "application/pdf")
        .withBody(pdf("slow")).withFixedDelay(5_000)));
    pdfAt("/pdf/next.pdf", pdf("next"));
    long id = work(null);
    candidate(id, site(w) + "/slow/a.pdf", "OPENALEX", null, false);
    candidate(id, other(w) + "/pdf/next.pdf", "OPENALEX", null, false);
    PdfRoute r = route(props(w));
    Work work = w(id);
    java.util.concurrent.CompletableFuture<Throwable> thrown = new java.util.concurrent.CompletableFuture<>();
    Thread worker = Thread.ofVirtual().start(() -> {
      try {
        r.fetch(work, null);
        thrown.complete(null);
      } catch (Throwable e) {
        thrown.complete(e);
      }
    });
    for (int i = 0; i < 200 && com.github.tomakehurst.wiremock.client.WireMock.findAll(
        getRequestedFor(urlEqualTo(TdmRep.PATH))).isEmpty(); i++) Thread.sleep(20);
    Thread.sleep(500); // the download has begun

    worker.interrupt();

    assertThat(thrown.get(2, java.util.concurrent.TimeUnit.SECONDS)).isInstanceOf(
        org.catalogueoflife.garrulus.indexer.http.HttpProblem.class).hasMessageStartingWith("Interrupted");
    assertThat(outcome(id, site(w) + "/slow/a.pdf")).isNull();
    assertThat(outcome(id, other(w) + "/pdf/next.pdf")).isNull();
    verify(0, getRequestedFor(urlEqualTo("/pdf/next.pdf")));
  }

  // ---- excluded hosts, per-host caps, a busy host

  private PdfRoute route(PdfProperties p, PoliteHttp h, ExcludedHosts excluded, boolean zobodatOn) {
    return new PdfRoute(p, store, h, new TdmRep(h, tdmRows, Clock.systemUTC()), links, pdfs, crawlHosts, usage,
        notices, contents, policy, Clock.systemUTC(), word -> false, null,
        org.catalogueoflife.garrulus.indexer.service.ServiceRegister.NONE, excluded, new ZobodatProperties(zobodatOn));
  }

  /**
   * zobodat.at host names that never leave this machine: the client sends everything to WireMock as its HTTP proxy
   * (so the names are not resolved by it), and the name check resolves them to loopback.
   */
  private PoliteHttp zobodatHttp(WireMockRuntimeInfo w) {
    return zobodatHttp(w, Map.of());
  }

  private PoliteHttp zobodatHttp(WireMockRuntimeInfo w, Map<String, Integer> maxInFlight) {
    HttpClient client = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1)
        .followRedirects(HttpClient.Redirect.NEVER)
        .proxy(ProxySelector.of(new InetSocketAddress("127.0.0.1", w.getHttpPort()))).build();
    PublicHost hosts = new PublicHost(name -> new InetAddress[] {InetAddress.getByName("127.0.0.1")},
        Set.of("zobodat.at", "www.zobodat.at"));
    CrawlPolicy crawl = new CrawlPolicy(crawlHosts, Clock.systemUTC(), Duration.ZERO, Map.of());
    return new PoliteHttp(client, Map.of(), PoliteHttp.userAgent(), Clock.systemUTC(), d -> { },
        PoliteHttp.DEFAULT_MAX_RESPONSE_BYTES, hosts, TrustedAuthorities.NONE, crawl,
        org.catalogueoflife.garrulus.indexer.service.ServiceRegister.NONE, maxInFlight);
  }

  private int hostUsage(String key) {
    Map<String, Object> row = usage.get("PDF_HOST:" + key, LocalDate.now(ZoneOffset.UTC));
    return row == null ? 0 : ((Number) row.get("calls")).intValue();
  }

  @Test
  void excludedHostNotFetchedWhileSwitchOff(WireMockRuntimeInfo w) {
    grobid("0.8.2");
    pdfAt("/pdf/x.pdf", pdf("excluded"));
    long id = work("cc-by");
    String url = other(w) + "/pdf/x.pdf"; // localhost plays the excluded host
    candidate(id, url, "OPENALEX", null, false);
    PdfRoute r = route(props(w), http, ExcludedHosts.of("localhost"), false);

    assertThat(r.fetch(w(id), null)).isEmpty();

    assertThat(requestsOtherThanGrobid()).isEmpty(); // no PDF, no robots.txt, no TDMRep file
    assertThat(outcome(id, url)).isEqualTo("EXCLUDED_HOST");
    assertThat(pdfUsage()).isZero();
    assertThat(pdfs.forWork(id)).isEmpty();
  }

  private static List<String> requestsOtherThanGrobid() {
    return getAllServeEvents().stream().map(e -> e.getRequest().getUrl()).filter(u -> !u.startsWith("/grobid"))
        .toList();
  }

  @Test
  void zobodatNotRequestedWhileSwitchOff(WireMockRuntimeInfo w) {
    grobid("0.8.2");
    pdfAt("/pdf/z.pdf", pdf("zobodat-off"));
    long id = work(null);
    String url = "http://www.zobodat.at/pdf/z.pdf";
    candidate(id, url, "OPENALEX", null, false);

    assertThat(route(props(w), zobodatHttp(w), ExcludedHosts.of("zobodat.at"), false).fetch(w(id), null)).isEmpty();

    // nothing at all went to the proxy for ZOBODAT: no robots.txt, no TDMRep file, no PDF
    assertThat(requestsOtherThanGrobid()).isEmpty();
    assertThat(outcome(id, url)).isEqualTo("EXCLUDED_HOST");
  }

  @Test
  void redirectIntoExcludedHostRefused(WireMockRuntimeInfo w) {
    grobid("0.8.2");
    stubFor(get(urlEqualTo("/go/e.pdf")).willReturn(aResponse().withStatus(302)
        .withHeader("Location", other(w) + "/pdf/target.pdf")));
    pdfAt("/pdf/target.pdf", pdf("excluded-target"));
    long id = work("cc-by");
    candidate(id, site(w) + "/go/e.pdf", "OPENALEX", null, false);

    assertThat(route(props(w), http, ExcludedHosts.of("localhost"), false).fetch(w(id), null)).isEmpty();

    verify(1, getRequestedFor(urlEqualTo("/go/e.pdf")));
    verify(0, getRequestedFor(urlEqualTo("/pdf/target.pdf")));
    assertThat(outcome(id, site(w) + "/go/e.pdf")).isEqualTo("EXCLUDED_HOST");
    assertThat(pdfUsage()).isZero(); // the download was not counted
    assertThat(pdfs.forWork(id)).isEmpty();
  }

  @Test
  void zobodatFetchedWhenEnabled(WireMockRuntimeInfo w) {
    grobid("0.8.2");
    pdfAt("/pdf/z.pdf", pdf("zobodat-on"));
    long id = work(null);
    String url = "http://www.zobodat.at/pdf/z.pdf";
    candidate(id, url, "OPENALEX", null, false);

    assertThat(route(props(w), zobodatHttp(w), ExcludedHosts.of("zobodat.at"), true).fetch(w(id), null)).isPresent();

    verify(1, getRequestedFor(urlEqualTo("/pdf/z.pdf")).withHeader("Host", com.github.tomakehurst.wiremock.client
        .WireMock.equalTo("www.zobodat.at")));
    assertThat(outcome(id, url)).isEqualTo("OK");
  }

  @Test
  void theSwitchOpensZobodatOnly(WireMockRuntimeInfo w) {
    grobid("0.8.2");
    pdfAt("/pdf/x.pdf", pdf("other-excluded"));
    long id = work(null);
    String url = other(w) + "/pdf/x.pdf";
    candidate(id, url, "OPENALEX", null, false);

    assertThat(route(props(w), http, ExcludedHosts.of("zobodat.at", "localhost"), true).fetch(w(id), null)).isEmpty();

    assertThat(requestsOtherThanGrobid()).isEmpty();
    assertThat(outcome(id, url)).isEqualTo("EXCLUDED_HOST");
  }

  @Test
  void anExcludedCandidateIsAskedAgainOnceTheSwitchIsOn(WireMockRuntimeInfo w) {
    grobid("0.8.2");
    pdfAt("/pdf/z.pdf", pdf("zobodat-later"));
    long id = work(null);
    String url = "http://www.zobodat.at/pdf/z.pdf";
    candidate(id, url, "OPENALEX", null, false);
    PoliteHttp h = zobodatHttp(w);

    assertThat(route(props(w), h, ExcludedHosts.of("zobodat.at"), false).fetch(w(id), null)).isEmpty();
    assertThat(outcome(id, url)).isEqualTo("EXCLUDED_HOST");
    // still excluded: tried within 30 days, not looked at again
    assertThat(route(props(w), h, ExcludedHosts.of("zobodat.at"), false).fetch(w(id), null)).isEmpty();

    assertThat(route(props(w), h, ExcludedHosts.of("zobodat.at"), true).fetch(w(id), null)).isPresent();
    assertThat(outcome(id, url)).isEqualTo("OK");
  }

  @Test
  void hostCapSeparateFromDailyCap(WireMockRuntimeInfo w) {
    grobid("0.8.2");
    pdfAt("/pdf/1.pdf", pdf("h1"));
    pdfAt("/pdf/2.pdf", pdf("h2"));
    pdfAt("/pdf/3.pdf", pdf("h3"));
    long a = work(null);
    long b = work(null);
    long c = work(null);
    candidate(a, other(w) + "/pdf/1.pdf", "OPENALEX", null, false);
    candidate(b, other(w) + "/pdf/2.pdf", "OPENALEX", null, false);
    candidate(c, site(w) + "/pdf/3.pdf", "OPENALEX", null, false);
    // the general daily cap is 0: only the host with a cap of its own may download
    PdfRoute r = route(props(w.getHttpBaseUrl() + "/grobid", 104_857_600L, 0, "").withHostDailyCaps("localhost=1"));

    assertThat(r.fetch(w(a), null)).isPresent();
    assertThat(r.fetch(w(b), null)).isEmpty(); // the host's cap is spent
    assertThat(r.fetch(w(c), null)).isEmpty(); // another host: the general cap (0)

    assertThat(outcome(a, other(w) + "/pdf/1.pdf")).isEqualTo("OK");
    assertThat(outcome(b, other(w) + "/pdf/2.pdf")).isEqualTo("CAPPED");
    assertThat(outcome(c, site(w) + "/pdf/3.pdf")).isEqualTo("CAPPED");
    verify(0, getRequestedFor(urlEqualTo("/pdf/2.pdf")));
    verify(0, getRequestedFor(urlEqualTo("/pdf/3.pdf")));
    assertThat(hostUsage("localhost")).isEqualTo(1);
    assertThat(pdfUsage()).isZero(); // the general cap was never spent
  }

  @Test
  void hostCapKeyCoversZobodatSubdomains() {
    PdfProperties p = new PdfProperties(true, "http://x", 1L, 5, 5, "").withHostDailyCaps("zobodat.at=7, ,*.pensoft.net=3");
    assertThat(p.hostCapKey("www.zobodat.at")).isEqualTo("zobodat.at");
    assertThat(p.hostCapKey("ZOBODAT.AT")).isEqualTo("zobodat.at");
    assertThat(p.hostDailyCap("zobodat.at")).isEqualTo(7);
    assertThat(p.hostCapKey("a.pensoft.net")).isEqualTo("*.pensoft.net");
    assertThat(p.hostCapKey("example.org")).isNull();
    assertThat(p.hostCapKey("notzobodat.at")).isNull();
  }

  @Test
  void busySlotDefers(WireMockRuntimeInfo w) throws Exception {
    grobid("0.8.2");
    stubFor(get(urlEqualTo("/pdf/slow.pdf")).willReturn(aResponse().withHeader("Content-Type", "application/pdf")
        .withBody(pdf("slow")).withFixedDelay(5000)));
    pdfAt("/pdf/b.pdf", pdf("busy"));
    CrawlPolicy crawl = new CrawlPolicy(crawlHosts, Clock.systemUTC(), Duration.ZERO, Map.of());
    PoliteHttp limited = new PoliteHttp(TestHttpClients.production(), Map.of(), PoliteHttp.userAgent(),
        Clock.systemUTC(), d -> { }, PoliteHttp.DEFAULT_MAX_RESPONSE_BYTES, SITES, TrustedAuthorities.NONE, crawl,
        org.catalogueoflife.garrulus.indexer.service.ServiceRegister.NONE, Map.of("localhost", 1));
    long id = work(null);
    String url = other(w) + "/pdf/b.pdf";
    candidate(id, url, "OPENALEX", null, false);
    PdfRoute r = route(props(w), limited, ExcludedHosts.of(), false);
    // robots.txt and the TDMRep file of the origin are not cached: their reads wait for the slot at most as long
    // one request holds the host's only slot for 5 s
    java.util.concurrent.ExecutorService ex = java.util.concurrent.Executors.newSingleThreadExecutor();
    try {
      java.util.concurrent.Future<?> holder = ex.submit(() -> limited.get(java.net.URI.create(other(w)
          + "/pdf/slow.pdf"), Map.of()));
      awaitRequest("/pdf/slow.pdf"); // the slot is held now
      long t0 = System.nanoTime();

      assertBusy(r, id, Duration.ofMinutes(1)); // not a failure of the host: asked again later

      // the TDMRep file read for this attempt waited for the slot at most 3 s: no hanging for the 5 s download
      assertThat(Duration.ofNanos(System.nanoTime() - t0)).isLessThan(Duration.ofMillis(4800));
      assertThat(requestsFor("/.well-known/tdmrep.json")).isEmpty();

      assertThat(outcome(id, url)).isEqualTo("BUSY");
      verify(0, getRequestedFor(urlEqualTo("/pdf/b.pdf")));
      assertThat(pdfUsage()).isZero(); // nothing was sent: the download is not counted
      assertThat(refusals(other(w))).isZero();
      holder.get();
    } finally {
      ex.shutdownNow();
    }
    // BUSY is asked again like CAPPED
    assertThat(r.fetch(w(id), null)).isPresent();
    assertThat(outcome(id, url)).isEqualTo("OK");
  }

  /** The run ends as "PDF host busy", to be asked again no earlier than {@code least} from now. */
  private void assertBusy(PdfRoute r, long id, Duration least) {
    java.time.Instant now = java.time.Instant.now();
    assertThatThrownBy(() -> r.fetch(w(id), null)).isInstanceOfSatisfying(ServiceOutageException.class, e -> {
      assertThat(e.service()).isEqualTo(PdfRoute.HOST_BUSY);
      assertThat(Duration.between(now, e.retryAt())).isGreaterThanOrEqualTo(least);
    });
  }

  /** A host asked once in 40 s whose next turns are taken: the worker is not kept until its own comes. */
  @Test
  void aLongQueueForTheHostLeavesTheCandidateBusy(WireMockRuntimeInfo w) {
    grobid("0.8.2");
    pdfAt("/pdf/q.pdf", pdf("queued"));
    pdfAt("/pdf/free.pdf", pdf("free"));
    java.util.concurrent.atomic.AtomicReference<Duration> longest = new java.util.concurrent.atomic.AtomicReference<>(
        Duration.ZERO);
    CrawlPolicy crawl = new CrawlPolicy(crawlHosts, Clock.systemUTC(), Duration.ZERO, Map.of());
    PoliteHttp spaced = new PoliteHttp(TestHttpClients.production(), Map.of("localhost", Duration.ofSeconds(40)),
        PoliteHttp.userAgent(), Clock.systemUTC(), d -> longest.accumulateAndGet(d, (a, b) -> a.compareTo(b) > 0 ? a : b),
        PoliteHttp.DEFAULT_MAX_RESPONSE_BYTES, SITES, TrustedAuthorities.NONE, crawl);
    long id = work(null);
    String url = other(w) + "/pdf/q.pdf";
    candidate(id, url, "OPENALEX", null, false);
    PdfRoute r = route(props(w), spaced, ExcludedHosts.of(), false);
    for (int i = 0; i < 4; i++) spaced.space("localhost"); // four other requests are in line
    longest.set(Duration.ZERO);

    assertBusy(r, id, Duration.ofSeconds(150));

    assertThat(longest.get()).isZero(); // it did not wait
    assertThat(outcome(id, url)).isEqualTo("BUSY");
    assertThat(requestsOtherThanGrobid()).isEmpty();
    assertThat(pdfUsage()).isZero(); // the download it did not make is not counted
    assertThat(refusals(other(w))).isZero();

    // another candidate that has the text: the busy one is not waited for
    long both = work(null);
    candidate(both, url, "OPENALEX", "cc-by", false);
    candidate(both, site(w) + "/pdf/free.pdf", "OPENALEX", null, false);
    assertThat(r.fetch(w(both), null)).isPresent();
  }

  /** The reason of a refused redirect is looked up once more; that host may be busy or down by then. */
  @Test
  void aRefusedRedirectWhoseHostCannotBeCheckedAgain(WireMockRuntimeInfo w) {
    grobid("0.8.2");
    stubFor(get(urlEqualTo("/go/h.pdf")).willReturn(aResponse().withStatus(302)
        .withHeader("Location", other(w) + "/pdf/target.pdf")));
    pdfAt("/pdf/target.pdf", pdf("target"));
    RuntimeException[] second = new RuntimeException[1];
    TdmRep tdm = new TdmRep(http, tdmRows, Clock.systemUTC()) {
      private boolean refused;

      @Override
      public boolean reserved(java.net.URI uri, Duration slotWait) {
        if (!"localhost".equals(uri.getHost())) return false;
        refused = !refused;
        if (refused) return true; // the check before the hop is sent
        throw second[0];
      }
    };
    PdfRoute r = new PdfRoute(props(w), store, http, tdm, links, pdfs, crawlHosts, usage, notices, contents, policy,
        Clock.systemUTC(), word -> false, null);
    String url = site(w) + "/go/h.pdf";

    second[0] = new org.catalogueoflife.garrulus.indexer.http.HostBusy(java.net.URI.create(other(w)), Duration.ofHours(2));
    long busy = work(null);
    candidate(busy, url, "OPENALEX", null, false);
    assertBusy(r, busy, Duration.ofHours(2));
    assertThat(outcome(busy, url)).isEqualTo("BUSY");

    second[0] = new org.catalogueoflife.garrulus.indexer.http.HttpProblem(java.net.URI.create(other(w)), 503, true,
        "HTTP 503", null);
    long down = work(null);
    candidate(down, url, "OPENALEX", null, false);
    assertThatThrownBy(() -> r.fetch(w(down), null)).isInstanceOfSatisfying(ServiceOutageException.class,
        e -> assertThat(e.service()).isEqualTo(PdfRoute.HOSTS_DOWN));
    assertThat(outcome(down, url)).isEqualTo("DOWN");

    verify(0, getRequestedFor(urlEqualTo("/pdf/target.pdf")));
    assertThat(pdfUsage()).isZero();
  }

  private static void awaitRequest(String path) throws InterruptedException {
    for (int i = 0; i < 100 && requestsFor(path).isEmpty(); i++) Thread.sleep(50);
    assertThat(requestsFor(path)).as("request to " + path + " arrived").isNotEmpty();
  }

  private static List<ServeEvent> requestsFor(String path) {
    return getAllServeEvents().stream().filter(e -> e.getRequest().getUrl().equals(path)).toList();
  }

  private static long requestsToHost(String host) {
    return getAllServeEvents().stream().filter(e -> host.equals(e.getRequest().getHeader("Host"))).count();
  }

  /**
   * The zobodat limiter key allows one request in flight; the apex host holds its slot with a slow download while the
   * attempt is made for www.zobodat.at, whose robots.txt (cached: {@code robotsCached}) and TDMRep file are not read yet.
   */
  private void busyOnTheReadsBeforeTheDownload(WireMockRuntimeInfo w, boolean robotsCached) throws Exception {
    grobid("0.8.2");
    stubFor(get(urlEqualTo("/pdf/slow.pdf")).willReturn(aResponse().withHeader("Content-Type", "application/pdf")
        .withBody(pdf("slow")).withFixedDelay(5000)));
    pdfAt("/pdf/b.pdf", pdf("busy-www"));
    PoliteHttp limited = zobodatHttp(w, Map.of("zobodat.at", 1));
    long id = work(null);
    String url = "http://www.zobodat.at/pdf/b.pdf";
    candidate(id, url, "OPENALEX", null, false);
    PdfRoute r = route(props(w), limited, ExcludedHosts.of("zobodat.at"), true);
    if (robotsCached) limited.checkCrawl(java.net.URI.create(url)); // robots.txt of www read before the slot is held
    long before = requestsToHost("www.zobodat.at");
    java.util.concurrent.ExecutorService ex = java.util.concurrent.Executors.newSingleThreadExecutor();
    try {
      java.util.concurrent.Future<?> holder = ex.submit(() -> limited.get(java.net.URI.create(
          "http://zobodat.at/pdf/slow.pdf"), Map.of()));
      awaitRequest("/pdf/slow.pdf");
      long t0 = System.nanoTime();

      assertBusy(r, id, Duration.ofMinutes(1));

      assertThat(Duration.ofNanos(System.nanoTime() - t0)).isLessThan(Duration.ofMillis(4800));
      assertThat(outcome(id, url)).isEqualTo("BUSY");
      assertThat(requestsToHost("www.zobodat.at")).isEqualTo(before); // no robots.txt, TDMRep file or PDF from it
      assertThat(pdfUsage()).isZero();
      assertThat(refusals("http://www.zobodat.at")).isZero();
      holder.get();
    } finally {
      ex.shutdownNow();
    }
    assertThat(r.fetch(w(id), null)).isPresent(); // the slot is free again
    assertThat(outcome(id, url)).isEqualTo("OK");
  }

  @Test
  void busySlotDefersTheRobotsAndTdmrepReadsToo(WireMockRuntimeInfo w) throws Exception {
    busyOnTheReadsBeforeTheDownload(w, false);
  }

  @Test
  void busySlotDefersTheTdmrepRead(WireMockRuntimeInfo w) throws Exception {
    busyOnTheReadsBeforeTheDownload(w, true);
  }
}

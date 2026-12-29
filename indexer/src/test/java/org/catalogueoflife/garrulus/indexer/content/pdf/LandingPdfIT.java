package org.catalogueoflife.garrulus.indexer.content.pdf;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.anyRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.anyUrl;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.ok;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.stubFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static com.github.tomakehurst.wiremock.client.WireMock.verify;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.github.tomakehurst.wiremock.junit5.WireMockRuntimeInfo;
import com.github.tomakehurst.wiremock.junit5.WireMockTest;
import java.io.IOException;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.catalogueoflife.garrulus.indexer.AbstractPostgresIT;
import org.catalogueoflife.garrulus.indexer.TestHttpClients;
import org.catalogueoflife.garrulus.indexer.content.FetchedContent;
import org.catalogueoflife.garrulus.indexer.content.LicencePolicy;
import org.catalogueoflife.garrulus.indexer.cost.BudgetExhaustedException;
import org.catalogueoflife.garrulus.indexer.http.CrawlPolicy;
import org.catalogueoflife.garrulus.indexer.http.HttpProblem;
import org.catalogueoflife.garrulus.indexer.http.PoliteHttp;
import org.catalogueoflife.garrulus.indexer.http.TdmRep;
import org.catalogueoflife.garrulus.indexer.http.TrustedAuthorities;
import org.catalogueoflife.garrulus.store.content.ContentMapper;
import org.catalogueoflife.garrulus.store.content.PdfLinkMapper;
import org.catalogueoflife.garrulus.store.content.TextLookupMapper;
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
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * The landing-page fallback against WireMock: {@code /doi/} plays the DOI resolver (its base is configurable), 127.0.0.1
 * and localhost play two public journal sites (the crawling policy applies, nothing is trusted), {@code /grobid} the
 * local GROBID. Never a real site.
 */
@WireMockTest
class LandingPdfIT extends AbstractPostgresIT {

  private static final PublicHost SITES = new PublicHost(PublicHost.DNS, Set.of("127.0.0.1", "localhost"));
  private static final String DOI = "10.1234/abc";

  @TempDir Path blobs;

  @Autowired WorkMapper works;
  @Autowired WorkPdfMapper pdfs;
  @Autowired PdfLinkMapper links;
  @Autowired TextLookupMapper lookups;
  @Autowired CrawlHostMapper crawlHosts;
  @Autowired TdmRepMapper tdmRows;
  @Autowired ApiUsageMapper usage;
  @Autowired AdminNoticeMapper notices;
  @Autowired ContentMapper contents;
  @Autowired LicencePolicy policy;
  @Autowired JdbcTemplate jdbc;

  private PdfStore store;
  private PoliteHttp http;

  @BeforeEach
  void clean() {
    jdbc.update("DELETE FROM task");
    jdbc.update("DELETE FROM work_pdf");
    jdbc.update("DELETE FROM work_pdf_link");
    jdbc.update("DELETE FROM content");
    jdbc.update("DELETE FROM text_lookup");
    jdbc.update("DELETE FROM work");
    jdbc.update("DELETE FROM crawl_host");
    jdbc.update("DELETE FROM api_usage WHERE service IN ('PDF', 'PDF_LANDING')");
    store = new PdfStore(blobs);
    CrawlPolicy crawl = new CrawlPolicy(crawlHosts, Clock.systemUTC(), Duration.ZERO, Map.of());
    http = new PoliteHttp(TestHttpClients.production(), Map.of(), PoliteHttp.userAgent(), Clock.systemUTC(), d -> { },
        PoliteHttp.DEFAULT_MAX_RESPONSE_BYTES, SITES, TrustedAuthorities.NONE, crawl);
  }

  // ---- set up

  private LandingPdf landing(WireMockRuntimeInfo w) {
    return landing(w, true, 2000);
  }

  private LandingPdf landing(WireMockRuntimeInfo w, boolean enabled, int cap) {
    return new LandingPdf(http, new TdmRep(http, tdmRows, Clock.systemUTC()), new PdfLinks(links), links, lookups,
        usage, Clock.systemUTC(), enabled, w.getHttpBaseUrl() + "/doi/", cap);
  }

  private PdfRoute route(WireMockRuntimeInfo w, LandingPdf landing) {
    return new PdfRoute(new PdfProperties(true, w.getHttpBaseUrl() + "/grobid", 104_857_600L, 5000, 5, ""), store, http,
        new TdmRep(http, tdmRows, Clock.systemUTC()), links, pdfs, crawlHosts, usage, notices, contents, policy,
        Clock.systemUTC(), word -> false, landing);
  }

  private static String site(WireMockRuntimeInfo w) {
    return "http://127.0.0.1:" + w.getHttpPort();
  }

  private static String other(WireMockRuntimeInfo w) {
    return "http://localhost:" + w.getHttpPort();
  }

  private long work(String doi, String origin) {
    return jdbc.queryForObject("INSERT INTO work (doi, title, license, origin) VALUES (?, 'A title', 'cc-by', ?) "
        + "RETURNING id", Long.class, doi, origin);
  }

  private Work w(long id) {
    return works.get(id);
  }

  /** The DOI resolver redirects to the landing page on the other host, which carries the PDF link. */
  private static void landingPage(WireMockRuntimeInfo w, String doi, String head) {
    stubFor(get(urlEqualTo("/doi/" + doi)).willReturn(aResponse().withStatus(302)
        .withHeader("Location", other(w) + "/article/abc")));
    stubFor(get(urlEqualTo("/article/abc")).willReturn(aResponse().withHeader("Content-Type", "text/html")
        .withBody("<html><head>" + head + "</head><body>x</body></html>")));
  }

  private static String pdfMeta(String url) {
    return "<meta name=\"citation_pdf_url\" content=\"" + url + "\">";
  }

  private static void grobid() {
    stubFor(get(urlPathEqualTo("/grobid/api/version")).willReturn(ok("{\"version\":\"0.8.2\",\"revision\":\"x\"}")
        .withHeader("Content-Type", "application/json")));
    stubFor(post(urlPathEqualTo("/grobid/api/processFulltextDocument")).willReturn(aResponse()
        .withHeader("Content-Type", "application/xml").withBody(PdfRouteIT.tei())));
  }

  private boolean tried(long id) {
    return lookups.triedSince(id, "PDF_LANDING", Instant.now().minus(Duration.ofDays(1)));
  }

  private int landingUsage() {
    Map<String, Object> row = usage.get("PDF_LANDING", LocalDate.now(ZoneOffset.UTC));
    return row == null ? 0 : ((Number) row.get("calls")).intValue();
  }

  // ---- tests

  @Test
  void landingPageGivesACandidateThatIsFetched(WireMockRuntimeInfo w) throws IOException {
    grobid();
    byte[] body = PdfRouteIT.pdf("landing");
    String pdfUrl = other(w) + "/files/abc.pdf";
    landingPage(w, DOI, pdfMeta("/files/abc.pdf")); // relative: resolved against the page that answered
    stubFor(get(urlEqualTo("/files/abc.pdf")).willReturn(aResponse().withHeader("Content-Type", "application/pdf")
        .withBody(body)));
    long id = work(DOI, "LIVE");
    PdfRoute r = route(w, landing(w));

    assertThat(r.applies(w(id), null)).isTrue();
    Optional<FetchedContent> got = r.fetch(w(id), null);

    assertThat(got).isPresent();
    assertThat(got.get().route()).isEqualTo("PDF");
    assertThat(got.get().sourceUrl()).isEqualTo(pdfUrl);
    List<WorkPdfLink> l = links.forWork(id);
    assertThat(l).hasSize(1);
    assertThat(l.get(0).url()).isEqualTo(pdfUrl);
    assertThat(l.get(0).origin()).isEqualTo("LANDING");
    assertThat(l.get(0).outcome()).isEqualTo("OK");
    assertThat(pdfs.forWork(id)).hasSize(1);
    assertThat(tried(id)).isTrue();
    assertThat(landingUsage()).isEqualTo(1);
    verify(1, getRequestedFor(urlEqualTo("/doi/" + DOI)));
  }

  @Test
  void findStoresAndReturnsTheLandingCandidate(WireMockRuntimeInfo w) {
    landingPage(w, DOI, pdfMeta(site(w) + "/files/abc.pdf"));
    long id = work(DOI, "LIVE");

    List<WorkPdfLink> found = landing(w).find(w(id));

    assertThat(found).hasSize(1);
    assertThat(found.get(0).origin()).isEqualTo("LANDING");
    assertThat(found.get(0).url()).isEqualTo(site(w) + "/files/abc.pdf");
    assertThat(links.forWork(id)).hasSize(1);
  }

  @Test
  void aLandingPageCutOffByTheTaskLimitIsNotRemembered(WireMockRuntimeInfo w) throws Exception {
    stubFor(get(urlEqualTo("/doi/" + DOI)).willReturn(aResponse().withFixedDelay(5_000).withBody("<html></html>")));
    long id = work(DOI, "LIVE");
    LandingPdf landing = landing(w);
    Work work = w(id);
    java.util.concurrent.CompletableFuture<Throwable> thrown = new java.util.concurrent.CompletableFuture<>();
    Thread worker = Thread.ofVirtual().start(() -> {
      try {
        landing.find(work);
        thrown.complete(null);
      } catch (Throwable e) {
        thrown.complete(e);
      }
    });
    Thread.sleep(1_000); // the page is being read

    worker.interrupt();

    assertThat(thrown.get(2, java.util.concurrent.TimeUnit.SECONDS)).isInstanceOf(
        org.catalogueoflife.garrulus.indexer.http.HttpProblem.class).hasMessageStartingWith("Interrupted");
    assertThat(tried(id)).isFalse();
  }

  @Test
  void backfillWorkGetsNoLanding(WireMockRuntimeInfo w) {
    long id = work(DOI, "BACKFILL");

    assertThat(landing(w).applies(w(id))).isFalse();
    assertThat(route(w, landing(w)).applies(w(id), null)).isFalse();
    verify(0, anyRequestedFor(anyUrl()));
  }

  @Test
  void askedOnceIn180Days(WireMockRuntimeInfo w) {
    landingPage(w, DOI, "<title>no link here</title>");
    long id = work(DOI, "LIVE");
    LandingPdf l = landing(w);
    assertThat(l.applies(w(id))).isTrue();

    assertThat(l.find(w(id))).isEmpty();

    assertThat(tried(id)).isTrue();
    assertThat(l.applies(w(id))).isFalse();
    jdbc.update("UPDATE text_lookup SET tried_at = now() - interval '181 days' WHERE work_id = ?", id);
    assertThat(l.applies(w(id))).isTrue();
    jdbc.update("UPDATE text_lookup SET tried_at = now() - interval '179 days' WHERE work_id = ?", id);
    assertThat(l.applies(w(id))).isFalse();
  }

  @Test
  void aWorkWithACandidateNeedsNoLanding(WireMockRuntimeInfo w) {
    long id = work(DOI, "LIVE");
    links.add(id, new org.catalogueoflife.garrulus.store.content.PdfCandidate("http://example.org/a.pdf", "OPENALEX",
        null, false));

    assertThat(landing(w).applies(w(id))).isFalse();
  }

  @Test
  void reservedLandingHostAsksNothingMore(WireMockRuntimeInfo w) {
    crawlHosts.markTdmReserved(other(w), Instant.now());
    landingPage(w, DOI, pdfMeta(other(w) + "/files/abc.pdf"));
    long id = work(DOI, "LIVE");

    assertThat(landing(w).find(w(id))).isEmpty();

    // the DOI hop was sent, the reserved landing host was not
    verify(0, getRequestedFor(urlEqualTo("/article/abc")));
    assertThat(links.forWork(id)).isEmpty();
    assertThat(tried(id)).isTrue();
  }

  @Test
  void excludedLandingHostIsNotRead(WireMockRuntimeInfo w) {
    // the DOI resolver (localhost) redirects to the landing page on 127.0.0.1, which is excluded
    stubFor(get(urlEqualTo("/doi/" + DOI)).willReturn(aResponse().withStatus(302)
        .withHeader("Location", site(w) + "/article/abc")));
    stubFor(get(urlEqualTo("/article/abc")).willReturn(aResponse().withHeader("Content-Type", "text/html")
        .withBody("<html><head>" + pdfMeta(site(w) + "/files/abc.pdf") + "</head></html>")));
    long id = work(DOI, "LIVE");
    LandingPdf excluded = new LandingPdf(http, new TdmRep(http, tdmRows, Clock.systemUTC()), new PdfLinks(links), links,
        lookups, usage, Clock.systemUTC(), true, w.getHttpBaseUrl() + "/doi/", 2000,
        org.catalogueoflife.garrulus.indexer.lookup.ExcludedHosts.of("127.0.0.1"),
        org.catalogueoflife.garrulus.indexer.zobodat.ZobodatProperties.OFF);

    assertThat(excluded.find(w(id))).isEmpty();

    // the DOI hop was sent, the excluded landing host was not
    verify(1, getRequestedFor(urlEqualTo("/doi/" + DOI)));
    verify(0, getRequestedFor(urlEqualTo("/article/abc")));
    assertThat(links.forWork(id)).isEmpty();
  }

  @Test
  void reservationOverHttpsHoldsForAnHttpLandingHost(WireMockRuntimeInfo w) {
    crawlHosts.markTdmReserved("https://localhost", Instant.now());
    landingPage(w, DOI, pdfMeta(other(w) + "/files/abc.pdf"));
    long id = work(DOI, "LIVE");

    assertThat(landing(w).find(w(id))).isEmpty();

    verify(0, getRequestedFor(urlEqualTo("/article/abc")));
    assertThat(links.forWork(id)).isEmpty();
  }

  @Test
  void landingHostWhoseTdmRepFileReservesThePageIsNotRead(WireMockRuntimeInfo w) {
    stubFor(get(urlEqualTo("/.well-known/tdmrep.json")).willReturn(ok("[{\"location\":\"/article/\","
        + "\"tdm-reservation\":1}]").withHeader("Content-Type", "application/json")));
    landingPage(w, DOI, pdfMeta(other(w) + "/files/abc.pdf"));
    long id = work(DOI, "LIVE");

    assertThat(landing(w).find(w(id))).isEmpty();

    verify(1, getRequestedFor(urlEqualTo("/doi/" + DOI)));
    verify(0, getRequestedFor(urlEqualTo("/article/abc")));
    assertThat(links.forWork(id)).isEmpty();
    assertThat(tried(id)).isTrue();
  }

  @Test
  void tdmRepFileDownIsAnOutageOfTheLandingPage(WireMockRuntimeInfo w) {
    stubFor(get(urlEqualTo("/.well-known/tdmrep.json")).willReturn(aResponse().withStatus(500)));
    landingPage(w, DOI, pdfMeta(other(w) + "/files/abc.pdf"));
    long id = work(DOI, "LIVE");

    HttpProblem e = assertThrows(HttpProblem.class, () -> landing(w).find(w(id)));

    assertThat(e.retryable()).isTrue();
    verify(0, getRequestedFor(urlEqualTo("/doi/" + DOI)));
    assertThat(tried(id)).isFalse();
  }

  @Test
  void reservationOnTheLandingPageItselfGivesNoCandidate(WireMockRuntimeInfo w) {
    landingPage(w, DOI, "<meta name=\"tdm-reservation\" content=\"1\">" + pdfMeta(other(w) + "/files/abc.pdf"));
    long id = work(DOI, "LIVE");

    assertThat(landing(w).find(w(id))).isEmpty();

    assertThat(links.forWork(id)).isEmpty();
    assertThat(tried(id)).isTrue();
    assertThat(http.tdmReserved(java.net.URI.create(other(w) + "/x"))).isTrue(); // recorded for the landing host
  }

  @Test
  void searchOptOutGivesNoCandidateAndIsRecorded(WireMockRuntimeInfo w) {
    landingPage(w, DOI, pdfMeta(other(w) + "/files/abc.pdf"));
    stubFor(get(urlEqualTo("/article/abc")).willReturn(aResponse().withHeader("Content-Type", "text/html")
        .withHeader("Content-Signal", "search=no").withBody("<html><head>" + pdfMeta(other(w) + "/f.pdf")
            + "</head></html>")));
    long id = work(DOI, "LIVE");

    assertThat(landing(w).find(w(id))).isEmpty();

    assertThat(links.forWork(id)).isEmpty();
    assertThat(tried(id)).isTrue();
  }

  @Test
  void robotsDisallowGivesNoCandidateAndIsRecorded(WireMockRuntimeInfo w) {
    landingPage(w, DOI, pdfMeta(other(w) + "/files/abc.pdf"));
    stubFor(get(urlEqualTo("/robots.txt")).willReturn(ok("User-agent: *\nDisallow: /article/\n")));
    long id = work(DOI, "LIVE");

    assertThat(landing(w).find(w(id))).isEmpty();

    verify(0, getRequestedFor(urlEqualTo("/article/abc")));
    assertThat(tried(id)).isTrue();
  }

  @Test
  void missingPageIsAnAnswer(WireMockRuntimeInfo w) {
    stubFor(get(urlEqualTo("/doi/" + DOI)).willReturn(aResponse().withStatus(404)));
    long id = work(DOI, "LIVE");

    assertThat(landing(w).find(w(id))).isEmpty();

    assertThat(tried(id)).isTrue();
  }

  @Test
  void outageIsNotRecordedAndPropagates(WireMockRuntimeInfo w) {
    landingPage(w, DOI, "");
    stubFor(get(urlEqualTo("/article/abc")).willReturn(aResponse().withStatus(503)));
    long id = work(DOI, "LIVE");
    LandingPdf l = landing(w);

    HttpProblem e = assertThrows(HttpProblem.class, () -> l.find(w(id)));

    assertThat(e.retryable()).isTrue();
    assertThat(tried(id)).isFalse();
    assertThat(l.applies(w(id))).isTrue();
  }

  @Test
  void robotsUnreadableIsAnOutage(WireMockRuntimeInfo w) {
    landingPage(w, DOI, pdfMeta(other(w) + "/f.pdf"));
    stubFor(get(urlEqualTo("/robots.txt")).willReturn(aResponse().withStatus(503)));
    long id = work(DOI, "LIVE");

    HttpProblem e = assertThrows(HttpProblem.class, () -> landing(w).find(w(id)));

    assertThat(e.retryable()).isTrue();
    assertThat(tried(id)).isFalse();
  }

  @Test
  void noDoiNoLanding(WireMockRuntimeInfo w) {
    long id = work(null, "LIVE");

    assertThat(landing(w).applies(w(id))).isFalse();
  }

  @Test
  void landingCapDefers(WireMockRuntimeInfo w) {
    landingPage(w, DOI, pdfMeta(other(w) + "/files/abc.pdf"));
    stubFor(get(urlEqualTo("/doi/10.1234/def")).willReturn(aResponse().withStatus(404)));
    long a = work(DOI, "LIVE");
    long b = work("10.1234/def", "LIVE");
    LandingPdf l = landing(w, true, 1);
    assertThat(l.find(w(a))).hasSize(1);

    BudgetExhaustedException e = assertThrows(BudgetExhaustedException.class, () -> l.find(w(b)));

    assertThat(e.retryAt()).isEqualTo(LocalDate.now(ZoneOffset.UTC).plusDays(1).atTime(0, 5).toInstant(ZoneOffset.UTC));
    assertThat(tried(b)).isFalse();
    assertThat(landingUsage()).isEqualTo(1);
    verify(0, getRequestedFor(urlEqualTo("/doi/10.1234/def")));
  }

  @Test
  void landingCapSpentEndsTheRouteWithoutAnError(WireMockRuntimeInfo w) {
    grobid();
    stubFor(get(urlEqualTo("/doi/10.1234/def")).willReturn(aResponse().withStatus(404)));
    long b = work("10.1234/def", "LIVE");
    usage.reserve(LandingPdf.SERVICE, LocalDate.now(ZoneOffset.UTC), 1);

    assertThat(route(w, landing(w, true, 1)).fetch(w(b), null)).isEmpty();

    assertThat(tried(b)).isFalse();
    verify(0, getRequestedFor(urlEqualTo("/doi/10.1234/def")));
  }

  @Test
  void switchOff(WireMockRuntimeInfo w) {
    long id = work(DOI, "LIVE");
    LandingPdf l = landing(w, false, 2000);

    assertThat(l.applies(w(id))).isFalse();
    assertThat(route(w, l).applies(w(id), null)).isFalse();
    verify(0, anyRequestedFor(anyUrl()));
  }

  @Test
  void doiPathKeepsSlashesAndEncodesTheRest() {
    assertThat(LandingPdf.doiPath("10.1002/(SICI)1096<9>")).isEqualTo("10.1002/%28SICI%291096%3C9%3E");
  }
}

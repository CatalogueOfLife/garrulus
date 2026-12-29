package org.catalogueoflife.garrulus.indexer.content.pdf;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.getAllServeEvents;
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

import com.github.tomakehurst.wiremock.client.WireMock;
import com.github.tomakehurst.wiremock.junit5.WireMockRuntimeInfo;
import com.github.tomakehurst.wiremock.junit5.WireMockTest;
import com.github.tomakehurst.wiremock.stubbing.ServeEvent;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ProxySelector;
import java.net.URI;
import java.net.http.HttpClient;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.catalogueoflife.garrulus.indexer.AbstractPostgresIT;
import org.catalogueoflife.garrulus.indexer.TestHttpClients;
import org.catalogueoflife.garrulus.indexer.http.CrawlPolicy;
import org.catalogueoflife.garrulus.indexer.http.PoliteHttp;
import org.catalogueoflife.garrulus.indexer.http.TdmRep;
import org.catalogueoflife.garrulus.indexer.http.TrustedAuthorities;
import org.catalogueoflife.garrulus.indexer.lookup.ExcludedHosts;
import org.catalogueoflife.garrulus.indexer.service.ServiceRegister;
import org.catalogueoflife.garrulus.indexer.task.ServiceOutageException;
import org.catalogueoflife.garrulus.indexer.zobodat.ZobodatProperties;
import org.catalogueoflife.garrulus.store.crawl.CrawlHostMapper;
import org.catalogueoflife.garrulus.store.crawl.TdmRepMapper;
import org.catalogueoflife.garrulus.store.net.PublicHost;
import org.catalogueoflife.garrulus.store.usage.ApiUsageMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * The transient PDF text of journal sampling against WireMock: 127.0.0.1 and localhost play two public sites (the
 * crawling policy applies) and {@code /grobid} plays the local GROBID. Never a real site, ZOBODAT's names go to
 * WireMock through a proxy.
 */
@WireMockTest
class GrobidSamplePdfTextIT extends AbstractPostgresIT {

  private static final PublicHost SITES = new PublicHost(PublicHost.DNS, Set.of("127.0.0.1", "localhost"));
  private static final String PROCESS = "/grobid/api/processFulltextDocument";
  private static final String VERSION = "/grobid/api/version";
  private static final String ABSTRACT = "Aus bus sp. nov. is described from a single locality.";

  @Autowired CrawlHostMapper crawlHosts;
  @Autowired TdmRepMapper tdmRows;
  @Autowired ApiUsageMapper usage;
  @Autowired JdbcTemplate jdbc;

  private PoliteHttp http;

  @BeforeEach
  void clean(WireMockRuntimeInfo w) {
    WireMock.configureFor(w.getWireMock());
    jdbc.update("DELETE FROM crawl_host");
    jdbc.update("DELETE FROM work_pdf");
    jdbc.update("DELETE FROM work_pdf_link");
    jdbc.update("DELETE FROM api_usage WHERE service = 'PDF' OR service LIKE 'PDF_HOST:%'");
    CrawlPolicy crawl = new CrawlPolicy(crawlHosts, Clock.systemUTC(), Duration.ZERO, Map.of());
    http = new PoliteHttp(TestHttpClients.production(), Map.of(), PoliteHttp.userAgent(), Clock.systemUTC(), d -> { },
        PoliteHttp.DEFAULT_MAX_RESPONSE_BYTES, SITES, TrustedAuthorities.NONE, crawl);
  }

  private static PdfProperties props(WireMockRuntimeInfo w, int cap) {
    return new PdfProperties(true, w.getHttpBaseUrl() + "/grobid", 104_857_600L, cap, 5, "");
  }

  private GrobidSamplePdfText sampler(PdfProperties p, PoliteHttp h, ExcludedHosts excluded, boolean zobodatOn) {
    return new GrobidSamplePdfText(p, h, new TdmRep(h, tdmRows, Clock.systemUTC()), crawlHosts, usage,
        Clock.systemUTC(), word -> false, ServiceRegister.NONE, excluded, new ZobodatProperties(zobodatOn));
  }

  private static String site(WireMockRuntimeInfo w) {
    return "http://127.0.0.1:" + w.getHttpPort();
  }

  private static String other(WireMockRuntimeInfo w) {
    return "http://localhost:" + w.getHttpPort();
  }

  private static void grobid(String tei) {
    stubFor(get(urlPathEqualTo(VERSION)).willReturn(ok("{\"version\":\"0.8.2\",\"revision\":\"x\"}")
        .withHeader("Content-Type", "application/json")));
    stubFor(post(urlPathEqualTo(PROCESS)).willReturn(aResponse().withHeader("Content-Type", "application/xml")
        .withBody(tei)));
  }

  private static void pdfAt(String path, String variant) {
    stubFor(get(urlEqualTo(path)).willReturn(aResponse().withHeader("Content-Type", "application/pdf")
        .withBody(PdfStoreTest.pdf(variant))));
  }

  private static String teiWithoutAbstract() {
    return "<?xml version=\"1.0\" encoding=\"UTF-8\"?><TEI xmlns=\"http://www.tei-c.org/ns/1.0\"><teiHeader>"
        + "<fileDesc><titleStmt><title level=\"a\" type=\"main\">T</title></titleStmt></fileDesc></teiHeader>"
        + "<text xml:lang=\"en\"><body><div><head>Intro</head><p>Body paragraph one of the article.</p>"
        + "<p>And a second one.</p></div></body></text></TEI>";
  }

  private int count(String sql) {
    return jdbc.queryForObject(sql, Integer.class);
  }

  private int usageOf(String service) {
    Map<String, Object> row = usage.get(service, LocalDate.now(ZoneOffset.UTC));
    return row == null ? 0 : ((Number) row.get("calls")).intValue();
  }

  private static List<String> requestsOtherThanGrobid() {
    return getAllServeEvents().stream().map(e -> e.getRequest().getUrl()).filter(u -> !u.startsWith("/grobid"))
        .toList();
  }

  @Test
  void theAbstractOfGrobidIsTheTextAndNothingIsStored(WireMockRuntimeInfo w) {
    grobid(PdfRouteIT.tei());
    pdfAt("/pdf/a.pdf", "sample-a");

    SamplePdfText.Result r = sampler(props(w, 5000), http, ExcludedHosts.of(), false)
        .text(URI.create(site(w) + "/pdf/a.pdf"));

    assertThat(r.text()).isEqualTo(ABSTRACT);
    assertThat(r.later()).isFalse();
    verify(1, getRequestedFor(urlEqualTo("/pdf/a.pdf")));
    verify(1, postRequestedFor(urlPathEqualTo(PROCESS)));
    assertThat(usageOf("PDF")).isEqualTo(1); // counted under the PDF route's daily cap
    assertThat(count("SELECT count(*) FROM work_pdf")).isZero(); // never stored, no work
    assertThat(count("SELECT count(*) FROM work_pdf_link")).isZero();
  }

  @Test
  void theBodyWhenGrobidFoundNoAbstract(WireMockRuntimeInfo w) {
    grobid(teiWithoutAbstract());
    pdfAt("/pdf/b.pdf", "sample-b");
    SamplePdfText.Result r = sampler(props(w, 5000), http, ExcludedHosts.of(), false)
        .text(URI.create(site(w) + "/pdf/b.pdf"));
    assertThat(r.text()).isEqualTo("Body paragraph one of the article. And a second one.");
  }

  @Test
  void aSpentDailyCapDefersTheTaskAndSendsNothing(WireMockRuntimeInfo w) {
    grobid(PdfRouteIT.tei());
    pdfAt("/pdf/a.pdf", "sample-cap");
    GrobidSamplePdfText s = sampler(props(w, 1), http, ExcludedHosts.of(), false);
    assertThat(s.text(URI.create(site(w) + "/pdf/a.pdf")).text()).isEqualTo(ABSTRACT);
    assertThatThrownBy(() -> s.text(URI.create(site(w) + "/pdf/a.pdf"))).isInstanceOf(ServiceOutageException.class)
        .satisfies(e -> assertThat(((ServiceOutageException) e).retryAt()).isAfter(java.time.Instant.now()));
    verify(1, getRequestedFor(urlEqualTo("/pdf/a.pdf")));
    assertThat(usageOf("PDF")).isEqualTo(1); // the refused reservation is given back
  }

  @Test
  void aHostWithItsOwnCapCountsThereAndNotInTheGeneralOne(WireMockRuntimeInfo w) {
    grobid(PdfRouteIT.tei());
    pdfAt("/pdf/a.pdf", "sample-host");
    GrobidSamplePdfText s = sampler(props(w, 5000).withHostDailyCaps("localhost=1"), http, ExcludedHosts.of(), false);
    assertThat(s.text(URI.create(other(w) + "/pdf/a.pdf")).text()).isEqualTo(ABSTRACT);
    assertThat(usageOf("PDF_HOST:localhost")).isEqualTo(1);
    assertThat(usageOf("PDF")).isZero();
    assertThatThrownBy(() -> s.text(URI.create(other(w) + "/pdf/a.pdf"))).isInstanceOf(ServiceOutageException.class);
    // a host without a cap of its own still counts in the general one
    assertThat(s.text(URI.create(site(w) + "/pdf/a.pdf")).text()).isEqualTo(ABSTRACT);
    assertThat(usageOf("PDF")).isEqualTo(1);
  }

  @Test
  void anExcludedHostIsNotAskedAndCountsNothing(WireMockRuntimeInfo w) {
    grobid(PdfRouteIT.tei());
    pdfAt("/pdf/x.pdf", "sample-excluded");
    SamplePdfText.Result r = sampler(props(w, 5000), http, ExcludedHosts.of("localhost"), false)
        .text(URI.create(other(w) + "/pdf/x.pdf"));
    assertThat(r).isEqualTo(SamplePdfText.Result.NONE);
    assertThat(requestsOtherThanGrobid()).isEmpty(); // no PDF, no robots.txt, no TDMRep file
    assertThat(usageOf("PDF")).isZero();
  }

  @Test
  void aPausedSiteIsAnOutageAndCountsNothing(WireMockRuntimeInfo w) {
    grobid(PdfRouteIT.tei());
    stubFor(get(urlEqualTo("/down/0.pdf")).willReturn(aResponse().withStatus(502)));
    stubFor(get(urlEqualTo("/go/p.pdf")).willReturn(aResponse().withStatus(302)
        .withHeader("Location", other(w) + "/pdf/target.pdf")));
    pdfAt("/pdf/target.pdf", "sample-paused");
    PoliteHttp h = PdfRouteIT.pausedAt(URI.create(other(w) + "/down/0.pdf"), SITES);
    GrobidSamplePdfText s = sampler(props(w, 5000), h, ExcludedHosts.of(), false);
    assertThatThrownBy(() -> s.text(URI.create(site(w) + "/go/p.pdf")))
        .isInstanceOf(org.catalogueoflife.garrulus.indexer.http.SitePaused.class);
    verify(0, getRequestedFor(urlEqualTo("/pdf/target.pdf")));
    assertThat(usageOf("PDF")).isZero();
  }

  @Test
  void aRedirectIntoAnExcludedHostIsNotFollowed(WireMockRuntimeInfo w) {
    grobid(PdfRouteIT.tei());
    stubFor(get(urlEqualTo("/go/e.pdf")).willReturn(aResponse().withStatus(302)
        .withHeader("Location", other(w) + "/pdf/target.pdf")));
    pdfAt("/pdf/target.pdf", "sample-hop");
    SamplePdfText.Result r = sampler(props(w, 5000), http, ExcludedHosts.of("localhost"), false)
        .text(URI.create(site(w) + "/go/e.pdf"));
    assertThat(r).isEqualTo(SamplePdfText.Result.NONE);
    verify(0, getRequestedFor(urlEqualTo("/pdf/target.pdf")));
    assertThat(usageOf("PDF")).isZero(); // the download was not counted
  }

  /** zobodat.at names that never leave this machine: the client sends everything to WireMock as its HTTP proxy. */
  private PoliteHttp zobodatHttp(WireMockRuntimeInfo w, Map<String, Integer> maxInFlight) {
    HttpClient client = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1)
        .followRedirects(HttpClient.Redirect.NEVER)
        .proxy(ProxySelector.of(new InetSocketAddress("127.0.0.1", w.getHttpPort()))).build();
    PublicHost hosts = new PublicHost(name -> new InetAddress[] {InetAddress.getByName("127.0.0.1")},
        Set.of("zobodat.at", "www.zobodat.at"));
    CrawlPolicy crawl = new CrawlPolicy(crawlHosts, Clock.systemUTC(), Duration.ZERO, Map.of());
    return new PoliteHttp(client, Map.of(), PoliteHttp.userAgent(), Clock.systemUTC(), d -> { },
        PoliteHttp.DEFAULT_MAX_RESPONSE_BYTES, hosts, TrustedAuthorities.NONE, crawl, ServiceRegister.NONE,
        maxInFlight);
  }

  @Test
  void zobodatIsNotRequestedWhileTheSwitchIsOff(WireMockRuntimeInfo w) {
    grobid(PdfRouteIT.tei());
    pdfAt("/pdf/z.pdf", "sample-zob-off");
    SamplePdfText.Result r = sampler(props(w, 5000), zobodatHttp(w, Map.of()), ExcludedHosts.of("zobodat.at"), false)
        .text(URI.create("http://www.zobodat.at/pdf/z.pdf"));
    assertThat(r).isEqualTo(SamplePdfText.Result.NONE);
    assertThat(requestsOtherThanGrobid()).isEmpty();
  }

  @Test
  void zobodatIsReadWhenTheSwitchIsOn(WireMockRuntimeInfo w) {
    grobid(PdfRouteIT.tei());
    pdfAt("/pdf/z.pdf", "sample-zob-on");
    SamplePdfText.Result r = sampler(props(w, 5000), zobodatHttp(w, Map.of()), ExcludedHosts.of("zobodat.at"), true)
        .text(URI.create("http://www.zobodat.at/pdf/z.pdf"));
    assertThat(r.text()).isEqualTo(ABSTRACT);
    verify(1, getRequestedFor(urlEqualTo("/pdf/z.pdf")).withHeader("Host", WireMock.equalTo("www.zobodat.at")));
  }

  @Test
  void aBusyHostSlotLeavesTheItemOut(WireMockRuntimeInfo w) throws Exception {
    grobid(PdfRouteIT.tei());
    stubFor(get(urlEqualTo("/pdf/slow.pdf")).willReturn(aResponse().withHeader("Content-Type", "application/pdf")
        .withBody(PdfStoreTest.pdf("slow")).withFixedDelay(5000)));
    pdfAt("/pdf/b.pdf", "sample-busy");
    PoliteHttp limited = zobodatHttp(w, Map.of("zobodat.at", 1));
    GrobidSamplePdfText s = sampler(props(w, 5000), limited, ExcludedHosts.of("zobodat.at"), true);
    java.util.concurrent.ExecutorService ex = java.util.concurrent.Executors.newSingleThreadExecutor();
    try {
      java.util.concurrent.Future<?> holder = ex.submit(() -> limited.get(URI.create("http://zobodat.at/pdf/slow.pdf"),
          Map.of()));
      for (int i = 0; i < 100 && requestsFor("/pdf/slow.pdf").isEmpty(); i++) Thread.sleep(50);
      assertThat(requestsFor("/pdf/slow.pdf")).isNotEmpty(); // the slot is held now
      long t0 = System.nanoTime();

      SamplePdfText.Result r = s.text(URI.create("http://www.zobodat.at/pdf/b.pdf"));

      assertThat(r).isEqualTo(SamplePdfText.Result.LATER); // not an error, not an outage
      assertThat(Duration.ofNanos(System.nanoTime() - t0)).isLessThan(Duration.ofMillis(4800));
      verify(0, getRequestedFor(urlEqualTo("/pdf/b.pdf")));
      assertThat(usageOf("PDF")).isZero(); // nothing was sent: no download counted
      assertThat(count("SELECT count(*) FROM crawl_host WHERE pdf_refusals > 0")).isZero();
      holder.get();
    } finally {
      ex.shutdownNow();
    }
    // asked again once the slot is free
    assertThat(s.text(URI.create("http://www.zobodat.at/pdf/b.pdf")).text()).isEqualTo(ABSTRACT);
  }

  private static List<ServeEvent> requestsFor(String path) {
    return getAllServeEvents().stream().filter(e -> e.getRequest().getUrl().equals(path)).toList();
  }

  /** A login page, or api.wiley.com's 400 to a request without a token. */
  @ParameterizedTest
  @ValueSource(ints = {200, 400})
  void aPageInsteadOfAPdfGivesNothingAndCountsARefusal(int status, WireMockRuntimeInfo w) {
    grobid(PdfRouteIT.tei());
    stubFor(get(urlEqualTo("/pdf/login.pdf")).willReturn(aResponse().withStatus(status)
        .withHeader("Content-Type", "text/html").withBody("<html><body>Please log in</body></html>")));
    SamplePdfText.Result r = sampler(props(w, 5000), http, ExcludedHosts.of(), false)
        .text(URI.create(site(w) + "/pdf/login.pdf"));
    assertThat(r).isEqualTo(SamplePdfText.Result.NONE);
    assertThat(count("SELECT pdf_refusals FROM crawl_host WHERE host_key = '" + site(w) + "' OR host_key = '127.0.0.1'"))
        .isEqualTo(1);
    verify(0, postRequestedFor(urlPathEqualTo(PROCESS)));
  }

  @Test
  void aPdfGrobidCannotReadGivesNothing(WireMockRuntimeInfo w) {
    stubFor(get(urlPathEqualTo(VERSION)).willReturn(ok("{\"version\":\"0.8.2\",\"revision\":\"x\"}")
        .withHeader("Content-Type", "application/json")));
    stubFor(post(urlPathEqualTo(PROCESS)).willReturn(aResponse().withStatus(500)));
    pdfAt("/pdf/u.pdf", "sample-unreadable");
    SamplePdfText.Result r = sampler(props(w, 5000), http, ExcludedHosts.of(), false)
        .text(URI.create(site(w) + "/pdf/u.pdf"));
    assertThat(r).isEqualTo(SamplePdfText.Result.NONE);
  }

  @Test
  void grobidDownDefersBeforeAnythingIsDownloaded(WireMockRuntimeInfo w) {
    stubFor(get(urlPathEqualTo(VERSION)).willReturn(aResponse().withStatus(503)));
    pdfAt("/pdf/g.pdf", "sample-grobid-down");
    GrobidSamplePdfText s = sampler(props(w, 5000), http, ExcludedHosts.of(), false);
    assertThatThrownBy(() -> s.text(URI.create(site(w) + "/pdf/g.pdf"))).isInstanceOf(ServiceOutageException.class);
    verify(0, getRequestedFor(urlEqualTo("/pdf/g.pdf")));
    assertThat(usageOf("PDF")).isZero();
  }

  @Test
  void withoutAGrobidNothingIsAsked(WireMockRuntimeInfo w) {
    pdfAt("/pdf/n.pdf", "sample-no-grobid");
    PdfProperties none = new PdfProperties(true, "", 104_857_600L, 5000, 5, "");
    SamplePdfText.Result r = sampler(none, http, ExcludedHosts.of(), false).text(URI.create(site(w) + "/pdf/n.pdf"));
    assertThat(r).isEqualTo(SamplePdfText.Result.UNAVAILABLE); // no text can be had: the journal is not measured
    assertThat(getAllServeEvents()).isEmpty();
    PdfProperties off = new PdfProperties(false, w.getHttpBaseUrl() + "/grobid", 104_857_600L, 5000, 5, "");
    assertThat(sampler(off, http, ExcludedHosts.of(), false).text(URI.create(site(w) + "/pdf/n.pdf")))
        .isEqualTo(SamplePdfText.Result.UNAVAILABLE);
  }

  @Test
  void aGrobidThatFailsForGoodIsUnavailableAndNothingIsDownloaded(WireMockRuntimeInfo w) {
    stubFor(get(urlPathEqualTo(VERSION)).willReturn(aResponse().withStatus(404)));
    pdfAt("/pdf/g.pdf", "sample-grobid-404");
    GrobidSamplePdfText s = sampler(props(w, 5000), http, ExcludedHosts.of(), false);
    assertThat(s.text(URI.create(site(w) + "/pdf/g.pdf"))).isEqualTo(SamplePdfText.Result.UNAVAILABLE);
    assertThat(s.text(URI.create(site(w) + "/pdf/g.pdf"))).isEqualTo(SamplePdfText.Result.UNAVAILABLE); // off until restart
    verify(0, getRequestedFor(urlEqualTo("/pdf/g.pdf")));
    assertThat(usageOf("PDF")).isZero();
  }

  @Test
  void aTdmRepFileThatFailsForGoodSkipsThatItemOnly(WireMockRuntimeInfo w) {
    grobid(PdfRouteIT.tei());
    pdfAt("/pdf/good.pdf", "sample-tdm-good");
    pdfAt("/pdf/bad.pdf", "sample-tdm-bad");
    TdmRep tdm = new TdmRep(http, tdmRows, Clock.systemUTC()) {
      @Override
      public boolean reserved(URI uri, Duration slotWait) {
        if (uri.getPath().contains("bad")) throw new org.catalogueoflife.garrulus.indexer.http.HttpProblem(uri, 400,
            false, "TDMRep file no use", null);
        return false;
      }
    };
    GrobidSamplePdfText s = new GrobidSamplePdfText(props(w, 5000), http, tdm, crawlHosts, usage, Clock.systemUTC(),
        word -> false, ServiceRegister.NONE, ExcludedHosts.of(), new ZobodatProperties(false));
    assertThat(s.text(URI.create(site(w) + "/pdf/bad.pdf"))).isEqualTo(SamplePdfText.Result.NONE);
    assertThat(s.text(URI.create(site(w) + "/pdf/good.pdf")).text()).isEqualTo(ABSTRACT);
    verify(0, getRequestedFor(urlEqualTo("/pdf/bad.pdf")));
  }
}

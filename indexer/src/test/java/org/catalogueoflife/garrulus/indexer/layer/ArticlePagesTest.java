package org.catalogueoflife.garrulus.indexer.layer;

import static com.github.tomakehurst.wiremock.client.WireMock.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;

import com.github.tomakehurst.wiremock.junit5.WireMockRuntimeInfo;
import com.github.tomakehurst.wiremock.junit5.WireMockTest;
import java.io.IOException;
import java.net.URI;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import org.catalogueoflife.garrulus.indexer.TestHttpClients;
import org.catalogueoflife.garrulus.indexer.http.CrawlPolicy;
import org.catalogueoflife.garrulus.indexer.http.CrawlRefused;
import org.catalogueoflife.garrulus.indexer.http.HttpProblem;
import org.catalogueoflife.garrulus.indexer.http.PoliteHttp;
import org.catalogueoflife.garrulus.indexer.http.TrustedAuthorities;
import org.catalogueoflife.garrulus.store.crawl.CrawlHost;
import org.catalogueoflife.garrulus.store.crawl.CrawlHostMapper;
import org.catalogueoflife.garrulus.store.net.PublicHost;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;

@WireMockTest
class ArticlePagesTest {

  static String fixture(String name) throws IOException {
    try (var in = ArticlePagesTest.class.getResourceAsStream("/pages/" + name)) {
      return new String(in.readAllBytes(), StandardCharsets.UTF_8);
    }
  }

  static PoliteHttp http() {
    return new PoliteHttp(TestHttpClients.production(), Map.of("localhost", Duration.ZERO), PoliteHttp.userAgent(),
        Clock.systemUTC(), d -> { });
  }

  private static URI serve(WireMockRuntimeInfo w, String path, String contentType, byte[] body) {
    stubFor(get(urlPathEqualTo(path)).willReturn(aResponse().withHeader("Content-Type", contentType).withBody(body)));
    return URI.create(w.getHttpBaseUrl() + path);
  }

  @Test
  void readsOjsCitationMeta(WireMockRuntimeInfo w) throws IOException {
    URI page = serve(w, "/article/view/17", "text/html; charset=utf-8", fixture("ojs-article.html").getBytes(StandardCharsets.UTF_8));
    PageMeta meta = ArticlePages.read(http(), page);
    assertThat(meta.doi()).isEqualTo("10.9999/jie.2024.017");
    assertThat(meta.date()).isEqualTo(LocalDate.of(2024, 3, 7));
    assertThat(meta.language()).isEqualTo("en");
    assertThat(meta.authors()).containsExactly("Quill, Amara", "Fenwick, Tobias & Sons", "O'Neil, Rosa");
    assertThat(meta.issns()).containsExactly("1234-5679", "2049-3630"); // 1234-5678 has a wrong check digit
    assertThat(meta.journalTitle()).isEqualTo("Journal of Imaginary Entomology");
    assertThat(meta.pdfUrl()).isEqualTo(w.getHttpBaseUrl() + "/article/download/17/9");
    assertThat(meta.abstractHtml()).isEqualTo(
        "<p>We describe <i>Carabus imaginarius</i> sp. nov. & a relative.</p>");
    assertThat(meta.titleLanguage()).isNull();
    assertThat(meta.tdmReserved()).isFalse();
  }

  /** J-STAGE has no citation_abstract: the abstract is in {@code <meta name="abstract">}; its site description is no abstract. */
  @Test
  void abstractMetaRead(WireMockRuntimeInfo w) throws IOException {
    String head;
    try (var in = ArticlePagesTest.class.getResourceAsStream("/jstage/js-article-head.html")) {
      head = new String(in.readAllBytes(), StandardCharsets.UTF_8);
    }
    PageMeta meta = ArticlePages.read(http(), serve(w, "/article/jjsystent/30/1/30_1/_article", "text/html",
        head.getBytes(StandardCharsets.UTF_8)));
    assertThat(meta.abstractHtml()).startsWith("A made-up weevil from an imaginary valley is recorded");
    assertThat(meta.language()).isEqualTo("en");
    assertThat(meta.date()).isEqualTo(LocalDate.of(2024, 7, 15));
    assertThat(meta.doi()).isEqualTo("10.69343/jjsystent.30.1_1");
    // the generic site description is never the abstract
    PageMeta generic = ArticlePages.read(http(), serve(w, "/g", "text/html",
        "<html><head><meta name=\"description\" content=\"Access full-text academic articles\"></head></html>"
            .getBytes(StandardCharsets.UTF_8)));
    assertThat(generic.abstractHtml()).isNull();
    // citation_abstract and dc.description stay first
    PageMeta first = ArticlePages.read(http(), serve(w, "/f", "text/html",
        ("<html><head><meta name=\"abstract\" content=\"Last\"><meta name=\"citation_abstract\" content=\"First\">"
            + "</head></html>").getBytes(StandardCharsets.UTF_8)));
    assertThat(first.abstractHtml()).isEqualTo("First");
  }

  @Test
  void readsTdmReservationMeta(WireMockRuntimeInfo w) {
    String html = "<html><head><meta content=\"1\" name=\"TDM-Reservation\"><meta name='dc.title' content='x'></head></html>";
    URI page = serve(w, "/a", "text/html", html.getBytes(StandardCharsets.UTF_8));
    PoliteHttp http = spy(http());
    assertThat(ArticlePages.read(http, page).tdmReserved()).isTrue();
    verify(http).observeMeta(any(URI.class), contains("TDM-Reservation"));
    URI plain = serve(w, "/b", "text/html", "<html><head><meta name=\"tdm-reservation\" content=\"0\"></head></html>".getBytes(StandardCharsets.UTF_8));
    assertThat(ArticlePages.read(http(), plain).tdmReserved()).isFalse();
  }

  @Test
  void dublinCoreAndPrismFillWhatCitationLacks(WireMockRuntimeInfo w) {
    String html = """
        <html><head>
        <meta name="DC.identifier" content="https://doi.org/10.1234/ABC.5">
        <meta name="DC.Language" content="de">
        <meta name="dc.Date" content="2021-07">
        <meta name="DC.creator" content="Doe, Jane">
        <meta name="DC.creator" content="Roe, Rick">
        <meta name="prism.eissn" content="2049-3630">
        <meta name="prism.issn" content="2049-3630">
        <meta name="dcterms.abstract" content="Plain abstract">
        <meta name="dc.description" content="Description">
        <meta property="og:site_name" content="A Site">
        </head></html>""";
    PageMeta meta = ArticlePages.read(http(), serve(w, "/dc", "application/xhtml+xml", html.getBytes(StandardCharsets.UTF_8)));
    assertThat(meta.doi()).isEqualTo("10.1234/abc.5");
    assertThat(meta.date()).isEqualTo(LocalDate.of(2021, 7, 1));
    assertThat(meta.authors()).containsExactly("Doe, Jane", "Roe, Rick");
    assertThat(meta.issns()).containsExactly("2049-3630");
    assertThat(meta.abstractHtml()).isEqualTo("Description"); // dc.description before dcterms.abstract
    assertThat(meta.journalTitle()).isEqualTo("A Site");
    assertThat(meta.language()).isNull(); // dc.language is a site default on some platforms: not read
  }

  @Test
  void aDateWithoutMonthIsTooVagueAndADcIdentifierThatIsNoDoiIsNoDoi(WireMockRuntimeInfo w) {
    String html = "<html><head><meta name=\"citation_date\" content=\"2020\"><meta name=\"dc.identifier\" content=\"urn:nbn:de:1234\"></head></html>";
    PageMeta meta = ArticlePages.read(http(), serve(w, "/v", "text/html", html.getBytes(StandardCharsets.UTF_8)));
    assertThat(meta.date()).isNull();
    assertThat(meta.doi()).isNull();
  }

  @Test
  void readsTheDeclaredCharsetAndNeverThrowsOnBadBytes(WireMockRuntimeInfo w) {
    String html = "<html><head><meta http-equiv=\"Content-Type\" content=\"text/html; charset=iso-8859-1\">"
        + "<meta name=\"citation_author\" content=\"Müller, Hans\"></head></html>";
    URI latin = serve(w, "/l", "text/html", html.getBytes(Charset.forName("ISO-8859-1")));
    assertThat(ArticlePages.read(http(), latin).authors()).containsExactly("Müller, Hans");
    byte[] broken = "<html><head><meta name=\"citation_author\" content=\"Bad ÿþ\">".getBytes(StandardCharsets.ISO_8859_1);
    URI bad = serve(w, "/bad", "text/html; charset=utf-8", broken);
    assertThat(ArticlePages.read(http(), bad).authors()).hasSize(1);
  }

  @Test
  void onlyTheFirst512KbAreRead(WireMockRuntimeInfo w) {
    String pad = "<!-- " + "x".repeat(600 * 1024) + " -->";
    String html = "<html><head><meta name=\"citation_journal_title\" content=\"Early Journal\">" + pad
        + "<meta name=\"citation_doi\" content=\"10.1234/late\"></head></html>";
    PageMeta meta = ArticlePages.read(http(), serve(w, "/big", "text/html", html.getBytes(StandardCharsets.UTF_8)));
    assertThat(meta.journalTitle()).isEqualTo("Early Journal"); // before the cut: read
    assertThat(meta.doi()).isNull(); // after the cut: not read
  }

  @Test
  void aNonHtmlAnswerIsAnEmptyPageAndAnErrorStatusAProblem(WireMockRuntimeInfo w) {
    URI pdf = serve(w, "/p.pdf", "application/pdf", "<meta name=\"citation_doi\" content=\"10.1234/x\">".getBytes(StandardCharsets.UTF_8));
    PageMeta empty = ArticlePages.read(http(), pdf);
    assertThat(empty).isEqualTo(new PageMeta(null, null, null, null, null, null, null, null, List.of(), List.of(), null, false));
    stubFor(get(urlPathEqualTo("/gone")).willReturn(aResponse().withStatus(404)));
    URI gone = URI.create(w.getHttpBaseUrl() + "/gone");
    assertThatThrownBy(() -> ArticlePages.read(http(), gone)).isInstanceOf(HttpProblem.class);
  }

  @Test
  void aCrawlRefusalPropagates(WireMockRuntimeInfo w) {
    stubFor(get("/robots.txt").willReturn(ok("User-agent: *\nDisallow: /closed\n").withHeader("Content-Type", "text/plain")));
    stubFor(get(urlPathMatching("/closed.*")).willReturn(ok("<html><head></head></html>")));
    PoliteHttp http = new PoliteHttp(TestHttpClients.production(), Map.of(), PoliteHttp.userAgent(), Clock.systemUTC(),
        d -> { }, PoliteHttp.DEFAULT_MAX_RESPONSE_BYTES,
        new PublicHost(PublicHost.DNS, Set.of("127.0.0.1", "localhost")), TrustedAuthorities.NONE,
        new CrawlPolicy(new MemoryHosts(), Clock.systemUTC(), Duration.ZERO, Map.of()));
    URI page = URI.create("http://127.0.0.1:" + w.getHttpPort() + "/closed/article/1");
    assertThatThrownBy(() -> ArticlePages.read(http, page)).isInstanceOf(CrawlRefused.class)
        .extracting(e -> ((CrawlRefused) e).reason()).isEqualTo(CrawlRefused.Reason.ROBOTS);
    com.github.tomakehurst.wiremock.client.WireMock.verify(0, getRequestedFor(urlPathMatching("/closed.*")));
  }

  /** crawl_host in memory. */
  static class MemoryHosts implements CrawlHostMapper {
    final Map<String, CrawlHost> rows = new ConcurrentHashMap<>();

    @Override
    public @Nullable CrawlHost get(String hostKey) {
      return rows.get(hostKey);
    }

    @Override
    public int upsertRobots(String hostKey, int status, @Nullable String body, Instant fetched,
        @Nullable String contentSignal, boolean searchRefused) {
      CrawlHost old = rows.get(hostKey);
      rows.put(hostKey, new CrawlHost(hostKey, status, body, fetched, contentSignal,
          old == null ? null : old.tdmReservedAt(), searchRefused, fetched));
      return 1;
    }

    @Override
    public int markTdmReserved(String hostKey, Instant at) {
      CrawlHost old = rows.get(hostKey);
      rows.put(hostKey, old == null
          ? new CrawlHost(hostKey, null, null, null, null, at, false, at)
          : new CrawlHost(hostKey, old.robotsStatus(), old.robotsBody(), old.robotsFetchedAt(), old.contentSignal(), at,
              old.searchRefused(), at));
      return 1;
    }

    @Override
    public int pdfRefused(String hostKey, int max, Instant skipUntil) {
      CrawlHost old = rows.get(hostKey);
      int n = old == null ? 1 : old.pdfRefusals() + 1;
      Instant skip = old == null ? null : old.pdfSkipUntil();
      if (n >= max) {
        n = 0;
        skip = skipUntil;
      }
      Instant now = Instant.now();
      rows.put(hostKey, old == null
          ? new CrawlHost(hostKey, null, null, null, null, null, false, now, n, skip)
          : new CrawlHost(hostKey, old.robotsStatus(), old.robotsBody(), old.robotsFetchedAt(), old.contentSignal(),
              old.tdmReservedAt(), old.searchRefused(), now, n, skip));
      return 1;
    }

    @Override
    public int pdfAccepted(String hostKey) {
      CrawlHost old = rows.get(hostKey);
      if (old == null || old.pdfRefusals() == 0) return 0;
      rows.put(hostKey, new CrawlHost(hostKey, old.robotsStatus(), old.robotsBody(), old.robotsFetchedAt(),
          old.contentSignal(), old.tdmReservedAt(), old.searchRefused(), Instant.now(), 0, old.pdfSkipUntil()));
      return 1;
    }

    @Override
    public @Nullable Instant pdfSkipUntil(String hostKey) {
      CrawlHost old = rows.get(hostKey);
      return old == null ? null : old.pdfSkipUntil();
    }

    @Override
    public java.util.List<String> tdmReservedHosts() {
      return rows.values().stream().filter(h -> h.tdmReservedAt() != null).map(CrawlHost::hostKey).sorted().toList();
    }
  }

  @Test
  void aNonEnglishCitationTitleGivesTheTitleLanguage(WireMockRuntimeInfo w) {
    String html = "<html><head><meta name=\"citation_title\" xml:lang=\"zh\" content=\"测试标题\">"
        + "<meta name=\"citation_title\" xml:lang=\"en\" content=\"Test title\"></head></html>";
    PageMeta meta = ArticlePages.read(http(), serve(w, "/zh", "text/html", html.getBytes(StandardCharsets.UTF_8)));
    assertThat(meta.titleLanguage()).isEqualTo("zh");
    assertThat(meta.originalTitle()).isEqualTo("测试标题");
  }

  @Test
  void anOnlineDateAloneIsADateButNoPublicationDate(WireMockRuntimeInfo w) {
    String html = "<html><head><meta name=\"citation_online_date\" content=\"2026/03/04\"></head></html>";
    PageMeta meta = ArticlePages.read(http(), serve(w, "/online", "text/html", html.getBytes(StandardCharsets.UTF_8)));
    assertThat(meta.date()).isEqualTo(LocalDate.of(2026, 3, 4));
    assertThat(meta.publicationDate()).isNull();
  }

  @Test
  void aPublicationDateIsBothTheDateAndThePublicationDate(WireMockRuntimeInfo w) {
    String html = "<html><head><meta name=\"citation_online_date\" content=\"2026/03/04\">"
        + "<meta name=\"citation_publication_date\" content=\"2025/12/01\"></head></html>";
    PageMeta meta = ArticlePages.read(http(), serve(w, "/pub", "text/html", html.getBytes(StandardCharsets.UTF_8)));
    assertThat(meta.date()).isEqualTo(LocalDate.of(2025, 12, 1));
    assertThat(meta.publicationDate()).isEqualTo(LocalDate.of(2025, 12, 1));
  }
}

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
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.catalogueoflife.garrulus.indexer.TestHttpClients;
import org.catalogueoflife.garrulus.indexer.http.HttpProblem;
import org.catalogueoflife.garrulus.indexer.http.PoliteHttp;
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
    String html = "<html><head>" + pad + "<meta name=\"citation_doi\" content=\"10.1/late\"></head></html>";
    assertThat(ArticlePages.read(http(), serve(w, "/big", "text/html", html.getBytes(StandardCharsets.UTF_8))).doi()).isNull();
  }

  @Test
  void aNonHtmlAnswerIsAnEmptyPageAndAnErrorStatusAProblem(WireMockRuntimeInfo w) {
    URI pdf = serve(w, "/p.pdf", "application/pdf", "<meta name=\"citation_doi\" content=\"10.1/x\">".getBytes(StandardCharsets.UTF_8));
    PageMeta empty = ArticlePages.read(http(), pdf);
    assertThat(empty).isEqualTo(new PageMeta(null, null, null, null, null, null, null, List.of(), List.of(), null, false));
    stubFor(get(urlPathEqualTo("/gone")).willReturn(aResponse().withStatus(404)));
    URI gone = URI.create(w.getHttpBaseUrl() + "/gone");
    assertThatThrownBy(() -> ArticlePages.read(http(), gone)).isInstanceOf(HttpProblem.class);
  }

  @Test
  void aNonEnglishCitationTitleGivesTheTitleLanguage(WireMockRuntimeInfo w) {
    String html = "<html><head><meta name=\"citation_title\" xml:lang=\"zh\" content=\"测试标题\">"
        + "<meta name=\"citation_title\" xml:lang=\"en\" content=\"Test title\"></head></html>";
    PageMeta meta = ArticlePages.read(http(), serve(w, "/zh", "text/html", html.getBytes(StandardCharsets.UTF_8)));
    assertThat(meta.titleLanguage()).isEqualTo("zh");
    assertThat(meta.originalTitle()).isEqualTo("测试标题");
  }
}

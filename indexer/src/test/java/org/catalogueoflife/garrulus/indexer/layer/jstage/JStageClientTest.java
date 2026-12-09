package org.catalogueoflife.garrulus.indexer.layer.jstage;

import static com.github.tomakehurst.wiremock.client.WireMock.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.github.tomakehurst.wiremock.junit5.WireMockRuntimeInfo;
import com.github.tomakehurst.wiremock.junit5.WireMockTest;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.util.Map;
import org.catalogueoflife.garrulus.indexer.TestHttpClients;
import org.catalogueoflife.garrulus.indexer.http.HttpProblem;
import org.catalogueoflife.garrulus.indexer.http.PoliteHttp;
import org.catalogueoflife.garrulus.indexer.layer.jstage.JStageClient.JStageEntry;
import org.catalogueoflife.garrulus.indexer.layer.jstage.JStageClient.JStagePage;
import org.junit.jupiter.api.Test;

@WireMockTest
class JStageClientTest {

  static String fixture(String name) throws IOException {
    try (var in = JStageClientTest.class.getResourceAsStream("/jstage/" + name)) {
      return new String(in.readAllBytes(), StandardCharsets.UTF_8);
    }
  }

  private static JStageClient client(WireMockRuntimeInfo w) {
    PoliteHttp http = new PoliteHttp(TestHttpClients.production(), Map.of("localhost", Duration.ZERO),
        PoliteHttp.userAgent(), Clock.systemUTC(), d -> { });
    return new JStageClient(http, w.getHttpBaseUrl());
  }

  private static void serve(String body) {
    stubFor(get(urlPathEqualTo("/searchapi/do")).willReturn(aResponse().withHeader("Content-Type", "application/xml")
        .withBody(body)));
  }

  @Test
  void entriesParsed(WireMockRuntimeInfo w) throws IOException {
    serve(fixture("js-entries.xml"));
    JStagePage page = client(w).search("jjsystent", 2024, 1, 100);

    verify(1, getRequestedFor(urlPathEqualTo("/searchapi/do")).withQueryParam("service", equalTo("3"))
        .withQueryParam("cdjournal", equalTo("jjsystent")).withQueryParam("pubyearfrom", equalTo("2024"))
        .withQueryParam("start", equalTo("1")).withQueryParam("count", equalTo("100")));
    assertThat(page.total()).isEqualTo(3);
    assertThat(page.entries()).hasSize(3);

    JStageEntry e = page.entries().getFirst();
    assertThat(e.titleEn()).isEqualTo("A New Record of Carponinus castaneus Notsu, 2013 (Coleoptera: Curculionidae) "
        + "from Miyazaki Pref., Southwest Japan");
    assertThat(e.titleJa()).isNull(); // an empty <ja/> is no title
    assertThat(e.link()).isEqualTo("https://www.jstage.jst.go.jp/article/jjsystent/30/1/30_1/_article");
    assertThat(e.doi()).isEqualTo("10.69343/jjsystent.30.1_1");
    assertThat(e.volume()).isEqualTo("30");
    assertThat(e.number()).isEqualTo("1");
    assertThat(e.startingPage()).isEqualTo("1");
    assertThat(e.endingPage()).isEqualTo("3");
    assertThat(e.pubYear()).isEqualTo("2024");
    assertThat(e.authors()).containsExactly("Yutaka NOTSU");
    assertThat(e.cdjournal()).isEqualTo("jjsystent");

    // both titles; authors English first
    JStageEntry both = page.entries().get(1);
    assertThat(both.titleEn()).startsWith("Reallocation of Teinostoma");
    assertThat(both.titleJa()).isEqualTo("Teinostoma (Calceolata) pusillum の所属変更");
    assertThat(both.authors()).containsExactly("Yasunori Kano", "Tomoki Kase");
    assertThat(both.number()).isEqualTo("1");

    // a Japanese-only article: its authors are the Japanese ones, the English link is still given
    JStageEntry ja = page.entries().get(2);
    assertThat(ja.titleEn()).isNull();
    assertThat(ja.titleJa()).isEqualTo("土壌小型節足動物の抽出装置について");
    assertThat(ja.authors()).containsExactly("新島 渓子");
    assertThat(ja.link()).isEqualTo("https://www.jstage.jst.go.jp/article/edaphologia/78/0/78_10/_article");
  }

  @Test
  void pubYearFromIsLeftOutWhenZero(WireMockRuntimeInfo w) throws IOException {
    serve(fixture("js-entries.xml"));
    client(w).search("venus", 0, 101, 1);
    verify(1, getRequestedFor(urlPathEqualTo("/searchapi/do")).withQueryParam("start", equalTo("101"))
        .withQueryParam("count", equalTo("1")).withQueryParam("pubyearfrom", absent()));
  }

  @Test
  void otherErrorStatusIsAnOrdinaryFailure(WireMockRuntimeInfo w) {
    serve("<feed xmlns=\"http://www.w3.org/2005/Atom\"><result><status>ERR_014</status>"
        + "<message>invalid parameter</message></result></feed>");
    assertThatThrownBy(() -> client(w).search("bnmnsa", 2024, 1, 100))
        .isNotInstanceOf(HttpProblem.class).isInstanceOf(IllegalStateException.class)
        .hasMessageContaining("ERR_014").hasMessageContaining("invalid parameter");
  }

  @Test
  void errorAnswerIsAProblemNotAnEmptyPage(WireMockRuntimeInfo w) throws IOException {
    serve(fixture("js-err001.xml")); // HTTP 200 with <status>ERR_001</status> and an empty entry
    assertThatThrownBy(() -> client(w).search("bnmnsa", 2024, 1, 100))
        .isInstanceOfSatisfying(HttpProblem.class, p -> {
          assertThat(p.retryable()).isFalse();
          assertThat(p.getMessage()).contains("J-STAGE answered ERR_001").contains("bnmnsa");
        })
        .isInstanceOf(JStageClient.JStageError.class);
  }

  @Test
  void warningStatusStillHasItsEntries(WireMockRuntimeInfo w) throws IOException {
    serve(fixture("js-entries.xml").replace("<status>0</status>", "<status>WARN_002</status>"));
    assertThat(client(w).search("jjsystent", 2024, 1, 100).entries()).hasSize(3);
  }

  @Test
  void doctypeRefused(WireMockRuntimeInfo w) {
    stubFor(get(urlPathEqualTo("/evil")).willReturn(aResponse().withBody("secret")));
    serve("<?xml version=\"1.0\"?><!DOCTYPE feed [<!ENTITY e SYSTEM \"" + w.getHttpBaseUrl() + "/evil\">]>"
        + "<feed xmlns=\"http://www.w3.org/2005/Atom\"><result><status>0</status></result><entry><title>&e;</title>"
        + "</entry></feed>");
    assertThatThrownBy(() -> client(w).search("venus", 2024, 1, 100)).isInstanceOfSatisfying(HttpProblem.class, p -> {
      assertThat(p.retryable()).isFalse();
      assertThat(p.getMessage()).contains("Unreadable");
    });
    verify(0, getRequestedFor(urlPathEqualTo("/evil")));
  }

  @Test
  void anAnswerWithoutAStatusIsUnreadable(WireMockRuntimeInfo w) {
    serve("<feed xmlns=\"http://www.w3.org/2005/Atom\"><entry><title>x</title></entry></feed>");
    assertThatThrownBy(() -> client(w).search("venus", 2024, 1, 100)).isInstanceOfSatisfying(HttpProblem.class,
        p -> assertThat(p.retryable()).isFalse());
  }

  @Test
  void serverErrorsAndThrottlingAreRetryable(WireMockRuntimeInfo w) {
    stubFor(get(urlPathEqualTo("/searchapi/do")).willReturn(aResponse().withStatus(503)));
    assertThatThrownBy(() -> client(w).search("venus", 2024, 1, 100))
        .isInstanceOfSatisfying(HttpProblem.class, p -> assertThat(p.retryable()).isTrue());
    stubFor(get(urlPathEqualTo("/searchapi/do")).willReturn(aResponse().withStatus(429)));
    assertThatThrownBy(() -> client(w).search("venus", 2024, 1, 100))
        .isInstanceOfSatisfying(HttpProblem.class, p -> assertThat(p.retryable()).isTrue());
  }

  @Test
  void journalCodeIsLowerCaseLettersAndDigits(WireMockRuntimeInfo w) {
    assertThat(JStageClient.validCdjournal("venus")).isTrue();
    assertThat(JStageClient.validCdjournal("jjsystent")).isTrue();
    assertThat(JStageClient.validCdjournal("bnmnszool2")).isTrue();
    for (String bad : new String[] {null, "", "Venus", "ve nus", "venus&service=2", "a/b", "ve-nus", "../x"}) {
      assertThat(JStageClient.validCdjournal(bad)).as(String.valueOf(bad)).isFalse();
    }
    assertThatThrownBy(() -> client(w).search("venus&x=1", 2024, 1, 100)).isInstanceOf(IllegalArgumentException.class);
    verify(0, getRequestedFor(anyUrl()));
  }
}

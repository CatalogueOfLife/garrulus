package org.catalogueoflife.garrulus.indexer.layer.oai;

import static com.github.tomakehurst.wiremock.client.WireMock.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.github.tomakehurst.wiremock.junit5.WireMockRuntimeInfo;
import com.github.tomakehurst.wiremock.junit5.WireMockTest;
import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.util.Map;
import org.catalogueoflife.garrulus.indexer.TestHttpClients;
import org.catalogueoflife.garrulus.indexer.http.PoliteHttp;
import org.junit.jupiter.api.Test;

@WireMockTest
public class OaiPmhClientTest {

  public static String fixture(String name) throws IOException {
    try (var in = OaiPmhClientTest.class.getResourceAsStream("/oai/" + name)) {
      return new String(in.readAllBytes(), StandardCharsets.UTF_8);
    }
  }

  static OaiPmhClient client() {
    PoliteHttp http = new PoliteHttp(TestHttpClients.production(), Map.of("localhost", Duration.ZERO),
        PoliteHttp.userAgent(), Clock.systemUTC(), d -> { });
    return new OaiPmhClient(http);
  }

  private static com.github.tomakehurst.wiremock.client.ResponseDefinitionBuilder xml(String body) {
    return aResponse().withHeader("Content-Type", "text/xml").withBody(body);
  }

  @Test
  void followsResumptionToken(WireMockRuntimeInfo w) throws IOException {
    URI base = URI.create(w.getHttpBaseUrl() + "/oai");
    stubFor(get(urlPathEqualTo("/oai")).withQueryParam("metadataPrefix", equalTo("oai_dc"))
        .willReturn(xml(fixture("pensoft-listrecords-oai_dc.xml"))));
    stubFor(get(urlPathEqualTo("/oai")).withQueryParam("resumptionToken", equalTo("tok-2"))
        .willReturn(xml(fixture("deleted-record.xml"))));

    OaiPmhClient.OaiPage first = client().listRecords(base, "oai_dc", "bdj", LocalDate.of(2026, 11, 1),
        LocalDate.of(2026, 11, 18), null);
    verify(1, getRequestedFor(urlPathEqualTo("/oai")).withQueryParam("verb", equalTo("ListRecords"))
        .withQueryParam("set", equalTo("bdj")).withQueryParam("from", equalTo("2026-11-01"))
        .withQueryParam("until", equalTo("2026-11-18")).withHeader("User-Agent", containing("Garrulus/")));
    assertThat(first.records()).hasSize(3);
    assertThat(first.records().getFirst().identifier()).isEqualTo("10.3897/BDJ.14.e211502");
    assertThat(first.records().getFirst().sets()).containsExactly("bdj");
    assertThat(first.records().getFirst().datestamp()).hasToString("2026-11-02T00:00:00Z");
    assertThat(first.token()).startsWith("cGFnZT0x");

    // a continuation sends the token alone
    OaiPmhClient.OaiPage second = client().listRecords(base, "oai_dc", "bdj", LocalDate.of(2026, 11, 1), null, "tok-2");
    verify(1, getRequestedFor(urlPathEqualTo("/oai")).withQueryParam("resumptionToken", equalTo("tok-2"))
        .withoutQueryParam("metadataPrefix").withoutQueryParam("from"));
    assertThat(second.records()).hasSize(1);
    assertThat(second.records().getFirst().deleted()).isTrue();
    assertThat(second.records().getFirst().metadata()).isNull();
    assertThat(second.token()).isNull();
  }

  @Test
  void badResumptionTokenThrowsTyped(WireMockRuntimeInfo w) throws IOException {
    stubFor(get(urlPathEqualTo("/oai")).willReturn(xml(fixture("bad-resumption-token.xml"))));
    assertThatThrownBy(() -> client().listRecords(URI.create(w.getHttpBaseUrl() + "/oai"), "oai_dc", null, null, null,
        "old")).isInstanceOf(OaiPmhClient.BadResumptionTokenException.class).hasMessageContaining("expired");
  }

  @Test
  void noRecordsMatchIsAnEmptyPage(WireMockRuntimeInfo w) {
    stubFor(get(urlPathEqualTo("/oai")).willReturn(xml("<OAI-PMH xmlns=\"http://www.openarchives.org/OAI/2.0/\">"
        + "<error code=\"noRecordsMatch\"/></OAI-PMH>")));
    OaiPmhClient.OaiPage p = client().listRecords(URI.create(w.getHttpBaseUrl() + "/oai"), "oai_dc", null, null, null,
        null);
    assertThat(p.records()).isEmpty();
    assertThat(p.token()).isNull();
  }

  @Test
  void identifyParses(WireMockRuntimeInfo w) throws IOException {
    stubFor(get(urlPathEqualTo("/oai")).withQueryParam("verb", equalTo("Identify"))
        .willReturn(xml(fixture("identify.xml"))));
    OaiPmhClient.Identify id = client().identify(URI.create(w.getHttpBaseUrl() + "/oai"));
    assertThat(id.repositoryName()).isEqualTo("ARPHA OAI-PMH Endpoint");
    assertThat(id.granularity()).isEqualTo("YYYY-MM-DD");
    assertThat(id.earliestDatestamp()).isEqualTo("1924-01-01");
    assertThat(id.baseUrl()).isEqualTo("https://zookeys.pensoft.net/oai.php");
  }

  @Test
  void listSetsFollowsToken(WireMockRuntimeInfo w) {
    stubFor(get(urlPathEqualTo("/oai")).withQueryParam("verb", equalTo("ListSets"))
        .withQueryParam("resumptionToken", absent()).willReturn(xml("<OAI-PMH xmlns=\"http://www.openarchives.org/OAI/2.0/\">"
            + "<ListSets><set><setSpec>a</setSpec></set><resumptionToken>t</resumptionToken></ListSets></OAI-PMH>")));
    stubFor(get(urlPathEqualTo("/oai")).withQueryParam("resumptionToken", equalTo("t"))
        .willReturn(xml("<OAI-PMH xmlns=\"http://www.openarchives.org/OAI/2.0/\"><ListSets><set><setSpec>b</setSpec>"
            + "</set><resumptionToken/></ListSets></OAI-PMH>")));
    assertThat(client().listSets(URI.create(w.getHttpBaseUrl() + "/oai"))).containsExactly("a", "b");
  }

  @Test
  @org.junit.jupiter.api.Timeout(20)
  void listSetsStopsAtATokenItHasSeen(WireMockRuntimeInfo w) {
    stubFor(get(urlPathEqualTo("/oai")).withQueryParam("verb", equalTo("ListSets"))
        .willReturn(xml("<OAI-PMH xmlns=\"http://www.openarchives.org/OAI/2.0/\"><ListSets><set><setSpec>a</setSpec>"
            + "</set><resumptionToken>t</resumptionToken></ListSets></OAI-PMH>")));
    assertThat(client().listSets(URI.create(w.getHttpBaseUrl() + "/oai"))).containsOnly("a");
    verify(2, getRequestedFor(urlPathEqualTo("/oai")));
  }

  @Test
  void doctypeIsRejectedWithoutFetchingTheEntity(WireMockRuntimeInfo w) {
    stubFor(get(urlPathEqualTo("/evil")).willReturn(aResponse().withBody("secret")));
    stubFor(get(urlPathEqualTo("/oai")).willReturn(xml("<?xml version=\"1.0\"?><!DOCTYPE x [<!ENTITY e SYSTEM \""
        + w.getHttpBaseUrl() + "/evil\">]><OAI-PMH xmlns=\"http://www.openarchives.org/OAI/2.0/\"><ListRecords>"
        + "<record><header><identifier>&e;</identifier></header></record></ListRecords></OAI-PMH>")));
    assertThatThrownBy(() -> client().listRecords(URI.create(w.getHttpBaseUrl() + "/oai"), "oai_dc", null, null, null,
        null)).isInstanceOf(org.catalogueoflife.garrulus.indexer.http.HttpProblem.class)
        .hasMessageContaining("Unreadable");
    verify(0, getRequestedFor(urlPathEqualTo("/evil")));
  }

  /** A JATS page (Journal of Threatened Taxa) with 173,000 escaped markup characters broke JDK 25's entity limits. */
  @Test
  void moreThanAHundredThousandEscapedCharactersAreRead(WireMockRuntimeInfo w) throws IOException {
    stubFor(get(urlPathEqualTo("/oai")).willReturn(xml("<OAI-PMH xmlns=\"http://www.openarchives.org/OAI/2.0/\">"
        + "<ListRecords><record><header><identifier>r1</identifier></header><metadata><article><body><p>"
        + "&lt;italic&gt;Aus&lt;/italic&gt; &amp; ".repeat(25_000) + "</p></body></article></metadata></record>"
        + "</ListRecords></OAI-PMH>")));
    OaiPmhClient.OaiPage p = client().listRecords(URI.create(w.getHttpBaseUrl() + "/oai"), "jats", null, null, null,
        null);
    assertThat(p.records()).hasSize(1);
    assertThat(p.records().getFirst().metadata().getTextContent()).startsWith("<italic>Aus</italic> & ");
  }

  @Test
  void illegalXmlCharactersAreStrippedAndTheResponseRead(WireMockRuntimeInfo w) throws IOException {
    String body = fixture("magnolia-listrecords-oai_dc.xml").replace("New genera and", "New\u0001 genera\u000b and")
        .replace("Thailand</dc:title>", "Thailand&#2;</dc:title>");
    assertThat(body).contains("\u0001");
    stubFor(get(urlPathEqualTo("/oai")).willReturn(xml(body)));
    OaiPmhClient.OaiPage p = client().listRecords(URI.create(w.getHttpBaseUrl() + "/oai"), "oai_dc", null, null, null,
        null);
    assertThat(p.records()).hasSize(3);
  }

  /** Q'EUÑA's OJS (revistas.unsaac.edu.pe) prints a PHP notice before the declaration on every page with records. */
  @Test
  void textAroundTheDocumentIsCutAndTheResponseRead(WireMockRuntimeInfo w) throws IOException {
    String notice = "<br />\n<b>Notice</b>:  Only variables should be assigned by reference in "
        + "<b>/var/www/ojs/classes/oai/ojs/OAIDAO.inc.php</b> on line <b>148</b><br />\n";
    stubFor(get(urlPathEqualTo("/oai")).willReturn(xml(notice + fixture("magnolia-listrecords-oai_dc.xml")
        + "\n<b>Warning</b>: something else<br />\n")));
    OaiPmhClient.OaiPage p = client().listRecords(URI.create(w.getHttpBaseUrl() + "/oai"), "oai_dc", null, null, null,
        null);
    assertThat(p.records()).hasSize(3);
  }

  @Test
  void aNoticeWithoutDeclarationIsCutAtTheRootElement() throws Exception {
    org.w3c.dom.Document d = OaiPmhClient.parse(("<b>Notice</b>: x<br />\n<OAI-PMH xmlns=\"http://www.openarchives.org"
        + "/OAI/2.0/\"><ListRecords/></OAI-PMH>").getBytes(StandardCharsets.UTF_8));
    assertThat(d.getDocumentElement().getLocalName()).isEqualTo("OAI-PMH");
  }

  @Test
  void aDocumentThatStaysBrokenIsStillUnreadable(WireMockRuntimeInfo w) {
    stubFor(get(urlPathEqualTo("/oai")).willReturn(xml("<b>Notice</b>: x<br />\n<OAI-PMH xmlns=\""
        + "http://www.openarchives.org/OAI/2.0/\"><ListRecords><record></ListRecords></OAI-PMH>")));
    assertThatThrownBy(() -> client().listRecords(URI.create(w.getHttpBaseUrl() + "/oai"), "oai_dc", null, null, null,
        null)).isInstanceOf(org.catalogueoflife.garrulus.indexer.http.HttpProblem.class)
        .hasMessageContaining("Unreadable");
  }

  @Test
  void oaiSpacingLeavesThePensoftContentLimiterAlone() {
    PoliteHttp http = new PoliteHttp(TestHttpClients.production(), PoliteHttp.defaultIntervals(),
        PoliteHttp.userAgent(), Clock.systemUTC(), d -> { });
    OaiLayer layer = new OaiLayer(http, null, null, new org.springframework.mock.env.MockEnvironment(), Clock.systemUTC());
    layer.polite(URI.create("https://zookeys.pensoft.net/oai.php"));
    assertThat(http.intervalFor("zookeys.pensoft.net")).isEqualTo(Duration.ofSeconds(1));
    assertThat(http.intervalFor(OaiPmhClient.CHANNEL, "zookeys.pensoft.net")).isEqualTo(OaiLayer.ROUTE_INTERVAL);
  }
}

package org.catalogueoflife.garrulus.indexer.content.pdf;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.github.tomakehurst.wiremock.WireMockServer;
import com.github.tomakehurst.wiremock.client.WireMock;
import com.github.tomakehurst.wiremock.core.WireMockConfiguration;
import java.net.URI;
import java.time.Clock;
import java.time.Duration;
import java.util.List;
import java.util.Set;
import org.catalogueoflife.garrulus.indexer.http.HttpProblem;
import org.catalogueoflife.garrulus.indexer.service.Service;
import org.catalogueoflife.garrulus.indexer.service.ServiceDown;
import org.catalogueoflife.garrulus.indexer.service.ServiceListener;
import org.catalogueoflife.garrulus.indexer.service.ServiceRegister;
import org.junit.jupiter.api.Test;

class GrobidPdfClientTest {

  @Test
  void versionFromJsonOrPlainText() {
    assertThat(GrobidPdfClient.parseVersion("{\"version\":\"0.8.2\",\"revision\":\"e13aa19\"}")).isEqualTo("0.8.2");
    assertThat(GrobidPdfClient.parseVersion("0.7.3\n")).isEqualTo("0.7.3");
    assertThat(GrobidPdfClient.parseVersion("{\"revision\":\"x\"}")).isNull();
    assertThat(GrobidPdfClient.parseVersion("<html>Not found</html>")).isNull();
    assertThat(GrobidPdfClient.parseVersion("  ")).isNull();
  }

  @Test
  void versionIsAFileNamePart() {
    assertThat(PdfStore.safeVersion("0.8.2")).isEqualTo("0.8.2");
    assertThat(PdfStore.safeVersion("0.8.2/../x y")).isEqualTo("0.8.2_.._x_y");
    assertThat(PdfStore.safeVersion("..")).isEqualTo("v..");
  }

  @Test
  void aServerErrorOrAnInterruptOnItsVersionIsRetryable() {
    com.github.tomakehurst.wiremock.WireMockServer server =
        new com.github.tomakehurst.wiremock.WireMockServer(com.github.tomakehurst.wiremock.core.WireMockConfiguration
            .options().dynamicPort());
    server.start();
    try {
      String base = "http://localhost:" + server.port();
      for (int status : new int[] {500, 502, 503}) {
        server.stubFor(com.github.tomakehurst.wiremock.client.WireMock.get("/api/version")
            .willReturn(com.github.tomakehurst.wiremock.client.WireMock.aResponse().withStatus(status)));
        org.catalogueoflife.garrulus.indexer.http.HttpProblem e = org.junit.jupiter.api.Assertions.assertThrows(
            org.catalogueoflife.garrulus.indexer.http.HttpProblem.class, () -> new GrobidPdfClient(base).version());
        assertThat(e.retryable()).as("HTTP " + status).isTrue();
      }
      for (int status : new int[] {400, 401, 404}) {
        server.stubFor(com.github.tomakehurst.wiremock.client.WireMock.get("/api/version")
            .willReturn(com.github.tomakehurst.wiremock.client.WireMock.aResponse().withStatus(status)));
        org.catalogueoflife.garrulus.indexer.http.HttpProblem e = org.junit.jupiter.api.Assertions.assertThrows(
            org.catalogueoflife.garrulus.indexer.http.HttpProblem.class, () -> new GrobidPdfClient(base).version());
        assertThat(e.retryable()).as("HTTP " + status).isFalse();
      }
      server.stubFor(com.github.tomakehurst.wiremock.client.WireMock.get("/api/version")
          .willReturn(com.github.tomakehurst.wiremock.client.WireMock.ok("<html>Welcome</html>")));
      org.catalogueoflife.garrulus.indexer.http.HttpProblem html = org.junit.jupiter.api.Assertions.assertThrows(
          org.catalogueoflife.garrulus.indexer.http.HttpProblem.class, () -> new GrobidPdfClient(base).version());
      assertThat(html.retryable()).isFalse();

      Thread.currentThread().interrupt();
      try {
        org.catalogueoflife.garrulus.indexer.http.HttpProblem e = org.junit.jupiter.api.Assertions.assertThrows(
            org.catalogueoflife.garrulus.indexer.http.HttpProblem.class, () -> new GrobidPdfClient(base).version());
        assertThat(e.retryable()).isTrue();
        assertThat(Thread.currentThread().isInterrupted()).isTrue(); // the flag is kept for the caller
      } finally {
        Thread.interrupted();
      }
    } finally {
      server.stop();
    }
  }

  /** The PDF is sent from its own array between the form's parts, with a known length (never chunked). */
  @Test
  void thePdfIsSentAsOneFormFieldOfKnownLength() {
    WireMockServer server = new WireMockServer(WireMockConfiguration.options().dynamicPort());
    server.start();
    try {
      server.stubFor(WireMock.post("/api/processFulltextDocument").willReturn(WireMock.ok("<TEI/>")));
      byte[] pdf = new byte[100_000];
      new java.util.Random(1).nextBytes(pdf);
      new GrobidPdfClient("http://localhost:" + server.port()).processFulltext(pdf);

      var requests = server.findAll(WireMock.postRequestedFor(WireMock.urlEqualTo("/api/processFulltextDocument")));
      assertThat(requests).hasSize(1);
      var r = requests.getFirst();
      assertThat(r.getHeader("Content-Length")).isEqualTo(String.valueOf(r.getBody().length));
      assertThat(r.containsHeader("Transfer-Encoding")).isFalse();
      assertThat(r.getPart("input").getBody().asBytes()).isEqualTo(pdf);
      assertThat(r.getPart("consolidateHeader").getBody().asString()).isEqualTo("0");
      assertThat(r.getPart("consolidateCitations").getBody().asString()).isEqualTo("0");
    } finally {
      server.stop();
    }
  }

  @Test
  void aRefusedConversionForgetsTheCachedVersionButATimeoutOnOnePdfDoesNot() {
    com.github.tomakehurst.wiremock.WireMockServer server =
        new com.github.tomakehurst.wiremock.WireMockServer(com.github.tomakehurst.wiremock.core.WireMockConfiguration
            .options().dynamicPort());
    server.start();
    try {
      server.stubFor(com.github.tomakehurst.wiremock.client.WireMock.get("/api/version")
          .willReturn(com.github.tomakehurst.wiremock.client.WireMock.ok("0.8.2")));
      server.stubFor(com.github.tomakehurst.wiremock.client.WireMock.post("/api/processFulltextDocument")
          .willReturn(com.github.tomakehurst.wiremock.client.WireMock.aResponse().withStatus(503)));
      GrobidPdfClient c = new GrobidPdfClient("http://localhost:" + server.port());
      assertThat(c.version()).isEqualTo("0.8.2");
      assertThat(c.version()).isEqualTo("0.8.2"); // cached
      server.verify(1, com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor(
          com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo("/api/version")));

      // a busy GROBID: the next version() asks again
      org.junit.jupiter.api.Assertions.assertThrows(org.catalogueoflife.garrulus.indexer.http.HttpProblem.class,
          () -> c.processFulltext(new byte[] {1}));
      assertThat(c.version()).isEqualTo("0.8.2");
      server.verify(2, com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor(
          com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo("/api/version")));

      // one PDF GROBID cannot finish says nothing of GROBID: the version stays cached
      server.stubFor(com.github.tomakehurst.wiremock.client.WireMock.post("/api/processFulltextDocument")
          .willReturn(com.github.tomakehurst.wiremock.client.WireMock.aResponse().withStatus(500)));
      org.junit.jupiter.api.Assertions.assertThrows(org.catalogueoflife.garrulus.indexer.http.HttpProblem.class,
          () -> c.processFulltext(new byte[] {1}));
      assertThat(c.version()).isEqualTo("0.8.2");
      server.verify(2, com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor(
          com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo("/api/version")));

      // connection refused: also forgotten
      GrobidPdfClient dead = new GrobidPdfClient("http://localhost:" + server.port());
      assertThat(dead.version()).isEqualTo("0.8.2");
      server.stop();
      org.junit.jupiter.api.Assertions.assertThrows(org.catalogueoflife.garrulus.indexer.http.HttpProblem.class,
          () -> dead.processFulltext(new byte[] {1}));
      org.junit.jupiter.api.Assertions.assertThrows(org.catalogueoflife.garrulus.indexer.http.HttpProblem.class,
          dead::version); // asked again, and nobody answers
    } finally {
      server.stop();
    }
  }

  @Test
  void aTimeoutOnOnePdfIsNoOutageButAnInterruptAndADownGrobidAre() {
    com.github.tomakehurst.wiremock.WireMockServer server =
        new com.github.tomakehurst.wiremock.WireMockServer(com.github.tomakehurst.wiremock.core.WireMockConfiguration
            .options().dynamicPort());
    server.start();
    try {
      String base = "http://localhost:" + server.port();
      GrobidPdfClient client = new GrobidPdfClient(base, java.time.Duration.ofMillis(300));
      byte[] pdf = PdfStoreTest.pdf("grobid-client");
      // GROBID took the PDF but does not finish in time: that PDF cannot be read (not an outage)
      server.stubFor(com.github.tomakehurst.wiremock.client.WireMock.post("/api/processFulltextDocument")
          .willReturn(com.github.tomakehurst.wiremock.client.WireMock.ok("<TEI/>").withFixedDelay(3000)));
      org.catalogueoflife.garrulus.indexer.http.HttpProblem slow = org.junit.jupiter.api.Assertions.assertThrows(
          org.catalogueoflife.garrulus.indexer.http.HttpProblem.class, () -> client.processFulltext(pdf));
      assertThat(slow.retryable()).isFalse();
      assertThat(GrobidPdfClient.timedOut(slow)).isTrue();
      // busy: an outage
      server.stubFor(com.github.tomakehurst.wiremock.client.WireMock.post("/api/processFulltextDocument")
          .willReturn(com.github.tomakehurst.wiremock.client.WireMock.aResponse().withStatus(503)));
      assertThat(org.junit.jupiter.api.Assertions.assertThrows(
          org.catalogueoflife.garrulus.indexer.http.HttpProblem.class, () -> client.processFulltext(pdf)).retryable())
          .isTrue();
      // an interrupt says nothing about the PDF: an outage, the flag kept
      Thread.currentThread().interrupt();
      try {
        org.catalogueoflife.garrulus.indexer.http.HttpProblem e = org.junit.jupiter.api.Assertions.assertThrows(
            org.catalogueoflife.garrulus.indexer.http.HttpProblem.class, () -> client.processFulltext(pdf));
        assertThat(e.retryable()).isTrue();
        assertThat(Thread.currentThread().isInterrupted()).isTrue();
      } finally {
        Thread.interrupted();
      }
    } finally {
      server.stop();
    }
    // nobody listening: an outage
    GrobidPdfClient gone = new GrobidPdfClient("http://127.0.0.1:9", java.time.Duration.ofMillis(300));
    assertThat(org.junit.jupiter.api.Assertions.assertThrows(org.catalogueoflife.garrulus.indexer.http.HttpProblem.class,
        () -> gone.processFulltext(PdfStoreTest.pdf("gone"))).retryable()).isTrue();
  }
  /** A register holding GROBID at {@code base}: 3 failures in a row hold it down for 10 minutes. */
  static ServiceRegister register(String base) {
    URI b = URI.create(base);
    return new ServiceRegister(List.of(new Service("GROBID", "GROBID (local)", b, Set.of(Service.authority(b)),
        URI.create(base + "/api/isalive"), Duration.ofMinutes(10), false)), 3, true, Clock.systemUTC(),
        ServiceListener.NONE);
  }

  @Test
  void grobidRefusingConnectionsIsHeldDown() {
    String base = "http://127.0.0.1:9"; // nobody listening
    ServiceRegister register = register(base);
    GrobidPdfClient client = new GrobidPdfClient(base, Duration.ofMillis(300), register);
    for (int i = 0; i < 3; i++) {
      HttpProblem e = assertThrows(HttpProblem.class, client::version);
      assertThat(e).isNotInstanceOf(ServiceDown.class);
      assertThat(e.retryable()).isTrue();
    }
    assertThat(register.state("GROBID").state()).isEqualTo("DOWN");
    ServiceDown down = assertThrows(ServiceDown.class, client::version);
    assertThat(down.serviceId()).isEqualTo("GROBID");
    assertThat(down.retryable()).isTrue();
    assertThrows(ServiceDown.class, () -> client.processFulltext(new byte[] {1})); // the conversion fails fast too
  }

  @Test
  void aPdfPastTheGrobidTimeoutIsNoFailure() {
    WireMockServer server = new WireMockServer(WireMockConfiguration.options().dynamicPort());
    server.start();
    try {
      String base = "http://localhost:" + server.port();
      ServiceRegister register = register(base);
      GrobidPdfClient client = new GrobidPdfClient(base, Duration.ofMillis(300), register);
      server.stubFor(WireMock.post("/api/processFulltextDocument").willReturn(WireMock.ok("<TEI/>")
          .withFixedDelay(3000)));
      // GROBID took the PDF and is still at it: the PDF is the problem, GROBID answers
      for (int i = 0; i < 4; i++) {
        HttpProblem slow = assertThrows(HttpProblem.class, () -> client.processFulltext(new byte[] {1}));
        assertThat(GrobidPdfClient.timedOut(slow)).isTrue();
      }
      assertThat(register.state("GROBID").state()).isEqualTo("UP");
    } finally {
      server.stop();
    }
  }

  @Test
  void grobid503CountsAFailure() {
    WireMockServer server = new WireMockServer(WireMockConfiguration.options().dynamicPort());
    server.start();
    try {
      String base = "http://localhost:" + server.port();
      ServiceRegister register = register(base);
      GrobidPdfClient client = new GrobidPdfClient(base, Duration.ofSeconds(5), register);
      // a 500 (a PDF GROBID cannot read) and a 4xx on its version are answers
      server.stubFor(WireMock.post("/api/processFulltextDocument").willReturn(WireMock.aResponse().withStatus(500)));
      server.stubFor(WireMock.get("/api/version").willReturn(WireMock.aResponse().withStatus(404)));
      assertThat(assertThrows(HttpProblem.class, () -> client.processFulltext(new byte[] {1})).retryable()).isFalse();
      assertThat(assertThrows(HttpProblem.class, client::version).retryable()).isFalse();
      assertThat(register.state("GROBID").state()).isEqualTo("UP");
      // a 500 on the version is an answer too (only 502, 503, 504 and no answer are failures)
      server.stubFor(WireMock.get("/api/version").willReturn(WireMock.aResponse().withStatus(500)));
      for (int i = 0; i < 3; i++) assertThrows(HttpProblem.class, client::version);
      assertThat(register.state("GROBID").state()).isEqualTo("UP");

      server.stubFor(WireMock.post("/api/processFulltextDocument").willReturn(WireMock.aResponse().withStatus(503)));
      server.stubFor(WireMock.get("/api/version").willReturn(WireMock.aResponse().withStatus(502)));
      assertThrows(HttpProblem.class, () -> client.processFulltext(new byte[] {1}));
      assertThrows(HttpProblem.class, client::version); // a 502 on the version is a failure too
      assertThat(register.state("GROBID").state()).isEqualTo("UP"); // two failures: not yet
      assertThrows(HttpProblem.class, () -> client.processFulltext(new byte[] {1}));
      assertThat(register.state("GROBID").state()).isEqualTo("DOWN");
      int asked = server.getAllServeEvents().size();
      assertThrows(ServiceDown.class, () -> client.processFulltext(new byte[] {1}));
      assertThat(server.getAllServeEvents()).hasSize(asked); // failed fast, nothing sent
    } finally {
      server.stop();
    }
  }

  @Test
  void aCachedVersionFailsFastWhileGrobidIsHeldDown() {
    WireMockServer server = new WireMockServer(WireMockConfiguration.options().dynamicPort());
    server.start();
    try {
      String base = "http://localhost:" + server.port();
      ServiceRegister register = register(base);
      GrobidPdfClient client = new GrobidPdfClient(base, Duration.ofSeconds(5), register);
      server.stubFor(WireMock.get("/api/version").willReturn(WireMock.ok("0.8.2")));
      assertThat(client.version()).isEqualTo("0.8.2");
      // held down by someone else (another client, a manual test): the cached reading does not let a PDF through
      register.tested("GROBID", false, "connection refused");
      assertThrows(ServiceDown.class, client::version);
      server.verify(1, WireMock.getRequestedFor(WireMock.urlEqualTo("/api/version")));
      register.tested("GROBID", true, "ok");
      assertThat(client.version()).isEqualTo("0.8.2"); // up again: the cache answers
      server.verify(1, WireMock.getRequestedFor(WireMock.urlEqualTo("/api/version")));
    } finally {
      server.stop();
    }
  }

  @Test
  void aVersionAnswerThatIsNoVersionCountsAsOk() {
    WireMockServer server = new WireMockServer(WireMockConfiguration.options().dynamicPort());
    server.start();
    try {
      String base = "http://localhost:" + server.port();
      ServiceRegister register = register(base);
      GrobidPdfClient client = new GrobidPdfClient(base, Duration.ofSeconds(5), register);
      server.stubFor(WireMock.get("/api/version").willReturn(WireMock.ok("<html>Welcome</html>")));
      assertThat(assertThrows(HttpProblem.class, client::version).retryable()).isFalse();
      assertThat(register.state("GROBID").state()).isEqualTo("UP");
    } finally {
      server.stop();
    }
  }
}

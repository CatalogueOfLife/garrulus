package org.catalogueoflife.garrulus.indexer.content.pdf;

import static org.assertj.core.api.Assertions.assertThat;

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
}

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
}

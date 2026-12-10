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
}

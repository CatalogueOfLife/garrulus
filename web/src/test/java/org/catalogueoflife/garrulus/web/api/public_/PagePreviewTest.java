package org.catalogueoflife.garrulus.web.api.public_;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class PagePreviewTest {

  static final String INDEX = """
      <head>
        <title>Garrulus</title>
        <meta name="description" content="site" />
        <meta property="og:title" content="Garrulus" />
        <meta property="og:description" content="site" />
      </head>""";

  @Test
  void fillsTitleDescriptionAndUrl() {
    String html = PagePreviewController.withPreview(INDEX,
        new PagePreviewController.Preview("A <i>Carabus</i> \"study\"", "Some & more", "/work/7"), "https://g.app");
    assertThat(html).contains("<title>Garrulus — A Carabus &quot;study&quot;</title>")
        .contains("<meta property=\"og:title\" content=\"A Carabus &quot;study&quot;\" />")
        .contains("<meta name=\"description\" content=\"Some &amp; more\" />")
        .contains("<meta property=\"og:description\" content=\"Some &amp; more\" />")
        .contains("<meta property=\"og:url\" content=\"https://g.app/work/7\" />")
        .contains("<link rel=\"canonical\" href=\"https://g.app/work/7\" />");
  }

  @Test
  void replacementCharactersAreLiteral() {
    String html = PagePreviewController.withPreview(INDEX,
        new PagePreviewController.Preview("$1 \\ x", "$2", "/name/1"), "https://g.app");
    assertThat(html).contains("<title>Garrulus — $1 \\ x</title>").contains("content=\"$2\"");
  }

  @Test
  void shortensAtAWord() {
    String s = PagePreviewController.shorten("word ".repeat(100).strip());
    assertThat(s).endsWith("…");
    assertThat(s.codePointCount(0, s.length())).isLessThanOrEqualTo(201);
    assertThat(PagePreviewController.shorten("short")).isEqualTo("short");
  }
}

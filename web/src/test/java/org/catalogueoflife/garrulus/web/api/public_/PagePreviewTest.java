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
  void entitiesInTheSourceAreEscapedOnce() {
    // live 2026-11-29: an OpenAlex abstract with "Liang &amp; Wang" came out as "&amp;amp;"
    String html = PagePreviewController.withPreview(INDEX,
        new PagePreviewController.Preview("Liang &amp; Wang", "a &lt;b&gt; c &#39;d&#39;", "/work/1"), "https://g.app");
    assertThat(html).contains("<title>Garrulus — Liang &amp; Wang</title>")
        .contains("content=\"a c 'd'\"") // an encoded tag is decoded and stripped like markup, as in titles
        .doesNotContain("&amp;amp;");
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

  @Test
  void collectionPreviewHasTitleAndCanonical() {
    String html = PagePreviewController.withPreview(INDEX,
        PagePreviewController.collectionPreview("zobodat", "ZOBODAT", "Series hosted by ZOBODAT."), "https://g.app");
    assertThat(html).contains("<title>Garrulus — ZOBODAT</title>")
        .contains("<meta name=\"description\" content=\"Series hosted by ZOBODAT.\" />")
        .contains("<link rel=\"canonical\" href=\"https://g.app/collection/zobodat\" />");
    // without a description of its own the preview says what a collection is
    assertThat(PagePreviewController.collectionPreview("x-com", "x.com", null).description())
        .contains("x.com").contains("journals");
  }
}

package org.catalogueoflife.garrulus.indexer.layer.html.kit;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.ByteArrayOutputStream;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;

class PagesTest {

  static final URI BASE = URI.create("https://journal.example.org/issue/1/");

  static byte[] bytes(String html, java.nio.charset.Charset cs, boolean bom) {
    var out = new ByteArrayOutputStream();
    if (bom) {
      out.writeBytes(new byte[] {(byte) 0xEF, (byte) 0xBB, (byte) 0xBF});
    }
    out.writeBytes(html.getBytes(cs));
    return out.toByteArray();
  }

  @Test
  void lyingMetaCharsetReadAsUtf8() {
    String html = "<html><head><meta charset=\"utf-16\"></head><body><p>Médecine</p></body></html>";
    for (boolean bom : new boolean[] {false, true}) {
      var doc = Pages.parse(bytes(html, StandardCharsets.UTF_8, bom), null, BASE, null);
      String text = doc.select("p").text();
      assertThat(text).isEqualTo("Médecine");
      assertThat(doc.body().text()).doesNotContain("�").doesNotContain("Ã").doesNotContain("﻿");
    }
  }

  @Test
  void headerLatin1Honoured() {
    String html = "<html><body><p>Médecine</p></body></html>";
    var doc = Pages.parse(html.getBytes(StandardCharsets.ISO_8859_1), "text/html; charset=ISO-8859-1", BASE, null);
    assertThat(doc.select("p").text()).isEqualTo("Médecine");
  }

  @Test
  void invalidUtf8WithoutHeaderIsWindows1252() {
    String html = "<html><body><p>Médecine</p></body></html>";
    var doc = Pages.parse(html.getBytes(StandardCharsets.ISO_8859_1), "text/html", BASE, null);
    assertThat(doc.select("p").text()).isEqualTo("Médecine");
  }

  @Test
  void forcedCharsetWinsOverHeader() {
    String html = "<html><body><p>Médecine</p></body></html>";
    var doc = Pages.parse(html.getBytes(StandardCharsets.ISO_8859_1), "text/html; charset=utf-8", BASE,
        StandardCharsets.ISO_8859_1);
    assertThat(doc.select("p").text()).isEqualTo("Médecine");
  }

  @Test
  void baseResolvesRelativeLinks() {
    var doc = Pages.parse("<a href=\"../article/7\">x</a>".getBytes(StandardCharsets.UTF_8), null, BASE, null);
    assertThat(doc.select("a").first().absUrl("href")).isEqualTo("https://journal.example.org/issue/article/7");
  }
}

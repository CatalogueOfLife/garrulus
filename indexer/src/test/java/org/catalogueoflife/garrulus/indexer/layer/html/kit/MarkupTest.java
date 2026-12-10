package org.catalogueoflife.garrulus.indexer.layer.html.kit;

import static org.assertj.core.api.Assertions.assertThat;

import org.jsoup.Jsoup;
import org.junit.jupiter.api.Test;

class MarkupTest {

  @Test
  void italicsOnlyKept() {
    var e = Jsoup.parse("<div id=x><b>A</b> <em>Carabus</em> <span>x</span>&amp;</div>").getElementById("x");
    assertThat(Markup.italics(e)).isEqualTo("A <i>Carabus</i> x&amp;");
  }

  @Test
  void italicsCollapsesWhitespaceAndTrims() {
    var e = Jsoup.parse("<div id=x>  a \n  <i> b </i>\t c  </div>").getElementById("x");
    assertThat(Markup.italics(e)).isEqualTo("a <i> b </i> c");
  }

  @Test
  void textPlainCollapsed() {
    var e = Jsoup.parse("<div id=x> <i>Carabus</i>\n   auratus &amp; x </div>").getElementById("x");
    assertThat(Markup.text(e)).isEqualTo("Carabus auratus & x");
  }

  @Test
  void escapedMarkupInSourceStaysText() {
    var e = Jsoup.parse("<div id=x>&lt;i&gt;b&lt;/i&gt; <i>c</i> 1 &lt; 2</div>").getElementById("x");
    String out = Markup.italics(e);
    assertThat(out).isEqualTo("&lt;i&gt;b&lt;/i&gt; <i>c</i> 1 &lt; 2");
    assertThat(Jsoup.parse(out).body().select("i")).hasSize(1);
    assertThat(Markup.text(e)).isEqualTo("<i>b</i> c 1 < 2");
  }

  @Test
  void blockElementsSeparateWords() {
    var e = Jsoup.parse("<div id=x><p>Title</p><p>Author</p><ul><li>a</li><li>b</li></ul>"
        + "<table><tr><td>c</td><td>d</td></tr></table><span>e</span><span>f</span></div>").getElementById("x");
    assertThat(Markup.text(e)).isEqualTo("Title Author a b c d ef");
    assertThat(Markup.italics(e)).isEqualTo("Title Author a b c d ef");
  }
}

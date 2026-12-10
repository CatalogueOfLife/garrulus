package org.catalogueoflife.garrulus.indexer.layer.html.kit;

import static org.assertj.core.api.Assertions.assertThat;

import org.jsoup.Jsoup;
import org.junit.jupiter.api.Test;

class MarkupTest {

  @Test
  void italicsOnlyKept() {
    var e = Jsoup.parse("<div id=x><b>A</b> <em>Carabus</em> <span>x</span>&amp;</div>").getElementById("x");
    assertThat(Markup.italics(e)).isEqualTo("A <i>Carabus</i> x&");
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
}

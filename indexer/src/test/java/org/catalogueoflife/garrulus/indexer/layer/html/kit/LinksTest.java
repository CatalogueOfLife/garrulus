package org.catalogueoflife.garrulus.indexer.layer.html.kit;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.junit.jupiter.api.Test;

class LinksTest {

  private static Element link(String href) {
    Document doc = Jsoup.parse("<a href=\"" + href + "\">PDF</a>", "https://ex.test/dir/page.html");
    return doc.selectFirst("a");
  }

  @Test
  void absoluteEncodesSpacesAndBrackets() {
    assertThat(Links.absolute(link("files/a b [1].pdf"), "href"))
        .isEqualTo(URI.create("https://ex.test/dir/files/a%20b%20%5B1%5D.pdf"));
    assertThat(Links.absolute(link("/x/a{b}|c^d.pdf?x=1 2"), "href"))
        .isEqualTo(URI.create("https://ex.test/x/a%7Bb%7D%7Cc%5Ed.pdf?x=1%202"));
  }

  @Test
  void absoluteKeepsWhatIsEncodedAlready() {
    assertThat(Links.absolute(link("/a%20b.pdf"), "href")).isEqualTo(URI.create("https://ex.test/a%20b.pdf"));
    assertThat(Links.absolute(link("https://other.test/a.pdf"), "href"))
        .isEqualTo(URI.create("https://other.test/a.pdf"));
    // a percent sign that starts no escape
    assertThat(Links.absolute(link("/100%.pdf"), "href")).isEqualTo(URI.create("https://ex.test/100%25.pdf"));
  }

  @Test
  void absoluteIsNullWhenUnusable() {
    assertThat(Links.absolute(null, "href")).isNull();
    assertThat(Links.absolute(Jsoup.parse("<a>x</a>", "https://ex.test/").selectFirst("a"), "href")).isNull();
    assertThat(Links.absolute(link(" "), "href")).isNull();
    assertThat(Links.absolute(link("mailto:editor@ex.test"), "href")).isNull();
    assertThat(Links.absolute(link("javascript:void(0)"), "href")).isNull();
  }

  @Test
  void resolveAgainstBase() {
    URI base = URI.create("https://ex.test/");
    assertThat(Links.resolve(base, "/download/tai.2026 71.pdf/12/issue"))
        .isEqualTo(URI.create("https://ex.test/download/tai.2026%2071.pdf/12/issue"));
    assertThat(Links.resolve(base, "/issue/71/Suppl. 1")).isEqualTo(URI.create("https://ex.test/issue/71/Suppl.%201"));
    assertThat(Links.resolve(base, null)).isNull();
    assertThat(Links.resolve(base, "")).isNull();
  }

  @Test
  void onBaseTakesPathAndQuery() {
    URI base = URI.create("https://ex.test/");
    assertThat(Links.onBase(base, "http://www.other.test/sites/BJE 2026/x.pdf"))
        .isEqualTo(URI.create("https://ex.test/sites/BJE%202026/x.pdf"));
    assertThat(Links.onBase(base, "/a.pdf?id=1")).isEqualTo(URI.create("https://ex.test/a.pdf?id=1"));
    assertThat(Links.onBase(base.resolve("/PUBS-ONLINE/"), "pdf/op1.pdf"))
        .isEqualTo(URI.create("https://ex.test/PUBS-ONLINE/pdf/op1.pdf"));
    assertThat(Links.onBase(base, "https://other.test")).isNull(); // no path
    assertThat(Links.onBase(base, null)).isNull();
  }

  @Test
  void hostIsLeftAsItIs() {
    assertThat(Links.url("http://[::1]:8080/a b")).isEqualTo(URI.create("http://[::1]:8080/a%20b"));
    assertThat(Links.url("http://ex.test/a b")).isEqualTo(URI.create("http://ex.test/a%C2%A0b"));
  }
}

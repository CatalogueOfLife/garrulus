package org.catalogueoflife.garrulus.indexer.licence;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;

class PolicyExtractorTest {

  private static final String ELPUB = "https://kamniro.elpub.ru/jour/about/editorialPolicies#openAccessPolicy";

  private static String page(String name) throws IOException {
    try (InputStream in = PolicyExtractorTest.class.getResourceAsStream("/licence-pages/" + name)) {
      return new String(in.readAllBytes(), StandardCharsets.UTF_8);
    }
  }

  @Test
  void theFragmentsContainer() throws IOException {
    PolicyExtractor.Extract e = PolicyExtractor.extract(page("elpub-div.html"), ELPUB, null);
    assertThat(e).isNotNull();
    assertThat(e.text()).startsWith("Политика свободного доступа Этот журнал").doesNotContain("Архивация")
        .contains("(BOAI)");
    assertThat(e.hash()).hasSize(64);
  }

  @Test
  void aHeadingThatNamesThePolicy() throws IOException {
    PolicyExtractor.Extract e = PolicyExtractor.extract(page("elpub-h3.html"),
        "https://www.actbio-vsuet.ru/jour/about/editorialPolicies#openAccessPolicy", null);
    assertThat(e).isNotNull();
    assertThat(e.text()).startsWith("Политика свободного доступа Этот журнал").doesNotContain("Архивация")
        .doesNotContain("Разделы журнала");
  }

  @Test
  void anOjsPage() throws IOException {
    PolicyExtractor.Extract e = PolicyExtractor.extract(page("ojs-page.html"),
        "https://atr.vsu.edu.ph/index.php/ATR/open-access", null);
    assertThat(e).isNotNull();
    assertThat(e.text()).startsWith("Open Access The Annals of Tropical Research").contains("CC BY-NC-ND")
        .doesNotContain("Citations");
  }

  @Test
  void theSiteAroundThePolicyDoesNotChangeItsHash() throws IOException {
    String html = page("elpub-div.html");
    String hash = PolicyExtractor.extract(html, ELPUB, null).hash();
    String redesigned = html.replace("© Камчатский филиал ВНИРО, 2026", "© КамчатНИРО 2027")
        .replace("<li><a href=\"/jour/about\">О журнале</a></li>", "<li><a href=\"/jour/news\">Новости</a></li>");
    assertThat(redesigned).isNotEqualTo(html);
    assertThat(PolicyExtractor.extract(redesigned, ELPUB, null).hash()).isEqualTo(hash);
    String changed = html.replace("без финансовых, юридических", "без юридических");
    assertThat(PolicyExtractor.extract(changed, ELPUB, null).hash()).isNotEqualTo(hash);
  }

  @Test
  void aSelectorThatFindsNothingGivesNothing() throws IOException {
    assertThat(PolicyExtractor.extract(page("elpub-div.html"), ELPUB, "#nothing")).isNull();
    assertThat(PolicyExtractor.extract(page("ojs-page.html"), "https://x.example/p", "div.page p:first-of-type")
        .text()).startsWith("The Annals of Tropical Research");
  }

  @Test
  void aPageWithNoneOfTheShapesGivesNothing() {
    assertThat(PolicyExtractor.extract("<html><body><div><p>Welcome to our journal.</p></div></body></html>",
        "https://x.example/about", null)).isNull();
  }

  @Test
  void normalises() {
    assertThat(PolicyExtractor.normalise("  a\u00a0 b\n\tc  e\u0301 ")).isEqualTo("a b c \u00e9");
  }
}

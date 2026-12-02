package org.catalogueoflife.garrulus.indexer.content.route;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import org.catalogueoflife.garrulus.indexer.licence.LicenceMisses;
import org.catalogueoflife.garrulus.indexer.licence.LicenceMissesAccess;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class JatsSupportTest {

  private static String article(String permissions) {
    return "<?xml version=\"1.0\"?><article xmlns:xlink=\"http://www.w3.org/1999/xlink\"><front><article-meta>"
        + "<title-group><article-title>A new genus</article-title></title-group><permissions>" + permissions
        + "</permissions></article-meta></front><body><sec><p>Text of the article body.</p></sec></body></article>";
  }

  @BeforeEach
  void reset() {
    LicenceMisses.reset();
  }

  @Test
  void aLicenceElementWithoutACcLicenceIsNoted() {
    String xml = article("<license license-type=\"open-access\"><license-p>This article is free to read.</license-p>"
        + "</license>");
    var parsed = JatsSupport.parse(xml.getBytes(StandardCharsets.UTF_8), "work:9", URI.create("https://x.example/a.xml"));
    assertThat(parsed).isPresent();
    assertThat(parsed.get().license()).isNull();
    assertThat(LicenceMissesAccess.drainValues()).containsExactly("JATS license-type=open-access work:9");
  }

  @Test
  void aCcLicenceOrNoLicenceElementNotesNothing() {
    JatsSupport.parse(article("<license xlink:href=\"https://creativecommons.org/licenses/by/4.0/\"/>")
        .getBytes(StandardCharsets.UTF_8), "work:1", URI.create("https://x.example/a.xml"));
    JatsSupport.parse(article("<copyright-statement>© 2024</copyright-statement>")
        .getBytes(StandardCharsets.UTF_8), "work:2", URI.create("https://x.example/b.xml"));
    assertThat(LicenceMissesAccess.drainValues()).isEmpty();
  }

  @Test
  void theOpenGovernmentLicenceIsReadFromItsUrlOrName() {
    assertThat(JatsSupport.licenseOf(article("<license xlink:href=\"http://www.nationalarchives.gov.uk/doc/"
        + "open-government-licence/version/3/\"/>"))).isEqualTo("ogl");
    assertThat(JatsSupport.licenseOf(article("<license><license-p>Contains public sector information licensed under "
        + "the Open Government Licence v3.0.</license-p></license>"))).isEqualTo("ogl");
    assertThat(LicenceMissesAccess.drainValues()).isEmpty();
  }

  @Test
  void theLicenceElementIsSummarisedByHrefTypeOrText() {
    assertThat(JatsSupport.licenceElement(article("<license xlink:href=\"https://www.pnas.org/terms\"/>")))
        .isEqualTo("https://www.pnas.org/terms");
    assertThat(JatsSupport.licenceElement(article("<license><license-p>Free to <b>read</b></license-p></license>"))
        .strip()).isEqualTo("Free to  read");
    assertThat(JatsSupport.licenceElement(article(""))).isNull();
  }
}

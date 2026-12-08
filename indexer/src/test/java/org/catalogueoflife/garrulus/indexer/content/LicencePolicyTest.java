package org.catalogueoflife.garrulus.indexer.content;

import static org.assertj.core.api.Assertions.assertThat;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Set;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.api.Test;

class LicencePolicyTest {

  @ParameterizedTest
  @CsvSource({
      "http://creativecommons.org/licenses/by/4.0/, cc-by",
      "https://creativecommons.org/licenses/by/4.0/legalcode, cc-by",
      "https://www.creativecommons.org/licenses/by-sa/3.0, cc-by-sa",
      "http://creativecommons.org/licenses/by-nc/4.0/, cc-by-nc",
      "https://creativecommons.org/licenses/by-nc-nd/4.0/, cc-by-nc-nd",
      "CC BY 4.0, cc-by",
      "cc-by-4.0, cc-by",
      "CC-BY, cc-by",
      "cc by-sa 4.0, cc-by-sa",
      "CC BY-NC-ND 4.0, cc-by-nc-nd",
      "cc-by-nc-sa-3.0, cc-by-nc-sa",
      "cc0, cc0",
      "CC0 1.0, cc0",
      "https://creativecommons.org/publicdomain/zero/1.0/, cc0",
      "public-domain, public-domain",
      "Public Domain, public-domain",
      "https://creativecommons.org/publicdomain/mark/1.0/, public-domain",
      "  Publisher-Specific-OA , publisher-specific-oa",
      "other-oa, other-oa",
      "http://creativecommons.org/licenses/bync/4.0/, cc-by-nc",
      "http://creativecommons.org/licenses/cc-by-nc/4.0/, cc-by-nc",
      "https://creativecommons.org/licences/by-nc-nd/4.0, cc-by-nc-nd",
      "https://creativecommons.org/licenses/byncsa/4.0/deed.es, cc-by-nc-sa",
      "https://creativecommons.org/licenses/by/3.0/igo/, cc-by",
      "https://creativecommons.org/share-your-work/public-domain/cc0/, cc0",
      "https://creativecommons.org/public-domain/cc0/, cc0",
      "https://creativecommons.org/licenses/, https://creativecommons.org/licenses/",
      "https://creativecommons.org/licenses/by4.0, https://creativecommons.org/licenses/by4.0",
      "http://www.nationalarchives.gov.uk/doc/open-government-licence/version/3/, ogl",
      "https://www.nationalarchives.gov.uk/doc/open-government-licence/version/2/, ogl",
      "OGL-UK-3.0, ogl",
      "OGL v3.0, ogl",
      "UK OGL, ogl",
      "Open Government Licence v3.0, ogl",
      "Open Government License for public sector information, ogl",
      "The Open Government Licence (OGL) Version 3, ogl",
      "Ogle, ogle"})
  void normalisesCommonForms(String in, String out) {
    assertThat(LicencePolicy.normalise(in)).isEqualTo(out);
  }

  @Test
  void onlyConfiguredLicencesAreOpen() {
    LicencePolicy p = new LicencePolicy(Set.of("cc-by", "cc-by-sa", "cc0", "public-domain"));
    assertThat(p.isOpen("http://creativecommons.org/licenses/by/4.0/")).isTrue();
    assertThat(p.isOpen("CC BY-SA 4.0")).isTrue();
    assertThat(p.isOpen("cc0")).isTrue();
    assertThat(new LicencePolicy(Set.of("cc-by", "ogl")).isOpen("OGL-UK-3.0")).isTrue();
    assertThat(LicencePolicy.urlCode("http://www.nationalarchives.gov.uk/doc/open-government-licence/version/3/"))
        .isEqualTo("ogl");
    assertThat(LicencePolicy.urlCode("https://www.nationalarchives.gov.uk/legal/copyright/")).isNull();
    assertThat(LicencePolicy.urlCode("https://www.elsevier.com/tdm/userlicense/1.0/")).isNull();
    assertThat(p.isOpen("CC BY-NC-ND 4.0")).isFalse();
    assertThat(p.isOpen("cc-by-nc")).isFalse();
    assertThat(p.isOpen("publisher-specific-oa")).isFalse();
    assertThat(p.isOpen(null)).isFalse();
    assertThat(p.isOpen(" ")).isFalse();
  }

  @Test
  void checkedPolicyPagesMapToTheirCode() {
    assertThat(LicencePolicy.urlCode("https://resar.elpub.ru/jour/about/editorialPolicies#openAccessPolicy"))
        .isEqualTo("cc-by");
    assertThat(LicencePolicy.urlCode("http://RESAR.elpub.ru/jour/about/editorialPolicies/")).isEqualTo("cc-by");
    assertThat(LicencePolicy.urlCode("https://trudy.vniro.ru/jour/about/editorialPolicies#openAccessPolicy"))
        .isEqualTo("boai");
    // free to read only: not a licence
    assertThat(LicencePolicy.urlCode("https://vavilov.elpub.ru/jour/about/editorialPolicies#openAccessPolicy")).isNull();
    assertThat(LicencePolicy.urlCode("https://resar.elpub.ru/jour/about/submissions")).isNull();
    LicencePolicy p = new LicencePolicy(Set.of("cc-by", "boai"));
    assertThat(p.isOpen(LicencePolicy.urlCode("https://www.vegetables.su/jour/about/editorialPolicies#openAccessPolicy")))
        .isTrue();
    assertThat(LicencePolicy.isCode("boai")).isTrue();
  }

  @Test
  void policyPagesNeedAKnownCode() {
    String bad = "# comment\nexample.org/policy\tfree\t2026-12-08\n";
    assertThatThrownBy(() -> LicencePolicy.parsePages(new ByteArrayInputStream(bad.getBytes(StandardCharsets.UTF_8))))
        .isInstanceOf(IOException.class).hasMessageContaining("line 2");
  }
}

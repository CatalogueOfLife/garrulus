package org.catalogueoflife.garrulus.indexer.content;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;
import java.util.Set;
import org.catalogueoflife.garrulus.store.work.Layer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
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
      "Ogle, ogle",
      "https://spdx.org/licenses/CC-BY-4.0.html, cc-by",
      "http://spdx.org/licenses/CC-BY-NC-SA-4.0, cc-by-nc-sa",
      "https://spdx.org/licenses/CC0-1.0.json, cc0",
      "https://spdx.org/licenses/OGL-UK-3.0.html, ogl",
      "https://spdx.org/licenses/CC-BY-3.0-IGO.html#licenseText, cc-by",
      "https://spdx.org/licenses/MIT.html, mit"})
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
    assertThat(LicencePolicy.urlCode("https://spdx.org/licenses/CC-BY-4.0.html")).isEqualTo("cc-by");
    assertThat(LicencePolicy.urlCode("https://spdx.org/licenses/MIT.html")).isNull();
    assertThat(LicencePolicy.urlCode("https://spdx.org/licenses/")).isNull();
    assertThat(p.isOpen("CC BY-NC-ND 4.0")).isFalse();
    assertThat(p.isOpen("cc-by-nc")).isFalse();
    assertThat(p.isOpen("publisher-specific-oa")).isFalse();
    assertThat(p.isOpen(null)).isFalse();
    assertThat(p.isOpen(" ")).isFalse();
  }

  @BeforeEach
  void pages() {
    LicencePolicy.setPages(Map.of(
        "resar.elpub.ru/jour/about/editorialpolicies", new LicencePolicy.PageState("cc-by", false),
        "trudy.vniro.ru/jour/about/editorialpolicies", new LicencePolicy.PageState("boai", false),
        "kamniro.elpub.ru/jour/about/editorialpolicies", new LicencePolicy.PageState("boai", true)));
  }

  @AfterEach
  void noPages() {
    LicencePolicy.setPages(Map.of());
  }

  @Test
  void pagesOfTheSnapshotMapToTheirCode() {
    assertThat(LicencePolicy.urlCode("https://resar.elpub.ru/jour/about/editorialPolicies#openAccessPolicy"))
        .isEqualTo("cc-by");
    assertThat(LicencePolicy.urlCode("http://RESAR.elpub.ru/jour/about/editorialPolicies/")).isEqualTo("cc-by");
    assertThat(LicencePolicy.urlCode("https://trudy.vniro.ru/jour/about/editorialPolicies#openAccessPolicy"))
        .isEqualTo("boai");
    // not in the snapshot: not a licence
    assertThat(LicencePolicy.urlCode("https://vavilov.elpub.ru/jour/about/editorialPolicies#openAccessPolicy")).isNull();
    assertThat(LicencePolicy.urlCode("https://resar.elpub.ru/jour/about/submissions")).isNull();
    LicencePolicy p = new LicencePolicy(Set.of("cc-by", "boai"));
    assertThat(p.isOpen(LicencePolicy.urlCode("https://trudy.vniro.ru/jour/about/editorialPolicies"))).isTrue();
    assertThat(LicencePolicy.isCode("boai")).isTrue();
  }

  @Test
  void aSuspendedPageMapsToNothing() {
    String kamniro = "https://kamniro.elpub.ru/jour/about/editorialPolicies#openAccessPolicy";
    assertThat(LicencePolicy.urlCode(kamniro)).isNull();
    assertThat(LicencePolicy.suspendedPage(kamniro)).isTrue();
    assertThat(LicencePolicy.suspendedPage("https://resar.elpub.ru/jour/about/editorialPolicies")).isFalse();
    assertThat(LicencePolicy.suspendedPage(null)).isFalse();
  }

  @Test
  void interpretsOneValue() {
    assertThat(LicencePolicy.interpret("CC BY 4.0")).isEqualTo("cc-by");
    assertThat(LicencePolicy.interpret("https://spdx.org/licenses/CC-BY-4.0.html")).isEqualTo("cc-by");
    assertThat(LicencePolicy.interpret("http://creativecommons.org/licenses/by-nc/4.0/")).isEqualTo("cc-by-nc");
    assertThat(LicencePolicy.interpret("https://resar.elpub.ru/jour/about/editorialPolicies")).isEqualTo("cc-by");
    assertThat(LicencePolicy.interpret("Open Government Licence v3.0")).isEqualTo("ogl");
    assertThat(LicencePolicy.interpret("other-oa")).isNull();
    assertThat(LicencePolicy.interpret("https://www.elsevier.com/tdm/userlicense/1.0/")).isNull();
    assertThat(LicencePolicy.interpret(null)).isNull();
    assertThat(LicencePolicy.interpret("  ")).isNull();
  }

  @Test
  void aLayersLicenceIsItsFirstValueThatMaps() {
    assertThat(LicencePolicy.layerLicence(Layer.CROSSREF, List.of("https://www.elsevier.com/tdm/userlicense/1.0/",
        "http://creativecommons.org/licenses/by/4.0/"))).isEqualTo("cc-by");
    assertThat(LicencePolicy.layerLicence(Layer.CROSSREF, List.of("https://www.elsevier.com/tdm/userlicense/1.0/")))
        .isNull();
    assertThat(LicencePolicy.layerLicence(Layer.CROSSREF, List.of())).isNull();
    assertThat(LicencePolicy.layerLicence(Layer.OAI, List.of(
        "https://kamniro.elpub.ru/jour/about/editorialPolicies#openAccessPolicy", "CC BY-SA 4.0"))).isEqualTo("cc-by-sa");
    // OpenAlex: its value lower-cased, a code or not
    assertThat(LicencePolicy.layerLicence(Layer.OPENALEX, List.of("publisher-specific-oa")))
        .isEqualTo("publisher-specific-oa");
    assertThat(LicencePolicy.layerLicence(Layer.OPENALEX, List.of("CC-BY"))).isEqualTo("cc-by");
  }

  @Test
  void layersReadWordsTheirOwnWay() {
    // the OAI layer reads a dc:rights value that only names a licence; a feed reads normalise's forms and CC words
    assertThat(LicencePolicy.layerLicence(Layer.OAI, List.of("Copyright CC BY 4.0"))).isNull();
    assertThat(LicencePolicy.layerLicence(Layer.FEED, List.of("Copyright CC BY 4.0"))).isEqualTo("cc-by");
    assertThat(LicencePolicy.layerLicence(Layer.OAI, List.of("CC-BY-NC-SA 3.0 Unported"))).isEqualTo("cc-by-nc-sa");
    assertThat(LicencePolicy.layerLicence(Layer.OAI, List.of("Open Government Licence v3.0"))).isEqualTo("ogl");
    assertThat(LicencePolicy.layerLicence(Layer.FEED, List.of("Creative Commons Attribution-NonCommercial 4.0 "
        + "International License"))).isEqualTo("cc-by-nc");
    assertThat(LicencePolicy.layerLicence(Layer.OAI, List.of("Creative Commons Attribution 4.0"))).isNull();
    assertThat(LicencePolicy.layerLicence(Layer.ZENODO, List.of("cc-by-4.0"))).isEqualTo("cc-by");
  }

  @Test
  void pageKeys() {
    assertThat(LicencePolicy.pageKey("https://Journal.example/jour/about/editorialPolicies/?x=1#openAccessPolicy"))
        .isEqualTo("journal.example/jour/about/editorialpolicies");
  }
}

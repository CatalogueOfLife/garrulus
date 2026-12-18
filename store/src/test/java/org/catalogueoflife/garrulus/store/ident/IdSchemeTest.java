package org.catalogueoflife.garrulus.store.ident;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class IdSchemeTest {

  @Test
  void normalises() {
    assertThat(IdScheme.DOI.normalise("https://doi.org/10.11646/ZOOTAXA.5432.1.1")).isEqualTo("10.11646/zootaxa.5432.1.1");
    assertThat(IdScheme.DOI.normalise("doi:10.1/X")).isNull();
    assertThat(IdScheme.DOI.normalise("doi:10.1234/X")).isEqualTo("10.1234/x");
    assertThat(IdScheme.DOI.normalise("not a doi")).isNull();
    assertThat(IdScheme.OPENALEX.normalise("https://openalex.org/W123")).isEqualTo("W123");
    assertThat(IdScheme.PMCID.normalise("9836452")).isEqualTo("PMC9836452");
    assertThat(IdScheme.PMID.normalise("PMID:12345")).isEqualTo("12345");
    assertThat(IdScheme.MAGTECH.normalise("https://www.biodiversity-science.net/EN/abstract/abstract93333.shtml"))
        .isEqualTo("www.biodiversity-science.net:93333");
    assertThat(IdScheme.BLR.normalise("https://zenodo.org/records/1234567")).isEqualTo("1234567");
    assertThat(IdScheme.OAI.normalise(" oai:zookeys.pensoft.net:12345 ")).isEqualTo("oai:zookeys.pensoft.net:12345");
  }

  @Test
  void idAndOf() {
    assertThat(IdScheme.id(IdScheme.PMID, "PMID:12")).isEqualTo(new Identifier("PMID", "12"));
    assertThat(IdScheme.id(IdScheme.DOI, "nope")).isNull();
    assertThat(IdScheme.id(IdScheme.DOI, null)).isNull();
    assertThat(IdScheme.of("DOI")).isSameAs(IdScheme.DOI);
  }

  @Test
  void normalisesNewSchemes() {
    assertThat(IdScheme.CROSSREF.normalise("https://doi.org/10.1234/ABC")).isEqualTo("10.1234/abc");
    assertThat(IdScheme.CROSSREF.normalise("x")).isNull();
    assertThat(IdScheme.PLAZI.normalise("abcdef0123456789abcdef0123456789")).isEqualTo("ABCDEF0123456789ABCDEF0123456789");
    assertThat(IdScheme.PLAZI.normalise("abc")).isNull();
    assertThat(IdScheme.BIODIVERSITY_PMC.normalise("PMC/123")).isEqualTo("pmc/PMC123");
    assertThat(IdScheme.BIODIVERSITY_PMC.normalise("pmc/PMC123")).isEqualTo("pmc/PMC123");
    assertThat(IdScheme.BIODIVERSITY_PMC.normalise("medline/99")).isEqualTo("medline/99");
    assertThat(IdScheme.BIODIVERSITY_PMC.normalise("other/9")).isNull();
    assertThat(IdScheme.BHL_PART.normalise(" 14315 ")).isEqualTo("14315");
    assertThat(IdScheme.BHL_PART.normalise("14a")).isNull();
    assertThat(IdScheme.ISSN.normalise("issn 1175 5326")).isEqualTo("1175-5326");
    assertThat(IdScheme.ISSN.normalise("1175-5327")).isNull();
    assertThat(IdScheme.ISSN_L.normalise("1175-5326")).isEqualTo("1175-5326");
    assertThat(IdScheme.CROSSREF_JOURNAL.normalise("1175-5326")).isEqualTo("1175-5326");
    assertThat(IdScheme.CROSSREF_JOURNAL.normalise("zz")).isNull();
    assertThat(IdScheme.WIKIDATA.normalise("q42")).isEqualTo("Q42");
    assertThat(IdScheme.WIKIDATA.normalise("P42")).isNull();
    assertThat(IdScheme.IPNI_PUB.normalise("20011462-1")).isEqualTo("20011462-1");
    assertThat(IdScheme.IPNI_PUB.normalise("20011462")).isNull();
    assertThat(IdScheme.BPH.normalise("1234")).isEqualTo("1234");
    assertThat(IdScheme.BPH.normalise("x")).isNull();
    assertThat(IdScheme.BHL_TITLE.normalise("39620")).isEqualTo("39620");
    assertThat(IdScheme.DOAJ.normalise("ABCDEF0123456789ABCDEF0123456789")).isEqualTo("abcdef0123456789abcdef0123456789");
    assertThat(IdScheme.DOAJ.normalise("1175-5326")).isEqualTo("1175-5326");
    assertThat(IdScheme.DOAJ.normalise("nope")).isNull();
  }

  @Test
  void zobodatDigitsAndLink() {
    assertThat(IdScheme.ZOBODAT.normalise(" 123456 ")).isEqualTo("123456");
    assertThat(IdScheme.ZOBODAT.normalise("12a")).isNull();
    assertThat(IdScheme.ZOBODAT.normalise("")).isNull();
    assertThat(IdScheme.ZOBODAT.label()).isEqualTo("ZOBODAT");
    assertThat(IdScheme.ZOBODAT.entities()).containsExactly(IdScheme.Entity.WORK);
    assertThat(IdScheme.ZOBODAT.url(IdScheme.Entity.WORK, "123456"))
        .isEqualTo("https://www.zobodat.at/publikation_articles.php?id=123456");
    assertThat(IdScheme.ZOBODAT.url(IdScheme.Entity.SOURCE, "123456")).isNull();
    assertThat(IdScheme.of("ZOBODAT")).isSameAs(IdScheme.ZOBODAT);
    assertThat(IdScheme.builtIns()).contains(IdScheme.ZOBODAT);
  }

  @Test
  void zenodoIdFromUrlsAndOai() {
    assertThat(IdScheme.ZENODO.normalise("https://zenodo.org/records/123")).isEqualTo("123");
    assertThat(IdScheme.ZENODO.normalise("https://zenodo.org/record/123")).isEqualTo("123");
    assertThat(IdScheme.ZENODO.normalise("oai:zenodo.org:123")).isEqualTo("123");
    assertThat(IdScheme.ZENODO.normalise("123")).isEqualTo("123");
    assertThat(IdScheme.ZENODO.normalise("https://example.org/x")).isNull();
    assertThat(IdScheme.ZENODO.url(IdScheme.Entity.WORK, "123")).isEqualTo("https://zenodo.org/records/123");
    assertThat(IdScheme.ZENODO.label()).isEqualTo("Zenodo");
    assertThat(IdScheme.of("ZENODO")).isSameAs(IdScheme.ZENODO);
  }

  @Test
  void jstageIdFromArticleLinks() {
    String id = "venus/83/1-2/83_KJ00012345678";
    assertThat(IdScheme.JSTAGE.normalise("https://www.jstage.jst.go.jp/article/" + id + "/_article")).isEqualTo(id);
    assertThat(IdScheme.JSTAGE.normalise("https://www.jstage.jst.go.jp/article/" + id + "/_article/-char/ja"))
        .isEqualTo(id);
    assertThat(IdScheme.JSTAGE.normalise("https://www.jstage.jst.go.jp/article/" + id + "/_article/")).isEqualTo(id);
    assertThat(IdScheme.JSTAGE.normalise(id)).isEqualTo(id);
    assertThat(IdScheme.JSTAGE.normalise("https://example.org/x")).isNull();
    assertThat(IdScheme.JSTAGE.normalise("x")).isNull();
    // look-alikes: another host, another path, a PDF link, a host that only starts like J-STAGE's, dot segments, escapes
    assertThat(IdScheme.JSTAGE.normalise("https://evil.org/article/venus/83/1-2/83_KJ1/_article")).isNull();
    assertThat(IdScheme.JSTAGE.normalise("https://www.jstage.jst.go.jp/browse/venus/83/1-2/83_KJ1")).isNull();
    assertThat(IdScheme.JSTAGE.normalise("https://www.jstage.jst.go.jp/article/venus/83/1-2/83_KJ1/_pdf")).isNull();
    assertThat(IdScheme.JSTAGE.normalise("https://jstage.jst.go.jp.evil.org/article/a/b/c/d")).isNull();
    assertThat(IdScheme.JSTAGE.normalise("../../a/b")).isNull();
    assertThat(IdScheme.JSTAGE.normalise("venus/./1/83_1")).isNull();
    assertThat(IdScheme.JSTAGE.normalise("venus/83/1/%2e%2e")).isNull();
    assertThat(IdScheme.JSTAGE.url(IdScheme.Entity.WORK, id))
        .isEqualTo("https://www.jstage.jst.go.jp/article/" + id + "/_article");
    assertThat(IdScheme.JSTAGE.label()).isEqualTo("J-STAGE");
    assertThat(IdScheme.of("JSTAGE")).isSameAs(IdScheme.JSTAGE);
  }
}

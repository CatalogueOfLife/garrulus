package org.catalogueoflife.garrulus.indexer.link.source;

import static com.github.tomakehurst.wiremock.client.WireMock.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.catalogueoflife.garrulus.indexer.link.LookupFixtures.*;

import com.github.tomakehurst.wiremock.junit5.WireMockRuntimeInfo;
import com.github.tomakehurst.wiremock.junit5.WireMockTest;
import java.io.IOException;
import java.util.List;
import org.catalogueoflife.garrulus.indexer.link.LinkProperties;
import org.catalogueoflife.garrulus.store.ident.Identifier;
import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;

@WireMockTest
class WikidataSourceLookupIT {

  private static WikidataSourceLookup lookup(WireMockRuntimeInfo w) {
    return new WikidataSourceLookup(http(), org.mockito.Mockito.mock(org.catalogueoflife.garrulus.store.source.SourceMapper.class), new LinkProperties(new MockEnvironment(), true), w.getHttpBaseUrl() + "/sparql");
  }

  @Test
  void phytotaxaHasItsItemAndIpniButNoBph(WireMockRuntimeInfo w) throws IOException {
    stubFor(get(urlPathEqualTo("/sparql")).willReturn(aResponse().withBody(fixture("wikidata.json"))));
    var out = lookup(w).lookup(List.of(source(1, List.of("1179-3155")), source(2, List.of("1313-2989"))));
    assertThat(out.get(1L)).containsExactly(new Identifier("WIKIDATA", "Q4807825"), new Identifier("IPNI_PUB", "20011462-1"));
    assertThat(out.get(2L)).contains(new Identifier("WIKIDATA", "Q219980"));
    assertThat(out.get(1L)).noneMatch(i -> i.scheme().equals("BPH"));
    verify(1, getRequestedFor(urlPathEqualTo("/sparql"))
        .withQueryParam("query", containing("VALUES ?issn { \"1179-3155\" \"1313-2989\" }"))
        .withQueryParam("query", containing("wdt:P236|wdt:P7363"))
        .withQueryParam("query", containing("wdt:P4569"))
        .withHeader("Accept", equalTo("application/sparql-results+json")));
  }

  @Test
  void wikidataItemOfTwoSourcesUnused(WireMockRuntimeInfo w) throws IOException {
    // Phytotaxa's item answers for both ISSNs: two sources claiming one item get nothing
    stubFor(get(urlPathEqualTo("/sparql")).willReturn(aResponse().withBody(fixture("wikidata.json"))));
    var out = lookup(w).lookup(List.of(source(1, List.of("1179-3155")), source(3, List.of("1179-3155"))));
    assertThat(out).isEmpty();
  }

  @Test
  void aSourceWithTwoItemsGetsNone(WireMockRuntimeInfo w) throws IOException {
    stubFor(get(urlPathEqualTo("/sparql")).willReturn(aResponse().withBody(fixture("wikidata.json"))));
    assertThat(lookup(w).lookup(List.of(source(1, List.of("1179-3155", "1313-2989"))))).isEmpty();
  }

  @Test
  void severalValuesOfAPropertyGiveTheSmallestOne(WireMockRuntimeInfo w) {
    String b = "{\"results\":{\"bindings\":[%s]}}";
    String row = "{\"issn\":{\"value\":\"1179-3155\"},\"item\":{\"value\":\"http://www.wikidata.org/entity/Q1\"},"
        + "\"ipni\":{\"value\":\"%s\"}}";
    stubFor(get(urlPathEqualTo("/sparql")).willReturn(aResponse().withBody(
        b.formatted(row.formatted("20011463-1") + "," + row.formatted("20011462-1")))));
    var out = lookup(w).lookup(List.of(source(1, List.of("1179-3155"))));
    assertThat(out.get(1L)).containsExactly(new Identifier("WIKIDATA", "Q1"), new Identifier("IPNI_PUB", "20011462-1"));
  }

  @Test
  void theOfficialWebsiteBecomesTheHomepage(WireMockRuntimeInfo w) {
    String row = "{\"issn\":{\"value\":\"1179-3155\"},\"item\":{\"value\":\"http://www.wikidata.org/entity/Q1\"},"
        + "\"site\":{\"value\":\"%s\"}}";
    stubFor(get(urlPathEqualTo("/sparql")).willReturn(aResponse().withBody("{\"results\":{\"bindings\":["
        + row.formatted("https://www.mapress.com/pt/") + "," + row.formatted("http://www.mapress.com/phytotaxa/") + "]}}")));
    var sources = org.mockito.Mockito.mock(org.catalogueoflife.garrulus.store.source.SourceMapper.class);
    var l = new WikidataSourceLookup(http(), sources, new LinkProperties(new MockEnvironment(), true),
        w.getHttpBaseUrl() + "/sparql");
    assertThat(l.lookup(List.of(source(1, List.of("1179-3155"))))).containsKey(1L);
    org.mockito.Mockito.verify(sources).setHomepageIfUnset(1L, "http://www.mapress.com/phytotaxa/");
    verify(getRequestedFor(urlPathEqualTo("/sparql")).withQueryParam("query", containing("wdt:P856")));
  }

  @Test
  void appliesToAJournalWithAnIssnAndNoItem(WireMockRuntimeInfo w) {
    var l = lookup(w);
    assertThat(l.applies(source(1, List.of("1179-3155")))).isTrue();
    assertThat(l.applies(source(1, List.of("1179-3155"), "WIKIDATA", "Q1"))).isFalse();
    assertThat(l.applies(source(1, List.of()))).isFalse();
    assertThat(l.order()).isEqualTo(20);
    assertThat(l.batchSize()).isEqualTo(50);
  }
}

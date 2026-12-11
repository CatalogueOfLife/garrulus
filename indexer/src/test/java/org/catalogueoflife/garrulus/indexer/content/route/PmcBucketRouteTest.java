package org.catalogueoflife.garrulus.indexer.content.route;

import static com.github.tomakehurst.wiremock.client.WireMock.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.catalogueoflife.garrulus.indexer.content.route.RouteTestSupport.*;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;

import com.github.tomakehurst.wiremock.junit5.WireMockRuntimeInfo;
import com.github.tomakehurst.wiremock.junit5.WireMockTest;
import org.catalogueoflife.garrulus.indexer.content.FetchedContent;
import org.catalogueoflife.garrulus.indexer.http.HttpProblem;
import org.catalogueoflife.garrulus.store.work.WorkMapper;
import org.junit.jupiter.api.Test;

@WireMockTest
class PmcBucketRouteTest {

  private static PmcBucketRoute route(WireMockRuntimeInfo w) {
    String base = w.getHttpBaseUrl();
    return new PmcBucketRoute(http(), new PmcidResolver(http(), mock(WorkMapper.class), base), base);
  }

  /** Europe PMC's search, NCBI's ID Converter (under /idconv/) and the bucket on one server. */
  private static PmcBucketRoute withFallback(WireMockRuntimeInfo w, WorkMapper works) {
    String base = w.getHttpBaseUrl();
    PmcidResolver resolver = new PmcidResolver(http(), works, new EuropePmcProbe(http(), base),
        new NcbiIdConverter(http(), base + "/idconv/"), base);
    return new PmcBucketRoute(http(), resolver, base);
  }

  private static void bucketHas9836452() {
    listing("PMC9836452.", fixture("pmc/listing-single-version.xml"));
    stubFor(get(urlPathEqualTo("/PMC9836452.1/PMC9836452.1.xml"))
        .willReturn(aResponse().withBody(fixture("pmc/PMC9836452.1.xml"))));
    stubFor(get(urlPathEqualTo("/PMC9836452.1/PMC9836452.1.json"))
        .willReturn(aResponse().withBody(fixture("pmc/PMC9836452.1.json"))));
  }

  private static void listing(String prefix, String body) {
    stubFor(get(urlPathEqualTo("/")).withQueryParam("list-type", equalTo("2"))
        .withQueryParam("prefix", equalTo(prefix)).withQueryParam("delimiter", equalTo("/"))
        .willReturn(aResponse().withHeader("Content-Type", "application/xml").withBody(body)));
  }

  @Test
  void picksLatestVersion(WireMockRuntimeInfo w) {
    listing("PMC9836452.", fixture("pmc/listing-versions.xml"));
    stubFor(get(urlPathEqualTo("/PMC9836452.10/PMC9836452.10.xml"))
        .willReturn(aResponse().withBody(fixture("pmc/PMC9836452.1.xml"))));
    stubFor(get(urlPathEqualTo("/PMC9836452.10/PMC9836452.10.json"))
        .willReturn(aResponse().withBody(fixture("pmc/PMC9836452.10.json"))));

    FetchedContent c = route(w).fetch(work(3L, null, "PMC9836452"), null).orElseThrow();

    assertThat(c.route()).isEqualTo("PMC");
    assertThat(c.kind()).isEqualTo("JATS");
    assertThat(c.fulltext()).isTrue();
    assertThat(c.license()).isEqualTo("cc-by-nc"); // the metadata JSON of version 10 wins over the XML's CC BY
    assertThat(c.sourceUrl()).endsWith("/PMC9836452.10/PMC9836452.10.xml");
    assertThat(c.document().id()).isEqualTo("work:3");
    verify(0, getRequestedFor(urlPathMatching("/PMC9836452\\.[12]/.*")));
  }

  @Test
  void licenceFromTheRealMetadataLayout(WireMockRuntimeInfo w) {
    listing("PMC9836452.", fixture("pmc/listing-single-version.xml"));
    stubFor(get(urlPathEqualTo("/PMC9836452.1/PMC9836452.1.xml"))
        .willReturn(aResponse().withBody(fixture("pmc/PMC9836452.1.xml"))));
    stubFor(get(urlPathEqualTo("/PMC9836452.1/PMC9836452.1.json"))
        .willReturn(aResponse().withBody(fixture("pmc/PMC9836452.1.json"))));
    FetchedContent c = route(w).fetch(work(3L, null, "PMC9836452"), null).orElseThrow();
    assertThat(c.license()).isEqualTo("cc-by");
    assertThat(c.fulltext()).isTrue();
  }

  @Test
  void anUnknownLicenceCodeIsNoted(WireMockRuntimeInfo w) {
    org.catalogueoflife.garrulus.indexer.licence.LicenceMisses.reset();
    listing("PMC9836452.", fixture("pmc/listing-single-version.xml"));
    stubFor(get(urlPathEqualTo("/PMC9836452.1/PMC9836452.1.xml"))
        .willReturn(aResponse().withBody(fixture("pmc/PMC9836452.1.xml"))));
    stubFor(get(urlPathEqualTo("/PMC9836452.1/PMC9836452.1.json"))
        .willReturn(aResponse().withBody("{\"license_code\":\"NO-CC CODE\"}")));
    assertThat(route(w).fetch(work(3L, null, "PMC9836452"), null).orElseThrow().license()).isEqualTo("no-cc code");
    assertThat(org.catalogueoflife.garrulus.indexer.licence.LicenceMissesAccess.drainValues())
        .containsExactly("PMC NO-CC CODE /PMC9836452.1/PMC9836452.1.json");
  }

  @Test
  void licenceFallsBackToTheXmlWhenThereIsNoMetadata(WireMockRuntimeInfo w) {
    listing("PMC9836452.", fixture("pmc/listing-single-version.xml"));
    stubFor(get(urlPathEqualTo("/PMC9836452.1/PMC9836452.1.xml"))
        .willReturn(aResponse().withBody(fixture("pmc/PMC9836452.1.xml"))));
    stubFor(get(urlPathEqualTo("/PMC9836452.1/PMC9836452.1.json")).willReturn(aResponse().withStatus(404)));
    assertThat(route(w).fetch(work(3L, null, "PMC9836452"), null).orElseThrow().license()).isEqualTo("cc-by");
  }

  @Test
  void notInTheBucketIsEmpty(WireMockRuntimeInfo w) {
    listing("PMC1.", fixture("pmc/listing-empty.xml"));
    assertThat(route(w).fetch(work(3L, null, "PMC1"), null)).isEmpty();
  }

  @Test
  void htmlInsteadOfXmlIsEmpty(WireMockRuntimeInfo w) {
    listing("PMC9836452.", fixture("pmc/listing-single-version.xml"));
    stubFor(get(urlPathEqualTo("/PMC9836452.1/PMC9836452.1.xml"))
        .willReturn(aResponse().withBody(fixture("pmc/error-page.html"))));
    assertThat(route(w).fetch(work(3L, null, "PMC9836452"), null)).isEmpty();
  }

  @Test
  void appliesOnlyWhenAPmcidMightBeKnown(WireMockRuntimeInfo w) {
    PmcBucketRoute r = route(w);
    assertThat(r.applies(work(1L, null, "PMC1"), null)).isTrue();
    assertThat(r.applies(work(1L, "10.1/x", null), null)).isTrue();
    assertThat(r.applies(work(1L, null, null), null)).isFalse();
  }

  @Test
  void aPmcidEuropePmcDoesNotFlagOpenIsStillLookedForInTheBucket(WireMockRuntimeInfo w) {
    stubFor(get(urlPathEqualTo("/rest/search")).willReturn(aResponse().withBody("{\"hitCount\":1,\"resultList\":"
        + "{\"result\":[{\"doi\":\"10.1/a\",\"pmcid\":\"PMC9836452\",\"isOpenAccess\":\"N\"}]}}")));
    bucketHas9836452();
    WorkMapper works = mock(WorkMapper.class);

    FetchedContent c = withFallback(w, works).fetch(work(3L, "10.1/a", null), null).orElseThrow();

    assertThat(c.route()).isEqualTo("PMC");
    org.mockito.Mockito.verify(works).setPmcid(3L, "PMC9836452");
    verify(0, getRequestedFor(urlPathMatching("/idconv/.*")));
  }

  @Test
  void aPmcidNotInTheBucketIsNotStored(WireMockRuntimeInfo w) {
    stubFor(get(urlPathEqualTo("/rest/search")).willReturn(aResponse().withBody("{\"hitCount\":1,\"resultList\":"
        + "{\"result\":[{\"doi\":\"10.1/a\",\"pmcid\":\"PMC1\",\"isOpenAccess\":\"N\"}]}}")));
    listing("PMC1.", fixture("pmc/listing-empty.xml"));
    WorkMapper works = mock(WorkMapper.class);

    assertThat(withFallback(w, works).fetch(work(3L, "10.1/a", null), null)).isEmpty();
    org.mockito.Mockito.verify(works, never()).setPmcid(org.mockito.ArgumentMatchers.anyLong(),
        org.mockito.ArgumentMatchers.anyString());
  }

  @Test
  void europePmcDownTheIdConverterGivesThePmcid(WireMockRuntimeInfo w) {
    stubFor(get(urlPathEqualTo("/rest/search")).willReturn(aResponse().withStatus(503)));
    stubFor(get(urlPathEqualTo("/idconv/")).withQueryParam("ids", equalTo("10.1/a"))
        .withQueryParam("idtype", equalTo("doi")).withQueryParam("tool", equalTo("garrulus"))
        .willReturn(aResponse().withBody("{\"status\":\"ok\",\"records\":[{\"doi\":\"10.1/a\","
            + "\"pmcid\":\"PMC9836452\",\"pmid\":36760480,\"requested-id\":\"10.1/a\"}]}")));
    bucketHas9836452();

    FetchedContent c = withFallback(w, mock(WorkMapper.class)).fetch(work(3L, "10.1/a", null), null).orElseThrow();

    assertThat(c.route()).isEqualTo("PMC");
    assertThat(c.fulltext()).isTrue();
  }

  @Test
  void bothDownEuropePmcsProblemPropagates(WireMockRuntimeInfo w) {
    stubFor(get(urlPathEqualTo("/rest/search")).willReturn(aResponse().withStatus(503)));
    stubFor(get(urlPathEqualTo("/idconv/")).willReturn(aResponse().withStatus(500)));

    assertThatThrownBy(() -> withFallback(w, mock(WorkMapper.class)).fetch(work(3L, "10.1/a", null), null))
        .isInstanceOfSatisfying(HttpProblem.class, p -> {
          assertThat(p.status()).isEqualTo(503);
          assertThat(p.retryable()).isTrue();
          assertThat(p.getSuppressed()).hasSize(1);
        });
  }

  @Test
  void aRefusalByEuropePmcIsNoReasonToAskNcbi(WireMockRuntimeInfo w) {
    stubFor(get(urlPathEqualTo("/rest/search")).willReturn(aResponse().withStatus(404)));

    assertThatThrownBy(() -> withFallback(w, mock(WorkMapper.class)).fetch(work(3L, "10.1/a", null), null))
        .isInstanceOf(HttpProblem.class);
    verify(0, getRequestedFor(urlPathMatching("/idconv/.*")));
  }
}

package org.catalogueoflife.garrulus.eval.corpus;

import static com.github.tomakehurst.wiremock.client.WireMock.*;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.options;
import static org.assertj.core.api.Assertions.assertThat;

import com.github.tomakehurst.wiremock.junit5.WireMockExtension;
import java.net.http.HttpClient;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.api.io.TempDir;

class GarrulusClientTest {
  @RegisterExtension
  static WireMockExtension wm = WireMockExtension.newInstance().options(options().dynamicPort()).build();
  @TempDir Path dir;

  private GarrulusClient client(Path cache) {
    return new GarrulusClient(HttpClient.newHttpClient(), wm.baseUrl(), wm.baseUrl() + "/crossref", cache, 0);
  }

  @Test
  void aWorkIsReadOnceAndThenFromTheCache() {
    wm.stubFor(get(urlPathEqualTo("/api/works/7")).willReturn(okJson("{\"id\":7,\"title\":\"T\"}")));
    wm.stubFor(get(urlPathEqualTo("/api/works/8")).willReturn(notFound()));
    GarrulusClient c = client(dir);
    assertThat(c.work(7).path("title").asString()).isEqualTo("T");
    assertThat(c.work(8)).isNull();
    assertThat(client(dir).work(7).path("title").asString()).isEqualTo("T");
    wm.verify(1, getRequestedFor(urlPathEqualTo("/api/works/7")).withHeader("User-Agent", equalTo(OpenAlexClient.USER_AGENT)));
  }

  @Test
  void theIdsOfALanguageArePagedByOffset() {
    StringBuilder page1 = new StringBuilder("{\"total\":102,\"results\":[");
    for (int i = 1; i <= 100; i++) page1.append(i > 1 ? "," : "").append("{\"id\":").append(i).append('}');
    page1.append("]}");
    wm.stubFor(get(urlPathEqualTo("/api/works")).withQueryParam("language", equalTo("zh")).withQueryParam("offset", equalTo("0"))
        .willReturn(okJson(page1.toString())));
    wm.stubFor(get(urlPathEqualTo("/api/works")).withQueryParam("language", equalTo("zh")).withQueryParam("offset", equalTo("100"))
        .willReturn(okJson("{\"total\":102,\"results\":[{\"id\":101},{\"id\":102}]}")));
    assertThat(client(null).ids("zh")).hasSize(102).startsWith(1L).endsWith(102L);
  }

  @Test
  void theJatsAbstractComesFromCrossrefAndAMissingOneIsRemembered() {
    wm.stubFor(get(urlPathEqualTo("/crossref/works/10.1/x"))
        .willReturn(okJson("{\"message\":{\"abstract\":\"<jats:p>An <jats:italic>Aus</jats:italic></jats:p>\"}}")));
    wm.stubFor(get(urlPathEqualTo("/crossref/works/10.1/y")).willReturn(okJson("{\"message\":{}}")));
    wm.stubFor(get(urlPathEqualTo("/crossref/works/10.1/z")).willReturn(notFound()));
    GarrulusClient c = client(dir);
    assertThat(c.jats("10.1/x")).isEqualTo("<jats:p>An <jats:italic>Aus</jats:italic></jats:p>");
    assertThat(c.jats("10.1/y")).isNull();
    assertThat(c.jats("10.1/z")).isNull();
    assertThat(c.jats(null)).isNull();
    client(dir).jats("10.1/y");
    wm.verify(1, getRequestedFor(urlPathEqualTo("/crossref/works/10.1/y")));
  }

  @Test
  void garrulusDocumentsAreRefetchedFromGarrulusAndTheOthersFromOpenAlex() {
    TextRefetcher openAlex = d -> "oa";
    TextRefetcher live = d -> "live";
    TextRefetcher r = new RoutingRefetcher(openAlex, live);
    assertThat(r.refetch(doc("garrulus:7"))).isEqualTo("live");
    assertThat(r.refetch(doc("openalex:W1"))).isEqualTo("oa");
  }

  private static GoldDocument doc(String id) {
    return new GoldDocument(id, "curated", "dev", "CC-BY", false, "x",
        new org.catalogueoflife.garrulus.finder.api.Document(id, "en", java.util.List.of(), java.util.Map.of()),
        java.util.List.of(), java.util.List.of(), java.util.List.of(), java.util.Set.of());
  }
}

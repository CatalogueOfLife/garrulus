package org.catalogueoflife.garrulus.indexer.content.route;

import static com.github.tomakehurst.wiremock.client.WireMock.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.catalogueoflife.garrulus.indexer.content.route.RouteTestSupport.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.github.tomakehurst.wiremock.junit5.WireMockRuntimeInfo;
import com.github.tomakehurst.wiremock.junit5.WireMockTest;
import java.time.Clock;
import java.time.Duration;
import java.util.List;
import org.catalogueoflife.garrulus.indexer.http.HttpProblem;
import org.catalogueoflife.garrulus.store.content.EuropePmcProbeMapper;
import org.junit.jupiter.api.Test;

@WireMockTest
class NcbiIdConverterTest {

  private final EuropePmcProbeMapper store = mock(EuropePmcProbeMapper.class);

  private NcbiIdConverter converter(WireMockRuntimeInfo w, String email) {
    return new NcbiIdConverter(http(), w.getHttpBaseUrl() + "/idconv/", true, email, store, Clock.systemUTC(),
        Duration.ofDays(3), 2000);
  }

  private static String found(String doi, String pmcid, long pmid) {
    return "{\"doi\":\"" + doi + "\",\"pmcid\":\"" + pmcid + "\",\"pmid\":" + pmid + ",\"requested-id\":\"" + doi
        + "\"}";
  }

  private static String missing(String doi) {
    return "{\"doi\":\"" + doi + "\",\"requested-id\":\"" + doi
        + "\",\"status\":\"error\",\"errmsg\":\"Identifier not found in PMC\"}";
  }

  private static void answer(String... records) {
    stubFor(get(urlPathEqualTo("/idconv/")).willReturn(aResponse().withHeader("Content-Type", "application/json")
        .withBody("{\"status\":\"ok\",\"records\":[" + String.join(",", records) + "]}")));
  }

  @Test
  void asksTheNextQueuedDoisAlongAndRemembersEveryAnswer(WireMockRuntimeInfo w) {
    when(store.upcoming(eq("RESOLVE_CONTENT"), any(), any(), anyInt(), anyInt())).thenReturn(List.of(
        new EuropePmcProbeMapper.Upcoming(2, "10.1234/b", false),
        new EuropePmcProbeMapper.Upcoming(3, "10.1234/a;odd", false))); // not batchable: left out
    answer(found("10.1234/A", "PMC1", 11), missing("10.1234/b"));
    NcbiIdConverter c = converter(w, "");

    assertThat(c.lookup(work(1L, "10.1234/A", null))).isEqualTo(new NcbiIdConverter.Ids("PMC1", "11"));
    assertThat(c.lookup(work(2L, "10.1234/B", null))).isEqualTo(NcbiIdConverter.Ids.NONE); // remembered miss

    verify(1, getRequestedFor(urlPathEqualTo("/idconv/")).withQueryParam("ids", equalTo("10.1234/A,10.1234/b"))
        .withQueryParam("idtype", equalTo("doi")).withQueryParam("format", equalTo("json"))
        .withQueryParam("tool", equalTo("garrulus")).withoutQueryParam("email"));
  }

  @Test
  void theEmailIsSentOnlyWhenConfigured(WireMockRuntimeInfo w) {
    answer(found("10.1/a", "PMC1", 1));
    converter(w, "ops@example.org").lookup(work(1L, "10.1/a", null));
    verify(getRequestedFor(urlPathEqualTo("/idconv/")).withQueryParam("email", equalTo("ops@example.org")));
  }

  @Test
  void aDoiWithACommaIsNotAsked(WireMockRuntimeInfo w) {
    assertThat(converter(w, "").lookup(work(1L, "10.1/a,b", null))).isEqualTo(NcbiIdConverter.Ids.NONE);
    verify(0, getRequestedFor(urlPathEqualTo("/idconv/")));
  }

  @Test
  void aWorkWithoutDoiIsNone(WireMockRuntimeInfo w) {
    assertThat(converter(w, "").lookup(work(1L, null, null))).isEqualTo(NcbiIdConverter.Ids.NONE);
    verify(0, getRequestedFor(urlPathEqualTo("/idconv/")));
  }

  @Test
  void aServerErrorIsRetryable(WireMockRuntimeInfo w) {
    stubFor(get(urlPathEqualTo("/idconv/")).willReturn(aResponse().withStatus(500)));
    assertThatThrownBy(() -> converter(w, "").lookup(work(1L, "10.1/a", null)))
        .isInstanceOfSatisfying(HttpProblem.class, p -> assertThat(p.retryable()).isTrue());
  }

  @Test
  void switchedOffOrWithoutUrlIsNotEnabled(WireMockRuntimeInfo w) {
    assertThat(new NcbiIdConverter(http(), w.getHttpBaseUrl(), false, null, null, Clock.systemUTC(),
        Duration.ofDays(3), 2000).enabled()).isFalse();
    assertThat(new NcbiIdConverter(http(), " ", true, null, null, Clock.systemUTC(), Duration.ofDays(3), 2000).enabled())
        .isFalse();
  }
}

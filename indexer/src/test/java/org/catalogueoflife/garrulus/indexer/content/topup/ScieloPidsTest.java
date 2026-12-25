package org.catalogueoflife.garrulus.indexer.content.topup;

import static com.github.tomakehurst.wiremock.client.WireMock.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.catalogueoflife.garrulus.indexer.content.route.RouteTestSupport.http;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.github.tomakehurst.wiremock.junit5.WireMockRuntimeInfo;
import com.github.tomakehurst.wiremock.junit5.WireMockTest;
import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;
import org.catalogueoflife.garrulus.indexer.crossref.CrossrefClient;
import org.catalogueoflife.garrulus.indexer.http.HttpProblem;
import org.catalogueoflife.garrulus.store.content.EuropePmcProbeMapper;
import org.junit.jupiter.api.Test;

@WireMockTest
class ScieloPidsTest {

  private static final Predicate<String> SCIELO = d -> d.startsWith("10.1590/");
  private static final String PID_A = "S1984-46702025000100400";
  private static final String PID_B = "S0100-204X2017001101109";

  private final EuropePmcProbeMapper store = mock(EuropePmcProbeMapper.class);

  private ScieloPids pids(WireMockRuntimeInfo w) {
    return new ScieloPids(new CrossrefClient(http(), null, w.getHttpBaseUrl()), store, Clock.systemUTC(), 2000);
  }

  private void queued(List<String> dois) {
    List<EuropePmcProbeMapper.Upcoming> l = new ArrayList<>();
    for (String d : dois) l.add(new EuropePmcProbeMapper.Upcoming(l.size() + 2, d, true));
    // further than the claims, and whether Europe PMC was asked or not
    when(store.upcoming(eq("RESOLVE_CONTENT"), any(), isNull(), eq(3000), eq(3000))).thenReturn(l);
  }

  private static String rec(String doi, String... ids) {
    return "{\"DOI\":\"" + doi + "\",\"alternative-id\":[" + (ids.length == 0 ? "" : "\"" + String.join("\",\"", ids) + "\"")
        + "]}";
  }

  @Test
  void asksTheQueuedScieloDoisAlongAndRemembersEveryAnswer(WireMockRuntimeInfo w) {
    queued(List.of("10.1590/B", "10.1234/other", "10.1590/c;odd", "10.1590/d", "10.1590/gone"));
    stubFor(get(urlPathEqualTo("/works")).willReturn(aResponse().withBody("{\"message\":{\"items\":["
        + rec("10.1590/a", "x", PID_A) + "," + rec("10.1590/b", PID_B) + "," + rec("10.1590/d", "no-pid") + "]}}")));
    ScieloPids p = pids(w);

    assertThat(p.pid("10.1590/A", SCIELO)).isEqualTo(PID_A);
    assertThat(p.pid("10.1590/b", SCIELO)).isEqualTo(PID_B);
    assertThat(p.pid("10.1590/d", SCIELO)).isNull();
    assertThat(p.pid("10.1590/gone", SCIELO)).isNull();

    verify(1, getRequestedFor(urlPathMatching("/works.*")));
    verify(1, getRequestedFor(urlPathEqualTo("/works"))
        .withQueryParam("filter", equalTo("doi:10.1590/A,doi:10.1590/B,doi:10.1590/d,doi:10.1590/gone"))
        .withQueryParam("select", equalTo("DOI,alternative-id")).withQueryParam("rows", equalTo("4")));
  }

  @Test
  void aBatchHasAHundredDoisAndLongOnesEndItEarlier(WireMockRuntimeInfo w) {
    stubFor(get(urlPathEqualTo("/works")).willReturn(aResponse().withBody("{\"message\":{\"items\":[]}}")));
    queued(java.util.stream.IntStream.range(0, 150).mapToObj(i -> "10.1590/b" + i).toList());
    pids(w).pid("10.1590/a", SCIELO);
    verify(1, getRequestedFor(urlPathEqualTo("/works")).withQueryParam("rows", equalTo("100")));

    queued(java.util.stream.IntStream.range(100, 200).mapToObj(i -> "10.1590/" + i + "x".repeat(89)).toList());
    pids(w).pid("10.1590/a", SCIELO); // 9 characters and 39 of 100
    verify(1, getRequestedFor(urlPathEqualTo("/works")).withQueryParam("rows", equalTo("40")));
  }

  @Test
  void aFailureIsNotRemembered(WireMockRuntimeInfo w) {
    queued(List.of("10.1590/b"));
    stubFor(get(urlPathEqualTo("/works")).willReturn(aResponse().withStatus(503).withHeader("Retry-After", "0")));
    ScieloPids p = pids(w);
    assertThatThrownBy(() -> p.pid("10.1590/a", SCIELO)).isInstanceOf(HttpProblem.class);

    stubFor(get(urlPathEqualTo("/works")).willReturn(aResponse()
        .withBody("{\"message\":{\"items\":[" + rec("10.1590/a", PID_A) + "]}}")));
    assertThat(p.pid("10.1590/a", SCIELO)).isEqualTo(PID_A);
  }
}

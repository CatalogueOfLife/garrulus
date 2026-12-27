package org.catalogueoflife.garrulus.indexer.content.route;

import static com.github.tomakehurst.wiremock.client.WireMock.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.catalogueoflife.garrulus.indexer.content.route.RouteTestSupport.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.when;

import com.github.tomakehurst.wiremock.junit5.WireMockRuntimeInfo;
import com.github.tomakehurst.wiremock.junit5.WireMockTest;
import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import org.catalogueoflife.garrulus.store.content.EuropePmcProbeMapper;
import org.catalogueoflife.garrulus.store.content.EuropePmcProbeRow;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

@WireMockTest
class EuropePmcProbeTest {

  private final EuropePmcProbeMapper store = mock(EuropePmcProbeMapper.class);

  private EuropePmcProbe probe(WireMockRuntimeInfo w) {
    return new EuropePmcProbe(http(), w.getHttpBaseUrl(), store, Clock.systemUTC(), Duration.ofDays(3), 2000);
  }

  private static String row(String doi, String pmcid, String pmid, String oa, String abs) {
    return "{\"doi\":\"" + doi + "\"" + (pmcid == null ? "" : ",\"pmcid\":\"" + pmcid + "\"")
        + (pmid == null ? "" : ",\"pmid\":\"" + pmid + "\"") + ",\"isOpenAccess\":\"" + oa + "\""
        + (abs == null ? "" : ",\"abstractText\":\"" + abs + "\"") + "}";
  }

  private static void answer(int hitCount, String... rows) {
    stubFor(get(urlPathEqualTo("/rest/search")).willReturn(aResponse().withHeader("Content-Type", "application/json")
        .withBody("{\"hitCount\":" + hitCount + ",\"resultList\":{\"result\":[" + String.join(",", rows) + "]}}")));
  }

  private List<EuropePmcProbeRow> stored() {
    ArgumentCaptor<EuropePmcProbeRow> c = ArgumentCaptor.forClass(EuropePmcProbeRow.class);
    org.mockito.Mockito.verify(store, org.mockito.Mockito.atLeast(0)).upsert(c.capture());
    return new ArrayList<>(c.getAllValues());
  }

  @Test
  void asksTheNextQueuedDoisAlongInOneSearch(WireMockRuntimeInfo w) {
    when(store.upcoming(eq("RESOLVE_CONTENT"), any(), any(), anyInt(), anyInt())).thenReturn(List.of(
        new EuropePmcProbeMapper.Upcoming(2, "10.1234/b", false),
        new EuropePmcProbeMapper.Upcoming(3, "10.1234/c", true),
        new EuropePmcProbeMapper.Upcoming(4, "10.1234/a\"odd", false))); // cannot stand in quotes: left out
    answer(3, row("10.1234/a", "PMC1", "11", "Y", "<p>A</p>"), row("10.1234/c", null, "33", "N", "<p>C</p>"),
        row("10.1234/C", "PMC3", null, "N", null));

    EuropePmcProbe.Answer a = probe(w).probe(work(1L, "10.1234/A", null));

    assertThat(a).isEqualTo(new EuropePmcProbe.Answer(true, "PMC1", "11", true, "<p>A</p>"));
    verify(1, getRequestedFor(urlPathEqualTo("/rest/search"))
        .withQueryParam("query", equalTo("DOI:\"10.1234/A\" OR DOI:\"10.1234/b\" OR DOI:\"10.1234/c\""))
        .withQueryParam("resultType", equalTo("core")));
    assertThat(stored()).containsExactlyInAnyOrder(
        new EuropePmcProbeRow("10.1234/a", true, "PMC1", "11", true, "<p>A</p>", null),
        new EuropePmcProbeRow("10.1234/b", false, null, null, false, null, null), // a miss
        // closed PMCID, and the work has an abstract: Europe PMC's is not kept
        new EuropePmcProbeRow("10.1234/c", true, "PMC3", "33", false, null, null));
  }

  private static final String SICI = "10.1002/(SICI)1096-8644(199812)107:4<417::AID-AJPA4>3.0.CO;2-B";
  private static final String BRACKETS = "10.1016/s1471-4922(00)01855-9";

  /**
   * Old DOIs have brackets, semicolons and angle signs. Asked alone, those of a large publisher waited at the head of the
   * queue for their turn and took every place of the look-ahead: 2 works a search instead of 50.
   */
  @Test
  void oldDoisAreAskedAlongAndAskOthersAlong(WireMockRuntimeInfo w) {
    when(store.upcoming(eq("RESOLVE_CONTENT"), any(), any(), anyInt(), anyInt())).thenReturn(List.of(
        new EuropePmcProbeMapper.Upcoming(2, BRACKETS, false), new EuropePmcProbeMapper.Upcoming(3, "10.1234/b", false)));
    answer(2, row(SICI.toLowerCase(), null, "11", "N", null), row(BRACKETS, null, "22", "N", null));

    EuropePmcProbe.Answer a = probe(w).probe(work(1L, SICI, null));

    assertThat(a.pmid()).isEqualTo("11");
    verify(1, getRequestedFor(urlPathEqualTo("/rest/search")));
    verify(getRequestedFor(urlPathEqualTo("/rest/search")).withQueryParam("query",
        equalTo("DOI:\"" + SICI + "\" OR DOI:\"" + BRACKETS + "\" OR DOI:\"10.1234/b\"")));
    assertThat(stored()).extracting(EuropePmcProbeRow::key, EuropePmcProbeRow::pmid).containsExactlyInAnyOrder(
        org.assertj.core.groups.Tuple.tuple(SICI.toLowerCase(), "11"), org.assertj.core.groups.Tuple.tuple(BRACKETS, "22"),
        org.assertj.core.groups.Tuple.tuple("10.1234/b", null));
  }

  /** A search refused for one of its DOIs is asked again without the odd ones, those one by one. */
  @Test
  void aRefusedSearchIsAskedAgainInParts(WireMockRuntimeInfo w) {
    when(store.upcoming(eq("RESOLVE_CONTENT"), any(), any(), anyInt(), anyInt())).thenReturn(List.of(
        new EuropePmcProbeMapper.Upcoming(2, BRACKETS, false), new EuropePmcProbeMapper.Upcoming(3, "10.1234/b", false)));
    answer(1, row("10.1234/a", null, "11", "N", null));
    stubFor(get(urlPathEqualTo("/rest/search")).withQueryParam("query", containing("(00)"))
        .willReturn(aResponse().withStatus(400)));

    assertThat(probe(w).probe(work(1L, "10.1234/a", null)).pmid()).isEqualTo("11");

    verify(3, getRequestedFor(urlPathEqualTo("/rest/search")));
    verify(1, getRequestedFor(urlPathEqualTo("/rest/search"))
        .withQueryParam("query", equalTo("DOI:\"10.1234/a\" OR DOI:\"10.1234/b\"")));
    verify(1, getRequestedFor(urlPathEqualTo("/rest/search")).withQueryParam("query", equalTo("DOI:\"" + BRACKETS + "\"")));
    assertThat(stored()).extracting(EuropePmcProbeRow::key).containsExactlyInAnyOrder("10.1234/a", "10.1234/b");
  }

  @Test
  void aBatchHasFiftyDoisAndLongOnesEndItEarlier(WireMockRuntimeInfo w) {
    answer(0);
    upcoming(80, "10.1234/b");
    probe(w).probe(work(1L, "10.1234/a", null));
    assertThat(stored()).hasSize(EuropePmcProbe.BATCH).extracting(EuropePmcProbeRow::key).contains("10.1234/a", "10.1234/b48")
        .doesNotContain("10.1234/b49");

    org.mockito.Mockito.clearInvocations(store);
    upcoming(80, "10.1234/" + "x".repeat(191)); // 200 characters or more each: 14 of them and the work's own
    probe(w).probe(work(1L, "10.1234/a", null));
    assertThat(stored()).hasSize(15);
  }

  /** Claims take turns by publisher among the first 2000 tasks: the DOIs behind them must be looked at too. */
  @Test
  void looksFurtherThanTheClaims(WireMockRuntimeInfo w) {
    answer(0);
    probe(w).probe(work(1L, "10.1234/a", null));
    org.mockito.Mockito.verify(store).upcoming(eq("RESOLVE_CONTENT"), any(), any(), eq(3000), eq(100));
  }

  private void upcoming(int n, String prefix) {
    when(store.upcoming(eq("RESOLVE_CONTENT"), any(), any(), anyInt(), anyInt())).thenReturn(
        java.util.stream.IntStream.range(0, n).mapToObj(i -> new EuropePmcProbeMapper.Upcoming(10 + i, prefix + i, false))
            .toList());
  }

  @Test
  void aFeedAbstractDoesNotStopEuropePmcsAbstractBeingKept(WireMockRuntimeInfo w) {
    answer(1, row("10.1234/a", "PMC1", "11", "Y", "<p>A</p>"));
    org.catalogueoflife.garrulus.store.work.Work feedOnly = new org.catalogueoflife.garrulus.store.work.Work(1L, null,
        "10.1234/a", null, "T", null, null, null, null, null, null, null, null, null, null, null, null, null, "LIVE", null,
        null, null, null, null, null, null, "<jats:p>teaser</jats:p>", null, null, null, "FEED", "FEED", null);

    EuropePmcProbe.Answer a = probe(w).probe(feedOnly);

    assertThat(a.abstractHtml()).isEqualTo("<p>A</p>");
    assertThat(stored()).containsExactly(new EuropePmcProbeRow("10.1234/a", true, "PMC1", "11", true, "<p>A</p>", null));
  }

  @Test
  void aFreshAnswerAsksNothing(WireMockRuntimeInfo w) {
    when(store.get(eq("10.1234/a"), any())).thenReturn(new EuropePmcProbeRow("10.1234/a", true, "PMC1", null, true, null,
        null));
    assertThat(probe(w).probe(work(1L, "10.1234/a", null)).pmcid()).isEqualTo("PMC1");
    verify(0, getRequestedFor(urlPathEqualTo("/rest/search")));
    org.mockito.Mockito.verify(store, never()).upcoming(anyString(), any(), any(), anyInt(), anyInt());
  }

  @Test
  void aCutPageKeepsNoMissesAndAsksItsOwnDoiAgainAlone(WireMockRuntimeInfo w) {
    when(store.upcoming(eq("RESOLVE_CONTENT"), any(), any(), anyInt(), anyInt())).thenReturn(List.of(
        new EuropePmcProbeMapper.Upcoming(2, "10.1234/b", false)));
    answer(500, row("10.1234/b", "PMC2", null, "Y", null)); // more hits than the page holds, 10.1234/a not among them
    stubFor(get(urlPathEqualTo("/rest/search")).withQueryParam("query", equalTo("DOI:\"10.1234/a\""))
        .willReturn(aResponse().withHeader("Content-Type", "application/json")
            .withBody("{\"hitCount\":1,\"resultList\":{\"result\":[" + row("10.1234/a", "PMC1", null, "Y", null)
                + "]}}")));

    EuropePmcProbe.Answer a = probe(w).probe(work(1L, "10.1234/a", null));

    assertThat(a.pmcid()).isEqualTo("PMC1"); // from the second search, for 10.1234/a alone
    verify(2, getRequestedFor(urlPathEqualTo("/rest/search")));
    // the cut page kept no miss, only what it found; the search alone was answered in full
    assertThat(stored()).extracting(EuropePmcProbeRow::key).containsExactly("10.1234/b", "10.1234/a");
  }

  @Test
  void withoutAStoreEachDoiIsAskedAlone(WireMockRuntimeInfo w) {
    answer(0);
    EuropePmcProbe.Answer a = new EuropePmcProbe(http(), w.getHttpBaseUrl()).probe(work(1L, "10.1234/a", null));
    assertThat(a).isEqualTo(EuropePmcProbe.Answer.NONE);
    verify(1, getRequestedFor(urlPathEqualTo("/rest/search")).withQueryParam("query", equalTo("DOI:\"10.1234/a\"")));
  }

  @Test
  void aWorkWithoutDoiIsNone(WireMockRuntimeInfo w) {
    assertThat(probe(w).probe(work(1L, null, "PMC1"))).isEqualTo(EuropePmcProbe.Answer.NONE);
    verify(0, getRequestedFor(urlPathEqualTo("/rest/search")));
  }
}

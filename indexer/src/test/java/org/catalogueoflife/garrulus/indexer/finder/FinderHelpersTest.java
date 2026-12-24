package org.catalogueoflife.garrulus.indexer.finder;

import static com.github.tomakehurst.wiremock.client.WireMock.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;

import com.github.tomakehurst.wiremock.client.ResponseDefinitionBuilder;
import com.github.tomakehurst.wiremock.junit5.WireMockRuntimeInfo;
import com.github.tomakehurst.wiremock.junit5.WireMockTest;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import org.catalogueoflife.garrulus.finder.api.Block;
import org.catalogueoflife.garrulus.finder.api.BlockType;
import org.catalogueoflife.garrulus.finder.api.Document;
import org.catalogueoflife.garrulus.finder.api.Evidence;
import org.catalogueoflife.garrulus.finder.api.FinderInfo;
import org.catalogueoflife.garrulus.finder.api.FinderJson;
import org.catalogueoflife.garrulus.finder.api.FinderOptions;
import org.catalogueoflife.garrulus.finder.api.FinderResult;
import org.catalogueoflife.garrulus.finder.api.Generator;
import org.catalogueoflife.garrulus.finder.api.Mention;
import org.catalogueoflife.garrulus.finder.api.NameFinder;
import org.catalogueoflife.garrulus.finder.api.NameKind;
import org.junit.jupiter.api.Test;

/** A helper answers for long documents only while it is the same finder; everything else is left to the in-process one (null). */
@WireMockTest
class FinderHelpersTest {

  private static final FinderInfo INFO = new FinderInfo("pipeline", "1", "cfg", "100");
  private static final Document LONG = document("x".repeat(1000));

  /** A clock the test moves. */
  static final class Ticking extends Clock {
    Instant now = Instant.parse("2026-12-24T12:00:00Z");

    @Override
    public ZoneId getZone() {
      return ZoneOffset.UTC;
    }

    @Override
    public Clock withZone(ZoneId zone) {
      return this;
    }

    @Override
    public Instant instant() {
      return now;
    }
  }

  /** The in-process finder: reads one name in the check text and is never asked for anything else here. */
  static class Local implements NameFinder {
    FinderInfo info = INFO;

    @Override
    public FinderInfo info() {
      return info;
    }

    @Override
    public FinderResult find(Document doc, FinderOptions opts) {
      assertThat(doc).isSameAs(FinderHelpers.CHECK);
      return result(info, "check", 1.234567890123456, Generator.GNFINDER, Generator.ITALIC);
    }
  }

  private final Ticking clock = new Ticking();
  private final Local local = new Local();

  private static Document document(String text) {
    return new Document("work:1", "en", List.of(new Block("b1", BlockType.PARAGRAPH, 0, text, List.of(), List.of())), Map.of());
  }

  private static FinderResult result(FinderInfo info, String name, double odds, Generator... generators) {
    return new FinderResult(info, List.of(new Mention("m1", "b1", 0, 4, name, name, NameKind.UNINOMIAL, null, null, null, 0.9,
        new Evidence(new LinkedHashSet<>(List.of(generators)), odds, null), null, null, null)), null, null, null, Map.of("ms", name));
  }

  private static ResponseDefinitionBuilder json(FinderResult r) {
    return okJson(FinderJson.mapper().writeValueAsString(r));
  }

  private static void check(ResponseDefinitionBuilder answer) {
    stubFor(post("/v1/find").withRequestBody(matchingJsonPath("$.document.id", equalTo("helper-check"))).willReturn(answer));
  }

  private static void work(ResponseDefinitionBuilder answer) {
    stubFor(post("/v1/find").withRequestBody(matchingJsonPath("$.document.id", equalTo("work:1"))).willReturn(answer));
  }

  /** The same reading as {@link Local}'s, as another machine sends it: other set order, other last digit. */
  private static ResponseDefinitionBuilder sameReading(FinderInfo info) {
    return json(result(info, "check", 1.2345678901234562, Generator.ITALIC, Generator.GNFINDER));
  }

  private FinderHelpers helpers(WireMockRuntimeInfo w, int places) {
    return new FinderHelpers(w.getHttpBaseUrl() + "=" + places, "", "s3cret", 1000, Duration.ofSeconds(2), clock);
  }

  private String found(FinderHelpers h, Document doc) {
    FinderResult r = h.find(local, doc, FinderOptions.defaults());
    return r == null ? null : r.mentions().getFirst().name();
  }

  private static int calls(String document) {
    return findAll(postRequestedFor(urlEqualTo("/v1/find")).withRequestBody(matchingJsonPath("$.document.id", equalTo(document)))).size();
  }

  @Test
  void aLongDocumentGoesToAHelperThatIsTheSameFinder(WireMockRuntimeInfo w) {
    check(sameReading(INFO));
    work(json(result(INFO, "helper", 1, Generator.GNFINDER)));
    FinderHelpers h = helpers(w, 1);
    assertThat(found(h, document("x".repeat(999)))).as("too short for the round trip").isNull();
    verify(0, postRequestedFor(anyUrl()));

    assertThat(found(h, LONG)).isEqualTo("helper");
    assertThat(found(h, LONG)).isEqualTo("helper");
    assertThat(calls("helper-check")).as("checked once").isEqualTo(1);
    verify(2, postRequestedFor(urlEqualTo("/v1/find")).withHeader("Authorization", equalTo("Bearer s3cret"))
        .withRequestBody(matchingJsonPath("$.document.id", equalTo("work:1")))
        .withRequestBody(matchingJsonPath("$.expect.version", equalTo("1")))
        .withRequestBody(matchingJsonPath("$.expect.configHash", equalTo("cfg")))
        .withRequestBody(matchingJsonPath("$.expect.dictionaryKey", equalTo("100"))));

    clock.now = clock.now.plus(FinderHelpers.FRESH); // silent for a minute: it may sleep by now
    assertThat(found(h, LONG)).isEqualTo("helper");
    assertThat(calls("helper-check")).isEqualTo(2);
  }

  @Test
  void aNewDictionaryIsCheckedAgain(WireMockRuntimeInfo w) {
    check(sameReading(INFO));
    work(json(result(INFO, "helper", 1, Generator.GNFINDER)));
    FinderHelpers h = helpers(w, 1);
    assertThat(found(h, LONG)).isEqualTo("helper");
    local.info = new FinderInfo("pipeline", "1", "cfg", "200"); // BUILD_DICTIONARY exchanged it; the helper still has 100
    assertThat(found(h, LONG)).isNull();
    assertThat(calls("work:1")).as("the document is not sent").isEqualTo(1);

    clock.now = clock.now.plus(FinderHelpers.REST);
    check(sameReading(local.info));
    work(json(result(local.info, "helper", 1, Generator.GNFINDER)));
    assertThat(found(h, LONG)).isEqualTo("helper");
  }

  @Test
  void anotherFinderIsNeverUsed(WireMockRuntimeInfo w) {
    work(json(result(INFO, "helper", 1, Generator.GNFINDER)));
    // says 409; another info; the same info, but other names or odds in the check text (another gnfinder or build)
    List<ResponseDefinitionBuilder> answers = List.of(aResponse().withStatus(409),
        sameReading(new FinderInfo("pipeline", "2", "cfg", "100")),
        json(result(INFO, "other", 1.234567890123456, Generator.GNFINDER, Generator.ITALIC)),
        json(result(INFO, "check", 1.2346, Generator.GNFINDER, Generator.ITALIC)));
    for (ResponseDefinitionBuilder a : answers) {
      check(a);
      assertThat(found(helpers(w, 1), LONG)).isNull();
    }
    assertThat(calls("helper-check")).isEqualTo(4);
    assertThat(calls("work:1")).isZero();
  }

  @Test
  void anAnswerOfAnotherFinderIsDropped(WireMockRuntimeInfo w) {
    check(sameReading(INFO));
    work(json(result(new FinderInfo("pipeline", "1", "cfg", "200"), "helper", 1, Generator.GNFINDER)));
    assertThat(found(helpers(w, 1), LONG)).isNull();
  }

  @Test
  void aHelperThatFailsRestsAndIsTriedAgain(WireMockRuntimeInfo w) {
    FinderHelpers h = helpers(w, 1);
    check(aResponse().withStatus(503));
    assertThat(found(h, LONG)).isNull();
    assertThat(found(h, LONG)).isNull();
    assertThat(calls("helper-check")).as("it rests").isEqualTo(1);

    clock.now = clock.now.plus(FinderHelpers.REST);
    check(sameReading(INFO));
    work(aResponse().withStatus(500)); // also a failure on one document
    assertThat(found(h, LONG)).isNull();
    assertThat(found(h, LONG)).isNull();
    assertThat(calls("work:1")).isEqualTo(1);

    clock.now = clock.now.plus(FinderHelpers.REST);
    work(json(result(INFO, "helper", 1, Generator.GNFINDER)));
    assertThat(found(h, LONG)).isEqualTo("helper");
  }

  @Test
  void aMachineThatFallsAsleepCostsABoundedWait(WireMockRuntimeInfo w) {
    check(sameReading(INFO));
    work(json(result(INFO, "helper", 1, Generator.GNFINDER)).withFixedDelay(30_000));
    long start = System.nanoTime();
    assertThat(found(helpers(w, 1), LONG)).isNull();
    assertThat(Duration.ofNanos(System.nanoTime() - start)).isLessThan(Duration.ofSeconds(10));
  }

  @Test
  void aBusyHelperIsPassedOverWithoutARest(WireMockRuntimeInfo w) {
    check(sameReading(INFO));
    work(aResponse().withStatus(429));
    FinderHelpers h = helpers(w, 1);
    assertThat(found(h, LONG)).isNull();
    work(json(result(INFO, "helper", 1, Generator.GNFINDER)).withFixedDelay(1000));
    CompletableFuture<String> first = CompletableFuture.supplyAsync(() -> found(h, LONG));
    await().until(() -> calls("work:1") == 2);
    assertThat(found(h, LONG)).as("its one place is taken").isNull();
    assertThat(first.join()).isEqualTo("helper");
    assertThat(calls("work:1")).isEqualTo(2);
  }

  @Test
  void theInProcessFinderBeingDownIsNoFaultOfTheHelper(WireMockRuntimeInfo w) {
    check(sameReading(INFO));
    work(json(result(INFO, "helper", 1, Generator.GNFINDER)));
    FinderHelpers h = helpers(w, 1);
    Local down = new Local() {
      @Override
      public FinderResult find(Document doc, FinderOptions opts) {
        throw new IllegalStateException("gnfinder is down");
      }
    };
    assertThat(h.find(down, LONG, FinderOptions.defaults())).isNull();
    verify(0, postRequestedFor(anyUrl()));
    assertThat(found(h, LONG)).isEqualTo("helper");
  }

  @Test
  void aFinderServiceForEverythingLeavesTheHelpersOut(WireMockRuntimeInfo w) {
    FinderHelpers h = new FinderHelpers(w.getHttpBaseUrl() + "=1", w.getHttpBaseUrl(), "", 0, Duration.ofSeconds(2), clock);
    assertThat(found(h, LONG)).isNull();
    verify(0, anyRequestedFor(anyUrl()));
  }

  @Test
  void theListIsReadStrictly() {
    assertThat(FinderHelpers.parse(" http://127.0.0.1:18095=4, https://h.example/finder/=2,"))
        .containsExactly(Map.entry("http://127.0.0.1:18095", 4), Map.entry("https://h.example/finder/", 2));
    for (String bad : new String[] {"http://127.0.0.1:18095", "127.0.0.1:18095=4", "http://h=0", "http://h=x", "=4"}) {
      assertThatThrownBy(() -> FinderHelpers.parse(bad)).as(bad).isInstanceOf(IllegalArgumentException.class)
          .hasMessageContaining("garrulus.finder.helpers");
    }
  }
}

package org.catalogueoflife.garrulus.finder.remote;

import static com.github.tomakehurst.wiremock.client.WireMock.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;

import com.github.tomakehurst.wiremock.junit5.WireMockRuntimeInfo;
import com.github.tomakehurst.wiremock.junit5.WireMockTest;
import org.catalogueoflife.garrulus.finder.api.*;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URI;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Map;

@WireMockTest
class RemoteNameFinderTest {
  private static final Document DOC = new Document("d1", "en",
      List.of(new Block("b1", BlockType.PARAGRAPH, 0, "Carabus nigrus", List.of(), List.of())), Map.of());

  private static RemoteNameFinder finder(WireMockRuntimeInfo wm) {
    return new RemoteNameFinder(URI.create(wm.getHttpBaseUrl() + "/"), HttpClient.newHttpClient());
  }

  @Test
  void infoIsFetchedOnceAndSendsTheUserAgent(WireMockRuntimeInfo wm) {
    stubFor(get("/v1/info").willReturn(okJson("{\"name\":\"pipeline\",\"version\":\"1\",\"configHash\":\"h\"}")));
    RemoteNameFinder f = finder(wm);
    assertThat(f.info().name()).isEqualTo("pipeline");
    assertThat(f.info().dictionaryKey()).isNull();
    f.info();
    verify(1, getRequestedFor(urlEqualTo("/v1/info"))
        .withHeader("User-Agent", matching("Garrulus/\\S+ \\(\\+https://www\\.catalogueoflife\\.org\\)")));
  }

  @Test
  void findPostsTheRequestAndParsesTheResult(WireMockRuntimeInfo wm) {
    stubFor(post("/v1/find").willReturn(okJson(
        "{\"info\":{\"name\":\"x\",\"version\":\"1\",\"configHash\":\"h\"},\"mentions\":[],\"acts\":[],\"contexts\":[],\"rejected\":[],\"diagnostics\":{}}")));
    FinderResult r = finder(wm).find(DOC, new FinderOptions(true, null));
    assertThat(r.info().name()).isEqualTo("x");
    verify(postRequestedFor(urlEqualTo("/v1/find")).withHeader("Content-Type", equalTo("application/json"))
        .withRequestBody(matchingJsonPath("$.document.id", equalTo("d1")))
        .withRequestBody(matchingJsonPath("$.options.includeRejected", equalTo("true"))));
  }

  @Test
  void nonOkStatusThrowsWithStatusAndBody(WireMockRuntimeInfo wm) {
    stubFor(post("/v1/find").willReturn(aResponse().withStatus(503).withBody("{\"error\":\"gnfinder is not available\"}")));
    assertThatThrownBy(() -> finder(wm).find(DOC, FinderOptions.defaults()))
        .isInstanceOf(IllegalStateException.class).hasMessageContaining("503").hasMessageContaining("gnfinder is not available");
  }

  @Test
  void only502To504AreUnavailable(WireMockRuntimeInfo wm) {
    for (int status : new int[] {502, 503, 504}) {
      stubFor(post("/v1/find").willReturn(aResponse().withStatus(status).withBody("{}")));
      assertThatThrownBy(() -> finder(wm).find(DOC, FinderOptions.defaults()))
          .isInstanceOf(FinderUnavailableException.class).hasMessageContaining("HTTP " + status);
    }
    for (int status : new int[] {400, 404, 500}) {
      stubFor(post("/v1/find").willReturn(aResponse().withStatus(status).withBody("{}")));
      assertThatThrownBy(() -> finder(wm).find(DOC, FinderOptions.defaults()))
          .isInstanceOf(IllegalStateException.class).isNotInstanceOf(FinderUnavailableException.class)
          .hasMessageContaining("HTTP " + status);
    }
  }

  @Test
  void theExpectedFinderAndTheTokenAreSent(WireMockRuntimeInfo wm) {
    stubFor(post("/v1/find").willReturn(aResponse().withStatus(409).withBody("{\"error\":\"dictionaryKey 2\"}")));
    RemoteNameFinder f = new RemoteNameFinder(URI.create(wm.getHttpBaseUrl()), HttpClient.newHttpClient(), "s3cret");
    assertThatThrownBy(() -> f.find(DOC, null, new FinderInfo("pipeline", "1", "h", "1"), Duration.ofSeconds(5)))
        .isInstanceOf(FinderMismatchException.class).hasMessageContaining("dictionaryKey 2");
    verify(postRequestedFor(urlEqualTo("/v1/find")).withHeader("Authorization", equalTo("Bearer s3cret"))
        .withRequestBody(matchingJsonPath("$.expect.dictionaryKey", equalTo("1")))
        .withRequestBody(matchingJsonPath("$.expect.configHash", equalTo("h"))));
    stubFor(post("/v1/find").willReturn(aResponse().withStatus(429)));
    assertThatThrownBy(() -> finder(wm).find(DOC, null)).isInstanceOf(FinderBusyException.class);
    verify(postRequestedFor(urlEqualTo("/v1/find")).withoutHeader("Authorization"));
  }

  @Test
  void theTimeoutAlsoEndsAnAnswerThatStopsHalfWay() throws Exception {
    // headers and a part of the body, then nothing: a laptop that fell asleep. The client's own request timeout has ended
    try (ServerSocket server = new ServerSocket(0)) {
      Thread.ofVirtual().start(() -> {
        try {
          Socket s = server.accept();
          s.getInputStream().read(new byte[8192]);
          s.getOutputStream().write("HTTP/1.1 200 OK\r\nContent-Length: 1000\r\n\r\n{\"info\":".getBytes(StandardCharsets.US_ASCII));
          s.getOutputStream().flush();
        } catch (IOException e) {
          throw new UncheckedIOException(e);
        }
      });
      RemoteNameFinder f = new RemoteNameFinder(URI.create("http://127.0.0.1:" + server.getLocalPort()));
      assertTimeoutPreemptively(Duration.ofSeconds(10),
          () -> assertThatThrownBy(() -> f.find(DOC, null, null, Duration.ofSeconds(1)))
              .isInstanceOf(IllegalStateException.class).isNotInstanceOf(FinderUnavailableException.class)
              .hasMessageContaining("within 1 s"));
    }
  }

  @Test
  void aRefusedConnectionIsUnavailable() throws Exception {
    int port;
    try (java.net.ServerSocket s = new java.net.ServerSocket(0)) {
      port = s.getLocalPort();
    }
    assertThatThrownBy(() -> new RemoteNameFinder(URI.create("http://localhost:" + port)).find(DOC, FinderOptions.defaults()))
        .isInstanceOf(FinderUnavailableException.class);
  }

  @Test
  void aConnectionBrokenAfterTheRequestIsAFailureOfTheDocument(WireMockRuntimeInfo wm) {
    stubFor(post("/v1/find").willReturn(aResponse().withFault(
        com.github.tomakehurst.wiremock.http.Fault.CONNECTION_RESET_BY_PEER)));
    assertThatThrownBy(() -> finder(wm).find(DOC, FinderOptions.defaults()))
        .isInstanceOf(IllegalStateException.class).isNotInstanceOf(FinderUnavailableException.class);
  }
}

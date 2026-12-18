package org.catalogueoflife.garrulus.indexer.http.challenge;

import static org.junit.jupiter.api.Assertions.*;

import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.HexFormat;
import java.util.OptionalLong;
import org.catalogueoflife.garrulus.indexer.TestHttpClients;
import org.catalogueoflife.garrulus.indexer.http.PoliteHttp;
import org.junit.jupiter.api.Test;

/**
 * The solver against the challenge page recorded from Anubis v1.29.0 (the pinned version of {@code AnubisIT}):
 * difficulty 4, algorithm {@code fast}.
 */
class AnubisSolverTest {

  private static final URI PAGE = URI.create("https://www.zobodat.at/some/page?x=1");
  private static final String RANDOM =
      "6e5be2271a498e2d5625d48a975cf19725c90e28b65790c15f1c255ceb03324be4d19f7648b778c23502434fc785eda53e6119ccdaf87c54755fcd472709b419";

  static String recorded() throws IOException {
    try (var in = AnubisSolverTest.class.getResourceAsStream("/anubis/v1.29.0-challenge.html")) {
      return new String(in.readAllBytes(), StandardCharsets.UTF_8);
    }
  }

  private static PoliteHttp unusedHttp() {
    return PoliteHttp.withDefaults(TestHttpClients.production());
  }

  @Test
  void recognisesTheChallengePageAndReadsIt() throws Exception {
    String html = recorded();
    assertTrue(AnubisSolver.isChallengePage(html));
    assertFalse(AnubisSolver.isChallengePage("<html><body>Plain page</body></html>"));
    var c = AnubisSolver.parse(html);
    assertNotNull(c);
    assertEquals("01a2897f-d8c3-7d28-8574-1970e0613cda", c.id());
    assertEquals(RANDOM, c.randomData());
    assertEquals("fast", c.algorithm());
    assertEquals("fast", c.method());
    assertEquals(4, c.difficulty());
    assertTrue(c.extensions().isEmpty());
    assertEquals("", c.basePrefix());
    assertEquals("", c.publicUrl());
  }

  @Test
  void findsNonce() throws Exception {
    OptionalLong nonce = AnubisSolver.findNonce(RANDOM, 4, Duration.ofSeconds(30));
    assertTrue(nonce.isPresent());
    assertEquals(121648, nonce.getAsLong()); // what the recorded challenge's first valid nonce is
    String hex = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
        .digest((RANDOM + nonce.getAsLong()).getBytes(StandardCharsets.UTF_8)));
    assertTrue(hex.startsWith("0000"), hex);
    // an odd difficulty: the fifth hex digit is zero as well
    long odd = AnubisSolver.findNonce(RANDOM, 5, Duration.ofSeconds(30)).orElseThrow();
    String hex5 = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
        .digest((RANDOM + odd).getBytes(StandardCharsets.UTF_8)));
    assertTrue(hex5.startsWith("00000"), hex5);
    assertEquals(hex, HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
        .digest((RANDOM + 121648).getBytes(StandardCharsets.UTF_8))));
  }

  @Test
  void respectsTimeLimit() {
    long t0 = System.nanoTime();
    // 16^12 hashes: never found, the limit ends it
    assertTrue(AnubisSolver.findNonce(RANDOM, 12, Duration.ofMillis(200)).isEmpty());
    assertTrue(Duration.ofNanos(System.nanoTime() - t0).compareTo(Duration.ofSeconds(5)) < 0);
  }

  @Test
  void interruptEndsTheSearch() {
    Thread.currentThread().interrupt();
    try {
      assertTrue(AnubisSolver.findNonce(RANDOM, 12, Duration.ofMinutes(5)).isEmpty());
    } finally {
      Thread.interrupted();
    }
  }

  @Test
  void aSearchPastTheLimitIsFailed() throws Exception {
    AnubisSolver s = new AnubisSolver(Duration.ofMillis(100), 12);
    String html = recorded().replace("\"difficulty\":4}", "\"difficulty\":12}");
    var r = s.attempt(PAGE, html, unusedHttp(), null);
    assertEquals(AnubisSolver.Outcome.FAILED, r.outcome());
  }

  @Test
  void unknownThingsAreUnsupportedAndSendNothing() throws Exception {
    AnubisSolver s = new AnubisSolver();
    String html = recorded();
    assertEquals(AnubisSolver.Outcome.UNSUPPORTED,
        s.solve(PAGE, html.replace("\"algorithm\":\"fast\"", "\"algorithm\":\"preact\""), unusedHttp()));
    assertEquals(AnubisSolver.Outcome.UNSUPPORTED,
        s.solve(PAGE, html.replace("\"extensions\":null", "\"extensions\":[\"css-load\"]"), unusedHttp()));
    // above the difficulty limit
    assertEquals(AnubisSolver.Outcome.UNSUPPORTED,
        s.solve(PAGE, html.replace("\"difficulty\":4}", "\"difficulty\":9}"), unusedHttp()));
    // a deny or error page of Anubis has the version script but no challenge
    String deny = "<html><script id=\"anubis_version\" type=\"application/json\">\"v1.29.0\"\n</script></html>";
    assertTrue(AnubisSolver.isChallengePage(deny));
    assertNull(AnubisSolver.parse(deny));
    assertEquals(AnubisSolver.Outcome.UNSUPPORTED, s.solve(PAGE, deny, unusedHttp()));
    // an auth-request deployment (public URL) and a hostile base prefix
    assertEquals(AnubisSolver.Outcome.UNSUPPORTED, s.solve(PAGE, html.replace(
        "<script id=\"anubis_public_url\" type=\"application/json\">\"\"", "<script id=\"anubis_public_url\" type=\"application/json\">\"https://a.example\""),
        unusedHttp()));
    assertEquals(AnubisSolver.Outcome.UNSUPPORTED, s.solve(PAGE, html.replace(
        "<script id=\"anubis_base_prefix\" type=\"application/json\">\"\"", "<script id=\"anubis_base_prefix\" type=\"application/json\">\"//evil.example\""),
        unusedHttp()));
  }
}

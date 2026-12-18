package org.catalogueoflife.garrulus.indexer.http.challenge;

import static com.github.tomakehurst.wiremock.client.WireMock.*;
import static org.junit.jupiter.api.Assertions.*;

import com.github.tomakehurst.wiremock.WireMockServer;
import com.github.tomakehurst.wiremock.client.WireMock;
import com.github.tomakehurst.wiremock.core.WireMockConfiguration;
import java.net.URI;
import java.net.http.HttpResponse;
import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.catalogueoflife.garrulus.indexer.TestHttpClients;
import org.catalogueoflife.garrulus.indexer.http.CrawlPolicy;
import org.catalogueoflife.garrulus.indexer.http.PoliteHttp;
import org.catalogueoflife.garrulus.indexer.http.TrustedAuthorities;
import org.catalogueoflife.garrulus.indexer.service.ServiceRegister;
import org.catalogueoflife.garrulus.store.net.PublicHost;
import org.catalogueoflife.garrulus.store.stats.HttpStatRow;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;
import org.testcontainers.utility.MountableFile;

/**
 * The solver and {@link PoliteHttp} against the real Anubis, in a container in front of a WireMock target, on this
 * machine only (never against zobodat.at). Pinned to v1.29.0, the version whose source {@link AnubisSolver} was
 * written from; a new version is a new pin after reading its challenge protocol again. The policy challenges every
 * User-Agent (the default one only those containing "Mozilla").
 */
@Testcontainers(disabledWithoutDocker = true)
class AnubisIT {

  static final String IMAGE = "ghcr.io/techarohq/anubis:v1.29.0";

  static WireMockServer target;
  static GenericContainer<?> anubis;
  private final List<String> notices = new ArrayList<>();

  @BeforeAll
  static void start() {
    target = new WireMockServer(WireMockConfiguration.options().dynamicPort());
    target.start();
    anubis = new GenericContainer<>(DockerImageName.parse(IMAGE))
        .withExposedPorts(8923)
        .withCopyFileToContainer(MountableFile.forClasspathResource("anubis/policy-challenge-all.yaml"), "/policy.yaml")
        .withEnv(Map.of("BIND", ":8923", "METRICS_BIND", ":9090", "POLICY_FNAME", "/policy.yaml",
            "TARGET", "http://host.docker.internal:" + target.port(), "USE_REMOTE_ADDRESS", "true",
            "COOKIE_SECURE", "false"))
        .withExtraHost("host.docker.internal", "host-gateway")
        .waitingFor(Wait.forLogMessage(".*\"msg\":\"listening\".*\\n", 1));
    anubis.start();
  }

  @AfterAll
  static void stop() {
    if (anubis != null) anubis.stop();
    if (target != null) target.stop();
  }

  @BeforeEach
  void reset() {
    target.resetAll();
    target.stubFor(get(urlPathMatching("/.*")).willReturn(ok("<html>the real page</html>")
        .withHeader("Content-Type", "text/html")));
    WireMock.configureFor("localhost", target.port());
  }

  private String base(String host) {
    return "http://" + host + ":" + anubis.getMappedPort(8923);
  }

  private PoliteHttp http(String challengeHosts) {
    Challenges c = Challenges.of(ChallengeHosts.parse(challengeHosts), Clock.systemUTC(), new AnubisSolver(),
        (host, outcome, detail) -> notices.add(host + " " + outcome + " " + detail));
    return new PoliteHttp(TestHttpClients.production(), Map.of(), PoliteHttp.userAgent(), Clock.systemUTC(),
        d -> Thread.sleep(d), PoliteHttp.DEFAULT_MAX_RESPONSE_BYTES, new PublicHost(PublicHost.DNS),
        TrustedAuthorities.of(java.util.Set.of("localhost", "127.0.0.1")), CrawlPolicy.OFF, ServiceRegister.NONE, Map.of(), c);
  }

  private static long calls(PoliteHttp http) {
    return http.stats().snapshot().stream().filter(r -> r.kind().equals("HOST"))
        .mapToLong(HttpStatRow::calls).sum();
  }

  private static boolean challengePage(HttpResponse<byte[]> r) {
    return AnubisSolver.isChallengePage(new String(r.body()));
  }

  @Test
  void solvesAndReusesCookie() {
    PoliteHttp http = http("localhost");
    URI u = URI.create(base("localhost") + "/some/page?x=1");
    HttpResponse<byte[]> first = http.get(u, Map.of());
    assertEquals("<html>the real page</html>", new String(first.body()));
    assertEquals(3, calls(http)); // the challenge, the answer, the request again
    HttpResponse<byte[]> second = http.get(URI.create(base("localhost") + "/another/page"), Map.of());
    assertEquals("<html>the real page</html>", new String(second.body()));
    assertEquals(1, calls(http)); // the cookie was taken: no challenge
    assertTrue(notices.isEmpty());
    // the target saw only the real requests, with our own User-Agent
    target.verify(2, getRequestedFor(urlPathMatching("/.*")).withHeader("User-Agent", equalTo(PoliteHttp.userAgent())));
  }

  @Test
  void notConsentedHostStaysRefused() {
    PoliteHttp http = http("localhost"); // 127.0.0.1 is the same Anubis, but not listed
    HttpResponse<byte[]> r = http.get(URI.create(base("127.0.0.1") + "/some/page"), Map.of());
    assertTrue(challengePage(r));
    assertEquals(1, calls(http)); // nothing answered
    assertTrue(notices.isEmpty());
    target.verify(0, getRequestedFor(urlPathMatching("/.*")));
  }

  @Test
  void unknownChallengeIsRefusalWithNotice() {
    PoliteHttp http = http("localhost");
    HttpResponse<byte[]> r = http.get(URI.create(base("localhost") + "/preact/page"), Map.of());
    assertTrue(challengePage(r)); // returned as it is
    assertEquals(1, calls(http));
    assertEquals(1, notices.size());
    assertTrue(notices.get(0).startsWith("localhost UNSUPPORTED "), notices.get(0));
    assertTrue(notices.get(0).contains("preact"), notices.get(0));
    target.verify(0, getRequestedFor(urlPathMatching("/.*")));
  }
}

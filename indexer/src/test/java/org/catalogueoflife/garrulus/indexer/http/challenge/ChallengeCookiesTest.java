package org.catalogueoflife.garrulus.indexer.http.challenge;

import static org.junit.jupiter.api.Assertions.*;

import java.net.URI;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import org.junit.jupiter.api.Test;

class ChallengeCookiesTest {

  private static final URI PAGE = URI.create("https://www.zobodat.at/pdf/a.pdf");

  private static final class Ticking extends Clock {
    Instant now = Instant.parse("2026-12-18T10:00:00Z");

    @Override public java.time.ZoneId getZone() { return ZoneOffset.UTC; }

    @Override public Clock withZone(java.time.ZoneId zone) { return this; }

    @Override public Instant instant() { return now; }
  }

  private final Ticking clock = new Ticking();
  private final ChallengeCookies cookies = new ChallengeCookies(ChallengeHosts.parse("zobodat.at"), clock);

  @Test
  void keepsAnubisCookiesOnlyAndSendsThemToTheHostAndItsSubdomains() {
    cookies.store(PAGE, List.of(
        "techaro.lol-anubis-auth-ab12=jwt.value.sig; Path=/; Max-Age=604800; SameSite=Lax; Partitioned",
        "PHPSESSID=secret; Path=/"));
    assertEquals("techaro.lol-anubis-auth-ab12=jwt.value.sig",
        cookies.cookieFor(URI.create("https://zobodat.at/x")).orElseThrow());
    assertEquals("techaro.lol-anubis-auth-ab12=jwt.value.sig", cookies.cookieFor(PAGE).orElseThrow());
    assertTrue(cookies.cookieFor(URI.create("https://example.org/")).isEmpty());
  }

  @Test
  void otherHostsNeverStoreAnything() {
    cookies.store(URI.create("https://example.org/"), List.of("techaro.lol-anubis-auth=x; Path=/; Max-Age=60"));
    assertTrue(cookies.cookieFor(URI.create("https://example.org/")).isEmpty());
    assertTrue(cookies.cookieFor(PAGE).isEmpty());
  }

  @Test
  void expiresWithMaxAgeAndIsRemovedByZero() {
    cookies.store(PAGE, List.of("techaro.lol-anubis-auth=x; Path=/; Max-Age=60"));
    assertTrue(cookies.cookieFor(PAGE).isPresent());
    clock.now = clock.now.plusSeconds(61);
    assertTrue(cookies.cookieFor(PAGE).isEmpty());
    cookies.store(PAGE, List.of("techaro.lol-anubis-auth=y; Path=/; Max-Age=600"));
    assertTrue(cookies.cookieFor(PAGE).isPresent());
    cookies.store(PAGE, List.of("techaro.lol-anubis-auth=; Path=/; Max-Age=0"));
    assertTrue(cookies.cookieFor(PAGE).isEmpty());
  }

  @Test
  void expiresAttributeAndSessionCookie() {
    cookies.store(PAGE, List.of("techaro.lol-anubis-auth=x; Path=/; Expires=Fri, 18 Dec 2026 10:05:00 GMT"));
    assertTrue(cookies.cookieFor(PAGE).isPresent());
    clock.now = clock.now.plus(Duration.ofMinutes(6));
    assertTrue(cookies.cookieFor(PAGE).isEmpty());
    cookies.store(PAGE, List.of("techaro.lol-anubis-auth=s; Path=/"));
    clock.now = clock.now.plus(Duration.ofHours(23));
    assertTrue(cookies.cookieFor(PAGE).isPresent());
    clock.now = clock.now.plus(Duration.ofHours(2));
    assertTrue(cookies.cookieFor(PAGE).isEmpty());
  }

  @Test
  void secureCookieOnlyOverHttps() {
    cookies.store(PAGE, List.of("techaro.lol-anubis-auth=x; Path=/; Max-Age=600; Secure"));
    assertTrue(cookies.cookieFor(PAGE).isPresent());
    assertTrue(cookies.cookieFor(URI.create("http://zobodat.at/")).isEmpty());
  }

  @Test
  void pathIsHonouredAndInjectionRefused() {
    cookies.store(PAGE, List.of("techaro.lol-anubis-auth=x; Path=/sub/; Max-Age=600"));
    assertTrue(cookies.cookieFor(URI.create("https://zobodat.at/other")).isEmpty());
    assertTrue(cookies.cookieFor(URI.create("https://zobodat.at/sub/page")).isPresent());
    cookies.forget(PAGE);
    cookies.store(PAGE, List.of("techaro.lol-anubis-auth=a b; Path=/; Max-Age=600"));
    assertTrue(cookies.cookieFor(PAGE).isEmpty());
  }

  @Test
  void forgetAndSolveBlock() {
    cookies.store(PAGE, List.of("techaro.lol-anubis-auth=x; Path=/; Max-Age=600"));
    cookies.forget(PAGE);
    assertTrue(cookies.cookieFor(PAGE).isEmpty());
    assertFalse(cookies.solvingBlocked(PAGE));
    cookies.blockSolving(PAGE, Duration.ofMinutes(60));
    assertTrue(cookies.solvingBlocked(URI.create("https://zobodat.at/")));
    clock.now = clock.now.plus(Duration.ofMinutes(61));
    assertFalse(cookies.solvingBlocked(PAGE));
  }
}

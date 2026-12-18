package org.catalogueoflife.garrulus.indexer.http.challenge;

import static org.junit.jupiter.api.Assertions.*;

import java.net.URI;
import org.junit.jupiter.api.Test;

class ChallengeHostsTest {

  @Test
  void emptyByDefaultAndForBlank() {
    assertTrue(ChallengeHosts.parse(null).isEmpty());
    assertTrue(ChallengeHosts.parse(" , ").isEmpty());
    assertFalse(ChallengeHosts.NONE.consented(URI.create("https://zobodat.at/x")));
  }

  @Test
  void hostAndSubdomainsOnly() {
    ChallengeHosts h = ChallengeHosts.parse(" ZOBODAT.at, *.example.org ,");
    assertTrue(h.consented(URI.create("https://zobodat.at/")));
    assertTrue(h.consented(URI.create("https://www.Zobodat.at/pdf/x.pdf")));
    assertTrue(h.consented(URI.create("http://a.b.example.org:8080/")));
    assertFalse(h.consented(URI.create("https://evil-zobodat.at/")));
    assertFalse(h.consented(URI.create("https://zobodat.at.evil.com/")));
    assertFalse(h.consented(URI.create("https://at/")));
    assertFalse(h.consented(null));
    assertEquals("zobodat.at", h.entryFor(URI.create("https://www.zobodat.at/")));
  }
}

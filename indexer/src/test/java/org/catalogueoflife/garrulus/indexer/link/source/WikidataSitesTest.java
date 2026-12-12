package org.catalogueoflife.garrulus.indexer.link.source;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.Test;

class WikidataSitesTest {

  @Test
  void cleanKeepsWebAddressesAndDecodesAnEncodedQuery() {
    assertThat(WikidataSites.clean(" https://bjc.sggw.edu.pl/ ")).isEqualTo("https://bjc.sggw.edu.pl/");
    assertThat(WikidataSites.clean("https://www.zobodat.at/publikation_series.php%3Fid%3D20916"))
        .isEqualTo("https://www.zobodat.at/publikation_series.php?id=20916");
    assertThat(WikidataSites.clean("https://example.org/a.php%3Fx%3D1%26y%3D2")).isEqualTo("https://example.org/a.php?x=1&y=2");
    // a real query stays as it is, also with an encoded question mark inside it
    assertThat(WikidataSites.clean("https://example.org/a?q=%3F")).isEqualTo("https://example.org/a?q=%3F");
    assertThat(WikidataSites.clean("ftp://example.org/")).isNull();
    assertThat(WikidataSites.clean("example.org")).isNull();
    assertThat(WikidataSites.clean(null)).isNull();
  }

  @Test
  void pickTakesTheSmallestUsableValue() {
    assertThat(WikidataSites.pick(List.of("https://b.example.org/", "not a url", "https://a.example.org/")))
        .isEqualTo("https://a.example.org/");
    assertThat(WikidataSites.pick(List.of("mailto:x@example.org"))).isNull();
    assertThat(WikidataSites.pick(List.of())).isNull();
  }
}

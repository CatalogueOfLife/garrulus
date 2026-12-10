package org.catalogueoflife.garrulus.indexer.http;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import org.junit.jupiter.api.Test;

class TdmRepTest {

  private static boolean reserved(String json, String url) {
    TdmRep.Rules r = TdmRep.Rules.parse(json);
    return r != null && r.reserved(URI.create(url));
  }

  @Test
  void theFirstMatchingRuleDecides() {
    String json = "[{\"location\":\"/open/*\",\"tdm-reservation\":0},{\"location\":\"/*\",\"tdm-reservation\":1}]";
    assertThat(reserved(json, "https://a.example/open/x.pdf")).isFalse();
    assertThat(reserved(json, "https://a.example/closed/x.pdf")).isTrue();
    assertThat(reserved(json, "https://a.example/")).isTrue();
  }

  @Test
  void patternsArePrefixesWithWildcardsAndAnEndAnchor() {
    String json = "[{\"location\":\"/files/*.pdf$\",\"tdm-reservation\":1},"
        + "{\"location\":\"/docs/\",\"tdm-reservation\":1},{\"location\":\"/exact$\",\"tdm-reservation\":1}]";
    assertThat(reserved(json, "https://a.example/files/x/y.pdf")).isTrue();
    assertThat(reserved(json, "https://a.example/files/x.pdf?download=1")).isFalse(); // the query is part of it
    assertThat(reserved(json, "https://a.example/files/x.html")).isFalse();
    assertThat(reserved(json, "https://a.example/docs/a/b")).isTrue();
    assertThat(reserved(json, "https://a.example/Docs/a")).isFalse(); // case-sensitive
    assertThat(reserved(json, "https://a.example/exact")).isTrue();
    assertThat(reserved(json, "https://a.example/exactly")).isFalse();
    assertThat(reserved(json, "https://a.example/docs%2Fa")).isTrue(); // percent-encoded characters decoded
  }

  @Test
  void unsetAndBrokenRulesReserveNothing() {
    assertThat(reserved("[{\"location\":\"/*\",\"tdm-reservation\":2}]", "https://a.example/x")).isFalse();
    assertThat(reserved("[{\"location\":\"/*\",\"tdm-reservation\":\"1\"}]", "https://a.example/x")).isTrue();
    assertThat(reserved("[{\"tdm-reservation\":1}]", "https://a.example/x")).isFalse();
    assertThat(reserved("[]", "https://a.example/x")).isFalse();
    assertThat(TdmRep.Rules.parse("{\"location\":\"/*\"}")).isNull();
    assertThat(TdmRep.Rules.parse("not json")).isNull();
    assertThat(TdmRep.Rules.parse("")).isNull();
  }

  @Test
  void siteWideOnlyWhenTheFirstRuleReservesEverything() {
    assertThat(TdmRep.Rules.parse("[{\"location\":\"/*\",\"tdm-reservation\":1}]").siteWide()).isTrue();
    assertThat(TdmRep.Rules.parse("[{\"location\":\"/\",\"tdm-reservation\":1}]").siteWide()).isTrue();
    assertThat(TdmRep.Rules.parse("[{\"location\":\"*\",\"tdm-reservation\":1}]").siteWide()).isTrue();
    assertThat(TdmRep.Rules.parse("[{\"location\":\"/a/\",\"tdm-reservation\":0},"
        + "{\"location\":\"/*\",\"tdm-reservation\":1}]").siteWide()).isFalse();
    assertThat(TdmRep.Rules.parse("[{\"location\":\"/*\",\"tdm-reservation\":0}]").siteWide()).isFalse();
    assertThat(TdmRep.Rules.parse("[{\"location\":\"/$\",\"tdm-reservation\":1}]").siteWide()).isFalse();
  }
}

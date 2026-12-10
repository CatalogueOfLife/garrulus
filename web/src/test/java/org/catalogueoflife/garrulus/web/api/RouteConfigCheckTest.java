package org.catalogueoflife.garrulus.web.api;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.InetAddress;
import java.net.UnknownHostException;
import java.util.Map;
import org.catalogueoflife.garrulus.store.net.PublicHost;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/** The fields of a route config; the host rule itself is tested in the store's {@code PublicHostTest}. */
class RouteConfigCheckTest {

  private static final ObjectMapper JSON = new ObjectMapper();

  /** A resolver without DNS: the names of the tests and their addresses. */
  static final PublicHost.Resolver FAKE = host -> {
    Map<String, String> known = Map.of("www.mapress.com", "93.184.215.14", "www.zoores.ac.cn", "93.184.215.15",
        "intranet.example.org", "10.0.0.5", "rebind.example.org", "93.184.215.16,127.0.0.1");
    String a = known.get(host);
    if (a == null) throw new UnknownHostException(host);
    String[] parts = a.split(",");
    InetAddress[] out = new InetAddress[parts.length];
    for (int i = 0; i < parts.length; i++) out[i] = InetAddress.getByName(parts[i]);
    return out;
  };

  private static String check(String layer, String config) {
    return new RouteConfigCheck(FAKE).problem(layer, JSON.readTree(config));
  }

  @Test
  void routeProblemChecksLayerConfigAndUrl() {
    RouteConfigCheck c = new RouteConfigCheck(FAKE);
    assertThat(c.routeProblem("OAI", JSON.readTree("{\"base\":\"https://www.mapress.com/oai\"}"))).isNull();
    assertThat(c.routeProblem("EUROPEPMC", JSON.readTree("{\"issns\":[\"0253-116X\"]}"))).isNull();
    assertThat(c.routeProblem("NOPE", JSON.readTree("{}"))).startsWith("layer must be one of");
    assertThat(c.routeProblem(null, JSON.readTree("{}"))).startsWith("layer must be one of");
    assertThat(c.routeProblem("OAI", null)).isEqualTo("config must be a JSON object");
    assertThat(c.routeProblem("OAI", JSON.readTree("[]"))).isEqualTo("config must be a JSON object");
    assertThat(c.routeProblem("OAI", JSON.readTree("{}"))).isEqualTo("config needs base");
    assertThat(c.routeProblem("OAI", JSON.readTree("{\"base\":\"http://intranet.example.org/\"}"))).startsWith("base ");
  }

  @Test
  void urlProblemChecksAHomepage() {
    RouteConfigCheck c = new RouteConfigCheck(FAKE);
    assertThat(c.urlProblem(" https://www.mapress.com/zt/ ")).isNull();
    assertThat(c.urlProblem("http://intranet.example.org/")).contains("private");
    assertThat(c.urlProblem("ftp://www.mapress.com/")).contains("http");
    assertThat(c.urlProblem("not a url")).isEqualTo("is not a URL");
  }

  @Test
  void publicHttpUrlsPass() {
    assertThat(check("OAI", "{\"base\":\"https://www.mapress.com/zt/oai\"}")).isNull();
    assertThat(check("MAGTECH", "{\"site\":\"http://www.zoores.ac.cn\",\"issn\":\"1000-0739\"}")).isNull();
    assertThat(check("EUROPEPMC", "{\"issns\":[\"1313-2989\"]}")).isNull();
  }

  @Test
  void invalidSourceFilterRefused() {
    String base = "\"base\":\"https://www.mapress.com/oai\"";
    assertThat(check("OAI", "{" + base + ",\"sourceFilter\":\"((\"}")).startsWith("sourceFilter");
    assertThat(check("OAI", "{" + base + ",\"sourceFilter\":5}")).startsWith("sourceFilter");
    assertThat(check("OAI", "{" + base + ",\"sourceFilter\":\"" + "a".repeat(201) + "\"}"))
        .startsWith("sourceFilter");
    assertThat(check("OAI", "{" + base + ",\"sourceFilter\":\"^Cainozoic Research\\\\b\"}")).isNull();
    assertThat(check("OAI", "{" + base + ",\"sourceFilter\":null}")).isNull();
    assertThat(check("MAGTECH", "{\"site\":\"http://www.zoores.ac.cn\",\"sourceFilter\":\"((\"}")).isNull();
  }

  @Test
  void sourceFilterIsStrippedAndNeedsTheDublinCorePrefix() {
    String base = "\"base\":\"https://www.mapress.com/oai\"";
    assertThat(check("OAI", "{" + base + ",\"sourceFilter\":\"  ^Gorteria  \"}")).isNull();
    assertThat(check("OAI", "{" + base + ",\"sourceFilter\":\"   \"}")).startsWith("sourceFilter");
    // 200 characters pass once the padding is stripped, 201 do not
    assertThat(check("OAI", "{" + base + ",\"sourceFilter\":\" " + "a".repeat(200) + " \"}")).isNull();
    assertThat(check("OAI", "{" + base + ",\"prefix\":\"jats\",\"sourceFilter\":\"^Gorteria\"}"))
        .isEqualTo("sourceFilter needs prefix oai_dc");
    assertThat(check("OAI", "{" + base + ",\"prefix\":\"oai_dc\",\"sourceFilter\":\"^Gorteria\"}")).isNull();
    assertThat(check("OAI", "{" + base + ",\"prefix\":\"jats\"}")).isNull();
  }

  @Test
  void theFieldIsNamedInEveryProblem() {
    assertThat(check("OAI", "{}")).isEqualTo("config needs base");
    assertThat(check("MAGTECH", "{\"site\":\"  \"}")).isEqualTo("config needs site");
    assertThat(check("OAI", "{\"base\":\"not a url\"}")).isEqualTo("base is not a URL");
    assertThat(check("OAI", "{\"base\":\"file:///etc/passwd\"}")).isEqualTo("base must be an http or https URL");
    assertThat(check("MAGTECH", "{\"site\":\"http://localhost:8080\",\"issn\":\"x\"}"))
        .isEqualTo("site names a local host (localhost)");
    assertThat(check("OAI", "{\"base\":\"https://rebind.example.org/oai\"}")).startsWith("base names a loopback")
        .contains("127.0.0.1");
    assertThat(check("OAI", "{\"base\":\"https://nowhere.example.org/oai\"}"))
        .isEqualTo("base does not resolve (nowhere.example.org)");
  }

  @Test
  void feedUrlMustBePublic() {
    assertThat(check("FEED", "{\"url\":\"https://www.mapress.com/zt/feed\"}")).isNull();
    assertThat(check("FEED", "{}")).isEqualTo("config needs url");
    assertThat(check("FEED", "{\"url\":\"http://intranet.example.org/feed\"}")).startsWith("url ");
    assertThat(check("FEED", "{\"url\":\"http://localhost:8080/feed\"}")).isEqualTo("url names a local host (localhost)");
    assertThat(check("FEED", "{\"url\":\"file:///etc/passwd\"}")).isEqualTo("url must be an http or https URL");
    assertThat(new RouteConfigCheck(FAKE).routeProblem("FEED", JSON.readTree("{\"url\":\"https://www.mapress.com/f\"}")))
        .isNull();
  }

  @Test
  void aFeedIsOfTheJournalOrOfAPublisher() {
    assertThat(check("FEED", "{\"url\":\"https://www.mapress.com/f\",\"scope\":\"journal\"}")).isNull();
    assertThat(check("FEED", "{\"url\":\"https://www.mapress.com/f\",\"scope\":\"multi\"}")).isNull();
    // a blank scope is the journal's, as the indexer reads it
    assertThat(check("FEED", "{\"url\":\"https://www.mapress.com/f\",\"scope\":\"\"}")).isNull();
    assertThat(check("FEED", "{\"url\":\"https://www.mapress.com/f\",\"scope\":\"  \"}")).isNull();
    assertThat(check("FEED", "{\"url\":\"https://www.mapress.com/f\",\"scope\":null}")).isNull();
    assertThat(check("FEED", "{\"url\":\"https://www.mapress.com/f\",\"scope\":\"publisher\"}"))
        .isEqualTo("unknown feed scope: publisher");
  }

  @Test
  void aJournalsRouteIsNeverAPublisherFeed() {
    RouteConfigCheck c = new RouteConfigCheck(FAKE);
    JsonNode multi = JSON.readTree("{\"url\":\"https://www.mapress.com/f\",\"scope\":\"multi\"}");
    assertThat(c.routeProblem("FEED", multi)).isEqualTo("a publisher feed belongs to no journal: add it on the Routes tab");
    assertThat(c.publisherFeedProblem("FEED", multi)).isNull();
    assertThat(c.publisherFeedProblem("OAI", multi)).isEqualTo("a publisher feed is a FEED route");
    assertThat(c.publisherFeedProblem("FEED", JSON.readTree("{\"url\":\"https://www.mapress.com/f\"}")))
        .isEqualTo("a publisher feed has scope multi");
    assertThat(c.publisherFeedProblem("FEED", JSON.readTree("{\"url\":\"http://localhost/f\",\"scope\":\"multi\"}")))
        .startsWith("url ");
  }

  @Test
  void zenodoConfigNeedsCommunityOrTitle() {
    assertThat(check("ZENODO", "{\"community\":\"zoonova\"}")).isNull();
    assertThat(check("ZENODO", "{\"journalTitle\":\"Basteria\"}")).isNull();
    assertThat(check("ZENODO", "{\"community\":\"zoonova\",\"journalTitle\":\"Basteria\"}")).isNull();
    assertThat(check("ZENODO", "{}")).isEqualTo("config needs community or journalTitle");
    assertThat(check("ZENODO", "{\"community\":\"  \",\"journalTitle\":null}"))
        .isEqualTo("config needs community or journalTitle");
    // the indexer's slug rule: nothing that could leave the path of /api/communities/<id>/records
    assertThat(check("ZENODO", "{\"community\":\"Zoo Nova\"}")).startsWith("community ");
    assertThat(check("ZENODO", "{\"community\":\"../records\"}")).startsWith("community ");
    assertThat(check("ZENODO", "{\"community\":{\"a\":1}}")).startsWith("community ");
    assertThat(check("ZENODO", "{\"journalTitle\":\"" + "a".repeat(201) + "\"}")).startsWith("journalTitle ");
    assertThat(check("ZENODO", "{\"journalTitle\":\"" + "a".repeat(200) + "\"}")).isNull();
    // a Zenodo config has no URL: no DNS lookup, the resolver is never asked
    assertThat(new RouteConfigCheck(host -> { throw new AssertionError("no DNS for " + host); })
        .routeProblem("ZENODO", JSON.readTree("{\"community\":\"zoonova\"}"))).isNull();
  }

  @Test
  void dataciteNeedsPrefixOrClient() {
    assertThat(check("DATACITE", "{\"prefix\":\"10.48716\"}")).isNull();
    assertThat(check("DATACITE", "{\"client\":\"shf.croaa\"}")).isNull();
    assertThat(check("DATACITE", "{\"prefix\":\"10.83318\",\"urlHost\":\"klapalekiana.cz\",\"types\":[\"Text\"]}"))
        .isNull();
    assertThat(check("DATACITE", "{}")).isEqualTo("config needs prefix or client");
    assertThat(check("DATACITE", "{\"prefix\":\"\"}")).isEqualTo("config needs prefix or client");
    assertThat(check("DATACITE", "{\"prefix\":\"10.12\"}")).startsWith("prefix ");
    assertThat(check("DATACITE", "{\"prefix\":\"11.48716\"}")).startsWith("prefix ");
    assertThat(check("DATACITE", "{\"prefix\":\"10.48716/x\"}")).startsWith("prefix ");
    assertThat(check("DATACITE", "{\"client\":\"Shf Croaa\"}")).startsWith("client ");
    assertThat(check("DATACITE", "{\"client\":\"" + "a".repeat(101) + "\"}")).startsWith("client ");
    assertThat(check("DATACITE", "{\"prefix\":\"10.48716\",\"types\":\"Text\"}")).startsWith("types ");
    assertThat(check("DATACITE", "{\"prefix\":\"10.48716\",\"types\":[1]}")).startsWith("types ");
    assertThat(check("DATACITE", "{\"prefix\":\"10.48716\",\"urlHost\":\"https://x.cz/\"}")).startsWith("urlHost ");
    assertThat(check("DATACITE", "{\"prefix\":\"10.48716\",\"urlHost\":\"localhost\"}")).startsWith("urlHost ");
  }

  @Test
  void dataciteRejectsBothPrefixAndClient() {
    assertThat(check("DATACITE", "{\"prefix\":\"10.48716\",\"client\":\"shf.croaa\"}"))
        .isEqualTo("config needs only one of prefix and client");
  }

  @Test
  void jstageNeedsCdjournal() {
    assertThat(check("JSTAGE", "{\"cdjournal\":\"venus\"}")).isNull();
    assertThat(check("JSTAGE", "{\"cdjournal\":\" venus \"}")).isNull();
    assertThat(check("JSTAGE", "{}")).isEqualTo("config needs cdjournal");
    assertThat(check("JSTAGE", "{\"cdjournal\":\"\"}")).isEqualTo("config needs cdjournal");
    assertThat(check("JSTAGE", "{\"cdjournal\":\"Venus\"}")).startsWith("cdjournal ");
    assertThat(check("JSTAGE", "{\"cdjournal\":\"ve-nus\"}")).startsWith("cdjournal ");
    assertThat(check("JSTAGE", "{\"cdjournal\":\"" + "a".repeat(65) + "\"}")).startsWith("cdjournal ");
    assertThat(check("JSTAGE", "{\"cdjournal\":\"" + "a".repeat(64) + "\"}")).isNull();
  }

  @Test
  void htmlConfigNeedsAdapter() {
    assertThat(check("HTML", "{\"adapter\":\"zootaxa-web\"}")).isNull();
    assertThat(check("HTML", "{\"adapter\":\" zootaxa-web \"}")).isNull();
    assertThat(check("HTML", "{}")).isEqualTo("config needs adapter");
    assertThat(check("HTML", "{\"adapter\":\"\"}")).isEqualTo("config needs adapter");
    assertThat(check("HTML", "{\"adapter\":null}")).isEqualTo("config needs adapter");
    assertThat(check("HTML", "{\"adapter\":\"Zootaxa\"}")).startsWith("adapter ");
    assertThat(check("HTML", "{\"adapter\":\"a\"}")).startsWith("adapter ");
    assertThat(check("HTML", "{\"adapter\":\"-ab\"}")).startsWith("adapter ");
    assertThat(check("HTML", "{\"adapter\":\"a_b\"}")).startsWith("adapter ");
    assertThat(check("HTML", "{\"adapter\":\"ab\"}")).isNull();
    assertThat(check("HTML", "{\"adapter\":\"a" + "b".repeat(39) + "\"}")).isNull();
    assertThat(check("HTML", "{\"adapter\":\"a" + "b".repeat(40) + "\"}")).startsWith("adapter ");
    assertThat(check("HTML", "{\"adapter\":7}")).startsWith("adapter ");
  }

  @Test
  void htmlBaseMustBePublic() {
    assertThat(check("HTML", "{\"adapter\":\"zootaxa-web\",\"base\":\"https://www.mapress.com/zt/\"}")).isNull();
    assertThat(check("HTML", "{\"adapter\":\"zootaxa-web\",\"base\":\"http://intranet.example.org/\"}"))
        .startsWith("base ");
    assertThat(check("HTML", "{\"adapter\":\"zootaxa-web\",\"base\":\"ftp://www.mapress.com/\"}"))
        .startsWith("base ");
    assertThat(check("HTML", "{\"adapter\":\"zootaxa-web\",\"base\":5}")).startsWith("base ");
  }

  @Test
  void routeProblemKnowsTheNewLayers() {
    RouteConfigCheck c = new RouteConfigCheck(FAKE);
    for (String layer : new String[] {"ZENODO", "DATACITE", "JSTAGE"}) {
      assertThat(c.routeProblem(layer, JSON.readTree("{}"))).startsWith("config needs");
    }
    assertThat(c.routeProblem("HTML", JSON.readTree("{}"))).isEqualTo("config needs adapter");
    assertThat(c.routeProblem("NOPE", JSON.readTree("{}"))).contains("ZENODO", "DATACITE", "JSTAGE", "HTML");
  }
}

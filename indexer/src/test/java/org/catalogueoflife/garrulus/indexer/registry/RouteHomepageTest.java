package org.catalogueoflife.garrulus.indexer.registry;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.time.Instant;
import java.util.Map;
import org.catalogueoflife.garrulus.store.route.SourceRoute;
import org.junit.jupiter.api.Test;

class RouteHomepageTest {

  private static final Map<String, URI> BASES = Map.of("kr-coleoptera", URI.create("https://kr.coleoptera.at/"));

  @Test
  void homepagesFromRouteConfigs() {
    assertThat(of("MAGTECH", "{\"site\":\"http://www.zootax.com.cn\",\"issn\":\"1674-4918\"}", "ACTIVE"))
        .isEqualTo("http://www.zootax.com.cn");
    assertThat(of("OAI", "{\"base\":\"https://journals.example.org/index.php/bje/oai\",\"set\":\"bje\"}", "ACTIVE"))
        .isEqualTo("https://journals.example.org/index.php/bje");
    assertThat(of("FEED", "{\"url\":\"https://journals.example.org/index.php/bje/gateway/plugin/WebFeedGatewayPlugin/rss2\"}",
        "VERIFIED")).isEqualTo("https://journals.example.org/index.php/bje");
    assertThat(of("HTML", "{\"adapter\":\"kr-coleoptera\"}", "ACTIVE")).isEqualTo("https://kr.coleoptera.at/");
    assertThat(of("HTML", "{\"adapter\":\"kr-coleoptera\",\"base\":\"https://moved.example.org/\"}", "PENDING"))
        .isEqualTo("https://moved.example.org/");
  }

  @Test
  void nothingWithoutAJournalAddress() {
    // OJS's site-wide context, a repository without index.php, a WordPress feed, a broken route, other layers
    assertThat(of("OAI", "{\"base\":\"https://journals.example.org/index.php/index/oai\",\"set\":\"bje\"}", "ACTIVE")).isNull();
    assertThat(of("OAI", "{\"base\":\"https://repo.example.org/oai/request\"}", "ACTIVE")).isNull();
    assertThat(of("FEED", "{\"url\":\"https://blog.example.org/feed/\"}", "ACTIVE")).isNull();
    assertThat(of("MAGTECH", "{\"site\":\"http://www.zootax.com.cn\"}", "BROKEN")).isNull();
    assertThat(of("ZENODO", "{\"community\":\"zoonova\"}", "ACTIVE")).isNull();
    assertThat(of("HTML", "{\"adapter\":\"unknown\"}", "ACTIVE")).isNull();
    assertThat(of("MAGTECH", "not json", "ACTIVE")).isNull();
  }

  private static String of(String layer, String config, String status) {
    return RouteHomepage.of(route(layer, config, status), BASES);
  }

  static SourceRoute route(String layer, String config, String status) {
    return new SourceRoute(1, 7L, layer, config, status, "ADMIN", null, null, null, null, null, Instant.now());
  }
}

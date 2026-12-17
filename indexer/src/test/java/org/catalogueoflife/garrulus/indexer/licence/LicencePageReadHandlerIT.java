package org.catalogueoflife.garrulus.indexer.licence;

import static com.github.tomakehurst.wiremock.client.WireMock.*;
import static org.assertj.core.api.Assertions.assertThat;

import com.github.tomakehurst.wiremock.junit5.WireMockRuntimeInfo;
import com.github.tomakehurst.wiremock.junit5.WireMockTest;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.util.Map;
import java.util.Set;
import org.catalogueoflife.garrulus.indexer.AbstractPostgresIT;
import org.catalogueoflife.garrulus.indexer.TestHttpClients;
import org.catalogueoflife.garrulus.indexer.http.CrawlPolicy;
import org.catalogueoflife.garrulus.indexer.http.PoliteHttp;
import org.catalogueoflife.garrulus.indexer.http.TrustedAuthorities;
import org.catalogueoflife.garrulus.indexer.lookup.ExcludedHosts;
import org.catalogueoflife.garrulus.store.crawl.CrawlHostMapper;
import org.catalogueoflife.garrulus.store.licence.LicencePageRead;
import org.catalogueoflife.garrulus.store.licence.LicencePageReadMapper;
import org.catalogueoflife.garrulus.store.net.PublicHost;
import org.catalogueoflife.garrulus.store.task.Task;
import org.catalogueoflife.garrulus.store.task.TaskPriority;
import org.catalogueoflife.garrulus.store.task.TaskState;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

/** The read of a licence page against a WireMock site on 127.0.0.1 (robots.txt obeyed). */
@WireMockTest
class LicencePageReadHandlerIT extends AbstractPostgresIT {

  @Autowired LicencePageReadMapper reads;
  @Autowired CrawlHostMapper crawlHosts;
  @Autowired JdbcTemplate jdbc;
  @Autowired Clock clock;

  @BeforeEach
  void clean() {
    jdbc.update("DELETE FROM licence_page_read");
    jdbc.update("DELETE FROM crawl_host");
  }

  private LicencePageReadHandler handler() {
    PoliteHttp http = new PoliteHttp(TestHttpClients.production(), Map.of(), PoliteHttp.userAgent(), clock, d -> { },
        PoliteHttp.DEFAULT_MAX_RESPONSE_BYTES, new PublicHost(PublicHost.DNS, Set.of("127.0.0.1", "localhost")),
        TrustedAuthorities.NONE, new CrawlPolicy(crawlHosts, clock, Duration.ZERO, Map.of()));
    return new LicencePageReadHandler(reads, new LicencePageReader(http, ExcludedHosts.of("zobodat.at")), clock);
  }

  private static String fixture(String name) throws IOException {
    try (InputStream in = LicencePageReadHandlerIT.class.getResourceAsStream("/licence-pages/" + name)) {
      return new String(in.readAllBytes(), StandardCharsets.UTF_8);
    }
  }

  private LicencePageRead read(String url) throws Exception {
    long id = reads.create(url, null, "test");
    handler().handle(new Task(0, LicencePageReadHandler.TYPE, "{\"readId\":" + id + "}", TaskPriority.LIVE,
        TaskState.RUNNING, 1, null, null, null, null, null, null));
    return reads.get(id);
  }

  private static String base(WireMockRuntimeInfo w) {
    return "http://127.0.0.1:" + w.getHttpPort();
  }

  @Test
  void aPageWithItsPolicy(WireMockRuntimeInfo w) throws Exception {
    stubFor(get(urlPathEqualTo("/robots.txt")).willReturn(ok("User-agent: *\nAllow: /\n")));
    stubFor(get(urlPathEqualTo("/jour/about/editorialPolicies")).willReturn(ok(fixture("elpub-div.html"))
        .withHeader("Content-Type", "text/html; charset=utf-8")));
    LicencePageRead r = read(base(w) + "/jour/about/editorialPolicies#openAccessPolicy");
    assertThat(r.state()).isEqualTo("DONE");
    assertThat(r.policyText()).startsWith("Политика свободного доступа Этот журнал");
    assertThat(r.policyHash()).isEqualTo(PolicyExtractor.extract(fixture("elpub-div.html"),
        "https://x.example/#openAccessPolicy", null).hash());
    assertThat(r.finalUrl()).isEqualTo(base(w) + "/jour/about/editorialPolicies");
    assertThat(r.finished()).isNotNull();
  }

  @Test
  void aMissingPage(WireMockRuntimeInfo w) throws Exception {
    stubFor(get(urlPathEqualTo("/robots.txt")).willReturn(ok("User-agent: *\nAllow: /\n")));
    stubFor(get(urlPathEqualTo("/gone")).willReturn(notFound()));
    LicencePageRead r = read(base(w) + "/gone");
    assertThat(r.state()).isEqualTo("FAILED");
    assertThat(r.reason()).isEqualTo("HTTP 404");
  }

  @Test
  void robotsDisallow(WireMockRuntimeInfo w) throws Exception {
    stubFor(get(urlPathEqualTo("/robots.txt")).willReturn(ok("User-agent: *\nDisallow: /\n")));
    stubFor(get(urlPathEqualTo("/policy")).willReturn(ok(fixture("ojs-page.html"))
        .withHeader("Content-Type", "text/html")));
    LicencePageRead r = read(base(w) + "/policy");
    assertThat(r.state()).isEqualTo("FAILED");
    assertThat(r.reason()).isEqualTo("crawl refused");
    verify(0, getRequestedFor(urlPathEqualTo("/policy")));
  }

  @Test
  void aPageWithoutAPolicy(WireMockRuntimeInfo w) throws Exception {
    stubFor(get(urlPathEqualTo("/robots.txt")).willReturn(notFound()));
    stubFor(get(urlPathEqualTo("/about")).willReturn(ok("<html><body><div><p>Welcome.</p></div></body></html>")
        .withHeader("Content-Type", "text/html")));
    LicencePageRead r = read(base(w) + "/about");
    assertThat(r.state()).isEqualTo("FAILED");
    assertThat(r.reason()).isEqualTo("no policy found");
  }
}

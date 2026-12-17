package org.catalogueoflife.garrulus.indexer.licence;

import static com.github.tomakehurst.wiremock.client.WireMock.*;
import static org.assertj.core.api.Assertions.assertThat;

import com.github.tomakehurst.wiremock.junit5.WireMockRuntimeInfo;
import com.github.tomakehurst.wiremock.junit5.WireMockTest;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.catalogueoflife.garrulus.indexer.AbstractPostgresIT;
import org.catalogueoflife.garrulus.indexer.TestHttpClients;
import org.catalogueoflife.garrulus.indexer.http.CrawlPolicy;
import org.catalogueoflife.garrulus.indexer.http.PoliteHttp;
import org.catalogueoflife.garrulus.indexer.http.TrustedAuthorities;
import org.catalogueoflife.garrulus.indexer.lookup.ExcludedHosts;
import org.catalogueoflife.garrulus.store.crawl.CrawlHostMapper;
import org.catalogueoflife.garrulus.store.licence.LicencePage;
import org.catalogueoflife.garrulus.store.licence.LicencePageMapper;
import org.catalogueoflife.garrulus.store.net.PublicHost;
import org.catalogueoflife.garrulus.store.notice.AdminNoticeMapper;
import org.catalogueoflife.garrulus.store.task.Task;
import org.catalogueoflife.garrulus.store.task.TaskPriority;
import org.catalogueoflife.garrulus.store.task.TaskQueue;
import org.catalogueoflife.garrulus.store.task.TaskState;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

/** The monthly check of licence pages against a WireMock site on 127.0.0.1, with fixed clocks. */
@WireMockTest
class LicencePageCheckHandlerIT extends AbstractPostgresIT {

  private static final String KEY = "check.example/jour/about/editorialpolicies";
  private static final Instant T0 = Instant.parse("2027-01-01T04:00:00Z");
  private static final String POLICY = "<html><body><div id=\"openAccessPolicy\"><h3>Open access policy</h3>"
      + "<p>All articles are published under CC BY 4.0.</p></div><div id=\"footer\">2027</div></body></html>";

  @Autowired LicencePageMapper pages;
  @Autowired AdminNoticeMapper notices;
  @Autowired TaskQueue queue;
  @Autowired CrawlHostMapper crawlHosts;
  @Autowired JdbcTemplate jdbc;

  @BeforeEach
  void clean() {
    jdbc.update("DELETE FROM task");
    jdbc.update("DELETE FROM admin_notice WHERE kind LIKE 'LICENCE_PAGE_%'");
    jdbc.update("DELETE FROM licence_page_event");
    jdbc.update("DELETE FROM licence_page");
    jdbc.update("DELETE FROM crawl_host");
    stubFor(get(urlPathEqualTo("/robots.txt")).willReturn(ok("User-agent: *\nAllow: /\n")));
  }

  private LicencePageCheckHandler handler(Instant at) {
    Clock clock = Clock.fixed(at, ZoneOffset.UTC);
    PoliteHttp http = new PoliteHttp(TestHttpClients.production(), Map.of(), PoliteHttp.userAgent(), clock, d -> { },
        PoliteHttp.DEFAULT_MAX_RESPONSE_BYTES, new PublicHost(PublicHost.DNS, Set.of("127.0.0.1", "localhost")),
        TrustedAuthorities.NONE, new CrawlPolicy(crawlHosts, clock, Duration.ZERO, Map.of()));
    return new LicencePageCheckHandler(pages, new LicencePageReader(http, ExcludedHosts.of("zobodat.at")), notices,
        queue, clock);
  }

  private void check(Instant at) throws Exception {
    handler(at).handle(new Task(0, LicencePageCheckHandler.TYPE, "{}", TaskPriority.BACKGROUND, TaskState.RUNNING, 1,
        null, null, null, null, null, null));
  }

  private void page(WireMockRuntimeInfo w, String hash) {
    jdbc.update("INSERT INTO licence_page (page_key, code, read_url, policy_text, policy_hash) VALUES (?, 'cc-by', ?, "
        + "'moved from licence-pages.tsv', ?)", KEY, "http://127.0.0.1:" + w.getHttpPort()
        + "/jour/about/editorialPolicies#openAccessPolicy", hash);
  }

  private static void serve(String html) {
    stubFor(get(urlPathEqualTo("/jour/about/editorialPolicies")).willReturn(ok(html)
        .withHeader("Content-Type", "text/html; charset=utf-8")));
  }

  private LicencePage stored() {
    return pages.get(KEY);
  }

  private List<String> noticeKinds() {
    return jdbc.queryForList("SELECT kind FROM admin_notice WHERE kind LIKE 'LICENCE_PAGE_%' ORDER BY id", String.class);
  }

  private List<String> reinterprets() {
    return jdbc.queryForList("SELECT payload::text FROM task WHERE type = 'LICENCE_REINTERPRET'", String.class);
  }

  private static String hashOf(String html) {
    return PolicyExtractor.extract(html, "https://x.example/#openAccessPolicy", null).hash();
  }

  @Test
  void theFirstCheckSetsTheBaselineAndTheNextFindsItTheSame(WireMockRuntimeInfo w) throws Exception {
    page(w, null);
    serve(POLICY);
    check(T0);
    LicencePage p = stored();
    assertThat(p.lastCheckOutcome()).isEqualTo("BASELINE");
    assertThat(p.policyHash()).isEqualTo(hashOf(POLICY));
    assertThat(p.policyText()).startsWith("Open access policy All articles");
    assertThat(p.state()).isEqualTo(LicencePage.ACTIVE);
    assertThat(pages.events(KEY)).extracting(e -> e.action() + " " + e.actor()).containsExactly("BASELINE check");

    serve(POLICY.replace("2027", "2028")); // the footer is not the policy
    check(T0.plus(Duration.ofDays(31)));
    assertThat(stored().lastCheckOutcome()).isEqualTo("SAME");
    assertThat(stored().state()).isEqualTo(LicencePage.ACTIVE);
    assertThat(noticeKinds()).isEmpty();
  }

  @Test
  void aChangedPolicySuspendsThePage(WireMockRuntimeInfo w) throws Exception {
    page(w, hashOf(POLICY));
    serve(POLICY.replace("CC BY 4.0", "CC BY-NC 4.0"));
    check(T0);
    LicencePage p = stored();
    assertThat(p.lastCheckOutcome()).isEqualTo("CHANGED");
    assertThat(p.state()).isEqualTo(LicencePage.SUSPENDED);
    assertThat(p.suspendedAt()).isEqualTo(T0);
    assertThat(p.lastCheckText()).contains("CC BY-NC 4.0");
    assertThat(noticeKinds()).containsExactly("LICENCE_PAGE_CHANGED");
    assertThat(reinterprets()).singleElement().satisfies(t -> assertThat(t).contains(KEY));
    assertThat(pages.events(KEY)).extracting(e -> e.action() + " " + e.actor()).containsExactly("SUSPENDED check");

    // back to the confirmed text: the page stays suspended until an admin confirms it
    serve(POLICY);
    check(T0.plus(Duration.ofDays(31)));
    assertThat(stored().lastCheckOutcome()).isEqualTo("SAME");
    assertThat(stored().state()).isEqualTo(LicencePage.SUSPENDED);
    assertThat(noticeKinds()).hasSize(1);
  }

  @Test
  void aPageThatLostItsPolicyIsSuspended(WireMockRuntimeInfo w) throws Exception {
    page(w, hashOf(POLICY));
    serve("<html><body><div><p>Welcome.</p></div></body></html>");
    check(T0);
    assertThat(stored().lastCheckOutcome()).isEqualTo("NO_POLICY");
    assertThat(stored().state()).isEqualTo(LicencePage.SUSPENDED);
    assertThat(noticeKinds()).containsExactly("LICENCE_PAGE_CHANGED");
    assertThat(reinterprets()).hasSize(1);
  }

  @Test
  void anUnreachablePageIsSuspendedAfter60Days(WireMockRuntimeInfo w) throws Exception {
    page(w, hashOf(POLICY));
    stubFor(get(urlPathEqualTo("/jour/about/editorialPolicies")).willReturn(notFound()));
    check(T0);
    assertThat(stored().lastCheckOutcome()).isEqualTo("UNREACHABLE");
    assertThat(stored().state()).isEqualTo(LicencePage.ACTIVE);
    assertThat(stored().unreachableSince()).isEqualTo(T0);
    assertThat(noticeKinds()).isEmpty();

    check(T0.plus(Duration.ofDays(61)));
    assertThat(stored().state()).isEqualTo(LicencePage.SUSPENDED);
    assertThat(stored().unreachableSince()).isEqualTo(T0);
    assertThat(noticeKinds()).containsExactly("LICENCE_PAGE_UNREACHABLE");
    assertThat(reinterprets()).hasSize(1);
  }

  @Test
  void aPageThatAnswersAgainIsReachable(WireMockRuntimeInfo w) throws Exception {
    page(w, hashOf(POLICY));
    stubFor(get(urlPathEqualTo("/jour/about/editorialPolicies")).willReturn(notFound()));
    check(T0);
    serve(POLICY);
    check(T0.plus(Duration.ofDays(31)));
    assertThat(stored().lastCheckOutcome()).isEqualTo("SAME");
    assertThat(stored().unreachableSince()).isNull();
    assertThat(stored().state()).isEqualTo(LicencePage.ACTIVE);
  }
}

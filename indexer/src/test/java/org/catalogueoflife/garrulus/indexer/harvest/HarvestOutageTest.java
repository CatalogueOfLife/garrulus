package org.catalogueoflife.garrulus.indexer.harvest;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.net.UnknownHostException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import org.catalogueoflife.garrulus.indexer.http.CrawlRefused;
import org.catalogueoflife.garrulus.indexer.http.HttpProblem;
import org.junit.jupiter.api.Test;

class HarvestOutageTest {

  private static HttpProblem unknownHost(String host) {
    return new HttpProblem(URI.create("https://" + host + "/works"), 0, false, "Unknown host: " + host,
        new UnknownHostException(host));
  }

  @Test
  void unknownApiHostIsAnOutage() {
    for (String host : new String[] {"api.crossref.org", "api.openalex.org", "content.openalex.org",
        "api.checklistbank.org", "www.ebi.ac.uk", "zenodo.org"}) {
      assertThat(HarvestOutage.retryable(unknownHost(host))).as(host).isNotNull();
      assertThat(HarvestOutage.retryable(new RuntimeException("wrapped", unknownHost(host)))).as(host).isNotNull();
    }
    assertThat(HarvestOutage.retryable(new UnknownHostException("api.crossref.org"))).isNotNull();
    // any other host is a configuration error: commit 58fb3d9 keeps it non-retryable
    assertThat(HarvestOutage.retryable(unknownHost("example.org"))).isNull();
    assertThat(HarvestOutage.retryable(new UnknownHostException("example.org"))).isNull();
  }

  @Test
  void otherNonRetryableProblemsStayNull() {
    assertThat(HarvestOutage.retryable(new HttpProblem(URI.create("https://api.crossref.org/works"), 400, false,
        "HTTP 400", null))).isNull();
    assertThat(HarvestOutage.retryable(new HttpProblem(URI.create("https://api.crossref.org/works"), 503, true,
        "HTTP 503", null))).isNotNull();
  }

  @Test
  void robotsUnavailableIsAnOutageTheRefusalsAreNot() {
    URI feed = URI.create("https://journal.example.org/feed");
    CrawlRefused unavailable = new CrawlRefused(feed, CrawlRefused.Reason.ROBOTS_UNAVAILABLE,
        "robots.txt of https://journal.example.org unavailable (HTTP 503)");
    assertThat(HarvestOutage.retryable(unavailable)).isSameAs(unavailable);
    assertThat(HarvestOutage.retryable(new RuntimeException("wrapped", unavailable))).isSameAs(unavailable);
    assertThat(HarvestOutage.retryable(new CrawlRefused(feed, CrawlRefused.Reason.ROBOTS,
        "robots.txt of https://journal.example.org disallows /feed"))).isNull();
    assertThat(HarvestOutage.retryable(new CrawlRefused(feed, CrawlRefused.Reason.SEARCH_OPT_OUT,
        "https://journal.example.org asks not to be used for search (Content-Signal search=no)"))).isNull();
  }

  @Test
  void aRouteOutageOutlastsItsLimit() {
    Instant now = Instant.parse("2026-12-21T12:00:00Z");
    HarvestOutage o = new HarvestOutage(Duration.ofMinutes(30), Duration.ofDays(3), Clock.fixed(now, ZoneOffset.UTC));
    // a page that has not met an outage before, or met it recently, is tried again
    assertThat(o.outlasted(null)).isFalse();
    assertThat(o.outlasted(now.minus(Duration.ofDays(2)))).isFalse();
    // a page that has met an outage for the whole limit is not (Arnaldoa's OAI set answered HTTP 500 for 11 days)
    assertThat(o.outlasted(now.minus(Duration.ofDays(3)))).isTrue();
    assertThat(o.outlasted(now.minus(Duration.ofDays(11)))).isTrue();
    // the limit defaults to 3 days
    assertThat(new HarvestOutage(Duration.ofMinutes(30), Clock.fixed(now, ZoneOffset.UTC))
        .outlasted(now.minus(Duration.ofDays(3)))).isTrue();
  }
}

package org.catalogueoflife.garrulus.store.crawl;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import org.catalogueoflife.garrulus.store.AbstractPostgresIT;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

class CrawlHostMapperIT extends AbstractPostgresIT {

  @Autowired CrawlHostMapper hosts;

  @Test
  void crawlHostUpsertAndTdm() {
    assertThat(hosts.get("a.example:443")).isNull();
    Instant t1 = Instant.now().truncatedTo(ChronoUnit.MILLIS);
    assertThat(hosts.upsertRobots("a.example:443", 200, "User-agent: *\nDisallow: /x", t1, "ai-train=no", false))
        .isEqualTo(1);
    CrawlHost h = hosts.get("a.example:443");
    assertThat(h.hostKey()).isEqualTo("a.example:443");
    assertThat(h.robotsStatus()).isEqualTo(200);
    assertThat(h.robotsBody()).startsWith("User-agent");
    assertThat(h.robotsFetchedAt()).isEqualTo(t1);
    assertThat(h.contentSignal()).isEqualTo("ai-train=no");
    assertThat(h.tdmReservedAt()).isNull();
    assertThat(h.searchRefused()).isFalse();
    assertThat(h.modified()).isNotNull();

    Instant tdm = t1.plusSeconds(5);
    assertThat(hosts.markTdmReserved("a.example:443", tdm)).isEqualTo(1);
    assertThat(hosts.get("a.example:443").tdmReservedAt()).isEqualTo(tdm);

    // a refresh of the robots.txt replaces it and keeps the TDM mark
    Instant t2 = t1.plusSeconds(60);
    hosts.upsertRobots("a.example:443", 404, null, t2, null, true);
    CrawlHost again = hosts.get("a.example:443");
    assertThat(again.robotsStatus()).isEqualTo(404);
    assertThat(again.robotsBody()).isNull();
    assertThat(again.robotsFetchedAt()).isEqualTo(t2);
    assertThat(again.contentSignal()).isNull();
    assertThat(again.searchRefused()).isTrue();
    assertThat(again.tdmReservedAt()).isEqualTo(tdm);

    // a TDM mark on a host never fetched creates the row
    assertThat(hosts.markTdmReserved("b.example:443", tdm)).isEqualTo(1);
    CrawlHost b = hosts.get("b.example:443");
    assertThat(b.tdmReservedAt()).isEqualTo(tdm);
    assertThat(b.robotsStatus()).isNull();
    assertThat(b.searchRefused()).isFalse();
  }
}

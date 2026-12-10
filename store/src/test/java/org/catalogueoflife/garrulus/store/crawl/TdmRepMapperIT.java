package org.catalogueoflife.garrulus.store.crawl;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import org.catalogueoflife.garrulus.store.AbstractPostgresIT;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

class TdmRepMapperIT extends AbstractPostgresIT {

  @Autowired TdmRepMapper tdmrep;
  @Autowired CrawlHostMapper hosts;

  @Test
  void storesAReadingAndKeepsTheRestOfTheRow() {
    Instant at = Instant.now().truncatedTo(ChronoUnit.MILLIS);
    assertThat(tdmrep.get("https://tdmrep-a.example")).isNull();
    hosts.markTdmReserved("https://tdmrep-b.example", at);
    hosts.upsertRobots("https://tdmrep-b.example", 200, "User-agent: *", at, null, false);

    tdmrep.upsert("https://tdmrep-a.example", 404, null, at);
    tdmrep.upsert("https://tdmrep-b.example", 200, "[{\"location\":\"/*\",\"tdm-reservation\":1}]", at);
    tdmrep.upsert("https://tdmrep-b.example", 200, "[]", at.plusSeconds(5));

    assertThat(tdmrep.get("https://tdmrep-a.example")).isEqualTo(new TdmRepMapper.TdmRepRow(404, null, at));
    assertThat(tdmrep.get("https://tdmrep-b.example")).isEqualTo(new TdmRepMapper.TdmRepRow(200, "[]", at.plusSeconds(5)));
    CrawlHost b = hosts.get("https://tdmrep-b.example");
    assertThat(b.tdmReservedAt()).isEqualTo(at);
    assertThat(b.robotsBody()).isEqualTo("User-agent: *");
    // a host the crawler knows only by its robots.txt has no reading
    hosts.upsertRobots("https://tdmrep-c.example", 200, "", at, null, false);
    assertThat(tdmrep.get("https://tdmrep-c.example")).isNull();
  }
}

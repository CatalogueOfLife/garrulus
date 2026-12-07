package org.catalogueoflife.garrulus.indexer.licence;

import static org.assertj.core.api.Assertions.assertThat;

import org.catalogueoflife.garrulus.indexer.AbstractPostgresIT;
import org.catalogueoflife.garrulus.store.licence.LicenceUnmappedMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

class LicenceMissFlusherIT extends AbstractPostgresIT {

  @Autowired LicenceUnmappedMapper mapper;
  @Autowired JdbcTemplate jdbc;

  @BeforeEach
  void clean() {
    jdbc.update("DELETE FROM licence_unmapped");
    LicenceMisses.reset();
  }

  @Test
  void flushAddsCountsAndKeepsTheFirstExample() {
    LicenceMissFlusher flusher = new LicenceMissFlusher(mapper, 2000);
    LicenceMisses.note("CROSSREF", "https://www.elsevier.com/tdm/userlicense/1.0/", "10.1/a");
    LicenceMisses.note("CROSSREF", "https://www.elsevier.com/tdm/userlicense/1.0/", "10.1/b");
    flusher.flush();
    LicenceMisses.note("CROSSREF", "https://www.elsevier.com/tdm/userlicense/1.0/", "10.1/c");
    LicenceMisses.note("OAI", "Copyright (c) 2012 A", "oai:x:1");
    flusher.flush();
    var rows = mapper.list(null, false, 10);
    assertThat(rows).extracting(r -> r.origin() + "|" + r.value() + "|" + r.seen() + "|" + r.example())
        .containsExactly("CROSSREF|https://www.elsevier.com/tdm/userlicense/1.0/|3|10.1/a",
            "OAI|(a copyright statement)|1|oai:x:1");
    assertThat(mapper.list("OAI", false, 10)).hasSize(1);
    flusher.flush(); // nothing pending
    assertThat(mapper.list(null, false, 10).getFirst().seen()).isEqualTo(3);
  }

  @Test
  void anOriginKeepsAtMostTheCapButCountsKnownValues() {
    assertThat(mapper.add("OAI", "a", 1, null, 2)).isTrue();
    assertThat(mapper.add("OAI", "b", 1, null, 2)).isTrue();
    assertThat(mapper.add("OAI", "c", 1, null, 2)).isFalse(); // over the cap: dropped
    assertThat(mapper.add("OAI", "a", 5, null, 2)).isFalse(); // known: counted
    assertThat(mapper.add("JATS", "c", 1, null, 2)).isTrue(); // another origin has its own cap
    assertThat(mapper.list(null, false, 10)).extracting(r -> r.origin() + r.value() + r.seen())
        .containsExactly("OAIa6", "JATSc1", "OAIb1");
  }

  @Test
  void anIgnoredValueIsStillCountedButListedOnlyAsIgnored() {
    assertThat(mapper.add("CROSSREF", "http://www.springer.com/tdm", 1, "10.1/a", 2000)).isTrue();
    assertThat(mapper.setIgnored("CROSSREF", "http://www.springer.com/tdm", true)).isEqualTo(1);
    assertThat(mapper.add("CROSSREF", "http://www.springer.com/tdm", 4, "10.1/b", 2000)).isFalse();
    assertThat(mapper.list(null, false, 10)).isEmpty();
    var ignored = mapper.list(null, true, 10);
    assertThat(ignored).extracting(r -> r.value() + r.seen()).containsExactly("http://www.springer.com/tdm5");
    assertThat(ignored.getFirst().ignoredAt()).isNotNull();
    assertThat(mapper.setIgnored("CROSSREF", "http://www.springer.com/tdm", false)).isEqualTo(1);
    assertThat(mapper.list(null, false, 10)).hasSize(1);
    assertThat(mapper.setIgnored("CROSSREF", "unknown", true)).isZero();
  }
}

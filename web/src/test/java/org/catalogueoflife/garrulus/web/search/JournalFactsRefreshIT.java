package org.catalogueoflife.garrulus.web.search;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.util.concurrent.TimeUnit;
import org.catalogueoflife.garrulus.search.query.JournalFacts;
import org.catalogueoflife.garrulus.store.search.SearchDocMapper;
import org.catalogueoflife.garrulus.web.AbstractPostgresIT;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;

/** The journal facts of the search are read once and then by the minute's refresh, never by a request. */
class JournalFactsRefreshIT extends AbstractPostgresIT {

  @Autowired JdbcTemplate jdbc;
  @Autowired SearchDocMapper mapper;
  @Autowired JournalFactsRefresh scheduled;
  @Autowired ThreadPoolTaskScheduler taskScheduler;

  @AfterEach
  void clean() {
    jdbc.update("DELETE FROM source WHERE title = 'Refreshed journal'");
  }

  @Test
  void aLevelChangeShowsAfterTheRefresh() throws Exception {
    long id = jdbc.queryForObject("INSERT INTO source (title, origin, tier, level) "
        + "VALUES ('Refreshed journal', 'MANUAL', 'FOLLOWED', 'BROAD') RETURNING id", Long.class);
    JournalFacts facts = new JournalFacts(mapper, Clock.systemUTC());
    JournalFactsRefresh refresh = new JournalFactsRefresh(facts);
    assertThat(facts.levelIds("BROAD")).contains(Long.toString(id));

    jdbc.update("UPDATE source SET level = 'TAXONOMIC' WHERE id = ?", id);
    assertThat(facts.levelIds("TAXONOMIC")).doesNotContain(Long.toString(id));
    refresh.refresh();
    assertThat(facts.levelIds("TAXONOMIC")).contains(Long.toString(id));
    assertThat(facts.levelIds("BROAD")).doesNotContain(Long.toString(id));

    // the app's bean runs every minute
    Scheduled every = JournalFactsRefresh.class.getMethod("refresh").getAnnotation(Scheduled.class);
    assertThat(every.fixedDelay()).isEqualTo(60);
    assertThat(every.timeUnit()).isEqualTo(TimeUnit.SECONDS);
    assertThat(scheduled).isNotNull();
  }

  @Test
  void aLongDigestRunLeavesASchedulerThreadForTheRefresh() {
    // every @Scheduled method of web shares Spring Boot's scheduler; the digest job may hold one thread for many minutes
    assertThat(taskScheduler.getPoolSize()).isEqualTo(2);
  }
}

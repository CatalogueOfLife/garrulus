package org.catalogueoflife.garrulus.web.search;

import java.util.concurrent.TimeUnit;
import org.catalogueoflife.garrulus.search.query.JournalFacts;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Reads the search's journal facts (levels, subfields, open-access models, countries) again every minute, the first
 * time at start, so a request never waits for Postgres; a failed read keeps the facts read before
 * ({@link JournalFacts#refresh}).
 */
@Component
public class JournalFactsRefresh {

  private final JournalFacts facts;

  public JournalFactsRefresh(JournalFacts facts) {
    this.facts = facts;
  }

  @Scheduled(fixedDelay = 60, timeUnit = TimeUnit.SECONDS)
  public void refresh() {
    facts.refresh();
  }
}

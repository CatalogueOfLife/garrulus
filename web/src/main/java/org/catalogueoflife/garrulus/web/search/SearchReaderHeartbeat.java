package org.catalogueoflife.garrulus.web.search;

import java.util.concurrent.TimeUnit;
import org.catalogueoflife.garrulus.search.SearchSchema;
import org.catalogueoflife.garrulus.store.search.SearchStateMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Tells the indexer every minute which schema version this instance reads with ({@code search_reader}), so it retires
 * an older index only when no web instance reads it any more.
 */
@Component
public class SearchReaderHeartbeat {

  private static final Logger LOG = LoggerFactory.getLogger(SearchReaderHeartbeat.class);

  private final SearchStateMapper state;

  public SearchReaderHeartbeat(SearchStateMapper state) {
    this.state = state;
  }

  @Scheduled(fixedDelay = 60, timeUnit = TimeUnit.SECONDS)
  public void beat() {
    try {
      state.seen(SearchSchema.VERSION);
    } catch (RuntimeException e) {
      LOG.warn("Could not report the search version {}: {}", SearchSchema.VERSION, e.toString());
    }
  }
}

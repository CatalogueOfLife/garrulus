package org.catalogueoflife.garrulus.indexer.http;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import org.catalogueoflife.garrulus.store.stats.HttpStatRow;
import org.catalogueoflife.garrulus.store.stats.HttpStatsMapper;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Every {@code garrulus.http.stats-interval} (10m): where outbound time went since the last summary
 * ({@link HttpStats#snapshot}), as one INFO line with the hosts and steps that took most time, and as rows of
 * {@code http_stats} (one per host and step and period, kept {@value #KEEP_DAYS} days) for the admin Status page.
 * Nothing when nothing was asked. A failed write is a WARN: the counts of that period are lost, nothing else.
 */
@Component
public class HttpStatsLogger {

  static final int MAX_LINES = 15;
  static final int KEEP_DAYS = 7;
  private static final Logger LOG = LoggerFactory.getLogger(HttpStatsLogger.class);

  private final HttpStats stats;
  private final @Nullable HttpStatsMapper store;
  private final Clock clock;
  private Instant since; // guarded by this

  public HttpStatsLogger(HttpStats stats, @Nullable HttpStatsMapper store, Clock clock) {
    this.stats = stats;
    this.store = store;
    this.clock = clock;
    this.since = clock.instant();
  }

  @Autowired
  public HttpStatsLogger(HttpStats stats, ObjectProvider<HttpStatsMapper> store, Clock clock) {
    this(stats, store.getIfAvailable(), clock);
  }

  @Scheduled(fixedDelayString = "${garrulus.http.stats-interval:10m}",
      initialDelayString = "${garrulus.http.stats-interval:10m}")
  synchronized void log() {
    Instant start = since;
    Instant end = clock.instant();
    since = end;
    List<HttpStatRow> rows = stats.snapshot();
    if (rows.isEmpty()) return;
    LOG.info("Outbound HTTP since the last summary:{}", HttpStats.format(rows, MAX_LINES));
    if (store == null) return;
    try {
      for (HttpStatRow r : rows) store.insert(start, end, r);
      store.purgeBefore(end.minus(Duration.ofDays(KEEP_DAYS)));
    } catch (RuntimeException e) {
      LOG.warn("Could not store the outbound HTTP summary: {}", e.toString());
    }
  }
}

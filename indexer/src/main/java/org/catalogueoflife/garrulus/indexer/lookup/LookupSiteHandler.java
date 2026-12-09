package org.catalogueoflife.garrulus.indexer.lookup;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import org.catalogueoflife.garrulus.finder.api.FinderJson;
import org.catalogueoflife.garrulus.indexer.task.TaskHandler;
import org.catalogueoflife.garrulus.store.lookup.SiteLookup;
import org.catalogueoflife.garrulus.store.lookup.SiteLookupMapper;
import org.catalogueoflife.garrulus.store.task.Task;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * {@code LOOKUP_SITE}, payload {@code {"lookupId":n}}: an admin's site lookup ({@link SiteLookupService#run}). The row
 * goes RUNNING, then DONE with the report or FAILED with the reason (and the report). The lookup is never deferred, an
 * admin waits for it: every failure, an outage or a robots.txt that cannot be read included, ends FAILED. A rerun of the
 * same task overwrites the row. All steps together end at {@code garrulus.lookup.deadline} (90 s). Lookups older than
 * 7 days are purged daily.
 */
@Component
public class LookupSiteHandler implements TaskHandler {

  public static final String TYPE = "LOOKUP_SITE";
  static final Duration KEEP = Duration.ofDays(7);
  private static final Logger LOG = LoggerFactory.getLogger(LookupSiteHandler.class);

  private final SiteLookupMapper lookups;
  private final SiteLookupService service;
  private final Clock clock;
  private final Duration deadline;

  public LookupSiteHandler(SiteLookupMapper lookups, SiteLookupService service, Clock clock,
      @Value("${garrulus.lookup.deadline:90s}") Duration deadline) {
    this.lookups = lookups;
    this.service = service;
    this.clock = clock;
    this.deadline = deadline;
  }

  @Override
  public String type() {
    return TYPE;
  }

  @Override
  public void handle(Task task) {
    long id = FinderJson.mapper().readTree(task.payload()).path("lookupId").asLong(0);
    SiteLookup row = id == 0 ? null : lookups.get(id);
    if (row == null) {
      LOG.info("{}: no lookup {} (purged?); nothing to do", TYPE, id);
      return;
    }
    Instant started = clock.instant();
    lookups.start(id, started);
    LookupReport report;
    try {
      report = service.run(row.url(), started.plus(deadline));
    } catch (RuntimeException e) {
      LOG.warn("{}: lookup {} of {} failed", TYPE, id, row.url(), e);
      report = LookupReport.failed(null, "the lookup failed: " + (e.getMessage() != null ? e.getMessage() : e));
    }
    String json = FinderJson.mapper().writeValueAsString(report);
    if (report.failed() != null) {
      lookups.finish(id, "FAILED", report.failed(), json, clock.instant());
      LOG.info("{}: lookup {} of {} FAILED: {}", TYPE, id, row.url(), report.failed());
    } else {
      lookups.finish(id, "DONE", null, json, clock.instant());
      LOG.info("{}: lookup {} of {} done: {} journals, {} feeds", TYPE, id, row.url(), report.matches().size(),
          report.feeds().size());
    }
  }

  /** Daily: deletes the lookups older than 7 days. */
  @Scheduled(cron = "${garrulus.lookup.purge-cron:0 50 5 * * *}", zone = "UTC")
  void purge() {
    int n = lookups.purgeBefore(clock.instant().minus(KEEP));
    if (n > 0) LOG.info("Purged {} site lookups older than {}", n, KEEP);
  }
}

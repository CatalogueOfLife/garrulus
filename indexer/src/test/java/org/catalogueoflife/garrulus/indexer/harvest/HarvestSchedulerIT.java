package org.catalogueoflife.garrulus.indexer.harvest;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import org.catalogueoflife.garrulus.indexer.AbstractPostgresIT;
import org.catalogueoflife.garrulus.store.harvest.HarvestRunMapper;
import org.catalogueoflife.garrulus.store.task.TaskMapper;
import org.catalogueoflife.garrulus.store.task.TaskQueue;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.env.MockEnvironment;

/** The Crossref catch-up against the real queue: missed days, re-fires and the 14-day cap. */
class HarvestSchedulerIT extends AbstractPostgresIT {

  static final LocalDate TODAY = LocalDate.parse("2026-11-15");

  @Autowired TaskQueue queue;
  @Autowired TaskMapper tasks;
  @Autowired HarvestRunMapper runs;
  @Autowired JdbcTemplate jdbc;
  HarvestScheduler scheduler;

  @BeforeEach
  void setUp() {
    jdbc.update("DELETE FROM task");
    jdbc.update("DELETE FROM harvest_run");
    Clock clock = Clock.fixed(Instant.parse("2026-11-15T03:00:00Z"), ZoneOffset.UTC);
    MockEnvironment env = new MockEnvironment().withProperty("garrulus.harvest.enabled", "true");
    scheduler = new HarvestScheduler(queue, tasks, runs, clock, env);
  }

  private void doneRun(LocalDate date, String state) {
    long id = runs.start("CROSSREF", date, date);
    runs.setState(id, state, null);
  }

  private List<String> crossrefDates() {
    return jdbc.queryForList("SELECT payload->>'date' FROM task WHERE type = 'HARVEST_CROSSREF' ORDER BY id",
        String.class);
  }

  @Test
  void twoMissedDaysAreCaughtUp() {
    doneRun(TODAY.minusDays(4), "DONE"); // the fires of the 13th and 14th were missed
    scheduler.crossref();
    assertThat(crossrefDates()).containsExactly("2026-11-12", "2026-11-13", "2026-11-14");
    assertThat(jdbc.queryForList("SELECT dedup_key FROM task WHERE type = 'HARVEST_CROSSREF' ORDER BY id",
        String.class)).containsExactly("harvest:crossref:2026-11-12", "harvest:crossref:2026-11-13",
        "harvest:crossref:2026-11-14");
  }

  /** Runs of a day `daysAgo`, started then. */
  private long oldRun(String adapter, int daysAgo, Integer windowTo, String state) {
    LocalDate to = windowTo == null ? null : TODAY.minusDays(windowTo);
    long id = runs.start(adapter, to, to);
    jdbc.update("UPDATE harvest_run SET state = ?, started = timestamptz '2026-11-15 03:00Z' - make_interval(days => ?) "
        + "WHERE id = ?", state, daysAgo, id);
    return id;
  }

  @Test
  void oldRunsArePurgedButNotTheLastWindowOfAnAdapter() {
    long farthest = oldRun("CROSSREF", 120, 120, "DONE"); // the harvest goes on from its window
    long before = oldRun("CROSSREF", 119, 130, "DONE");
    long covered = oldRun("BLR", 100, 100, "DONE");
    long gone = oldRun("BLR", 95, null, "FAILED");
    long open = oldRun("OAI", 100, null, "DEFERRED"); // may still go on
    long recent = oldRun("BLR", 10, 10, "DONE");
    long failed = oldRun("BLR", 89, 89, "FAILED");

    scheduler.purgeOldRuns();

    assertThat(jdbc.queryForList("SELECT id FROM harvest_run ORDER BY id", Long.class))
        .doesNotContain(before, covered, gone).contains(farthest, open, recent, failed);
    assertThat(runs.latestWindowTo("CROSSREF")).isEqualTo(TODAY.minusDays(120));
  }

  @Test
  void aSecondFireAddsNothing() {
    doneRun(TODAY.minusDays(4), "DONE");
    scheduler.crossref();
    scheduler.crossref();
    assertThat(crossrefDates()).hasSize(3).doesNotHaveDuplicates();
  }

  @Test
  void aStillQueuedChainDoesNotBlockTheNextDay() {
    doneRun(TODAY.minusDays(2), "RUNNING"); // 13th still running its continuations
    jdbc.update("INSERT INTO task (type, payload, priority, dedup_key) VALUES ('HARVEST_CROSSREF', "
        + "'{\"date\":\"2026-11-13\",\"batch\":1}', 0, 'harvest:crossref:2026-11-13:1:start')");
    scheduler.crossref();
    assertThat(crossrefDates()).containsExactly("2026-11-13", "2026-11-14");
  }

  @Test
  void catchUpIsCappedAtFourteenDays() {
    doneRun(TODAY.minusDays(40), "DONE");
    scheduler.crossref();
    List<String> dates = crossrefDates();
    assertThat(dates).hasSize(14);
    assertThat(dates.getFirst()).isEqualTo("2026-11-01");
    assertThat(dates.getLast()).isEqualTo("2026-11-14");
  }

  @Test
  void withoutAnyRunOnlyYesterday() {
    scheduler.crossref();
    assertThat(crossrefDates()).containsExactly("2026-11-14");
  }

  @Test
  void aFailedRunIsHarvestedAgain() {
    doneRun(TODAY.minusDays(3), "DONE");
    doneRun(TODAY.minusDays(2), "FAILED");
    scheduler.crossref();
    assertThat(crossrefDates()).containsExactly("2026-11-13", "2026-11-14");
  }

  /** The days after it went well: before, the failed day was never looked at again. */
  @Test
  void aFailedDayIsHarvestedAgainAfterLaterDaysWentWell() {
    doneRun(TODAY.minusDays(6), "DONE");
    doneRun(TODAY.minusDays(5), "FAILED");
    for (int i = 4; i >= 2; i--) doneRun(TODAY.minusDays(i), "DONE");
    scheduler.crossref();
    assertThat(crossrefDates()).containsExactly("2026-11-10", "2026-11-14");
  }

  /** A worker that died on its last attempt leaves the run RUNNING, with nothing that will ever finish it. */
  @Test
  void aRunWithoutALiveTaskIsHarvestedAgain() {
    doneRun(TODAY.minusDays(4), "DONE");
    doneRun(TODAY.minusDays(3), "RUNNING");
    doneRun(TODAY.minusDays(2), "DONE");
    jdbc.update("INSERT INTO task (type, payload, priority, state) VALUES ('HARVEST_CROSSREF', "
        + "'{\"date\":\"2026-11-12\"}', 0, 'DEAD')");
    scheduler.crossref();
    assertThat(crossrefDates()).containsExactly("2026-11-12", "2026-11-12", "2026-11-14"); // the DEAD one and two new
  }
}

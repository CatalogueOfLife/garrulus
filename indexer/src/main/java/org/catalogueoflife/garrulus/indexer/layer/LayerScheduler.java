package org.catalogueoflife.garrulus.indexer.layer;

import java.time.Clock;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneOffset;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.catalogueoflife.garrulus.indexer.layer.coverage.CoverageCheckHandler;
import org.catalogueoflife.garrulus.indexer.layer.europepmc.ProbeEuropePmcHandler;
import org.catalogueoflife.garrulus.indexer.layer.html.sites.ZobodatAdapter;
import org.catalogueoflife.garrulus.store.harvest.HarvestRunMapper;
import org.catalogueoflife.garrulus.store.route.SourceRoute;
import org.catalogueoflife.garrulus.store.route.SourceRouteMapper;
import org.catalogueoflife.garrulus.store.source.Source;
import org.catalogueoflife.garrulus.store.source.SourceMapper;
import org.catalogueoflife.garrulus.store.task.TaskMapper;
import org.catalogueoflife.garrulus.store.task.TaskPriority;
import org.catalogueoflife.garrulus.store.task.TaskQueue;
import org.catalogueoflife.garrulus.store.work.Layer;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.env.Environment;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * The live harvests of the OAI, Magtech, Zenodo, DataCite, J-STAGE, HTML, Europe PMC and BLR layers (nightly) and of
 * the feed layer (every 3 hours), UTC. Each cron runs only while {@code garrulus.harvest.enabled} and the layer's
 * {@code garrulus.layers.<layer>.enabled} (default true) are both true; the flags are read when a job fires. A route
 * layer enqueues one {@code LIVE} job per {@code ACTIVE} route of a harvestable source, unless that route still has a
 * live LIVE job (a long run is not started again on top of itself). The key
 * {@code harvest:<layer>:r<routeId>:LIVE:<from>:start} carries the start day, so a second fire of the same day adds
 * nothing.
 *
 * <p>The window starts three days before the route's last good run (120 days back for a route that never ran) for OAI,
 * Magtech, Zenodo, DataCite, J-STAGE, feeds and HTML sites, and {@value #EUROPEPMC_DAYS} days back for Europe PMC, or
 * further when the route's last good run is longer ago. A
 * feed ignores it; an HTML site uses it only while its route holds none of the listed issues (it then reads the issues
 * dated within it and the newest), else it reads the new issues and the newest ones again. BLR has no route: one job
 * from the end of its last DONE run (two days back without one). The monthly Europe PMC probe is behind the master
 * switch and the Europe PMC switch. The daily coverage check ({@code garrulus.layers.coverage-cron}) is analysis and
 * not behind the harvest switch.
 */
@Component
public class LayerScheduler {

  static final String ENABLED = "garrulus.harvest.enabled";
  static final String BLR_TYPE = "HARVEST_BLR";
  static final int OVERLAP_DAYS = 3;
  static final int FIRST_RUN_DAYS = 120;
  static final int EUROPEPMC_DAYS = 14;
  static final int BLR_FIRST_DAYS = 2;
  private static final Logger LOG = LoggerFactory.getLogger(LayerScheduler.class);

  private final SourceRouteMapper routes;
  private final SourceMapper sources;
  private final HarvestRunMapper runs;
  private final TaskMapper tasks;
  private final TaskQueue queue;
  private final Clock clock;
  private final Environment env;

  public LayerScheduler(SourceRouteMapper routes, SourceMapper sources, HarvestRunMapper runs, TaskMapper tasks,
      TaskQueue queue, Clock clock, Environment env) {
    this.routes = routes;
    this.sources = sources;
    this.runs = runs;
    this.tasks = tasks;
    this.queue = queue;
    this.clock = clock;
    this.env = env;
  }

  private LocalDate today() {
    return LocalDate.now(clock.withZone(ZoneOffset.UTC));
  }

  private boolean on(Layer layer) {
    return env.getProperty(ENABLED, Boolean.class, false)
        && env.getProperty(layer.enabledProperty(), Boolean.class, true);
  }

  @Scheduled(cron = "${garrulus.layers.oai-cron:0 30 4 * * *}", zone = "UTC")
  @SchedulerLock(name = "layer-oai", lockAtLeastFor = "PT1M")
  public void oai() {
    if (on(Layer.OAI)) routeJobs(Layer.OAI, null);
  }

  @Scheduled(cron = "${garrulus.layers.magtech-cron:0 45 4 * * *}", zone = "UTC")
  @SchedulerLock(name = "layer-magtech", lockAtLeastFor = "PT1M")
  public void magtech() {
    if (on(Layer.MAGTECH)) routeJobs(Layer.MAGTECH, null);
  }

  /**
   * Every 3 hours: a feed is short and conditional, so the poll is cheap. A feed has no window: the job just reads it
   * (the {@code from} day only names the run and keeps the dedup key of one poll per route and job).
   */
  @Scheduled(cron = "${garrulus.layers.feed-cron:0 15 */3 * * *}", zone = "UTC")
  @SchedulerLock(name = "layer-feed", lockAtLeastFor = "PT1M")
  public void feed() {
    if (on(Layer.FEED)) routeJobs(Layer.FEED, null);
  }

  @Scheduled(cron = "${garrulus.layers.zenodo-cron:0 30 5 * * *}", zone = "UTC")
  @SchedulerLock(name = "layer-zenodo", lockAtLeastFor = "PT1M")
  public void zenodo() {
    if (on(Layer.ZENODO)) routeJobs(Layer.ZENODO, null);
  }

  @Scheduled(cron = "${garrulus.layers.datacite-cron:0 45 5 * * *}", zone = "UTC")
  @SchedulerLock(name = "layer-datacite", lockAtLeastFor = "PT1M")
  public void datacite() {
    if (on(Layer.DATACITE)) routeJobs(Layer.DATACITE, null);
  }

  @Scheduled(cron = "${garrulus.layers.jstage-cron:0 0 6 * * *}", zone = "UTC")
  @SchedulerLock(name = "layer-jstage", lockAtLeastFor = "PT1M")
  public void jstage() {
    if (on(Layer.JSTAGE)) routeJobs(Layer.JSTAGE, null);
  }

  /**
   * Daily; a site is read only when its adapter's revisit interval has passed since the last visit (the job of a route
   * that is not due ends at once, without a request). The routes of the {@code zobodat} adapter are skipped: the weekly
   * ZOBODAT series job queues their visits.
   */
  @Scheduled(cron = "${garrulus.layers.html-cron:0 0 7 * * *}", zone = "UTC")
  @SchedulerLock(name = "layer-html", lockAtLeastFor = "PT1M")
  public void html() {
    if (on(Layer.HTML)) routeJobs(Layer.HTML, null);
  }

  @Scheduled(cron = "${garrulus.layers.europepmc-cron:0 0 5 * * *}", zone = "UTC")
  @SchedulerLock(name = "layer-europepmc", lockAtLeastFor = "PT1M")
  public void europePmc() {
    if (on(Layer.EUROPEPMC)) routeJobs(Layer.EUROPEPMC, today().minusDays(EUROPEPMC_DAYS));
  }

  /** {@code atLeast}: every window starts on this day or earlier, whatever the route's last good run; null for none. */
  private void routeJobs(Layer layer, @Nullable LocalDate atLeast) {
    Set<Long> harvestable = new HashSet<>();
    for (Source s : sources.listHarvestable()) harvestable.add(s.id());
    String type = "HARVEST_" + layer.name();
    int n = 0;
    for (SourceRoute r : routes.listByStatus(layer.name(), "ACTIVE", Integer.MAX_VALUE)) {
      // a publisher feed (no journal; the feed layer only) is polled for all its journals, items placed one by one
      boolean publisher = r.sourceId() == null && layer == Layer.FEED;
      if (!publisher && (r.sourceId() == null || !harvestable.contains(r.sourceId()))) continue;
      // ZOBODAT's routes are read when its weekly series job sees a new volume, not nightly (one request a week a series)
      if (layer == Layer.HTML && ZobodatAdapter.isRoute(r)) continue;
      String scope = "r" + r.id();
      if (tasks.countLiveJob(type, scope, LayerMode.LIVE.name()) > 0) {
        LOG.info("{} live harvest of route {} not scheduled: the previous one is still queued or running", layer,
            r.id());
        continue;
      }
      LocalDate from = r.lastOk() != null ? LocalDate.ofInstant(r.lastOk(), ZoneOffset.UTC).minusDays(OVERLAP_DAYS)
          : atLeast != null ? atLeast : today().minusDays(FIRST_RUN_DAYS);
      if (atLeast != null && atLeast.isBefore(from)) from = atLeast;
      queue.enqueue(type, LayerHarvestHandler.firstPayload(scope, r.id(),
          publisher ? List.of() : List.of(r.sourceId()), from, null, LayerMode.LIVE), TaskPriority.LIVE,
          LayerHarvestHandler.key(layer, scope, LayerMode.LIVE, from, null));
      n++;
    }
    if (n > 0) LOG.info("{} live harvest: {} routes scheduled", layer, n);
  }

  /** One BLR job from the end of the last DONE run; BLR has no route, its scope is {@code all}. */
  @Scheduled(cron = "${garrulus.layers.blr-cron:0 15 5 * * *}", zone = "UTC")
  @SchedulerLock(name = "layer-blr", lockAtLeastFor = "PT1M")
  public void blr() {
    if (!on(Layer.BLR)) return;
    if (tasks.countLiveJob(BLR_TYPE, "all", LayerMode.LIVE.name()) > 0) {
      LOG.info("BLR live harvest not scheduled: the previous one is still queued or running");
      return;
    }
    LocalDate last = runs.latestDoneWindowTo(Layer.BLR.adapter());
    LocalDate from = last != null ? last : today().minusDays(BLR_FIRST_DAYS);
    queue.enqueue(BLR_TYPE, LayerHarvestHandler.firstPayload("all", null, List.of(), from, null,
        LayerMode.LIVE), TaskPriority.LIVE, LayerHarvestHandler.key(Layer.BLR, "all", LayerMode.LIVE, from, null));
  }

  /** Monthly, with the source seeding: new journals may be indexed by Europe PMC. */
  @Scheduled(cron = "0 0 1 1 * *", zone = "UTC")
  @SchedulerLock(name = "probe-europepmc", lockAtLeastFor = "PT1M")
  public void probeEuropePmc() {
    if (!on(Layer.EUROPEPMC)) return;
    queue.enqueue(ProbeEuropePmcHandler.TYPE, "{}", TaskPriority.LIVE,
        "probe-europepmc:all:" + YearMonth.from(today()));
  }

  /** Daily, after the layers' harvests: judges yesterday's health and coverage. Analysis, not behind the harvest switch. */
  @Scheduled(cron = "${garrulus.layers.coverage-cron:0 30 6 * * *}", zone = "UTC")
  @SchedulerLock(name = "coverage-check", lockAtLeastFor = "PT1M")
  public void coverage() {
    LocalDate day = today().minusDays(1);
    queue.enqueue(CoverageCheckHandler.TYPE, CoverageCheckHandler.payload(day), TaskPriority.LIVE,
        "coverage-check:" + day);
  }
}

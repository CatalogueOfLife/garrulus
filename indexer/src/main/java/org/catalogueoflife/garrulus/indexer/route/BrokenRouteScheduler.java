package org.catalogueoflife.garrulus.indexer.route;

import java.net.URI;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.catalogueoflife.garrulus.finder.api.FinderJson;
import org.catalogueoflife.garrulus.store.notice.AdminNoticeMapper;
import org.catalogueoflife.garrulus.store.route.AdminRouteRow;
import org.catalogueoflife.garrulus.store.route.SourceRoute;
import org.catalogueoflife.garrulus.store.route.SourceRouteMapper;
import org.catalogueoflife.garrulus.store.task.TaskMapper;
import org.catalogueoflife.garrulus.store.task.TaskPriority;
import org.catalogueoflife.garrulus.store.task.TaskQueue;
import org.catalogueoflife.garrulus.store.work.Layer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.env.Environment;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;

/**
 * Looks after routes that stopped. Daily (UTC): deletes the DEAD harvest tasks of routes that harvested again, writes one
 * {@code ROUTES_BROKEN} notice per host and day for the routes that became BROKEN (key {@code routes-broken:<host>:<day>};
 * the last {@value #NOTICE_DAYS} full days are looked at, so a day the indexer was off is made up for), and queues
 * {@code VERIFY_ROUTE} for BROKEN routes 1, 3 and 7 days after they broke, then every 30 days
 * ({@link SourceRouteMapper#listBrokenDue}). Monthly: queues the route backfills that were given up. The verifications and
 * backfills send requests, so both are off unless {@code garrulus.harvest.enabled=true}.
 */
@Component
public class BrokenRouteScheduler {

  static final int NOTICE_DAYS = 7;
  /** Routes named in one notice. */
  static final int NAMED = 20;
  private static final Logger LOG = LoggerFactory.getLogger(BrokenRouteScheduler.class);

  private final SourceRouteMapper routes;
  private final TaskMapper tasks;
  private final TaskQueue queue;
  private final AdminNoticeMapper notices;
  private final RouteBackfill backfill;
  private final Clock clock;
  private final Environment env;
  private final int maxLongRestarts;

  public BrokenRouteScheduler(SourceRouteMapper routes, TaskMapper tasks, TaskQueue queue, AdminNoticeMapper notices,
      RouteBackfill backfill, Clock clock, Environment env,
      @Value("${garrulus.layers.oai.max-long-restarts:3}") int maxLongRestarts) {
    this.routes = routes;
    this.tasks = tasks;
    this.queue = queue;
    this.notices = notices;
    this.backfill = backfill;
    this.clock = clock;
    this.env = env;
    this.maxLongRestarts = maxLongRestarts;
  }

  @Scheduled(cron = "0 30 8 * * *", zone = "UTC")
  @SchedulerLock(name = "broken-routes", lockAtLeastFor = "PT1M")
  public void daily() {
    int purged = tasks.purgeRecovered();
    if (purged > 0) LOG.info("Purged {} DEAD harvest tasks of routes that work again", purged);
    LocalDate today = LocalDate.now(clock.withZone(ZoneOffset.UTC));
    for (int back = NOTICE_DAYS; back >= 1; back--) tell(today.minusDays(back));
    if (harvestOn()) verifyAgain();
  }

  /** A backfill given up after an outage, or DEAD, left nothing behind but a route that was never backfilled. */
  @Scheduled(cron = "0 45 1 2 * *", zone = "UTC")
  @SchedulerLock(name = "lost-route-backfills", lockAtLeastFor = "PT1M")
  public void lostBackfills() {
    if (!harvestOn()) return;
    List<Long> lost = routes.listBackfillLost();
    for (long id : lost) backfill.enqueueRoute(id); // skips a route whose backfill is still queued or running
    if (!lost.isEmpty()) LOG.info("{} onboarded routes without a finished backfill looked at", lost.size());
  }

  private boolean harvestOn() {
    return env.getProperty("garrulus.harvest.enabled", Boolean.class, false);
  }

  private void verifyAgain() {
    int n = 0;
    for (SourceRoute r : routes.listBrokenDue(clock.instant(), maxLongRestarts)) {
      if (!on(r.layer())) continue; // nothing is verified for a layer that is switched off: the check is not counted
      routes.countBrokenCheck(r.id());
      VerifyRouteHandler.enqueue(queue, r.id(), TaskPriority.BACKGROUND);
      n++;
    }
    if (n > 0) LOG.info("{} BROKEN routes are verified again", n);
  }

  private boolean on(String layer) {
    try {
      return env.getProperty(Layer.valueOf(layer).enabledProperty(), Boolean.class, true);
    } catch (IllegalArgumentException e) {
      return false; // not a layer
    }
  }

  /** One notice per host whose routes became BROKEN on the day and still are; a day told before adds nothing. */
  private void tell(LocalDate day) {
    Instant from = day.atStartOfDay(ZoneOffset.UTC).toInstant();
    Instant to = day.plusDays(1).atStartOfDay(ZoneOffset.UTC).toInstant();
    Map<String, List<AdminRouteRow>> byHost = new TreeMap<>();
    for (AdminRouteRow r : routes.listBrokenBetween(from, to, maxLongRestarts)) {
      byHost.computeIfAbsent(host(r), h -> new ArrayList<>()).add(r);
    }
    byHost.forEach((host, rows) -> {
      StringBuilder body = new StringBuilder(rows.size() == 1 ? "One route" : rows.size() + " routes").append(" of ")
          .append(host).append(" stopped working on ").append(day).append(" and nothing is harvested through ")
          .append(rows.size() == 1 ? "it" : "them").append(":\n\n");
      for (AdminRouteRow r : rows.subList(0, Math.min(NAMED, rows.size()))) {
        body.append("- route ").append(r.id()).append(" (").append(r.layer()).append(", ")
            .append(r.sourceTitle() == null ? "publisher feed" : "\"" + r.sourceTitle() + "\", source " + r.sourceId())
            .append("): ").append(r.lastError()).append('\n');
      }
      if (rows.size() > NAMED) body.append("- and ").append(rows.size() - NAMED).append(" more\n");
      body.append("\nGarrulus verifies such a route again after 1, 3 and 7 days, then every 30 days, unless the site "
          + "opted out. To revive one sooner, verify it on its journal's admin page.\n");
      notices.insert("ROUTES_BROKEN", "routes-broken:" + host + ":" + day,
          "Garrulus: " + rows.size() + (rows.size() == 1 ? " route" : " routes") + " of " + host + " broken",
          body.toString());
    });
  }

  /** The host the route reads; its layer when the config names no address (a fixed API). */
  static String host(AdminRouteRow r) {
    JsonNode cfg = FinderJson.mapper().readTree(r.config());
    for (String field : List.of("url", "base", "site")) {
      try {
        String host = URI.create(cfg.path(field).asString("").strip()).getHost();
        if (host != null) return host.toLowerCase(Locale.ROOT);
      } catch (IllegalArgumentException e) {
        // not an address: the next field
      }
    }
    return r.layer();
  }
}

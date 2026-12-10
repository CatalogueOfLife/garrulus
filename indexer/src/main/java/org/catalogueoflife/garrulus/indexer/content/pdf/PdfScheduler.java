package org.catalogueoflife.garrulus.indexer.content.pdf;

import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneOffset;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.catalogueoflife.garrulus.store.task.TaskPriority;
import org.catalogueoflife.garrulus.store.task.TaskQueue;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.env.Environment;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * The PDF route's daily tasks (UTC; {@code -} switches a cron off):
 * <ul>
 *   <li>{@code PDF_STORE_SYNC} ({@code garrulus.content.pdf.sync-cron}, {@code 0 10 6 * * *}). Not behind the harvest
 *       switch: the trees follow the works' licences and the crawlers' TDM marks whatever is harvested.</li>
 *   <li>{@code PDF_PENDING} ({@code garrulus.content.pdf.pending-cron}, {@code 0 40 6 * * *}, behind
 *       {@code garrulus.harvest.enabled}) with {@code garrulus.content.pdf.pending-per-run} (2000) as its limit: the
 *       untried, retry-due ({@code DOWN}, {@code CAPPED}) and unconverted works.</li>
 * </ul>
 * {@code PDF_REGROBID} is never scheduled.
 */
@Component
public class PdfScheduler {

  private final TaskQueue queue;
  private final Clock clock;
  private final Environment env;
  private final int pendingPerRun;

  @Autowired
  public PdfScheduler(TaskQueue queue, Clock clock, Environment env,
      @Value("${garrulus.content.pdf.pending-per-run:2000}") int pendingPerRun) {
    this.queue = queue;
    this.clock = clock;
    this.env = env;
    this.pendingPerRun = pendingPerRun;
  }

  @Scheduled(cron = "${garrulus.content.pdf.sync-cron:0 10 6 * * *}", zone = "UTC")
  @SchedulerLock(name = "pdf-store-sync", lockAtLeastFor = "PT1M")
  public void sync() {
    enqueue();
  }

  void enqueue() {
    queue.enqueue(PdfStoreSyncHandler.TYPE, "{}", TaskPriority.REPROCESS,
        "pdf-store-sync:" + LocalDate.now(clock.withZone(ZoneOffset.UTC)));
  }

  @Scheduled(cron = "${garrulus.content.pdf.pending-cron:0 40 6 * * *}", zone = "UTC")
  @SchedulerLock(name = "pdf-pending", lockAtLeastFor = "PT1M")
  public void pending() {
    if (!env.getProperty("garrulus.harvest.enabled", Boolean.class, false)) return;
    queue.enqueue(PdfPendingHandler.TYPE, "{\"limit\":" + pendingPerRun + "}", TaskPriority.REPROCESS,
        "pdf-pending:" + LocalDate.now(clock.withZone(ZoneOffset.UTC)));
  }
}

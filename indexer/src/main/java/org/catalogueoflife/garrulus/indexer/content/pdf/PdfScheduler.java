package org.catalogueoflife.garrulus.indexer.content.pdf;

import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneOffset;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.catalogueoflife.garrulus.store.task.TaskPriority;
import org.catalogueoflife.garrulus.store.task.TaskQueue;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Daily {@code PDF_STORE_SYNC} ({@code garrulus.content.pdf.sync-cron}, {@code 0 10 6 * * *} UTC, {@code -} switches it
 * off). Not behind the harvest switch: the trees follow the works' licences and the crawlers' TDM marks whatever is
 * harvested. {@code PDF_PENDING} and {@code PDF_REGROBID} are never scheduled.
 */
@Component
public class PdfScheduler {

  private final TaskQueue queue;
  private final Clock clock;

  public PdfScheduler(TaskQueue queue, Clock clock) {
    this.queue = queue;
    this.clock = clock;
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
}

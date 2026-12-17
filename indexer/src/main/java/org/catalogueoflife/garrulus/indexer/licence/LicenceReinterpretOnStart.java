package org.catalogueoflife.garrulus.indexer.licence;

import org.catalogueoflife.garrulus.store.task.TaskPriority;
import org.catalogueoflife.garrulus.store.task.TaskQueue;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.boot.info.BuildProperties;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/**
 * Queues {@code LICENCE_REINTERPRET {}} when the indexer starts, keyed by the build version
 * ({@code licence-reinterpret:<version>}), so that a change of the licence parser in a deploy reaches the works stored
 * before it. A restart of the same build queues it again only when none is waiting; a run that changes nothing queues
 * nothing else.
 */
@Component
public class LicenceReinterpretOnStart {

  private final TaskQueue queue;
  private final String version;
  private final boolean onStart;

  public LicenceReinterpretOnStart(TaskQueue queue, ObjectProvider<BuildProperties> build,
      @Value("${garrulus.licences.reinterpret-on-start:true}") boolean onStart) {
    this.queue = queue;
    BuildProperties b = build.getIfAvailable();
    String v = b != null ? b.getVersion() : LicenceReinterpretOnStart.class.getPackage().getImplementationVersion();
    this.version = v != null ? v : "dev";
    this.onStart = onStart;
  }

  @EventListener(ApplicationReadyEvent.class)
  public void onReady() {
    if (onStart) queue.enqueue(LicenceReinterpretHandler.TYPE, "{}", TaskPriority.REPROCESS, key());
  }

  String key() {
    return "licence-reinterpret:" + version;
  }
}

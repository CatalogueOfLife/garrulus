package org.catalogueoflife.garrulus.indexer.registry.sample;

import java.time.Clock;
import java.util.List;
import org.catalogueoflife.garrulus.finder.api.FinderJson;
import org.catalogueoflife.garrulus.indexer.task.TaskHandler;
import org.catalogueoflife.garrulus.store.registry.SourceSampleMapper;
import org.catalogueoflife.garrulus.store.task.Task;
import org.catalogueoflife.garrulus.store.task.TaskQueue;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * {@code SAMPLE_FOLLOWED}, payload {@code {"limit":200}} (admin only, 1 to {@value #MAX_LIMIT}): the calibration sample
 * of the journals Garrulus already follows. Enqueues {@code SAMPLE_SOURCE} (key {@code sample:<id>:followed}) at the
 * task's own priority for up to {@code limit} active, not ceased CORE and BROAD journals chosen at random among those
 * without a sample of the last 365 days and without one queued. Their samples, read exactly as a candidate's, give the
 * figures the candidate proposals are measured against (the admin's sample statistics). No continuation: queue it
 * again for more.
 */
@Component
public class SampleFollowedHandler implements TaskHandler {

  public static final String TYPE = "SAMPLE_FOLLOWED";
  static final int DEFAULT_LIMIT = 200;
  static final int MAX_LIMIT = 5000;
  private static final Logger LOG = LoggerFactory.getLogger(SampleFollowedHandler.class);

  private final SourceSampleMapper samples;
  private final TaskQueue queue;
  private final Clock clock;

  public SampleFollowedHandler(SourceSampleMapper samples, TaskQueue queue, Clock clock) {
    this.samples = samples;
    this.queue = queue;
    this.clock = clock;
  }

  @Override
  public String type() {
    return TYPE;
  }

  @Override
  public void handle(Task task) {
    int limit = Math.clamp(FinderJson.mapper().readTree(task.payload()).path("limit").asInt(DEFAULT_LIMIT), 1,
        MAX_LIMIT);
    List<Long> ids = samples.followedDueForSampling(clock.instant().minus(SampleScheduler.RESAMPLE_AFTER), limit);
    for (long id : ids) {
      queue.enqueue(SampleSourceHandler.TYPE, "{\"sourceId\":" + id + "}", task.priority(), "sample:" + id + ":followed");
    }
    LOG.info("{}: {} SAMPLE_SOURCE tasks enqueued for followed journals", TYPE, ids.size());
  }
}

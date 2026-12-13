package org.catalogueoflife.garrulus.indexer.registry.sample;

import java.time.Clock;
import java.util.List;
import java.util.Set;
import org.catalogueoflife.garrulus.finder.api.FinderJson;
import org.catalogueoflife.garrulus.indexer.task.TaskHandler;
import org.catalogueoflife.garrulus.store.registry.SourceSampleMapper;
import org.catalogueoflife.garrulus.store.task.Task;
import org.catalogueoflife.garrulus.store.task.TaskQueue;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * {@code SAMPLE_FOLLOWED}, payload {@code {"limit":200,"tier":"FOLLOWED"}} (admin only, limit 1 to {@value #MAX_LIMIT},
 * tier {@code FOLLOWED} (default) or {@code CANDIDATE}): the calibration sample of the journals of that follow state.
 * Enqueues {@code SAMPLE_SOURCE} (key {@code sample:<id>:followed}) at the task's own priority for up to {@code limit}
 * active, not ceased journals of the tier chosen at random among those that are due: no sample of the last 365 days, or
 * a newest sample without the species count (taken before levels), and none queued. Their samples, read exactly as a
 * candidate's, give the figures the levels are checked against (the admin's sample statistics); after the deploy one run
 * for each tier re-samples the journals lacking species counts. No continuation: queue it again for more.
 */
@Component
public class SampleFollowedHandler implements TaskHandler {

  public static final String TYPE = "SAMPLE_FOLLOWED";
  static final int DEFAULT_LIMIT = 200;
  static final int MAX_LIMIT = 5000;
  static final Set<String> TIERS = Set.of("FOLLOWED", "CANDIDATE");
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
    var payload = FinderJson.mapper().readTree(task.payload());
    int limit = Math.clamp(payload.path("limit").asInt(DEFAULT_LIMIT), 1, MAX_LIMIT);
    String tier = payload.path("tier").asString("FOLLOWED");
    if (!TIERS.contains(tier)) throw new IllegalArgumentException("unknown tier: " + tier);
    List<Long> ids = samples.dueOfTier(tier, clock.instant().minus(SampleScheduler.RESAMPLE_AFTER), limit);
    for (long id : ids) {
      queue.enqueue(SampleSourceHandler.TYPE, "{\"sourceId\":" + id + "}", task.priority(), "sample:" + id + ":followed");
    }
    LOG.info("{}: {} SAMPLE_SOURCE tasks enqueued for {} journals", TYPE, ids.size(), tier);
  }
}

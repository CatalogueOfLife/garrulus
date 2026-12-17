package org.catalogueoflife.garrulus.indexer.licence;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import org.catalogueoflife.garrulus.finder.api.FinderJson;
import org.catalogueoflife.garrulus.indexer.content.LicencePolicy;
import org.catalogueoflife.garrulus.indexer.task.TaskHandler;
import org.catalogueoflife.garrulus.store.licence.LicenceValue;
import org.catalogueoflife.garrulus.store.licence.LicenceValueMapper;
import org.catalogueoflife.garrulus.store.licence.WorkLicenceMapper;
import org.catalogueoflife.garrulus.store.task.Task;
import org.catalogueoflife.garrulus.store.task.TaskPriority;
import org.catalogueoflife.garrulus.store.task.TaskQueue;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;

/**
 * {@code LICENCE_REINTERPRET}, payload {@code {"page":"<page key>"}} (after an admin's change to that licence page, or
 * the monthly check suspending it) or {@code {}} (every value: queued at the indexer's start once per build, so a change
 * of the parser reaches stored works). Reloads the licence page snapshot, reads each value again
 * ({@link LicencePolicy#interpret}) and, for a value whose code changed, queues {@code LICENCE_APPLY} for the works
 * carrying it, 500 a task, at REPROCESS, with the code it read before ({@code from}), then writes the new code (in this
 * order, so a failure leaves the change to be found again); {@code withhold} when the value went to nothing because its
 * page is suspended (the works' blobs stay until the page is confirmed or removed). In a run for one page, a value that
 * still reads nothing and is no longer withheld (the suspended page was removed) queues {@code LICENCE_APPLY} without
 * withhold too, which deletes the blobs kept for its works. A value of a
 * newly mapped page takes its page key. A value never read before (stored before values carried their reading) only
 * gets its code: the harvest that stored it read it already.
 */
@Component
public class LicenceReinterpretHandler implements TaskHandler {

  public static final String TYPE = "LICENCE_REINTERPRET";
  static final int BATCH = 500;
  private static final Logger LOG = LoggerFactory.getLogger(LicenceReinterpretHandler.class);

  private final LicencePages pages;
  private final LicenceValueMapper values;
  private final WorkLicenceMapper workLicences;
  private final TaskQueue queue;
  private final Clock clock;

  public LicenceReinterpretHandler(LicencePages pages, LicenceValueMapper values, WorkLicenceMapper workLicences,
      TaskQueue queue, Clock clock) {
    this.pages = pages;
    this.values = values;
    this.workLicences = workLicences;
    this.queue = queue;
    this.clock = clock;
  }

  @Override
  public String type() {
    return TYPE;
  }

  /** The payload for one page. */
  public static String payload(String pageKey) {
    return FinderJson.mapper().createObjectNode().put("page", pageKey).toString();
  }

  @Override
  public void handle(Task task) throws Exception {
    pages.reload();
    JsonNode p = FinderJson.mapper().readTree(task.payload());
    @Nullable String page = p.path("page").asString(null);
    Instant now = clock.instant();
    List<LicenceValue> candidates = new ArrayList<>();
    if (page == null) {
      candidates.addAll(values.all());
    } else {
      candidates.addAll(values.byPage(page));
      for (LicenceValue v : values.all()) {
        if (v.pageKey() == null && page.equals(LicencePolicy.mappedPage(v.value()))) candidates.add(v);
      }
    }
    int changed = 0;
    int works = 0;
    for (LicenceValue v : candidates) {
      String code = LicencePolicy.interpret(v.value());
      String mapped = LicencePolicy.mappedPage(v.value());
      String key = mapped != null ? mapped : v.pageKey();
      boolean codeChanged = !Objects.equals(code, v.code());
      boolean withhold = code == null && LicencePolicy.suspendedPage(v.value());
      // a page changed by an admin or the check whose values read nothing and are not withheld (a suspended page
      // removed): the works withheld under it are released, so their kept blobs go
      boolean released = page != null && !codeChanged && code == null && !withhold;
      boolean apply = v.interpretedAt() != null && (codeChanged || released);
      if (apply) {
        changed++;
        // before the code is written: a failure here leaves the change to be found again on the retry
        works += enqueueApplies(v, withhold, codeChanged ? v.code() : null, now);
      }
      if (codeChanged || !Objects.equals(key, v.pageKey()) || v.interpretedAt() == null) {
        values.setCode(v.id(), code, key, now);
      }
    }
    LOG.info("Licence values read again{}: {} of {} changed their code or were released, {} works to apply",
        page == null ? "" : " for page " + page, changed, candidates.size(), works);
  }

  /** {@code LICENCE_APPLY} for the works of the value, {@link #BATCH} a task; the number of works. */
  private int enqueueApplies(LicenceValue v, boolean withhold, @Nullable String from, Instant now) {
    int works = 0;
    long after = 0;
    while (true) {
      List<Long> ids = workLicences.worksWithValue(v.id(), after, BATCH);
      if (ids.isEmpty()) break;
      queue.enqueue(LicenceApplyHandler.TYPE, LicenceApplyHandler.payload(ids, withhold, from), TaskPriority.REPROCESS,
          "licence-apply:" + v.id() + ":" + after + ":" + now.toEpochMilli());
      works += ids.size();
      after = ids.getLast();
      if (ids.size() < BATCH) break;
    }
    return works;
  }
}

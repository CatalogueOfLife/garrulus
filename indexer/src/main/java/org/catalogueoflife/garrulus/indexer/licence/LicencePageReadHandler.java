package org.catalogueoflife.garrulus.indexer.licence;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import org.catalogueoflife.garrulus.finder.api.FinderJson;
import org.catalogueoflife.garrulus.indexer.task.TaskHandler;
import org.catalogueoflife.garrulus.store.licence.LicencePageRead;
import org.catalogueoflife.garrulus.store.licence.LicencePageReadMapper;
import org.catalogueoflife.garrulus.store.task.Task;
import org.springframework.stereotype.Component;

/**
 * {@code LICENCE_PAGE_READ}, payload {@code {"readId":n}} (LIVE, queued by web when an admin reads a licence page):
 * reads the page ({@link LicencePageReader}) and finishes the read {@code DONE} with the URL that answered, the policy
 * text and its hash, or {@code FAILED} with the reason ({@code HTTP <status>}, {@code crawl refused}, {@code no policy
 * found}, {@code not HTML}, ...). The admin's dialog polls the read. Reads older than 30 days are purged on each run.
 */
@Component
public class LicencePageReadHandler implements TaskHandler {

  public static final String TYPE = "LICENCE_PAGE_READ";
  static final Duration KEEP = Duration.ofDays(30);

  private final LicencePageReadMapper reads;
  private final LicencePageReader reader;
  private final Clock clock;

  public LicencePageReadHandler(LicencePageReadMapper reads, LicencePageReader reader, Clock clock) {
    this.reads = reads;
    this.reader = reader;
    this.clock = clock;
  }

  @Override
  public String type() {
    return TYPE;
  }

  @Override
  public void handle(Task task) throws Exception {
    long id = FinderJson.mapper().readTree(task.payload()).path("readId").asLong();
    LicencePageRead read = reads.get(id);
    if (read != null && !"DONE".equals(read.state()) && !"FAILED".equals(read.state())) {
      reads.start(id);
      LicencePageReader.Result r = reader.read(read.url(), read.selector());
      Instant now = clock.instant();
      if (!r.ok()) {
        reads.finish(id, "FAILED", r.failure(), r.finalUrl(), null, null, now);
      } else if (r.extract() == null) {
        reads.finish(id, "FAILED", "no policy found", r.finalUrl(), null, null, now);
      } else {
        reads.finish(id, "DONE", null, r.finalUrl(), r.extract().text(), r.extract().hash(), now);
      }
    }
    reads.purgeBefore(clock.instant().minus(KEEP));
  }
}

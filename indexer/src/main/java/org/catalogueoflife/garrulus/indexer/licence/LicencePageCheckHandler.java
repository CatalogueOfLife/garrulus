package org.catalogueoflife.garrulus.indexer.licence;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import org.catalogueoflife.garrulus.indexer.task.TaskHandler;
import org.catalogueoflife.garrulus.store.licence.LicencePage;
import org.catalogueoflife.garrulus.store.licence.LicencePageEvent;
import org.catalogueoflife.garrulus.store.licence.LicencePageMapper;
import org.catalogueoflife.garrulus.store.notice.AdminNoticeMapper;
import org.catalogueoflife.garrulus.store.task.Task;
import org.catalogueoflife.garrulus.store.task.TaskPriority;
import org.catalogueoflife.garrulus.store.task.TaskQueue;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * {@code LICENCE_PAGE_CHECK}, payload {@code {}} (monthly, {@link LicencePageCheckScheduler}): reads every mapped licence
 * page again ({@link LicencePageReader}) and compares its policy text with the confirmed one by hash, so that a site's
 * redesign does not count, only its policy. Outcomes:
 *
 * <ul>
 *   <li>{@code BASELINE}: the page had no hash yet (moved from {@code licence-pages.tsv}): the text read becomes its
 *       confirmed policy (event {@code BASELINE});</li>
 *   <li>{@code SAME}: nothing to do (a suspended page stays suspended until an admin confirms it);</li>
 *   <li>{@code CHANGED} or {@code NO_POLICY} (the page shows no policy now): an active page is suspended (event
 *       {@code SUSPENDED}), the admins are told ({@code LICENCE_PAGE_CHANGED}) and its values are read again
 *       ({@code LICENCE_REINTERPRET {"page"}}), which withholds its works' full text;</li>
 *   <li>{@code UNREACHABLE}: nothing changes until the page has not answered for 60 days; then it is suspended as above
 *       ({@code LICENCE_PAGE_UNREACHABLE}). A page that answers again is reachable again.</li>
 * </ul>
 */
@Component
public class LicencePageCheckHandler implements TaskHandler {

  public static final String TYPE = "LICENCE_PAGE_CHECK";
  static final Duration UNREACHABLE_FOR = Duration.ofDays(60);
  static final String ACTOR = "check";
  private static final Logger LOG = LoggerFactory.getLogger(LicencePageCheckHandler.class);

  private final LicencePageMapper pages;
  private final LicencePageReader reader;
  private final AdminNoticeMapper notices;
  private final TaskQueue queue;
  private final Clock clock;

  public LicencePageCheckHandler(LicencePageMapper pages, LicencePageReader reader, AdminNoticeMapper notices,
      TaskQueue queue, Clock clock) {
    this.pages = pages;
    this.reader = reader;
    this.notices = notices;
    this.queue = queue;
    this.clock = clock;
  }

  @Override
  public String type() {
    return TYPE;
  }

  @Override
  public void handle(Task task) {
    int checked = 0;
    int suspended = 0;
    for (LicencePage p : pages.all()) {
      try {
        if (check(p)) suspended++;
        checked++;
      } catch (RuntimeException e) {
        LOG.warn("Licence page {} not checked: {}", p.pageKey(), e.toString());
      }
    }
    LOG.info("Licence pages checked: {}, suspended now: {}", checked, suspended);
  }

  /** Checks one page; true when it was suspended now. */
  private boolean check(LicencePage p) {
    Instant now = clock.instant();
    LicencePageReader.Result r = reader.read(p.readUrl(), p.selector());
    if (!r.ok()) {
      Instant since = p.unreachableSince() != null ? p.unreachableSince() : now;
      pages.recordCheck(p.pageKey(), now, "UNREACHABLE", null, null, since);
      if (p.suspended() || Duration.between(since, now).compareTo(UNREACHABLE_FOR) < 0) return false;
      suspend(p, now, "unreachable since " + LocalDate.ofInstant(since, ZoneOffset.UTC) + ": " + r.failure());
      notices.insert("LICENCE_PAGE_UNREACHABLE", "licence-page-unreachable:" + p.pageKey() + ":" + since,
          "Licence page unreachable: " + p.pageKey(),
          "The licence page " + p.readUrl() + " (" + p.code() + ") has not answered since "
              + LocalDate.ofInstant(since, ZoneOffset.UTC) + " (last: " + r.failure() + "). It is suspended: its works"
              + " stay public with title, abstract and names, but their full text is withheld until the page is"
              + " confirmed, recoded or removed (Status page, Licences tab).");
      return true;
    }
    if (r.extract() == null) {
      pages.recordCheck(p.pageKey(), now, "NO_POLICY", null, null, null);
      if (p.suspended()) return false;
      suspend(p, now, "no policy found");
      changedNotice(p, "now shows no policy text", "no-policy");
      return true;
    }
    String text = r.extract().text();
    String hash = r.extract().hash();
    if (p.policyHash() == null) {
      pages.recordCheck(p.pageKey(), now, "BASELINE", text, hash, null);
      pages.setBaseline(p.pageKey(), text, hash);
      pages.addEvent(new LicencePageEvent(null, p.pageKey(), now, ACTOR, "BASELINE", p.code(), p.code(), hash, null));
      return false;
    }
    if (hash.equals(p.policyHash())) {
      pages.recordCheck(p.pageKey(), now, "SAME", text, hash, null);
      return false;
    }
    pages.recordCheck(p.pageKey(), now, "CHANGED", text, hash, null);
    if (p.suspended()) return false;
    suspend(p, now, "policy text changed");
    changedNotice(p, "changed its policy text", hash.substring(0, 12));
    return true;
  }

  private void suspend(LicencePage p, Instant now, String why) {
    pages.suspend(p.pageKey(), now);
    pages.addEvent(new LicencePageEvent(null, p.pageKey(), now, ACTOR, "SUSPENDED", p.code(), p.code(), null, why));
    queue.enqueue(LicenceReinterpretHandler.TYPE, LicenceReinterpretHandler.payload(p.pageKey()),
        TaskPriority.REPROCESS, "licence-reinterpret:page:" + p.pageKey() + ":" + now.toEpochMilli());
  }

  private void changedNotice(LicencePage p, String what, String key) {
    notices.insert("LICENCE_PAGE_CHANGED", "licence-page-changed:" + p.pageKey() + ":" + key,
        "Licence page changed: " + p.pageKey(),
        "The licence page " + p.readUrl() + " (" + p.code() + ") " + what + ". It is suspended: its works stay public"
            + " with title, abstract and names, but their full text is withheld until you review it (Status page,"
            + " Licences tab): confirm the page, change its code or remove it.");
  }
}

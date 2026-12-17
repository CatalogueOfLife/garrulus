package org.catalogueoflife.garrulus.web.api;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.catalogueoflife.garrulus.store.ident.WebUrls;
import org.catalogueoflife.garrulus.store.licence.LicenceKeys;
import org.catalogueoflife.garrulus.store.licence.LicencePage;
import org.catalogueoflife.garrulus.store.licence.LicencePageEvent;
import org.catalogueoflife.garrulus.store.licence.LicencePageMapper;
import org.catalogueoflife.garrulus.store.licence.LicencePageRead;
import org.catalogueoflife.garrulus.store.licence.LicencePageReadMapper;
import org.catalogueoflife.garrulus.store.licence.LicenceUnmappedMapper;
import org.catalogueoflife.garrulus.store.net.PublicHost;
import org.catalogueoflife.garrulus.store.task.TaskPriority;
import org.catalogueoflife.garrulus.store.task.TaskQueue;
import org.catalogueoflife.garrulus.web.auth.AdminOrcids;
import org.jspecify.annotations.Nullable;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.annotation.Conditional;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.node.JsonNodeFactory;

/**
 * Licence pages (admin token or admin session, {@link AdminAccess}): journal policy pages deposited as an article's
 * licence, mapped to a code once an admin has read them (docs/content.md, "Licence pages"). The indexer reads a page
 * ({@code LICENCE_PAGE_READ}); mapping it needs a finished read, whose policy text becomes the confirmed one. Every
 * change is an event (actor: the admin's ORCID iD, else {@code token}), queues {@code LICENCE_REINTERPRET {"page"}} so
 * the works under the page follow, and deletes the page's rows of the unmapped licence values.
 */
@RestController
@Conditional(AdminAccessConfigured.class)
public class AdminLicencePagesController {

  private final LicencePageMapper pages;
  private final LicencePageReadMapper reads;
  private final LicenceUnmappedMapper unmapped;
  private final TaskQueue queue;
  private final AdminAccess access;
  private final RouteConfigCheck urlCheck;

  public AdminLicencePagesController(LicencePageMapper pages, LicencePageReadMapper reads,
      LicenceUnmappedMapper unmapped, TaskQueue queue, AdminAccess access,
      ObjectProvider<PublicHost.Resolver> resolver) {
    this.pages = pages;
    this.reads = reads;
    this.unmapped = unmapped;
    this.queue = queue;
    this.access = access;
    this.urlCheck = new RouteConfigCheck(resolver.getIfAvailable(() -> PublicHost.DNS));
  }

  @GetMapping("/api/admin/licence-pages")
  public List<LicencePage> list(@RequestHeader(name = AdminOrcids.TOKEN_HEADER, required = false) @Nullable String given) {
    access.check(given);
    return pages.all();
  }

  @GetMapping("/api/admin/licence-pages/events")
  public List<LicencePageEvent> events(
      @RequestHeader(name = AdminOrcids.TOKEN_HEADER, required = false) @Nullable String given,
      @RequestParam String page) {
    access.check(given);
    return pages.events(page);
  }

  /** The page to read and, optionally, the CSS selector of its policy. */
  public record ReadRequest(@Nullable String url, @Nullable String selector) {}

  /** Queues a read of the page; 202 {@code {id}}, 400 {@code {error}} for an address the indexer may not read. */
  @PostMapping("/api/admin/licence-pages/reads")
  public ResponseEntity<Map<String, Object>> read(
      @RequestHeader(name = AdminOrcids.TOKEN_HEADER, required = false) @Nullable String given,
      @RequestBody ReadRequest req) {
    access.check(given);
    String url = req.url() == null ? "" : req.url().strip();
    if (WebUrls.normalise(url) == null) return refused("url is not a web address (http or https)");
    String problem = urlCheck.urlProblem(url);
    if (problem != null) return refused("url " + problem);
    String selector = req.selector() == null || req.selector().isBlank() ? null : req.selector().strip();
    long id = reads.create(url, selector, access.actor(given));
    // the indexer's LicencePageReadHandler: same type, payload and dedup key
    queue.enqueue("LICENCE_PAGE_READ", "{\"readId\":" + id + "}", TaskPriority.LIVE, "licence-page-read:" + id);
    return ResponseEntity.accepted().body(Map.of("id", id));
  }

  @GetMapping("/api/admin/licence-pages/reads/{id}")
  public LicencePageRead getRead(
      @RequestHeader(name = AdminOrcids.TOKEN_HEADER, required = false) @Nullable String given,
      @PathVariable long id) {
    access.check(given);
    LicencePageRead r = reads.get(id);
    if (r == null) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
    return r;
  }

  /** A page mapped or recoded: its key (blank: the read URL's), the code, a finished read and an optional note. */
  public record MapRequest(@Nullable String page, @Nullable String code, @Nullable Long readId,
      @Nullable String note) {}

  /**
   * Maps a page to a code, or recodes it, with the read's text as its confirmed policy (the read's URL and selector
   * become the page's). 400 for an unknown code or a read that has not finished.
   */
  @PutMapping("/api/admin/licence-pages")
  @Transactional
  public LicencePage map(@RequestHeader(name = AdminOrcids.TOKEN_HEADER, required = false) @Nullable String given,
      @RequestBody MapRequest req) {
    access.check(given);
    String code = req.code() == null ? null : req.code().strip();
    if (!LicenceKeys.isCode(code)) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "code must be cc-by…, cc0, public-domain, ogl or boai");
    }
    LicencePageRead read = req.readId() == null ? null : reads.get(req.readId());
    if (read == null || !"DONE".equals(read.state()) || read.policyText() == null) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "the page needs a finished read");
    }
    String key = req.page() == null || req.page().isBlank() ? LicenceKeys.pageKey(read.url()) : req.page().strip();
    LicencePage old = pages.get(key);
    String actor = access.actor(given);
    Instant now = Instant.now();
    String note = req.note() == null || req.note().isBlank() ? null : req.note().strip();
    pages.upsert(new LicencePage(key, code, LicencePage.ACTIVE, read.url(), read.selector(), read.policyText(),
        read.policyHash(), note, actor, now, old != null ? old.created() : now,
        old != null ? old.lastCheckAt() : null, old != null ? old.lastCheckOutcome() : null,
        old != null ? old.lastCheckText() : null, old != null ? old.lastCheckHash() : null, null, null));
    pages.addEvent(new LicencePageEvent(null, key, now, actor, old == null ? "CREATED" : "RECODED",
        old == null ? null : old.code(), code, read.policyHash(), note));
    changed(key);
    return pages.get(key);
  }

  /** The page to confirm. */
  public record PageRequest(@Nullable String page) {}

  /**
   * Confirms a page after a check: the last check's text becomes its confirmed policy and the page is active again.
   * 404 for an unknown page, 409 when no check has read its text.
   */
  @PostMapping("/api/admin/licence-pages/confirm")
  @Transactional
  public LicencePage confirm(@RequestHeader(name = AdminOrcids.TOKEN_HEADER, required = false) @Nullable String given,
      @RequestBody PageRequest req) {
    access.check(given);
    LicencePage p = req.page() == null ? null : pages.get(req.page().strip());
    if (p == null) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
    if (p.lastCheckText() == null || p.lastCheckHash() == null) {
      throw new ResponseStatusException(HttpStatus.CONFLICT, "no check has read the page yet");
    }
    String actor = access.actor(given);
    Instant now = Instant.now();
    pages.confirm(p.pageKey(), p.lastCheckText(), p.lastCheckHash(), actor, now);
    pages.addEvent(new LicencePageEvent(null, p.pageKey(), now, actor, "CONFIRMED", p.code(), p.code(),
        p.lastCheckHash(), null));
    changed(p.pageKey());
    return pages.get(p.pageKey());
  }

  /** Removes a page's mapping: its values map to nothing again. 204, or 404 for an unknown page. */
  @DeleteMapping("/api/admin/licence-pages")
  @Transactional
  public ResponseEntity<Void> remove(
      @RequestHeader(name = AdminOrcids.TOKEN_HEADER, required = false) @Nullable String given,
      @RequestParam String page) {
    access.check(given);
    LicencePage p = pages.get(page.strip());
    if (p == null) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
    pages.delete(p.pageKey());
    pages.addEvent(new LicencePageEvent(null, p.pageKey(), Instant.now(), access.actor(given), "REMOVED", p.code(),
        null, null, null));
    changed(p.pageKey());
    return ResponseEntity.noContent().build();
  }

  /** The works under the page follow (the indexer's LicenceReinterpretHandler); its unmapped values are settled. */
  private void changed(String key) {
    String payload = JsonNodeFactory.instance.objectNode().put("page", key).toString();
    queue.enqueue("LICENCE_REINTERPRET", payload, TaskPriority.REPROCESS,
        "licence-reinterpret:" + key + ":" + Instant.now().toEpochMilli());
    unmapped.deleteByPage(key);
  }

  private static ResponseEntity<Map<String, Object>> refused(String reason) {
    return ResponseEntity.badRequest().body(Map.of("error", reason));
  }
}

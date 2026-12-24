package org.catalogueoflife.garrulus.web.me;

import java.util.Collections;
import java.util.Iterator;
import java.util.List;
import java.util.NoSuchElementException;
import org.catalogueoflife.garrulus.store.account.AccountMapper;
import org.catalogueoflife.garrulus.store.account.AppUser;
import org.catalogueoflife.garrulus.store.account.Digest;
import org.catalogueoflife.garrulus.store.account.DigestMapper;
import org.catalogueoflife.garrulus.store.account.Hit;
import org.catalogueoflife.garrulus.store.account.HitMapper;
import org.catalogueoflife.garrulus.store.account.Subscription;
import org.catalogueoflife.garrulus.store.account.SubscriptionMapper;
import org.catalogueoflife.garrulus.store.registry.RegistrationMapper;
import org.catalogueoflife.garrulus.store.registry.SourceRegistration;
import org.catalogueoflife.garrulus.web.auth.CurrentUser;
import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.JsonNode;

/** Everything Garrulus holds about the signed-in account, as a download; and the deletion of the account. */
@RestController
public class AccountDataController {

  static final int HIT_PAGE = 1000;

  public record ExportedSubscription(long id, String type, String target, String label, boolean mainSubjectOnly,
      boolean newNamesOnly, boolean includeAbstractOnly, boolean includeReferences, JsonNode filters,
      String feedToken, Integer sinceYear, boolean paused, java.time.Instant created) {}

  public record ExportedHit(long id, long subscriptionId, long workId, String kind, java.time.Instant created,
      JsonNode names, Long digestId) {}

  /** The hits are read while the answer is written ({@link HitPages}). */
  public record Export(AppUser user, List<ExportedSubscription> subscriptions, Iterator<ExportedHit> hits,
      List<Digest> digests, List<SourceRegistration> registrations) {}

  private final AccountMapper accounts;
  private final SubscriptionMapper subscriptions;
  private final HitMapper hits;
  private final DigestMapper digests;
  private final RegistrationMapper registrations;
  private final CurrentUser currentUser;
  private final TransactionTemplate tx;

  public AccountDataController(AccountMapper accounts, SubscriptionMapper subscriptions, HitMapper hits,
      DigestMapper digests, RegistrationMapper registrations, CurrentUser currentUser,
      PlatformTransactionManager txManager) {
    this.accounts = accounts;
    this.registrations = registrations;
    this.subscriptions = subscriptions;
    this.hits = hits;
    this.digests = digests;
    this.currentUser = currentUser;
    this.tx = new TransactionTemplate(txManager);
  }

  @GetMapping("/api/me/export")
  public ResponseEntity<Export> export() {
    long userId = currentUser.require();
    AppUser user = accounts.findById(userId);
    if (user == null) {
      throw new ResponseStatusException(HttpStatus.UNAUTHORIZED);
    }
    List<Subscription> all = subscriptions.listByUser(userId);
    List<ExportedSubscription> subs = all.stream().map(AccountDataController::exported).toList();
    return ResponseEntity.ok()
        .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"garrulus-export.json\"")
        .body(new Export(user, subs, new HitPages(all), digests.listByUser(userId),
            registrations.listByUser(userId, Integer.MAX_VALUE)));
  }

  /**
   * The hits of the follows, newest first in each, read {@value #HIT_PAGE} at a time: a follow of a broad group has tens
   * of thousands, each with its names.
   */
  private final class HitPages implements Iterator<ExportedHit> {

    private final Iterator<Subscription> follows;
    private long follow;
    /** The last hit read, null when the follow has no further page. */
    private @Nullable Hit last;
    private Iterator<Hit> page = Collections.emptyIterator();

    HitPages(List<Subscription> follows) {
      this.follows = follows.iterator();
    }

    @Override
    public boolean hasNext() {
      while (!page.hasNext()) {
        if (last == null) {
          if (!follows.hasNext()) {
            return false;
          }
          follow = follows.next().id();
        }
        List<Hit> rows = hits.newest(follow, last, HIT_PAGE);
        last = rows.size() < HIT_PAGE ? null : rows.getLast();
        page = rows.iterator();
      }
      return true;
    }

    @Override
    public ExportedHit next() {
      if (!hasNext()) {
        throw new NoSuchElementException();
      }
      Hit h = page.next();
      return new ExportedHit(h.id(), h.subscriptionId(), h.workId(), h.kind(), h.created(),
          HitController.names(h.names()), h.digestId());
    }
  }

  private static ExportedSubscription exported(Subscription s) {
    return new ExportedSubscription(s.id(), s.type(), s.target(), s.label(), s.mainSubjectOnly(), s.newNamesOnly(),
        s.includeAbstractOnly(), s.includeReferences(), HitController.names(s.filters() == null ? "{}" : s.filters()),
        s.feedToken(), s.sinceYear(), s.paused(), s.created());
  }

  /** Hard delete: the account, its subscriptions, hits and digests (cascade) and all its sessions. */
  @DeleteMapping("/api/me")
  public ResponseEntity<Void> delete() {
    long userId = currentUser.require();
    tx.executeWithoutResult(status -> {
      accounts.deleteSessions(userId, null);
      registrations.deleteSignalsOfUser(userId); // the registrations themselves go with the account (cascade)
      accounts.delete(userId);
    });
    return ResponseEntity.noContent().build();
  }
}

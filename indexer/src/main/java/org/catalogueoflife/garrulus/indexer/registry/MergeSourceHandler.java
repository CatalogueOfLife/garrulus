package org.catalogueoflife.garrulus.indexer.registry;

import java.time.Clock;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import org.catalogueoflife.garrulus.finder.api.FinderJson;
import org.catalogueoflife.garrulus.indexer.route.VerifyRouteHandler;
import org.catalogueoflife.garrulus.indexer.task.TaskHandler;
import org.catalogueoflife.garrulus.store.route.SourceRouteMapper;
import org.catalogueoflife.garrulus.store.source.OpenalexAlias;
import org.catalogueoflife.garrulus.store.source.Source;
import org.catalogueoflife.garrulus.store.source.SourceAliasMapper;
import org.catalogueoflife.garrulus.store.source.SourceMapper;
import org.catalogueoflife.garrulus.store.task.Task;
import org.catalogueoflife.garrulus.store.task.TaskPriority;
import org.catalogueoflife.garrulus.store.task.TaskQueue;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;

/**
 * {@code MERGE_SOURCE}, payload {@code {"from":n,"into":n}}: merges one journal into another (an admin's decision, also
 * for journals that are followed). In one transaction: the identity keys of both journals are locked sorted, then the
 * two rows by id ({@code FOR UPDATE}), the rows are read again and the keys of that fresh read are locked once more (a
 * second round after the row locks, as the fold's partner round is; it can cross another writer, which then loses a
 * deadlock and is deferred, see below). Then the works move ({@link SourceMapper#moveWorks}, never deduplicated), the
 * rest as a fold moves it ({@link SourceFold#moveAll}), the redirect from the old id to the survivor is recorded, the
 * old journal is deleted and the survivor gains the identity it lacked ({@link SourceFold#fillIdentity}): it keeps its
 * title, tier, status, disciplines and curation. It also takes over the harvest state ({@link
 * SourceMapper#carryHarvestState}: onboarded, Crossref history, last harvest), and when it is followed (active, not
 * CEASED, CORE or BROAD) and still not onboarded afterwards, {@code ONBOARD_SOURCE} is queued as a promotion does.
 * Journals that both have an OpenAlex id are merged too: the survivor keeps its id, the removed journal's id becomes
 * one of its aliases ({@code source_openalex_alias}; the removed journal's own aliases and its not-duplicate marks move
 * along, in {@link SourceFold#moveAll}), and when the survivor is followed (active, not CEASED, CORE or BROAD) and
 * onboarded, {@code ONBOARD_SOURCE {"sourceId":kept,"alias":id}} reads the alias's last 120 days. A survivor that was
 * not onboarded before the merge stays so even when the removed journal was (that onboarding read the removed id, not
 * the kept one): it gets its normal onboarding, which reads its id and its aliases. The identity locks cover both journals'
 * ISSNs, OpenAlex ids and aliases, in the first and the second round.
 * A journal already gone, the same journal twice or a missing survivor end DONE with an INFO; a survivor that was
 * merged away itself (its id has a redirect) is replaced by its own survivor, and every refusal runs against that one.
 * In the same transaction the survivor's PENDING routes are verified when it is followed, and {@code IDENTIFY_SOURCE}
 * runs when it gained an ISSN.
 * A lost database deadlock defers the task by a minute without using an attempt, as {@link IdentifySourceHandler}.
 */
@Component
public class MergeSourceHandler implements TaskHandler {

  public static final String TYPE = "MERGE_SOURCE";
  private static final Logger LOG = LoggerFactory.getLogger(MergeSourceHandler.class);

  private final SourceMapper sources;
  private final SourceAliasMapper aliases;
  private final SourceFold fold;
  private final IdentityLocks locks;
  private final SourceRouteMapper routes;
  private final TaskQueue queue;
  private final TransactionTemplate tx;
  private final Clock clock;

  public MergeSourceHandler(SourceMapper sources, SourceAliasMapper aliases, SourceFold fold, IdentityLocks locks,
      SourceRouteMapper routes, TaskQueue queue, TransactionTemplate tx, Clock clock) {
    this.sources = sources;
    this.aliases = aliases;
    this.fold = fold;
    this.locks = locks;
    this.routes = routes;
    this.queue = queue;
    this.tx = tx;
    this.clock = clock;
  }

  @Override
  public String type() {
    return TYPE;
  }

  @Override
  public void handle(Task task) {
    JsonNode p = FinderJson.mapper().readTree(task.payload());
    if (!p.hasNonNull("from") || !p.hasNonNull("into")) {
      throw new IllegalArgumentException("MERGE_SOURCE needs from and into: " + task.payload());
    }
    long from = p.path("from").asLong();
    long into = p.path("into").asLong();
    try {
      tx.executeWithoutResult(status -> mergeLocked(from, into, task.priority()));
    } catch (RuntimeException e) {
      if (Deadlock.is(e)) throw Deadlock.defer(e, clock);
      throw e;
    }
  }

  /**
   * The merge itself; call inside a transaction (it holds the locks to its end), which also takes the follow-up tasks
   * (they are written by the same database, so a crash after the commit cannot lose them, and a rollback leaves none).
   * Does nothing (logged) when there is nothing to merge.
   */
  void mergeLocked(long from, long into, TaskPriority priority) {
    Source a = sources.get(from);
    Source b = sources.get(into);
    if (b == null && a != null) {
      // the target was merged away since this task was queued (A into B, then B into C): A belongs in C
      Long resolved = sources.redirectOf(into);
      if (resolved != null) {
        LOG.info("MERGE_SOURCE: source {} was merged into source {}, merging source {} there", into, resolved, from);
        into = resolved;
        b = sources.get(into);
      }
    }
    if (from == into) {
      LOG.info("MERGE_SOURCE: source {} cannot merge into itself, nothing to do", from);
      return;
    }
    if (a == null) {
      LOG.info("MERGE_SOURCE: source {} is gone (already merged?), nothing to do", from);
      return;
    }
    if (b == null) {
      LOG.info("MERGE_SOURCE: source {} is gone, source {} stays as it is", into, from);
      return;
    }
    locks.lock(keys(a, b), openalexKeys(a, b));
    // the rows in id order, so two merges (or a merge and an ISSN edit) cannot wait for each other's second row
    Source first = sources.getForUpdate(Math.min(from, into));
    Source second = sources.getForUpdate(Math.max(from, into));
    Source loser = from < into ? first : second;
    Source survivor = from < into ? second : first;
    if (loser == null || survivor == null) {
      LOG.info("MERGE_SOURCE: source {} or {} is gone meanwhile, nothing to do", from, into);
      return;
    }
    // a writer between the first read and the row locks may have changed the keys: take those too
    locks.lock(keys(loser, survivor), openalexKeys(loser, survivor));
    Set<String> before = new HashSet<>(survivor.issns() == null ? List.of() : survivor.issns());
    int works = sources.moveWorks(loser.id(), survivor.id());
    SourceFold.Moved moved = fold.moveAll(loser, survivor);
    // both have an OpenAlex id: the removed one stays known as an alias of the kept journal (after moveAll, which
    // repointed the removed journal's own aliases; before the delete, which would cascade them)
    String alias = loser.openalexId() != null && survivor.openalexId() != null ? loser.openalexId() : null;
    if (alias != null) aliases.add(alias, survivor.id());
    sources.carryHarvestState(loser.id(), survivor.id());
    if (alias != null && survivor.onboardedAt() == null) {
      // the removed id's onboarding says nothing about the kept id: the survivor stays not onboarded, so its normal
      // onboarding (below, or at its promotion) reads <id>|<aliases>
      sources.setOnboarded(survivor.id(), null);
    }
    sources.addRedirect(loser.id(), survivor.id());
    if (sources.deleteMerged(loser.id()) != 1) {
      throw new IllegalStateException("Source " + loser.id() + " could not be deleted; merge into " + survivor.id()
          + " abandoned");
    }
    fold.fillIdentity(loser, survivor);
    Source after = sources.get(survivor.id());
    boolean gained = after.issns() != null && !before.containsAll(after.issns());
    LOG.info("Merged source {} ({}) into source {} ({}): {} works, {} signals, {} identifiers, {} aliases, {} "
        + "not-duplicate marks and {} other rows moved{}{}", loser.id(), loser.title(), survivor.id(),
        survivor.title(), works, moved.signals(), moved.identifiers(), moved.aliases(), moved.marks(), moved.other(),
        alias != null ? ", OpenAlex id " + alias + " is now an alias" : "",
        gained ? ", the survivor gained ISSNs" : "");
    if (followed(after)) {
      VerifyRouteHandler.enqueuePending(routes, queue, after.id(), priority);
    }
    if (followed(after) && after.onboardedAt() == null && Boolean.TRUE.equals(after.active())
        && !"CEASED".equals(after.publicationStatus())) {
      // same task and dedup key as a promotion and the seeder: queued at most once
      queue.enqueue("ONBOARD_SOURCE", "{\"sourceId\":" + after.id() + "}", TaskPriority.BACKFILL,
          "onboard:" + after.id());
    }
    if (alias != null && survivor.onboardedAt() != null && followed(after) && Boolean.TRUE.equals(after.active())
        && !"CEASED".equals(after.publicationStatus())) {
      // the alias's own works of the last 120 days (older years come with the snapshot backfill)
      queue.enqueue("ONBOARD_SOURCE", "{\"sourceId\":" + after.id() + ",\"alias\":\"" + alias + "\"}",
          TaskPriority.BACKFILL, "onboard-alias:" + alias);
    }
    if (gained) {
      queue.enqueue(CandidateRegistry.IDENTIFY_TYPE, "{\"sourceId\":" + after.id() + "}", priority,
          "identify:s" + after.id());
    }
  }

  private static boolean followed(Source s) {
    return VerifyRouteHandler.followed(s);
  }

  private static List<String> keys(Source a, Source b) {
    List<String> out = new ArrayList<>(JournalCompletion.lookupIssns(a));
    for (String i : JournalCompletion.lookupIssns(b)) if (!out.contains(i)) out.add(i);
    return out;
  }

  /** Both journals' own OpenAlex ids and all their aliases (sorted, without duplicates). */
  private List<String> openalexKeys(Source a, Source b) {
    Set<String> out = new TreeSet<>();
    if (a.openalexId() != null) out.add(a.openalexId());
    if (b.openalexId() != null) out.add(b.openalexId());
    for (OpenalexAlias alias : aliases.forSources(List.of(a.id(), b.id()))) out.add(alias.openalexId());
    return new ArrayList<>(out);
  }
}

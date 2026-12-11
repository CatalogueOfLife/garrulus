package org.catalogueoflife.garrulus.indexer.finder;

import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.Supplier;
import org.catalogueoflife.garrulus.finder.api.Act;
import org.catalogueoflife.garrulus.finder.api.Block;
import org.catalogueoflife.garrulus.finder.api.BlockType;
import org.catalogueoflife.garrulus.finder.api.ClassificationContext;
import org.catalogueoflife.garrulus.finder.api.CodePoints;
import org.catalogueoflife.garrulus.finder.api.Document;
import org.catalogueoflife.garrulus.finder.api.FinderInfo;
import org.catalogueoflife.garrulus.finder.api.FinderJson;
import org.catalogueoflife.garrulus.finder.api.FinderOptions;
import org.catalogueoflife.garrulus.finder.api.FinderResult;
import org.catalogueoflife.garrulus.finder.api.Mention;
import org.catalogueoflife.garrulus.finder.api.NameFinder;
import org.catalogueoflife.garrulus.finder.gnfinder.GnfinderUnavailableException;
import org.catalogueoflife.garrulus.finder.remote.FinderUnavailableException;
import org.catalogueoflife.garrulus.finder.remote.RemoteNameFinder;
import org.catalogueoflife.garrulus.indexer.content.ResolveContentHandler;
import org.catalogueoflife.garrulus.indexer.lang.LanguageDetector;
import org.catalogueoflife.garrulus.indexer.lang.LanguageService;
import org.catalogueoflife.garrulus.indexer.service.Permit;
import org.catalogueoflife.garrulus.indexer.service.ServiceRegister;
import org.catalogueoflife.garrulus.indexer.task.ServiceOutageException;
import org.catalogueoflife.garrulus.indexer.task.TaskHandler;
import org.catalogueoflife.garrulus.store.content.ContentMapper;
import org.catalogueoflife.garrulus.store.index.ContextRow;
import org.catalogueoflife.garrulus.store.index.FinderRun;
import org.catalogueoflife.garrulus.store.index.IndexMapper;
import org.catalogueoflife.garrulus.store.index.MentionRow;
import org.catalogueoflife.garrulus.store.index.WorkFacts;
import org.catalogueoflife.garrulus.store.task.Task;
import org.catalogueoflife.garrulus.store.task.TaskQueue;
import org.catalogueoflife.garrulus.store.work.Work;
import org.catalogueoflife.garrulus.store.work.WorkMapper;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;

/**
 * {@code FIND_NAMES}, payload {@code {"workId":n}}. Loads the document of the work, runs the {@link NameFinder} and, in
 * one transaction, replaces the work's mentions, contexts and (through the cascade of
 * {@link IndexMapper#deleteWorkIndex}) its work names, then marks the work NAMES_FOUND. The index records the text level
 * the document was chosen at (the re-index hit rule judges the old index by it). A listed work (INDEXED) keeps
 * its state and its live index instead: the result replaces the work's pending index, which {@code MATCH_NAMES} swaps
 * in, so the work never drops out of the listings. "Already named" means named into the pending index when there is
 * one. After the commit it deletes the spool file and enqueues {@code MATCH_NAMES} at this task's priority and
 * run_after. A work without text skips the finder (on a re-index its empty result still replaces the old names). A
 * context's verbatim is stored capped at 200 code points. An outage of the finder defers the task by 30 minutes without
 * using an attempt. Without a configured finder this handler is not enabled and its tasks wait in the queue.
 *
 * <p>With {@code "force":true} (reprocessing) the finder runs even when the document was already named. When a named
 * FULLTEXT work's full text is gone (spool purged, blob missing), a forced run does not fall back to the abstract: it
 * writes nothing and enqueues {@code RESOLVE_CONTENT {"workId":n,"freeOnly":true,"reprocess":true}} (dedup
 * {@code content:<id>:reprocess:<configHash12>}), which fetches the text again from the free routes and, if it finds
 * it, enqueues a forced FIND_NAMES marked {@code "refetched":true}. Such a run never asks for another re-fetch: if the
 * text is gone again, the work keeps its names (WARN).
 *
 * <p>Every finder run reports to the {@link ServiceRegister}: to {@code FINDER} for a finder service, else to
 * {@code GNFINDER}. An unavailable gnfinder or finder service is a failure, a finished run an answer; while the service
 * is held down, the task fails fast with {@link org.catalogueoflife.garrulus.indexer.service.ServiceDown} (the
 * dispatcher defers it) without calling the finder. Asking the finder's info contacts no service (it is local or kept)
 * and reports nothing.
 */
@Component
public class FindNamesHandler implements TaskHandler {

  public static final String TYPE = "FIND_NAMES";
  public static final String NEXT_TYPE = "MATCH_NAMES";
  static final Duration OUTAGE_DELAY = Duration.ofMinutes(30);
  static final int INSERT_CHUNK = 1000;
  static final int SNIPPET_MARGIN = 80;
  static final int SNIPPET_MAX = 200;
  private static final Logger LOG = LoggerFactory.getLogger(FindNamesHandler.class);
  /** States in which a work is listed by the public API: a re-index of such a work goes to the pending index. */
  private static final Set<String> LISTED = Set.of("INDEXED", "NOTIFIED");

  private final NameFinder finder;
  private final DocumentLoader loader;
  private final Spool spool;
  private final WorkMapper works;
  private final ContentMapper contents;
  private final IndexMapper index;
  private final TaskQueue queue;
  private final TransactionTemplate tx;
  private final Clock clock;
  private final LanguageService languages;
  private final ServiceRegister register;
  /** The register's id of the service the finder calls. */
  private final String serviceId;

  public FindNamesHandler(ObjectProvider<NameFinder> finder, DocumentLoader loader, Spool spool, WorkMapper works,
      ContentMapper contents, IndexMapper index, TaskQueue queue, TransactionTemplate tx, Clock clock,
      LanguageService languages, ServiceRegister register) {
    this.languages = languages;
    this.register = register;
    this.finder = finder.getIfAvailable();
    this.serviceId = this.finder instanceof RemoteNameFinder ? "FINDER" : "GNFINDER";
    this.loader = loader;
    this.spool = spool;
    this.works = works;
    this.contents = contents;
    this.index = index;
    this.queue = queue;
    this.tx = tx;
    this.clock = clock;
    if (this.finder == null) {
      LOG.warn("No name finder configured (set GARRULUS_FINDER_URL or FINDER_DICTIONARY): "
          + "FIND_NAMES tasks wait in the queue");
    } else if (this.finder instanceof ReloadableNameFinder r && !r.ready()) {
      LOG.warn("The name finder has no dictionary yet (BUILD_DICTIONARY builds it): FIND_NAMES tasks are deferred");
    }
  }

  @Override
  public String type() {
    return TYPE;
  }

  @Override
  public boolean enabled() {
    return finder != null;
  }

  @Override
  public void handle(Task task) throws Exception {
    JsonNode payload = FinderJson.mapper().readTree(task.payload());
    long workId = payload.path("workId").asLong();
    if (finder instanceof ReloadableNameFinder r && !r.ready()) {
      throw new ServiceOutageException("finder", clock.instant().plus(OUTAGE_DELAY));
    }
    boolean force = payload.path("force").asBoolean(false);
    Work work = works.get(workId);
    if (work == null) {
      LOG.warn("FIND_NAMES for unknown work {}", workId);
      return;
    }
    // A repeat (redelivery, or a second task for the same text) is a no-op that only makes sure MATCH_NAMES is queued.
    // Never fall back to the abstract when the full text that was already named is merely gone from the spool.
    String chosen = DocumentLoader.chosenSha(work, work.textLevel(), contents.listByWork(workId));
    Named named = named(workId);
    if (!force && named != null && chosen.equals(named.sha())) {
      finish(task, workId, named.run(), chosen, chosen);
      return;
    }

    DocumentLoader.Loaded loaded = loader.load(work);
    if (force && named != null && "abstract".equals(loaded.diagnostics().get("fallback"))) {
      refetch(task, workId, payload.path("refetched").asBoolean(false));
      return;
    }
    Document doc = loaded.doc();
    Map<String, String> diagnostics = new LinkedHashMap<>(loaded.diagnostics());

    // a document without blocks has no text: no finder call, no mentions
    FinderResult result = doc.blocks().isEmpty() ? null : guarded(() -> finder.find(doc, FinderOptions.defaults()));
    FinderInfo info = result == null ? info() : result.info();
    if (result != null) diagnostics.putAll(result.diagnostics());

    long[] runId = new long[1];
    String[] namedSha = new String[1];
    tx.executeWithoutResult(status -> {
      index.lockWork(workId); // finder runs on one work are serial; re-check what the winner did
      Named current = named(workId);
      if (!force && current != null && (current.sha().equals(chosen) || current.sha().equals(loaded.docSha()))) {
        runId[0] = current.run();
        namedSha[0] = current.sha();
        return;
      }
      runId[0] = index.finderRunId(new FinderRun(null, info.name(), info.version(), info.configHash(),
          info.dictionaryKey()));
      WorkFacts facts = index.workFacts(workId);
      if (facts != null && LISTED.contains(facts.state())) {
        // a re-index: the live index stays until MATCH_NAMES swaps the pending one in
        index.deletePendingIndex(workId);
        if (result != null) store(workId, doc, result, diagnostics, true);
        index.setPending(workId, runId[0], loaded.docSha(), FinderJson.mapper().writeValueAsString(diagnostics),
            work.textLevel());
      } else {
        index.deleteWorkIndex(workId);
        if (result != null) store(workId, doc, result, diagnostics, false);
        index.setNamesFound(workId, runId[0], loaded.docSha(), work.textLevel());
        index.setDiagnostics(workId, FinderJson.mapper().writeValueAsString(diagnostics));
      }
      namedSha[0] = loaded.docSha();
    });
    decideLanguage(work, loaded, result);
    finish(task, workId, runId[0], namedSha[0], loaded.docSha());
  }

  /**
   * After the names are stored: the language evidence of the work's title (its found names masked) and abstract and,
   * for a full text that was read (not the abstract fallback), of its body; then the decision. Done here, with the
   * work named, so that the decision does not depend on when the harvest ran, and a translation of the title (when
   * enabled) finds its mentions. Redelivery repeats it harmlessly.
   */
  private void decideLanguage(Work work, DocumentLoader.Loaded loaded, @Nullable FinderResult result) {
    Work current = works.get(work.id());
    if (current == null) return;
    languages.detectFromWork(current, titleNames(loaded.doc(), result));
    if ("FULLTEXT".equals(current.textLevel()) && !"abstract".equals(loaded.diagnostics().get("fallback"))) {
      languages.detectFromDocument(current.id(), loaded.doc());
    }
    languages.decide(current.id());
  }

  /**
   * The names found in the document's TITLE blocks, as spans for masking the work's title; the detector masks a span
   * only where the work's title has its verbatim at its offsets.
   */
  static List<LanguageDetector.Span> titleNames(Document doc, @Nullable FinderResult result) {
    if (result == null) return List.of();
    Set<String> titleBlocks = new HashSet<>();
    for (Block b : doc.blocks()) {
      if (b.type() == BlockType.TITLE) titleBlocks.add(b.id());
    }
    List<LanguageDetector.Span> out = new ArrayList<>();
    for (Mention m : result.mentions()) {
      if (titleBlocks.contains(m.blockId())) out.add(new LanguageDetector.Span(m.start(), m.end(), m.verbatim()));
    }
    return out;
  }

  /**
   * A forced run whose full text is gone: asks the free routes for it again, keeping the names meanwhile, unless this
   * run already followed such a re-fetch.
   */
  private void refetch(Task task, long workId, boolean refetched) {
    if (refetched) {
      LOG.warn("Full text of work {} is gone again after its re-fetch: the work keeps its names", workId);
      return;
    }
    String hash = info().configHash();
    queue.enqueue(ResolveContentHandler.TYPE, "{\"workId\":" + workId + ",\"freeOnly\":true,\"reprocess\":true}",
        task.priority(), "content:" + workId + ":reprocess:" + hash.substring(0, Math.min(12, hash.length())),
        task.runAfter());
  }

  /** The document sha and finder run the work was last named with. */
  private record Named(String sha, long run) {}

  /** What the work was last named with: its pending index if it has one, else its live index; null if never named. */
  private @Nullable Named named(long workId) {
    Long pendingRun = index.pendingFinderRun(workId);
    if (pendingRun != null) return new Named(index.pendingDocSha(workId), pendingRun);
    String sha = index.namesDocSha(workId);
    Long run = index.currentFinderRun(workId);
    return sha == null || run == null ? null : new Named(sha, run);
  }

  /**
   * Queues MATCH_NAMES first, so that a crash after the spool is gone cannot lose it, then drops the spool files. The
   * follow-up takes the place of this task in the queue (its priority and run_after), so it runs before the peers
   * queued after this one instead of behind the whole backlog.
   */
  private void finish(Task task, long workId, long runId, String namedSha, String loadedSha) {
    queue.enqueue(NEXT_TYPE, "{\"workId\":" + workId + "}", task.priority(),
        "match:" + workId + ":" + runId + ":" + namedSha.substring(0, 12), task.runAfter());
    spool.delete(workId, namedSha);
    spool.delete(workId, loadedSha);
  }

  /** The register's id of the service the finder calls: {@code FINDER} for a finder service, else {@code GNFINDER}. */
  String serviceId() {
    return serviceId;
  }

  /**
   * Runs a finder run, reported to the service register: while the service is held down it throws
   * {@link org.catalogueoflife.garrulus.indexer.service.ServiceDown} without calling the finder; an unavailable finder
   * is a failure and defers the task by 30 minutes without using an attempt; a run that returns is an answer. Any
   * other failure (one document) reports nothing.
   */
  <T> T guarded(Supplier<T> call) {
    try (Permit permit = register.acquire(serviceId)) {
      return run(call, permit);
    }
  }

  /** The finder's info: local or kept by the finder, so nothing is reported (an outage still defers the task). */
  private FinderInfo info() {
    return run(finder::info, null);
  }

  private <T> T run(Supplier<T> call, @Nullable Permit permit) {
    T result;
    try {
      result = call.get();
    } catch (RuntimeException e) {
      for (Throwable t = e; t != null; t = t.getCause()) {
        String service = t instanceof GnfinderUnavailableException ? "gnfinder"
            : t instanceof FinderUnavailableException ? "finder" : null;
        if (service != null) {
          if (permit != null) report(permit, t);
          throw new ServiceOutageException(service, clock.instant().plus(OUTAGE_DELAY), e);
        }
        if (t.getCause() == t) break;
      }
      throw e;
    }
    if (permit != null) permit.ok();
    return result;
  }

  /** An unavailable finder: a failure, but an unknown host of a local service is a configuration error. */
  private static void report(Permit permit, Throwable unavailable) {
    String message = String.valueOf(unavailable.getMessage());
    for (Throwable t = unavailable; t != null; t = t.getCause()) {
      if (t instanceof java.net.UnknownHostException) {
        permit.unknownHost(message);
        return;
      }
      if (t.getCause() == t) break;
    }
    permit.failed(message);
  }

  /** Inserts contexts and mentions into the live index, or with {@code pending} into the pending index. */
  private void store(long workId, Document doc, FinderResult result, Map<String, String> diagnostics,
      boolean pending) {
    Map<String, Block> blocks = new HashMap<>();
    doc.blocks().forEach(b -> blocks.put(b.id(), b));

    Map<String, Long> contextIds = new HashMap<>();
    for (ClassificationContext c : result.contexts()) {
      ContextRow row = new ContextRow(null, workId, c.id(), cap(c.verbatim(), SNIPPET_MAX),
          FinderJson.mapper().writeValueAsString(c.ranks()), c.scope().name(), c.blockId(), c.untilBlockId());
      long id = pending ? index.insertPendingContext(row) : index.insertContext(row);
      contextIds.put(c.id(), id);
    }
    Map<String, String> actTypes = new HashMap<>();
    for (Act a : result.acts()) actTypes.putIfAbsent(a.mentionId(), a.type().name());

    // only mentions that point at an exact span of their block are stored
    List<Mention> valid = new ArrayList<>();
    for (Mention m : result.mentions()) {
      Block b = blocks.get(m.blockId());
      if (b != null && m.start() >= 0 && m.end() > m.start() && m.end() <= CodePoints.length(b.text())
          && CodePoints.slice(b.text(), m.start(), m.end()).equals(m.verbatim()) && !m.name().isBlank()) {
        valid.add(m);
      }
    }
    if (valid.size() < result.mentions().size()) {
      diagnostics.put("droppedMentions", Integer.toString(result.mentions().size() - valid.size()));
      LOG.warn("Work {}: dropped {} mentions that do not point at their text", workId,
          result.mentions().size() - valid.size());
    }

    // name strings in name order, so that concurrent works lock their rows in the same order
    Map<String, Long> nameIds = new TreeMap<>();
    Map<String, Mention> firstByName = new HashMap<>();
    valid.forEach(m -> firstByName.putIfAbsent(m.name(), m));
    for (String name : new TreeMap<>(firstByName).keySet()) {
      Mention m = firstByName.get(name);
      nameIds.put(name, index.nameStringId(name, m.kind().name(), m.rank() == null ? null : m.rank().name()));
    }

    List<MentionRow> rows = new ArrayList<>(valid.size());
    for (Mention m : valid) {
      Block b = blocks.get(m.blockId());
      rows.add(new MentionRow(null, workId, nameIds.get(m.name()), b.id(), b.type().name(), m.start(), m.end(),
          m.verbatim(), m.authorship(), m.qualifier(), (float) m.confidence(), actTypes.get(m.id()),
          m.contextId() == null ? null : contextIds.get(m.contextId()), snippet(b.text(), m.start(), m.end()),
          FinderJson.mapper().writeValueAsString(m.evidence())));
    }
    for (int i = 0; i < rows.size(); i += INSERT_CHUNK) {
      List<MentionRow> chunk = rows.subList(i, Math.min(rows.size(), i + INSERT_CHUNK));
      if (pending) {
        index.insertPendingMentions(chunk);
      } else {
        index.insertMentions(chunk);
      }
    }
  }

  /**
   * At most {@code max} code points of the text: a context's verbatim may be a whole heading block, and of a closed
   * full text only snippets may be kept.
   */
  static String cap(String text, int max) {
    return CodePoints.length(text) <= max ? text : CodePoints.slice(text, 0, max);
  }

  /**
   * The text 80 code points either side of the span, cut at the block's edges, with a word cut by the margin dropped
   * at either end; at most 200 code points.
   */
  static String snippet(String text, int start, int end) {
    int[] cps = text.codePoints().toArray();
    int margin = Math.max(0, Math.min(SNIPPET_MARGIN, (SNIPPET_MAX - (end - start)) / 2));
    int from = Math.max(0, start - margin);
    int to = Math.min(cps.length, end + margin);
    if (from > 0 && !Character.isWhitespace(cps[from - 1])) {
      while (from < start && !Character.isWhitespace(cps[from])) from++;
    }
    while (from < start && Character.isWhitespace(cps[from])) from++;
    if (to < cps.length && !Character.isWhitespace(cps[to])) {
      while (to > end && !Character.isWhitespace(cps[to - 1])) to--;
    }
    while (to > end && Character.isWhitespace(cps[to - 1])) to--;
    return new String(cps, from, Math.min(to - from, SNIPPET_MAX));
  }
}

package org.catalogueoflife.garrulus.indexer.lang;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.catalogueoflife.garrulus.finder.api.FinderJson;
import org.catalogueoflife.garrulus.indexer.finder.DocumentLoader;
import org.catalogueoflife.garrulus.indexer.task.TaskHandler;
import org.catalogueoflife.garrulus.store.content.Content;
import org.catalogueoflife.garrulus.store.content.ContentMapper;
import org.catalogueoflife.garrulus.store.search.SearchMapper;
import org.catalogueoflife.garrulus.store.search.TitleMentionRow;
import org.catalogueoflife.garrulus.store.task.Task;
import org.catalogueoflife.garrulus.store.task.TaskPriority;
import org.catalogueoflife.garrulus.store.task.TaskQueue;
import org.catalogueoflife.garrulus.store.work.Work;
import org.catalogueoflife.garrulus.store.work.WorkMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;

/**
 * {@code DETECT_LANGUAGE}, payload {@code {"afterId":0,"batch":1000,"all":false}} (all optional) or {@code {"workIds":[…]}}:
 * detects the language of each work from its title and abstract and, when the full text is retained (open licence), from that
 * as well, then decides again. A full batch enqueues the continuation (from its last id) with the key
 * {@code detect-language:next:<all|undecided>:<this task's afterId>} at this task's
 * priority and run_after. By default only works whose language was never decided (no {@code language_source}, the legacy
 * rows) or is UNDECIDED are read, so a repeated run costs little; {@code "all":true} decides every work again (after a
 * change of the detector or its thresholds); {@code workIds} always decides the works named. A FULLTEXT row whose
 * full text is no longer retained is removed. The title is read with its stored names masked (the live index's TITLE
 * mentions; a work without them is read as it is).
 * The continuation carries the same {@code all}. a {@code workIds} task has none (its enqueuer uses {@link #idsKey}). Idempotent: evidence
 * rows are replaced and a decision is written only when it changes. Enqueued by hand, to re-decide existing works
 * after a change of the detector or of the decision rule; a work's own harvest and naming decide it otherwise.
 */
@Component
public class DetectLanguageHandler implements TaskHandler {

  public static final String TYPE = "DETECT_LANGUAGE";
  static final int DEFAULT_BATCH = 1000;
  static final int MAX_BATCH = 10000;
  private static final Logger LOG = LoggerFactory.getLogger(DetectLanguageHandler.class);

  private final LanguageService languages;
  private final WorkMapper works;
  private final ContentMapper contents;
  private final DocumentLoader loader;
  private final TaskQueue queue;
  private final SearchMapper search;

  public DetectLanguageHandler(LanguageService languages, WorkMapper works, ContentMapper contents,
      DocumentLoader loader, TaskQueue queue, SearchMapper search) {
    this.languages = languages;
    this.works = works;
    this.contents = contents;
    this.loader = loader;
    this.queue = queue;
    this.search = search;
  }

  @Override
  public String type() {
    return TYPE;
  }

  /** The dedup key of the continuation of the batch after {@code afterId}: one per batch, whatever the batch read. */
  static String continuationKey(boolean all, long afterId) {
    return "detect-language:next:" + (all ? "all" : "undecided") + ":" + afterId;
  }

  /** The dedup key of a {@code workIds} task: {@code detect-language:ids:<sha12 of the sorted ids>}. */
  public static String idsKey(List<Long> ids) {
    List<Long> sorted = new ArrayList<>(ids);
    sorted.sort(Long::compare);
    try {
      byte[] d = MessageDigest.getInstance("SHA-1").digest(sorted.toString().getBytes(StandardCharsets.UTF_8));
      return "detect-language:ids:" + HexFormat.of().formatHex(d, 0, 6);
    } catch (NoSuchAlgorithmException e) {
      throw new IllegalStateException(e);
    }
  }

  /** Enqueues a {@code workIds} task under {@link #idsKey}. */
  public static void enqueueIds(TaskQueue queue, List<Long> ids, TaskPriority priority) {
    queue.enqueue(TYPE, FinderJson.mapper().writeValueAsString(java.util.Map.of("workIds", ids)), priority,
        idsKey(ids));
  }

  @Override
  public void handle(Task task) throws Exception {
    JsonNode p = FinderJson.mapper().readTree(task.payload());
    if (p.has("workIds")) {
      List<Work> named = new ArrayList<>();
      for (JsonNode id : p.path("workIds")) {
        Work w = works.get(id.asLong());
        if (w != null) named.add(w);
      }
      redecide(named);
      return;
    }
    long afterId = p.path("afterId").asLong(0);
    int batch = Math.max(1, Math.min(MAX_BATCH, p.path("batch").asInt(DEFAULT_BATCH)));
    boolean all = p.path("all").asBoolean(false);
    List<Work> ws = all ? works.listAfter(afterId, batch) : works.listUndecidedAfter(afterId, batch);
    redecide(ws);
    LOG.info("Detected the language of {} works after work id {}", ws.size(), afterId);
    if (ws.size() == batch) {
      long last = ws.get(ws.size() - 1).id();
      // keyed on this task's own afterId, not on the last id read: the default mode selects by state, so a retried
      // batch can end at another id, and a key from that id would start a second chain (M6c finding L3)
      queue.enqueue(TYPE, "{\"afterId\":" + last + ",\"batch\":" + batch + (all ? ",\"all\":true" : "") + "}",
          task.priority(),
          continuationKey(all, afterId), task.runAfter());
    }
  }

  /** Decides each work again, with the stored TITLE mentions of the batch read in one query. */
  private void redecide(List<Work> ws) {
    if (ws.isEmpty()) return;
    Map<Long, List<LanguageDetector.Span>> names = new HashMap<>();
    for (TitleMentionRow m : search.titleMentions(ws.stream().map(Work::id).toList())) {
      names.computeIfAbsent(m.workId(), k -> new ArrayList<>())
          .add(new LanguageDetector.Span(m.startCp(), m.endCp(), m.verbatim()));
    }
    for (Work w : ws) redecide(w, names.getOrDefault(w.id(), List.of()));
  }

  private void redecide(Work w, List<LanguageDetector.Span> titleNames) {
    languages.detectFromWork(w, titleNames);
    boolean fulltext = false;
    if ("FULLTEXT".equals(w.textLevel())) {
      Optional<Content> row = Content.newestFullText(contents.listByWork(w.id()));
      if (row.isPresent() && Boolean.TRUE.equals(row.get().retained())) {
        DocumentLoader.Loaded loaded = loader.load(w);
        if (!"abstract".equals(loaded.diagnostics().get("fallback"))) {
          languages.detectFromDocument(w.id(), loaded.doc());
          fulltext = true;
        }
      }
    }
    if (!fulltext) languages.dropFulltext(w.id());
    languages.decide(w.id());
  }
}

package org.catalogueoflife.garrulus.indexer.content.pdf;

import java.util.List;
import org.catalogueoflife.garrulus.finder.api.FinderJson;
import org.catalogueoflife.garrulus.indexer.content.ResolveContentHandler;
import org.catalogueoflife.garrulus.indexer.task.TaskHandler;
import org.catalogueoflife.garrulus.store.content.PdfLinkMapper;
import org.catalogueoflife.garrulus.store.task.Task;
import org.catalogueoflife.garrulus.store.task.TaskPriority;
import org.catalogueoflife.garrulus.store.task.TaskQueue;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;

/**
 * {@code PDF_PENDING}, payload {@code {"afterId":0,"limit":1000}} (admin only, never scheduled): catches the works up
 * whose PDF candidates were stored before the route existed or while it was off. For each work without full text that has
 * a candidate never tried it enqueues {@code RESOLVE_CONTENT {"workId":n}} at REPROCESS (key
 * {@code resolve:pdf:<id>}); a full page continues with the next one (key {@code pdf-pending:next:<afterId>}) at
 * REPROCESS. A work that was tried drops out of the selection, so a repeated run only reads what is new.
 */
@Component
public class PdfPendingHandler implements TaskHandler {

  public static final String TYPE = "PDF_PENDING";
  static final int DEFAULT_LIMIT = 1000;
  static final int MAX_LIMIT = 10000;
  private static final Logger LOG = LoggerFactory.getLogger(PdfPendingHandler.class);

  private final PdfLinkMapper links;
  private final TaskQueue queue;

  public PdfPendingHandler(PdfLinkMapper links, TaskQueue queue) {
    this.links = links;
    this.queue = queue;
  }

  @Override
  public String type() {
    return TYPE;
  }

  @Override
  public void handle(Task task) throws Exception {
    JsonNode p = FinderJson.mapper().readTree(task.payload());
    long afterId = p.path("afterId").asLong(0);
    int limit = Math.max(1, Math.min(MAX_LIMIT, p.path("limit").asInt(DEFAULT_LIMIT)));
    List<Long> ids = links.workIdsWithUntriedCandidates(afterId, limit);
    for (long id : ids) {
      queue.enqueue(ResolveContentHandler.TYPE, "{\"workId\":" + id + "}", TaskPriority.REPROCESS, "resolve:pdf:" + id,
          task.runAfter());
    }
    LOG.info("PDF pending: {} works after work id {} queued for RESOLVE_CONTENT", ids.size(), afterId);
    if (ids.size() == limit) {
      queue.enqueue(TYPE, "{\"afterId\":" + ids.get(ids.size() - 1) + ",\"limit\":" + limit + "}",
          TaskPriority.REPROCESS, "pdf-pending:next:" + afterId, task.runAfter());
    }
  }
}

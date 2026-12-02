package org.catalogueoflife.garrulus.eval.corpus;

import org.catalogueoflife.garrulus.finder.api.Document;
import org.catalogueoflife.garrulus.finder.doc.FlatText;
import tools.jackson.databind.JsonNode;

/**
 * Puts the text of a live curated document back: the work from the Garrulus API (or the cache the selection filled) and
 * Crossref's abstract, rebuilt by {@link LiveDocuments}. {@link CorpusStore} verifies the SHA-256.
 */
public class LiveAbstractRefetcher implements TextRefetcher {
  private final LiveSource source;

  public LiveAbstractRefetcher(LiveSource source) {
    this.source = source;
  }

  @Override
  public String refetch(GoldDocument stored) {
    JsonNode work = source.work(LiveDocuments.workId(stored.docId()));
    if (work == null) throw new IllegalStateException("Garrulus no longer lists " + stored.docId());
    Document d = LiveDocuments.document(work, source.jats(work.path("doi").asString(null)));
    if (d == null) throw new IllegalStateException("Garrulus no longer serves an abstract for " + stored.docId());
    return FlatText.of(d).text();
  }
}

package org.catalogueoflife.garrulus.eval.corpus;

import org.catalogueoflife.garrulus.finder.api.Document;
import org.catalogueoflife.garrulus.finder.doc.FlatText;
import org.catalogueoflife.garrulus.finder.api.FinderJson;
import org.jspecify.annotations.Nullable;
import tools.jackson.databind.JsonNode;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

/**
 * Puts the text of a curated abstract back by re-fetching its OpenAlex work (one single-record call) and rebuilding the
 * document exactly as the selection did. {@link CorpusStore} then verifies the SHA-256, so a changed abstract is reported
 * instead of silently shifting the gold offsets.
 *
 * <p>With a cache directory the answer is kept in {@code works/<OpenAlex id>.json} and read from there next time, so a
 * run needs no network once the files exist (they may also be written by hand, from curl). The cache sits here and not
 * in {@link OpenAlexClient#getWork}, whose other callers want the current record.
 */
public class OpenAlexAbstractRefetcher implements TextRefetcher {
  private final OpenAlexClient openAlex;
  private final @Nullable Path cache;

  public OpenAlexAbstractRefetcher(OpenAlexClient openAlex) {
    this(openAlex, null);
  }

  /** @param cache directory for the answers, null for none */
  public OpenAlexAbstractRefetcher(OpenAlexClient openAlex, @Nullable Path cache) {
    this.openAlex = openAlex;
    this.cache = cache;
  }

  @Override
  public String refetch(GoldDocument stored) {
    String id = OpenAlexAbstracts.openAlexId(stored.docId());
    Path file = cache == null ? null : cache.resolve("works").resolve(id + ".json");
    JsonNode work = file != null && Files.isRegularFile(file) ? read(file) : null;
    if (work == null) {
      work = openAlex.getWork(id);
      write(file, work);
    }
    Document d = OpenAlexAbstracts.document(work, Map.of());
    if (d == null) throw new IllegalStateException("OpenAlex no longer serves an abstract for " + stored.docId());
    return FlatText.of(d).text();
  }

  private static JsonNode read(Path file) {
    try {
      return FinderJson.mapper().readTree(Files.readString(file));
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  private static void write(@Nullable Path file, JsonNode work) {
    if (file == null) return;
    try {
      Files.createDirectories(file.getParent());
      Files.writeString(file, FinderJson.mapper().writeValueAsString(work));
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }
}

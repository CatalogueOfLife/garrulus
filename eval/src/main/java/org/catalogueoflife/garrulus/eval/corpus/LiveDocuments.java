package org.catalogueoflife.garrulus.eval.corpus;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.catalogueoflife.garrulus.finder.api.Block;
import org.catalogueoflife.garrulus.finder.api.BlockType;
import org.catalogueoflife.garrulus.finder.api.Document;
import org.catalogueoflife.garrulus.finder.doc.AbstractConverter;
import org.jspecify.annotations.Nullable;
import tools.jackson.databind.JsonNode;

/**
 * The document the production finder reads for an abstract-level work, rebuilt from the public API: the title and the
 * abstract through {@link AbstractConverter#fromParts}, with Crossref's JATS abstract when there is one (its italics are
 * kept, as in production), else the API's plain abstract. The selection and {@link LiveAbstractRefetcher} share it.
 */
public final class LiveDocuments {
  /** The docId prefix of live documents: {@code garrulus:<work id>}. */
  public static final String PREFIX = "garrulus:";
  public static final String LIVE_EN = "LIVE_EN";
  public static final String LIVE_NON_EN = "LIVE_NON_EN";

  private LiveDocuments() {}

  public static String stratum(@Nullable String language) {
    return "en".equals(language) ? LIVE_EN : LIVE_NON_EN;
  }

  /** The document, null when the work has no abstract. */
  public static @Nullable Document document(JsonNode work, @Nullable String jats) {
    String id = PREFIX + work.path("id").asLong();
    String title = work.path("title").asString(null);
    String abs = work.path("abstract").asString(null);
    Document d = AbstractConverter.fromParts(id, title, abs, jats);
    if (d.blocks().stream().noneMatch(b -> b.type() == BlockType.ABSTRACT)) return null;
    String lang = work.path("language").asString("");
    return new Document(d.id(), lang.isBlank() ? null : lang, d.blocks(), Map.of("stratum", stratum(lang)));
  }

  /**
   * The document of the work's full text when the API serves it (its {@code text} array: id, type, level and text of each
   * block, no styles), else {@link #document}. Null when there is neither.
   */
  public static @Nullable Document fullOrAbstract(JsonNode work, @Nullable String jats) {
    JsonNode text = work.path("text");
    if (!text.isArray() || text.isEmpty()) return document(work, jats);
    List<Block> blocks = new ArrayList<>();
    for (JsonNode b : text) {
      blocks.add(new Block(b.path("id").asString(), BlockType.valueOf(b.path("type").asString()), b.path("level").asInt(0),
          b.path("text").asString(), List.of(), List.of()));
    }
    String lang = work.path("language").asString("");
    return new Document(PREFIX + work.path("id").asLong(), lang.isBlank() ? null : lang, blocks, Map.of("stratum", stratum(lang)));
  }

  /** The work id of a live docId. */
  public static long workId(String docId) {
    if (!docId.startsWith(PREFIX)) throw new IllegalArgumentException("Not a live document: " + docId);
    return Long.parseLong(docId.substring(PREFIX.length()));
  }
}

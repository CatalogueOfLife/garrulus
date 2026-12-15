package org.catalogueoflife.garrulus.indexer.index;

import org.catalogueoflife.garrulus.finder.api.FinderJson;
import org.jspecify.annotations.Nullable;
import tools.jackson.databind.JsonNode;

/**
 * Reads the genus guard's facts from a stored {@code mention.evidence} (the finder's {@code Evidence} plus
 * {@code "rankWord":true}, see {@code FindNamesHandler}). Empty, missing or unreadable JSON gives false.
 */
public final class MentionEvidence {

  private MentionEvidence() {}

  /** True if a generator of the mention is ITALIC or TAXON_MARKUP. */
  public static boolean marked(@Nullable String evidenceJson) {
    JsonNode e = read(evidenceJson);
    if (e == null) return false;
    for (JsonNode g : e.path("generators")) {
      String s = g.asString("");
      if (s.equals("ITALIC") || s.equals("TAXON_MARKUP")) return true;
    }
    return false;
  }

  /** True if a rank word naming the mention's rank stands beside it ("the genus Sousa"). */
  public static boolean rankWord(@Nullable String evidenceJson) {
    JsonNode e = read(evidenceJson);
    return e != null && e.path("rankWord").asBoolean(false);
  }

  private static @Nullable JsonNode read(@Nullable String json) {
    if (json == null || json.isBlank()) return null;
    try {
      return FinderJson.mapper().readTree(json);
    } catch (RuntimeException e) {
      return null;
    }
  }
}

package org.catalogueoflife.garrulus.eval.corpus;

import java.util.List;
import org.jspecify.annotations.Nullable;
import tools.jackson.databind.JsonNode;

/** What the live curated set reads from a running Garrulus (its public API) and from Crossref. */
public interface LiveSource {
  /** The highest work id; ids are sampled from 1 to it. */
  long maxId();

  /**
   * The ids of the listed works of a language, or null when the language has more works than the list endpoint can page
   * (offset at most 10,000): those are sampled by random work id.
   */
  @Nullable List<Long> ids(String language);

  /** GET /api/works/{id}, null when there is no such work. */
  @Nullable JsonNode work(long id);

  /** The JATS abstract Crossref holds for the DOI, null for none. */
  @Nullable String jats(@Nullable String doi);
}

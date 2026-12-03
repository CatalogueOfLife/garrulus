package org.catalogueoflife.garrulus.eval.corpus;

import org.catalogueoflife.garrulus.finder.pipeline.AuthorshipAttacher;
import org.gbif.nameparser.api.Rank;
import org.jspecify.annotations.Nullable;

/**
 * A gold name; offsets are code points of the block text, end exclusive. fullName is joined from the reg attributes (Pensoft),
 * or (curated) the text without a species' authorship printed before the rank marker.
 * authorship is the verbatim authorship printed right after the name ("(Rathke, 1843)", "L."); only the curated set
 * annotates it, so null there means the name has none, and elsewhere that it was not annotated.
 */
public record GoldName(String blockId, int start, int end, String text, @Nullable String fullName, @Nullable Rank rank,
                       @Nullable String authorship) {
  public GoldName(String blockId, int start, int end, String text, @Nullable String fullName, @Nullable Rank rank) {
    this(blockId, start, end, text, fullName, rank, null);
  }

  public GoldName withAuthorship(@Nullable String a) {
    return new GoldName(blockId, start, end, text, fullName, rank, a);
  }

  /**
   * The name scored against a mention's name: fullName, else the text, without a species' authorship printed before the
   * rank marker, which TaxPub's full names keep ("Garcinia mangostana L. var. mangostana" is "Garcinia mangostana var.
   * mangostana", GUIDELINES section 2).
   */
  public String scoredName() {
    String n = fullName != null ? fullName : text;
    return AuthorshipAttacher.speciesAuthorshipInside(n).map(AuthorshipAttacher.InnerAuthorship::name).orElse(n);
  }
}

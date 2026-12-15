package org.catalogueoflife.garrulus.finder.pipeline;

import java.util.Locale;
import java.util.Set;

/**
 * Method and data words of the life sciences that COL also lists as epithets ("Scopus data", "Multiplex serum", "S.
 * doi"): after a genus they are no species epithet unless COL knows the pair, see {@link SpeciesEpithetRule}. Extended
 * from dev documents only.
 */
final class TermWords {
  private TermWords() {}

  /** The words, lower case. */
  static final Set<String> WORDS = Set.of("pcr", "qpcr", "assay", "assays", "panel", "panels", "kit", "kits", "platform",
      "platforms", "software", "database", "databases", "data", "dataset", "datasets", "records", "search", "analysis",
      "analyses", "sequencing", "genome", "genomes", "gene", "genes", "protein", "proteins", "serum", "doi", "array", "arrays",
      "pipeline", "algorithm", "package", "server", "toolbox", "index");

  /** @param word any case */
  static boolean is(String word) {
    return WORDS.contains(word.toLowerCase(Locale.ROOT));
  }
}

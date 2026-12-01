package org.catalogueoflife.garrulus.finder.pipeline;

import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Whether an unknown lower-case word is shaped like a Latin epithet: the stand-in for a word model until one exists, used
 * by the {@link ShapeGenerator} for epithets COL does not know (new species). Callers also exclude common words.
 */
final class LatinShape {
  private LatinShape() {}

  /** Lower-case letters with inner hyphens, at least four letters. */
  private static final Pattern WORD = Pattern.compile("\\p{Ll}+(-\\p{Ll}+)*");

  /** Epithet endings, longest first for readability; any one of them is enough. */
  static final List<String> ENDINGS = List.of("ensis", "ense", "oides", "orum", "arum", "ii", "ae", "us", "um", "is", "a", "e", "i");

  /**
   * Latin and English words of scientific prose that follow a name without being an epithet ("Carabus taxa", "Xylochrysis
   * clade", "Pediciinae larvae"), also when COL happens to list them as epithets.
   */
  static final Set<String> SCIENCE_WORDS = Set.of("taxa", "taxon", "data", "fungi", "larvae", "larva", "algae", "bacteria",
      "media", "criteria", "phenomena", "formula", "formulae", "area", "areas", "nova", "lato", "stricto", "incertae", "sedis",
      "vitae", "via", "versus", "ca", "circa", "alia", "clade", "clades", "genus", "genera", "genome", "genomes", "lineage",
      "lineages", "strain", "strains", "isolate", "isolates", "specimens", "populations", "samples", "sequences", "nymphs",
      "adults", "pupa", "pupae", "hypha", "hyphae", "conidium", "conidia", "mycelium", "mycelia", "microbiota", "microbiome",
      "haplotype", "haplotypes", "phenotype", "genotype", "mitogenome", "transcriptome", "assemblage", "assemblages", "fauna",
      "faunae", "biota", "flora", "florae", "spora", "sporae");

  static boolean epithetLike(String w) {
    if (w == null || !WORD.matcher(w).matches() || SCIENCE_WORDS.contains(w)) return false;
    if (w.codePoints().filter(Character::isLetter).count() < 4) return false;
    for (String e : ENDINGS) {
      if (w.endsWith(e)) return true;
    }
    return false;
  }
}

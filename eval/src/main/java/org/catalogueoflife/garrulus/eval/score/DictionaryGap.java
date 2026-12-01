package org.catalogueoflife.garrulus.eval.score;

import org.catalogueoflife.garrulus.eval.corpus.GoldDocument;
import org.catalogueoflife.garrulus.eval.corpus.GoldName;
import org.catalogueoflife.garrulus.finder.api.Block;
import org.catalogueoflife.garrulus.finder.api.FinderResult;
import org.catalogueoflife.garrulus.finder.api.Mention;
import org.catalogueoflife.garrulus.finder.api.NameKind;
import org.catalogueoflife.garrulus.finder.dict.ColDictionary;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * How many gold names start with a word the COL dictionary does not know as a genus or uninomial: the recall that only a
 * generator independent of the dictionary can reach. Abbreviated gold names are counted apart (their genus cannot be
 * checked). The first word of a gold name is its text up to the first whitespace, without a leading "("; an all-caps
 * word is read with only its first letter upper case ("CARABIDAE" as "Carabidae").
 */
public final class DictionaryGap {
  static final int MAX_EXAMPLES = 50;

  private DictionaryGap() {}

  /**
   * @param names gold names outside the excluded blocks, abbreviations included
   * @param unknownFound unknown gold names some mention of {@code found} has exactly the span of
   * @param unknownExamples the first distinct unknown words in document order, at most {@value #MAX_EXAMPLES}
   */
  public record Result(int names, int abbreviated, int known, int unknown, int unknownFound, List<String> unknownExamples) {
    public Result {
      unknownExamples = List.copyOf(unknownExamples);
    }
  }

  public static Result measure(List<GoldDocument> docs, ColDictionary dict, @Nullable Map<String, FinderResult> found,
                               ScoreOptions opts) {
    int names = 0;
    int abbreviated = 0;
    int known = 0;
    int unknown = 0;
    int unknownFound = 0;
    Set<String> examples = new LinkedHashSet<>();
    for (GoldDocument d : docs) {
      Map<String, Block> blocks = new HashMap<>();
      for (Block b : d.document().blocks()) blocks.putIfAbsent(b.id(), b);
      FinderResult r = found == null ? null : found.get(d.docId());
      for (GoldName g : d.names()) {
        Block b = blocks.get(g.blockId());
        if (b != null && opts.excludedBlocks().contains(b.type())) continue;
        names++;
        if (Scorer.goldKind(g) == NameKind.ABBREVIATED) {
          abbreviated++;
          continue;
        }
        String w = firstWord(g.text());
        if (dict.isGenus(w) || dict.isUninomial(w)) {
          known++;
          continue;
        }
        unknown++;
        if (examples.size() < MAX_EXAMPLES) examples.add(w);
        if (r != null && hasSpan(r.mentions(), g)) unknownFound++;
      }
    }
    return new Result(names, abbreviated, known, unknown, unknownFound, new ArrayList<>(examples));
  }

  static String firstWord(String text) {
    String t = text.strip();
    while (t.startsWith("(")) t = t.substring(1);
    String w = t.split("\\s+", 2)[0];
    if (w.length() > 1 && w.equals(w.toUpperCase(Locale.ROOT)) && !w.equals(w.toLowerCase(Locale.ROOT))) {
      int first = w.offsetByCodePoints(0, 1);
      w = w.substring(0, first) + w.substring(first).toLowerCase(Locale.ROOT);
    }
    return w;
  }

  private static boolean hasSpan(List<Mention> mentions, GoldName g) {
    for (Mention m : mentions) {
      if (m.blockId().equals(g.blockId()) && m.start() == g.start() && m.end() == g.end()) return true;
    }
    return false;
  }
}

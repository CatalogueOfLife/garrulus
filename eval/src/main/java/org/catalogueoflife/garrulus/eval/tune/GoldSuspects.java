package org.catalogueoflife.garrulus.eval.tune;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.catalogueoflife.garrulus.eval.corpus.GoldDocument;
import org.catalogueoflife.garrulus.eval.corpus.GoldName;
import org.catalogueoflife.garrulus.finder.api.Block;
import org.catalogueoflife.garrulus.finder.api.BlockType;
import org.catalogueoflife.garrulus.finder.api.CodePoints;
import org.catalogueoflife.garrulus.finder.pipeline.PipelineNameFinder;
import org.catalogueoflife.garrulus.finder.pipeline.ThresholdJudge;

/**
 * Places where the judge and the gold disagree strongly, for a person to check the gold ("confident learning"): a gold
 * annotation is often wrong where a good model is sure of the opposite.
 * <ul>
 *   <li>UNTAGGED: a candidate the judge scores at least {@code high} (certain candidates count 1.0) that no gold name
 *       touches: a name the annotator may have missed.</li>
 *   <li>BOUNDARY: such a candidate that overlaps a gold name with another span.</li>
 *   <li>DOUBTFUL: a gold name whose exact candidate scores at most {@code low}: maybe no name.</li>
 * </ul>
 * Gold names without any candidate are finder misses, not listed. Order: UNTAGGED by score descending, BOUNDARY likewise,
 * DOUBTFUL by score ascending.
 */
public final class GoldSuspects {
  public enum Kind { UNTAGGED, BOUNDARY, DOUBTFUL }

  /** One suspect; gold is the gold text it disagrees with (empty for UNTAGGED); context marks the span with brackets. */
  public record Suspect(String docId, Kind kind, String blockId, int start, int end, String text, String gold, double score,
                        String context) {}

  private static final int CONTEXT = 40;

  private GoldSuspects() {}

  public static List<Suspect> find(GoldDocument g, PipelineNameFinder.Prepared p, ThresholdJudge judge, Set<BlockType> excluded,
                                   double high, double low) {
    Map<String, Block> blocks = new HashMap<>();
    for (Block b : p.document().blocks()) blocks.put(b.id(), b);
    List<GoldName> gold = new ArrayList<>();
    for (GoldName n : g.names()) {
      Block b = blocks.get(n.blockId());
      if (b != null && !excluded.contains(b.type())) gold.add(n);
    }
    List<Suspect> out = new ArrayList<>();
    Map<String, Double> exact = new HashMap<>();
    for (PipelineNameFinder.PreparedCandidate c : p.candidates()) {
      Block b = blocks.get(c.blockId());
      if (b == null || excluded.contains(b.type())) continue;
      double s = c.certain() ? 1.0 : judge.score(c.features());
      String key = c.blockId() + ":" + c.start() + ":" + c.end();
      exact.merge(key, s, Math::max);
      boolean isGold = gold.stream().anyMatch(n -> (n.blockId() + ":" + n.start() + ":" + n.end()).equals(key));
      if (isGold || s < high) continue;
      GoldName touching = gold.stream().filter(n -> n.blockId().equals(c.blockId()) && n.start() < c.end() && c.start() < n.end())
          .findFirst().orElse(null);
      out.add(suspect(g.docId(), touching == null ? Kind.UNTAGGED : Kind.BOUNDARY, b, c.start(), c.end(),
          touching == null ? "" : touching.text(), s));
    }
    for (GoldName n : gold) {
      Double s = exact.get(n.blockId() + ":" + n.start() + ":" + n.end());
      if (s != null && s <= low) out.add(suspect(g.docId(), Kind.DOUBTFUL, blocks.get(n.blockId()), n.start(), n.end(), n.text(), s));
    }
    out.sort(Comparator.comparing(Suspect::kind)
        .thenComparingDouble(x -> x.kind() == Kind.DOUBTFUL ? x.score() : -x.score())
        .thenComparing(Suspect::blockId).thenComparingInt(Suspect::start));
    return out;
  }

  private static Suspect suspect(String docId, Kind kind, Block b, int start, int end, String gold, double score) {
    String t = b.text();
    int len = CodePoints.length(t);
    String context = CodePoints.slice(t, Math.max(0, start - CONTEXT), start) + "[" + CodePoints.slice(t, start, end) + "]"
        + CodePoints.slice(t, end, Math.min(len, end + CONTEXT));
    return new Suspect(docId, kind, b.id(), start, end, CodePoints.slice(t, start, end), gold, score, context);
  }
}

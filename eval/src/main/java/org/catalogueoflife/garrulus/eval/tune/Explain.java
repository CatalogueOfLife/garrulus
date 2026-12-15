package org.catalogueoflife.garrulus.eval.tune;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;
import org.catalogueoflife.garrulus.finder.api.Block;
import org.catalogueoflife.garrulus.finder.api.BlockType;
import org.catalogueoflife.garrulus.finder.api.CodePoints;
import org.catalogueoflife.garrulus.finder.api.Document;
import org.catalogueoflife.garrulus.finder.api.FinderOptions;
import org.catalogueoflife.garrulus.finder.api.NameKind;
import org.catalogueoflife.garrulus.finder.pipeline.PipelineConfig;
import org.catalogueoflife.garrulus.finder.pipeline.PipelineNameFinder;
import org.catalogueoflife.garrulus.finder.pipeline.ThresholdJudge;
import org.jspecify.annotations.Nullable;

/**
 * Shows, for one document, every name candidate with the judge's score and what the features contributed to it: a
 * diagnostic for false hits and for checking a fix. The score is the finder's own {@link ThresholdJudge}, built from its
 * config, so it is the production score.
 */
public final class Explain {
  /** Code points of context shown on each side of a candidate. */
  static final int CONTEXT = 45;

  /**
   * One candidate. {@code odds} is gnfinder's oddsLog10, null without it. {@code contributions} holds every feature of
   * {@link ThresholdJudge#vector} with a non-zero value, mapped to value times weight (0 when it has no weight), in
   * vector order. {@code accepted} is {@code certain || score >= threshold}.
   */
  public record Line(String blockId, BlockType blockType, String verbatim, String name, NameKind kind, boolean certain,
                     double score, boolean accepted, @Nullable Double odds, Map<String, Double> contributions) {}

  private record Entry(Line line, String context) {}

  private Explain() {}

  /** The candidates of the document whose verbatim or name matches (everyone for a null pattern), in document order. */
  public static List<Line> lines(PipelineNameFinder finder, Document doc, @Nullable Pattern match) {
    return entries(finder, doc, match).stream().map(Entry::line).toList();
  }

  /** {@link #lines} formatted, each with its context: the candidate in brackets between 45 code points either side. */
  public static List<String> report(PipelineNameFinder finder, Document doc, @Nullable Pattern match) {
    return entries(finder, doc, match).stream().map(e -> format(e.line(), e.context())).toList();
  }

  /** One block of text: the header line, the context and the contributions, strongest first. */
  public static String format(Line line, String context) {
    StringBuilder sb = new StringBuilder();
    String verdict = line.certain() ? "CERTAIN" : line.accepted() ? "judged:ACCEPT" : "judged:reject";
    sb.append(line.blockType()).append(' ').append(line.blockId()).append("  \"").append(line.verbatim()).append("\"  name=")
        .append(line.name()).append("  ").append(line.kind()).append("  ").append(verdict)
        .append(String.format(Locale.ROOT, "  score=%.3f", line.score()));
    sb.append(line.odds() == null ? "  odds=-" : String.format(Locale.ROOT, "  odds=%.1f", line.odds())).append('\n');
    sb.append("  ").append(context).append('\n');
    line.contributions().entrySet().stream()
        .sorted((a, b) -> Double.compare(Math.abs(b.getValue()), Math.abs(a.getValue())))
        .forEach(e -> sb.append(String.format(Locale.ROOT, "    %+8.3f  %s%n", e.getValue(), e.getKey())));
    return sb.toString();
  }

  private static List<Entry> entries(PipelineNameFinder finder, Document doc, @Nullable Pattern match) {
    PipelineConfig cfg = finder.config();
    ThresholdJudge judge = new ThresholdJudge(cfg.judgeWeights(), cfg.judgeBias(), cfg.judgeThreshold());
    Map<String, Block> blocks = new HashMap<>();
    for (Block b : doc.blocks()) blocks.put(b.id(), b);
    List<Entry> out = new ArrayList<>();
    for (PipelineNameFinder.PreparedCandidate c : finder.prepare(doc, FinderOptions.defaults()).candidates()) {
      if (match != null && !match.matcher(c.verbatim()).find() && !match.matcher(c.name()).find()) continue;
      Block b = blocks.get(c.blockId());
      Map<String, Double> contributions = new LinkedHashMap<>();
      ThresholdJudge.vector(c.features()).forEach((f, v) -> {
        if (v != 0) contributions.put(f, v * cfg.judgeWeights().getOrDefault(f, 0.0));
      });
      double score = judge.score(c.features());
      Line line = new Line(c.blockId(), b.type(), c.verbatim(), c.name(), c.kind(), c.certain(), score,
          c.certain() || score >= cfg.judgeThreshold(), c.features().gnfinderOdds(), contributions);
      out.add(new Entry(line, context(b.text(), c.start(), c.end())));
    }
    return out;
  }

  private static String context(String text, int start, int end) {
    int len = CodePoints.length(text);
    return (CodePoints.slice(text, Math.max(0, start - CONTEXT), start) + "[" + CodePoints.slice(text, start, end) + "]"
        + CodePoints.slice(text, end, Math.min(len, end + CONTEXT))).replaceAll("\\s+", " ");
  }
}

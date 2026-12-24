package org.catalogueoflife.garrulus.finder.pipeline;


import org.catalogueoflife.garrulus.finder.api.ActType;
import org.catalogueoflife.garrulus.finder.api.Block;
import org.catalogueoflife.garrulus.finder.api.BlockType;
import org.catalogueoflife.garrulus.finder.api.CodePoints;
import org.catalogueoflife.garrulus.finder.api.Document;
import org.catalogueoflife.garrulus.finder.api.NameKind;
import org.catalogueoflife.garrulus.finder.api.ActPatterns.ActMatch;
import org.gbif.nameparser.api.Rank;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Attaches nomenclatural act markers to the nearest preceding name of a fitting kind in the same block. A marker that
 * is a whole HEADING block ("sp. nov.") attaches to the last fitting name of the immediately preceding HEADING block.
 * Each name carries at most one act, the first marker attached; later markers that find only taken names are unattached.
 * Markers in REFERENCE blocks are skipped (neither attached nor counted as unattached): a cited title that says "sp. nov."
 * reports an act of another paper.
 *
 * <p>A new genus introduced together with its species ("Huoella longispina n. gen. n. sp.", "gen. et sp. nov."): when the
 * name nearest before a GEN_NOV marker is a species or infraspecific name with a written-out genus, and only an
 * authorship and punctuation stand between them, the marker goes to that genus word, a new candidate of its own
 * ({@link Result#genera()}), so that the work that first described the genus is found by it (GUIDELINES section 4). The
 * species name takes its own marker as usual ("gen. et sp. nov.", "gen. nov. et comb. nov.").
 */
public class ActTagger {
  public static final int DEFAULT_MAX_DISTANCE = 40;

  /**
   * Acts per candidate plus the number of markers that found no name (the actsUnattached diagnostic). {@code genera} maps
   * each genus candidate made for a GEN_NOV marker to the species name whose genus word it is; it carries that act.
   */
  public record Result(Map<ParsedCandidate, ActMatch> acts, int actsUnattached, Map<ParsedCandidate, ParsedCandidate> genera) {}

  private final int maxDistance;

  public ActTagger() {
    this(DEFAULT_MAX_DISTANCE);
  }

  /** @param maxDistance maximum code points between the end of the name and the start of the marker */
  public ActTagger(int maxDistance) {
    this.maxDistance = maxDistance;
  }

  public Map<ParsedCandidate, ActMatch> tag(List<ParsedCandidate> doc, Document document) {
    return tagWithDiagnostics(doc, document).acts();
  }

  public Result tagWithDiagnostics(List<ParsedCandidate> doc, Document document) {
    return tagWithDiagnostics(doc, document, new BlockActs());
  }

  Result tagWithDiagnostics(List<ParsedCandidate> doc, Document document, BlockActs acts) {
    Map<ParsedCandidate, ActMatch> out = new LinkedHashMap<>();
    Map<ParsedCandidate, ParsedCandidate> genera = new LinkedHashMap<>();
    Map<String, List<ParsedCandidate>> byBlock = new HashMap<>();
    for (ParsedCandidate p : doc) byBlock.computeIfAbsent(p.c().blockId(), k -> new ArrayList<>()).add(p);
    byBlock.values().forEach(l -> l.sort(Comparator.comparingInt((ParsedCandidate p) -> p.c().start()).thenComparingInt(p -> p.c().end())));

    int unattached = 0;
    List<Block> blocks = document.blocks();
    for (int bi = 0; bi < blocks.size(); bi++) {
      Block block = blocks.get(bi);
      if (block.type() == BlockType.REFERENCE) continue;
      for (ActMatch m : acts.of(block.text())) {
        ParsedCandidate target = null;
        if (block.type() == BlockType.HEADING && isWholeMarker(block.text(), m)) {
          if (bi > 0 && blocks.get(bi - 1).type() == BlockType.HEADING) {
            List<ParsedCandidate> prev = byBlock.getOrDefault(blocks.get(bi - 1).id(), List.of());
            target = prev.isEmpty() ? null : newGenus(m, prev.getLast(), null, genera);
            for (int i = prev.size() - 1; target == null && i >= 0; i--) {
              ParsedCandidate p = prev.get(i);
              if (!fits(m.type(), p)) continue;
              if (!out.containsKey(p)) target = p; // the nearest fitting name, if free; no fallback to an earlier one
              break;
            }
          }
        } else {
          List<ParsedCandidate> same = byBlock.getOrDefault(block.id(), List.of());
          ParsedCandidate best = null;
          ParsedCandidate nearest = null;
          for (ParsedCandidate p : same) {
            if (p.c().end() > m.start() || m.start() - p.c().end() > maxDistance) continue;
            if (nearest == null || p.c().end() > nearest.c().end()) nearest = p;
            if (!fits(m.type(), p)) continue;
            if (best == null || p.c().end() > best.c().end()) best = p;
          }
          if (nearest != null && nearest != best) target = newGenus(m, nearest, block.text(), genera);
          if (target == null && best != null && !out.containsKey(best)) target = best; // nearest fitting name taken: unattached
        }
        if (target == null) unattached++;
        else out.put(target, m);
      }
    }
    return new Result(out, unattached, genera);
  }

  /**
   * What may stand between a species name and the new-genus marker right after it: punctuation and an authorship, also one
   * the attacher did not take ("Vargas,", "(Bowman, 1985),"); author words are capitalised words and initials, "&amp;",
   * "et", "ex", "in" and years, never an ordinary word ("was proposed as a new genus"). Words and separators are possessive:
   * a run of capitals has one reading, not every split into eight words (1.5 seconds for 35 capitals).
   */
  private static final java.util.regex.Pattern ADJACENT = java.util.regex.Pattern.compile(
      "[\\s,;:.()\\[\\]]*+(?:(?:(?:d['’])?\\p{Lu}[\\p{L}'’.\\-]*+|&|et|ex|in|\\d{4}[a-z]?)[\\s,;:.()\\[\\]]*+){0,8}");

  /**
   * For a GEN_NOV marker right after a species name: the genus word of that name as a new candidate, recorded in genera;
   * else null.
   *
   * @param text the block text of the name and the marker, or null for a marker heading after the name's heading
   */
  private static @Nullable ParsedCandidate newGenus(ActMatch m, ParsedCandidate species, @Nullable String text,
                                                    Map<ParsedCandidate, ParsedCandidate> genera) {
    if (m.type() != ActType.GEN_NOV) return null;
    if (text != null) {
      if (!ADJACENT.matcher(CodePoints.slice(text, species.c().end(), m.start())).matches()) return null;
    }
    ParsedCandidate genus = genusOf(species);
    if (genus != null) genera.put(genus, species);
    return genus;
  }

  /**
   * The genus word of a species or infraspecific name as a candidate of its own: same block and start, the generators of
   * the name, UNINOMIAL and GENUS. Null for any other name and for an abbreviated genus ("H. longispina").
   */
  static @Nullable ParsedCandidate genusOf(ParsedCandidate p) {
    if (p.kind() != NameKind.BINOMIAL && p.kind() != NameKind.TRINOMIAL) return null;
    MergedCandidate c = p.c();
    String[] verbatim = c.verbatim().strip().split("\\s+", 2);
    String genus = c.name().strip().split("\\s+", 2)[0];
    String word = verbatim[0];
    if (verbatim.length < 2 || word.endsWith(".") || !Character.isUpperCase(word.codePointAt(0))
        || genus.codePointCount(0, genus.length()) < 2) {
      return null;
    }
    int end = c.start() + word.codePointCount(0, word.length());
    MergedCandidate g = new MergedCandidate(c.blockId(), c.start(), end, word, genus, c.generators(), c.exactGenerators(),
        Map.of(), null, null);
    return new ParsedCandidate(g, genus, NameKind.UNINOMIAL, Rank.GENUS, p.code());
  }

  /** The block text consists of the marker plus punctuation and whitespace only. */
  private static boolean isWholeMarker(String text, ActMatch m) {
    String rest = CodePoints.slice(text, 0, m.start()) + CodePoints.slice(text, m.end(), CodePoints.length(text));
    return rest.codePoints().noneMatch(Character::isLetterOrDigit);
  }

  static boolean fits(ActType type, ParsedCandidate p) {
    NameKind k = p.kind();
    Rank r = p.rank();
    return switch (type) {
      case SP_NOV -> k == NameKind.BINOMIAL || k == NameKind.ABBREVIATED;
      case SSP_NOV, VAR_NOV -> k == NameKind.TRINOMIAL;
      case GEN_NOV, SUBGEN_NOV ->
          (k == NameKind.UNINOMIAL || k == NameKind.INFRAGENERIC) && r != null && (r == Rank.GENUS || r.isInfragenericStrictly());
      case FAM_NOV -> k == NameKind.UNINOMIAL && r != null && r.isFamilyGroup();
      // above the family group; the parser often has no rank for such names ("Hemimastigophora")
      case HIGHER_NOV -> k == NameKind.UNINOMIAL && (r == null || r == Rank.UNRANKED || (r.isSuprageneric() && !r.isFamilyGroup()));
      default -> true;
    };
  }
}

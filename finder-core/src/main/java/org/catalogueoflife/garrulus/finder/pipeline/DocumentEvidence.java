package org.catalogueoflife.garrulus.finder.pipeline;

import org.catalogueoflife.garrulus.finder.api.Block;
import org.catalogueoflife.garrulus.finder.api.Document;
import org.catalogueoflife.garrulus.finder.api.Generator;
import org.catalogueoflife.garrulus.finder.dict.DictHit;
import org.catalogueoflife.garrulus.finder.pipeline.Tokenizer.Token;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * What the rest of a document says about a one-word candidate, from the generators' raw evidence only (never from judge
 * output, so training sees the values production sees):
 * <ul>
 *   <li>{@link #supported}: the word occurs elsewhere in the document as the first word of a vouched multi-word candidate
 *       (italic or publisher markup on exactly that span, a COL binomial, or {@code shapeStrong}), or as an italic or
 *       publisher-tagged one-word candidate at another span ("Pilumnus is ..." next to "Pilumnus vespertilio").</li>
 *   <li>{@link #lowercaseElsewhere}: the word, lower-cased, occurs in the document as a lower-case token outside the
 *       multi-word candidates ("Peridium black" next to "the peridium"): it is an ordinary word there.</li>
 * </ul>
 * Multi-word candidates get neither.
 */
final class DocumentEvidence {
  static final DocumentEvidence EMPTY = new DocumentEvidence(Map.of(), Set.of());

  private record Span(String blockId, int start, int end) {}

  private final Map<String, List<Span>> support;
  private final Set<String> lowercase;

  private DocumentEvidence(Map<String, List<Span>> support, Set<String> lowercase) {
    this.support = support;
    this.lowercase = lowercase;
  }

  static DocumentEvidence of(Document doc, List<ParsedCandidate> parsed) {
    Map<String, List<Span>> support = new HashMap<>();
    Map<String, List<int[]>> multiWordSpans = new HashMap<>();
    for (ParsedCandidate p : parsed) {
      MergedCandidate c = p.c();
      String verbatim = c.verbatim().strip();
      Span span = new Span(c.blockId(), c.start(), c.end());
      if (multiWord(verbatim)) {
        multiWordSpans.computeIfAbsent(c.blockId(), k -> new ArrayList<>()).add(new int[] {c.start(), c.end()});
        if (!ParserStage.isAbbreviated(verbatim) && vouched(c)) {
          support.computeIfAbsent(verbatim.split("\\s+", 2)[0], k -> new ArrayList<>()).add(span);
        }
      } else if (c.exactGenerators().contains(Generator.ITALIC) || c.exactGenerators().contains(Generator.TAXON_MARKUP)) {
        support.computeIfAbsent(verbatim, k -> new ArrayList<>()).add(span);
      }
    }
    Set<String> lowercase = new HashSet<>();
    for (Block b : doc.blocks()) {
      List<int[]> inside = multiWordSpans.getOrDefault(b.id(), List.of());
      for (Token t : Tokenizer.tokens(b.text())) {
        if (!NameShape.isLowerWord(t.text()) || within(inside, t)) continue;
        lowercase.add(t.text());
      }
    }
    return new DocumentEvidence(support, lowercase);
  }

  private static boolean multiWord(String verbatim) {
    return verbatim.codePoints().anyMatch(Character::isWhitespace);
  }

  private static boolean vouched(MergedCandidate c) {
    Set<Generator> exact = c.exactGenerators();
    return exact.contains(Generator.ITALIC) || exact.contains(Generator.TAXON_MARKUP)
        || c.features().get("dictHit") == DictHit.BINOMIAL
        || exact.contains(Generator.SHAPE) && Boolean.TRUE.equals(c.features().get("shapeStrong"));
  }

  private static boolean within(List<int[]> spans, Token t) {
    for (int[] s : spans) {
      if (s[0] <= t.start() && t.end() <= s[1]) return true;
    }
    return false;
  }

  /** The one-word candidate's word occurs vouched elsewhere in the document, see the class documentation. */
  boolean supported(ParsedCandidate p) {
    MergedCandidate c = p.c();
    String word = c.verbatim().strip();
    if (multiWord(word)) return false;
    for (Span s : support.getOrDefault(word, List.of())) {
      if (!(s.blockId().equals(c.blockId()) && s.start() == c.start() && s.end() == c.end())) return true;
    }
    return false;
  }

  /** The one-word candidate's word, lower-cased, is an ordinary lower-case word elsewhere in the document. */
  boolean lowercaseElsewhere(ParsedCandidate p) {
    String word = p.c().verbatim().strip();
    return !multiWord(word) && lowercase.contains(word.toLowerCase(Locale.ROOT));
  }
}

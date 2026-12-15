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
 *   <li>{@link #symbolNearby}: the candidate's first word is in capitals and another token of the document is built on it,
 *       a gene or protein symbol ("OSCA" next to "BpOSCA1.2").</li>
 * </ul>
 * A multi-word candidate (no abbreviation) is supported by its genus word vouched for elsewhere, or by its full name
 * that a new-name act follows elsewhere ("Longipediperdon spineum" after "Longipediperdon Wang gen. nov."). A word or
 * name that a new-name act follows is vouched for too. Multi-word candidates are never lower-case words.
 */
final class DocumentEvidence {
  static final DocumentEvidence EMPTY = new DocumentEvidence(Map.of(), Map.of(), Set.of(), Set.of());

  private record Span(String blockId, int start, int end) {}

  /** How far after a candidate a new-name act may start to introduce it, as the default {@code actMaxDistance}. */
  private static final int ACT_DISTANCE = 40;

  private final Map<String, List<Span>> support;
  /** Full names (whitespace collapsed) that a new-name act follows somewhere, with those spans. */
  private final Map<String, List<Span>> introduced;
  private final Set<String> lowercase;
  /** The whitespace-delimited tokens of the document, without the punctuation at their ends. */
  private final Set<String> tokens;

  private DocumentEvidence(Map<String, List<Span>> support, Map<String, List<Span>> introduced, Set<String> lowercase,
                           Set<String> tokens) {
    this.support = support;
    this.introduced = introduced;
    this.lowercase = lowercase;
    this.tokens = tokens;
  }

  static DocumentEvidence of(Document doc, List<ParsedCandidate> parsed) {
    Map<String, List<Span>> support = new HashMap<>();
    Map<String, List<Span>> introduced = new HashMap<>();
    Map<String, List<int[]>> multiWordSpans = new HashMap<>();
    Map<String, Block> blocks = new HashMap<>();
    for (Block b : doc.blocks()) blocks.putIfAbsent(b.id(), b);
    Map<String, int[]> codePoints = new HashMap<>();
    Map<String, List<org.catalogueoflife.garrulus.finder.api.ActPatterns.ActMatch>> acts = new HashMap<>();
    for (ParsedCandidate p : parsed) {
      MergedCandidate c = p.c();
      String verbatim = c.verbatim().strip();
      Span span = new Span(c.blockId(), c.start(), c.end());
      Block b = blocks.get(c.blockId());
      if (b != null && !ParserStage.isAbbreviated(verbatim)) {
        int[] cps = codePoints.computeIfAbsent(b.id(), k -> b.text().codePoints().toArray());
        var bActs = acts.computeIfAbsent(b.id(), k -> org.catalogueoflife.garrulus.finder.api.ActPatterns.find(b.text()));
        if (FeatureExtractor.newActAfter(cps, c.start(), c.end(), bActs, ACT_DISTANCE)) {
          // a new genus or species: its genus word and its full name are vouched for elsewhere in the document
          support.computeIfAbsent(verbatim.split("\\s+", 2)[0], k -> new ArrayList<>()).add(span);
          introduced.computeIfAbsent(NameShape.collapse(verbatim), k -> new ArrayList<>()).add(span);
        }
      }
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
    Set<String> tokens = new HashSet<>();
    for (Block b : doc.blocks()) {
      for (String t : b.text().split("\\s+")) {
        t = trimPunctuation(t);
        if (!t.isEmpty()) tokens.add(t);
      }
      List<int[]> inside = multiWordSpans.getOrDefault(b.id(), List.of());
      for (Token t : Tokenizer.tokens(b.text())) {
        if (!NameShape.isLowerWord(t.text()) || within(inside, t)) continue;
        lowercase.add(t.text());
      }
    }
    return new DocumentEvidence(support, introduced, lowercase, tokens);
  }

  /** The token without the characters at its ends that are no letter or digit ("(BpOSCA1.2)," gives "BpOSCA1.2"). */
  private static String trimPunctuation(String t) {
    int from = 0;
    int to = t.length();
    while (from < to) {
      int c = t.codePointAt(from);
      if (Character.isLetterOrDigit(c)) break;
      from += Character.charCount(c);
    }
    while (to > from) {
      int c = t.codePointBefore(to);
      if (Character.isLetterOrDigit(c)) break;
      to -= Character.charCount(c);
    }
    return t.substring(from, to);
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

  /**
   * The candidate is vouched for elsewhere in the document, see the class documentation: a one-word candidate by its word,
   * a multi-word one (no abbreviation) by its genus word or by its full name introduced with a new-name act.
   */
  boolean supported(ParsedCandidate p) {
    MergedCandidate c = p.c();
    String verbatim = c.verbatim().strip();
    if (multiWord(verbatim)) {
      if (ParserStage.isAbbreviated(verbatim)) return false;
      return elsewhere(support.get(verbatim.split("\\s+", 2)[0]), c)
          || elsewhere(introduced.get(NameShape.collapse(verbatim)), c);
    }
    return elsewhere(support.get(verbatim), c);
  }

  private static boolean elsewhere(List<Span> spans, MergedCandidate c) {
    if (spans == null) return false;
    for (Span s : spans) {
      if (!(s.blockId().equals(c.blockId()) && s.start() == c.start() && s.end() == c.end())) return true;
    }
    return false;
  }

  /** The one-word candidate's word, lower-cased, is an ordinary lower-case word elsewhere in the document. */
  boolean lowercaseElsewhere(ParsedCandidate p) {
    String word = p.c().verbatim().strip();
    return !multiWord(word) && lowercase.contains(word.toLowerCase(Locale.ROOT));
  }

  /** Most letters of a symbol's prefix. */
  private static final int MAX_PREFIX = 4;
  /** The fewest letters of the word a symbol is built on. */
  private static final int MIN_SYMBOL_LETTERS = 3;

  /**
   * The first word W of the candidate is in capitals, with at least three letters, and some other token of the document
   * is W with a prefix of one to four letters that has a lower-case letter and/or a suffix that starts with a digit: the
   * gene symbols "BpOSCA1.2", "CsOSCA" and "OSCA1" make "OSCA" a gene family. Not "COSCA" (a prefix without a lower-case
   * letter) and not "OSCA-like" (a suffix that starts with no digit).
   */
  boolean symbolNearby(ParsedCandidate p) {
    String verbatim = p.c().verbatim().strip();
    int end = 0;
    while (end < verbatim.length()) {
      int c = verbatim.codePointAt(end);
      if (!Character.isLetter(c)) break;
      end += Character.charCount(c);
    }
    String w = verbatim.substring(0, end);
    if (w.codePointCount(0, w.length()) < MIN_SYMBOL_LETTERS || !w.codePoints().allMatch(Character::isUpperCase)) return false;
    for (String t : tokens) {
      if (!t.equals(w) && builtOn(t, w)) return true;
    }
    return false;
  }

  private static boolean builtOn(String token, String w) {
    for (int i = token.indexOf(w); i >= 0; i = token.indexOf(w, i + 1)) {
      String prefix = token.substring(0, i);
      String suffix = token.substring(i + w.length());
      boolean prefixOk = !prefix.isEmpty() && symbolPrefix(prefix);
      boolean suffixOk = !suffix.isEmpty() && Character.isDigit(suffix.codePointAt(0));
      if ((prefixOk || prefix.isEmpty()) && (suffixOk || suffix.isEmpty()) && (prefixOk || suffixOk)) return true;
    }
    return false;
  }

  /** One to four letters, one of them lower case ("Bp", "Cs", "At"). */
  private static boolean symbolPrefix(String prefix) {
    return prefix.codePointCount(0, prefix.length()) <= MAX_PREFIX && prefix.codePoints().allMatch(Character::isLetter)
        && prefix.codePoints().anyMatch(Character::isLowerCase);
  }
}

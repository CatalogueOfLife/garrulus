package org.catalogueoflife.garrulus.finder.pipeline;

import org.catalogueoflife.garrulus.finder.api.Block;
import org.catalogueoflife.garrulus.finder.api.Document;
import org.catalogueoflife.garrulus.finder.api.Generator;
import org.catalogueoflife.garrulus.finder.api.NameKind;
import org.catalogueoflife.garrulus.finder.dict.ColDictionary;
import org.catalogueoflife.garrulus.finder.dict.DictHit;
import org.catalogueoflife.garrulus.finder.pipeline.Tokenizer.Token;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Names in all-caps text ("EFFECT OF PEGANUM HARMALA EXTRACTS"), which no generator reads as a binomial: gnfinder takes
 * every all-caps word for a capitalised uninomial ("Peganum", "Harmala"), and the other generators need the case of a
 * name. Two steps restore the case of a name from evidence; neither guesses it from the shape of the words. An all-caps
 * word has no lower-case letter and only upper-case letters, at least two of them for a genus or a joined epithet. Title
 * case ("Peganum Harmala") is not handled.
 *
 * <p><b>Join</b> ({@link #join}, on the generators' candidates, before merging). Two all-caps words in a row, separated
 * by whitespace only, that are a COL genus-epithet pair once cased as a name ("PEGANUM HARMALA" as "Peganum harmala",
 * {@link ColDictionary#isBinomial}) become one DICTIONARY candidate of both words, dictHit BINOMIAL and ambiguousWord of
 * the genus. The gnfinder, dictionary and suffix candidates inside that span are dropped, so that the words neither
 * survive as uninomials nor count as partial support of the pair. When gnfinder named both words, they are replaced by one
 * gnfinder candidate of the joined span with the lower of the two odds: what gnfinder finds in mixed-case text. The usual
 * rules then make such a pair certain (gnfinder on exactly the span, the dictionary vouching); a pair gnfinder saw only
 * in part is judged.
 *
 * <p><b>Copy</b> ({@link #copy}, on the parsed candidates and their features). An all-caps occurrence of a multi-word
 * name found in mixed case elsewhere in the document ("OPHELIA YANGI SP. NOV." in the title, "Ophelia yangi sp. nov." in
 * the abstract) becomes a copy of that candidate: its name, canonical form, kind, rank, code, generators and features,
 * plus feature {@value #CASE_FROM_SPAN}, the span of the source. The copy follows its source, see
 * {@link PipelineNameFinder}: it is not judged on its own. Candidates overlapping the occurrence are dropped, unless one
 * has exactly its span and name already (a joined pair). Sources are binomials, trinomials and infrageneric names with a
 * full genus word whose verbatim has a lower-case letter, never abbreviations or copies; of several sources with the
 * same name the first in document order is used, and longer names are tried first. Words compare case-insensitively,
 * without a trailing dot ("VAR." and "var."), and may be separated by whitespace, parentheses and dots
 * ("CARABUS (MEGODONTUS) NIGRUS").
 */
final class AllCapsNames {
  /** Feature of a copy: the {@link AbbreviationExpander.Span} of the candidate it was copied from. */
  static final String CASE_FROM_SPAN = "caseFromSpan";
  /** The generators that read the case of words, and so mistake an all-caps name. */
  private static final Set<Generator> WORD_GENERATORS = EnumSet.of(Generator.GNFINDER, Generator.SHAPE, Generator.DICTIONARY, Generator.SUFFIX);
  private static final Set<NameKind> SOURCE_KINDS = EnumSet.of(NameKind.BINOMIAL, NameKind.TRINOMIAL, NameKind.INFRAGENERIC);
  private static final Pattern FULL_GENUS = Pattern.compile("\\p{Lu}[\\p{Ll}-]*\\p{Ll}");

  private final ColDictionary dict;

  AllCapsNames(ColDictionary dict) {
    this.dict = dict;
  }

  /**
   * The parsed candidates with the copies, in document order, and their features. {@code sourceOf[i]} is the index (in
   * these lists) of the candidate the i-th one was copied from, -1 for an original. {@code added} copies replaced
   * {@code removed} candidates.
   */
  record Copies(List<ParsedCandidate> parsed, List<CandidateFeatures> features, int[] sourceOf, int added, int removed) {}

  /**
   * See "Join" in the class documentation. Returns a new list.
   *
   * @param enabled the enabled generators: the dictionary candidate of a pair needs DICTIONARY
   */
  List<Candidate> join(List<Candidate> cands, Document doc, Set<Generator> enabled) {
    List<Candidate> out = new ArrayList<>(cands);
    for (Block b : doc.blocks()) {
      int[] cps = b.text().codePoints().toArray();
      List<Token> toks = Tokenizer.tokens(cps);
      for (int i = 0; i + 1 < toks.size(); i++) {
        Token t = toks.get(i);
        Token u = toks.get(i + 1);
        if (!word(t.text(), 2) || !word(u.text(), 2) || !NameShape.spaceGap(cps, t.end(), u.start())) continue;
        String genus = cased(t.text());
        String epithet = u.text().toLowerCase(Locale.ROOT);
        if (!dict.isBinomial(genus, epithet)) continue;
        String verbatim = new String(cps, t.start(), u.end() - t.start());
        String name = genus + ' ' + epithet;
        Candidate first = null;
        Candidate second = null;
        for (Iterator<Candidate> it = out.iterator(); it.hasNext(); ) {
          Candidate c = it.next();
          if (!c.blockId().equals(b.id()) || !WORD_GENERATORS.contains(c.generator()) || c.start() < t.start() || c.end() > u.end()) {
            continue;
          }
          it.remove();
          if (c.generator() == Generator.GNFINDER && c.start() == t.start() && c.end() == t.end()) first = c;
          if (c.generator() == Generator.GNFINDER && c.start() == u.start() && c.end() == u.end()) second = c;
        }
        if (enabled.contains(Generator.DICTIONARY)) {
          Map<String, Object> f = new LinkedHashMap<>();
          f.put("dictHit", DictHit.BINOMIAL);
          f.put("ambiguousWord", dict.isAmbiguousWord(genus));
          out.add(new Candidate(b.id(), t.start(), u.end(), verbatim, name, Generator.DICTIONARY, f));
        }
        if (first != null && second != null) {
          Map<String, Object> f = new LinkedHashMap<>(first.features());
          f.put("oddsLog10", Math.min(odds(first), odds(second)));
          f.put("cardinality", 2);
          out.add(new Candidate(b.id(), t.start(), u.end(), verbatim, name, Generator.GNFINDER, f));
        }
        i++;
      }
    }
    return out;
  }

  private record Source(int index, List<String> words) {}

  private record Occurrence(String blockId, int start, int end, int source) {}

  /** One candidate of {@link #copy} with its position before the copies were added, -1 for a copy. */
  private record Entry(ParsedCandidate p, CandidateFeatures f, int original, int source) {}

  /**
   * See "Copy" in the class documentation. The inputs are not modified.
   *
   * @param parsed the parsed candidates in document order
   * @param features their features, index-aligned
   */
  Copies copy(List<ParsedCandidate> parsed, List<CandidateFeatures> features, Document doc) {
    Map<String, List<Source>> byGenus = new HashMap<>();
    Set<String> names = new HashSet<>();
    for (int i = 0; i < parsed.size(); i++) {
      ParsedCandidate p = parsed.get(i);
      if (isSource(p) && names.add(p.c().name())) {
        List<String> words = words(p.c().name());
        byGenus.computeIfAbsent(words.getFirst(), k -> new ArrayList<>()).add(new Source(i, words));
      }
    }
    int[] none = new int[parsed.size()];
    java.util.Arrays.fill(none, -1);
    if (byGenus.isEmpty()) return new Copies(parsed, features, none, 0, 0);
    byGenus.values().forEach(l -> l.sort(Comparator.comparingInt((Source s) -> -s.words().size())));

    List<Occurrence> found = new ArrayList<>();
    Map<String, int[]> codePoints = new HashMap<>();
    for (Block b : doc.blocks()) {
      int[] cps = b.text().codePoints().toArray();
      codePoints.putIfAbsent(b.id(), cps);
      List<Token> toks = Tokenizer.tokens(cps);
      for (int i = 0; i < toks.size(); i++) {
        Token t = toks.get(i);
        if (!word(t.text(), 2)) continue;
        for (Source s : byGenus.getOrDefault(t.text().toLowerCase(Locale.ROOT), List.of())) {
          int last = match(cps, toks, i, s.words());
          if (last >= 0) {
            found.add(new Occurrence(b.id(), t.start(), toks.get(last).end(), s.index()));
            i = last;
            break;
          }
        }
      }
    }
    if (found.isEmpty()) return new Copies(parsed, features, none, 0, 0);

    List<Entry> entries = new ArrayList<>(parsed.size() + found.size());
    for (int i = 0; i < parsed.size(); i++) entries.add(new Entry(parsed.get(i), features.get(i), i, -1));
    Set<Integer> sources = new HashSet<>();
    found.forEach(o -> sources.add(o.source()));
    int added = 0;
    int removed = 0;
    for (Occurrence o : found) {
      ParsedCandidate src = parsed.get(o.source());
      if (entries.stream().anyMatch(e -> overlaps(e.p().c(), o) && sources.contains(e.original()))) continue;
      if (entries.stream().anyMatch(e -> e.p().c().blockId().equals(o.blockId()) && e.p().c().start() == o.start()
          && e.p().c().end() == o.end() && e.p().c().name().equals(src.c().name()))) {
        continue;
      }
      int before = entries.size();
      entries.removeIf(e -> overlaps(e.p().c(), o));
      removed += before - entries.size();
      entries.add(new Entry(copyOf(src, o, codePoints.get(o.blockId())), features.get(o.source()), -1, o.source()));
      added++;
    }

    Map<String, Integer> blockOrder = new HashMap<>();
    for (int i = 0; i < doc.blocks().size(); i++) blockOrder.putIfAbsent(doc.blocks().get(i).id(), i);
    entries.sort(Comparator.comparingInt((Entry e) -> blockOrder.getOrDefault(e.p().c().blockId(), Integer.MAX_VALUE))
        .thenComparingInt(e -> e.p().c().start()).thenComparingInt(e -> e.p().c().end()));
    int[] position = new int[parsed.size()];
    for (int i = 0; i < entries.size(); i++) {
      if (entries.get(i).original() >= 0) position[entries.get(i).original()] = i;
    }
    List<ParsedCandidate> outP = new ArrayList<>(entries.size());
    List<CandidateFeatures> outF = new ArrayList<>(entries.size());
    int[] sourceOf = new int[entries.size()];
    for (int i = 0; i < entries.size(); i++) {
      Entry e = entries.get(i);
      outP.add(e.p());
      outF.add(e.f());
      sourceOf[i] = e.source() < 0 ? -1 : position[e.source()];
    }
    return new Copies(outP, outF, sourceOf, added, removed);
  }

  private static boolean isSource(ParsedCandidate p) {
    MergedCandidate c = p.c();
    if (!SOURCE_KINDS.contains(p.kind()) || ParserStage.isAbbreviated(c.verbatim()) || c.features().containsKey(CASE_FROM_SPAN)) {
      return false;
    }
    String[] t = c.name().strip().split("\\s+");
    return t.length >= 2 && FULL_GENUS.matcher(t[0]).matches() && c.verbatim().codePoints().anyMatch(Character::isLowerCase);
  }

  /** The words of a name, lower-cased, without parentheses and trailing dots. */
  private static List<String> words(String name) {
    List<String> out = new ArrayList<>();
    for (String w : name.strip().split("\\s+")) {
      String bare = bare(w.replace("(", "").replace(")", ""));
      if (!bare.isEmpty()) out.add(bare);
    }
    return out;
  }

  /** The index of the last token of an all-caps occurrence of {@code words} starting at token {@code i}, else -1. */
  private static int match(int[] cps, List<Token> toks, int i, List<String> words) {
    if (i + words.size() > toks.size()) return -1;
    for (int k = 1; k < words.size(); k++) {
      Token t = toks.get(i + k);
      if (!word(t.text(), 1) || !bare(t.text()).equals(words.get(k)) || !capsGap(cps, toks.get(i + k - 1).end(), t.start())) {
        return -1;
      }
    }
    return i + words.size() - 1;
  }

  /** Whitespace, parentheses and dots only in cps[from, to), and at least one character. */
  private static boolean capsGap(int[] cps, int from, int to) {
    if (to <= from) return false;
    for (int i = from; i < to; i++) {
      int c = cps[i];
      if (c != '(' && c != ')' && c != '.' && !Character.isWhitespace(c) && !Character.isSpaceChar(c)) return false;
    }
    return true;
  }

  private static boolean overlaps(MergedCandidate c, Occurrence o) {
    return c.blockId().equals(o.blockId()) && c.start() < o.end() && c.end() > o.start();
  }

  private static ParsedCandidate copyOf(ParsedCandidate src, Occurrence o, int[] cps) {
    MergedCandidate s = src.c();
    Map<String, Object> f = new LinkedHashMap<>(s.features());
    f.put(CASE_FROM_SPAN, new AbbreviationExpander.Span(s.blockId(), s.start(), s.end()));
    MergedCandidate c = new MergedCandidate(o.blockId(), o.start(), o.end(), new String(cps, o.start(), o.end() - o.start()),
        s.name(), s.generators(), s.exactGenerators(), f, null, null);
    return new ParsedCandidate(c, src.canonical(), src.kind(), src.rank(), src.code());
  }

  /**
   * An all-caps word: only upper-case letters (inner hyphens and apostrophes allowed), at least {@code minLetters} of
   * them; a word with the tokenizer's trailing abbreviation dot ("SP.") only when {@code minLetters} is 1.
   */
  private static boolean word(String w, int minLetters) {
    if (minLetters > 1 && w.endsWith(".")) return false;
    int letters = 0;
    for (int i = 0; i < w.length(); ) {
      int cp = w.codePointAt(i);
      if (Character.isLetter(cp)) {
        if (!Character.isUpperCase(cp)) return false;
        letters++;
      }
      i += Character.charCount(cp);
    }
    return letters >= minLetters;
  }

  /** Lower-cased, without a trailing dot. */
  private static String bare(String w) {
    String s = w.endsWith(".") ? w.substring(0, w.length() - 1) : w;
    return s.toLowerCase(Locale.ROOT);
  }

  /** The word cased as a genus: "PEGANUM" as "Peganum". */
  private static String cased(String w) {
    int n = Character.charCount(w.codePointAt(0));
    return w.substring(0, n) + w.substring(n).toLowerCase(Locale.ROOT);
  }

  private static double odds(Candidate c) {
    return c.features().get("oddsLog10") instanceof Number n ? n.doubleValue() : 0;
  }
}

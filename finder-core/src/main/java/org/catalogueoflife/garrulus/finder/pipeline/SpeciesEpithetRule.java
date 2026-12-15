package org.catalogueoflife.garrulus.finder.pipeline;

import org.catalogueoflife.garrulus.finder.api.Block;
import org.catalogueoflife.garrulus.finder.api.Document;
import org.catalogueoflife.garrulus.finder.dict.ColDictionary;
import org.catalogueoflife.garrulus.finder.dict.CommonWords;
import org.catalogueoflife.garrulus.finder.pipeline.Tokenizer.Token;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Whether a word right after a genus may be its species epithet. Production took a real COL genus plus an ordinary word
 * that COL has as an epithet somewhere for a binomial ("Scopus data", "Multiplex serum", "Fraxinus showing"). Such a word
 * is no species epithet when all of these hold:
 * <ul>
 *   <li>it is not italic;</li>
 *   <li>it is a common word of the document's language or a {@link TermWords method word};</li>
 *   <li>after a full genus, COL does not know the pair; an abbreviated genus cannot be checked, so there only a method word
 *       counts ("S. doi", but "C. alba" stays);</li>
 *   <li>no act marker follows it after whitespace ("Xus alba sp. nov.": a new species is no COL pair yet), nor a new-name
 *       act marker after an authorship, within {@link #ACT_DISTANCE} code points ("Xus alba Smith, sp. nov.", "Xus alba,
 *       sp. nov.", "Xus alba (Smith) Jones, comb. nov."; see {@link #newNameActAfter});</li>
 *   <li>the document does not vouch for the pair elsewhere, see {@link #vouchedPairs}: a new species is printed without
 *       italics in most abstracts, but its act marker or an italic occurrence names it once.</li>
 * </ul>
 * One instance serves one document. The dictionary, SHAPE and the {@link EpithetGuard} apply it; italic and
 * publisher-tagged names never pass through it.
 */
final class SpeciesEpithetRule {
  /** How far after the epithet a new-name act marker may start: the default {@code actMaxDistance} of the pipeline. */
  static final int ACT_DISTANCE = ActTagger.DEFAULT_MAX_DISTANCE;

  /** Lower-case words an authorship between a new name and its marker may hold: the judge's, plus "and", "zu", "ter". */
  private static final Set<String> AUTHORSHIP_WORDS = Stream.concat(FeatureExtractor.GAP_PARTICLES.stream(),
      Stream.of("and", "zu", "ter")).collect(Collectors.toUnmodifiableSet());

  private final ColDictionary dict;
  private final CommonWords words;
  private final Set<String> vouchedPairs;

  /**
   * @param words the common words of the document's language ({@link PipelineNameFinder#commonWords})
   * @param vouchedPairs "Genus epithet" pairs the document vouches for, see {@link #vouchedPairs}
   */
  SpeciesEpithetRule(ColDictionary dict, CommonWords words, Set<String> vouchedPairs) {
    this.dict = dict;
    this.words = words;
    this.vouchedPairs = vouchedPairs;
  }

  /** The rule for a document: the common words of its language and the pairs it vouches for. */
  static SpeciesEpithetRule of(ColDictionary dict, Document doc) {
    return new SpeciesEpithetRule(dict, PipelineNameFinder.commonWords(doc.language()), vouchedPairs(doc));
  }

  /**
   * "Genus epithet" of every capitalised word plus lower-case word, with only whitespace between them, that is wholly
   * italic there, that an act marker ({@link NameShape#actMarkers}) follows after whitespace, or that a new-name act marker
   * follows after an authorship ({@link #newNameActAfter}).
   */
  static Set<String> vouchedPairs(Document doc) {
    Set<String> out = new HashSet<>();
    for (Block b : doc.blocks()) {
      int[] cps = b.text().codePoints().toArray();
      List<Token> toks = Tokenizer.tokens(cps);
      NameShape.Markers markers = null;
      for (int i = 0; i + 1 < toks.size(); i++) {
        Token g = toks.get(i);
        Token e = toks.get(i + 1);
        if (!NameShape.isCapitalised(g.text()) || !NameShape.isLowerWord(e.text()) || !NameShape.spaceGap(cps, g.end(), e.start())) {
          continue;
        }
        if (markers == null) markers = NameShape.actMarkers(cps);
        if (NameShape.allItalic(b, cps, g.start(), e.end()) || NameShape.followedBy(cps, e.end(), markers::at)
            || newNameActAfter(cps, e.end(), markers)) {
          out.add(g.text() + " " + e.text());
        }
      }
    }
    return out;
  }

  /**
   * False if {@code epithet} is no species epithet after {@code genus}, see the class documentation.
   *
   * @param genus the text of the genus token, an abbreviation with its dot
   * @param epithet the word after the genus, offsets in {@code cps}
   * @param b the block of {@code cps}, for its italics
   * @param markers the act markers of {@code cps}
   */
  boolean keeps(String genus, Token epithet, Block b, int[] cps, NameShape.Markers markers) {
    String w = epithet.text();
    boolean term = TermWords.is(w);
    if (!term && !words.contains(w)) return true;
    if (NameShape.isAbbreviation(genus) ? !term : dict.isBinomial(genus, w)) return true;
    if (NameShape.allItalic(b, cps, epithet.start(), epithet.end())) return true;
    if (NameShape.followedBy(cps, epithet.end(), markers::at) || newNameActAfter(cps, epithet.end(), markers)) return true;
    return vouchedPairs.contains(genus + " " + w);
  }

  /**
   * A new-name act marker ({@link FeatureExtractor#NEW_ACTS}) starts at most {@link #ACT_DISTANCE} code points after
   * {@code end}, and what stands between is empty or an authorship: capitalised words, initials, years, punctuation,
   * parentheses, brackets, "&" and the lower-case words of authorships (et, al., ex, in, f., and, the name particles); the
   * reader is {@link FeatureExtractor#authorshipGap}, as for the judge's {@code newActFollows}. "Xus alba Smith, sp. nov."
   * is one; "Scopus data and Xus major sp. nov." is none.
   */
  static boolean newNameActAfter(int[] cps, int end, NameShape.Markers markers) {
    java.util.BitSet starts = markers.newName();
    for (int p = starts.nextSetBit(Math.max(0, end)); p >= 0 && p - end <= ACT_DISTANCE; p = starts.nextSetBit(p + 1)) {
      if (FeatureExtractor.authorshipGap(cps, end, p, AUTHORSHIP_WORDS, true)) return true;
    }
    return false;
  }
}

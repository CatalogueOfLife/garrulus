package org.catalogueoflife.garrulus.finder.pipeline;

import org.catalogueoflife.garrulus.finder.api.BlockType;
import org.catalogueoflife.garrulus.finder.dict.DictHit;
import org.jspecify.annotations.Nullable;

/**
 * What a judge sees of one parsed candidate. {@link FeatureExtractor} documents how each feature is defined.
 *
 * @param gnfinderOdds gnfinder's oddsLog10, null if gnfinder did not propose the span or anything inside it
 * @param docNameDensity parsed candidates of the whole document per 100 word tokens
 * @param partialSupport generators that saw only a part of the span
 * @param placeWordFollows the word after the span is a place word ("Pushta settlement", "Temnikovsky District")
 * @param shapeStrong the SHAPE generator proposed exactly this span with an epithet after an abbreviation or a COL genus
 * @param shapeLatinEpithet the SHAPE generator proposed exactly this span, and an epithet of it is no COL epithet
 * @param citationFollows a literature citation follows the span ("Sander 1985", "Meigen, 1818", "Hyde et al.")
 * @param initialBefore an initial stands right before the span ("H. Milne")
 * @param groupWordFollows a word for a group of organisms follows ("Pestalotiopsis fungi", "Xylochrysis clade")
 * @param newActFollows a new-name act marker follows within the act distance, past an authorship at most
 * @param classificationParens the span lies in parentheses that hold a classification ("(Hypocreales, Nectriaceae)")
 * @param docSupport a one-word span whose word is vouched for elsewhere in the document ({@link DocumentEvidence})
 * @param docLowercase a one-word span whose word is an ordinary lower-case word elsewhere in the document
 * @param surname the span's first word, unless an abbreviation, is a taxonomic author surname ({@link org.catalogueoflife.garrulus.finder.dict.Lexicon})
 * @param place the span's first word, unless an abbreviation, is a place name
 * @param rankWordAgrees the rank word right before the span names the candidate's rank ("subfamily Lycosinae")
 * @param properNounBefore a one-word span follows a capitalised word that is no common or rank word ("Saudi Arabia")
 * @param exampleCueBefore an example cue stands right before the span ("e.g. Myxococcus", "such as Neisseria")
 * @param capsInMixedCase the span's first word is in capitals in a block that is mostly in mixed case ("the OSCA family")
 * @param symbolNearby the document holds a symbol built on the span's all-caps first word ("BpOSCA1.2", "CsOSCA", "OSCA1")
 * @param termWordFollows the word after the span is a method, product, data or gene word ("Multiplex PCR", "Scopus database")
 * @param listedWithNonNames a one-word span is an item of an enumeration whose neighbour is a capitalised word that is no name
 *     ("PubMed, Scopus, and Web of Science")
 * @param listedWithNames a one-word span is an item of an enumeration whose neighbour is a name ("Borago, Crataegus, and Fraxinus")
 * @param authorPosition a one-word span stands where an authorship stands, after a multi-word candidate or a lower-case word
 *     that follows a capitalised one ("Daidalotarsonemus annonae Sousa")
 * @param product the span's first word is in the list of product, database and gene-family names that are also COL genera
 */
public record CandidateFeatures(boolean italic, boolean taxonMarkup, boolean rankWordBefore, @Nullable Double gnfinderOdds,
                                DictHit dictHit, boolean suffixRule, boolean ambiguousWord, double docNameDensity,
                                BlockType blockType, boolean sentenceInitial, boolean authorshipFollows, int generatorCount,
                                int partialSupport, boolean placeWordFollows, boolean shapeStrong, boolean shapeLatinEpithet,
                                boolean citationFollows, boolean initialBefore, boolean groupWordFollows, boolean newActFollows,
                                boolean classificationParens, boolean docSupport, boolean docLowercase, boolean surname,
                                boolean place, boolean rankWordAgrees, boolean properNounBefore, boolean exampleCueBefore,
                                boolean capsInMixedCase, boolean symbolNearby, boolean termWordFollows,
                                boolean listedWithNonNames, boolean listedWithNames, boolean authorPosition, boolean product) {

  /** Without the false-hit features (false). */
  public CandidateFeatures(boolean italic, boolean taxonMarkup, boolean rankWordBefore, @Nullable Double gnfinderOdds,
                           DictHit dictHit, boolean suffixRule, boolean ambiguousWord, double docNameDensity,
                           BlockType blockType, boolean sentenceInitial, boolean authorshipFollows, int generatorCount,
                           int partialSupport, boolean placeWordFollows, boolean shapeStrong, boolean shapeLatinEpithet,
                           boolean citationFollows, boolean initialBefore, boolean groupWordFollows, boolean newActFollows,
                           boolean classificationParens, boolean docSupport, boolean docLowercase, boolean surname,
                           boolean place, boolean rankWordAgrees, boolean properNounBefore, boolean exampleCueBefore) {
    this(italic, taxonMarkup, rankWordBefore, gnfinderOdds, dictHit, suffixRule, ambiguousWord, docNameDensity, blockType,
        sentenceInitial, authorshipFollows, generatorCount, partialSupport, placeWordFollows, shapeStrong, shapeLatinEpithet,
        citationFollows, initialBefore, groupWordFollows, newActFollows, classificationParens, docSupport, docLowercase,
        surname, place, rankWordAgrees, properNounBefore, exampleCueBefore, false, false, false, false, false, false, false);
  }

  /** Without exampleCueBefore (false). */
  public CandidateFeatures(boolean italic, boolean taxonMarkup, boolean rankWordBefore, @Nullable Double gnfinderOdds,
                           DictHit dictHit, boolean suffixRule, boolean ambiguousWord, double docNameDensity,
                           BlockType blockType, boolean sentenceInitial, boolean authorshipFollows, int generatorCount,
                           int partialSupport, boolean placeWordFollows, boolean shapeStrong, boolean shapeLatinEpithet,
                           boolean citationFollows, boolean initialBefore, boolean groupWordFollows, boolean newActFollows,
                           boolean classificationParens, boolean docSupport, boolean docLowercase, boolean surname,
                           boolean place, boolean rankWordAgrees, boolean properNounBefore) {
    this(italic, taxonMarkup, rankWordBefore, gnfinderOdds, dictHit, suffixRule, ambiguousWord, docNameDensity, blockType,
        sentenceInitial, authorshipFollows, generatorCount, partialSupport, placeWordFollows, shapeStrong, shapeLatinEpithet,
        citationFollows, initialBefore, groupWordFollows, newActFollows, classificationParens, docSupport, docLowercase,
        surname, place, rankWordAgrees, properNounBefore, false);
  }

  /** Without properNounBefore (false). */
  public CandidateFeatures(boolean italic, boolean taxonMarkup, boolean rankWordBefore, @Nullable Double gnfinderOdds,
                           DictHit dictHit, boolean suffixRule, boolean ambiguousWord, double docNameDensity,
                           BlockType blockType, boolean sentenceInitial, boolean authorshipFollows, int generatorCount,
                           int partialSupport, boolean placeWordFollows, boolean shapeStrong, boolean shapeLatinEpithet,
                           boolean citationFollows, boolean initialBefore, boolean groupWordFollows, boolean newActFollows,
                           boolean classificationParens, boolean docSupport, boolean docLowercase, boolean surname,
                           boolean place, boolean rankWordAgrees) {
    this(italic, taxonMarkup, rankWordBefore, gnfinderOdds, dictHit, suffixRule, ambiguousWord, docNameDensity, blockType,
        sentenceInitial, authorshipFollows, generatorCount, partialSupport, placeWordFollows, shapeStrong, shapeLatinEpithet,
        citationFollows, initialBefore, groupWordFollows, newActFollows, classificationParens, docSupport, docLowercase,
        surname, place, rankWordAgrees, false, false);
  }

  /** Without the rank agreement (false). */
  public CandidateFeatures(boolean italic, boolean taxonMarkup, boolean rankWordBefore, @Nullable Double gnfinderOdds,
                           DictHit dictHit, boolean suffixRule, boolean ambiguousWord, double docNameDensity,
                           BlockType blockType, boolean sentenceInitial, boolean authorshipFollows, int generatorCount,
                           int partialSupport, boolean placeWordFollows, boolean shapeStrong, boolean shapeLatinEpithet,
                           boolean citationFollows, boolean initialBefore, boolean groupWordFollows, boolean newActFollows,
                           boolean classificationParens, boolean docSupport, boolean docLowercase, boolean surname,
                           boolean place) {
    this(italic, taxonMarkup, rankWordBefore, gnfinderOdds, dictHit, suffixRule, ambiguousWord, docNameDensity, blockType,
        sentenceInitial, authorshipFollows, generatorCount, partialSupport, placeWordFollows, shapeStrong, shapeLatinEpithet,
        citationFollows, initialBefore, groupWordFollows, newActFollows, classificationParens, docSupport, docLowercase,
        surname, place, false, false, false);
  }

  /** Without the lexicon features (false). */
  public CandidateFeatures(boolean italic, boolean taxonMarkup, boolean rankWordBefore, @Nullable Double gnfinderOdds,
                           DictHit dictHit, boolean suffixRule, boolean ambiguousWord, double docNameDensity,
                           BlockType blockType, boolean sentenceInitial, boolean authorshipFollows, int generatorCount,
                           int partialSupport, boolean placeWordFollows, boolean shapeStrong, boolean shapeLatinEpithet,
                           boolean citationFollows, boolean initialBefore, boolean groupWordFollows, boolean newActFollows,
                           boolean classificationParens, boolean docSupport, boolean docLowercase) {
    this(italic, taxonMarkup, rankWordBefore, gnfinderOdds, dictHit, suffixRule, ambiguousWord, docNameDensity, blockType,
        sentenceInitial, authorshipFollows, generatorCount, partialSupport, placeWordFollows, shapeStrong, shapeLatinEpithet,
        citationFollows, initialBefore, groupWordFollows, newActFollows, classificationParens, docSupport, docLowercase,
        false, false, false, false, false);
  }

  /** Without the document features (false). */
  public CandidateFeatures(boolean italic, boolean taxonMarkup, boolean rankWordBefore, @Nullable Double gnfinderOdds,
                           DictHit dictHit, boolean suffixRule, boolean ambiguousWord, double docNameDensity,
                           BlockType blockType, boolean sentenceInitial, boolean authorshipFollows, int generatorCount,
                           int partialSupport, boolean placeWordFollows, boolean shapeStrong, boolean shapeLatinEpithet,
                           boolean citationFollows, boolean initialBefore, boolean groupWordFollows, boolean newActFollows,
                           boolean classificationParens) {
    this(italic, taxonMarkup, rankWordBefore, gnfinderOdds, dictHit, suffixRule, ambiguousWord, docNameDensity, blockType,
        sentenceInitial, authorshipFollows, generatorCount, partialSupport, placeWordFollows, shapeStrong, shapeLatinEpithet,
        citationFollows, initialBefore, groupWordFollows, newActFollows, classificationParens, false, false, false, false,
        false, false, false);
  }

  /** Without the context features (false). */
  public CandidateFeatures(boolean italic, boolean taxonMarkup, boolean rankWordBefore, @Nullable Double gnfinderOdds,
                           DictHit dictHit, boolean suffixRule, boolean ambiguousWord, double docNameDensity,
                           BlockType blockType, boolean sentenceInitial, boolean authorshipFollows, int generatorCount,
                           int partialSupport, boolean placeWordFollows, boolean shapeStrong, boolean shapeLatinEpithet) {
    this(italic, taxonMarkup, rankWordBefore, gnfinderOdds, dictHit, suffixRule, ambiguousWord, docNameDensity, blockType,
        sentenceInitial, authorshipFollows, generatorCount, partialSupport, placeWordFollows, shapeStrong, shapeLatinEpithet,
        false, false, false, false, false, false, false);
  }

  /** Without the SHAPE features (false). */
  public CandidateFeatures(boolean italic, boolean taxonMarkup, boolean rankWordBefore, @Nullable Double gnfinderOdds,
                           DictHit dictHit, boolean suffixRule, boolean ambiguousWord, double docNameDensity,
                           BlockType blockType, boolean sentenceInitial, boolean authorshipFollows, int generatorCount,
                           int partialSupport, boolean placeWordFollows) {
    this(italic, taxonMarkup, rankWordBefore, gnfinderOdds, dictHit, suffixRule, ambiguousWord, docNameDensity, blockType,
        sentenceInitial, authorshipFollows, generatorCount, partialSupport, placeWordFollows, false, false);
  }

  /** Without {@code placeWordFollows} (false). */
  public CandidateFeatures(boolean italic, boolean taxonMarkup, boolean rankWordBefore, @Nullable Double gnfinderOdds,
                           DictHit dictHit, boolean suffixRule, boolean ambiguousWord, double docNameDensity,
                           BlockType blockType, boolean sentenceInitial, boolean authorshipFollows, int generatorCount,
                           int partialSupport) {
    this(italic, taxonMarkup, rankWordBefore, gnfinderOdds, dictHit, suffixRule, ambiguousWord, docNameDensity, blockType,
        sentenceInitial, authorshipFollows, generatorCount, partialSupport, false);
  }
}

package org.catalogueoflife.garrulus.finder.pipeline;

import org.catalogueoflife.garrulus.finder.api.BlockType;
import org.catalogueoflife.garrulus.finder.api.Generator;
import org.catalogueoflife.garrulus.finder.api.JudgeVerdict;
import org.catalogueoflife.garrulus.finder.api.NameKind;
import org.catalogueoflife.garrulus.finder.dict.DictHit;
import org.gbif.nameparser.api.Rank;
import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.within;

class ThresholdJudgeTest {
  private static final ParsedCandidate MAJOR = new ParsedCandidate(
      new MergedCandidate("b1", 0, 5, "Major", "Major", Set.of(Generator.DICTIONARY), Map.of(), null, null),
      "Major", NameKind.UNINOMIAL, Rank.GENUS, null);

  /** All boolean features off, no odds, no dictionary hit, paragraph, one generator. */
  private static CandidateFeatures plain() {
    return new CandidateFeatures(false, false, false, null, DictHit.NONE, false, false, 0, BlockType.PARAGRAPH, false, false, 1, 0);
  }

  private static CandidateFeatures italic(boolean italic) {
    return new CandidateFeatures(italic, false, false, null, DictHit.NONE, false, false, 0, BlockType.PARAGRAPH, false, false, 1, 0);
  }

  private static CandidateFeatures odds(Double odds) {
    return new CandidateFeatures(false, false, false, odds, DictHit.NONE, false, false, 0, BlockType.PARAGRAPH, false, false, 1, 0);
  }

  private static double logistic(double x) {
    return 1 / (1 + Math.exp(-x));
  }

  @Test
  void scoreIsLogisticOfBiasPlusWeightedFeatures() {
    ThresholdJudge j = new ThresholdJudge(Map.of("italic", 2.0), -1.0, 0.5);
    assertThat(j.score(italic(true))).isCloseTo(logistic(1.0), within(1e-12));
    assertThat(j.score(italic(false))).isCloseTo(logistic(-1.0), within(1e-12));
    JudgeVerdict v = j.judge(MAJOR, italic(true));
    assertThat(v.judge()).isEqualTo("threshold").isEqualTo(j.name());
    assertThat(v.accepted()).isTrue();
    assertThat(v.correctedName()).isNull();
    assertThat(v.score()).isCloseTo(logistic(1.0), within(1e-12));
    assertThat(j.judge(MAJOR, italic(false)).accepted()).isFalse();
  }

  @Test
  void acceptedAtExactlyTheThreshold() {
    ThresholdJudge j = new ThresholdJudge(Map.of(), 0.0, 0.5);
    assertThat(j.judge(MAJOR, plain()).score()).isEqualTo(0.5);
    assertThat(j.judge(MAJOR, plain()).accepted()).isTrue();
  }

  @Test
  void gnfinderOddsClampedToZeroTwentyThenScaled() {
    ThresholdJudge j = new ThresholdJudge(Map.of("gnfinderOdds", 4.0), 0.0, 0.5);
    assertThat(j.score(odds(10.0))).isCloseTo(logistic(2.0), within(1e-12));
    assertThat(j.score(odds(30.0))).isCloseTo(logistic(4.0), within(1e-12));
    assertThat(j.score(odds(-3.0))).isCloseTo(logistic(0.0), within(1e-12));
    assertThat(j.score(odds(null))).isCloseTo(logistic(0.0), within(1e-12));
  }

  @Test
  void dictHitIsOneHot() {
    ThresholdJudge j = new ThresholdJudge(Map.of("dictHit.GENUS", 1.0, "dictHit.AMBIGUOUS_WORD", -2.0), 0.0, 0.5);
    CandidateFeatures genus = new CandidateFeatures(false, false, false, null, DictHit.GENUS, false, false, 0, BlockType.PARAGRAPH, false, false, 1, 0);
    CandidateFeatures amb = new CandidateFeatures(false, false, false, null, DictHit.AMBIGUOUS_WORD, false, false, 0, BlockType.PARAGRAPH, false, false, 1, 0);
    assertThat(j.score(genus)).isCloseTo(logistic(1.0), within(1e-12));
    assertThat(j.score(amb)).isCloseTo(logistic(-2.0), within(1e-12));
    assertThat(j.score(plain())).isCloseTo(logistic(0.0), within(1e-12));
    Map<String, Double> v = ThresholdJudge.vector(genus);
    assertThat(v).containsEntry("dictHit.GENUS", 1.0).containsEntry("dictHit.NONE", 0.0).containsEntry("dictHit.BINOMIAL", 0.0);
  }

  @Test
  void vectorCoversEveryFeatureName() {
    CandidateFeatures f = new CandidateFeatures(true, true, true, 10.0, DictHit.BINOMIAL, true, true, 40.0, BlockType.TITLE, true, true, 5, 0);
    Map<String, Double> v = ThresholdJudge.vector(f);
    assertThat(v.keySet()).isEqualTo(ThresholdJudge.FEATURES);
    assertThat(v).containsEntry("italic", 1.0).containsEntry("taxonMarkup", 1.0).containsEntry("rankWordBefore", 1.0)
        .containsEntry("gnfinderOdds", 0.5).containsEntry("suffixRule", 1.0).containsEntry("ambiguousWord", 1.0)
        .containsEntry("docNameDensity", 1.0).containsEntry("blockType.TITLE", 1.0).containsEntry("blockType.PARAGRAPH", 0.0)
        .containsEntry("sentenceInitial", 1.0).containsEntry("authorshipFollows", 1.0).containsEntry("generatorCount", 1.0)
        .containsEntry("partialSupport", 0.0);
    CandidateFeatures partial = new CandidateFeatures(false, false, false, null, DictHit.NONE, false, false, 0, BlockType.PARAGRAPH,
        false, false, 3, 2);
    assertThat(ThresholdJudge.vector(partial).get("partialSupport")).isCloseTo(2 / 3.0, within(1e-12));
    assertThat(ThresholdJudge.vector(plain())).containsEntry("generatorCount", 0.2).containsEntry("docNameDensity", 0.0)
        .containsEntry("italic", 0.0);
  }

  @Test
  void unknownWeightIsRejected() {
    assertThatThrownBy(() -> new ThresholdJudge(Map.of("itallic", 1.0), 0, 0.5))
        .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("itallic");
  }

  // ---- the default weights, trained by eval train-judge on the curated, Pensoft (modes A and B) and live dev splits

  private static ThresholdJudge defaults() {
    PipelineConfig cfg = PipelineConfig.defaults();
    return new ThresholdJudge(cfg.judgeWeights(), cfg.judgeBias(), cfg.judgeThreshold());
  }

  @Test
  void defaultsRejectAmbiguousSentenceInitialPlainUninomial() {
    // worst case for the rule: densest document, two generators (gnfinder without odds plus dictionary)
    CandidateFeatures f = new CandidateFeatures(false, false, false, null, DictHit.AMBIGUOUS_WORD, false, true, 100.0,
        BlockType.ABSTRACT, true, false, 2, 0);
    assertThat(defaults().judge(MAJOR, f).accepted()).isFalse();
    CandidateFeatures negativeOdds = new CandidateFeatures(false, false, false, -2.3, DictHit.AMBIGUOUS_WORD, false, true, 100.0,
        BlockType.PARAGRAPH, true, false, 2, 0);
    assertThat(defaults().judge(MAJOR, negativeOdds).accepted()).isFalse();
  }

  @Test
  void defaultsNeedMoreThanItalicsForAnAmbiguousGenus() {
    // weakest italic case: sentence initial, empty document, no gnfinder odds, only italics and dictionary. Italics raise
    // the score, but with the tuned weights they do not decide alone, so the defaults reject it ...
    CandidateFeatures weak = new CandidateFeatures(true, false, false, null, DictHit.AMBIGUOUS_WORD, false, true, 0.0,
        BlockType.PARAGRAPH, true, false, 2, 0);
    assertThat(defaults().judge(MAJOR, weak).accepted()).isFalse();
    // ... and accept the same word inside a sentence when gnfinder gives it clear odds and the document vouches for it
    // elsewhere (docSupport). The judge trained with the document evidence (base-final3) weighs gnfinder's odds less than
    // M7's did: clear odds in an otherwise empty document no longer suffice for an ambiguous word.
    CandidateFeatures supported = new CandidateFeatures(true, false, false, 8.0, DictHit.AMBIGUOUS_WORD, false, true, 0.0,
        BlockType.PARAGRAPH, false, false, 3, 0, false, false, false, false, false, false, false, false,
        true, false, false, false, false, false, false);
    assertThat(defaults().judge(MAJOR, supported).accepted()).isTrue();
  }

  @Test
  void shapeFeaturesAreBits() {
    assertThat(ThresholdJudge.FEATURES).contains("shapeStrong", "shapeLatinEpithet");
    CandidateFeatures f = new CandidateFeatures(false, false, false, null, DictHit.NONE, false, false, 0, BlockType.PARAGRAPH,
        false, false, 1, 0, false, true, false);
    assertThat(ThresholdJudge.vector(f)).containsEntry("shapeStrong", 1.0).containsEntry("shapeLatinEpithet", 0.0);
    assertThat(ThresholdJudge.vector(plain())).containsEntry("shapeStrong", 0.0).containsEntry("shapeLatinEpithet", 0.0);
  }

  @Test
  void contextFeaturesAreBits() {
    assertThat(ThresholdJudge.FEATURES).contains("citationFollows", "initialBefore", "groupWordFollows", "newActFollows",
        "classificationParens");
    assertThat(ThresholdJudge.vector(plain())).containsEntry("citationFollows", 0.0).containsEntry("newActFollows", 0.0);
  }

  @Test
  void generatorCountIsNormalisedByTheFiveNameGenerators() {
    assertThat(ThresholdJudge.NAME_GENERATORS).isEqualTo(5);
  }

  @Test
  void judgeKnowsTheNewFeatures() {
    assertThat(ThresholdJudge.FEATURES).containsSubsequence("exampleCueBefore", "capsInMixedCase", "symbolNearby",
        "termWordFollows", "listedWithNonNames", "listedWithNames", "authorPosition", "product");
  }

  @Test
  void aFeatureWithoutAWeightChangesNoScore() {
    CandidateFeatures with = new CandidateFeatures(false, false, false, null, DictHit.NONE, false, false, 0, BlockType.PARAGRAPH,
        false, false, 1, 0, false, false, false, false, false, false, false, false, false, false, false, false, false, false, false,
        true, true, true, true, true, true, true);
    assertThat(ThresholdJudge.vector(with)).containsEntry("capsInMixedCase", 1.0).containsEntry("symbolNearby", 1.0)
        .containsEntry("termWordFollows", 1.0).containsEntry("listedWithNonNames", 1.0).containsEntry("listedWithNames", 1.0)
        .containsEntry("authorPosition", 1.0).containsEntry("product", 1.0);
    assertThat(ThresholdJudge.vector(plain())).containsEntry("capsInMixedCase", 0.0).containsEntry("product", 0.0);
    ThresholdJudge j = new ThresholdJudge(Map.of("italic", 2.0), -1.0, 0.5);
    assertThat(j.score(with)).isEqualTo(j.score(plain()));
    // a weight for one of them is known, and counts
    ThresholdJudge weighted = new ThresholdJudge(Map.of("capsInMixedCase", -2.0), 0.0, 0.5);
    assertThat(weighted.score(with)).isCloseTo(logistic(-2.0), within(1e-12));
  }
}

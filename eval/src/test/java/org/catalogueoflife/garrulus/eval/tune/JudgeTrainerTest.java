package org.catalogueoflife.garrulus.eval.tune;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import org.catalogueoflife.garrulus.finder.pipeline.ThresholdJudge;
import org.junit.jupiter.api.Test;

class JudgeTrainerTest {

  private static final List<String> F = List.copyOf(ThresholdJudge.FEATURES);

  /** Italic candidates are names 90 % of the time, ambiguous words 10 %, the rest 50 %. */
  private static List<JudgeTrainer.Example> synthetic(int n) {
    Random r = new Random(7);
    int italic = F.indexOf("italic");
    int ambiguous = F.indexOf("ambiguousWord");
    List<JudgeTrainer.Example> out = new ArrayList<>();
    for (int i = 0; i < n; i++) {
      double[] x = new double[F.size()];
      int kind = i % 3;
      if (kind == 0) x[italic] = 1;
      if (kind == 1) x[ambiguous] = 1;
      double p = kind == 0 ? 0.9 : kind == 1 ? 0.1 : 0.5;
      out.add(new JudgeTrainer.Example("d" + (i % 20), x, r.nextDouble() < p));
    }
    return out;
  }

  @Test
  void learnsTheSignOfEachSignal() {
    JudgeTrainer.Model m = JudgeTrainer.fit(synthetic(3000), 0.1);
    assertThat(m.weights().get("italic")).isGreaterThan(1.5);
    assertThat(m.weights().get("ambiguousWord")).isLessThan(-1.5);
    assertThat(Math.abs(m.bias())).isLessThan(0.3); // the "rest" are 50/50
    assertThat(m.weights().get("taxonMarkup")).isZero(); // never fires: no weight
  }

  @Test
  void strongerRegularisationShrinksTheWeights() {
    var ex = synthetic(600);
    double weak = JudgeTrainer.fit(ex, 0.01).weights().get("italic");
    double strong = JudgeTrainer.fit(ex, 100).weights().get("italic");
    assertThat(strong).isLessThan(weak).isGreaterThan(0);
  }

  @Test
  void crossValidationPrefersALambdaThatGeneralises() {
    var ex = synthetic(900);
    assertThat(JudgeTrainer.crossValidate(ex, 0.1)).isLessThan(JudgeTrainer.crossValidate(ex, 1000));
  }

  @Test
  void aFeatureNoCandidateHasKeepsItsBaseWeight() {
    var ex = synthetic(300);
    var m = JudgeTrainer.keepUnseen(JudgeTrainer.fit(ex, 0.1), ex,
        org.catalogueoflife.garrulus.finder.pipeline.PipelineConfig.defaults());
    assertThat(m.weights().get("taxonMarkup")).isEqualTo(8.0); // stripped from the eval corpora: not learnable
    assertThat(m.weights().get("italic")).isGreaterThan(1.5);
  }

  @Test
  void theThresholdMaximisesTheMeanF1OverTargets() {
    double[] ts = {0.3, 0.5, 0.7};
    var m = org.catalogueoflife.garrulus.eval.score.Metrics.class;
    List<org.catalogueoflife.garrulus.eval.score.Metrics[]> per = List.of(
        // 0.3: a small target loves it, the big one suffers
        new org.catalogueoflife.garrulus.eval.score.Metrics[] {new org.catalogueoflife.garrulus.eval.score.Metrics(10, 0, 0),
            new org.catalogueoflife.garrulus.eval.score.Metrics(900, 400, 100)},
        new org.catalogueoflife.garrulus.eval.score.Metrics[] {new org.catalogueoflife.garrulus.eval.score.Metrics(9, 0, 1),
            new org.catalogueoflife.garrulus.eval.score.Metrics(950, 50, 50)},
        new org.catalogueoflife.garrulus.eval.score.Metrics[] {new org.catalogueoflife.garrulus.eval.score.Metrics(5, 0, 5),
            new org.catalogueoflife.garrulus.eval.score.Metrics(800, 10, 200)});
    assertThat(JudgeTrainer.chooseThreshold(ts, per, new int[] {1, 1})).isEqualTo(0.5);
    assertThat(m).isNotNull();
  }

  @Test
  void targetsWeighByTheirDocuments() {
    double[] ts = {0.2, 0.5};
    // a small target (10 documents) gains 0.10 at 0.2, a large one (100 documents) loses 0.02: the large one decides
    List<org.catalogueoflife.garrulus.eval.score.Metrics[]> per = List.of(
        new org.catalogueoflife.garrulus.eval.score.Metrics[] {new org.catalogueoflife.garrulus.eval.score.Metrics(95, 5, 5),
            new org.catalogueoflife.garrulus.eval.score.Metrics(900, 60, 40)},
        new org.catalogueoflife.garrulus.eval.score.Metrics[] {new org.catalogueoflife.garrulus.eval.score.Metrics(85, 5, 15),
            new org.catalogueoflife.garrulus.eval.score.Metrics(930, 30, 40)});
    assertThat(JudgeTrainer.chooseThreshold(ts, per, new int[] {10, 100})).isEqualTo(0.5);
    assertThat(JudgeTrainer.chooseThreshold(ts, per, new int[] {1, 1})).isEqualTo(0.2);
  }

  @Test
  void withinOneStandardErrorTheThresholdNearestHalfWins() {
    // the held-out curve of evidence-p12: flat from 0.20 to 0.60
    var curve = new java.util.LinkedHashMap<Double, Double>();
    curve.put(0.20, 0.9035);
    curve.put(0.25, 0.9045);
    curve.put(0.40, 0.9041);
    curve.put(0.50, 0.9030);
    curve.put(0.90, 0.8740);
    assertThat(JudgeTrainer.withinOneSe(curve, 0.0)).as("no noise: the best").isEqualTo(0.25);
    assertThat(JudgeTrainer.withinOneSe(curve, 0.0005)).isEqualTo(0.40);
    assertThat(JudgeTrainer.withinOneSe(curve, 0.002)).isEqualTo(0.50);
    assertThat(JudgeTrainer.withinOneSe(curve, 0.05)).as("0.90 is never nearer to 0.5").isEqualTo(0.50);
  }

  @Test
  void theStandardErrorComesFromResamplingDocuments() {
    var a = new org.catalogueoflife.garrulus.eval.score.Metrics(9, 1, 1);
    var b = new org.catalogueoflife.garrulus.eval.score.Metrics(5, 5, 5);
    // one target, one threshold: per document its counts
    List<List<org.catalogueoflife.garrulus.eval.score.Metrics[]>> same = List.of(List.of(
        new org.catalogueoflife.garrulus.eval.score.Metrics[] {a}, new org.catalogueoflife.garrulus.eval.score.Metrics[] {a},
        new org.catalogueoflife.garrulus.eval.score.Metrics[] {a}));
    assertThat(JudgeTrainer.standardError(same, new int[] {3}, 0)).isZero();
    List<List<org.catalogueoflife.garrulus.eval.score.Metrics[]>> mixed = List.of(List.of(
        new org.catalogueoflife.garrulus.eval.score.Metrics[] {a}, new org.catalogueoflife.garrulus.eval.score.Metrics[] {b},
        new org.catalogueoflife.garrulus.eval.score.Metrics[] {a}, new org.catalogueoflife.garrulus.eval.score.Metrics[] {b}));
    double se = JudgeTrainer.standardError(mixed, new int[] {4}, 0);
    assertThat(se).isBetween(0.05, 0.25);
    assertThat(JudgeTrainer.standardError(mixed, new int[] {4}, 0)).as("seeded").isEqualTo(se);
  }

  @Test
  void aThresholdTieGoesToTheOneNearestHalf() {
    double[] ts = {0.3, 0.45, 0.6};
    var same = new org.catalogueoflife.garrulus.eval.score.Metrics[] {new org.catalogueoflife.garrulus.eval.score.Metrics(5, 1, 1)};
    assertThat(JudgeTrainer.chooseThreshold(ts, List.of(same, same, same), new int[] {3})).isEqualTo(0.45);
  }

  @Test
  void anExampleOfWeightTwoCountsAsTwoExamples() {
    var ex = synthetic(300);
    List<JudgeTrainer.Example> doubled = new ArrayList<>(ex);
    doubled.addAll(ex.subList(0, 100));
    List<JudgeTrainer.Example> weighted = new ArrayList<>();
    for (int i = 0; i < ex.size(); i++) {
      var e = ex.get(i);
      weighted.add(new JudgeTrainer.Example(e.docId(), e.x(), e.y(), i < 100 ? 2.0 : 1.0));
    }
    var a = JudgeTrainer.fit(doubled, 0.1);
    var b = JudgeTrainer.fit(weighted, 0.1);
    assertThat(b.bias()).isCloseTo(a.bias(), org.assertj.core.data.Offset.offset(1e-6));
    assertThat(b.weights().get("italic")).isCloseTo(a.weights().get("italic"), org.assertj.core.data.Offset.offset(1e-6));
  }

  @Test
  void weightedScalesEveryExample() {
    List<JudgeTrainer.Example> ex = List.of(new JudgeTrainer.Example("d1", new double[] {1}, true, 1.0, 0),
        new JudgeTrainer.Example("d2", new double[] {0}, false, 0.5, 0));
    assertThat(JudgeTrainer.weighted(ex, 4)).extracting(JudgeTrainer.Example::weight).containsExactly(4.0, 2.0);
    assertThat(JudgeTrainer.weighted(ex, 4)).extracting(JudgeTrainer.Example::docId).containsExactly("d1", "d2");
    assertThat(JudgeTrainer.weighted(ex, 4)).extracting(JudgeTrainer.Example::y).containsExactly(true, false);
    assertThat(JudgeTrainer.weighted(ex, 4)).extracting(JudgeTrainer.Example::corpus).containsExactly(0, 0);
  }

  @Test
  void aFactorOfOneLeavesTheExamplesAsTheyAre() {
    var ex = synthetic(30);
    assertThat(JudgeTrainer.weighted(ex, 1)).isSameAs(ex);
  }

  @Test
  void aWeightedCorpusChangesTheFitAndAnUnweightedOneDoesNot() {
    // the last 100 examples are the small corpus: italic candidates that are no names
    var base = new ArrayList<>(synthetic(900));
    var small = new ArrayList<JudgeTrainer.Example>();
    for (int i = 0; i < 100; i++) {
      double[] x = new double[F.size()];
      x[F.indexOf("italic")] = 1;
      small.add(new JudgeTrainer.Example("s" + i, x, false));
    }
    double plain = fitItalic(base, small, 1);
    double heavy = fitItalic(base, small, 20);
    assertThat(heavy).as("the small corpus pulls the italic weight down").isLessThan(plain - 0.5);
    assertThat(fitItalic(base, small, 1)).as("no weight: as before").isEqualTo(plain);
    // the same as the plain fit of the examples as they were
    var all = new ArrayList<>(base);
    all.addAll(small);
    assertThat(JudgeTrainer.fit(all, 0.1).weights().get("italic")).isEqualTo(plain);
  }

  private static double fitItalic(List<JudgeTrainer.Example> base, List<JudgeTrainer.Example> small, double factor) {
    var all = new ArrayList<>(base);
    all.addAll(JudgeTrainer.weighted(small, factor));
    return JudgeTrainer.fit(all, 0.1).weights().get("italic");
  }

  @Test
  void theFactorsOfTheTargetsAreAppliedToTheirOwnExamples() {
    var a = synthetic(6);
    var b = synthetic(6);
    var out = JudgeTrainer.applyFactors(List.of(a, b), List.of(1.0, 5.0));
    assertThat(out.get(0)).isSameAs(a);
    assertThat(out.get(1)).extracting(JudgeTrainer.Example::weight).containsOnly(5.0);
    assertThat(JudgeTrainer.applyFactors(List.of(a, b), List.of())).containsExactly(a, b);
  }

  @Test
  void balancedTargetsWeighTheSameInTotal() {
    var small = new ArrayList<JudgeTrainer.Example>();
    var big = new ArrayList<JudgeTrainer.Example>();
    for (var e : synthetic(30)) small.add(e);
    for (var e : synthetic(300)) big.add(e);
    var all = JudgeTrainer.balance(List.of(small, big));
    double smallTotal = all.subList(0, 30).stream().mapToDouble(JudgeTrainer.Example::weight).sum();
    double bigTotal = all.subList(30, 330).stream().mapToDouble(JudgeTrainer.Example::weight).sum();
    assertThat(smallTotal).isCloseTo(bigTotal, org.assertj.core.data.Offset.offset(1e-9));
    assertThat(smallTotal + bigTotal).isCloseTo(330, org.assertj.core.data.Offset.offset(1e-9));
  }

  /**
   * Curated-like examples (corpus 0) tag a name inside classification parentheses, Pensoft-like ones (corpus 1, ten times
   * as many) leave it untagged; italics mean a name in both.
   */
  private static List<JudgeTrainer.Example> twoConventions() {
    Random r = new Random(11);
    int parens = F.indexOf("classificationParens");
    int italic = F.indexOf("italic");
    List<JudgeTrainer.Example> out = new ArrayList<>();
    for (int corpus = 0; corpus < 2; corpus++) {
      int n = corpus == 0 ? 600 : 6000;
      for (int i = 0; i < n; i++) {
        double[] x = new double[F.size()];
        int kind = i % 3;
        if (kind == 0) x[parens] = 1;
        if (kind == 1) x[italic] = 1;
        double p = kind == 0 ? (corpus == 0 ? 0.85 : 0.1) : kind == 1 ? 0.9 : 0.5;
        out.add(new JudgeTrainer.Example((corpus == 0 ? "c" : "p") + (i % 40), x, r.nextDouble() < p, 1.0, corpus));
      }
    }
    return out;
  }

  @Test
  void perCorpusCopiesKeepTheOtherCorpusConventionOutOfTheDeployedWeights() {
    var ex = twoConventions();
    int parens = F.indexOf("classificationParens");
    int italic = F.indexOf("italic");
    JudgeTrainer.Model pooled = JudgeTrainer.fit(ex, 0.1);
    JudgeTrainer.Model deployed = JudgeTrainer.fitByCorpus(ex, 0.1, 2, 0);
    assertThat(pooled.w()[parens]).as("pooled: Pensoft's convention wins").isLessThan(-1);
    assertThat(deployed.w()[parens]).as("by corpus: the curated convention").isGreaterThan(1);
    assertThat(deployed.w()[italic]).as("the shared signal is learned from both").isGreaterThan(1.5);
    assertThat(deployed.w()).hasSize(F.size());
  }

  @Test
  void aCollapsedModelIsTheSharedPlusTheCorpusCopy() {
    int f = F.size();
    double[] w = new double[f * 3 + 2];
    w[0] = 1; // shared, feature 0
    w[f] = 2; // corpus 0 copy of feature 0
    w[2 * f] = 5; // corpus 1 copy of feature 0
    w[3 * f] = 0.5; // corpus 0 bias
    w[3 * f + 1] = -0.5; // corpus 1 bias
    JudgeTrainer.Model c0 = JudgeTrainer.collapse(new JudgeTrainer.Model(0.25, w), f, 2, 0);
    JudgeTrainer.Model c1 = JudgeTrainer.collapse(new JudgeTrainer.Model(0.25, w), f, 2, 1);
    assertThat(c0.w()[0]).isEqualTo(3);
    assertThat(c0.bias()).isEqualTo(0.75);
    assertThat(c1.w()[0]).isEqualTo(6);
    assertThat(c1.bias()).isEqualTo(-0.25);
    var aug = JudgeTrainer.augment(List.of(new JudgeTrainer.Example("d", unit(f, 0), true, 1.0, 1)), 2).get(0);
    assertThat(aug.x()).hasSize(f * 3 + 2);
    assertThat(aug.x()[0]).isEqualTo(1);
    assertThat(aug.x()[f]).as("no corpus 0 copy").isZero();
    assertThat(aug.x()[2 * f]).isEqualTo(1);
    assertThat(aug.x()[3 * f + 1]).as("corpus 1 bias").isEqualTo(1);
  }

  private static double[] unit(int n, int i) {
    double[] x = new double[n];
    x[i] = 1;
    return x;
  }

  @Test
  void solvesALinearSystem() {
    double[] x = JudgeTrainer.solve(new double[][] {{2, 1}, {1, 3}}, new double[] {3, 5});
    assertThat(x[0]).isCloseTo(0.8, org.assertj.core.data.Offset.offset(1e-9));
    assertThat(x[1]).isCloseTo(1.4, org.assertj.core.data.Offset.offset(1e-9));
  }
}

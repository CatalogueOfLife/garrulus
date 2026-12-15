package org.catalogueoflife.garrulus.eval.tune;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import org.catalogueoflife.garrulus.eval.corpus.GoldDocument;
import org.catalogueoflife.garrulus.eval.corpus.GoldName;
import org.catalogueoflife.garrulus.finder.api.Block;
import org.catalogueoflife.garrulus.finder.api.Document;
import org.catalogueoflife.garrulus.finder.api.FinderJson;
import org.catalogueoflife.garrulus.finder.pipeline.PipelineConfig;
import org.catalogueoflife.garrulus.finder.pipeline.PipelineNameFinder;
import org.catalogueoflife.garrulus.finder.pipeline.ThresholdJudge;

/**
 * Trains the pipeline judge (M7): fits every {@link ThresholdJudge} weight and the bias by L2-regularised logistic
 * regression on the judged candidates of the dev targets, instead of a grid over a few weights. The judge model in
 * production stays the same ({@code logistic(bias + Σ w·x) >= threshold}), so the result is a set of
 * {@code pipeline-defaults.json} overrides.
 *
 * <ul>
 *   <li><b>Examples:</b> the candidates a judge decides on (not certain), outside the target's excluded blocks; the label
 *   is the scorer's: an exact gold span (span targets) or a gold name of the document (document-level targets).</li>
 *   <li><b>Fit:</b> Newton's method on the penalised log-likelihood (the bias is not penalised), from zero weights; at most
 *   50 steps, stopping when the largest change is below 1e-8. Deterministic.</li>
 *   <li><b>Regularisation:</b> the strength {@code lambda} is chosen by 5-fold cross-validation over documents (log loss
 *   of the held-out candidates), from a fixed list.</li>
 *   <li><b>Threshold:</b> swept from 0.05 to 0.95 in steps of 0.05 on held-out predictions (the same 5 folds of
 *   documents, each counted with the model fitted on the other folds), scored by the mean names F1 over the targets, each
 *   weighted by its number of documents ({@link JudgeTuner}). The curve is flat around its top (within 0.002 F1 from 0.20
 *   to 0.60 for the dev targets), so its maximum alone is noise: of the thresholds within one standard error of the best
 *   (a bootstrap over the held-out documents), the one nearest 0.5 wins. See {@link #outOfFoldThreshold}.</li>
 *   <li><b>Unseen features keep their weight:</b> a feature that is 0 on every training candidate cannot be learned and
 *   keeps the base config's weight (TaxPub taxon-name markup is stripped from the eval corpora, so {@code taxonMarkup}
 *   keeps its hand-set 8.0 instead of the 0 a fit would give).</li>
 * </ul>
 */
public final class JudgeTrainer {

  /** The regularisation strengths tried by cross-validation. */
  public static final double[] LAMBDAS = {0.01, 0.03, 0.1, 0.3, 1, 3, 10};
  static final int FOLDS = 5;
  private static final int MAX_STEPS = 50;

  /**
   * One judged candidate: its article ({@link #foldKey}, for folds), features in {@link ThresholdJudge#FEATURES} order,
   * label, weight in the fit, and corpus ({@link #CURATED} or {@link #PENSOFT}, for {@link #fitByCorpus}).
   */
  public record Example(String docId, double[] x, boolean y, double weight, int corpus) {
    /** An example of weight 1 from the curated corpus. */
    public Example(String docId, double[] x, boolean y) {
      this(docId, x, y, 1.0, CURATED);
    }

    /** An example from the curated corpus. */
    public Example(String docId, double[] x, boolean y, double weight) {
      this(docId, x, y, weight, CURATED);
    }

    Example inCorpus(int c) {
      return new Example(docId, x, y, weight, c);
    }
  }

  /** The corpus whose gold follows the guidelines (curated, live): the deployed judge is its model. */
  public static final int CURATED = 0;
  /** Publisher-tagged silver (Pensoft): its own conventions, e.g. names in citation lines left untagged. */
  public static final int PENSOFT = 1;
  static final int CORPORA = 2;

  /**
   * The examples with every feature twice: once shared, once for the example's corpus only (zero for the others), plus
   * one bias feature per corpus. A fit of these ("frustratingly easy" domain adaptation) learns what the corpora share
   * in the shared weights and a corpus's own conventions in its copy, which the L2 penalty keeps small unless the data
   * insist. Layout: shared features, corpus 0 copy, corpus 1 copy, ..., then the corpus biases.
   */
  static List<Example> augment(List<Example> ex, int corpora) {
    List<Example> out = new ArrayList<>(ex.size());
    for (Example e : ex) {
      int f = e.x().length;
      double[] x = new double[f * (1 + corpora) + corpora];
      System.arraycopy(e.x(), 0, x, 0, f);
      System.arraycopy(e.x(), 0, x, f * (1 + e.corpus()), f);
      x[f * (1 + corpora) + e.corpus()] = 1;
      out.add(new Example(e.docId(), x, e.y(), e.weight(), e.corpus()));
    }
    return out;
  }

  /** The judge of one corpus from a fit of {@link #augment}ed examples: shared plus that corpus's copy, its bias added. */
  static Model collapse(Model m, int features, int corpora, int corpus) {
    double[] w = new double[features];
    for (int k = 0; k < features; k++) w[k] = m.w()[k] + m.w()[features * (1 + corpus) + k];
    return new Model(m.bias() + m.w()[features * (1 + corpora) + corpus], w);
  }

  /** Fits with a shared and a per-corpus copy of every weight ({@link #augment}) and returns the judge of one corpus. */
  public static Model fitByCorpus(List<Example> ex, double lambda, int corpora, int corpus) {
    int f = ex.isEmpty() ? ThresholdJudge.FEATURES.size() : ex.get(0).x().length;
    return collapse(fit(augment(ex, corpora), lambda), f, corpora, corpus);
  }

  /**
   * The examples of several targets, reweighted so that every target weighs the same in total and all weights sum to the
   * number of examples (the penalty keeps its scale): 600 Pensoft articles then do not swamp 29 curated ones.
   */
  public static List<Example> balance(List<List<Example>> perTarget) {
    long nonEmpty = perTarget.stream().filter(l -> !l.isEmpty()).count();
    int total = perTarget.stream().mapToInt(List::size).sum();
    List<Example> out = new ArrayList<>(total);
    for (List<Example> l : perTarget) {
      double w = l.isEmpty() ? 0 : (double) total / nonEmpty / l.size();
      for (Example e : l) out.add(new Example(e.docId(), e.x(), e.y(), e.weight() * w, e.corpus()));
    }
    return out;
  }

  /**
   * The examples with every weight multiplied by {@code factor}. A factor of 1 returns the list itself, so that a fit
   * without {@code --weight} stays what it was.
   */
  public static List<Example> weighted(List<Example> ex, double factor) {
    if (factor == 1.0) return ex;
    List<Example> out = new ArrayList<>(ex.size());
    for (Example e : ex) out.add(new Example(e.docId(), e.x(), e.y(), e.weight() * factor, e.corpus()));
    return out;
  }

  /** The examples of every target weighted by its factor; no factors at all (empty) leave them all as they are. */
  static List<List<Example>> applyFactors(List<List<Example>> perTarget, List<Double> factors) {
    if (factors.isEmpty()) return perTarget;
    if (factors.size() != perTarget.size()) {
      throw new IllegalArgumentException(factors.size() + " factors for " + perTarget.size() + " targets");
    }
    List<List<Example>> out = new ArrayList<>(perTarget.size());
    for (int i = 0; i < perTarget.size(); i++) out.add(weighted(perTarget.get(i), factors.get(i)));
    return out;
  }

  /** A fitted judge: the bias and one weight per feature (in {@link ThresholdJudge#FEATURES} order). */
  public record Model(double bias, double[] w) {

    public Map<String, Double> weights() {
      Map<String, Double> m = new TreeMap<>();
      int i = 0;
      for (String f : ThresholdJudge.FEATURES) m.put(f, round(w[i++]));
      return m;
    }

    double z(double[] x) {
      double z = bias;
      for (int k = 0; k < w.length; k++) z += w[k] * x[k];
      return z;
    }
  }

  /** The trained judge with what chose it. */
  /**
   * @param heldOutF1 for every threshold tried, the held-out names F1 of the targets weighted by their documents
   * @param heldOutSe the standard error of the best of them; the threshold is the one nearest 0.5 within it
   *     ({@link #outOfFoldThreshold})
   */
  public record Result(Model model, double lambda, double threshold, JudgeTuner.Outcome outcome,
                       Map<Double, Double> cvLogLoss, int examples, int positives, Map<Double, Double> heldOutF1,
                       double heldOutSe) {

    /** The pipeline-defaults.json overrides that select this judge (bias, threshold, every weight), as JSON. */
    public String overridesJson() {
      Map<String, Object> o = new LinkedHashMap<>();
      o.put("judgeBias", round(model.bias()));
      o.put(JudgeTuner.THRESHOLD, threshold);
      o.put("judgeWeights", model.weights());
      return FinderJson.mapper().writeValueAsString(o);
    }
  }

  private JudgeTrainer() {}

  /** Trains on the targets (their judged candidates) and picks lambda by cross-validation and the threshold by F1. */
  public static Result train(PipelineConfig base, List<JudgeTuner.Target> targets) {
    return train(base, targets, false);
  }

  /** @param balanced every target weighs the same in the fit ({@link #balance}) */
  public static Result train(PipelineConfig base, List<JudgeTuner.Target> targets, boolean balanced) {
    return train(base, targets, balanced, false);
  }

  /**
   * @param balanced every target weighs the same in the fit ({@link #balance})
   * @param byCorpus the curated and the Pensoft targets get their own copy of every weight ({@link #fitByCorpus}); the
   *     result is the curated judge. A target is Pensoft when all its documents are.
   */
  public static Result train(PipelineConfig base, List<JudgeTuner.Target> targets, boolean balanced, boolean byCorpus) {
    return train(base, targets, balanced, byCorpus, List.of());
  }

  /**
   * @param factors one per target ({@code --weight}), or empty for none: the examples of a target weigh that many times as
   *     much ({@link #weighted}), in the fit and in every cross-validation fold; the reported counts of documents and
   *     the held-out F1 stay unweighted
   */
  public static Result train(PipelineConfig base, List<JudgeTuner.Target> targets, boolean balanced, boolean byCorpus,
                             List<Double> factors) {
    List<List<Example>> perTarget = new ArrayList<>();
    for (JudgeTuner.Target t : targets) {
      int corpus = !t.gold().isEmpty() && t.gold().stream().allMatch(g -> "pensoft".equals(g.corpus())) ? PENSOFT : CURATED;
      perTarget.add(examples(t).stream().map(e -> e.inCorpus(corpus)).toList());
    }
    perTarget = applyFactors(perTarget, factors);
    List<Example> ex = balanced ? balance(perTarget) : perTarget.stream().flatMap(List::stream).toList();
    if (ex.isEmpty()) throw new IllegalArgumentException("No judged candidates to train on");
    Fitter fitter = byCorpus ? (train, l) -> fitByCorpus(train, l, CORPORA, CURATED) : JudgeTrainer::fit;
    List<Example> cvExamples = byCorpus ? augment(ex, CORPORA) : ex;
    Map<Double, Double> cv = new LinkedHashMap<>();
    double bestLambda = LAMBDAS[0];
    double bestLoss = Double.POSITIVE_INFINITY;
    for (double lambda : LAMBDAS) {
      double loss = crossValidate(cvExamples, lambda);
      cv.put(lambda, loss);
      if (loss < bestLoss - 1e-12) {
        bestLoss = loss;
        bestLambda = lambda;
      }
    }
    Model m = keepUnseen(fitter.fit(ex, bestLambda), ex, base);
    HeldOut heldOut = outOfFoldThreshold(base, targets, ex, bestLambda, fitter);
    double bestT = heldOut.threshold();
    // the outcome of the final model on all training documents at that threshold, for the report
    PipelineConfig withBias = base.withOverrides("{\"judgeBias\":" + m.bias() + "}");
    JudgeTuner.Outcome best = new JudgeTuner(withBias, List.copyOf(ThresholdJudge.FEATURES), targets)
        .evaluate(new JudgeTuner.Setting(bestT, unrounded(m)));
    int pos = (int) ex.stream().filter(Example::y).count();
    return new Result(m, bestLambda, bestT, best, cv, ex.size(), pos, heldOut.meanF1(), heldOut.se());
  }

  /** The thresholds tried: 0.05 to 0.95 in steps of 0.05. */
  static final double[] THRESHOLDS = java.util.stream.IntStream.rangeClosed(1, 19).mapToDouble(i -> i / 20.0).toArray();

  /** The held-out curve: mean F1 by threshold, the standard error of its best point, and the threshold chosen. */
  record HeldOut(Map<Double, Double> meanF1, double se, double threshold) {}

  /** Bootstrap resamples of the held-out documents for the standard error. */
  static final int BOOTSTRAP = 1000;

  /**
   * The threshold chosen on held-out predictions: for each of {@value #FOLDS} folds of documents a model is fitted on
   * the other folds and every document of the fold is counted at every threshold with it. The counts give the mean F1
   * over the targets by threshold ({@link #meanF1}, targets weighted by their documents: on the training documents
   * themselves a small target, 29 curated documents, fits so well that it pulled the threshold to 0.2). Of the thresholds
   * within one standard error of the best ({@link #standardError}), the one nearest 0.5 wins ({@link #withinOneSe}).
   */
  /** Fits the deployed judge: plain, or by corpus. */
  interface Fitter {
    Model fit(List<Example> ex, double lambda);
  }

  static HeldOut outOfFoldThreshold(PipelineConfig base, List<JudgeTuner.Target> targets, List<Example> ex, double lambda,
                                    Fitter fitter) {
    Map<String, Integer> fold = new HashMap<>();
    for (Example e : ex) fold.computeIfAbsent(e.docId(), k -> fold.size() % FOLDS);
    // per target, per held-out document, its counts at every threshold
    List<List<org.catalogueoflife.garrulus.eval.score.Metrics[]>> perDoc = new ArrayList<>();
    for (int k = 0; k < targets.size(); k++) perDoc.add(new ArrayList<>());
    for (int f = 0; f < FOLDS; f++) {
      final int ff = f;
      List<Example> train = ex.stream().filter(e -> fold.get(e.docId()) != ff).toList();
      if (train.isEmpty()) continue;
      Model mf = keepUnseen(fitter.fit(train, lambda), train, base);
      List<JudgeTuner.Target> held = new ArrayList<>();
      List<Integer> owner = new ArrayList<>();
      for (int k = 0; k < targets.size(); k++) {
        JudgeTuner.Target t = targets.get(k);
        for (GoldDocument g : t.gold()) {
          if (foldOf(fold, foldKey(g.docId())) != ff) continue;
          Map<String, PipelineNameFinder.Prepared> prepared = new java.util.LinkedHashMap<>();
          if (t.prepared().containsKey(g.docId())) prepared.put(g.docId(), t.prepared().get(g.docId()));
          held.add(new JudgeTuner.Target(t.label(), List.of(g), prepared, t.opts()));
          owner.add(k);
        }
      }
      if (held.isEmpty()) continue;
      JudgeTuner tuner = new JudgeTuner(base.withOverrides("{\"judgeBias\":" + mf.bias() + "}"),
          List.copyOf(ThresholdJudge.FEATURES), held);
      org.catalogueoflife.garrulus.eval.score.Metrics[][] counts = new org.catalogueoflife.garrulus.eval.score.Metrics[held.size()][THRESHOLDS.length];
      for (int i = 0; i < THRESHOLDS.length; i++) {
        JudgeTuner.Outcome o = tuner.evaluate(new JudgeTuner.Setting(THRESHOLDS[i], unrounded(mf)));
        for (int h = 0; h < held.size(); h++) counts[h][i] = o.names().get(h);
      }
      for (int h = 0; h < held.size(); h++) perDoc.get(owner.get(h)).add(counts[h]);
    }
    int[] weights = targets.stream().mapToInt(t -> t.gold().size()).toArray();
    List<org.catalogueoflife.garrulus.eval.score.Metrics[]> sums = new ArrayList<>();
    for (int i = 0; i < THRESHOLDS.length; i++) {
      org.catalogueoflife.garrulus.eval.score.Metrics[] z = new org.catalogueoflife.garrulus.eval.score.Metrics[targets.size()];
      for (int k = 0; k < targets.size(); k++) {
        z[k] = org.catalogueoflife.garrulus.eval.score.Metrics.ZERO;
        for (org.catalogueoflife.garrulus.eval.score.Metrics[] d : perDoc.get(k)) z[k] = z[k].plus(d[i]);
      }
      sums.add(z);
    }
    Map<Double, Double> mean = meanF1(THRESHOLDS, sums, weights);
    double top = best(mean);
    int topIdx = 0;
    while (THRESHOLDS[topIdx] != top) topIdx++;
    double se = standardError(perDoc, weights, topIdx);
    return new HeldOut(mean, se, withinOneSe(mean, se));
  }

  /**
   * The standard error of the weighted mean F1 at one threshold: the documents of every target are resampled with
   * replacement {@value #BOOTSTRAP} times (seed 42) and the spread of the mean F1 is taken.
   *
   * @param perDoc per target, per document, its counts at every threshold
   * @param weights the weight of each target
   * @param threshold the index of the threshold
   */
  static double standardError(List<List<org.catalogueoflife.garrulus.eval.score.Metrics[]>> perDoc, int[] weights, int threshold) {
    java.util.Random rnd = new java.util.Random(42);
    double[] v = new double[BOOTSTRAP];
    for (int b = 0; b < BOOTSTRAP; b++) {
      double mean = 0;
      double total = 0;
      for (int k = 0; k < perDoc.size(); k++) {
        List<org.catalogueoflife.garrulus.eval.score.Metrics[]> docs = perDoc.get(k);
        if (docs.isEmpty()) continue;
        org.catalogueoflife.garrulus.eval.score.Metrics sum = org.catalogueoflife.garrulus.eval.score.Metrics.ZERO;
        for (int j = 0; j < docs.size(); j++) sum = sum.plus(docs.get(rnd.nextInt(docs.size()))[threshold]);
        mean += weights[k] * sum.f1();
        total += weights[k];
      }
      v[b] = total == 0 ? 0 : mean / total;
    }
    double min = java.util.Arrays.stream(v).min().orElse(0);
    double max = java.util.Arrays.stream(v).max().orElse(0);
    if (max == min) return 0;
    double avg = java.util.Arrays.stream(v).average().orElse(0);
    double ss = 0;
    for (double x : v) ss += (x - avg) * (x - avg);
    return Math.sqrt(ss / (BOOTSTRAP - 1));
  }

  /**
   * The threshold nearest 0.5 whose mean F1 lies within {@code se} of the best (the one-standard-error rule: on a flat
   * curve the logistic model's own cut, 0.5, unless another threshold is clearly better); of two equally near, the
   * better.
   */
  static double withinOneSe(Map<Double, Double> meanF1, double se) {
    double top = meanF1.values().stream().mapToDouble(Double::doubleValue).max().orElse(0);
    double bestT = Double.NaN;
    for (var e : meanF1.entrySet()) {
      double t = e.getKey();
      if (e.getValue() < top - se - 1e-12) continue;
      if (Double.isNaN(bestT) || Math.abs(t - 0.5) < Math.abs(bestT - 0.5) - 1e-12
          || Math.abs(Math.abs(t - 0.5) - Math.abs(bestT - 0.5)) <= 1e-12 && e.getValue() > meanF1.get(bestT)) {
        bestT = t;
      }
    }
    return Double.isNaN(bestT) ? 0.5 : bestT;
  }

  /** For every threshold, the mean names F1 over the targets, each weighted (see {@link #chooseThreshold}). */
  static Map<Double, Double> meanF1(double[] thresholds, List<org.catalogueoflife.garrulus.eval.score.Metrics[]> perThreshold,
                                    int[] weights) {
    Map<Double, Double> out = new LinkedHashMap<>();
    for (int i = 0; i < thresholds.length; i++) {
      double mean = 0;
      double total = 0;
      for (int k = 0; k < perThreshold.get(i).length; k++) {
        mean += weights[k] * perThreshold.get(i)[k].f1();
        total += weights[k];
      }
      out.put(thresholds[i], mean / Math.max(1e-12, total));
    }
    return out;
  }

  /** The threshold of the best mean F1; ties go to the threshold nearest 0.5. */
  static double best(Map<Double, Double> meanF1) {
    double bestT = 0.5;
    double best = Double.NEGATIVE_INFINITY;
    for (var e : meanF1.entrySet()) {
      double t = e.getKey();
      double mean = e.getValue();
      if (mean > best + 1e-12 || Math.abs(mean - best) <= 1e-12 && Math.abs(t - 0.5) < Math.abs(bestT - 0.5)) {
        best = mean;
        bestT = t;
      }
    }
    return bestT;
  }

  /**
   * The fold key of a training document: the article, whatever the target. Mode A, mode B and the abstract-only variant
   * ({@code #abs}) of one article share their fold, so that no held-out document has a variant in the training folds.
   */
  static String foldKey(String docId) {
    return docId.endsWith("#abs") ? docId.substring(0, docId.length() - 4) : docId;
  }

  /** The fold of a document; one without judged candidates gets one by its key, so that every document is counted once. */
  private static int foldOf(Map<String, Integer> fold, String key) {
    Integer f = fold.get(key);
    return f != null ? f : Math.floorMod(key.hashCode(), FOLDS);
  }

  /**
   * The threshold with the best mean names F1 over the targets, each target weighted by its number of documents, so every
   * training document counts the same (an equal weight let the 29 curated dev documents outvote 100 Pensoft ones); ties go
   * to the threshold nearest 0.5.
   *
   * @param perThreshold for each threshold, the names counts of every target
   * @param weights the weight of each target, its number of documents
   */
  static double chooseThreshold(double[] thresholds, List<org.catalogueoflife.garrulus.eval.score.Metrics[]> perThreshold,
                                int[] weights) {
    return best(meanF1(thresholds, perThreshold, weights));
  }


  /** The model with the base weight for every feature that is 0 on all examples (it was not learned). */
  static Model keepUnseen(Model m, List<Example> ex, PipelineConfig base) {
    double[] w = m.w().clone();
    int k = 0;
    for (String f : ThresholdJudge.FEATURES) {
      final int idx = k;
      if (ex.stream().allMatch(e -> e.x()[idx] == 0)) w[idx] = base.judgeWeights().getOrDefault(f, 0.0);
      k++;
    }
    return new Model(m.bias(), w);
  }

  /** The judged candidates of a target with their labels, counted as {@link JudgeTuner} counts them. */
  public static List<Example> examples(JudgeTuner.Target t) {
    List<Example> out = new ArrayList<>();
    boolean docLevel = t.opts().documentLevel();
    for (GoldDocument g : t.gold()) {
      PipelineNameFinder.Prepared p = t.prepared().get(g.docId());
      if (p == null) continue;
      Map<String, Block> goldBlocks = blocks(g.document());
      Map<String, Block> predBlocks = blocks(p.document());
      Set<String> spans = new HashSet<>();
      Set<String> names = new HashSet<>();
      for (GoldName n : g.names()) {
        Block b = goldBlocks.get(n.blockId());
        if (b != null && t.opts().excludedBlocks().contains(b.type())) continue;
        spans.add(n.blockId() + ":" + n.start() + ":" + n.end());
        names.add(JudgeTuner.norm(n.scoredName()));
      }
      for (PipelineNameFinder.PreparedCandidate c : p.candidates()) {
        if (c.certain()) continue;
        Block b = predBlocks.get(c.blockId());
        if (b != null && t.opts().excludedBlocks().contains(b.type())) continue;
        boolean y = docLevel ? names.contains(JudgeTuner.norm(c.name()))
            : spans.contains(c.blockId() + ":" + c.start() + ":" + c.end());
        out.add(new Example(foldKey(g.docId()), vector(c), y));
      }
    }
    return out;
  }

  static double[] vector(PipelineNameFinder.PreparedCandidate c) {
    Map<String, Double> v = ThresholdJudge.vector(c.features());
    double[] x = new double[ThresholdJudge.FEATURES.size()];
    int i = 0;
    for (String f : ThresholdJudge.FEATURES) x[i++] = v.get(f);
    return x;
  }

  /** Mean held-out log loss over {@value #FOLDS} folds of documents (assigned in order of first appearance). */
  static double crossValidate(List<Example> ex, double lambda) {
    Map<String, Integer> fold = new HashMap<>();
    for (Example e : ex) fold.computeIfAbsent(e.docId(), k -> fold.size() % FOLDS);
    double loss = 0;
    double n = 0;
    for (int f = 0; f < FOLDS; f++) {
      List<Example> train = new ArrayList<>();
      List<Example> test = new ArrayList<>();
      for (Example e : ex) (fold.get(e.docId()) == f ? test : train).add(e);
      if (train.isEmpty() || test.isEmpty()) continue;
      Model m = fit(train, lambda);
      for (Example e : test) {
        double p = sigmoid(m.z(e.x()));
        p = Math.min(1 - 1e-12, Math.max(1e-12, p));
        loss -= e.weight() * (e.y() ? Math.log(p) : Math.log(1 - p));
        n += e.weight();
      }
    }
    return n == 0 ? Double.POSITIVE_INFINITY : loss / n;
  }

  /** Penalised logistic regression by Newton's method; the bias (index 0) is not penalised. */
  public static Model fit(List<Example> ex, double lambda) {
    int d = (ex.isEmpty() ? ThresholdJudge.FEATURES.size() : ex.get(0).x().length) + 1;
    double[] beta = new double[d];
    for (int step = 0; step < MAX_STEPS; step++) {
      double[] grad = new double[d];
      double[][] hess = new double[d][d];
      for (Example e : ex) {
        double z = beta[0];
        for (int k = 1; k < d; k++) z += beta[k] * e.x()[k - 1];
        double p = sigmoid(z);
        double r = e.weight() * ((e.y() ? 1 : 0) - p);
        double s = e.weight() * p * (1 - p);
        for (int a = 0; a < d; a++) {
          double xa = a == 0 ? 1 : e.x()[a - 1];
          if (xa == 0) continue;
          grad[a] += r * xa;
          for (int b = a; b < d; b++) {
            double xb = b == 0 ? 1 : e.x()[b - 1];
            if (xb != 0) hess[a][b] += s * xa * xb;
          }
        }
      }
      for (int a = 0; a < d; a++) {
        for (int b = 0; b < a; b++) hess[a][b] = hess[b][a];
        if (a > 0) {
          grad[a] -= lambda * beta[a];
          hess[a][a] += lambda;
        }
        hess[a][a] += 1e-9; // a feature that never fires leaves a zero row
      }
      double[] delta = solve(hess, grad);
      double max = 0;
      for (int a = 0; a < d; a++) {
        beta[a] += delta[a];
        max = Math.max(max, Math.abs(delta[a]));
      }
      if (max < 1e-8) break;
    }
    double[] w = new double[d - 1];
    System.arraycopy(beta, 1, w, 0, d - 1);
    return new Model(beta[0], w);
  }

  /** Solves {@code a x = b} by Gaussian elimination with partial pivoting (a is copied). */
  static double[] solve(double[][] a0, double[] b0) {
    int n = b0.length;
    double[][] a = new double[n][];
    for (int i = 0; i < n; i++) a[i] = a0[i].clone();
    double[] b = b0.clone();
    for (int c = 0; c < n; c++) {
      int piv = c;
      for (int r = c + 1; r < n; r++) if (Math.abs(a[r][c]) > Math.abs(a[piv][c])) piv = r;
      double[] t = a[c];
      a[c] = a[piv];
      a[piv] = t;
      double tb = b[c];
      b[c] = b[piv];
      b[piv] = tb;
      if (a[c][c] == 0) continue;
      for (int r = c + 1; r < n; r++) {
        double f = a[r][c] / a[c][c];
        if (f == 0) continue;
        for (int k = c; k < n; k++) a[r][k] -= f * a[c][k];
        b[r] -= f * b[c];
      }
    }
    double[] x = new double[n];
    for (int r = n - 1; r >= 0; r--) {
      double s = b[r];
      for (int k = r + 1; k < n; k++) s -= a[r][k] * x[k];
      x[r] = a[r][r] == 0 ? 0 : s / a[r][r];
    }
    return x;
  }

  private static Map<String, Double> unrounded(Model m) {
    Map<String, Double> out = new HashMap<>();
    int i = 0;
    for (String f : ThresholdJudge.FEATURES) out.put(f, m.w()[i++]);
    return out;
  }

  static double sigmoid(double z) {
    return 1 / (1 + Math.exp(-z));
  }

  static double round(double v) {
    return Double.parseDouble(String.format(Locale.ROOT, "%.3f", v));
  }

  private static Map<String, Block> blocks(Document d) {
    Map<String, Block> m = new HashMap<>();
    for (Block b : d.blocks()) m.put(b.id(), b);
    return m;
  }
}

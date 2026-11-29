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
 *   <li><b>Threshold:</b> swept from 0.05 to 0.95 in steps of 0.05 on the full fit, for the best mean names F1 over the
 *   targets ({@link JudgeTuner}); ties go to the threshold nearest 0.5.</li>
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

  /** One judged candidate: its document (for folds), features in {@link ThresholdJudge#FEATURES} order, and label. */
  public record Example(String docId, double[] x, boolean y) {}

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
  public record Result(Model model, double lambda, double threshold, JudgeTuner.Outcome outcome,
                       Map<Double, Double> cvLogLoss, int examples, int positives) {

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
    List<Example> ex = new ArrayList<>();
    for (JudgeTuner.Target t : targets) ex.addAll(examples(t));
    if (ex.isEmpty()) throw new IllegalArgumentException("No judged candidates to train on");
    Map<Double, Double> cv = new LinkedHashMap<>();
    double bestLambda = LAMBDAS[0];
    double bestLoss = Double.POSITIVE_INFINITY;
    for (double lambda : LAMBDAS) {
      double loss = crossValidate(ex, lambda);
      cv.put(lambda, loss);
      if (loss < bestLoss - 1e-12) {
        bestLoss = loss;
        bestLambda = lambda;
      }
    }
    Model m = keepUnseen(fit(ex, bestLambda), ex, base);
    // score the thresholds with the tuner's fast counts: every weight tuned, the trained bias as its fixed part
    PipelineConfig withBias = base.withOverrides("{\"judgeBias\":" + m.bias() + "}");
    JudgeTuner tuner = new JudgeTuner(withBias, List.copyOf(ThresholdJudge.FEATURES), targets);
    JudgeTuner.Outcome best = null;
    double bestT = 0.5;
    for (int i = 1; i <= 19; i++) {
      double t = i / 20.0;
      JudgeTuner.Outcome o = tuner.evaluate(new JudgeTuner.Setting(t, unrounded(m)));
      boolean better = best == null || o.objective() > best.objective() + 1e-12
          || (Math.abs(o.objective() - best.objective()) <= 1e-12 && Math.abs(t - 0.5) < Math.abs(bestT - 0.5));
      if (better) {
        best = o;
        bestT = t;
      }
    }
    int pos = (int) ex.stream().filter(Example::y).count();
    return new Result(m, bestLambda, bestT, best, cv, ex.size(), pos);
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
        names.add(JudgeTuner.norm(n.fullName() != null ? n.fullName() : n.text()));
      }
      for (PipelineNameFinder.PreparedCandidate c : p.candidates()) {
        if (c.certain()) continue;
        Block b = predBlocks.get(c.blockId());
        if (b != null && t.opts().excludedBlocks().contains(b.type())) continue;
        boolean y = docLevel ? names.contains(JudgeTuner.norm(c.name()))
            : spans.contains(c.blockId() + ":" + c.start() + ":" + c.end());
        out.add(new Example(t.label() + "/" + g.docId(), vector(c), y));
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
    int n = 0;
    for (int f = 0; f < FOLDS; f++) {
      List<Example> train = new ArrayList<>();
      List<Example> test = new ArrayList<>();
      for (Example e : ex) (fold.get(e.docId()) == f ? test : train).add(e);
      if (train.isEmpty() || test.isEmpty()) continue;
      Model m = fit(train, lambda);
      for (Example e : test) {
        double p = sigmoid(m.z(e.x()));
        p = Math.min(1 - 1e-12, Math.max(1e-12, p));
        loss -= e.y() ? Math.log(p) : Math.log(1 - p);
        n++;
      }
    }
    return n == 0 ? Double.POSITIVE_INFINITY : loss / n;
  }

  /** Penalised logistic regression by Newton's method; the bias (index 0) is not penalised. */
  public static Model fit(List<Example> ex, double lambda) {
    int d = ThresholdJudge.FEATURES.size() + 1;
    double[] beta = new double[d];
    for (int step = 0; step < MAX_STEPS; step++) {
      double[] grad = new double[d];
      double[][] hess = new double[d][d];
      for (Example e : ex) {
        double z = beta[0];
        for (int k = 1; k < d; k++) z += beta[k] * e.x()[k - 1];
        double p = sigmoid(z);
        double r = (e.y() ? 1 : 0) - p;
        double s = p * (1 - p);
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

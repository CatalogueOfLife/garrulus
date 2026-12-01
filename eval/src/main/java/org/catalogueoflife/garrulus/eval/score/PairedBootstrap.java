package org.catalogueoflife.garrulus.eval.score;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.SplittableRandom;
import java.util.TreeSet;

/**
 * Paired bootstrap over documents for the difference in names F1 between two runs on the same documents: the documents
 * both runs scored are resampled with replacement, the micro F1 of each run is computed from the summed counts of the
 * sample, and the 2.5th and 97.5th percentiles of the difference (new minus base) form the 95% interval. Deterministic
 * for a given seed.
 */
public final class PairedBootstrap {
  private PairedBootstrap() {}

  /**
   * @param documents the number of documents both runs scored
   * @param observed newF1 - baseF1 on all of them
   * @param low the 2.5th percentile of the resampled differences
   * @param high the 97.5th percentile of the resampled differences
   */
  public record Difference(int documents, double baseF1, double newF1, double observed, double low, double high) {
    /** "worse" if the whole interval is below 0, "better" if it is above, else "no significant difference". */
    public String verdict() {
      return high < 0 ? "worse" : low > 0 ? "better" : "no significant difference";
    }
  }

  /** @throws IllegalArgumentException if the runs share no document or iterations is not positive */
  public static Difference f1(Map<String, Metrics> base, Map<String, Metrics> candidate, int iterations, long seed) {
    if (iterations <= 0) throw new IllegalArgumentException("iterations must be positive: " + iterations);
    List<String> ids = new ArrayList<>(new TreeSet<>(base.keySet()));
    ids.retainAll(candidate.keySet());
    if (ids.isEmpty()) throw new IllegalArgumentException("The two runs share no document");
    int n = ids.size();
    Metrics[] a = new Metrics[n];
    Metrics[] b = new Metrics[n];
    for (int i = 0; i < n; i++) {
      a[i] = base.get(ids.get(i));
      b[i] = candidate.get(ids.get(i));
    }
    double baseF1 = sum(a, null).f1();
    double newF1 = sum(b, null).f1();
    SplittableRandom rnd = new SplittableRandom(seed);
    double[] diffs = new double[iterations];
    int[] pick = new int[n];
    for (int it = 0; it < iterations; it++) {
      for (int i = 0; i < n; i++) pick[i] = rnd.nextInt(n);
      diffs[it] = sum(b, pick).f1() - sum(a, pick).f1();
    }
    Arrays.sort(diffs);
    return new Difference(n, baseF1, newF1, newF1 - baseF1, percentile(diffs, 0.025), percentile(diffs, 0.975));
  }

  private static Metrics sum(Metrics[] m, int[] pick) {
    int tp = 0;
    int fp = 0;
    int fn = 0;
    for (int i = 0; i < m.length; i++) {
      Metrics x = m[pick == null ? i : pick[i]];
      tp += x.tp();
      fp += x.fp();
      fn += x.fn();
    }
    return new Metrics(tp, fp, fn);
  }

  /** Nearest-rank percentile of sorted values. */
  private static double percentile(double[] sorted, double p) {
    int k = (int) Math.ceil(p * sorted.length) - 1;
    return sorted[Math.max(0, Math.min(sorted.length - 1, k))];
  }
}

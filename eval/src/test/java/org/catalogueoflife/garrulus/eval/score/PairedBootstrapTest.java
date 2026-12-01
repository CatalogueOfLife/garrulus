package org.catalogueoflife.garrulus.eval.score;

import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PairedBootstrapTest {
  private static Map<String, Metrics> docs(int n, int tp, int fp, int fn) {
    Map<String, Metrics> m = new LinkedHashMap<>();
    for (int i = 0; i < n; i++) m.put("d" + i, new Metrics(tp + i % 3, fp, fn + i % 2));
    return m;
  }

  @Test
  void identicalRunsDifferByZero() {
    Map<String, Metrics> m = docs(40, 5, 1, 1);
    var d = PairedBootstrap.f1(m, m, 2000, 1);
    assertThat(d.documents()).isEqualTo(40);
    assertThat(d.observed()).isZero();
    assertThat(d.low()).isZero();
    assertThat(d.high()).isZero();
    assertThat(d.baseF1()).isEqualTo(d.newF1());
  }

  @Test
  void betterOnEveryDocumentIsSignificant() {
    Map<String, Metrics> base = docs(50, 5, 1, 2);
    Map<String, Metrics> better = new LinkedHashMap<>();
    base.forEach((k, v) -> better.put(k, new Metrics(v.tp() + 1, v.fp(), v.fn() - 1)));
    var d = PairedBootstrap.f1(base, better, 2000, 1);
    assertThat(d.observed()).isPositive();
    assertThat(d.low()).isPositive();
    assertThat(d.high()).isGreaterThanOrEqualTo(d.observed());
  }

  @Test
  void sameSeedSameInterval() {
    Map<String, Metrics> base = docs(30, 4, 2, 2);
    Map<String, Metrics> other = docs(30, 5, 3, 1);
    assertThat(PairedBootstrap.f1(base, other, 2000, 7)).isEqualTo(PairedBootstrap.f1(base, other, 2000, 7));
  }

  @Test
  void onlyCommonDocumentsCount() {
    Map<String, Metrics> base = docs(10, 4, 2, 2);
    Map<String, Metrics> other = new LinkedHashMap<>(base);
    other.remove("d0");
    other.put("x", new Metrics(100, 0, 0));
    assertThat(PairedBootstrap.f1(base, other, 500, 1).documents()).isEqualTo(9);
  }

  @Test
  void noCommonDocumentsIsAnError() {
    assertThatThrownBy(() -> PairedBootstrap.f1(Map.of("a", new Metrics(1, 0, 0)), Map.of("b", new Metrics(1, 0, 0)), 100, 1))
        .isInstanceOf(IllegalArgumentException.class);
  }
}

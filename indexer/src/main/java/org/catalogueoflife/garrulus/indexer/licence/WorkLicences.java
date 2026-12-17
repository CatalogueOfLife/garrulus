package org.catalogueoflife.garrulus.indexer.licence;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.catalogueoflife.garrulus.indexer.content.LicencePolicy;
import org.catalogueoflife.garrulus.store.licence.WorkLicence;
import org.catalogueoflife.garrulus.store.work.Layer;
import org.jspecify.annotations.Nullable;

/**
 * A work's licence computed from the raw licence values its layers gave ({@code work_licence}), as the merge arrives at
 * it: each layer's licence is {@link LicencePolicy#layerLicence} of its values, and the best access rank
 * ({@link Layer#accessRank}) with a licence wins, the latest {@code seen} among equal ranks (the later record merged
 * last). The layer that gave the work's current licence ({@code accessLayer}) and has no values (harvested before they
 * were kept, or a layer that keeps none) takes part with that licence; a current licence of no known layer is kept
 * when no value gives a licence. Neither fallback keeps a licence a changed value gave ({@code replaced}).
 */
public final class WorkLicences {

  private WorkLicences() {
  }

  private record Candidate(Layer layer, @Nullable String licence, Instant seen) {
  }

  /** The layers' values in their order, by layer (unknown layer names are left out). */
  public static Map<Layer, List<String>> byLayer(List<WorkLicence> rows) {
    Map<Layer, List<WorkLicence>> grouped = new LinkedHashMap<>();
    for (WorkLicence r : rows) {
      Layer l = layer(r.layer());
      if (l != null) grouped.computeIfAbsent(l, k -> new ArrayList<>()).add(r);
    }
    Map<Layer, List<String>> out = new LinkedHashMap<>();
    grouped.forEach((l, rs) -> out.put(l, rs.stream().sorted(Comparator.comparingInt(WorkLicence::ord))
        .map(WorkLicence::value).toList()));
    return out;
  }

  public static @Nullable String recompute(List<WorkLicence> rows, @Nullable String currentLicence,
      @Nullable String accessLayer) {
    return recompute(rows, currentLicence, accessLayer, null);
  }

  /**
   * As {@link #recompute(List, String, String)}, when a value of the work changed its reading from {@code replaced}: a
   * current licence equal to that reading came from the value, not from a layer without values, so it is not kept by
   * the fallbacks (the access layer's licence, the licence of no known layer).
   */
  public static @Nullable String recompute(List<WorkLicence> rows, @Nullable String currentLicence,
      @Nullable String accessLayer, @Nullable String replaced) {
    boolean fallback = currentLicence != null && !currentLicence.equals(replaced);
    Map<Layer, Instant> seen = new LinkedHashMap<>();
    for (WorkLicence r : rows) {
      Layer l = layer(r.layer());
      if (l != null) seen.merge(l, r.seen(), (a, b) -> a.isAfter(b) ? a : b);
    }
    List<Candidate> candidates = new ArrayList<>();
    byLayer(rows).forEach((l, values) -> candidates.add(new Candidate(l, LicencePolicy.layerLicence(l, values),
        seen.get(l))));
    Layer access = layer(accessLayer);
    if (access != null && fallback && !seen.containsKey(access)) {
      candidates.add(new Candidate(access, currentLicence, Instant.MIN));
    }
    String best = candidates.stream()
        .filter(c -> c.licence() != null)
        .min(Comparator.comparingInt((Candidate c) -> c.layer().accessRank())
            .thenComparing(Candidate::seen, Comparator.reverseOrder()))
        .map(Candidate::licence)
        .orElse(null);
    // a licence no recorded layer gave (no access layer) is kept when no value gives one: not dropped on a guess
    return best == null && access == null && fallback ? currentLicence : best;
  }

  private static @Nullable Layer layer(@Nullable String name) {
    if (name == null) return null;
    try {
      return Layer.valueOf(name);
    } catch (IllegalArgumentException e) {
      return null;
    }
  }
}

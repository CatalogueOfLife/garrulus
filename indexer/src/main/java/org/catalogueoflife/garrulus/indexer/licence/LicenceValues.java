package org.catalogueoflife.garrulus.indexer.licence;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import org.catalogueoflife.garrulus.indexer.content.LicencePolicy;
import org.catalogueoflife.garrulus.store.licence.LicenceValueMapper;
import org.catalogueoflife.garrulus.store.licence.WorkLicenceMapper;
import org.catalogueoflife.garrulus.store.work.Layer;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Component;

/**
 * Keeps the raw licence values a layer gave a work ({@code work_licence}), so that the work's licence can be computed
 * again when the reading of a value changes. Values are trimmed, whitespace collapsed and cut to 300 characters
 * ({@link LicenceMisses}'s rule); copyright statements and {@code info:eu-repo} access rights are left out unless the
 * layer reads them as a licence (they would fill the table with one value per article and name no licence).
 */
@Component
public class LicenceValues {

  private final LicenceValueMapper values;
  private final WorkLicenceMapper workLicences;

  public LicenceValues(LicenceValueMapper values, WorkLicenceMapper workLicences) {
    this.values = values;
    this.workLicences = workLicences;
  }

  /** The value as stored: trimmed, whitespace collapsed, at most 300 characters; null when blank. */
  public static @Nullable String clean(@Nullable String raw) {
    if (raw == null) return null;
    String v = raw.strip().replaceAll("\\s+", " ");
    if (v.isEmpty()) return null;
    int max = LicenceMisses.MAX_LENGTH;
    return v.codePointCount(0, v.length()) <= max ? v : v.substring(0, v.offsetByCodePoints(0, max));
  }

  /** The values worth keeping, cleaned, in order, each once. */
  public static List<String> kept(Layer layer, List<String> raw) {
    Set<String> out = new LinkedHashSet<>();
    for (String r : raw) {
      String v = clean(r);
      if (v == null) continue;
      String asMiss = LicenceMisses.clean(v);
      boolean noLicence = asMiss == null || LicenceMisses.COPYRIGHT.equals(asMiss);
      if (noLicence && LicencePolicy.layerLicence(layer, List.of(v)) == null) continue;
      out.add(v);
    }
    return new ArrayList<>(out);
  }

  /**
   * Records the layer's values for the work, replacing what the layer gave before (nothing is written when they are
   * the same). An empty list of a layer that gave values before clears them.
   */
  public void record(long workId, Layer layer, List<String> raw, Instant seen) {
    List<Integer> ids = new ArrayList<>();
    for (String v : kept(layer, raw)) {
      ids.add(values.idForRead(v, LicencePolicy.interpret(v), LicencePolicy.mappedPage(v), seen));
    }
    workLicences.replace(workId, layer.name(), ids, seen);
  }
}

package org.catalogueoflife.garrulus.indexer.licence;

import java.util.Set;
import java.util.stream.Collectors;

/** What {@link LicenceMisses} holds, as "origin value example" lines, for tests of other packages; drains it. */
public final class LicenceMissesAccess {

  private LicenceMissesAccess() {
  }

  public static Set<String> drainValues() {
    return LicenceMisses.drain().entrySet().stream()
        .map(e -> e.getKey().origin() + " " + e.getKey().value() + " " + e.getValue().getValue())
        .collect(Collectors.toSet());
  }
}

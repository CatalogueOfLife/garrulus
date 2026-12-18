package org.catalogueoflife.garrulus.indexer.collection;

import java.util.Locale;
import org.jspecify.annotations.Nullable;
import crawlercommons.domains.EffectiveTldFinder;

/** The registrable domain of a journal's website host, from the public suffix list bundled with crawler-commons. */
public final class Domains {

  private Domains() {}

  /**
   * The public suffix plus one label ({@code link.springer.com} gives {@code springer.com}, {@code www.bbc.co.uk} gives
   * {@code bbc.co.uk}), lower case; null for a null or blank host, an IP address or a host whose suffix is not on the
   * list.
   */
  public static @Nullable String of(@Nullable String host) {
    if (host == null || host.isBlank()) return null;
    String h = host.strip().toLowerCase(Locale.ROOT);
    String d = EffectiveTldFinder.getAssignedDomain(h, true, false);
    return d == null || d.isEmpty() ? null : d.toLowerCase(Locale.ROOT);
  }
}

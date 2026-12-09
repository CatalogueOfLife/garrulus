package org.catalogueoflife.garrulus.store.source;

import java.net.URI;
import java.util.Locale;
import org.jspecify.annotations.Nullable;

/** The host of a homepage as journals are compared by it: lower case, a leading {@code www.} ignored. */
public final class HomepageHost {

  private HomepageHost() {}

  /** Null for anything that is not an absolute URL with a host. */
  public static @Nullable String of(@Nullable String url) {
    if (url == null) return null;
    try {
      String h = new URI(url.strip()).getHost();
      if (h == null || h.isBlank()) return null;
      h = h.toLowerCase(Locale.ROOT);
      return h.startsWith("www.") && h.length() > 4 ? h.substring(4) : h;
    } catch (Exception e) {
      return null;
    }
  }
}

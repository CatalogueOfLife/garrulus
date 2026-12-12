package org.catalogueoflife.garrulus.indexer.link.source;

import java.util.Collection;
import java.util.Objects;
import java.util.regex.Pattern;
import org.catalogueoflife.garrulus.indexer.source.SourceSeeder;
import org.jspecify.annotations.Nullable;

/** Wikidata's "official website" (P856) of a journal as a homepage. */
public final class WikidataSites {

  private static final Pattern ENCODED_QUERY = Pattern.compile("%3[Ff]");

  private WikidataSites() {
  }

  /**
   * The value as a homepage, or null for anything but an http(s) URL with a host. A query written percent-encoded
   * ({@code publikation_series.php%3Fid%3D2}, as some items carry it) is decoded when the URL has no other query.
   */
  public static @Nullable String clean(@Nullable String raw) {
    if (raw == null) return null;
    String u = raw.strip();
    if (u.indexOf('?') < 0 && ENCODED_QUERY.matcher(u).find()) {
      u = u.replaceAll("%3[Ff]", "?").replaceAll("%3[Dd]", "=").replace("%26", "&");
    }
    return SourceSeeder.homepage(u);
  }

  /** Of several values the smallest usable one, so a repeat chooses the same; null when none is usable. */
  public static @Nullable String pick(Collection<String> values) {
    return values.stream().map(WikidataSites::clean).filter(Objects::nonNull).sorted().findFirst().orElse(null);
  }
}

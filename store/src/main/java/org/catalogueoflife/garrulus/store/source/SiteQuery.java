package org.catalogueoflife.garrulus.store.source;

import java.util.Locale;
import org.jspecify.annotations.Nullable;

/**
 * A search term that names a web address: the admin journal search finds the journals whose homepage or route URL it
 * names. {@code host} is lower case without a leading {@code www.}; {@code prefix} is host and path, lower case, with
 * no scheme, {@code www.}, query, fragment or trailing slash (the same normalisation as the SQL
 * {@code regexp_replace(lower(rtrim(x, '/')), '^https?://(www\.)?', '')}); {@code root} means the address has no path.
 */
public record SiteQuery(String host, String prefix, boolean root) {

  /** A term with {@code http://} or {@code https://}, or one bare token with a dot and no white space; else null. */
  public static @Nullable SiteQuery of(@Nullable String q) {
    if (q == null) return null;
    String s = q.strip();
    if (s.isEmpty()) return null;
    String lower = s.toLowerCase(Locale.ROOT);
    boolean scheme = lower.startsWith("http://") || lower.startsWith("https://");
    if (scheme) {
      lower = lower.substring(lower.indexOf("://") + 3);
    } else if (!lower.contains(".") || lower.codePoints().anyMatch(Character::isWhitespace)) {
      return null;
    }
    int cut = lower.length();
    for (char c : new char[] {'?', '#'}) {
      int i = lower.indexOf(c);
      if (i >= 0 && i < cut) cut = i;
    }
    lower = lower.substring(0, cut);
    if (lower.startsWith("www.")) lower = lower.substring(4);
    lower = lower.replaceAll("/+$", "");
    if (lower.isEmpty() || lower.startsWith("/")) return null;
    int slash = lower.indexOf('/');
    String host = slash < 0 ? lower : lower.substring(0, slash);
    if (host.isEmpty() || (!scheme && !host.contains("."))) return null;
    return new SiteQuery(host, lower, slash < 0);
  }
}

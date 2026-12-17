package org.catalogueoflife.garrulus.store.licence;

import java.util.Locale;
import java.util.regex.Pattern;
import org.jspecify.annotations.Nullable;

/** The licence codes and the key of a licence page, shared by the indexer's parser and web's admin endpoints. */
public final class LicenceKeys {

  private static final Pattern CODE = Pattern.compile("cc-by(?:-(?:nc|nd|sa))*|cc0|public-domain|ogl|boai");

  private LicenceKeys() {
  }

  /** True for a code Garrulus gives a licence: {@code cc-by…}, {@code cc0}, {@code public-domain}, {@code ogl}, {@code boai}. */
  public static boolean isCode(@Nullable String code) {
    return code != null && CODE.matcher(code).matches();
  }

  /**
   * A page URL as {@code licence_page} keys it: lower case, without scheme, query, fragment and trailing slashes (the
   * expression V34 deletes {@code licence_unmapped} rows by).
   */
  public static String pageKey(String url) {
    String u = url.strip().toLowerCase(Locale.ROOT).replaceFirst("^[a-z]+://", "");
    int cut = u.length();
    for (char c : new char[] {'?', '#'}) {
      int i = u.indexOf(c);
      if (i >= 0 && i < cut) cut = i;
    }
    u = u.substring(0, cut);
    while (u.endsWith("/")) u = u.substring(0, u.length() - 1);
    return u;
  }
}

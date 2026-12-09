package org.catalogueoflife.garrulus.store.ident;

import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.jspecify.annotations.Nullable;

/** The normal form of an article's web page, the value of the {@code URL} identifier. */
public final class WebUrls {

  private static final Pattern URL = Pattern.compile("^(https?)://([^/?#]*)([^?#]*)(?:\\?([^#]*))?(?:#.*)?$",
      Pattern.CASE_INSENSITIVE | Pattern.DOTALL);
  private static final Pattern HOST_PORT = Pattern.compile("^(\\[[0-9A-Fa-f:.]+\\]|[^:\\[\\]]+)(?::(\\d+))?$");

  private WebUrls() {
  }

  /**
   * The http(s) URL in its normal form, or null for anything else (another scheme, no host, whitespace inside).
   * Lower-case scheme and host (an IDN host is only lower-cased), the default port, user info and fragment dropped, the
   * trailing slash of a path dropped (a bare host keeps {@code /}), the query parameters {@code utm_*}, {@code af},
   * {@code rss} and {@code source}/{@code ref} with the value {@code rss} dropped, the others kept in their order. Percent
   * encoding is left as it is.
   */
  public static @Nullable String normalise(@Nullable String raw) {
    if (raw == null) {
      return null;
    }
    String s = raw.strip();
    if (s.isEmpty() || s.codePoints().anyMatch(Character::isWhitespace)) {
      return null;
    }
    Matcher m = URL.matcher(s);
    if (!m.matches()) {
      return null;
    }
    String scheme = m.group(1).toLowerCase(Locale.ROOT);
    String authority = m.group(2);
    authority = authority.substring(authority.lastIndexOf('@') + 1);
    Matcher hp = HOST_PORT.matcher(authority);
    if (!hp.matches()) {
      return null;
    }
    String host = hp.group(1).toLowerCase(Locale.ROOT);
    String port = hp.group(2);
    if (port != null) {
      int n = port.length() > 5 ? -1 : Integer.parseInt(port);
      if (n < 0 || n > 65535) {
        return null;
      }
      if (n == ("https".equals(scheme) ? 443 : 80)) {
        port = null;
      }
    }
    String path = m.group(3);
    int end = path.length();
    while (end > 0 && path.charAt(end - 1) == '/') {
      end--;
    }
    path = end == 0 ? "/" : path.substring(0, end);
    StringBuilder out = new StringBuilder(scheme).append("://").append(host);
    if (port != null) {
      out.append(':').append(port);
    }
    out.append(path);
    String query = query(m.group(4));
    if (!query.isEmpty()) {
      out.append('?').append(query);
    }
    return out.toString();
  }

  private static String query(@Nullable String q) {
    if (q == null) {
      return "";
    }
    StringBuilder out = new StringBuilder();
    for (String p : q.split("&")) {
      if (p.isEmpty() || tracking(p)) {
        continue;
      }
      if (!out.isEmpty()) {
        out.append('&');
      }
      out.append(p);
    }
    return out.toString();
  }

  private static boolean tracking(String param) {
    int eq = param.indexOf('=');
    String name = (eq < 0 ? param : param.substring(0, eq)).toLowerCase(Locale.ROOT);
    String value = eq < 0 ? "" : param.substring(eq + 1);
    return name.startsWith("utm_") || name.equals("af") || name.equals("rss")
        || (name.equals("source") || name.equals("ref")) && value.equalsIgnoreCase("rss");
  }
}

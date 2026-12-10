package org.catalogueoflife.garrulus.indexer.layer.html.kit;

import java.net.URI;
import java.net.URISyntaxException;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import org.jsoup.nodes.Element;
import org.jspecify.annotations.Nullable;

/**
 * Link URLs as sites write them. jsoup's {@code absUrl} keeps a space, a bracket and the like as they are, which
 * {@link URI} refuses: every adapter makes its link URLs here. The characters a URI may not hold are percent-encoded
 * after the authority (a space, {@code " < > [ \ ] ^ ` { | }}, controls, other space characters and a {@code %} that
 * starts no escape); an escape already there is kept. A link that is still no URL, or no http(s) URL where one is
 * asked for, is null: the adapter then treats its entry as unparsed.
 */
public final class Links {

  private static final String ILLEGAL = " \"<>[\\]^`{|}";
  private static final char[] HEX = "0123456789ABCDEF".toCharArray();

  private Links() {}

  /** The absolute http(s) URL of an element's link attribute, resolved against its page; null when unusable. */
  public static @Nullable URI absolute(@Nullable Element e, String attribute) {
    if (e == null || !e.hasAttr(attribute) || e.attr(attribute).isBlank()) return null;
    return web(url(e.absUrl(attribute)));
  }

  /** {@code ref} resolved against {@code base}, as an http(s) URL; null when unusable. */
  public static @Nullable URI resolve(URI base, @Nullable String ref) {
    URI r = url(ref);
    if (r == null) return null;
    try {
      return web(base.resolve(r));
    } catch (IllegalArgumentException e) {
      return null;
    }
  }

  /**
   * The link's path and query on {@code base}, whatever host the link names (a test's site, a site that links its own
   * old host); a relative path is resolved against {@code base}. Null when the link has no path or is unusable.
   */
  public static @Nullable URI onBase(URI base, @Nullable String href) {
    URI h = url(href);
    if (h == null) return null;
    String path = h.getRawPath();
    if (path == null || path.isEmpty()) return null;
    return resolve(base, h.getRawQuery() == null ? path : path + "?" + h.getRawQuery());
  }

  /** A URI reference (absolute or relative) with what a URI may not hold encoded; null when it is still none. */
  public static @Nullable URI url(@Nullable String s) {
    if (s == null || s.isBlank()) return null;
    try {
      return new URI(encode(s.strip()));
    } catch (URISyntaxException e) {
      return null;
    }
  }

  private static @Nullable URI web(@Nullable URI u) {
    if (u == null || u.getScheme() == null || u.getHost() == null) return null;
    String scheme = u.getScheme().toLowerCase(Locale.ROOT);
    return scheme.equals("http") || scheme.equals("https") ? u : null;
  }

  private static String encode(String s) {
    int from = 0;
    int scheme = s.indexOf("://");
    if (scheme > 0) { // the authority stays as it is (an IPv6 host has brackets)
      from = s.length();
      for (char c : new char[] {'/', '?', '#'}) {
        int i = s.indexOf(c, scheme + 3);
        if (i >= 0 && i < from) from = i;
      }
    }
    StringBuilder sb = new StringBuilder(s.length() + 16).append(s, 0, from);
    for (int i = from; i < s.length(); ) {
      int cp = s.codePointAt(i);
      if (cp == '%') {
        boolean escape = i + 2 < s.length() && hex(s.charAt(i + 1)) && hex(s.charAt(i + 2));
        sb.append(escape ? "%" : "%25");
      } else if (ILLEGAL.indexOf(cp) >= 0 || Character.isISOControl(cp) || Character.isSpaceChar(cp)) {
        for (byte b : new String(Character.toChars(cp)).getBytes(StandardCharsets.UTF_8)) {
          sb.append('%').append(HEX[(b >> 4) & 0xF]).append(HEX[b & 0xF]);
        }
      } else {
        sb.appendCodePoint(cp);
      }
      i += Character.charCount(cp);
    }
    return sb.toString();
  }

  private static boolean hex(char c) {
    return (c >= '0' && c <= '9') || (c >= 'a' && c <= 'f') || (c >= 'A' && c <= 'F');
  }
}

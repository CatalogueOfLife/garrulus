package org.catalogueoflife.garrulus.indexer.licence;

import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;
import org.catalogueoflife.garrulus.store.blob.BlobStore;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.jsoup.select.Elements;
import org.jsoup.select.Selector;
import org.jspecify.annotations.Nullable;

/**
 * The policy text of a journal's licence page, without the site around it, so that a redesign of the site does not
 * read as a change of the policy. The rules, first that gives text wins:
 *
 * <ol>
 *   <li>a CSS selector given (the admin's, for a page the other rules read wrong): the text of what it selects;</li>
 *   <li>the URL's fragment names an element ({@code id} or {@code name}): a container's text, or a heading's section
 *       (old Elpub pages: {@code <div id="openAccessPolicy">});</li>
 *   <li>a heading that names the policy ("open access", "открытого доступа", "свободного доступа", "licence",
 *       "лицензия"): its section (the newer Elpub template has only an {@code <h3>});</li>
 *   <li>the main content: {@code [role=main] .page} (OJS static pages), {@code main}, {@code article},
 *       {@code [role=main]};</li>
 *   <li>else nothing: the page shows no policy.</li>
 * </ol>
 * A heading's section is the heading and its following siblings up to the next heading of the same or a higher level.
 * The text is NFC, whitespace collapsed and trimmed; its hash is its SHA-256 (hex).
 */
public final class PolicyExtractor {

  /** The policy text and its hash. */
  public record Extract(String text, String hash) {
  }

  private static final Pattern WHITESPACE = Pattern.compile("\\s+", Pattern.UNICODE_CHARACTER_CLASS);
  private static final Pattern POLICY_WORDS = Pattern.compile(
      "open access|открытого доступа|свободного доступа|licen[cs]e|лицензи",
      Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
  private static final String HEADINGS = "h1, h2, h3, h4, h5, h6";
  private static final List<String> MAIN = List.of("[role=main] .page", "main", "article", "[role=main]");

  private PolicyExtractor() {
  }

  /**
   * The policy text of the page, or null when none of the rules finds any.
   *
   * @throws IllegalArgumentException for a selector that is not CSS
   */
  public static @Nullable Extract extract(String html, String url, @Nullable String selector) {
    Document doc = Jsoup.parse(html, url);
    String text;
    if (selector != null && !selector.isBlank()) {
      Elements picked;
      try {
        picked = doc.select(selector);
      } catch (Selector.SelectorParseException e) {
        throw new IllegalArgumentException("Not a CSS selector: " + selector, e);
      }
      List<String> parts = new ArrayList<>();
      for (Element el : picked) parts.add(el.text());
      text = String.join(" ", parts);
    } else {
      text = byFragment(doc, url);
      if (text == null) text = byHeading(doc);
      if (text == null) text = byMain(doc);
    }
    if (text == null) return null;
    String norm = normalise(text);
    return norm.isEmpty() ? null : new Extract(norm, BlobStore.sha256(norm));
  }

  /** NFC, whitespace (also no-break spaces) collapsed to one space, trimmed. */
  public static String normalise(String text) {
    return WHITESPACE.matcher(Normalizer.normalize(text, Normalizer.Form.NFC)).replaceAll(" ").strip();
  }

  private static @Nullable String byFragment(Document doc, String url) {
    int hash = url.indexOf('#');
    if (hash < 0 || hash == url.length() - 1) return null;
    String fragment = url.substring(hash + 1);
    try {
      fragment = URLDecoder.decode(fragment, StandardCharsets.UTF_8);
    } catch (IllegalArgumentException e) {
      // keep it as it is
    }
    Element el = doc.getElementById(fragment);
    if (el == null) {
      for (Element named : doc.getElementsByAttribute("name")) {
        if (fragment.equals(named.attr("name"))) {
          el = named;
          break;
        }
      }
    }
    if (el == null) return null;
    String text = level(el) > 0 ? section(el) : el.text();
    return text.isBlank() ? null : text;
  }

  private static @Nullable String byHeading(Document doc) {
    for (Element h : doc.select(HEADINGS)) {
      if (POLICY_WORDS.matcher(h.text()).find()) {
        String text = section(h);
        if (!text.isBlank()) return text;
      }
    }
    return null;
  }

  private static @Nullable String byMain(Document doc) {
    for (String css : MAIN) {
      Element el = doc.selectFirst(css);
      if (el != null && !el.text().isBlank()) return el.text();
    }
    return null;
  }

  /** The heading and its following siblings up to the next heading of the same or a higher level. */
  private static String section(Element heading) {
    int level = level(heading);
    StringBuilder sb = new StringBuilder(heading.text());
    for (Element s = heading.nextElementSibling(); s != null; s = s.nextElementSibling()) {
      int l = level(s);
      if (l > 0 && l <= level) break;
      if (l == 0 && containsHeadingUpTo(s, level)) break;
      sb.append(' ').append(s.text());
    }
    return sb.toString();
  }

  private static boolean containsHeadingUpTo(Element el, int level) {
    for (Element h : el.select(HEADINGS)) {
      if (level(h) <= level) return true;
    }
    return false;
  }

  /** 1 to 6 for a heading, else 0. */
  private static int level(Element el) {
    String tag = el.normalName();
    return tag.length() == 2 && tag.charAt(0) == 'h' && tag.charAt(1) >= '1' && tag.charAt(1) <= '6'
        ? tag.charAt(1) - '0' : 0;
  }
}

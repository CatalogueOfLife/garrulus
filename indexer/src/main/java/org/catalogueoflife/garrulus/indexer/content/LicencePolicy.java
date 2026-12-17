package org.catalogueoflife.garrulus.indexer.content;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.catalogueoflife.garrulus.store.licence.LicenceKeys;
import org.catalogueoflife.garrulus.store.work.Layer;
import org.jspecify.annotations.Nullable;

/**
 * Decides which licences allow us to keep full text. Licences are compared in normalised form: the Creative Commons
 * codes, {@code cc0}, {@code public-domain}, {@code ogl}, the UK Open Government Licence (any version), and
 * {@code boai}, a journal's open access policy in the words of the Budapest Open Access Initiative, which grants reuse
 * without naming a licence (only from the licence pages admins mapped, {@code licence_page}, as last loaded by
 * {@code LicencePages}).
 */
public class LicencePolicy {

  private static final Pattern CC = Pattern.compile("(?:^|-)cc-(by(?:-(?:nc|nd|sa))*)(?:-\\d.*)?(?:-[a-z]{2,3})?$");
  /**
   * A CC licence URL; also the forms publishers deposit by mistake: "licences", "bync" without hyphens, a doubled
   * "cc-" ({@code licenses/cc-by-nc/4.0/}).
   */
  private static final Pattern CC_URL = Pattern.compile(
      "creativecommons\\.org/licen[cs]es/(?:cc-)?(by(?:-?(?:nc|nd|sa))*)(?=[/?#.]|$)");

  /** CC0's pages, which publishers deposit as the licence URL: {@code share-your-work/public-domain/cc0/}, {@code public-domain/cc0/}. */
  private static final Pattern CC0_PAGE = Pattern.compile("creativecommons\\.org/(?:share-your-work/)?public-domain/cc0");

  /** An SPDX licence page, {@code spdx.org/licenses/CC-BY-4.0.html} (or {@code .json}, or no suffix): its id. */
  private static final Pattern SPDX_URL =
      Pattern.compile("spdx\\.org/licenses/([a-z0-9][a-z0-9.+-]*?)(?:\\.html|\\.json)?(?=[/?#]|$)");

  private final Set<String> open;

  public LicencePolicy(Set<String> open) {
    this.open = Set.copyOf(open.stream().map(LicencePolicy::normalise).toList());
  }

  /** The normalised codes counted open. */
  public Set<String> openCodes() {
    return open;
  }

  public boolean isOpen(@Nullable String licence) {
    return licence != null && open.contains(normalise(licence));
  }

  /**
   * The licence the full text is given under: the fetch licence when it and the work's are both open; else the work's
   * when it has one that is not open; else the fetch licence when that is not open; else none (an open fetch licence
   * of a work without one: closed).
   */
  public @Nullable String governing(@Nullable String fetch, @Nullable String work) {
    boolean fetchOpen = isOpen(fetch);
    if (fetchOpen && isOpen(work)) return fetch;
    if (work != null && !isOpen(work)) return work;
    return fetchOpen ? null : fetch;
  }

  /** A licence page as the snapshot holds it: its code, and whether its mapping is suspended (then it maps to nothing). */
  public record PageState(String code, boolean suspended) {}

  /** The licence pages by page key ({@link #pageKey}); replaced as a whole by {@link #setPages}. */
  private static volatile Map<String, PageState> pages = Map.of();

  /** Replaces the snapshot of licence pages (the indexer's {@code LicencePages}; tests). */
  public static void setPages(Map<String, PageState> snapshot) {
    pages = Map.copyOf(snapshot);
  }

  /** The UK Open Government Licence: its SPDX ids (OGL-UK-3.0), "OGL v3.0", "UK OGL", the name with a version. */
  private static final Pattern OGL = Pattern.compile("(?:uk[\\s_-]*)?ogl(?:[\\s_-]*uk)?(?:[\\s_-]*v?\\d(?:\\.\\d)?)?"
      + "|(?:the\\s+)?open\\s+government\\s+licen[cs]e(?:\\s+for\\s+public\\s+sector\\s+information)?"
      + "(?:\\s*\\(ogl\\))?(?:\\s+v(?:ersion)?\\s*\\d(?:\\.\\d)?)?");

  /**
   * True for a code {@link #normalise} gives a licence it knows: {@code cc-by…}, {@code cc0}, {@code public-domain},
   * {@code ogl}, {@code boai}.
   */
  public static boolean isCode(@Nullable String normalised) {
    return LicenceKeys.isCode(normalised);
  }

  /**
   * {@code http://creativecommons.org/licenses/by/4.0/}, {@code CC BY 4.0} and {@code cc-by-4.0} become
   * {@code cc-by}; {@code .../by-nc/...} becomes {@code cc-by-nc}; CC0 and public domain forms become {@code cc0} and
   * {@code public-domain}; an SPDX licence page counts as its id. Anything else is returned lower-cased and trimmed.
   */
  public static String normalise(String licence) {
    String s = licence.trim().toLowerCase(Locale.ROOT);
    Matcher spdx = SPDX_URL.matcher(s);
    if (spdx.find()) s = spdx.group(1);
    if (s.contains("nationalarchives.gov.uk/doc/open-government-licen") || OGL.matcher(s).matches()) return "ogl";
    if (s.contains("creativecommons.org/publicdomain/zero") || s.matches("cc[\\s_-]*0.*") || s.contains("cc-zero")
        || CC0_PAGE.matcher(s).find()) {
      return "cc0";
    }
    if (s.contains("creativecommons.org/publicdomain/mark") || s.matches("public[\\s_-]*domain|pdm|cc[\\s_-]*pdm.*")) {
      return "public-domain";
    }
    Matcher u = CC_URL.matcher(s);
    if (u.find()) return "cc-" + hyphenated(u.group(1));
    String d = s.replaceAll("[\\s_]+", "-");
    Matcher m = CC.matcher(d);
    if (m.find()) return "cc-" + m.group(1);
    return s;
  }

  /**
   * The code of a licence URL: a Creative Commons one, the UK Open Government Licence, an SPDX licence page of one of
   * them, or a licence page an admin mapped (not while it is suspended); null for any other URL (a publisher's terms
   * page), so that no other page is read as a licence.
   */
  public static @Nullable String urlCode(@Nullable String url) {
    if (url == null) return null;
    String u = url.strip().toLowerCase(Locale.ROOT);
    if (!u.contains("creativecommons.org/") && !u.contains("nationalarchives.gov.uk/doc/open-government-licen")
        && !SPDX_URL.matcher(u).find()) {
      PageState p = pages.get(pageKey(u));
      return p == null || p.suspended() ? null : p.code();
    }
    String code = normalise(u);
    return isCode(code) ? code : null;
  }

  /** {@code bync} and {@code by-nc} as {@code by-nc}: "by" and then the two-letter terms, each after a hyphen. */
  private static String hyphenated(String terms) {
    String flat = terms.replace("-", "");
    StringBuilder sb = new StringBuilder("by");
    for (int i = 2; i + 2 <= flat.length(); i += 2) sb.append('-').append(flat, i, i + 2);
    return sb.toString();
  }

  /** True when the URL is a licence page whose mapping is suspended (its works count as closed meanwhile). */
  public static boolean suspendedPage(@Nullable String url) {
    if (url == null || url.isBlank()) return false;
    PageState p = pages.get(pageKey(url));
    return p != null && p.suspended();
  }

  /**
   * The code of one raw licence value, as every layer reads it: a URL through {@link #urlCode}, anything else through
   * {@link #normalise} when that gives a code; null when it maps to nothing.
   */
  public static @Nullable String interpret(@Nullable String value) {
    if (value == null || value.isBlank()) return null;
    String v = value.strip();
    if (v.regionMatches(true, 0, "http://", 0, 7) || v.regionMatches(true, 0, "https://", 0, 8)) return urlCode(v);
    String code = normalise(v);
    return isCode(code) ? code : null;
  }

  /** A Creative Commons licence named by its code alone: "CC BY 4.0", "CC-BY-NC-SA 3.0 Unported", "CC0 1.0". */
  private static final Pattern CC_TEXT = Pattern.compile(
      "^cc[ -]?(0|by(?:[ -](?:nc|nd|sa))*)(?:[ -]v?\\d\\.\\d)?(?: (?:international|unported))?$");
  /** A Creative Commons licence named in words: "Creative Commons Attribution-NonCommercial 4.0 International". */
  private static final Pattern CC_WORDS = Pattern.compile(
      "^(?:creative commons )?attribution((?:[\\s,-]+(?:non-?commercial|no-?derivatives?|no-?derivs|share-?alike))*)"
          + "(?:\\s+v?\\d\\.\\d)?(?:\\s+(?:international|unported|generic|licen[cs]e|public))*$");

  /**
   * A layer's licence from its raw values in the layer's order: the first that the layer's reading maps to a code.
   * OpenAlex gives one value, already a code or OpenAlex's own word ({@code other-oa}, {@code publisher-specific-oa}),
   * and keeps it lower-cased either way. The OAI layer reads a {@code dc:rights} value that only names a licence
   * ({@link #oaiRights}), a feed also a licence named in words ({@link #feedRights}); every other layer
   * {@link #interpret}s.
   */
  public static @Nullable String layerLicence(Layer layer, List<String> values) {
    if (layer == Layer.OPENALEX) {
      return values.stream().filter(v -> v != null && !v.isBlank()).findFirst().map(LicencePolicy::normalise)
          .orElse(null);
    }
    for (String v : values) {
      String code = switch (layer) {
        case OAI -> oaiRights(v);
        case FEED -> feedRights(v);
        default -> interpret(v);
      };
      if (code != null) return code;
    }
    return null;
  }

  /**
   * The code of a {@code dc:rights} value as the OAI layer reads it: a licence URL ({@link #urlCode}) or a licence named
   * by its code alone ("CC BY 4.0" gives {@code cc-by}, "CC0 1.0" {@code cc0}, "Open Government Licence v3.0"
   * {@code ogl}); null for anything else ("Copyright CC BY 4.0").
   */
  public static @Nullable String oaiRights(@Nullable String value) {
    if (value == null) return null;
    String v = value.strip();
    if (v.toLowerCase(Locale.ROOT).startsWith("http")) return urlCode(v);
    if ("ogl".equals(normalise(v.replaceAll("\\s+", " ")))) return "ogl";
    Matcher m = CC_TEXT.matcher(v.toLowerCase(Locale.ROOT).replaceAll("\\s+", " "));
    if (!m.matches()) return null;
    return m.group(1).equals("0") ? "cc0" : "cc-" + m.group(1).replace(' ', '-');
  }

  /**
   * The code of a feed's rights value: a licence URL, any form {@link #normalise} reads, or a Creative Commons licence
   * named in words ("Creative Commons Attribution-NonCommercial-NoDerivatives 4.0 International License").
   */
  public static @Nullable String feedRights(@Nullable String value) {
    if (value == null) return null;
    String v = value.strip().replaceAll("\\s+", " ");
    if (v.isEmpty()) return null;
    if (v.regionMatches(true, 0, "http", 0, 4)) return urlCode(v);
    String code = normalise(v);
    if (isCode(code)) return code;
    String words = v.toLowerCase(Locale.ROOT).replaceAll("\\s*\\([^)]*\\)", "").strip();
    Matcher m = CC_WORDS.matcher(words);
    if (!m.matches()) return null;
    String terms = m.group(1);
    StringBuilder sb = new StringBuilder("cc-by");
    if (terms.contains("noncommercial") || terms.contains("non-commercial")) sb.append("-nc");
    if (terms.contains("noderiv") || terms.contains("no-deriv")) sb.append("-nd");
    if (terms.contains("sharealike") || terms.contains("share-alike")) sb.append("-sa");
    return sb.toString();
  }

  /** The page key of a URL value whose page is mapped (in the snapshot, suspended or not); else null. */
  public static @Nullable String mappedPage(@Nullable String value) {
    if (value == null || !value.strip().regionMatches(true, 0, "http", 0, 4)) return null;
    String key = pageKey(value);
    return pages.containsKey(key) ? key : null;
  }

  /** A page URL as {@code licence_page} keys it: no scheme, query or fragment, lower case, no trailing slash. */
  public static String pageKey(String url) {
    return LicenceKeys.pageKey(url);
  }
}

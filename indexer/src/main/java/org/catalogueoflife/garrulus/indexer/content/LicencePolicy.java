package org.catalogueoflife.garrulus.indexer.content;

import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.jspecify.annotations.Nullable;

/**
 * Decides which licences allow us to keep full text. Licences are compared in normalised form: the Creative Commons
 * codes, {@code cc0}, {@code public-domain} and {@code ogl}, the UK Open Government Licence (any version).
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

  private final Set<String> open;

  public LicencePolicy(Set<String> open) {
    this.open = Set.copyOf(open.stream().map(LicencePolicy::normalise).toList());
  }

  public boolean isOpen(@Nullable String licence) {
    return licence != null && open.contains(normalise(licence));
  }

  private static final Pattern CODE = Pattern.compile("cc-by(?:-(?:nc|nd|sa))*|cc0|public-domain|ogl");
  /** The UK Open Government Licence: its SPDX ids (OGL-UK-3.0), "OGL v3.0", "UK OGL", the name with a version. */
  private static final Pattern OGL = Pattern.compile("(?:uk[\\s_-]*)?ogl(?:[\\s_-]*uk)?(?:[\\s_-]*v?\\d(?:\\.\\d)?)?"
      + "|(?:the\\s+)?open\\s+government\\s+licen[cs]e(?:\\s+for\\s+public\\s+sector\\s+information)?"
      + "(?:\\s*\\(ogl\\))?(?:\\s+v(?:ersion)?\\s*\\d(?:\\.\\d)?)?");

  /**
   * True for a code {@link #normalise} gives a licence it knows: {@code cc-by…}, {@code cc0}, {@code public-domain},
   * {@code ogl}.
   */
  public static boolean isCode(@Nullable String normalised) {
    return normalised != null && CODE.matcher(normalised).matches();
  }

  /**
   * {@code http://creativecommons.org/licenses/by/4.0/}, {@code CC BY 4.0} and {@code cc-by-4.0} become
   * {@code cc-by}; {@code .../by-nc/...} becomes {@code cc-by-nc}; CC0 and public domain forms become {@code cc0} and
   * {@code public-domain}. Anything else is returned lower-cased and trimmed.
   */
  public static String normalise(String licence) {
    String s = licence.trim().toLowerCase(Locale.ROOT);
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
   * The code of a licence URL: a Creative Commons one or the UK Open Government Licence; null for any other URL (a
   * publisher's terms page), so that no other page is read as a licence.
   */
  public static @Nullable String urlCode(@Nullable String url) {
    if (url == null) return null;
    String u = url.strip().toLowerCase(Locale.ROOT);
    if (!u.contains("creativecommons.org/") && !u.contains("nationalarchives.gov.uk/doc/open-government-licen")) {
      return null;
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
}

package org.catalogueoflife.garrulus.indexer.layer.feed;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.catalogueoflife.garrulus.indexer.layer.magtech.MagtechAbstracts;
import org.catalogueoflife.garrulus.store.work.TitleText;
import org.jspecify.annotations.Nullable;

/**
 * Turns the text of a feed item into the JATS abstract the finder reads, or into nothing. Feeds put more than the
 * abstract into the description: a citation header (Pensoft: {@code ZooKeys 1299: 193-206}, {@code DOI:},
 * {@code Authors:}; MDPI: the bold title, {@code doi: …}, the author list), a volume stub (Taylor &amp; Francis, Wiley:
 * {@code Volume 24, Issue 2, July-December 2026}), link lists ({@code HTML | XML | PDF}) and a heading "Abstract".
 * Those paragraphs are dropped, a leading {@code Abstract:} is removed, and what is left is an abstract only when it
 * is not the title, has at least {@value #MIN_LETTERS} letters and does not end in an ellipsis (a teaser); a stub or
 * teaser is never stored as an abstract.
 */
public final class FeedAbstracts {

  /** Fewer letters than this is no abstract (a stub, a teaser line). */
  public static final int MIN_LETTERS = 100;

  /** Block boundaries: the text between two of them is one paragraph. */
  private static final Pattern BOUNDARY = Pattern.compile(
      "(?i)<\\s{0,5}/?\\s{0,5}(?:p|div|br|h[1-6]|li|ul|ol|table|tr|td|th|blockquote|section|article|figure|dl|dt|dd)\\b[^<>]*>");
  /** Anchors that only name a link target ({@code PDF}, {@code HTML}, {@code Download the article}). */
  private static final Pattern LINK_ANCHOR = Pattern.compile(
      "(?is)<a\\b[^<>]*>\\s{0,20}(?:PDF|HTML|XML|EPUB|Full[ -]?text|DOI|Download[^<]{0,40}|View[^<]{0,40})\\s{0,20}</a>");
  private static final Pattern LEADING_LABEL = Pattern.compile(
      "(?is)^(\\s*(?:<[^/<>][^<>]*>\\s*)*)Abstract\\s*:\\s*(?:</[a-z0-9]+>\\s*)*");

  /** A description cut off with an ellipsis ("…", "...", "[…]", "[...]") is a teaser, not an abstract. */
  private static final Pattern TEASER_END = Pattern.compile("(?:\u2026|\\.\\.\\.)\\s?\\]?$");
  private static final Pattern LABELLED = Pattern.compile("(?i)^(?:doi|authors?|keywords?)\\s*:");
  private static final Pattern DOI_LINE = Pattern.compile("(?i)^.{0,80}\\bdoi:?\\s*10\\.\\d{4,9}/\\S+$");
  /** {@code ZooKeys 1299: 193-206}, {@code Journal 12(3): e45}. */
  private static final Pattern JOURNAL_CITATION = Pattern.compile(
      "^\\S[^:]{0,100}?\\s\\d{1,4}(?:\\s*\\(\\d+[-\\w]*\\))?\\s*:\\s*[A-Za-z]{0,2}\\d+(?:\\s*[-–]\\s*[A-Za-z]{0,2}\\d+)?\\.?$");
  private static final Pattern VOLUME_STUB = Pattern.compile(
      "(?i)^(?:.{0,120}?,\\s*)?Volume\\s+\\d+(?:\\s*,\\s*(?:Issue|No\\.?|Number)\\b.*|\\s*[,.]?\\s*)$");
  private static final Pattern LINK_LIST = Pattern.compile(
      "(?i)^(?:(?:html|xml|pdf|epub|abstract|full[ -]?text|download(?: the)?(?: full)?(?: article| paper| text)?"
          + "(?: \\(?pdf\\)?)?|read (?:more|online)|view(?: article| online)?)(?:\\s*[|,/·•-]\\s*|\\s+|$))+$");
  private static final Pattern ABSTRACT_HEADING = Pattern.compile("(?i)^abstract\\s*:?$");
  /** Citation lines are short; longer text is never tested against the line patterns. */
  private static final int MAX_LINE = 300;

  private FeedAbstracts() {}

  /**
   * @param html the item's description or content as given (HTML or plain text)
   * @param title the cleaned title of the item, to drop paragraphs that repeat it
   * @return the JATS paragraphs (italics kept), or null when nothing but citation lines, links and a short text is left
   */
  public static @Nullable String toJats(@Nullable String html, @Nullable String title) {
    if (html == null || html.isBlank()) return null;
    String titleKey = title == null ? "" : key(title);
    String cleaned = LINK_ANCHOR.matcher(html).replaceAll("");
    List<String> kept = new ArrayList<>();
    StringBuilder text = new StringBuilder();
    int pos = 0;
    Matcher m = BOUNDARY.matcher(cleaned);
    while (true) {
      boolean found = m.find();
      String fragment = cleaned.substring(pos, found ? m.start() : cleaned.length());
      pos = found ? m.end() : cleaned.length();
      String keep = keep(fragment, titleKey);
      if (keep != null) {
        kept.add(keep);
        text.append(TitleText.clean(keep)).append(' ');
      }
      if (!found) break;
    }
    if (kept.isEmpty() || letters(text) < MIN_LETTERS) return null;
    if (sameAsTitle(key(text.toString()), titleKey)) return null;
    if (TEASER_END.matcher(text.toString().stripTrailing()).find()) return null; // a teaser cut off with an ellipsis
    StringBuilder in = new StringBuilder();
    for (String k : kept) in.append("<p>").append(k).append("</p>");
    String jats = MagtechAbstracts.toJats(in.toString());
    return jats.isBlank() ? null : jats;
  }

  /** The fragment without a leading {@code Abstract:} label, or null when it is a line to drop. */
  private static @Nullable String keep(String fragment, String titleKey) {
    String f = fragment.strip();
    String t = TitleText.clean(f);
    if (t == null || letters(t) == 0) return null;
    if (LABELLED.matcher(t).find()) return null; // an author list may be long
    if (t.length() <= MAX_LINE && (DOI_LINE.matcher(t).matches() || JOURNAL_CITATION.matcher(t).matches()
        || VOLUME_STUB.matcher(t).matches() || LINK_LIST.matcher(t).matches() || ABSTRACT_HEADING.matcher(t).matches())) {
      return null;
    }
    if (sameAsTitle(key(t), titleKey)) return null;
    String unlabelled = LEADING_LABEL.matcher(f).replaceFirst("$1").strip();
    return TitleText.clean(unlabelled) == null ? null : unlabelled;
  }

  /** The text is the title, or the title behind a short citation prefix ("Diversity, Vol. 18, Pages 777: …"). */
  private static boolean sameAsTitle(String textKey, String titleKey) {
    if (titleKey.length() < 20) return !titleKey.isEmpty() && textKey.equals(titleKey);
    return textKey.equals(titleKey) || (textKey.endsWith(titleKey) && textKey.length() <= titleKey.length() + 80);
  }

  /** Lower-case letters and digits only. */
  private static String key(String s) {
    StringBuilder sb = new StringBuilder(s.length());
    s.toLowerCase(Locale.ROOT).codePoints().filter(Character::isLetterOrDigit).forEach(sb::appendCodePoint);
    return sb.toString();
  }

  private static int letters(CharSequence s) {
    int n = 0;
    for (int i = 0; i < s.length(); i++) if (Character.isLetter(s.charAt(i))) n++;
    return n;
  }
}

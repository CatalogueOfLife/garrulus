package org.catalogueoflife.garrulus.indexer.layer.html;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import org.catalogueoflife.garrulus.indexer.layer.html.kit.PartialDate;
import org.catalogueoflife.garrulus.store.ident.IdScheme;
import org.catalogueoflife.garrulus.store.ident.Identifier;
import org.catalogueoflife.garrulus.store.ident.WebUrls;
import org.jspecify.annotations.Nullable;

/**
 * One article of an issue page as the site gives it. {@code abstractHtml} keeps italics. An entry is identified by its
 * {@link #key()}; {@link #hash()} tells a later visit whether the site changed it. {@code identifiers} are the site's
 * own ids of the article (ZOBODAT's article id, say), stored with the work beside its DOI and URL.
 */
public record Entry(String title, List<String> authors, @Nullable String volume, @Nullable String issue,
    @Nullable String pages, @Nullable PartialDate date, @Nullable String abstractHtml, @Nullable String doi,
    @Nullable URI articleUrl, @Nullable URI pdfUrl, @Nullable String language, List<Identifier> identifiers) {

  public Entry {
    authors = authors == null ? List.of() : List.copyOf(authors);
    identifiers = identifiers == null ? List.of() : identifiers.stream().filter(java.util.Objects::nonNull).toList();
  }

  /** An entry without site identifiers. */
  public Entry(String title, List<String> authors, @Nullable String volume, @Nullable String issue,
      @Nullable String pages, @Nullable PartialDate date, @Nullable String abstractHtml, @Nullable String doi,
      @Nullable URI articleUrl, @Nullable URI pdfUrl, @Nullable String language) {
    this(title, authors, volume, issue, pages, date, abstractHtml, doi, articleUrl, pdfUrl, language, List.of());
  }

  /**
   * The normalised DOI, else the value of the first of the site's identifiers, else the normalised article URL, else
   * the normalised PDF URL, else {@code v<volume>p<first page>a<first author>} (the first page is the part of
   * {@code pages} before a dash); null when none of them exists, and then the entry cannot be stored or found again.
   */
  public @Nullable String key() {
    Identifier d = IdScheme.id(IdScheme.DOI, doi);
    if (d != null) return d.value();
    if (!identifiers.isEmpty()) return identifiers.getFirst().value();
    String u = WebUrls.normalise(articleUrl == null ? null : articleUrl.toString());
    if (u != null) return u;
    u = WebUrls.normalise(pdfUrl == null ? null : pdfUrl.toString());
    if (u != null) return u;
    String first = firstPage();
    String author = authors.isEmpty() ? null : authors.get(0).strip();
    if (volume == null || volume.isBlank() || first == null || author == null || author.isEmpty()) return null;
    return "v" + volume.strip() + "p" + first + "a" + author;
  }

  private @Nullable String firstPage() {
    if (pages == null) return null;
    String p = pages.strip();
    int dash = 0;
    while (dash < p.length() && p.charAt(dash) != '-' && p.charAt(dash) != '–') dash++;
    p = p.substring(0, dash).strip();
    return p.isEmpty() ? null : p;
  }

  /** The SHA-256 of all fields, in hex. */
  public String hash() {
    StringBuilder sb = new StringBuilder();
    add(sb, title);
    for (String a : authors) add(sb, a);
    add(sb, "|");
    add(sb, volume);
    add(sb, issue);
    add(sb, pages);
    add(sb, date == null ? null : date.year() + "-" + date.month() + "-" + date.day());
    add(sb, abstractHtml);
    add(sb, doi);
    add(sb, articleUrl == null ? null : articleUrl.toString());
    add(sb, pdfUrl == null ? null : pdfUrl.toString());
    add(sb, language);
    for (Identifier i : identifiers) add(sb, i.scheme() + ":" + i.value());
    try {
      return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(sb.toString().getBytes(StandardCharsets.UTF_8)));
    } catch (NoSuchAlgorithmException e) {
      throw new IllegalStateException(e);
    }
  }

  /** A field and its end; a missing value differs from an empty one. */
  private static void add(StringBuilder sb, @Nullable String s) {
    sb.append(s == null ? "\u0000" : s).append('\u0001');
  }
}

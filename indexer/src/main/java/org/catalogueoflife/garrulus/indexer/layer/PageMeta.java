package org.catalogueoflife.garrulus.indexer.layer;

import java.time.LocalDate;
import java.util.List;
import org.jspecify.annotations.Nullable;

/**
 * What the meta tags of an article's web page say ({@link ArticlePages}). Everything is optional; a page without
 * metadata, or one that is not HTML, gives {@link #EMPTY}.
 *
 * @param doi normalised DOI ({@code citation_doi}, else a DOI in {@code dc.identifier} / {@code prism.doi})
 * @param date publication date; a month alone is day 1, a year alone is too vague (null)
 * @param publicationDate the part of {@code date} that is the article's own: {@code citation_publication_date} or
 *     {@code citation_date}, never the online, Dublin Core or PRISM date (null when the page has neither)
 * @param language {@code citation_language} only: what the page says, no evidence by itself
 * @param titleLanguage {@code xml:lang} of a {@code citation_title} that is not English: the language the article is
 *     written in
 * @param originalTitle that tag's title text
 * @param abstractHtml the abstract meta content, entity-decoded but otherwise as the page has it (may hold markup)
 * @param pdfUrl {@code citation_pdf_url}, absolute
 * @param authors {@code citation_author} (else {@code dc.creator}), in page order
 * @param issns normalised, valid ISSNs of the journal, in page order
 * @param journalTitle {@code citation_journal_title}, else {@code og:site_name}
 * @param tdmReserved the page carries {@code <meta name="tdm-reservation" content="1">}
 */
public record PageMeta(@Nullable String doi, @Nullable LocalDate date, @Nullable LocalDate publicationDate,
    @Nullable String language,
    @Nullable String titleLanguage, @Nullable String originalTitle, @Nullable String abstractHtml,
    @Nullable String pdfUrl, List<String> authors, List<String> issns, @Nullable String journalTitle,
    boolean tdmReserved) {

  public static final PageMeta EMPTY =
      new PageMeta(null, null, null, null, null, null, null, null, List.of(), List.of(), null, false);

  public PageMeta {
    authors = List.copyOf(authors);
    issns = List.copyOf(issns);
  }

  /** The abstract with its whitespace collapsed: two pages with the same one share it (a site's tagline). */
  public @Nullable String abstractKey() {
    return abstractHtml == null ? null : abstractHtml.replaceAll("\\s+", " ").strip();
  }

  /** This page without its abstract: the abstract was shared by other pages and is the site's, not the article's. */
  public PageMeta withoutAbstract() {
    return new PageMeta(doi, date, publicationDate, language, titleLanguage, originalTitle, null, pdfUrl, authors,
        issns, journalTitle, tdmReserved);
  }
}

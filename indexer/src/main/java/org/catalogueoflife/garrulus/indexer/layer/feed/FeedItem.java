package org.catalogueoflife.garrulus.indexer.layer.feed;

import java.net.URI;
import java.util.List;
import org.jspecify.annotations.Nullable;

/**
 * One item of a feed, as the feed says it: nothing is cleaned or parsed beyond what the field needs to be usable
 * (the mapping to a work is {@code FeedItemMapper}'s job).
 *
 * @param title the title with its markup as given (an HTML title is not unescaped further), trimmed; "" when the item
 *     has none
 * @param link the item's own page, absolute (resolved against {@code xml:base} and the feed URL), not yet normalised;
 *     null when none is an http(s) address
 * @param guid RSS {@code guid}, Atom {@code id}, else RSS 1.0 {@code rdf:about} (resolved)
 * @param authors one entry per {@code dc:creator} / {@code author} element as given (whitespace collapsed, an e-mail
 *     address removed); a single entry may list several authors
 * @param date the raw date string: {@code prism:publicationDate}, {@code dc:date}, {@code pubDate}, Atom
 *     {@code published}, Atom {@code updated}, and last {@code prism:coverDate} (the issue date, often weeks ahead of
 *     the article), the first present
 * @param doi normalised DOI: {@code prism:doi}, {@code dc:identifier}, the guid, a DOI in the link, else a DOI the
 *     item text labels as such ("DOI: 10.…")
 * @param issns normalised, valid ISSNs: the item's {@code prism:issn}/{@code prism:eIssn}, else the channel's
 * @param journal {@code prism:publicationName}, else {@code dc:source}, else the channel's {@code prism:publicationName}
 * @param volume {@code prism:volume}
 * @param issue {@code prism:number} (or {@code prism:issueIdentifier})
 * @param firstPage {@code prism:startingPage}, else the start of {@code prism:pageRange}
 * @param lastPage {@code prism:endingPage}, else the end of {@code prism:pageRange}
 * @param rights {@code dc:rights}, {@code prism:copyright}, Atom {@code rights}, a Creative Commons licence element
 *     (resource or text), {@code <link rel="license">}; blanks left out
 * @param categories RSS {@code category}, {@code dc:subject}, Atom {@code category} term or label
 * @param abstractHtml the longest of {@code description}, {@code content:encoded}, {@code summary}, {@code content},
 *     as given (HTML when the feed carries HTML); null when none has text
 * @param pdfLinks absolute links to PDFs: enclosures, Atom links of type {@code application/pdf}, and anchors in the
 *     item's HTML that end in {@code .pdf} or {@code /download/pdf/}
 */
public record FeedItem(String title, @Nullable URI link, @Nullable String guid, List<String> authors,
    @Nullable String date, @Nullable String doi, List<String> issns, @Nullable String journal,
    @Nullable String volume, @Nullable String issue, @Nullable String firstPage, @Nullable String lastPage,
    List<String> rights, List<String> categories, @Nullable String abstractHtml, List<URI> pdfLinks) {

  public FeedItem {
    authors = List.copyOf(authors);
    issns = List.copyOf(issns);
    rights = List.copyOf(rights);
    categories = List.copyOf(categories);
    pdfLinks = List.copyOf(pdfLinks);
  }
}

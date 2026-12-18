package org.catalogueoflife.garrulus.indexer.layer.html;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.catalogueoflife.garrulus.finder.api.FinderJson;
import org.catalogueoflife.garrulus.indexer.layer.HarvestedWork;
import org.catalogueoflife.garrulus.indexer.layer.feed.FeedAbstracts;
import org.catalogueoflife.garrulus.store.content.PdfCandidate;
import org.catalogueoflife.garrulus.store.ident.IdScheme;
import org.catalogueoflife.garrulus.store.ident.Identifier;
import org.catalogueoflife.garrulus.store.work.Layer;
import org.catalogueoflife.garrulus.store.work.TitleText;
import org.catalogueoflife.garrulus.store.work.Work;
import org.jspecify.annotations.Nullable;

/**
 * Maps an {@link Entry} to a work of the {@link Layer#HTML} layer: the title cleaned like every layer's, a DOI and the
 * article URL as identifiers, with the identifiers the site itself gives (the PDF URL stands in only when there is
 * none of these, so the work can be found again), the year always and the publication date only when it is complete,
 * and the abstract as JATS with italics kept. The pages of a journal site are closed: no licence is set.
 */
public final class HtmlEntries {

  private HtmlEntries() {}

  /**
   * @return the work, or null for an entry without a title or without an identifier to find the work again by (no DOI,
   *     no site identifier, no article URL and no PDF URL): the composite {@code v<volume>p<page>a<author>} key of
   *     {@link Entry#key()} is the framework's state key only, a work stored under it alone would be inserted again on every visit
   */
  public static @Nullable HarvestedWork toHarvested(Entry e, long sourceId) {
    String title = TitleText.clean(e.title());
    if (title == null || title.isBlank()) return null;

    List<Identifier> ids = new ArrayList<>();
    Identifier doi = IdScheme.id(IdScheme.DOI, e.doi());
    if (doi != null) ids.add(doi);
    for (Identifier i : e.identifiers()) {
      if (!ids.contains(i)) ids.add(i);
    }
    Identifier article = IdScheme.id(IdScheme.URL, e.articleUrl() == null ? null : e.articleUrl().toString());
    if (article != null) ids.add(article);
    if (doi == null && article == null && e.identifiers().isEmpty()) {
      Identifier pdf = IdScheme.id(IdScheme.URL, e.pdfUrl() == null ? null : e.pdfUrl().toString());
      if (pdf != null) ids.add(pdf);
    }

    if (ids.isEmpty()) return null;

    Short year = e.date() == null ? null : (short) e.date().year();
    String abs = FeedAbstracts.toJats(e.abstractHtml(), title);
    Work w = new Work(null, null, doi == null ? null : doi.value(), sourceId, title,
        e.date() == null ? null : e.date().full(), year, blankToNull(e.volume()), blankToNull(e.issue()),
        blankToNull(e.pages()), authors(e.authors()), "article", null, null, null, null, null, null, null, null, null,
        null, null, null, null, null, abs, null, null, null, null, abs == null ? null : "HTML", null);
    List<PdfCandidate> pdfs = new ArrayList<>();
    if (e.pdfUrl() != null) pdfs.add(new PdfCandidate(e.pdfUrl().toString(), "HTML", null, false));
    return new HarvestedWork(w, Layer.HTML, ids, blankToNull(e.language()), List.of(), null, null, pdfs);
  }

  private static @Nullable String blankToNull(@Nullable String s) {
    return s == null || s.isBlank() ? null : s.strip();
  }

  /** The authors as the JSON the work stores. */
  private static String authors(List<String> names) {
    List<Map<String, String>> out = new ArrayList<>();
    for (String n : names) {
      String name = n.strip();
      if (!name.isEmpty()) out.add(new LinkedHashMap<>(Map.of("name", name)));
    }
    return FinderJson.mapper().writeValueAsString(out);
  }
}

package org.catalogueoflife.garrulus.indexer.layer.jstage;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.catalogueoflife.garrulus.finder.api.FinderJson;
import org.catalogueoflife.garrulus.indexer.layer.HarvestedWork;
import org.catalogueoflife.garrulus.indexer.layer.PageMeta;
import org.catalogueoflife.garrulus.indexer.layer.TextIn;
import org.catalogueoflife.garrulus.indexer.layer.feed.FeedAbstracts;
import org.catalogueoflife.garrulus.indexer.layer.jstage.JStageClient.JStageEntry;
import org.catalogueoflife.garrulus.store.ident.IdScheme;
import org.catalogueoflife.garrulus.store.ident.Identifier;
import org.catalogueoflife.garrulus.store.lang.LanguageCodes;
import org.catalogueoflife.garrulus.store.work.Layer;
import org.catalogueoflife.garrulus.store.work.TitleText;
import org.catalogueoflife.garrulus.store.work.Work;
import org.jspecify.annotations.Nullable;

/**
 * Maps a J-STAGE WebAPI entry, with what its article page says, to a {@link HarvestedWork} of the {@link
 * Layer#JSTAGE} layer.
 *
 * <ul>
 *   <li>Identifiers: the DOI (JaLC) when given, the {@code JSTAGE} id ({@code <cdjournal>/<vol>/<no>/<article code>},
 *   from the article link) and the {@code URL} of the link. An entry that has none of them is not stored.</li>
 *   <li>The title is the English one; the Japanese one is then a text of the work ({@code ja}): its ORIGINAL only
 *   when the page declares the article Japanese ({@code citation_language} {@code ja}), else a PARALLEL version
 *   (J-STAGE gives a Japanese title to English articles too, and an ORIGINAL title is language evidence). The
 *   title's language is {@code en}. An entry with a Japanese title only has that as its title ({@code ja}).</li>
 *   <li>The API gives the year; the page's {@code citation_publication_date} (or {@code citation_date}) gives the
 *   day, but only when its year is the API's {@code pubyear} (a page that dates a reissue or says nothing else is not
 *   believed: the year stays and there is no date). The page's {@code citation_language} is the declared language of
 *   the layer; the abstract's own language is left to the detector, the page does not say it.</li>
 *   <li>The abstract is the page's {@code <meta name="abstract">} through {@link FeedAbstracts#toJats} (source {@code
 *   JSTAGE}). The API states no licence and the page's PDF link ({@code _pdf}, disallowed by robots.txt) is never
 *   taken, so the work has neither.</li>
 * </ul>
 */
public final class JStageRecords {

  private JStageRecords() {
  }

  /**
   * The J-STAGE article id of an entry, taken from its link whatever the link's language suffix, or null when the
   * link is not an article link of J-STAGE ({@link IdScheme#JSTAGE}).
   */
  public static @Nullable String articleId(JStageEntry e) {
    Identifier id = IdScheme.id(IdScheme.JSTAGE, e.link());
    return id == null ? null : id.value();
  }

  /** The harvested work, or null without a title or without any identifier. */
  public static @Nullable HarvestedWork toHarvested(JStageEntry e, @Nullable PageMeta page, long sourceId) {
    String en = TitleText.clean(e.titleEn());
    String ja = TitleText.clean(e.titleJa());
    if (en != null && en.isBlank()) en = null;
    if (ja != null && ja.isBlank()) ja = null;
    String title = en != null ? en : ja;
    if (title == null) return null;
    String titleLang = en != null ? "en" : "ja";
    String declared = page == null ? null : page.language();
    String language = LanguageCodes.normalise(declared);
    List<TextIn> texts = new ArrayList<>();
    if (en != null && ja != null && !ja.equals(en)) {
      texts.add(new TextIn("TITLE", "ja", "ja".equals(language) ? "ORIGINAL" : "PARALLEL", ja));
    }

    Identifier doi = IdScheme.id(IdScheme.DOI, e.doi());
    Identifier jstage = IdScheme.id(IdScheme.JSTAGE, e.link());
    Identifier url = IdScheme.id(IdScheme.URL, e.link());
    List<Identifier> ids = new ArrayList<>();
    if (doi != null) ids.add(doi);
    if (jstage != null) ids.add(jstage);
    if (url != null) ids.add(url);
    if (doi == null && jstage == null) return null; // a bare URL is no identity of its own here

    Short apiYear = year(e.pubYear());
    LocalDate pageDate = page == null ? null : page.publicationDate();
    LocalDate date = pageDate != null && (apiYear == null || pageDate.getYear() == apiYear) ? pageDate : null;
    Short year = date != null ? Short.valueOf((short) date.getYear()) : apiYear;
    String first = e.startingPage();
    String last = e.endingPage();
    String pages = first == null ? null : last == null || last.equals(first) ? first : first + "-" + last;

    String abs = page == null ? null : FeedAbstracts.toJats(page.abstractHtml(), title);

    Work w = new Work(null, null, doi == null ? null : doi.value(), sourceId, title, date, year, e.volume(), e.number(),
        pages, authors(e.authors()), "article", language, null, null, null,
        null, null, null, null, null, null, null, null, null, null, abs, null, null, null, null,
        abs == null ? null : "JSTAGE", null);
    return new HarvestedWork(w, Layer.JSTAGE, ids, declared, texts, titleLang, null);
  }

  private static @Nullable Short year(@Nullable String pubYear) {
    if (pubYear == null) return null;
    try {
      int y = Integer.parseInt(pubYear.strip());
      return y > 0 && y < 10000 ? (short) y : null;
    } catch (NumberFormatException ex) {
      return null;
    }
  }

  /** {@code [{"name":"Given Family","orcid":null},…]} as the stored authors JSON, in the form Crossref's authors have. */
  private static String authors(List<String> names) {
    List<Map<String, String>> out = new ArrayList<>();
    for (String name : names) {
      Map<String, String> m = new LinkedHashMap<>();
      m.put("name", name);
      m.put("orcid", null);
      out.add(m);
    }
    return FinderJson.mapper().writeValueAsString(out);
  }
}

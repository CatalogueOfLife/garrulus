package org.catalogueoflife.garrulus.indexer.content.route;

import java.nio.charset.StandardCharsets;
import org.catalogueoflife.garrulus.finder.doc.AbstractConverter;
import org.catalogueoflife.garrulus.indexer.content.FetchedContent;
import org.catalogueoflife.garrulus.store.work.Work;
import org.catalogueoflife.garrulus.store.work.WorkUpsert;

/** Route {@code ABSTRACT}: the title and abstract the harvest already holds; no network. Not a {@code ContentRoute}. */
public final class AbstractRoute {

  public static final String ROUTE = "ABSTRACT";

  private AbstractRoute() {
  }

  /** The work has a title or an abstract: the finder reads them (route {@code ABSTRACT}). */
  public static boolean present(Work w) {
    return notBlank(w.title()) || hasAbstract(w);
  }

  /** The work has an abstract, not only a title: its text level is ABSTRACT_ONLY rather than TITLE_ONLY. */
  public static boolean hasAbstract(Work w) {
    return notBlank(w.abstractText()) || notBlank(w.abstractJats());
  }

  public static FetchedContent fetch(Work w) {
    String jats = WorkUpsert.usableJats(w);
    String raw = notBlank(jats) ? jats : notBlank(w.abstractText()) ? w.abstractText() : w.title();
    return new FetchedContent(ROUTE, "ABSTRACT", raw.getBytes(StandardCharsets.UTF_8),
        AbstractConverter.fromParts("work:" + w.id(), w.title(), w.abstractText(), jats), w.license(),
        w.doi() == null ? null : "https://doi.org/" + w.doi(), false);
  }

  private static boolean notBlank(String s) {
    return s != null && !s.isBlank();
  }
}

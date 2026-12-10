package org.catalogueoflife.garrulus.store.work;

import java.util.Locale;

/** A harvest layer. Lower rank wins: biblioRank for bibliographic fields, accessRank for access fields. */
public enum Layer {
  CROSSREF(0, 1),
  OPENALEX(1, 0),
  EUROPEPMC(2, 3),
  /** DataCite DOIs: the DOI's own registration agency, the repository's deposit (ranks as the publisher's own). */
  DATACITE(2, 3),
  OAI(3, 2),
  /** J-STAGE (Japan): the publisher's own platform, ranked as OAI and Magtech. */
  JSTAGE(3, 2),
  MAGTECH(3, 2),
  BLR(4, 4),
  /** Journals that publish on Zenodo (a community or a search), ranked as BLR. */
  ZENODO(4, 4),
  /**
   * Journal RSS/Atom feeds: metadata and abstracts as the publisher's feed gives them. It ranks last, equal with
   * {@link #HTML}, below every other layer for bibliographic and access fields; its JATS abstract is replaced by any
   * other JATS source and is shown or read only when the work has no other abstract (see
   * {@code WorkUpsert.usableJats}).
   */
  FEED(5, 5),
  /**
   * Per-journal site adapters (HTML pages of journals that have no feed, OAI or DOI deposit worth harvesting). Fills
   * gaps like FEED and ranks last with it, equal; its JATS abstract ({@code HTML}) ranks as any other source.
   */
  HTML(5, 5);

  private final int biblioRank;
  private final int accessRank;

  Layer(int biblioRank, int accessRank) {
    this.biblioRank = biblioRank;
    this.accessRank = accessRank;
  }

  public int biblioRank() {
    return biblioRank;
  }

  public int accessRank() {
    return accessRank;
  }

  /** The harvest_run adapter value; OPENALEX_LIVE is kept for L1. */
  public String adapter() {
    return this == OPENALEX ? "OPENALEX_LIVE" : name();
  }

  public String enabledProperty() {
    return "garrulus.layers." + name().toLowerCase(Locale.ROOT) + ".enabled";
  }
}

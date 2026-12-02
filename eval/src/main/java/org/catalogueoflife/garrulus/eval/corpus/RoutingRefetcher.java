package org.catalogueoflife.garrulus.eval.corpus;

/** Live documents ({@code garrulus:<id>}) are re-fetched from Garrulus, all others from OpenAlex. */
public class RoutingRefetcher implements TextRefetcher {
  private final TextRefetcher openAlex;
  private final TextRefetcher live;

  public RoutingRefetcher(TextRefetcher openAlex, TextRefetcher live) {
    this.openAlex = openAlex;
    this.live = live;
  }

  @Override
  public String refetch(GoldDocument stored) {
    return stored.docId().startsWith(LiveDocuments.PREFIX) ? live.refetch(stored) : openAlex.refetch(stored);
  }
}

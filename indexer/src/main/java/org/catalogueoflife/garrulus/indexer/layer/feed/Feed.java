package org.catalogueoflife.garrulus.indexer.layer.feed;

import java.util.List;
import org.jspecify.annotations.Nullable;

/**
 * A parsed journal feed.
 *
 * @param kind the format of the document
 * @param title the channel (RSS) or feed (Atom) title, trimmed; null when it has none
 * @param items the items in document order, at most {@link FeedParser#MAX_ITEMS}
 */
public record Feed(Kind kind, @Nullable String title, List<FeedItem> items) {

  /** RSS 0.9x/2.0 ({@code <rss>}), RSS 1.0 ({@code <rdf:RDF>}) or Atom ({@code <feed>}). */
  public enum Kind { RSS2, RSS1, ATOM }

  public Feed {
    items = List.copyOf(items);
  }
}

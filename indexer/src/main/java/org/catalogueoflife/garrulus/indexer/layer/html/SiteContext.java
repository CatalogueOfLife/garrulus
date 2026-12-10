package org.catalogueoflife.garrulus.indexer.layer.html;

import java.io.IOException;
import java.net.URI;
import java.nio.charset.Charset;
import org.jsoup.nodes.Document;
import tools.jackson.databind.JsonNode;

/** What an adapter gets from the visit: the route's config, the site's base and the pages, read politely. */
public interface SiteContext {

  /** The route config. */
  JsonNode config();

  /** The site's base: the route config's {@code "base"}, else the adapter's default. */
  URI base();

  /** The first publication year kept ({@code garrulus.first-year}). */
  int firstYear();

  /** A conditional GET with the route's validators. @throws ListingUnchanged on 304 */
  Document listing(URI url) throws IOException;

  /** A page, cached for the visit (a pseudo-issue reuses the listing). */
  Document page(URI url) throws IOException;

  /** A page read in {@code forced} instead of the charset it declares. */
  Document page(URI url, Charset forced) throws IOException;

  /** A plain answer: RIS and the like. */
  String text(URI url) throws IOException;

  /**
   * True when the route stored an entry with this key ({@link Entry#key()}) from the issue being read. An adapter that
   * pays a request per article (a RIS export) may skip a known article instead of reading it again: its stored entry
   * is kept as it is, so a later change to it on the site is not seen.
   */
  boolean known(String entryKey);
}

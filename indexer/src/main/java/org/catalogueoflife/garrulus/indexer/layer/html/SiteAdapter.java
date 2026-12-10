package org.catalogueoflife.garrulus.indexer.layer.html;

import java.io.IOException;
import java.net.URI;
import java.time.Duration;
import java.util.List;

/**
 * The code that knows one journal site: how its issues are listed and how an issue's page gives its entries. An adapter
 * only reads pages through the {@link SiteContext} it is given (never an HTTP client of its own), so every request
 * obeys the crawling policy.
 */
public interface SiteAdapter {

  /** The route config's {@code "adapter"}. */
  String id();

  /** The site; a route config {@code "base"} overrides it (integration tests, a moved site). */
  URI defaultBase();

  /** A LIVE job does nothing until this long after the last visit. */
  Duration revisit();

  /** The newest issues read again on every visit, because they grow. */
  int reread();

  Expectations expect();

  /** The issues of the site, newest first. */
  List<IssueRef> issues(SiteContext ctx) throws IOException;

  /** The entries of one issue. */
  IssueEntries entries(SiteContext ctx, IssueRef issue) throws IOException;
}

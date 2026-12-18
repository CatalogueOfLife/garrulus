package org.catalogueoflife.garrulus.indexer.layer.html;

/**
 * An adapter refuses to read because the switch of its site is off (ZOBODAT's {@code garrulus.zobodat.enabled}). This is
 * no breakage of the route or the site: {@link HtmlLayer} turns it into a deferral of the job (no request was sent, no
 * attempt is used, the route stays as it is, nothing counts toward BROKEN), and {@code VERIFY_ROUTE} leaves the route
 * unverified.
 */
public class AdapterSwitchedOff extends IllegalStateException {

  public AdapterSwitchedOff(String message) {
    super(message);
  }
}

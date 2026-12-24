package org.catalogueoflife.garrulus.finder.remote;

/** The finder service answered 429: it runs as many calls as it allows. Nothing is wrong with it or the document. */
public class FinderBusyException extends IllegalStateException {
  public FinderBusyException(String message) {
    super(message);
  }
}

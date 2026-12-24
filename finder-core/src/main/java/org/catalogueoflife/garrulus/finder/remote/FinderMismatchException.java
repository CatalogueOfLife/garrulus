package org.catalogueoflife.garrulus.finder.remote;

/** The finder service answered 409: it is not the finder the caller expects (another version, config or dictionary). */
public class FinderMismatchException extends IllegalStateException {
  public FinderMismatchException(String message) {
    super(message);
  }
}

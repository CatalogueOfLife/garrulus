package org.catalogueoflife.garrulus.store.search;

/** A change queued for the search index: the work to index again (or remove) and its place in the outbox. */
public record OutboxRow(long xid, long seq, long workId) {

  /** The position of this row, for a cursor that has read up to it. */
  public OutboxPos pos() {
    return new OutboxPos(xid, seq);
  }
}

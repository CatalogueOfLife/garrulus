package org.catalogueoflife.garrulus.store.task;

/**
 * Lower code runs first. {@code BACKGROUND} is the upkeep (onboarding, route checks, feed discovery, sampling, discovery
 * offers, lookups and translations of live works); {@code BACKFILL} only the history (the snapshot backfill, route
 * backfills, the Crossref history), which runs when nothing else waits (2026-12-14, ADR-0007 amendment).
 */
public enum TaskPriority {
  LIVE(0), REPROCESS(1), BACKGROUND(2), BACKFILL(3);

  private final int code;

  TaskPriority(int code) {
    this.code = code;
  }

  public int code() {
    return code;
  }

  public static TaskPriority fromCode(int code) {
    for (TaskPriority p : values()) {
      if (p.code == code) {
        return p;
      }
    }
    throw new IllegalArgumentException("Unknown task priority " + code);
  }
}

package org.catalogueoflife.garrulus.search.query;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Predicate;
import java.util.function.Supplier;
import org.catalogueoflife.garrulus.store.search.JournalFactRow;
import org.catalogueoflife.garrulus.store.search.SearchDocMapper;

/**
 * Every journal's level, subfields, open-access model and country, read from Postgres and kept in memory, so the
 * journal filters and the level facet become terms queries on the works' {@code source} at query time (the documents
 * carry no journal fields: a nightly level change would otherwise re-send every work of the journal).
 *
 * <p>Data older than {@link #MAX_AGE} is read again by the caller that gets the lock; callers meanwhile serve the old
 * data. Only the very first read makes callers wait. A failing read propagates to its caller and is tried again by the
 * next one.
 */
public final class JournalFacts {

  static final Duration MAX_AGE = Duration.ofSeconds(60);

  private record Loaded(Instant at, List<JournalFactRow> rows, Map<String, List<String>> byLevel) {}

  private final Supplier<List<JournalFactRow>> loader;
  private final Clock clock;
  private final ReentrantLock lock = new ReentrantLock();
  private volatile Loaded loaded;

  public JournalFacts(SearchDocMapper mapper, Clock clock) {
    this(mapper::journalFacts, clock);
  }

  public JournalFacts(Supplier<List<JournalFactRow>> loader, Clock clock) {
    this.loader = loader;
    this.clock = clock;
  }

  /** The ids (as the documents' {@code source} keyword) of the journals the predicate accepts, in id order. */
  public List<String> ids(Predicate<JournalFactRow> p) {
    List<String> out = new ArrayList<>();
    for (JournalFactRow r : current().rows()) {
      if (p.test(r)) out.add(Long.toString(r.id()));
    }
    return out;
  }

  /** The ids of the journals measured at exactly this level ({@code TAXONOMIC}, {@code SPECIES}, ...). */
  public List<String> levelIds(String level) {
    return current().byLevel().getOrDefault(level, List.of());
  }

  private Loaded current() {
    Loaded l = loaded;
    if (l == null) {
      lock.lock();
      try {
        if (loaded == null) loaded = load();
        return loaded;
      } finally {
        lock.unlock();
      }
    }
    if (stale(l) && lock.tryLock()) {
      try {
        if (stale(loaded)) loaded = load();
        return loaded;
      } finally {
        lock.unlock();
      }
    }
    return l;
  }

  private boolean stale(Loaded l) {
    return Duration.between(l.at(), clock.instant()).compareTo(MAX_AGE) > 0;
  }

  private Loaded load() {
    Instant at = clock.instant();
    List<JournalFactRow> rows = List.copyOf(loader.get());
    Map<String, List<String>> byLevel = new HashMap<>();
    for (JournalFactRow r : rows) {
      if (r.level() != null) byLevel.computeIfAbsent(r.level(), k -> new ArrayList<>()).add(Long.toString(r.id()));
    }
    byLevel.replaceAll((k, v) -> List.copyOf(v));
    return new Loaded(at, rows, Map.copyOf(byLevel));
  }
}

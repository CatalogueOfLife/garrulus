package org.catalogueoflife.garrulus.search.query;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Predicate;
import java.util.function.Supplier;
import org.catalogueoflife.garrulus.store.search.JournalFactRow;
import org.catalogueoflife.garrulus.store.search.SearchDocMapper;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * The level, subfields, open-access model and country of every followed journal and every journal with a listed work
 * (the journals a search can find), read from Postgres and kept in memory, so the journal filters and the level facet
 * become terms queries on the works' {@code source} at query time (the documents carry no journal fields: a nightly
 * level change would otherwise re-send every work of the journal).
 *
 * <p>{@link #refresh} reads them again; {@code web} calls it every minute ({@code JournalFactsRefresh}). A request never
 * reads Postgres, except when nothing was ever read: then the first caller reads, the others wait for it, and a failing
 * read propagates to that caller (the next one tries again). A failing refresh keeps the data it has and logs a WARN at
 * most once a minute.
 */
public final class JournalFacts {

  private static final Logger LOG = LoggerFactory.getLogger(JournalFacts.class);
  static final Duration WARN_EVERY = Duration.ofMinutes(1);
  private static final Set<String> MEASURED = Set.of("TAXONOMIC", "SPECIES", "BROAD");

  /**
   * The ids of the journals measured TAXONOMIC, SPECIES or BROAD and of the others (level NONE or none measured), as
   * the documents' {@code source} keyword, from one snapshot.
   */
  public record Levels(List<String> measured, List<String> unmeasured) {}

  private record Snapshot(List<JournalFactRow> rows, Map<String, List<String>> byLevel, Levels levels) {}

  private final Supplier<List<JournalFactRow>> loader;
  private final Clock clock;
  private final boolean loadOnEveryRead;
  private final ReentrantLock lock = new ReentrantLock();
  private final AtomicInteger warnings = new AtomicInteger();
  private volatile @Nullable Snapshot snapshot;
  private @Nullable Instant lastWarn; // guarded by lock

  public JournalFacts(SearchDocMapper mapper, Clock clock) {
    this(mapper::journalFacts, clock);
  }

  public JournalFacts(Supplier<List<JournalFactRow>> loader, Clock clock) {
    this(loader, clock, false);
  }

  private JournalFacts(Supplier<List<JournalFactRow>> loader, Clock clock, boolean loadOnEveryRead) {
    this.loader = loader;
    this.clock = clock;
    this.loadOnEveryRead = loadOnEveryRead;
  }

  /** Facts that read Postgres on every call (tests that change journals between requests): never in an app. */
  public static JournalFacts loadingOnEveryRead(SearchDocMapper mapper) {
    return new JournalFacts(mapper::journalFacts, Clock.systemUTC(), true);
  }

  /**
   * Reads the facts again. A failure keeps the data read before (or none, for the first caller to read) and is logged
   * at most once a minute; nothing escapes.
   */
  public void refresh() {
    lock.lock();
    try {
      snapshot = load();
    } catch (RuntimeException e) {
      Instant now = clock.instant();
      if (lastWarn == null || Duration.between(lastWarn, now).compareTo(WARN_EVERY) >= 0) {
        lastWarn = now;
        warnings.incrementAndGet();
        LOG.warn("Journal facts of the search not refreshed, keeping those read before: {}", e.toString());
      }
    } finally {
      lock.unlock();
    }
  }

  /** The WARN lines {@link #refresh} logged (tests). */
  int warnings() {
    return warnings.get();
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

  /** The measured and the other journals, from one snapshot. */
  public Levels levels() {
    return current().levels();
  }

  private Snapshot current() {
    if (loadOnEveryRead) return load();
    Snapshot s = snapshot;
    if (s != null) return s;
    lock.lock();
    try {
      if (snapshot == null) snapshot = load();
      return snapshot;
    } finally {
      lock.unlock();
    }
  }

  private Snapshot load() {
    List<JournalFactRow> rows = List.copyOf(loader.get());
    Map<String, List<String>> byLevel = new HashMap<>();
    List<String> measured = new ArrayList<>();
    List<String> unmeasured = new ArrayList<>();
    for (JournalFactRow r : rows) {
      String id = Long.toString(r.id());
      if (r.level() != null) byLevel.computeIfAbsent(r.level(), k -> new ArrayList<>()).add(id);
      (r.level() != null && MEASURED.contains(r.level()) ? measured : unmeasured).add(id);
    }
    byLevel.replaceAll((k, v) -> List.copyOf(v));
    return new Snapshot(rows, Map.copyOf(byLevel), new Levels(List.copyOf(measured), List.copyOf(unmeasured)));
  }
}

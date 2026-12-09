package org.catalogueoflife.garrulus.indexer.layer.feed;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import org.catalogueoflife.garrulus.store.ident.Issn;
import org.catalogueoflife.garrulus.store.source.JournalTitleKey;
import org.catalogueoflife.garrulus.store.source.Source;
import org.catalogueoflife.garrulus.store.source.SourceMapper;
import org.jspecify.annotations.Nullable;

/**
 * Places an item of a publisher feed ({@code multi} scope) on its journal: by ISSN first, then by the journal's name.
 * One instance serves one feed page ({@link #forRun}): it reads the harvestable journals once and remembers each ISSN
 * it looked up. Not thread-safe.
 *
 * <p>Harvestable is what {@link SourceMapper#listHarvestable()} returns (active, onboarded CORE/BROAD, not CEASED);
 * an item is stored only on such a journal, as in every layer. Title keys are compared against harvestable journals
 * only: the name of a known journal that is not followed, without an ISSN, is {@link Unknown} (the registry folds the
 * offer into that journal by ISSN once Crossref has resolved it).
 */
public final class FeedPlacement {

  /** Where an item lands. */
  public sealed interface Placement permits Placed, NotFollowed, Ambiguous, Unknown, Unplaceable {}

  /** The item belongs to this harvestable journal. */
  public record Placed(long sourceId) implements Placement {}

  /** The item's ISSN belongs to a known journal that is not harvestable (candidate, excluded, ceased, inactive...). */
  public record NotFollowed(long sourceId) implements Placement {}

  /** Two or more journals fit the item equally well (ids ascending): it is stored on none. */
  public record Ambiguous(List<Long> sourceIds) implements Placement {
    public Ambiguous {
      sourceIds = List.copyOf(sourceIds);
    }
  }

  /**
   * No known journal fits: a discovery signal. {@code titleKey} is the key of the name, else the ISSN itself;
   * {@code journal} the name as the feed gives it (null if none); {@code issn} the item's first normalised ISSN.
   */
  public record Unknown(String titleKey, @Nullable String journal, @Nullable String issn) implements Placement {}

  /** The item names neither an ISSN nor a journal. */
  public record Unplaceable() implements Placement {}

  private final SourceMapper sources;
  private final Set<Long> harvestable = new HashSet<>();
  /** Title key to the ids of the harvestable journals with it (ascending). */
  private final Map<String, TreeSet<Long>> byKey = new HashMap<>();
  private final Map<String, List<Source>> byIssn = new HashMap<>();

  private FeedPlacement(SourceMapper sources) {
    this.sources = sources;
    for (Source s : sources.listHarvestable()) {
      harvestable.add(s.id());
      String key = JournalTitleKey.of(s.title());
      if (key != null) byKey.computeIfAbsent(key, k -> new TreeSet<>()).add(s.id());
    }
  }

  public static FeedPlacement forRun(SourceMapper sources) {
    return new FeedPlacement(sources);
  }

  public Placement place(FeedItem item) {
    Set<String> issns = new LinkedHashSet<>();
    for (String raw : item.issns()) {
      String issn = Issn.normalise(raw);
      if (issn != null) issns.add(issn);
    }

    // 1. an ISSN decides, whatever the name says
    TreeSet<Long> held = new TreeSet<>();
    for (String issn : issns) {
      for (Source s : byIssn.computeIfAbsent(issn, sources::findByIssn)) held.add(s.id());
    }
    if (held.size() > 1) return new Ambiguous(new ArrayList<>(held));
    if (held.size() == 1) {
      long id = held.first();
      return harvestable.contains(id) ? new Placed(id) : new NotFollowed(id);
    }

    // 2. the journal's name, as a whole or as the start of a citation
    String name = item.journal() == null || item.journal().isBlank() ? null : item.journal().strip();
    String key = JournalTitleKey.of(name);
    if (key != null) {
      TreeSet<Long> ids = new TreeSet<>();
      TreeSet<Long> exact = byKey.get(key);
      if (exact != null) {
        ids.addAll(exact);
      } else {
        for (Map.Entry<String, TreeSet<Long>> e : byKey.entrySet()) {
          if (FeedCheck.citesJournal(name, e.getKey())) ids.addAll(e.getValue());
        }
      }
      if (ids.size() == 1) return new Placed(ids.first());
      if (ids.size() > 1) return new Ambiguous(new ArrayList<>(ids));
    }

    // 3. nothing known holds it
    String firstIssn = issns.isEmpty() ? null : issns.iterator().next();
    if (key != null) return new Unknown(key, name, firstIssn);
    if (firstIssn != null) return new Unknown(firstIssn, name, firstIssn);

    // 4. nothing to go by
    return new Unplaceable();
  }
}

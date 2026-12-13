package org.catalogueoflife.garrulus.indexer.stats;

import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.catalogueoflife.garrulus.indexer.task.TaskHandler;
import org.catalogueoflife.garrulus.store.source.LevelBase;
import org.catalogueoflife.garrulus.store.source.SampleLevelBase;
import org.catalogueoflife.garrulus.store.source.SourceMapper;
import org.catalogueoflife.garrulus.store.task.Task;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * {@code CATEGORISE_SOURCES}, payload {@code {}}. Derives per source from its indexed works of the last 3 years: the
 * taxonomic focus (taxgroups and codes holding at least 20% of the main-subject names) for sources with at least
 * {@link LevelProperties#minWorks()} such works, and the level of every FOLLOWED journal with that many
 * ({@code writeLevel(..., "INDEX")}, species-level names per work and the share of works with an act, both in title and
 * abstract; a pinned level keeps its value, the figures are written anyway), then re-derives the disciplines of every
 * source not set by an admin ({@link DisciplineService}). Other sources keep their seeded values, and a journal with
 * fewer works keeps the level its last measurement gave (its sample, {@code SAMPLE_SOURCE}). Every run recomputes from
 * the index, so a repeat is harmless.
 */
@Component
public class SourceCategoriser implements TaskHandler {

  public static final String TYPE = "CATEGORISE_SOURCES";
  static final double MIN_SHARE = 0.20;

  private static final Logger LOG = LoggerFactory.getLogger(SourceCategoriser.class);

  private final SourceMapper sources;
  private final Clock clock;
  private final DisciplineService disciplines;
  private final LevelProperties levels;

  public SourceCategoriser(SourceMapper sources, Clock clock, DisciplineService disciplines, LevelProperties levels) {
    this.sources = sources;
    this.clock = clock;
    this.disciplines = disciplines;
    this.levels = levels;
  }

  @Override
  public String type() {
    return TYPE;
  }

  @Override
  public void handle(Task task) {
    int fromYear = LocalDate.now(clock.withZone(ZoneOffset.UTC)).getYear() - 2;
    Map<Long, Map<String, Long>> groups = counts(fromYear, false);
    Map<Long, Map<String, Long>> codes = counts(fromYear, true);
    int n = 0;
    for (Map<String, Object> b : sources.categorisationBase(fromYear, levels.minWorks())) {
      long id = ((Number) b.get("source_id")).longValue();
      List<Map.Entry<String, Double>> g = focus(groups.get(id));
      List<Map.Entry<String, Double>> c = focus(codes.get(id));
      StringBuilder json = new StringBuilder("{");
      for (Map.Entry<String, Double> e : g) {
        if (json.length() > 1) json.append(',');
        json.append('"').append(e.getKey().replace("\\", "\\\\").replace("\"", "\\\"")).append("\":")
            .append(String.format(Locale.ROOT, "%.2f", e.getValue()));
      }
      json.append('}');
      sources.updateCategorisation(id, g.stream().map(Map.Entry::getKey).toArray(String[]::new), json.toString(),
          c.stream().map(Map.Entry::getKey).toArray(String[]::new));
      n++;
    }
    int measured = 0;
    for (LevelBase b : sources.levelBase(fromYear, levels.minWorks())) {
      sources.writeLevel(b.sourceId(), levels.level(b.speciesPerWork(), b.namesPerWork(), b.actShare()),
          (float) b.speciesPerWork(), (float) b.namesPerWork(), (float) b.actShare(), b.works(), "INDEX");
      measured++;
    }
    // after the index levels, so a journal measured from the index just now is no longer SAMPLE-based: the levels taken
    // from samples are worked out again from their stored figures, so a threshold change reaches them tonight too
    int resampled = 0;
    for (SampleLevelBase b : sources.sampleLevelBase(levels.minArticles())) {
      sources.writeLevel(b.sourceId(), levels.level(b.speciesPerArticle(), b.namesPerArticle(), b.actShare()),
          b.speciesPerArticle(), b.namesPerArticle(), b.actShare(), b.articles(), "SAMPLE");
      resampled++;
    }
    LOG.info("Categorised {} sources, measured the level of {} followed journals from the index and of {} journals "
        + "from their samples", n, measured, resampled);
    // the crosswalk, the raw classifications and the taxonomic focus just written: derive the disciplines again
    disciplines.applyAll();
  }

  private Map<Long, Map<String, Long>> counts(int fromYear, boolean byCode) {
    Map<Long, Map<String, Long>> out = new HashMap<>();
    for (Map<String, Object> r : sources.categorisationCounts(fromYear, byCode)) {
      out.computeIfAbsent(((Number) r.get("source_id")).longValue(), k -> new HashMap<>())
          .put((String) r.get("grp"), ((Number) r.get("n")).longValue());
    }
    return out;
  }

  /** The entries with a share of at least 20%, by share descending (ties by name). */
  private static List<Map.Entry<String, Double>> focus(Map<String, Long> counts) {
    if (counts == null) return List.of();
    double total = counts.values().stream().mapToLong(Long::longValue).sum();
    return counts.entrySet().stream()
        .map(e -> Map.entry(e.getKey(), e.getValue() / total))
        .filter(e -> e.getValue() >= MIN_SHARE - 1e-9)
        .sorted(Map.Entry.<String, Double>comparingByValue().reversed().thenComparing(Map.Entry.comparingByKey()))
        .toList();
  }
}

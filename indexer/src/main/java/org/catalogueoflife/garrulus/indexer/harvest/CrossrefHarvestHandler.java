package org.catalogueoflife.garrulus.indexer.harvest;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Stream;
import org.catalogueoflife.garrulus.finder.api.FinderJson;
import org.catalogueoflife.garrulus.indexer.crossref.CrossrefClient;
import org.catalogueoflife.garrulus.indexer.crossref.CrossrefWorks;
import org.catalogueoflife.garrulus.indexer.http.HttpProblem;
import org.catalogueoflife.garrulus.indexer.layer.TextIn;
import org.catalogueoflife.garrulus.indexer.openalex.OpenAlexClient;
import org.catalogueoflife.garrulus.indexer.openalex.OpenAlexWorks;
import org.catalogueoflife.garrulus.indexer.openalex.WorkRecord;
import org.catalogueoflife.garrulus.indexer.source.OpenalexSourceIds;
import org.catalogueoflife.garrulus.indexer.task.TaskDispatcher;
import org.catalogueoflife.garrulus.indexer.task.TaskHandler;
import org.catalogueoflife.garrulus.store.harvest.HarvestRunMapper;
import org.catalogueoflife.garrulus.store.source.Source;
import org.catalogueoflife.garrulus.store.source.SourceAliasMapper;
import org.catalogueoflife.garrulus.store.source.SourceMapper;
import org.catalogueoflife.garrulus.store.task.Task;
import org.catalogueoflife.garrulus.store.task.TaskPriority;
import org.catalogueoflife.garrulus.store.task.TaskQueue;
import org.catalogueoflife.garrulus.store.work.Work;
import org.catalogueoflife.garrulus.store.work.Layer;
import org.catalogueoflife.garrulus.store.work.TitleText;
import org.catalogueoflife.garrulus.store.work.WorkMapper;
import org.catalogueoflife.garrulus.store.work.WorkUpsert;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;

/**
 * {@code HARVEST_CROSSREF}, payload {@code {"date":"YYYY-MM-DD","batch":i,"cursor":…,"ids":[ISSN…],"after":ISSN,"runId":n}} (all but the date are
 * optional on the first task; no date means yesterday, UTC). Lists the works Crossref created or updated on that day
 * for the ISSNs of all harvestable sources, 40 ISSNs per request, one page per task; each task enqueues its own
 * continuation and completes, so a crash re-runs at most one page. {@code ids} are the ISSNs of the batch, fixed on
 * its first page. The ISSNs are sorted and a batch is the first 40 after {@code after}, the last ISSN of the batch
 * before, so a source added or removed meanwhile neither skips nor repeats one (a payload of M2 has neither and
 * slices the current list by batch number). An outage ({@link HarvestOutage}) enqueues the same page again in 30 minutes with
 * {@code "resumed":true} and leaves the run DEFERRED; a cursor that Crossref refuses then starts the batch over. Any other
 * failure marks the run FAILED and is thrown.
 *
 * <p>Per DOI: a known work only gets its JATS abstract when it has none (Crossref JATS keeps italics). An unknown DOI
 * is looked up in OpenAlex (free); found, it is upserted from OpenAlex, otherwise from the Crossref metadata. Both
 * come in with origin {@code LIVE} and a LIVE RESOLVE_CONTENT task, unless they were published more than 120 days ago:
 * then origin {@code BACKFILL} and a BACKFILL task ({@link #origin}).
 *
 * <p>A deposit with a placeholder title ("Title Pending 26137", {@link TitleText#isPlaceholder}) is skipped before
 * any lookup: the publisher's real deposit is indexed again and comes in on its day like a new DOI. When only OpenAlex
 * still has the placeholder, the Crossref metadata is stored.
 */
@Component
public class CrossrefHarvestHandler implements TaskHandler {

  public static final String TYPE = "HARVEST_CROSSREF";
  static final int ISSN_BATCH = 40;
  private static final Logger LOG = LoggerFactory.getLogger(CrossrefHarvestHandler.class);

  private final CrossrefClient crossref;
  private final OpenAlexClient openAlex;
  private final WorksPager pager;
  private final SourceMapper sources;
  private final WorkMapper works;
  private final TaskQueue queue;
  private final HarvestRunMapper runs;
  private final Clock clock;
  private final HarvestOutage outage;
  private final SourceAliasMapper aliases;
  /** Items published before this year are skipped ({@code garrulus.first-year}). */
  private final int firstYear;

  public CrossrefHarvestHandler(CrossrefClient crossref, OpenAlexClient openAlex, WorksPager pager,
      SourceMapper sources, WorkMapper works, TaskQueue queue, HarvestRunMapper runs, Clock clock,
      HarvestOutage outage, @Value("${garrulus.first-year:2000}") int firstYear, SourceAliasMapper aliases) {
    this.aliases = aliases;
    this.firstYear = firstYear;
    this.crossref = crossref;
    this.openAlex = openAlex;
    this.pager = pager;
    this.sources = sources;
    this.works = works;
    this.queue = queue;
    this.runs = runs;
    this.clock = clock;
    this.outage = outage;
  }

  @Override
  public String type() {
    return TYPE;
  }

  @Override
  public void handle(Task task) {
    JsonNode p = FinderJson.mapper().readTree(task.payload());
    String dateText = WorksPager.text(p, "date");
    LocalDate date = dateText == null ? LocalDate.now(clock.withZone(ZoneOffset.UTC)).minusDays(1)
        : LocalDate.parse(dateText);
    int batch = p.path("batch").asInt(0);
    String cursor = WorksPager.text(p, "cursor");
    List<String> ids = ids(p);
    String after = WorksPager.text(p, "after");
    long runId = p.hasNonNull("runId") ? p.path("runId").asLong() : runs.start("CROSSREF", date, date);
    try {
      harvest(task, date, batch, cursor, ids, after, runId);
    } catch (RuntimeException e) {
      if (TaskDispatcher.budgetCause(e) != null) throw e; // the dispatcher defers the task as it is
      if (HarvestOutage.retryable(e) != null) {
        Instant retryAt = outage.retryAt();
        LOG.warn("Crossref harvest of {}, batch {}: {}; the page is retried at {}", date, batch, e.getMessage(),
            retryAt);
        runs.setState(runId, "DEFERRED", null);
        queue.enqueue(TYPE, payload(date, batch, cursor, ids, ids.isEmpty() ? after : null, runId, cursor != null),
            task.priority(), HarvestOutage.key(key(date, batch, WorksPager.pos(cursor, 1)), retryAt), retryAt);
        return;
      }
      if (p.path("resumed").asBoolean(false) && refused(e)) {
        // Crossref no longer takes the cursor of a page that waited: the batch starts over (the works are upserts)
        LOG.warn("Crossref harvest of {}, batch {}: the cursor is refused after an outage ({}), the batch starts over",
            date, batch, e.getMessage());
        continuation(task, date, batch, null, ids, null, runId, "start");
        return;
      }
      runs.setState(runId, "FAILED", WorksPager.error(e));
      throw e;
    }
  }

  private static boolean refused(RuntimeException e) {
    return e instanceof HttpProblem p && p.status() >= 400 && p.status() < 500;
  }

  /** The ISSNs of the batch from the payload; empty for a payload of M2, which has none. */
  private static List<String> ids(JsonNode p) {
    List<String> ids = new ArrayList<>();
    JsonNode n = p.path("ids");
    if (n.isArray()) {
      for (JsonNode i : n) ids.add(i.asString(""));
    }
    return ids;
  }

  /** {@code payloadIds} is empty for the first page of a batch and is filled with the batch's ISSNs. */
  private void harvest(Task task, LocalDate date, int batch, @Nullable String cursor, List<String> payloadIds,
      @Nullable String after, long runId) {
    List<Source> all = sources.listHarvestable();
    Set<String> issnSet = new TreeSet<>(); // sorted: a batch is the 40 ISSNs after the last of the one before
    Map<String, Long> bySource = new HashMap<>();
    Map<String, Long> byOpenalexId = OpenalexSourceIds.map(all, aliases.all()); // own ids and aliases
    for (Source s : all) {
      List<String> own = new ArrayList<>();
      if (s.issnL() != null) own.add(s.issnL());
      if (s.issns() != null) own.addAll(s.issns());
      for (String i : own) {
        String issn = i.strip().toUpperCase(Locale.ROOT);
        if (issn.isEmpty()) continue;
        issnSet.add(issn);
        bySource.putIfAbsent(issn, s.id());
      }
    }
    List<String> issns = new ArrayList<>(issnSet);
    List<String> slice;
    if (!payloadIds.isEmpty()) {
      // the batch the run began with, whatever was added to the registry since; the ISSNs of a journal that ceased
      // since are taken out
      slice = payloadIds.stream().filter(issnSet::contains).toList();
      if (slice.isEmpty()) {
        String last = payloadIds.getLast();
        if (issns.stream().anyMatch(i -> i.compareTo(last) > 0)) {
          continuation(task, date, batch + 1, null, List.of(), last, runId, "start");
        } else {
          runs.setState(runId, "DONE", null);
        }
        return;
      }
    } else {
      List<String> rest;
      if (after != null) {
        int i = 0;
        while (i < issns.size() && issns.get(i).compareTo(after) <= 0) i++;
        rest = issns.subList(i, issns.size());
      } else { // the first batch, or a payload of M2 that counts batches
        rest = issns.subList(Math.min(issns.size(), batch * ISSN_BATCH), issns.size());
      }
      if (rest.isEmpty()) {
        runs.setState(runId, "DONE", null);
        return;
      }
      slice = List.copyOf(rest.subList(0, Math.min(rest.size(), ISSN_BATCH)));
      payloadIds.addAll(slice); // fixed for the outage handler too, which re-enqueues the batch with them
    }
    // a cursor belongs to the filter it was made with: a batch trimmed of a ceased journal starts again from "*"
    boolean trimmed = slice.size() != payloadIds.size();
    CrossrefClient.Page page = crossref.works(CrossrefClient.filter(date, slice),
        cursor == null || trimmed ? "*" : cursor);

    int seen = 0;
    int created = 0;
    int skipped = 0;
    int placeholders = 0;
    boolean[] openAlexDown = {false}; // one outage ends the OpenAlex lookups of this page
    for (JsonNode item : page.items()) {
      WorkRecord rec;
      try {
        rec = CrossrefWorks.parse(item);
      } catch (RuntimeException e) {
        LOG.warn("Skipping an unreadable Crossref item {}: {}", item.path("DOI").asString(""), e.toString());
        continue;
      }
      if (rec.year() != null && rec.year() < firstYear) {
        skipped++; // not news and not worth the full-text effort: Garrulus follows works from its first year on
        continue;
      }
      if (TitleText.isPlaceholder(rec.title())) {
        // a DOI minted before the article is ready; the real deposit is indexed again and listed on its day
        placeholders++;
        continue;
      }
      seen++;
      Long sourceId = null;
      for (String i : CrossrefWorks.issns(item)) {
        sourceId = bySource.get(i);
        if (sourceId != null) break;
      }
      if (store(rec, CrossrefWorks.texts(item), CrossrefWorks.latestPublished(item), sourceId, byOpenalexId,
          openAlexDown)) created++;
    }
    runs.addProgress(runId, 1, seen, created);
    LOG.info("Crossref harvest of {}, batch {}: {} works seen, {} created, {} skipped (published before {}), "
        + "{} placeholders skipped", date, batch, seen, created, skipped, firstYear, placeholders);

    if (!page.last() && page.nextCursor() != null) {
      continuation(task, date, batch, page.nextCursor(), slice, null, runId, WorksPager.pos(page.nextCursor(), 1));
    } else if (issns.stream().anyMatch(i -> i.compareTo(slice.getLast()) > 0)) {
      // the next batch starts after the last ISSN of this one and fixes its ids on its first page
      continuation(task, date, batch + 1, null, List.of(), slice.getLast(), runId, "start");
    } else {
      runs.setState(runId, "DONE", null);
    }
  }

  /**
   * {@code crossrefLatest}: the latest day Crossref's (possibly partial) date allows, for the origin test.
   * {@code openAlexDown[0]} is set by an OpenAlex outage and skips the lookups of the rest of the page. Returns whether a
   * new work was created.
   */
  private boolean store(WorkRecord rec, List<TextIn> texts, @Nullable LocalDate crossrefLatest, @Nullable Long sourceId,
      Map<String, Long> bySourceOpenalexId, boolean[] openAlexDown) {
    String doi = rec.doi();
    Work known = works.findByDoi(doi);
    if (known != null) {
      // the Crossref layer saw the work; it only brings a JATS abstract when the work has none (or a feed's, which
      // every other source replaces)
      String jats = known.abstractJats() == null || WorkUpsert.FEED_JATS.equals(known.abstractJatsSource())
          ? rec.abstractJats() : null;
      // its PDF links are candidates too, whoever created the work
      // its licence fills a missing one (merge ranks) and its values are kept with the work
      pager.store(jatsOnly(doi, jats, rec.license()), Layer.CROSSREF, CrossrefWorks.identifiers(rec), TaskPriority.LIVE,
          null, null, List.of(), null, null, rec.pdfCandidates(), Map.of(Layer.CROSSREF, rec.licenceValues()));
      return false;
    }
    Optional<JsonNode> oa = Optional.empty();
    if (!openAlexDown[0]) {
      try {
        oa = openAlex.work("doi:" + doi);
      } catch (RuntimeException e) {
        // OpenAlex is only an enrichment: the Crossref record is stored on its own and OPENALEX_RECHECK merges later
        if (TaskDispatcher.budgetCause(e) != null) {
          LOG.info("OpenAlex lookup of {} deferred to the re-check: {}", doi, e.getMessage());
        } else if (HarvestOutage.retryable(e) != null) {
          LOG.warn("OpenAlex is down ({}); the rest of the page is stored from Crossref and enriched by the re-check",
              e.getMessage());
          openAlexDown[0] = true;
        } else {
          throw e;
        }
      }
    }
    if (oa.isPresent()) {
      try {
        WorkRecord full = OpenAlexWorks.parse(oa.get()).with(rec.abstractJats(), doi);
        if (TitleText.isPlaceholder(full.title())) {
          // OpenAlex has not caught up with the publisher's real deposit: Crossref's goes in, the re-check merges later
          LOG.info("OpenAlex still has the placeholder title \"{}\" for {}, using the Crossref metadata", full.title(),
              doi);
        } else {
          Long oaSource = full.sourceOpenalexId() == null ? null : bySourceOpenalexId.get(full.sourceOpenalexId());
          String origin = origin(full.publicationDate() != null ? full.publicationDate() : crossrefLatest);
          // the metadata is OpenAlex's, so the record enters under that layer
          return pager.store(full.toWork(oaSource != null ? oaSource : sourceId, origin), Layer.OPENALEX,
              CrossrefWorks.identifiers(full), priority(origin), Layer.CROSSREF, null, texts, null, null,
              Stream.concat(rec.pdfCandidates().stream(), full.pdfCandidates().stream()).toList(),
              Map.of(Layer.OPENALEX, full.licenceValues(), Layer.CROSSREF, rec.licenceValues()));
        }
      } catch (IllegalArgumentException | IllegalStateException e) {
        LOG.warn("Unreadable OpenAlex record for {}, using the Crossref metadata: {}", doi, e.toString());
      }
    }
    String origin = origin(crossrefLatest);
    return pager.store(rec.toWork(sourceId, origin), Layer.CROSSREF, CrossrefWorks.identifiers(rec), priority(origin), null, null,
        texts, null, null, rec.pdfCandidates(), Map.of(Layer.CROSSREF, rec.licenceValues()));
  }

  /**
   * The index-date listing also returns DOIs whose metadata merely changed. A new work published more than
   * {@value OpenAlexHarvestHandler#LIVE_DAYS} days before today (UTC) is not news: BACKFILL. Recent and undated works
   * are LIVE. A partial Crossref date is passed as its latest possible day ({@link CrossrefWorks#latestPublished}).
   */
  String origin(@Nullable LocalDate publicationDate) {
    LocalDate oldest = LocalDate.now(clock.withZone(ZoneOffset.UTC)).minusDays(OpenAlexHarvestHandler.LIVE_DAYS);
    return publicationDate != null && publicationDate.isBefore(oldest) ? "BACKFILL" : "LIVE";
  }

  private static TaskPriority priority(String origin) {
    return "LIVE".equals(origin) ? TaskPriority.LIVE : TaskPriority.BACKFILL;
  }

  static Work jatsOnly(String doi, @Nullable String jats, @Nullable String license) {
    return new Work(null, null, doi, null, null, null, null, null, null, null, null, null, null, null, license, null,
        null, null, null, null, null, null, null, null, null, null, jats, null, null, null, null,
        jats == null ? null : "CROSSREF", null);
  }

  private void continuation(Task task, LocalDate date, int batch, @Nullable String cursor, List<String> ids,
      @Nullable String after, long runId, String pos) {
    queue.enqueue(TYPE, payload(date, batch, cursor, ids, after, runId, false), task.priority(), key(date, batch, pos));
  }

  private static String payload(LocalDate date, int batch, @Nullable String cursor, List<String> ids,
      @Nullable String after, long runId, boolean resumed) {
    Map<String, Object> m = WorksPager.map();
    m.put("date", date.toString());
    m.put("batch", batch);
    m.put("cursor", cursor);
    if (!ids.isEmpty()) m.put("ids", ids);
    if (after != null) m.put("after", after);
    m.put("runId", runId);
    if (resumed) m.put("resumed", true);
    return WorksPager.json(m);
  }

  static String key(LocalDate date, int batch, String pos) {
    return "harvest:crossref:" + date + ":" + batch + ":" + pos;
  }
}

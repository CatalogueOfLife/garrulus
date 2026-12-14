package org.catalogueoflife.garrulus.search.query;

import co.elastic.clients.elasticsearch.ElasticsearchClient;
import co.elastic.clients.elasticsearch._types.ElasticsearchException;
import co.elastic.clients.elasticsearch._types.ShardStatistics;
import co.elastic.clients.elasticsearch._types.SortOptions;
import co.elastic.clients.elasticsearch._types.SortOrder;
import co.elastic.clients.elasticsearch._types.aggregations.Aggregate;
import co.elastic.clients.elasticsearch._types.aggregations.Aggregation;
import co.elastic.clients.elasticsearch._types.aggregations.LongTermsBucket;
import co.elastic.clients.elasticsearch._types.aggregations.StringTermsBucket;
import co.elastic.clients.elasticsearch._types.query_dsl.Query;
import co.elastic.clients.elasticsearch.core.SearchRequest;
import co.elastic.clients.elasticsearch.core.SearchResponse;
import co.elastic.clients.elasticsearch.core.search.Hit;
import java.io.IOException;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;
import org.catalogueoflife.garrulus.search.SearchUnavailableException;
import org.catalogueoflife.garrulus.store.lang.LanguageYear;
import org.catalogueoflife.garrulus.store.names.YearCount;
import org.catalogueoflife.garrulus.store.search.FacetCount;
import org.catalogueoflife.garrulus.store.search.WorkFilter;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * The public work search on Elasticsearch: the list with its total and facets, the journal page's year and language
 * counts, and the feeds. The filter is {@link FilterQueries}, which agrees with the SQL filter
 * ({@code SearchMapper.workMatches}); the order is the SQL list's (list date descending, undated last, id descending).
 *
 * <p>Every failure (no answer, an error, a missing alias or index, a shard that failed) throws
 * {@link SearchUnavailableException}, at most one WARN a minute saying why (never the query): a partial answer would
 * show a wrong total or wrong facets.
 */
public class WorkSearch {

  private static final Logger LOG = LoggerFactory.getLogger(WorkSearch.class);

  /** The facets a page can ask for, in the order {@code SearchMapper.FACETS} declares them. */
  public static final List<String> FACETS = List.of("code", "taxgroup", "level", "year", "source", "hasActs",
      "hasNames", "language", "mentionedIn");

  private static final long WARN_EVERY_MS = 60_000;
  private static final int ALL_YEARS = 1000;
  private static final int ALL_LANGUAGES = 1000;
  private static final String DAY_FORMAT = "strict_date_optional_time";
  private static final String MENTIONED_IN = "mentionedIn";
  /** The aggregation of the filter's works that holds the other facets when {@code mentionedIn} is asked. */
  private static final String FILTERED = "_filtered";

  public record SearchResult(long total, List<Long> ids, Map<String, List<FacetCount>> facets) {}

  private final ElasticsearchClient client;
  private final String target;
  private final Clock clock;
  private final FilterQueries queries;
  private final Facets facets;
  private final AtomicLong lastWarn = new AtomicLong(Long.MIN_VALUE);

  /** @param target the alias (or index) to search */
  public WorkSearch(ElasticsearchClient client, JournalFacts facts, String target) {
    this(client, facts, target, Clock.systemUTC());
  }

  WorkSearch(ElasticsearchClient client, JournalFacts facts, String target, Clock clock) {
    this.client = client;
    this.target = target;
    this.clock = clock;
    this.queries = new FilterQueries(facts);
    this.facets = new Facets(queries, facts);
  }

  /**
   * One page of the list ({@code limit} works from {@code offset}; offset plus limit at most the index's
   * {@code max_result_window}, 10,100), the total and the facets asked for, in the order asked.
   *
   * @throws IllegalArgumentException for a facet not in {@link #FACETS}
   */
  public SearchResult page(WorkFilter f, int limit, int offset, List<String> facetNames) {
    LinkedHashSet<String> asked = asked(facetNames);
    SearchResponse<Void> resp = search(pageRequest(f, limit, offset, asked));
    Map<String, List<FacetCount>> out = new LinkedHashMap<>();
    if (asked.contains(MENTIONED_IN)) {
      for (String facet : asked) {
        Aggregate a = facet.equals(MENTIONED_IN) ? aggregate(resp, facet)
            : aggregate(resp, FILTERED).filter().aggregations().get(facet);
        out.put(facet, facets.read(facet, a));
      }
    } else {
      for (String facet : asked) out.put(facet, facets.read(facet, aggregate(resp, facet)));
    }
    long total = resp.hits().total() == null ? 0 : resp.hits().total().value();
    return new SearchResult(total, ids(resp), out);
  }

  private static LinkedHashSet<String> asked(List<String> facetNames) {
    LinkedHashSet<String> asked = new LinkedHashSet<>(facetNames);
    for (String facet : asked) {
      if (!FACETS.contains(facet)) throw new IllegalArgumentException("unknown facet " + facet);
    }
    return asked;
  }

  /**
   * The request of a page. Without the {@code mentionedIn} facet the query is the filter and the facets count its works.
   * With it, the query is the union of the filter and its three part filters: the bucket of a part counts the works of
   * the filter with that part alone, which need not be works of the filter ({@code hasActs=false} with a taxon excludes
   * an act on a name of it anywhere, the part filter only one in that part), and so reads only works the query reaches,
   * never the whole index. The filter then goes to {@code post_filter} (hits and total) and to one {@code filter}
   * aggregation holding the other facets.
   */
  SearchRequest pageRequest(WorkFilter f, int limit, int offset, Collection<String> asked) {
    Query filter = queries.of(f);
    Map<String, Aggregation> aggs = new LinkedHashMap<>();
    Query query;
    Query postFilter;
    if (asked.contains(MENTIONED_IN)) {
      List<Query> union = new ArrayList<>();
      union.add(filter);
      for (String p : Facets.parts()) union.add(facets.partQuery(f, p));
      query = Query.of(q -> q.bool(b -> b.filter(FilterQueries.or(union))));
      postFilter = filter;
      Map<String, Aggregation> others = new LinkedHashMap<>();
      for (String facet : asked) {
        if (!facet.equals(MENTIONED_IN)) others.put(facet, facets.aggregation(facet, f));
      }
      if (!others.isEmpty()) aggs.put(FILTERED, Aggregation.of(a -> a.filter(filter).aggregations(others)));
      aggs.put(MENTIONED_IN, facets.aggregation(MENTIONED_IN, f));
    } else {
      query = filter;
      postFilter = null;
      for (String facet : asked) aggs.put(facet, facets.aggregation(facet, f));
    }
    return SearchRequest.of(s -> s.index(target)
        .query(query)
        .postFilter(postFilter)
        .aggregations(aggs)
        .sort(listOrder())
        .from(offset)
        .size(limit)
        .trackTotalHits(t -> t.enabled(true))
        .allowPartialSearchResults(false)
        .source(x -> x.fetch(false)));
  }

  /** Listed works per publication year (without a year left out), ascending: the journal page's chart. */
  public List<YearCount> yearCounts(WorkFilter f) {
    SearchResponse<Void> resp = search(SearchRequest.of(s -> s.index(target)
        .query(queries.of(f))
        .aggregations("years", a -> a.terms(t -> t.field("year").size(ALL_YEARS)))
        .size(0)
        .allowPartialSearchResults(false)));
    List<YearCount> out = new ArrayList<>();
    for (LongTermsBucket b : aggregate(resp, "years").lterms().buckets().array()) {
      out.add(new YearCount((int) b.key(), b.docCount()));
    }
    out.sort(Comparator.comparingInt(YearCount::year));
    return out;
  }

  /**
   * The feed's works, newest first by the time they were first indexed (else first seen), then id: the filter, a name
   * outside the references, a publication date (else the UTC day first seen) from {@code windowDays} ago to 7 days ahead,
   * and an undated work's year not before the window's.
   */
  public List<Long> feed(WorkFilter f, int windowDays, int limit) {
    LocalDate today = LocalDate.now(clock.withZone(ZoneOffset.UTC));
    LocalDate from = today.minusDays(windowDays);
    LocalDate to = today.plusDays(7);
    List<Query> all = new ArrayList<>();
    all.add(queries.of(f));
    if (f.name() != null) {
      all.add(FilterQueries.nested(FilterQueries.term(FilterQueries.NAMES + ".name", f.name().toString())));
    }
    Query dated = days("publicationDate", from, to);
    Query undated = FilterQueries.and(List.of(FilterQueries.not(exists("publicationDate")), days("firstSeen", from, to)));
    all.add(FilterQueries.or(List.of(dated, undated)));
    int fromYear = from.getYear();
    all.add(FilterQueries.or(List.of(exists("publicationDate"), FilterQueries.not(exists("year")),
        Query.of(q -> q.range(r -> r.number(n -> n.field("year").gte((double) fromYear)))))));
    SearchResponse<Void> resp = search(SearchRequest.of(s -> s.index(target)
        .query(FilterQueries.and(all))
        .sort(List.of(desc("feedDate"), desc("id")))
        .size(limit)
        .trackTotalHits(t -> t.enabled(false))
        .allowPartialSearchResults(false)
        .source(x -> x.fetch(false))));
    return ids(resp);
  }

  /**
   * A journal's listed works per decided language ({@code ''} for none) and year (without a year left out), ordered by
   * year, works descending, language: {@code StatsMapper.sourceLanguages}.
   */
  public List<LanguageYear> sourceLanguages(long sourceId) {
    Aggregation languages = Aggregation.of(a -> a.terms(t -> t.field("language").missing("").size(ALL_LANGUAGES)));
    SearchResponse<Void> resp = search(SearchRequest.of(s -> s.index(target)
        .query(FilterQueries.term("source", Long.toString(sourceId)))
        .aggregations("years", a -> a.terms(t -> t.field("year").size(ALL_YEARS))
            .aggregations("languages", languages))
        .size(0)
        .allowPartialSearchResults(false)));
    List<LanguageYear> out = new ArrayList<>();
    for (LongTermsBucket y : aggregate(resp, "years").lterms().buckets().array()) {
      for (StringTermsBucket l : y.aggregations().get("languages").sterms().buckets().array()) {
        out.add(new LanguageYear(l.key().stringValue(), (int) y.key(), l.docCount()));
      }
    }
    out.sort(Comparator.comparingInt(LanguageYear::year)
        .thenComparing(Comparator.comparingLong(LanguageYear::works).reversed())
        .thenComparing(LanguageYear::language));
    return out;
  }

  /** A failed shard leaves the totals and facets partial: never served. */
  static void checkShards(ShardStatistics shards) {
    if (shards != null && shards.failed().longValue() > 0) {
      throw new SearchUnavailableException(shards.failed() + " of " + shards.total() + " shards failed");
    }
  }

  private SearchResponse<Void> search(SearchRequest req) {
    SearchResponse<Void> resp;
    try {
      resp = client.search(req, Void.class);
    } catch (ElasticsearchException e) {
      // status and type only: the reason of a rejected query may quote it
      throw unavailable("search failed: " + e.status() + " " + (e.error() == null ? "" : e.error().type()), e);
    } catch (IOException | RuntimeException e) {
      throw unavailable("search failed: " + e.getClass().getSimpleName() + " " + e.getMessage(), e);
    }
    try {
      checkShards(resp.shards());
    } catch (SearchUnavailableException e) {
      warn(e.getMessage());
      throw e;
    }
    if (resp.timedOut()) throw unavailable("search timed out", null);
    return resp;
  }

  private SearchUnavailableException unavailable(String reason, Throwable cause) {
    warn(reason);
    return new SearchUnavailableException(reason, cause);
  }

  /** At most one WARN a minute: an outage fails every request. */
  private void warn(String reason) {
    long now = clock.millis();
    long last = lastWarn.get();
    if ((last == Long.MIN_VALUE || now - last >= WARN_EVERY_MS) && lastWarn.compareAndSet(last, now)) {
      LOG.warn("Search unavailable: {}", reason);
    }
  }

  private static Aggregate aggregate(SearchResponse<Void> resp, String name) {
    Aggregate a = resp.aggregations().get(name);
    if (a == null) throw new IllegalStateException("aggregation " + name + " missing from the answer");
    return a;
  }

  private static List<Long> ids(SearchResponse<Void> resp) {
    List<Long> ids = new ArrayList<>();
    for (Hit<Void> h : resp.hits().hits()) ids.add(Long.parseLong(h.id()));
    return ids;
  }

  /** The SQL list order: the list date descending, undated works last, then the id descending. */
  private static List<SortOptions> listOrder() {
    return List.of(SortOptions.of(o -> o.field(x -> x.field("listDate").order(SortOrder.Desc).missing("_last"))),
        desc("id"));
  }

  private static SortOptions desc(String field) {
    return SortOptions.of(o -> o.field(x -> x.field(field).order(SortOrder.Desc)));
  }

  /** The UTC days {@code from} to {@code to}, both included. */
  private static Query days(String field, LocalDate from, LocalDate to) {
    String start = from + "T00:00:00Z";
    String end = to.plusDays(1) + "T00:00:00Z";
    return Query.of(q -> q.range(r -> r.date(d -> d.field(field).gte(start).lt(end).format(DAY_FORMAT))));
  }

  private static Query exists(String field) {
    return Query.of(q -> q.exists(e -> e.field(field)));
  }
}

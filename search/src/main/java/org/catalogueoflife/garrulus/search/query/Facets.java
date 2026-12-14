package org.catalogueoflife.garrulus.search.query;

import co.elastic.clients.elasticsearch._types.SortOrder;
import co.elastic.clients.elasticsearch._types.aggregations.Aggregate;
import co.elastic.clients.elasticsearch._types.aggregations.Aggregation;
import co.elastic.clients.elasticsearch._types.aggregations.Buckets;
import co.elastic.clients.elasticsearch._types.aggregations.FiltersBucket;
import co.elastic.clients.elasticsearch._types.aggregations.LongTermsBucket;
import co.elastic.clients.elasticsearch._types.aggregations.StringTermsBucket;
import co.elastic.clients.elasticsearch._types.query_dsl.Query;
import co.elastic.clients.util.NamedValue;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.catalogueoflife.garrulus.store.search.FacetCount;
import org.catalogueoflife.garrulus.store.search.WorkFilter;

/**
 * The facets of the work search as aggregations of one request, read back as {@link FacetCount}s the way
 * {@code SearchMapper.facetRows} gives them: zero counts dropped, count descending, then the value as text, at most 100.
 * {@code mentionedIn} is the exception: TITLE, ABSTRACT and BODY, in that order, zeros included.
 */
final class Facets {

  static final int MAX_VALUES = 100;
  /** More than any facet but {@code source} has values, so Java sorts complete counts. */
  private static final int ALL = 1000;
  private static final List<String> PARTS = List.of("TITLE", "ABSTRACT", "BODY");
  private static final List<String> LEVELS = List.of("TAXONOMIC", "SPECIES", "BROAD");
  /** The bucket key of the facet value {@code ''} (works of a journal without a measured level, or of none). */
  private static final String NO_LEVEL = "NONE";

  private final FilterQueries queries;
  private final JournalFacts facts;

  Facets(FilterQueries queries, JournalFacts facts) {
    this.queries = queries;
    this.facts = facts;
  }

  /** The aggregation of one facet of the filter, named as the facet. */
  Aggregation aggregation(String facet, WorkFilter f) {
    return switch (facet) {
      case "code" -> terms("codes", null);
      case "taxgroup" -> terms("taxgroups", "");
      case "language" -> terms("language", "");
      case "year" -> terms("year", null);
      case "hasNames" -> terms("hasNames", null);
      case "source" -> Aggregation.of(a -> a.terms(t -> t.field("source").size(MAX_VALUES).shardSize(65536)
          .order(List.of(NamedValue.of("_count", SortOrder.Desc), NamedValue.of("_key", SortOrder.Asc)))));
      case "hasActs" -> f.actTarget()
          ? filters(Map.of("true", queries.actsOnNames(f), "false", FilterQueries.not(queries.actsOnNames(f))))
          : terms("hasActs", null);
      case "level" -> {
        Map<String, Query> buckets = new LinkedHashMap<>();
        for (String l : LEVELS) buckets.put(l, queries.sourceIn(facts.levelIds(l)));
        buckets.put(NO_LEVEL, FilterQueries.not(queries.sourceIn(queries.measuredIds())));
        yield filters(buckets);
      }
      // each part counts the works the filter with that part alone lists, whatever the request's own parts; it runs
      // over the union of the four filters (WorkSearch.page), which holds every bucket, so each count is exact
      case "mentionedIn" -> {
        Map<String, Query> buckets = new LinkedHashMap<>();
        for (String p : PARTS) buckets.put(p, partQuery(f, p));
        yield filters(buckets);
      }
      default -> throw new IllegalArgumentException("unknown facet " + facet);
    };
  }

  /** The filter with this part alone, as its own mentionedIn: what the facet's bucket of the part counts. */
  Query partQuery(WorkFilter f, String part) {
    return queries.of(f.withMentionedIn(List.of(part)));
  }

  static List<String> parts() {
    return PARTS;
  }

  /** The facet's counts from its aggregation in the response. */
  List<FacetCount> read(String facet, Aggregate a) {
    if (facet.equals("mentionedIn")) {
      Map<String, FiltersBucket> buckets = a.filters().buckets().keyed();
      return PARTS.stream().map(p -> new FacetCount(p, buckets.get(p).docCount())).toList();
    }
    List<FacetCount> counts = new ArrayList<>();
    if (a.isFilters()) {
      for (var e : a.filters().buckets().keyed().entrySet()) {
        String value = facet.equals("level") && e.getKey().equals(NO_LEVEL) ? "" : e.getKey();
        counts.add(new FacetCount(value, e.getValue().docCount()));
      }
    } else if (a.isSterms()) {
      for (StringTermsBucket b : a.sterms().buckets().array()) {
        counts.add(new FacetCount(b.key().stringValue(), b.docCount()));
      }
    } else if (a.isLterms()) {
      // a boolean field answers 1/0 with "true"/"false" as key_as_string; a number field its number
      for (LongTermsBucket b : a.lterms().buckets().array()) {
        counts.add(new FacetCount(b.keyAsString() != null ? b.keyAsString() : Long.toString(b.key()), b.docCount()));
      }
    } else if (!a.isUmterms()) {
      throw new IllegalStateException("facet " + facet + " came back as " + a._kind());
    }
    return counts.stream().filter(c -> c.count() > 0)
        .sorted(Comparator.comparingLong(FacetCount::count).reversed().thenComparing(FacetCount::value))
        .limit(MAX_VALUES).toList();
  }

  private static Aggregation terms(String field, String missing) {
    return Aggregation.of(a -> a.terms(t -> {
      t.field(field).size(ALL);
      if (missing != null) t.missing(missing);
      return t;
    }));
  }

  private static Aggregation filters(Map<String, Query> buckets) {
    return Aggregation.of(a -> a.filters(x -> x.filters(Buckets.of(b -> b.keyed(buckets)))));
  }
}

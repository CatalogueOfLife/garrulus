package org.catalogueoflife.garrulus.search.query;

import static org.assertj.core.api.Assertions.assertThat;

import co.elastic.clients.json.JsonpUtils;
import co.elastic.clients.json.jackson.Jackson3JsonpMapper;
import java.util.List;
import org.catalogueoflife.garrulus.store.search.JournalFactRow;
import org.catalogueoflife.garrulus.store.search.WorkFilter;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * The shape of a page's request: the {@code mentionedIn} facet must count only the works the query reaches (the union
 * of the filter and its three part filters), never every document of the index.
 */
class WorkSearchRequestTest {

  private static final JsonMapper JSON = JsonMapper.builder().build();

  private final WorkSearch search = new WorkSearch(null,
      new JournalFacts(() -> List.of(new JournalFactRow(1, "TAXONOMIC", List.of(), null, null)), new MutableClock()),
      "garrulus-works-v1");

  private JsonNode request(WorkFilter f, List<String> facets) {
    String json = JsonpUtils.toJsonString(search.pageRequest(f, 20, 0, facets), new Jackson3JsonpMapper());
    return JSON.readTree(json);
  }

  @Test
  void withTheMentionedInFacetTheQueryIsTheUnionAndTheFilterThePostFilter() {
    WorkFilter f = WorkFilter.builder().source(7L).mentionedIn(List.of("TITLE")).build();
    JsonNode req = request(f, WorkSearch.FACETS);

    assertThat(req.toString()).doesNotContain("\"global\"");
    // the query: one filter clause, the should of the filter and the three part filters
    JsonNode union = req.at("/query/bool/filter");
    union = union.isArray() ? union.get(0) : union;
    assertThat(union.at("/bool/should")).hasSize(4);
    assertThat(union.at("/bool/minimum_should_match").asString()).isEqualTo("1");
    // hits and total: the filter
    assertThat(req.has("post_filter")).isTrue();
    // the other facets inside one filter aggregation of the filter, mentionedIn beside it
    JsonNode aggs = req.get("aggregations");
    assertThat(aggs.propertyNames()).containsExactlyInAnyOrder("_filtered", "mentionedIn");
    assertThat(aggs.at("/_filtered/filter")).isEqualTo(req.get("post_filter"));
    assertThat(aggs.at("/_filtered/aggregations").propertyNames()).containsExactlyInAnyOrderElementsOf(
        WorkSearch.FACETS.stream().filter(x -> !x.equals("mentionedIn")).toList());
    assertThat(aggs.at("/mentionedIn/filters/filters").propertyNames()).containsExactly("TITLE", "ABSTRACT", "BODY");
  }

  @Test
  void withoutItTheQueryIsTheFilter() {
    WorkFilter f = WorkFilter.builder().source(7L).mentionedIn(List.of("TITLE")).build();
    JsonNode req = request(f, List.of("code", "level"));

    assertThat(req.toString()).doesNotContain("\"global\"");
    assertThat(req.has("post_filter")).isFalse();
    assertThat(req.get("aggregations").propertyNames()).containsExactly("code", "level");
    JsonNode only = request(f, List.of("mentionedIn"));
    assertThat(only.toString()).doesNotContain("\"global\"");
    assertThat(only.get("aggregations").propertyNames()).containsExactly("mentionedIn");
    assertThat(only.has("post_filter")).isTrue();
  }
}

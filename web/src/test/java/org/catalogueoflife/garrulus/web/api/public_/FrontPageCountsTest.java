package org.catalogueoflife.garrulus.web.api.public_;

import static org.assertj.core.api.Assertions.assertThat;

import java.lang.reflect.Proxy;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import org.catalogueoflife.garrulus.store.search.FacetCount;
import org.catalogueoflife.garrulus.store.search.SearchMapper;
import org.catalogueoflife.garrulus.store.search.WorkFilter;
import org.junit.jupiter.api.Test;

class FrontPageCountsTest {

  final AtomicLong now = new AtomicLong(1_000);
  final AtomicInteger counts = new AtomicInteger();
  final AtomicInteger facets = new AtomicInteger();

  /** A mapper whose count grows by one per call and whose facet answers one row; anything else fails. */
  final SearchMapper search = (SearchMapper) Proxy.newProxyInstance(SearchMapper.class.getClassLoader(),
      new Class<?>[] {SearchMapper.class}, (proxy, method, args) -> {
        assertThat(args[0]).isEqualTo(FrontPageCounts.UNFILTERED);
        return switch (method.getName()) {
          case "count" -> (long) counts.incrementAndGet();
          case "facet" -> {
            facets.incrementAndGet();
            yield List.of(new FacetCount((String) args[1], 5));
          }
          default -> throw new UnsupportedOperationException(method.getName());
        };
      });

  @Test
  void keepsTheUnfilteredFiguresForTheTtl() {
    FrontPageCounts front = new FrontPageCounts(search, Duration.ofMinutes(10), now::get);

    assertThat(front.count()).isEqualTo(1);
    now.addAndGet(Duration.ofMinutes(9).toNanos());
    assertThat(front.count()).isEqualTo(1);
    assertThat(front.facet("code")).containsExactly(new FacetCount("code", 5));
    assertThat(front.facet("code")).containsExactly(new FacetCount("code", 5));
    assertThat(front.facet("language")).containsExactly(new FacetCount("language", 5));
    assertThat(counts).hasValue(1);
    assertThat(facets).hasValue(2); // one per facet

    now.addAndGet(Duration.ofMinutes(2).toNanos()); // past the ten minutes of the count
    assertThat(front.count()).isEqualTo(2);
    assertThat(front.facet("code")).containsExactly(new FacetCount("code", 5)); // stored at minute 9: still fresh
    assertThat(facets).hasValue(2);
  }

  @Test
  void coversOnlyTheUnfilteredSearch() {
    FrontPageCounts front = new FrontPageCounts(search, Duration.ofMinutes(10), now::get);
    assertThat(front.covers(WorkFilter.builder().build())).isTrue();
    assertThat(front.covers(WorkFilter.builder().mentionedIn(List.of()).languages(List.of()).build())).isTrue();
    assertThat(front.covers(WorkFilter.builder().taxgroup("Insects").build())).isFalse();
    assertThat(front.covers(WorkFilter.builder().mentionedIn(List.of("TITLE")).build())).isFalse();
    assertThat(front.covers(WorkFilter.builder().mainSubjectOnly(true).build())).isFalse();
  }

  @Test
  void zeroTtlIsOff() {
    assertThat(new FrontPageCounts(search, Duration.ZERO, now::get).covers(FrontPageCounts.UNFILTERED)).isFalse();
  }
}

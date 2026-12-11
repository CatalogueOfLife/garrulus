package org.catalogueoflife.garrulus.web.api.public_;

import static org.assertj.core.api.Assertions.assertThat;

import java.lang.reflect.Proxy;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import org.catalogueoflife.garrulus.store.search.FacetCount;
import org.catalogueoflife.garrulus.store.search.SearchMapper;
import org.catalogueoflife.garrulus.store.search.WorkFilter;
import org.junit.jupiter.api.Test;

class FrontPageCountsTest {

  static final WorkFilter ALL = FrontPageCounts.UNFILTERED;

  final AtomicLong now = new AtomicLong(1_000);
  final AtomicInteger counts = new AtomicInteger();
  final AtomicInteger facets = new AtomicInteger();

  /** A mapper whose count grows by one per call and whose facet answers one row; anything else fails. */
  final SearchMapper search = (SearchMapper) Proxy.newProxyInstance(SearchMapper.class.getClassLoader(),
      new Class<?>[] {SearchMapper.class}, (proxy, method, args) -> {
        assertThat(args[0]).isIn(ALL, WorkFilter.NAMED);
        return switch (method.getName()) {
          case "count" -> (long) counts.incrementAndGet() + (args[0].equals(WorkFilter.NAMED) ? 100 : 0);
          case "facet" -> {
            facets.incrementAndGet();
            yield List.of(new FacetCount((String) args[1], 5));
          }
          default -> throw new UnsupportedOperationException(method.getName());
        };
      });

  /** Refreshes queued here run only when the test says so. */
  final List<Runnable> refreshes = new ArrayList<>();

  FrontPageCounts front(Duration ttl) {
    return new FrontPageCounts(search, ttl, now::get, refreshes::add);
  }

  @Test
  void keepsTheUnfilteredFiguresForTheTtl() {
    FrontPageCounts front = front(Duration.ofMinutes(10));

    assertThat(front.count(ALL)).isEqualTo(1);
    now.addAndGet(Duration.ofMinutes(9).toNanos());
    assertThat(front.count(ALL)).isEqualTo(1);
    assertThat(front.facet(ALL, "code")).containsExactly(new FacetCount("code", 5));
    assertThat(front.facet(ALL, "code")).containsExactly(new FacetCount("code", 5));
    assertThat(front.facet(ALL, "language")).containsExactly(new FacetCount("language", 5));
    assertThat(counts).hasValue(1);
    assertThat(facets).hasValue(2); // one per facet
    assertThat(refreshes).isEmpty(); // nothing stored yet: computed in the request

    now.addAndGet(Duration.ofMinutes(2).toNanos()); // past the ten minutes of the count
    assertThat(front.facet(ALL, "code")).containsExactly(new FacetCount("code", 5)); // stored at minute 9: still fresh
    assertThat(refreshes).isEmpty();
  }

  @Test
  void servesTheStaleFiguresWhileOneRefreshRuns() {
    FrontPageCounts front = front(Duration.ofMinutes(10));
    assertThat(front.count(ALL)).isEqualTo(1);

    now.addAndGet(Duration.ofMinutes(11).toNanos());
    assertThat(front.count(ALL)).as("stale, at once").isEqualTo(1);
    assertThat(front.count(ALL)).isEqualTo(1);
    assertThat(refreshes).as("one refresh, however many requests").hasSize(1);
    assertThat(counts).hasValue(1);

    refreshes.removeFirst().run();
    assertThat(front.count(ALL)).isEqualTo(2);
    assertThat(refreshes).isEmpty();

    now.addAndGet(Duration.ofMinutes(11).toNanos()); // stale again: the next refresh may start
    assertThat(front.count(ALL)).isEqualTo(2);
    assertThat(refreshes).hasSize(1);
  }

  @Test
  void aFailedRefreshKeepsTheStaleFiguresAndTriesAgain() {
    AtomicInteger calls = new AtomicInteger();
    SearchMapper failing = (SearchMapper) Proxy.newProxyInstance(SearchMapper.class.getClassLoader(),
        new Class<?>[] {SearchMapper.class}, (proxy, method, args) -> {
          if (calls.incrementAndGet() == 2) throw new IllegalStateException("database gone");
          return (long) calls.get();
        });
    FrontPageCounts front = new FrontPageCounts(failing, Duration.ofMinutes(10), now::get, refreshes::add);
    assertThat(front.count(ALL)).isEqualTo(1);

    now.addAndGet(Duration.ofMinutes(11).toNanos());
    assertThat(front.count(ALL)).isEqualTo(1);
    refreshes.removeFirst().run(); // fails: logged, the stale figure stays
    assertThat(front.count(ALL)).isEqualTo(1);
    refreshes.removeFirst().run(); // the request above queued the next try
    assertThat(front.count(ALL)).isEqualTo(3);
  }

  @Test
  void aRefreshTheExecutorRefusesLeavesTheStaleFigures() {
    FrontPageCounts front = new FrontPageCounts(search, Duration.ofMinutes(10), now::get, r -> {
      throw new java.util.concurrent.RejectedExecutionException("shut down");
    });
    assertThat(front.count(ALL)).isEqualTo(1);
    now.addAndGet(Duration.ofMinutes(11).toNanos());
    assertThat(front.count(ALL)).isEqualTo(1);
    assertThat(front.count(ALL)).isEqualTo(1);
  }

  @Test
  void keepsTheNamedFiguresApart() {
    FrontPageCounts front = front(Duration.ofMinutes(10));
    assertThat(front.count(ALL)).isEqualTo(1);
    assertThat(front.count(WorkFilter.NAMED)).isEqualTo(102);
    assertThat(front.count(ALL)).isEqualTo(1);
    assertThat(front.count(WorkFilter.NAMED)).isEqualTo(102);
    assertThat(front.facet(WorkFilter.NAMED, "code")).containsExactly(new FacetCount("code", 5));
    assertThat(front.facet(ALL, "code")).containsExactly(new FacetCount("code", 5));
    assertThat(counts).hasValue(2);
    assertThat(facets).hasValue(2);
  }

  @Test
  void coversOnlyTheUnfilteredAndTheNamedSearch() {
    FrontPageCounts front = front(Duration.ofMinutes(10));
    assertThat(front.covers(WorkFilter.builder().build())).isTrue();
    assertThat(front.covers(WorkFilter.builder().hasNames(true).build())).isTrue();
    assertThat(front.covers(WorkFilter.builder().hasNames(false).build())).isFalse();
    assertThat(front.covers(WorkFilter.builder().hasNames(true).hasActs(true).build())).isFalse();
    assertThat(front.covers(WorkFilter.builder().mentionedIn(List.of()).languages(List.of()).build())).isTrue();
    assertThat(front.covers(WorkFilter.builder().taxgroup("Insects").build())).isFalse();
    assertThat(front.covers(WorkFilter.builder().mentionedIn(List.of("TITLE")).build())).isFalse();
    assertThat(front.covers(WorkFilter.builder().mainSubjectOnly(true).build())).isFalse();
  }

  @Test
  void zeroTtlIsOff() {
    assertThat(front(Duration.ZERO).covers(FrontPageCounts.UNFILTERED)).isFalse();
  }
}

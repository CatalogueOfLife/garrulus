package org.catalogueoflife.garrulus.web.api.public_;

import jakarta.annotation.PreDestroy;
import java.time.Duration;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.function.LongSupplier;
import java.util.function.Supplier;
import org.catalogueoflife.garrulus.store.search.FacetCount;
import org.catalogueoflife.garrulus.store.search.SearchMapper;
import org.catalogueoflife.garrulus.store.search.WorkFilter;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * The total and the facets of the unfiltered work search (the front page), kept for {@code garrulus.web.front-counts-ttl}
 * (10 minutes; 0 = off). They scan the whole index (about 0.15 s each at 270,000 works), and counts a few minutes old
 * are fine there. The list of works is never cached. A figure not yet known is computed by the first request, and
 * requests for it meanwhile wait for that one query. An expired figure is served as it is while one background
 * refresh computes it again; refreshes run one at a time on a single thread, so the count and the facets expiring
 * together hold one database connection, not seven. A refresh that fails is logged and the stale figure stays until a
 * later request starts the next one. Per instance, in memory.
 */
@Component
public class FrontPageCounts {

  private static final Logger LOG = LoggerFactory.getLogger(FrontPageCounts.class);
  static final WorkFilter UNFILTERED = WorkFilter.builder().build();

  private record Entry(Object value, long expiresAt) {}

  private final SearchMapper search;
  private final long ttlNanos;
  private final LongSupplier nanoTime;
  private final Executor refresher;
  private final ConcurrentHashMap<String, Entry> entries = new ConcurrentHashMap<>();
  private final ConcurrentHashMap<String, Object> locks = new ConcurrentHashMap<>();
  /** Keys whose refresh is queued or running. */
  private final Set<String> refreshing = ConcurrentHashMap.newKeySet();
  private final ExecutorService owned;

  @Autowired
  public FrontPageCounts(SearchMapper search, @Value("${garrulus.web.front-counts-ttl:10m}") Duration ttl) {
    this(search, ttl, System::nanoTime,
        Executors.newSingleThreadExecutor(Thread.ofVirtual().name("front-page-counts").factory()));
  }

  FrontPageCounts(SearchMapper search, Duration ttl, LongSupplier nanoTime, Executor refresher) {
    this.search = search;
    this.ttlNanos = ttl.toNanos();
    this.nanoTime = nanoTime;
    this.refresher = refresher;
    this.owned = refresher instanceof ExecutorService es ? es : null;
  }

  @PreDestroy
  void stop() {
    if (owned != null) owned.shutdownNow();
  }

  /** Whether the filter is the unfiltered search, whose figures this keeps. */
  boolean covers(WorkFilter f) {
    return ttlNanos > 0 && UNFILTERED.equals(f);
  }

  long count() {
    return get("count", () -> search.count(UNFILTERED));
  }

  List<FacetCount> facet(String name) {
    return get("facet:" + name, () -> search.facet(UNFILTERED, name));
  }

  @SuppressWarnings("unchecked")
  private <T> T get(String key, Supplier<T> load) {
    Entry e = entries.get(key);
    if (e == null) {
      synchronized (locks.computeIfAbsent(key, k -> new Object())) {
        e = entries.get(key);
        if (e == null) {
          T v = load.get();
          entries.put(key, new Entry(v, nanoTime.getAsLong() + ttlNanos));
          return v;
        }
      }
    }
    if (nanoTime.getAsLong() - e.expiresAt() >= 0) refresh(key, load);
    return (T) entries.get(key).value(); // the stale value, or the fresh one when the refresh ran at once
  }

  private void refresh(String key, Supplier<?> load) {
    if (!refreshing.add(key)) return; // one refresh per key
    try {
      refresher.execute(() -> {
        try {
          Object v = load.get();
          entries.put(key, new Entry(v, nanoTime.getAsLong() + ttlNanos));
        } catch (RuntimeException ex) {
          LOG.warn("Front page figure {} not refreshed, the stale one stays: {}", key, ex.toString());
        } finally {
          refreshing.remove(key);
        }
      });
    } catch (RejectedExecutionException ex) {
      refreshing.remove(key); // shutting down: the stale figure is served
    }
  }
}

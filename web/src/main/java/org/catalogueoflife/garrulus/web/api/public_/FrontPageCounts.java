package org.catalogueoflife.garrulus.web.api.public_;

import java.time.Duration;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.LongSupplier;
import java.util.function.Supplier;
import org.catalogueoflife.garrulus.store.search.FacetCount;
import org.catalogueoflife.garrulus.store.search.SearchMapper;
import org.catalogueoflife.garrulus.store.search.WorkFilter;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * The total and the facets of the unfiltered work search (the front page), kept for {@code garrulus.web.front-counts-ttl}
 * (10 minutes; 0 = off). They scan the whole index, and counts a few minutes old are fine there. The list of works is
 * never cached. A stale value is computed again by the first request after it expires; requests for the same value meanwhile
 * wait for that one query instead of starting their own. Per instance, in memory.
 */
@Component
public class FrontPageCounts {

  static final WorkFilter UNFILTERED = WorkFilter.builder().build();

  private record Entry(Object value, long expiresAt) {}

  private final SearchMapper search;
  private final long ttlNanos;
  private final LongSupplier nanoTime;
  private final ConcurrentHashMap<String, Entry> entries = new ConcurrentHashMap<>();
  private final ConcurrentHashMap<String, Object> locks = new ConcurrentHashMap<>();

  @Autowired
  public FrontPageCounts(SearchMapper search, @Value("${garrulus.web.front-counts-ttl:10m}") Duration ttl) {
    this(search, ttl, System::nanoTime);
  }

  FrontPageCounts(SearchMapper search, Duration ttl, LongSupplier nanoTime) {
    this.search = search;
    this.ttlNanos = ttl.toNanos();
    this.nanoTime = nanoTime;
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
    if (e != null && nanoTime.getAsLong() - e.expiresAt() < 0) {
      return (T) e.value();
    }
    synchronized (locks.computeIfAbsent(key, k -> new Object())) {
      e = entries.get(key);
      if (e != null && nanoTime.getAsLong() - e.expiresAt() < 0) {
        return (T) e.value();
      }
      T v = load.get();
      entries.put(key, new Entry(v, nanoTime.getAsLong() + ttlNanos));
      return v;
    }
  }
}

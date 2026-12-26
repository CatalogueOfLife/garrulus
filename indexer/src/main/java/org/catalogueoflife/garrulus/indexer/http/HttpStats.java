package org.catalogueoflife.garrulus.indexer.http;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.LongAdder;
import org.catalogueoflife.garrulus.store.stats.HttpStatRow;

/**
 * Where outbound time goes, in memory since the last {@link #drain()}: per limiter key (a host, {@code *.pensoft.net}
 * or {@code channel|host}) the requests, the time spent waiting for the host's slot, the response time, retries and
 * answers by class; per named step (a content route, a top-up) the calls, hits and time. Thread-safe and cheap: only
 * adders, no locks on the request path.
 */
public class HttpStats {

  /** The counters of one limiter key. */
  static final class Host {
    final LongAdder requests = new LongAdder();
    final LongAdder waitNanos = new LongAdder();
    final AtomicLong maxWaitNanos = new AtomicLong();
    final LongAdder timeNanos = new LongAdder();
    final LongAdder retries = new LongAdder();
    final LongAdder ok = new LongAdder(); // 1xx to 3xx
    final LongAdder client = new LongAdder(); // 4xx
    final LongAdder server = new LongAdder(); // 5xx
    final LongAdder io = new LongAdder(); // no answer
    final LongAdder failFast = new LongAdder(); // refused at once: the service is held down, the site paused
  }

  /** The counters of one step. */
  static final class Step {
    final LongAdder calls = new LongAdder();
    final LongAdder hits = new LongAdder();
    final LongAdder timeNanos = new LongAdder();
  }

  public static final String HOST = "HOST";
  public static final String STEP = "STEP";

  private final Map<String, Host> hosts = new ConcurrentHashMap<>();
  private final Map<String, Step> steps = new ConcurrentHashMap<>();

  /** A request was let through by the limiter after {@code wait}. */
  void waited(String key, Duration wait) {
    Host h = host(key);
    long n = Math.max(0, wait.toNanos());
    h.requests.increment();
    h.waitNanos.add(n);
    h.maxWaitNanos.accumulateAndGet(n, Math::max);
  }

  /** An answer with the status ({@code 0}: none, an I/O failure) after {@code nanos} on the wire. */
  void answered(String key, int status, long nanos) {
    Host h = host(key);
    h.timeNanos.add(Math.max(0, nanos));
    if (status == 0) h.io.increment();
    else if (status >= 500) h.server.increment();
    else if (status >= 400) h.client.increment();
    else h.ok.increment();
  }

  /** {@link PoliteHttp#get} asks again (a 429/503, a 5xx, an I/O failure). */
  void retried(String key) {
    host(key).retries.increment();
  }

  /** A request to the key's host was refused at once because its service is held down (not a request on the wire). */
  public void failedFast(String key) {
    host(key).failFast.increment();
  }

  /** One call of a named step (a content route, a top-up), whether it found something, and how long it took. */
  public void step(String name, boolean hit, long nanos) {
    Step s = steps.computeIfAbsent(name, k -> new Step());
    s.calls.increment();
    if (hit) s.hits.increment();
    s.timeNanos.add(Math.max(0, nanos));
  }

  private Host host(String key) {
    return hosts.computeIfAbsent(key, k -> new Host());
  }

  /**
   * The counters since the last snapshot, one row per limiter key ({@code HOST}) and step ({@code STEP}), and resets
   * them: a request in flight may land in either snapshot. Times in milliseconds.
   */
  public List<HttpStatRow> snapshot() {
    Map<String, Host> h = Map.copyOf(hosts);
    Map<String, Step> s = Map.copyOf(steps);
    hosts.clear();
    steps.clear();
    List<HttpStatRow> out = new ArrayList<>();
    h.forEach((k, c) -> out.add(new HttpStatRow(HOST, k, c.requests.sum(), 0, ms(c.waitNanos.sum()),
        ms(c.maxWaitNanos.get()), ms(c.timeNanos.sum()), c.retries.sum(), c.ok.sum(), c.client.sum(), c.server.sum(),
        c.io.sum(), c.failFast.sum())));
    s.forEach((k, c) -> out.add(new HttpStatRow(STEP, k, c.calls.sum(), c.hits.sum(), 0, 0, ms(c.timeNanos.sum()), 0, 0,
        0, 0, 0, 0)));
    return out;
  }

  /** {@link #snapshot()} as a few lines (see {@link #format}); empty when nothing happened. */
  public String drain(int max) {
    return format(snapshot(), max);
  }

  /**
   * The rows as lines: the hosts by time spent (waiting plus answering), then the steps by time, at most {@code max} of
   * each; empty without rows.
   */
  public static String format(List<HttpStatRow> rows, int max) {
    StringBuilder out = new StringBuilder();
    List<HttpStatRow> hostRows = rows.stream().filter(r -> HOST.equals(r.kind()))
        .sorted(Comparator.comparingLong((HttpStatRow r) -> r.waitMs() + r.timeMs()).reversed()).limit(max).toList();
    for (HttpStatRow c : hostRows) {
      long n = c.calls();
      out.append(String.format("%n  host %s: %d requests, wait %ds (avg %dms, max %dms), answer %ds (avg %dms),"
              + " %d retries, %d ok, %d 4xx, %d 5xx, %d io, %d stopped", c.key(), n, c.waitMs() / 1000, avg(c.waitMs(), n),
          c.maxWaitMs(), c.timeMs() / 1000, avg(c.timeMs(), n), c.retries(), c.ok(), c.clientErrors(),
          c.serverErrors(), c.ioErrors(), c.failFast()));
    }
    List<HttpStatRow> stepRows = rows.stream().filter(r -> STEP.equals(r.kind()))
        .sorted(Comparator.comparingLong(HttpStatRow::timeMs).reversed()).limit(max).toList();
    for (HttpStatRow c : stepRows) {
      long n = c.calls();
      out.append(String.format("%n  step %s: %d calls, %d hits, %ds (avg %dms)", c.key(), n, c.hits(),
          c.timeMs() / 1000, avg(c.timeMs(), n)));
    }
    return out.toString();
  }

  private static long ms(long nanos) {
    return nanos / 1_000_000L;
  }

  private static long avg(long ms, long n) {
    return n == 0 ? 0 : ms / n;
  }
}

package org.catalogueoflife.garrulus.indexer.content.topup;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Predicate;
import java.util.regex.Pattern;
import org.catalogueoflife.garrulus.indexer.content.ResolveContentHandler;
import org.catalogueoflife.garrulus.indexer.content.route.EuropePmcProbe;
import org.catalogueoflife.garrulus.indexer.crossref.CrossrefClient;
import org.catalogueoflife.garrulus.indexer.link.DoiBatching;
import org.catalogueoflife.garrulus.indexer.task.Interruptible;
import org.catalogueoflife.garrulus.store.content.EuropePmcProbeMapper;
import org.jspecify.annotations.Nullable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;

/**
 * The SciELO PIDs of DOIs, from the {@code alternative-id} of their Crossref records. Crossref limits the number of
 * requests, and each one waits in line with the harvests and the identifier lookups, so a DOI is asked together with those of
 * the next due {@code RESOLVE_CONTENT} tasks (like {@link EuropePmcProbe}): at most {@value #BATCH} a request, one batch at a
 * time. A worker waiting for the batch usually finds its DOI answered. Answers, "no PID" too, are kept in memory only
 * ({@value #MAX_ENTRIES} DOIs, {@link #TTL}); a failure is not kept and propagates.
 */
@Component
public class ScieloPids {

  static final int BATCH = 100;
  static final Duration TTL = Duration.ofDays(1);
  private static final int MAX_ENTRIES = 20_000;
  private static final Pattern PID = Pattern.compile("^S\\d{4}-\\d{3}[\\dX]\\d{13}$", Pattern.CASE_INSENSITIVE);

  /** The PID of a DOI, null when its record has none or Crossref does not know it. */
  private record Cached(@Nullable String pid, Instant at) {
  }

  private final CrossrefClient crossref;
  private final @Nullable EuropePmcProbeMapper store;
  private final Clock clock;
  private final int scan;
  private final ReentrantLock lock = new ReentrantLock();
  private final Map<String, Cached> cache = new LinkedHashMap<>(64, 0.75f, true) {
    @Override
    protected boolean removeEldestEntry(Map.Entry<String, Cached> eldest) {
      return size() > MAX_ENTRIES;
    }
  };

  /** Without a store: every DOI is asked alone (tests). */
  ScieloPids(CrossrefClient crossref) {
    this(crossref, null, Clock.systemUTC(), 0);
  }

  @Autowired
  public ScieloPids(CrossrefClient crossref, @Nullable EuropePmcProbeMapper store, Clock clock,
      @Value("${garrulus.indexer.spread-scan:2000}") int spreadScan) {
    this.crossref = crossref;
    this.store = store;
    this.clock = clock;
    this.scan = spreadScan + EuropePmcProbe.AHEAD;
  }

  /** The PID of the DOI or null; {@code scielo} says which of the queued DOIs are SciELO's and are asked along. */
  public @Nullable String pid(String rawDoi, Predicate<String> scielo) {
    String doi = rawDoi.strip();
    String key = DoiBatching.key(doi);
    Cached hit = cached(key);
    if (hit != null) return hit.pid();
    Interruptible.lock(lock, "the SciELO identifier request of another task");
    try {
      hit = cached(key); // a batch asked while this worker waited may have had it
      if (hit != null) return hit.pid();
      Map<String, String> batch = new LinkedHashMap<>();
      batch.put(key, doi);
      if (store != null && DoiBatching.batchable(doi)) {
        int chars = doi.length();
        for (EuropePmcProbeMapper.Upcoming u : store.upcoming(ResolveContentHandler.TYPE,
            clock.instant().plus(EuropePmcProbe.HORIZON), null, scan, scan)) {
          String d = u.doi().strip();
          String k = DoiBatching.key(d);
          if (batch.containsKey(k) || !scielo.test(d) || !DoiBatching.batchable(d) || cached(k) != null) continue;
          chars += d.length();
          if (batch.size() >= BATCH || chars > CrossrefClient.MAX_DOI_CHARS) break;
          batch.put(k, d);
        }
      }
      Map<String, String> got = ask(List.copyOf(batch.values()));
      Instant now = clock.instant();
      synchronized (cache) {
        for (String k : batch.keySet()) cache.put(k, new Cached(got.get(k), now));
      }
      return got.get(key);
    } finally {
      lock.unlock();
    }
  }

  private @Nullable Cached cached(String key) {
    synchronized (cache) {
      Cached c = cache.get(key);
      if (c != null && c.at().plus(TTL).isBefore(clock.instant())) {
        cache.remove(key);
        return null;
      }
      return c;
    }
  }

  /** The PIDs found, by DOI key. One DOI is asked by {@code /works/{doi}}, several by one filter. */
  private Map<String, String> ask(List<String> dois) {
    Map<String, String> out = new HashMap<>();
    if (dois.size() == 1) {
      String pid = crossref.work(dois.getFirst()).map(ScieloPids::pidOf).orElse(null);
      if (pid != null) out.put(DoiBatching.key(dois.getFirst()), pid);
      return out;
    }
    List<JsonNode> records = new ArrayList<>();
    DoiBatching.each(dois, l -> crossref.records(l, "DOI,alternative-id")).forEach(records::addAll);
    for (JsonNode r : records) {
      String pid = pidOf(r);
      if (pid != null) out.put(DoiBatching.key(r.path("DOI").asString("")), pid);
    }
    return out;
  }

  /** The SciELO PID among the {@code alternative-id}s of a Crossref record, or null. */
  private static @Nullable String pidOf(JsonNode rec) {
    for (JsonNode id : rec.path("alternative-id")) {
      String v = id.asString("").strip();
      if (PID.matcher(v).matches()) return v;
    }
    return null;
  }
}

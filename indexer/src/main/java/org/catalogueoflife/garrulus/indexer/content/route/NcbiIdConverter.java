package org.catalogueoflife.garrulus.indexer.content.route;

import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.locks.ReentrantLock;
import org.catalogueoflife.garrulus.finder.api.FinderJson;
import org.catalogueoflife.garrulus.indexer.content.ResolveContentHandler;
import org.catalogueoflife.garrulus.indexer.http.HttpProblem;
import org.catalogueoflife.garrulus.indexer.http.PoliteHttp;
import org.catalogueoflife.garrulus.indexer.link.DoiBatching;
import org.catalogueoflife.garrulus.indexer.task.Interruptible;
import org.catalogueoflife.garrulus.store.content.EuropePmcProbeMapper;
import org.catalogueoflife.garrulus.store.work.Work;
import org.jspecify.annotations.Nullable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;

/**
 * The PMCID and PMID of a work's DOI from NCBI's PMC ID Converter ({@code pmc.ncbi.nlm.nih.gov/tools/idconv}), the
 * fallback of {@link PmcidResolver#anyPmcid} when Europe PMC is down or too slow, so that the PMC bucket route keeps
 * working without it. It knows only articles in PMC and says nothing of open access or abstracts: the bucket itself is
 * the test of availability.
 *
 * <p>Asked in batches like {@link EuropePmcProbe}: the work's DOI together with the DOIs of the next due
 * {@code RESOLVE_CONTENT} tasks that have no recent Europe PMC answer, at most {@value #BATCH} a request, one batch at a
 * time. Answers are kept in memory only ({@value #MAX_ENTRIES} DOIs, {@link #TTL}); {@code europepmc_probe} holds only
 * what Europe PMC said. {@code tool=garrulus}; an {@code email} only when {@code garrulus.ncbi.email} is set.
 */
@Component
public class NcbiIdConverter {

  static final int BATCH = 100;
  static final Duration TTL = Duration.ofHours(1);
  private static final int MAX_ENTRIES = 5000;

  /** NCBI's identifiers of a DOI; {@link #NONE} when PMC does not have it. */
  public record Ids(@Nullable String pmcid, @Nullable String pmid) {
    public static final Ids NONE = new Ids(null, null);
  }

  private record Cached(Ids ids, Instant at) {
  }

  private final PoliteHttp http;
  private final String base;
  private final boolean enabled;
  private final @Nullable String email;
  private final @Nullable EuropePmcProbeMapper store;
  private final Clock clock;
  private final Duration probeTtl;
  private final int scan;
  private final ReentrantLock lock = new ReentrantLock();
  private final Map<String, Cached> cache = new LinkedHashMap<>(64, 0.75f, true) {
    @Override
    protected boolean removeEldestEntry(Map.Entry<String, Cached> eldest) {
      return size() > MAX_ENTRIES;
    }
  };

  /** Without a store: every lookup asks for the DOI alone (tests). */
  public NcbiIdConverter(PoliteHttp http, String baseUrl) {
    this(http, baseUrl, true, null, null, Clock.systemUTC(), Duration.ofDays(3), 0);
  }

  @Autowired
  public NcbiIdConverter(PoliteHttp http,
      @Value("${garrulus.ncbi.idconv.base-url:https://pmc.ncbi.nlm.nih.gov/tools/idconv/api/v1/articles/}") String baseUrl,
      @Value("${garrulus.ncbi.idconv.enabled:true}") boolean enabled,
      @Value("${garrulus.ncbi.email:}") @Nullable String email,
      @Nullable EuropePmcProbeMapper store, Clock clock,
      @Value("${garrulus.content.europepmc-probe.ttl:3d}") Duration probeTtl,
      @Value("${garrulus.indexer.spread-scan:2000}") int spreadScan) {
    this.http = http;
    this.base = baseUrl.strip();
    this.enabled = enabled && !this.base.isEmpty();
    this.email = email == null || email.isBlank() ? null : email.strip();
    this.store = store;
    this.clock = clock;
    this.probeTtl = probeTtl;
    this.scan = spreadScan + EuropePmcProbe.AHEAD;
  }

  public boolean enabled() {
    return enabled;
  }

  /** The identifiers PMC has for the work's DOI ({@link Ids#NONE} without a DOI). A failure propagates. */
  public Ids lookup(Work w) {
    if (w.doi() == null || w.doi().isBlank()) return Ids.NONE;
    String doi = w.doi().strip();
    String key = DoiBatching.key(doi);
    Ids hit = cached(key);
    if (hit != null) return hit;
    Interruptible.lock(lock, "the PMC ID Converter request of another task");
    try {
      hit = cached(key); // a batch asked while this worker waited may have had it
      if (hit != null) return hit;
      Map<String, String> batch = new LinkedHashMap<>();
      batch.put(key, doi);
      if (store != null && DoiBatching.batchable(doi)) {
        Instant now = clock.instant();
        // all of them: those asked before are known only to the cache here, and must not use up a limit
        for (EuropePmcProbeMapper.Upcoming u : store.upcoming(ResolveContentHandler.TYPE,
            now.plus(EuropePmcProbe.HORIZON), now.minus(probeTtl), scan, scan)) {
          if (batch.size() >= BATCH) break;
          String d = u.doi().strip();
          String k = DoiBatching.key(d);
          if (DoiBatching.batchable(d) && cached(k) == null) batch.putIfAbsent(k, d);
        }
      }
      Map<String, Ids> got = ask(List.copyOf(batch.values()));
      Instant now = clock.instant();
      synchronized (cache) {
        for (String k : batch.keySet()) {
          Ids ids = got.getOrDefault(k, Ids.NONE);
          cache.put(k, new Cached(ids, now));
        }
      }
      return got.getOrDefault(key, Ids.NONE);
    } finally {
      lock.unlock();
    }
  }

  private @Nullable Ids cached(String key) {
    synchronized (cache) {
      Cached c = cache.get(key);
      if (c == null) return null;
      if (c.at().plus(TTL).isBefore(clock.instant())) {
        cache.remove(key);
        return null;
      }
      return c.ids();
    }
  }

  /** The found DOIs by key; a DOI PMC does not have is absent. */
  private Map<String, Ids> ask(List<String> dois) {
    Map<String, Ids> out = new HashMap<>();
    for (List<JsonNode> records : DoiBatching.each(dois, this::convert)) {
      for (JsonNode r : records) {
        if (!r.path("status").asString("").isEmpty() && !"ok".equalsIgnoreCase(r.path("status").asString(""))) {
          continue;
        }
        String pmcid = PmcidResolver.normalise(r.path("pmcid").asString(""));
        if (pmcid == null) continue;
        String pmid = r.path("pmid").isMissingNode() || r.path("pmid").isNull() ? null
            : r.path("pmid").asString("").strip();
        String d = r.path("doi").asString("");
        if (d.isBlank()) d = r.path("requested-id").asString("");
        if (d.isBlank()) continue;
        out.put(DoiBatching.key(d), new Ids(pmcid, pmid == null || pmid.isEmpty() ? null : pmid));
      }
    }
    return out;
  }

  private List<JsonNode> convert(List<String> dois) {
    // the ids are a comma separated list: a DOI holding a comma cannot be asked (DoiBatching asks such a DOI alone)
    List<String> askable = dois.stream().filter(d -> d.indexOf(',') < 0).toList();
    if (askable.isEmpty()) return List.of();
    List<String> enc = new ArrayList<>();
    for (String d : askable) enc.add(URLEncoder.encode(d, StandardCharsets.UTF_8));
    URI uri = URI.create(base + "?ids=" + String.join(",", enc) + "&idtype=doi&format=json&tool=garrulus"
        + (email == null ? "" : "&email=" + URLEncoder.encode(email, StandardCharsets.UTF_8)));
    HttpResponse<byte[]> resp = http.get(uri, Map.of("Accept", "application/json"));
    URI safe = PoliteHttp.redact(uri);
    int s = resp.statusCode();
    if (s != 200) {
      throw new HttpProblem(safe, s, s >= 500 || s == 429, "PMC ID Converter answered " + s + ": " + safe, null);
    }
    JsonNode root;
    try {
      root = FinderJson.mapper().readTree(resp.body());
    } catch (RuntimeException e) {
      throw new HttpProblem(safe, s, false, "Unreadable PMC ID Converter response: " + safe, e);
    }
    List<JsonNode> records = new ArrayList<>();
    for (JsonNode r : root.path("records")) records.add(r);
    return records;
  }
}

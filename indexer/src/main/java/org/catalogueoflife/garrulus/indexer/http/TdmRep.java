package org.catalogueoflife.garrulus.indexer.http;

import java.net.URI;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;
import org.catalogueoflife.garrulus.finder.api.FinderJson;
import org.catalogueoflife.garrulus.store.crawl.TdmRepMapper;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;

/**
 * An origin's W3C TDMRep file, {@code /.well-known/tdmrep.json}: a JSON array of rules {@code {"location": <path
 * pattern>, "tdm-reservation": 0|1, "tdm-policy": <url>}}. The PDF route and its landing-page fallback ask it before
 * the first request to an origin (every redirect hop included): the first rule whose {@code location} matches the URL's
 * path (and query) decides, and {@code tdm-reservation: 1} reserves the URL (nothing is fetched). A pattern is a path
 * prefix with {@code *} for any characters and a final {@code $} for the end, case-sensitive, matched against the
 * percent-decoded path; another value than 0 or 1 is unset.
 *
 * <p>Read once a day per origin (memory and {@code crawl_host}, V21) through {@link PoliteHttp} under the crawling policy
 * (robots.txt, delays, {@code search=no}), at most {@value #MAX_BYTES} bytes. A 404 or any other 4xx, a 3xx left over, a
 * body that is no rule array, one too large, robots.txt disallowing it or an unknown host: no reservation. A 5xx, 429, no
 * answer, a file not complete within {@code garrulus.http.tdmrep-timeout} (60 s, headers and body: a stalled body must
 * not hold the origin's lock, for which another request waits two minutes at most, {@link RuleFileLock}) or robots.txt
 * unreadable is an outage of the candidate ({@link HttpProblem}, retryable), remembered for an hour
 * in memory. A file whose <em>first</em> rule reserves every path ({@code /}, {@code /*}, {@code *}) reserves the whole
 * origin: it is recorded as the host's TDM reservation ({@code crawl_host.tdm_reserved_at}), so every later check of
 * the host stops at once and the daily {@code PDF_STORE_SYNC} deletes its closed PDFs; a reservation of some paths only
 * stops the matching URLs. Configured services (trusted authorities) are not asked, as for the crawling policy.
 */
@Component
public class TdmRep {

  public static final String PATH = "/.well-known/tdmrep.json";
  static final int MAX_BYTES = 64 * 1024;
  static final Duration TTL = Duration.ofDays(1);
  /** The default of {@code garrulus.http.tdmrep-timeout}. */
  static final Duration DEFAULT_TIMEOUT = Duration.ofSeconds(60);
  static final Duration OUTAGE_TTL = Duration.ofHours(1);
  private static final Map<String, String> ACCEPT = Map.of("Accept", "application/json");
  private static final Logger LOG = LoggerFactory.getLogger(TdmRep.class);

  private final PoliteHttp http;
  private final @Nullable TdmRepMapper rows;
  private final Clock clock;
  private final Duration timeout;
  private final Map<String, Entry> entries = new ConcurrentHashMap<>();
  private final Map<String, RuleFileLock> locks = new ConcurrentHashMap<>();
  /** The longest wait for another thread that reads an origin's file; tests shorten it. */
  Duration lockWait = RuleFileLock.MAX_WAIT;

  public TdmRep(PoliteHttp http, TdmRepMapper rows, Clock clock) {
    this(http, rows, clock, DEFAULT_TIMEOUT);
  }

  /** {@code timeout}: the whole read of the file, headers and body ({@code garrulus.http.tdmrep-timeout}). */
  @Autowired
  public TdmRep(PoliteHttp http, TdmRepMapper rows, Clock clock,
      @Value("${garrulus.http.tdmrep-timeout:60s}") Duration timeout) {
    this.http = http;
    this.rows = rows;
    this.clock = clock;
    this.timeout = timeout;
  }

  /** What is known of one origin: its rules (null = none), when read, or an outage until when. */
  private record Entry(@Nullable Rules rules, Instant read, @Nullable HttpProblem outage) {
  }

  /**
   * True when the origin's TDMRep file reserves the URL; reads the file when it is not known or older than a day. An
   * outage of the file, or more than two minutes of waiting for another request that reads it, is a retryable {@link
   * HttpProblem}.
   *
   * <p>Asked while this thread reads a site's robots.txt (for a hop of it), it answers from the rules in memory alone,
   * however old, and waits for nothing ({@link RuleFileLock}): an unknown file reserves nothing there. Only a robots.txt
   * is read at that point; every hop of the page itself is asked about on its own.
   */
  public boolean reserved(URI uri) {
    return reserved(uri, null);
  }

  /**
   * As {@link #reserved(URI)}; when the file (and the robots.txt before it) must be read, the wait for a limited host's
   * in-flight slot is at most {@code slotWait} (null: as long as it takes), past it a {@link HostBusy} and nothing is
   * cached. So is more than two minutes of waiting for another request that reads the file.
   */
  public boolean reserved(URI uri, @Nullable Duration slotWait) {
    if (http.trusts(uri)) return false;
    String key = CrawlPolicy.hostKey(uri);
    if (key == null) return false;
    if (CrawlPolicy.readingRobots()) {
      Entry known = entries.get(key);
      return known != null && known.rules() != null && known.rules().reserved(uri);
    }
    Entry e = entry(key, slotWait);
    if (e.outage() != null) throw e.outage();
    return e.rules() != null && e.rules().reserved(uri);
  }

  private Entry entry(String key, @Nullable Duration slotWait) {
    Entry e = entries.get(key);
    if (fresh(e)) return e;
    RuleFileLock lock = locks.computeIfAbsent(key, k -> new RuleFileLock());
    lock.lock(URI.create(key + PATH), lockWait, slotWait);
    try {
      e = entries.get(key);
      if (fresh(e)) return e;
      if (e == null) e = fromRow(key);
      if (!fresh(e)) e = fetch(key, slotWait);
      if (e != null) entries.put(key, e);
      return e;
    } finally {
      lock.unlock();
    }
  }

  private boolean fresh(@Nullable Entry e) {
    if (e == null) return false;
    return clock.instant().isBefore(e.read().plus(e.outage() != null ? OUTAGE_TTL : TTL));
  }

  private @Nullable Entry fromRow(String key) {
    if (rows == null) return null;
    try {
      TdmRepMapper.TdmRepRow r = rows.get(key);
      if (r == null) return null;
      return new Entry(r.body() == null ? null : Rules.parse(r.body()), r.fetched(), null);
    } catch (RuntimeException ex) {
      LOG.warn("Could not read the TDMRep file of {} from crawl_host: {}", key, ex.toString());
      return null;
    }
  }

  private Entry fetch(String key, @Nullable Duration slotWait) {
    URI file = URI.create(key + PATH);
    int status;
    String body = null;
    try {
      // a redirect onto a host that reserved TDM is not followed: no file, no reservation of this origin
      HttpResponse<byte[]> r = slotWait == null
          ? http.get(file, ACCEPT, http::tdmReservedHost, MAX_BYTES, timeout)
          : http.get(file, ACCEPT, http::tdmReservedHost, MAX_BYTES, timeout, slotWait);
      status = r.statusCode();
      if (status >= 200 && status < 300 && r.body() != null) body = new String(r.body(), StandardCharsets.UTF_8);
    } catch (HttpProblem p) {
      if (Thread.currentThread().isInterrupted()) throw p; // says nothing about the site: not kept
      // nothing was sent, and the pause, or the other request that reads robots.txt, may end before the hour does
      if (p instanceof SitePaused || p instanceof RuleFileBusy) throw p;
      if (p.retryable()) {
        LOG.info("TDMRep file of {} unavailable: {}", key, p.getMessage());
        return new Entry(null, clock.instant(), p); // an outage, kept an hour in memory only
      }
      // robots.txt disallows it, search=no, too large, unknown host, a refused redirect: no file
      LOG.debug("TDMRep file of {} not read: {}", key, p.getMessage());
      status = p.status();
    }
    Rules rules = body == null ? null : Rules.parse(body);
    Instant now = clock.instant();
    if (rules != null && rules.siteWide()) {
      LOG.info("{} reserves text and data mining for every path ({})", key, PATH);
      http.markTdmReserved(file);
    }
    if (rows != null) {
      try {
        rows.upsert(key, status, body, now);
      } catch (RuntimeException ex) {
        LOG.warn("Could not store the TDMRep file of {}: {}", key, ex.toString());
      }
    }
    return new Entry(rules, now, null);
  }

  /** The rules of one TDMRep file, in order. */
  public static final class Rules {
    private static final Set<String> EVERYTHING = Set.of("/", "/*", "*", "/*$", "*$");

    private record Rule(String location, Pattern pattern, @Nullable Integer reservation) {
    }

    private final List<Rule> rules;

    private Rules(List<Rule> rules) {
      this.rules = rules;
    }

    /** The rules of a file, null when it is no JSON array. Rules without a location are left out. */
    public static @Nullable Rules parse(String json) {
      JsonNode root;
      try {
        root = FinderJson.mapper().readTree(json);
      } catch (RuntimeException e) {
        return null;
      }
      if (root == null || !root.isArray()) return null;
      List<Rule> out = new ArrayList<>();
      for (JsonNode n : root) {
        JsonNode loc = n.path("location");
        if (!loc.isString() || loc.asString().isBlank()) continue;
        String location = loc.asString().strip();
        out.add(new Rule(location, pattern(location), reservation(n.path("tdm-reservation"))));
      }
      return new Rules(List.copyOf(out));
    }

    private static @Nullable Integer reservation(JsonNode v) {
      String s = v.isNumber() || v.isString() ? v.asString().strip() : null;
      return "1".equals(s) ? Integer.valueOf(1) : "0".equals(s) ? Integer.valueOf(0) : null;
    }

    /** A robots.txt-like path pattern: a prefix, {@code *} any characters, a final {@code $} the end. */
    static Pattern pattern(String location) {
      String l = location;
      int scheme = l.indexOf("://");
      if (scheme > 0) { // an absolute URL: its path
        int slash = l.indexOf('/', scheme + 3);
        l = slash < 0 ? "/" : l.substring(slash);
      }
      boolean end = l.endsWith("$");
      if (end) l = l.substring(0, l.length() - 1);
      StringBuilder re = new StringBuilder();
      String[] parts = l.split("\\*", -1);
      for (int i = 0; i < parts.length; i++) {
        if (i > 0) re.append(".*");
        if (!parts[i].isEmpty()) re.append(Pattern.quote(parts[i]));
      }
      if (!end) re.append(".*");
      return Pattern.compile(re.toString(), Pattern.DOTALL);
    }

    /** True when the first rule whose location matches the URL has {@code tdm-reservation} 1. */
    public boolean reserved(URI uri) {
      String path = uri.getPath() == null || uri.getPath().isEmpty() ? "/" : uri.getPath();
      if (uri.getRawQuery() != null) path += "?" + uri.getRawQuery();
      for (Rule r : rules) {
        if (r.pattern().matcher(path).matches()) return Integer.valueOf(1).equals(r.reservation());
      }
      return false;
    }

    /** True when the first rule reserves every path: the whole origin is reserved. */
    public boolean siteWide() {
      return !rules.isEmpty() && EVERYTHING.contains(rules.get(0).location())
          && Integer.valueOf(1).equals(rules.get(0).reservation());
    }
  }
}

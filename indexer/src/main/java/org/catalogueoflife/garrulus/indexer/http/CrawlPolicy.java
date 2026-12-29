package org.catalogueoflife.garrulus.indexer.http;

import crawlercommons.robots.BaseRobotRules;
import crawlercommons.robots.SimpleRobotRules;
import crawlercommons.robots.SimpleRobotRulesParser;
import java.net.URI;
import java.net.http.HttpHeaders;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.catalogueoflife.garrulus.store.crawl.CrawlHost;
import org.catalogueoflife.garrulus.store.crawl.CrawlHostMapper;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * How Garrulus crawls a journal site (a host that is not a configured service), applied by {@link PoliteHttp} before
 * every request and to every answer.
 *
 * <ul>
 *   <li><b>robots.txt</b> (RFC 9309, crawler-commons, agent token {@value #AGENT}) per origin (scheme, host, port), kept
 *   {@value #TTL_HOURS} hours in memory and in {@code crawl_host}, so a restart reads the row instead of the file. 2xx:
 *   its rules; 3xx left over and 4xx: everything allowed; 5xx, 429 or no answer: everything refused
 *   ({@link CrawlRefused.Reason#ROBOTS_UNAVAILABLE}, retryable: an outage) and asked again after an hour. A host's
 *   file is fetched once (no retries) by one thread at a time; the others wait for it, two minutes at most ({@link
 *   RuleFileLock}). A waiting thread can be interrupted, and an interrupted fetch is neither cached nor stored. A file
 *   over {@value #MAX_ROBOTS_BYTES} bytes is cut there.</li>
 *   <li><b>Spacing</b>, set on the host's limiter when its robots.txt is read: at least {@code minDelay} unless
 *   {@code hostDelays} names the host or {@code garrulus.http.min-interval.<host>} configures it; a {@code Crawl-delay}
 *   raises it, capped at {@value #MAX_CRAWL_DELAY_SECONDS} s. An interval is never lowered.</li>
 *   <li><b>Opt-outs</b>: {@code Content-Signal} (robots.txt lines in a group for {@code *} or {@value #AGENT}, and
 *   response headers) with {@code search=no} refuses ({@link CrawlRefused.Reason#SEARCH_OPT_OUT}); a header's refusal
 *   holds until the host's robots.txt is read again. Other signals ({@code ai-train=no}) are only recorded.
 *   {@code tdm-reservation: 1} (header or HTML meta, W3C TDMRep) is recorded, never refused.</li>
 * </ul>
 *
 * A failing {@code crawl_host} read or write is logged and the policy goes on from memory.
 */
public class CrawlPolicy {

  private static final Logger LOG = LoggerFactory.getLogger(CrawlPolicy.class);

  /** The product token Garrulus obeys in robots.txt (its User-Agent starts with it). */
  public static final String AGENT = "garrulus";
  static final int TTL_HOURS = 24;
  static final Duration TTL = Duration.ofHours(TTL_HOURS);
  static final Duration UNAVAILABLE_TTL = Duration.ofHours(1);
  static final int MAX_CRAWL_DELAY_SECONDS = 60;
  static final Duration MAX_CRAWL_DELAY = Duration.ofSeconds(MAX_CRAWL_DELAY_SECONDS);
  /**
   * At most this much of a robots.txt is read (the rest is cut, not refused), kept and parsed (RFC 9309 asks for at
   * least 500 KiB).
   */
  public static final int MAX_ROBOTS_BYTES = 512 * 1024;
  static final int MAX_ROBOTS_CHARS = MAX_ROBOTS_BYTES;
  /** HTML meta tags are looked for in this much of a page (they belong in its head). */
  static final int MAX_META_SCAN = 256 * 1024;

  private static final Pattern META = Pattern.compile("(?is)<meta\\b[^>]*>");
  private static final Pattern ATTR = Pattern.compile(
      "(?is)\\b(name|content)\\s*=\\s*(?:\"([^\"]*)\"|'([^']*)'|([^\\s\"'>/]+))");

  /** No policy: nothing is checked or recorded (tests, tools, the convenience constructors of PoliteHttp). */
  public static final CrawlPolicy OFF = new CrawlPolicy();

  private final @Nullable CrawlHostMapper hosts;
  private final Clock clock;
  private final Duration minDelay;
  private final Map<String, Duration> hostDelays;
  private final boolean off;
  private final Map<String, Slot> slots = new ConcurrentHashMap<>();
  private final Set<String> cappedLogged = ConcurrentHashMap.newKeySet();
  /** Host names (lower case) with a TDM reservation recorded for any of their origins. */
  private final Set<String> reservedHostNames = ConcurrentHashMap.newKeySet();
  /** The origin whose robots.txt the current thread reads, see {@link #readingRobots()}. */
  private static final ScopedValue<String> READING_ROBOTS = ScopedValue.newInstance();
  /** The longest wait for another thread that reads a robots.txt; tests shorten it. */
  Duration lockWait = RuleFileLock.MAX_WAIT;
  /** Host names already looked up in {@code crawl_host} for {@link #tdmReservedHost(URI)}. */
  private final Set<String> checkedHostNames = ConcurrentHashMap.newKeySet();

  /**
   * @param minDelay the least spacing of a journal site's requests ({@code garrulus.crawl.min-delay})
   * @param hostDelays the spacing of listed hosts instead ({@code garrulus.crawl.host-delays}, by host name)
   */
  public CrawlPolicy(CrawlHostMapper hosts, Clock clock, Duration minDelay, Map<String, Duration> hostDelays) {
    this.hosts = hosts;
    this.clock = clock;
    this.minDelay = minDelay;
    Map<String, Duration> m = new java.util.HashMap<>();
    hostDelays.forEach((h, d) -> m.put(h.strip().toLowerCase(Locale.ROOT), d));
    this.hostDelays = Map.copyOf(m);
    this.off = false;
  }

  private CrawlPolicy() {
    this.hosts = null;
    this.clock = Clock.systemUTC();
    this.minDelay = Duration.ZERO;
    this.hostDelays = Map.of();
    this.off = true;
  }

  /** What is known of one origin. {@code fetching} is held while its robots.txt is read; the monitor guards state changes. */
  private static final class Slot {
    final RuleFileLock fetching = new RuleFileLock();
    volatile @Nullable State state;
    volatile @Nullable Instant tdmReserved;
    volatile boolean tdmLoaded;
  }

  /**
   * One reading of robots.txt: status 0 = no answer. {@code signal} is the raw Content-Signal last seen (robots.txt or a
   * header), {@code headerSearchNo} a {@code search=no} that came from a response header.
   */
  private record State(int status, @Nullable String body, Instant fetched, @Nullable BaseRobotRules rules,
      @Nullable String signal, boolean robotsSearchNo, boolean headerSearchNo) {

    boolean unavailable() {
      return CrawlPolicy.unavailable(status);
    }

    boolean expired(Instant now) {
      return now.isAfter(fetched.plus(unavailable() ? UNAVAILABLE_TTL : TTL));
    }

    boolean searchRefused() {
      return robotsSearchNo || headerSearchNo;
    }

    State withHeaderSignal(String header, boolean searchNo) {
      return new State(status, body, fetched, rules, header, robotsSearchNo, headerSearchNo || searchNo);
    }
  }

  /**
   * Refuses a URL the site's robots.txt or opt-out does not allow, reading robots.txt first when it is not known or
   * stale ({@code robotsFetch}: one GET that is not checked itself, spaced on the host's limiter). Sets the host's
   * spacing on {@code http} whenever robots.txt is (re)read. A robots.txt whose host does not resolve, or whose
   * redirect names a host the caller refuses ({@link HostRefused}), throws that {@link HttpProblem} as it is (nothing is
   * cached). While another thread reads the file this one waits, two minutes at most ({@link RuleFileLock}): then a
   * {@link HostBusy} with a {@code slotWait}, else a {@link RuleFileBusy}.
   */
  public void check(URI uri, Function<URI, HttpResponse<byte[]>> robotsFetch, PoliteHttp http,
      @Nullable Duration slotWait) {
    if (off) return;
    String key = hostKey(uri);
    if (key == null) return;
    Slot slot = slots.computeIfAbsent(key, k -> new Slot());
    State s = slot.state;
    if (s == null || s.expired(clock.instant())) {
      slot.fetching.lock(uri, lockWait, slotWait);
      try {
        s = slot.state;
        if (s == null || s.expired(clock.instant())) {
          State read = s == null ? fromRow(key, slot) : null;
          if (read == null || read.expired(clock.instant())) {
            read = ScopedValue.where(READING_ROBOTS, key).call(() -> fetch(key, robotsFetch));
          }
          synchronized (slot) {
            slot.state = s = read;
          }
          space(uri.getHost(), s, http);
        }
      } finally {
        slot.fetching.unlock();
      }
    }
    refuseUnlessAllowed(key, uri, s);
  }

  /**
   * True while the current thread reads a site's robots.txt, and so holds its lock: whatever is asked on the way (the
   * caller's refusals are asked for every hop) must not wait for the lock of another rule file, nor read one.
   */
  static boolean readingRobots() {
    return READING_ROBOTS.isBound();
  }

  /**
   * Reads an answer's opt-out headers: {@code tdm-reservation: 1} is recorded; a {@code Content-Signal} is recorded, and
   * with {@code search=no} the answer is refused and so is every later request to the origin until its robots.txt is
   * read again.
   */
  public void observe(URI uri, HttpHeaders headers) {
    if (off) return;
    String key = hostKey(uri);
    if (key == null) return;
    Slot slot = slots.computeIfAbsent(key, k -> new Slot());
    if (headers.firstValue("tdm-reservation").map(String::strip).filter("1"::equals).isPresent()) {
      markTdm(key, slot);
    }
    List<String> signals = headers.allValues("Content-Signal");
    if (signals.isEmpty()) return;
    String signal = String.join(", ", signals.stream().map(String::strip).toList());
    boolean searchNo = searchRefused(signal);
    synchronized (slot) {
      State s = slot.state;
      if (s != null && (!signal.equals(s.signal()) || searchNo && !s.headerSearchNo())) {
        s = s.withHeaderSignal(signal, searchNo);
        slot.state = s;
        persist(key, s);
      }
    }
    if (searchNo) throw searchOptOut(key, uri);
  }

  /** Reads a fetched page's {@code <meta name="tdm-reservation" content="1">} and records it for the origin. */
  public void observeMeta(URI page, @Nullable String html) {
    if (off || html == null) return;
    String key = hostKey(page);
    if (key == null) return;
    Matcher m = META.matcher(html.length() > MAX_META_SCAN ? html.substring(0, MAX_META_SCAN) : html);
    while (m.find()) {
      String name = null;
      String content = null;
      Matcher a = ATTR.matcher(m.group());
      while (a.find()) {
        String v = a.group(2) != null ? a.group(2) : a.group(3) != null ? a.group(3) : a.group(4);
        if (a.group(1).equalsIgnoreCase("name")) name = v.strip();
        else content = v.strip();
      }
      if ("tdm-reservation".equalsIgnoreCase(name) && "1".equals(content)) {
        markTdm(key, slots.computeIfAbsent(key, k -> new Slot()));
        return;
      }
    }
  }

  /** True when the URL's origin reserved text and data mining (header or meta seen, now or before a restart). */
  public boolean tdmReserved(URI uri) {
    if (off) return false;
    String key = hostKey(uri);
    return key != null && tdmReservedKey(key);
  }

  /**
   * As {@link #tdmReserved(URI)} for an origin ({@code https://example.org}, any URL of it) or a bare host name, which
   * asks both https and http on the default port.
   */
  public boolean tdmReserved(String host) {
    if (off || host == null || host.isBlank()) return false;
    String h = host.strip();
    if (h.contains("://")) {
      try {
        return tdmReserved(URI.create(h));
      } catch (IllegalArgumentException e) {
        return false;
      }
    }
    String lower = h.toLowerCase(Locale.ROOT);
    return tdmReservedKey("https://" + lower) || tdmReservedKey("http://" + lower);
  }

  /**
   * True when any origin of the URL's host reserved text and data mining, whatever the scheme or port (a reservation
   * read over https holds for http too): the PDF route and its landing fallback ask by host. A host not seen before is
   * looked up in {@code crawl_host} once (the reserved hosts are read again then).
   */
  public boolean tdmReservedHost(URI uri) {
    if (off) return false;
    String h = hostName(uri);
    if (h == null) return false;
    if (reservedHostNames.contains(h)) return true;
    if (checkedHostNames.add(h)) loadReservedHostNames();
    if (reservedHostNames.contains(h)) return true;
    String key = hostKey(uri);
    return key != null && tdmReservedKey(key);
  }

  /** Records a TDM reservation for the URL's origin (a TDMRep file that reserves the whole site). */
  public void markTdmReserved(URI uri) {
    if (off) return;
    String key = hostKey(uri);
    if (key != null) markTdm(key, slots.computeIfAbsent(key, k -> new Slot()));
  }

  private void loadReservedHostNames() {
    if (hosts == null) return;
    try {
      for (String key : hosts.tdmReservedHosts()) {
        String h = hostName(key);
        if (h != null) reservedHostNames.add(h);
      }
    } catch (RuntimeException e) {
      LOG.warn("Could not read the TDM-reserved hosts: {}", e.toString());
    }
  }

  /** The lower-case host name of a URL or origin key, null without one. */
  public static @Nullable String hostName(URI uri) {
    String h = uri.getHost();
    return h == null ? null : h.toLowerCase(Locale.ROOT);
  }

  private static @Nullable String hostName(String key) {
    try {
      return hostName(URI.create(key));
    } catch (IllegalArgumentException e) {
      return null;
    }
  }

  private boolean tdmReservedKey(String key) {
    Slot slot = slots.computeIfAbsent(key, k -> new Slot());
    if (slot.tdmReserved != null) return true;
    if (!slot.tdmLoaded) {
      CrawlHost row = row(key);
      if (row != null && row.tdmReservedAt() != null && slot.tdmReserved == null) slot.tdmReserved = row.tdmReservedAt();
      slot.tdmLoaded = true;
    }
    if (slot.tdmReserved != null) {
      String h = hostName(key);
      if (h != null) reservedHostNames.add(h);
    }
    return slot.tdmReserved != null;
  }

  private void markTdm(String key, Slot slot) {
    if (slot.tdmReserved != null) return;
    Instant now = clock.instant();
    slot.tdmReserved = now;
    slot.tdmLoaded = true;
    String h = hostName(key);
    if (h != null) reservedHostNames.add(h);
    LOG.info("{} reserves text and data mining (tdm-reservation)", key);
    if (hosts == null) return;
    try {
      hosts.markTdmReserved(key, now);
    } catch (RuntimeException e) {
      LOG.warn("Could not record the TDM reservation of {}: {}", key, e.toString());
    }
  }

  /**
   * The origin of a URL: {@code scheme://host} with the port only when it is not the scheme's default; the key of
   * {@code crawl_host}, also for the PDF route's refusal counts. Null for a URL without http(s) scheme or host.
   */
  public static @Nullable String hostKey(URI uri) {
    String scheme = uri.getScheme();
    String host = uri.getHost();
    if (scheme == null || host == null) return null;
    scheme = scheme.toLowerCase(Locale.ROOT);
    int def = scheme.equals("https") ? 443 : scheme.equals("http") ? 80 : -1;
    if (def < 0) return null;
    int port = uri.getPort();
    return scheme + "://" + host.toLowerCase(Locale.ROOT) + (port < 0 || port == def ? "" : ":" + port);
  }

  private void refuseUnlessAllowed(String key, URI uri, State s) {
    if (s.unavailable()) {
      String why = s.status() == 0 ? "no answer" : "HTTP " + s.status();
      throw new CrawlRefused(PoliteHttp.redact(uri), CrawlRefused.Reason.ROBOTS_UNAVAILABLE,
          "robots.txt of " + key + " unavailable (" + why + ")");
    }
    if (s.searchRefused()) throw searchOptOut(key, uri);
    if (s.rules() != null && !s.rules().isAllowed(uri.toString())) {
      URI safe = PoliteHttp.redact(uri);
      String path = safe.getRawPath() == null || safe.getRawPath().isEmpty() ? "/" : safe.getRawPath();
      if (safe.getRawQuery() != null) path += "?" + safe.getRawQuery();
      throw new CrawlRefused(safe, CrawlRefused.Reason.ROBOTS, "robots.txt of " + key + " disallows " + path);
    }
  }

  private static CrawlRefused searchOptOut(String key, URI uri) {
    return new CrawlRefused(PoliteHttp.redact(uri), CrawlRefused.Reason.SEARCH_OPT_OUT,
        key + " asks not to be used for search (Content-Signal search=no)");
  }

  /** The state stored in {@code crawl_host}, or null without a robots.txt reading there. Also loads the TDM mark. */
  private @Nullable State fromRow(String key, Slot slot) {
    CrawlHost row = row(key);
    if (row == null) return null;
    if (!slot.tdmLoaded) {
      if (row.tdmReservedAt() != null && slot.tdmReserved == null) slot.tdmReserved = row.tdmReservedAt();
      slot.tdmLoaded = true;
    }
    if (row.robotsStatus() == null || row.robotsFetchedAt() == null) return null;
    State s = state(key, row.robotsStatus(), row.robotsBody(), row.robotsFetchedAt());
    if (row.searchRefused() && !s.robotsSearchNo()) {
      // the refusal came from a response header
      s = s.withHeaderSignal(row.contentSignal() == null ? "search=no" : row.contentSignal(), true);
    } else if (row.contentSignal() != null && !row.contentSignal().equals(s.signal())) {
      s = s.withHeaderSignal(row.contentSignal(), false);
    }
    return s;
  }

  private @Nullable CrawlHost row(String key) {
    if (hosts == null) return null;
    try {
      return hosts.get(key);
    } catch (RuntimeException e) {
      LOG.warn("Could not read crawl_host {}: {}", key, e.toString());
      return null;
    }
  }

  private State fetch(String key, Function<URI, HttpResponse<byte[]>> robotsFetch) {
    URI robots = URI.create(key + "/robots.txt");
    int status;
    String body = null;
    try {
      HttpResponse<byte[]> r = robotsFetch.apply(robots);
      status = r.statusCode();
      if (status >= 200 && status < 300) {
        body = withoutBom(new String(r.body(), StandardCharsets.UTF_8));
        if (body.length() > MAX_ROBOTS_CHARS) body = body.substring(0, MAX_ROBOTS_CHARS);
        body = body.replace("\u0000", "");
      }
    } catch (HttpProblem p) {
      // not an answer of the site: an interrupt (shutdown, deadline), an unknown host or a redirect into a host the
      // caller refuses (HostRefused: the caller's, not the site's) is neither cached nor stored
      if (p instanceof HostRefused || PoliteHttp.unknownHost(p) || interrupted(p)) throw p;
      LOG.info("robots.txt of {} unavailable: {}", key, p.getMessage());
      status = p.status();
    }
    State s = state(key, status, body, clock.instant());
    persist(key, s);
    return s;
  }

  private static boolean interrupted(Throwable e) {
    if (Thread.currentThread().isInterrupted()) return true;
    for (Throwable t = e; t != null; t = t.getCause()) {
      if (t instanceof InterruptedException) return true;
      if (t.getCause() == t) break;
    }
    return false;
  }

  private void persist(String key, State s) {
    if (hosts == null) return;
    try {
      hosts.upsertRobots(key, s.status(), s.body(), s.fetched(), s.signal(), s.searchRefused());
    } catch (RuntimeException e) {
      LOG.warn("Could not store robots.txt of {}: {}", key, e.toString());
    }
  }

  private static State state(String key, int status, @Nullable String body, Instant fetched) {
    if (status >= 200 && status < 300) {
      SimpleRobotRulesParser parser = new SimpleRobotRulesParser();
      parser.setMaxCrawlDelay(Long.MAX_VALUE); // capped below, never "disallow all" for a long delay
      String text = body == null ? "" : withoutBom(body); // a body stored before the BOM was stripped
      BaseRobotRules rules = parser.parseContent(key + "/robots.txt", text.getBytes(StandardCharsets.UTF_8),
          "text/plain", List.of(AGENT));
      String signal = robotsSignal(text);
      return new State(status, body, fetched, rules, signal, searchRefused(signal), false);
    }
    if (unavailable(status)) return new State(status, null, fetched, null, null, false, false);
    return new State(status, null, fetched, new SimpleRobotRules(SimpleRobotRules.RobotRulesMode.ALLOW_ALL), null,
        false, false);
  }

  /**
   * Sets the host's spacing once its robots.txt is read: at least the host's own delay ({@code hostDelays}), else at
   * least {@code minDelay} unless PoliteHttp has an interval configured for it; a Crawl-delay raises it (capped). Never
   * lowers the current interval.
   */
  private void space(String host, State s, PoliteHttp http) {
    String h = host.toLowerCase(Locale.ROOT);
    Duration current = http.intervalFor(h);
    Duration floor = hostDelays.containsKey(h) ? hostDelays.get(h) : http.configured(h) ? Duration.ZERO : minDelay;
    Duration target = max(current, floor);
    if (s.rules() != null && s.rules().getCrawlDelay() > 0) {
      Duration delay = Duration.ofMillis(s.rules().getCrawlDelay());
      if (delay.compareTo(MAX_CRAWL_DELAY) > 0) {
        if (cappedLogged.add(h)) {
          LOG.info("Crawl-delay of {} is {} s, capped at {} s", h, delay.toSeconds(), MAX_CRAWL_DELAY_SECONDS);
        }
        delay = MAX_CRAWL_DELAY;
      }
      target = max(target, delay);
    }
    if (!target.equals(current)) http.setMinInterval(h, target);
  }

  /** No answer, 429 (still throttled after the retries) or 5xx: everything refused for now. */
  private static boolean unavailable(int status) {
    return status == 0 || status == 429 || status >= 500;
  }

  private static Duration max(Duration a, Duration b) {
    return a.compareTo(b) >= 0 ? a : b;
  }

  /**
   * The {@code Content-Signal} values of a robots.txt in groups for {@value #AGENT} (preferred) or {@code *}, joined
   * with ", "; null without one. crawler-commons skips this directive, so it is read here.
   */
  static @Nullable String robotsSignal(String body) {
    body = withoutBom(body); // else the first field reads as BOM + "user-agent" and its group is missed
    List<String> ours = new ArrayList<>();
    List<String> any = new ArrayList<>();
    Set<String> agents = new HashSet<>();
    boolean inAgents = false;
    for (String raw : body.split("\\R")) {
      int hash = raw.indexOf('#');
      String line = (hash >= 0 ? raw.substring(0, hash) : raw).strip();
      int colon = line.indexOf(':');
      if (colon <= 0) continue;
      String field = line.substring(0, colon).strip().toLowerCase(Locale.ROOT);
      String value = line.substring(colon + 1).strip();
      if (field.equals("user-agent")) {
        if (!inAgents) agents = new HashSet<>();
        inAgents = true;
        String token = value.toLowerCase(Locale.ROOT).split("[/\\s]", 2)[0];
        agents.add(token);
      } else {
        inAgents = false;
        if (field.equals("content-signal") && !value.isEmpty()) {
          if (agents.contains(AGENT)) ours.add(value);
          else if (agents.contains("*")) any.add(value);
        }
      }
    }
    List<String> found = ours.isEmpty() ? any : ours;
    return found.isEmpty() ? null : String.join(", ", found);
  }

  /** The text without a leading byte order mark (U+FEFF), which RFC 9309 parsers skip. */
  static String withoutBom(String text) {
    return text.startsWith("\uFEFF") ? text.substring(1) : text;
  }

  /** True when a Content-Signal ({@code key=value, key=value}) says {@code search=no}. */
  static boolean searchRefused(@Nullable String signal) {
    if (signal == null) return false;
    for (String part : signal.split(",")) {
      int eq = part.indexOf('=');
      if (eq < 0) continue;
      if (part.substring(0, eq).strip().equalsIgnoreCase("search")
          && part.substring(eq + 1).strip().equalsIgnoreCase("no")) {
        return true;
      }
    }
    return false;
  }
}

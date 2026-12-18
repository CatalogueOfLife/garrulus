package org.catalogueoflife.garrulus.indexer.http.challenge;

import java.net.URI;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import org.jspecify.annotations.Nullable;

/**
 * The challenge cookies of the {@link ChallengeHosts consented hosts}, in memory only (per indexer process, a restart
 * solves again; never written to the database or a log). One set per listed host, shared by its subdomains. Only
 * cookies whose name contains {@code anubis} are kept (Anubis's verification and auth cookies, whatever their suffix);
 * a site's own cookies are neither kept nor sent. A cookie is sent until its {@code Max-Age} or {@code Expires} (the
 * longer of a session cookie is capped at {@value #SESSION_HOURS} hours), on the paths and, if {@code Secure}, over
 * https only. Also remembers, per host, that solving failed lately (so a failing host is not solved again at once).
 */
public final class ChallengeCookies {

  static final int SESSION_HOURS = 24;
  private static final Duration MAX_LIFETIME = Duration.ofDays(30);
  private static final int MAX_PER_HOST = 16;

  private record Cookie(String name, String value, String path, boolean secure, Instant expires) {}

  private final ChallengeHosts hosts;
  private final Clock clock;
  private final Map<String, Map<String, Cookie>> byHost = new ConcurrentHashMap<>();
  private final Map<String, Instant> blockedUntil = new ConcurrentHashMap<>();
  private final Map<String, Long> generations = new ConcurrentHashMap<>();

  public ChallengeCookies(ChallengeHosts hosts, Clock clock) {
    this.hosts = hosts;
    this.clock = clock;
  }

  /** Keeps the Anubis cookies among the {@code Set-Cookie} headers of an answer of a consented host. */
  public void store(URI from, List<String> setCookieHeaders) {
    String key = hosts.entryFor(from);
    if (key == null || setCookieHeaders.isEmpty()) return;
    for (String header : setCookieHeaders) {
      Cookie c = parse(header);
      if (c == null) continue;
      Map<String, Cookie> m = byHost.computeIfAbsent(key, k -> new ConcurrentHashMap<>());
      if (!c.expires().isAfter(clock.instant())) {
        m.remove(c.name());
      } else if (m.size() < MAX_PER_HOST || m.containsKey(c.name())) {
        m.put(c.name(), c);
      }
    }
  }

  /** The {@code Cookie} header value to send to the URL, empty for a host that is not consented or has none. */
  public Optional<String> cookieFor(URI uri) {
    String key = hosts.entryFor(uri);
    Map<String, Cookie> m = key == null ? null : byHost.get(key);
    if (m == null || m.isEmpty()) return Optional.empty();
    Instant now = clock.instant();
    boolean https = "https".equalsIgnoreCase(uri.getScheme());
    String path = uri.getRawPath() == null || uri.getRawPath().isEmpty() ? "/" : uri.getRawPath();
    List<String> parts = new ArrayList<>();
    for (Cookie c : m.values()) {
      if (!c.expires().isAfter(now)) {
        m.remove(c.name(), c);
      } else if ((https || !c.secure()) && path.startsWith(c.path())) {
        parts.add(c.name() + "=" + c.value());
      }
    }
    return parts.isEmpty() ? Optional.empty() : Optional.of(String.join("; ", parts));
  }

  /** Drops the cookies of the URL's host (the site no longer accepts them). */
  public void forget(URI uri) {
    String key = hosts.entryFor(uri);
    if (key != null) byHost.remove(key);
  }

  /**
   * How often the challenge of the URL's host was answered in this process (0 for a host that is not consented): a
   * request that read this number before it was sent and is challenged while the number moved on was answered by
   * another request meanwhile, so it asks again with that request's cookies instead of solving a second time.
   */
  public long generation(URI uri) {
    String key = hosts.entryFor(uri);
    return key == null ? 0 : generations.getOrDefault(key, 0L);
  }

  /** Counts an answered challenge of the URL's host; returns the new {@link #generation}. */
  public long solved(URI uri) {
    String key = hosts.entryFor(uri);
    return key == null ? 0 : generations.merge(key, 1L, Long::sum);
  }

  /** True while solving is paused for the URL's host after a failure. */
  public boolean solvingBlocked(URI uri) {
    String key = hosts.entryFor(uri);
    Instant until = key == null ? null : blockedUntil.get(key);
    return until != null && until.isAfter(clock.instant());
  }

  /** No solving for the URL's host for {@code d}. */
  public void blockSolving(URI uri, Duration d) {
    String key = hosts.entryFor(uri);
    if (key != null) blockedUntil.put(key, clock.instant().plus(d));
  }

  /** One {@code Set-Cookie} header, or null when it is not an Anubis cookie or not well formed. */
  private @Nullable Cookie parse(String header) {
    String[] attrs = header.split(";");
    int eq = attrs[0].indexOf('=');
    if (eq <= 0) return null;
    String name = attrs[0].substring(0, eq).strip();
    String value = attrs[0].substring(eq + 1).strip();
    if (!name.toLowerCase(Locale.ROOT).contains("anubis") || !token(name) || !token(value)) return null;
    String path = "/";
    boolean secure = false;
    Long maxAge = null;
    Instant expires = null;
    for (int i = 1; i < attrs.length; i++) {
      String a = attrs[i].strip();
      int e = a.indexOf('=');
      String k = (e < 0 ? a : a.substring(0, e)).strip().toLowerCase(Locale.ROOT);
      String v = e < 0 ? "" : a.substring(e + 1).strip();
      switch (k) {
        case "path" -> path = v.startsWith("/") ? v : "/";
        case "secure" -> secure = true;
        case "max-age" -> {
          try {
            maxAge = Long.parseLong(v);
          } catch (NumberFormatException ex) {
            // ignored: Expires or the session limit applies
          }
        }
        case "expires" -> {
          try {
            expires = ZonedDateTime.parse(v, DateTimeFormatter.RFC_1123_DATE_TIME.withZone(ZoneOffset.UTC)).toInstant();
          } catch (RuntimeException ex) {
            // ignored
          }
        }
        default -> { }
      }
    }
    Instant now = clock.instant();
    Instant end = maxAge != null ? now.plusSeconds(maxAge) : expires != null ? expires : now.plus(Duration.ofHours(SESSION_HOURS));
    Instant cap = now.plus(MAX_LIFETIME);
    return new Cookie(name, value, path, secure, end.isAfter(cap) ? cap : end);
  }

  /** A cookie name or value that cannot smuggle a header: visible ASCII without separators. */
  private static boolean token(String s) {
    if (s.isEmpty()) return true;
    for (int i = 0; i < s.length(); i++) {
      char c = s.charAt(i);
      if (c <= 0x20 || c >= 0x7f || c == ';' || c == ',' || c == '"' || c == '\\') return false;
    }
    return true;
  }
}

package org.catalogueoflife.garrulus.indexer.service;

import java.net.URI;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import org.catalogueoflife.garrulus.indexer.http.PoliteHttp;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * The up/down state of the major services the indexer relies on ({@link ServiceCatalog}), keyed by URL authority, in
 * memory and authoritative. {@code failures} failures in a row (no success in between, from any requests) mark a
 * service DOWN for its hold; meanwhile {@link #acquire(URI)} throws {@link ServiceDown} at once (fail fast). After the
 * hold the first request is let through as the test, the others keep failing fast until it ends: an answer makes the
 * service UP, a failure or no answer starts a new hold (one INFO line). Any answer but 502, 503 and 504
 * ({@link Permit#failureStatus}) makes it UP and resets the count. With
 * {@code failFast} false the states are kept the same way but no request is refused.
 *
 * <p>Every transition is passed to the {@link ServiceListener} (with the state as it is when the listener is called;
 * calls per service are serialised), a successful answer at most once a minute per service. The listener is called
 * outside the state locks.
 */
public final class ServiceRegister {

  private static final Logger LOG = LoggerFactory.getLogger(ServiceRegister.class);

  /** An empty register: every permit is a no-op. */
  public static final ServiceRegister NONE =
      new ServiceRegister(List.of(), 3, false, Clock.systemUTC(), ServiceListener.NONE);

  /** Stored errors and {@link ServiceDown} messages are cut to this many characters. */
  static final int MAX_MESSAGE = 500;
  /** Successful answers are reported to the listener at most this often per service. */
  static final Duration OK_INTERVAL = Duration.ofMinutes(1);
  /** While a passive test is in flight, refused requests are told to come back after this long. */
  static final Duration TEST_WAIT = Duration.ofMinutes(1);

  static final String UP = "UP";
  static final String DOWN = "DOWN";
  static final String UNKNOWN = "UNKNOWN";

  private static final Pattern SECRET =
      Pattern.compile("(?i)([?&])(" + PoliteHttp.SECRET_PARAMETERS + ")=[^&\\s\"'<>]*");

  private final List<Service> services;
  private final Map<String, Entry> byId = new LinkedHashMap<>();
  private final Map<String, Entry> byAuthority = new HashMap<>();
  private final int failures;
  private final boolean failFast;
  private final Clock clock;
  private final ServiceListener listener;

  /** The state of one service, guarded by the entry's own monitor. */
  static final class Entry {
    final Service service;
    /** Serialises the listener calls of this service; never held together with the entry's monitor by a caller. */
    final Object delivery = new Object();
    String state = UNKNOWN;
    int failures;
    @Nullable Instant since;
    @Nullable Instant lastFailureAt;
    @Nullable String lastError;
    @Nullable Instant nextTry;
    /** The permit of the passive test in flight, else null. */
    @Nullable Permit test;
    @Nullable Instant lastOkReported;

    Entry(Service service) {
      this.service = service;
    }
  }

  public ServiceRegister(List<Service> services, int failures, boolean failFast, Clock clock,
      ServiceListener listener) {
    if (failures < 1) throw new IllegalArgumentException("garrulus.services.failures must be at least 1: " + failures);
    this.services = List.copyOf(services);
    this.failures = failures;
    this.failFast = failFast;
    this.clock = clock;
    this.listener = listener;
    for (Service s : this.services) {
      Entry e = new Entry(s);
      if (byId.putIfAbsent(s.id(), e) != null) throw new IllegalArgumentException("Service " + s.id() + " twice");
      for (String a : s.authorities()) {
        Entry other = byAuthority.putIfAbsent(a, e);
        if (other != null) {
          throw new IllegalArgumentException("Services " + other.service.id() + " and " + s.id() + " share " + a);
        }
      }
    }
  }

  /** The services, in the catalog's order. */
  public List<Service> services() {
    return services;
  }

  public @Nullable Service byId(String id) {
    Entry e = byId.get(id);
    return e == null ? null : e.service;
  }

  /** The service whose authority the URI has, else null (journal sites and every other host). */
  public @Nullable Service serviceFor(URI uri) {
    Entry e = entry(uri);
    return e == null ? null : e.service;
  }

  /** The current state of a service, else null. */
  public @Nullable ServiceState state(String id) {
    Entry e = byId.get(id);
    if (e == null) return null;
    synchronized (e) {
      return snapshot(e);
    }
  }

  /** The ids of the services that are not DOWN; one whose hold has ended is DOWN until its test passes. */
  public Set<String> notDown() {
    Set<String> out = new HashSet<>();
    for (Entry e : byId.values()) {
      synchronized (e) {
        if (!DOWN.equals(e.state)) out.add(e.service.id());
      }
    }
    return out;
  }

  /**
   * A permit for a request to {@code uri}, before any wait for the host's spacing: a no-op outside the register.
   *
   * @throws ServiceDown the service is held down, or its passive test is in flight (fail fast on)
   */
  public Permit acquire(URI uri) {
    Entry e = entry(uri);
    return e == null ? Permit.NOOP : acquire(e, uri);
  }

  /** As {@link #acquire(URI)} for a client that knows its service by id; a no-op for an id outside the register. */
  public Permit acquire(String id) {
    Entry e = byId.get(id);
    return e == null ? Permit.NOOP : acquire(e, e.service.baseUrl());
  }

  /**
   * A read-only check for a client that answers from a cache without a request: throws {@link ServiceDown} while the
   * service of {@code uri} is held down (DOWN, before its next try, fail fast on). Takes no permit and never touches a
   * passive test; a no-op outside the register.
   */
  public void checkNotHeld(URI uri) {
    Entry e = entry(uri);
    if (e == null || !failFast) return;
    Instant now = clock.instant();
    synchronized (e) {
      if (DOWN.equals(e.state) && e.nextTry != null && now.isBefore(e.nextTry)) throw down(e, uri, e.nextTry, now);
    }
  }

  private Permit acquire(Entry e, URI uri) {
    Instant now = clock.instant();
    synchronized (e) {
      if (DOWN.equals(e.state) && failFast) {
        Instant next = e.nextTry == null ? now : e.nextTry;
        if (now.isBefore(next)) throw down(e, uri, next, now);
        if (e.test != null) throw down(e, uri, now.plus(TEST_WAIT), now);
        Permit test = new Permit(this, e);
        e.test = test;
        return test;
      }
      return new Permit(this, e);
    }
  }

  private static ServiceDown down(Entry e, URI uri, Instant nextTry, Instant now) {
    return new ServiceDown(e.service.id(), e.service.name(), uri, e.since == null ? now : e.since, nextTry);
  }

  /**
   * A service DOWN from storage (at start): held until {@code nextTry}. Not passed to the listener (the row is stored).
   * An id outside the register is ignored.
   */
  public void restore(String id, Instant since, Instant nextTry, @Nullable String lastError) {
    Entry e = byId.get(id);
    if (e == null) return;
    synchronized (e) {
      e.state = DOWN;
      e.since = since;
      e.nextTry = nextTry;
      e.lastError = clean(lastError);
      e.failures = 0;
      e.test = null;
    }
    LOG.info("Service {} restored as down since {}, next try {}", id, since, nextTry);
  }

  /**
   * The outcome of a manual test ("Test now"): up makes the service UP at once (a hold ends), down holds it DOWN for a
   * new hold whatever the failure count. An id outside the register is ignored.
   */
  public void tested(String id, boolean up, String message) {
    Entry e = byId.get(id);
    if (e == null) return;
    if (up) {
      answered(e, null);
      return;
    }
    Instant now = clock.instant();
    synchronized (e) {
      e.lastFailureAt = now;
      e.lastError = clean(message);
      if (!DOWN.equals(e.state)) e.since = now;
      hold(e, now);
    }
    LOG.warn("Service {} is down after a manual test, next try in {}: {}", id, e.service.hold(), clean(message));
    changed(e);
  }

  void ok(Entry e, Permit p) {
    answered(e, p);
  }

  private void answered(Entry e, @Nullable Permit p) {
    Instant now = clock.instant();
    boolean changed = false;
    boolean report;
    synchronized (e) {
      e.failures = 0;
      if (p != null && e.test == p) e.test = null;
      if (!UP.equals(e.state)) {
        if (DOWN.equals(e.state)) LOG.info("Service {} is up again", e.service.id());
        e.state = UP;
        e.since = now;
        e.nextTry = null;
        e.test = null;
        changed = true;
      }
      report = e.lastOkReported == null || !now.isBefore(e.lastOkReported.plus(OK_INTERVAL));
      if (report) e.lastOkReported = now;
    }
    if (changed) changed(e);
    if (report) {
      try {
        listener.ok(e.service.id(), now);
      } catch (RuntimeException ex) {
        LOG.warn("Cannot record that service {} answered: {}", e.service.id(), ex.toString());
      }
    }
  }

  void failed(Entry e, Permit p, String message) {
    Instant now = clock.instant();
    boolean changed = false;
    String error = clean(message);
    synchronized (e) {
      e.lastFailureAt = now;
      e.lastError = error;
      if (e.test == p) {
        e.test = null; // the passive test failed
        hold(e, now);
        changed = true;
        heldAgain(e, error);
      } else if (DOWN.equals(e.state)) {
        // a request taken before the hold ends nothing; past the hold (fail fast off) it is a failed test
        if (e.test == null && e.nextTry != null && !now.isBefore(e.nextTry)) {
          hold(e, now);
          changed = true;
          heldAgain(e, error);
        }
      } else if (++e.failures >= failures) {
        e.since = now;
        hold(e, now);
        changed = true;
        LOG.warn("Service {} is down after {} failures in a row, next try in {}: {}", e.service.id(), e.failures,
            e.service.hold(), error);
      }
    }
    if (changed) changed(e);
  }

  /** A permit closed without outcome (or an unknown host where that is no outage): a passive test got no answer. */
  void noAnswer(Entry e, Permit p) {
    Instant now = clock.instant();
    synchronized (e) {
      if (e.test != p) return;
      e.test = null;
      hold(e, now);
      heldAgain(e, "no answer");
    }
    changed(e);
  }

  /** The one INFO line of a passive test that failed or got no answer; the caller holds the entry's monitor. */
  private static void heldAgain(Entry e, @Nullable String reason) {
    LOG.info("Service {} is still down after a test, next try {}: {}", e.service.id(), e.nextTry, reason);
  }

  /** DOWN with a new hold from now; the caller holds the entry's monitor. */
  private static void hold(Entry e, Instant now) {
    e.state = DOWN;
    if (e.since == null) e.since = now;
    e.nextTry = now.plus(e.service.hold());
  }

  /** Passes the entry's current state to the listener, outside its monitor, one call per service at a time. */
  private void changed(Entry e) {
    synchronized (e.delivery) {
      ServiceState s;
      synchronized (e) {
        s = snapshot(e);
      }
      try {
        listener.changed(s);
      } catch (RuntimeException ex) {
        LOG.warn("Cannot record the state of service {}: {}", e.service.id(), ex.toString());
      }
    }
  }

  private static ServiceState snapshot(Entry e) {
    return new ServiceState(e.service.id(), e.state, e.since, e.lastFailureAt, e.lastError, e.nextTry);
  }

  /** True when the URL's authority is one of the register's services. */
  public boolean covers(URI uri) {
    return entry(uri) != null;
  }

  private @Nullable Entry entry(URI uri) {
    if (byAuthority.isEmpty()) return null;
    String a = Service.authority(uri);
    return a == null ? null : byAuthority.get(a);
  }

  /** A message as stored: secret query parameters replaced by {@code ***}, at most 500 characters. */
  static @Nullable String clean(@Nullable String message) {
    if (message == null) return null;
    return cap(SECRET.matcher(message).replaceAll("$1$2=***"));
  }

  /** At most 500 characters, never ending in half a surrogate pair. */
  static String cap(String s) {
    if (s.length() <= MAX_MESSAGE) return s;
    int end = Character.isHighSurrogate(s.charAt(MAX_MESSAGE - 1)) ? MAX_MESSAGE - 1 : MAX_MESSAGE;
    return s.substring(0, end);
  }
}

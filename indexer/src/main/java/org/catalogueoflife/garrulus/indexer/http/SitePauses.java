package org.catalogueoflife.garrulus.indexer.http;

import java.net.URI;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import org.catalogueoflife.garrulus.indexer.service.Permit;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Leaves a site alone that keeps failing: after {@value #FAILURES} failed calls in a row, the first of them at least
 * {@link #SPAN} ago, nothing is sent to it for a while ({@link SitePaused}); then one request tests it, without retries,
 * and the others are refused until that one has ended. An answer ends the pause, a failure starts a new one.
 *
 * <p>For the sites outside the {@link org.catalogueoflife.garrulus.indexer.service.ServiceRegister}, which has a hold of
 * its own. A site is a limiter key ({@link PoliteHttp#keyFor}). A call fails when its last request got a 502, 503 or 504
 * ({@link Permit#failureStatus}) or no status line at all (no connection, a timeout, the call's deadline). Any other
 * status is an answer, a 404, a 429 and a plain 500 included. No outcome: a host name that does not resolve, an
 * interrupt, a request that was never sent, and an Anubis page, which its proxy answers also while the site behind it is
 * down. The time span keeps a hiccup of seconds, met by several workers at once, from stopping a large site.
 *
 * <p>In memory only: a restart starts without pauses. Only failing sites are held here.
 */
final class SitePauses {

  static final int FAILURES = 3;
  static final Duration SPAN = Duration.ofMinutes(5);
  /** What a request is told that meets a test in flight. */
  static final Duration TEST_WAIT = Duration.ofMinutes(1);
  private static final Logger LOG = LoggerFactory.getLogger(SitePauses.class);

  private final Duration pause;
  private final Clock clock;
  /** The sites whose last call failed; guarded by this. */
  private final Map<String, Site> failing = new HashMap<>();

  private static final class Site {
    final Instant since; // the first failure in a row
    int failures;
    @Nullable Instant until; // null: not paused
    @Nullable Call test; // the call that tests the site after its pause

    Site(Instant since) {
      this.since = since;
    }
  }

  /** {@code pause}: how long a failing site is left alone; zero or less: never. */
  SitePauses(Duration pause, Clock clock) {
    this.pause = pause;
    this.clock = clock;
  }

  /** One call of {@link PoliteHttp}: close it when it ended, its last request then counts for that request's site. */
  Call call() {
    return new Call();
  }

  private synchronized void enter(Call c, String key, URI uri) {
    Site s = failing.get(key);
    if (s == null || s.until == null || s.test == c) return;
    Instant now = clock.instant();
    if (now.isBefore(s.until)) throw new SitePaused(key, uri, s.since, s.until);
    if (s.test != null) throw new SitePaused(key, uri, s.since, now.plus(TEST_WAIT));
    s.test = c;
    c.testing = key;
  }

  private synchronized void answered(String key) {
    Site s = failing.remove(key);
    if (s != null && s.until != null) LOG.info("{} answers again, after failing since {}", key, s.since);
  }

  private synchronized void failed(Call c, String key) {
    Instant now = clock.instant();
    Site s = failing.computeIfAbsent(key, k -> new Site(now));
    if (s.until != null) {
      if (s.test != c) return; // sent before the pause began
      s.test = null;
      s.until = now.plus(pause);
      LOG.info("{} still fails, since {}: nothing is sent to it before {}", key, s.since, s.until);
    } else if (++s.failures >= FAILURES && !s.since.plus(SPAN).isAfter(now)) {
      s.until = now.plus(pause);
      LOG.info("{} failed {} calls in a row since {}: nothing is sent to it before {}", key, s.failures, s.since,
          s.until);
    }
  }

  /** The test of a site ended without an outcome: the next request tests it. */
  private synchronized void release(Call c, String key) {
    Site s = failing.get(key);
    if (s != null && s.test == c) s.test = null;
  }

  /** Used by the calling thread only, but {@link #head}. */
  final class Call implements AutoCloseable {
    private @Nullable String key; // the site of the request being made, null for one that no pause covers
    private boolean sent;
    private volatile int status;
    private @Nullable String testing; // the site this call tests

    /**
     * A request to the site {@code key} (null: none that a pause covers) is about to be made; also asked again after a
     * wait. Throws {@link SitePaused}.
     */
    void to(@Nullable String key, URI uri) {
      none();
      this.key = null;
      if (key == null || pause.isZero() || pause.isNegative()) return;
      enter(this, key, uri);
      this.key = key;
    }

    /** The request goes out. */
    void sent() {
      status = 0;
      sent = true;
    }

    /** The status line of the request arrived (from the HTTP client's thread). */
    void head(int status) {
      this.status = status;
    }

    /** The request says nothing about its site. */
    void none() {
      sent = false;
    }

    /** The request was answered, and the call goes on elsewhere (a redirect). */
    void redirected() {
      if (key != null) answered(key);
      none();
    }

    /** True for the one request after a pause: a failure of it is not asked again. */
    boolean testing() {
      return testing != null && testing.equals(key);
    }

    @Override
    public void close() {
      if (key != null && sent) {
        if (status == 0 || Permit.failureStatus(status)) {
          failed(this, key);
        } else {
          answered(key);
        }
      }
      if (testing != null) release(this, testing);
    }
  }
}

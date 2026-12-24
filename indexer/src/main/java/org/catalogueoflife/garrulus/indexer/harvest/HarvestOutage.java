package org.catalogueoflife.garrulus.indexer.harvest;

import java.net.URI;
import java.net.UnknownHostException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Locale;
import java.util.Set;
import org.catalogueoflife.garrulus.indexer.http.HttpProblem;
import org.catalogueoflife.garrulus.indexer.http.PoliteHttp;
import org.jspecify.annotations.Nullable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * An external service that is down (a retryable {@link HttpProblem}: 429/503 or a 5xx or an I/O failure that
 * PoliteHttp's own retries did not get past) must not turn a harvest page into a DEAD task. The harvest handlers enqueue
 * the same page again after {@code garrulus.harvest.outage-delay} (30 minutes by default) and complete. A route's page
 * that has met an outage for {@code garrulus.harvest.outage-route-limit} (3 days by default) is not tried again: its
 * site is down for good, or answers that page with a 5xx every time ({@link #outlasted}). A site that turns a route away
 * that worked before ({@link #turnedAway}) gets the same limit, asked again every {@link #TURNED_AWAY_DELAY}.
 */
@Component
public class HarvestOutage {

  /** The default of {@code garrulus.harvest.outage-route-limit}. */
  public static final Duration ROUTE_LIMIT = Duration.ofDays(3);

  /**
   * How long a page waits that the site answered with one of {@link #TURNED_AWAY}: far longer than after an outage, for a
   * site that says no is not asked every half hour.
   */
  public static final Duration TURNED_AWAY_DELAY = Duration.ofHours(3);
  private static final Set<Integer> TURNED_AWAY = Set.of(401, 403, 404, 410);

  private final Duration delay;
  private final Duration routeLimit;
  private final Clock clock;

  @Autowired
  public HarvestOutage(@Value("${garrulus.harvest.outage-delay:30m}") Duration delay,
      @Value("${garrulus.harvest.outage-route-limit:3d}") Duration routeLimit, Clock clock) {
    this.delay = delay;
    this.routeLimit = routeLimit;
    this.clock = clock;
  }

  /** With the default route limit. */
  public HarvestOutage(Duration delay, Clock clock) {
    this(delay, ROUTE_LIMIT, clock);
  }

  /**
   * The hosts of the fixed APIs and of the OpenAlex snapshot: a name that does not resolve for one of them is an outage
   * (DNS), not a typo.
   */
  public static final Set<String> API_HOSTS = Set.of("api.openalex.org", "content.openalex.org", "api.crossref.org",
      "api.checklistbank.org", "openalex.s3.amazonaws.com", "www.ebi.ac.uk", "zenodo.org", "doaj.org", "tb.plazi.org");

  /**
   * The retryable HttpProblem that is the exception or one of its causes, else null. A name that does not resolve
   * counts as retryable only for the fixed API hosts ({@link #API_HOSTS}); for any other host it is a configuration
   * error and stays non-retryable.
   */
  public static @Nullable HttpProblem retryable(Throwable e) {
    for (Throwable t = e; t != null; t = t.getCause()) {
      if (t instanceof HttpProblem p) {
        if (p.retryable()) return p;
        if (PoliteHttp.unknownHost(p) && apiHost(p.uri() == null ? null : p.uri().getHost())) return p;
      } else if (t instanceof UnknownHostException u && apiHost(hostOf(u))) {
        return new HttpProblem(URI.create("https://" + hostOf(u).strip().toLowerCase(Locale.ROOT) + "/"), 0, true,
            "Unknown host: " + u.getMessage(), u);
      }
      if (t.getCause() == t) break;
    }
    return null;
  }

  /**
   * Whether the exception or one of its causes is an answer 401, 403, 404 or 410. For a route that worked before that is
   * most often a block or a fault of a few hours (onlinelibrary.wiley.com answered 403 for one hour on 2026-12-14, which
   * stopped 115 journals), not the end of the route.
   */
  public static boolean turnedAway(Throwable e) {
    for (Throwable t = e; t != null; t = t.getCause() == t ? null : t.getCause()) {
      if (t instanceof HttpProblem p && TURNED_AWAY.contains(p.status())) return true;
    }
    return false;
  }

  /** The JDK words the message "host" or "host: reason". */
  private static @Nullable String hostOf(UnknownHostException u) {
    String m = u.getMessage();
    if (m == null) return null;
    int i = m.indexOf(':');
    return i < 0 ? m : m.substring(0, i);
  }

  private static boolean apiHost(@Nullable String host) {
    return host != null && API_HOSTS.contains(host.strip().toLowerCase(Locale.ROOT));
  }

  /**
   * Whether a route's page whose outage started at {@code since} (null: it has met none yet) has met it for the whole
   * route limit, and is given up.
   */
  public boolean outlasted(@Nullable Instant since) {
    return since != null && !since.plus(routeLimit).isAfter(clock.instant());
  }

  /** When the deferred page is due. */
  public Instant retryAt() {
    return clock.instant().plus(delay);
  }

  /** When a page is due that the site turned away ({@link #turnedAway}). */
  public Instant turnedAwayRetryAt() {
    return clock.instant().plus(TURNED_AWAY_DELAY);
  }

  /**
   * The dedup key of the deferred page: the key of its position plus {@code :r<epoch minute of retryAt>}. The suffix
   * keeps it apart from the running task, which may hold the plain key.
   */
  public static String key(String positionKey, Instant retryAt) {
    return positionKey + ":r" + retryAt.getEpochSecond() / 60;
  }
}

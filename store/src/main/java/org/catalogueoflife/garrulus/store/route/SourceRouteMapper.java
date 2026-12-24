package org.catalogueoflife.garrulus.store.route;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.jspecify.annotations.Nullable;

@Mapper
public interface SourceRouteMapper {

  /** Inserts a route (id and created are ignored); unique per source, layer and config. Returns the id. */
  long insert(@Param("o") SourceRoute route);

  /** As {@link #insert}, but returns null and changes nothing when the source has that layer and config already. */
  @Nullable Long insertIfAbsent(@Param("o") SourceRoute route);

  /**
   * Inserts a publisher feed: a {@code FEED} route without a source (its config has {@code "scope":"multi"}), PENDING,
   * with the given origin. Returns the id; a second publisher feed with the same {@code url} is a
   * {@code DuplicateKeyException}.
   */
  long insertPublisherFeed(@Param("config") String config, @Param("origin") String origin);

  /** The publisher feed (no source) whose config {@code url} equals {@code url}, or null. */
  @Nullable SourceRoute findPublisherFeedByUrl(@Param("url") String url);

  /** Every {@code FEED} route, of a journal or a publisher, whose config {@code url} equals {@code url}, by id. */
  List<SourceRoute> findFeedByUrl(@Param("url") String url);

  SourceRoute get(@Param("id") long id);

  /** Oldest first. */
  List<SourceRoute> forSource(@Param("sourceId") long sourceId);

  /** Oldest first; a null layer means every layer. */
  List<SourceRoute> listByStatus(@Param("layer") @Nullable String layer, @Param("status") String status,
      @Param("limit") int limit);

  /**
   * VERIFIED routes of active FOLLOWED sources with no QUEUED or RUNNING {@code HARVEST_<layer>} task of their own
   * (an onboarding pass already under way) and no onboarding pass that went DEAD since the route was last verified,
   * oldest first: the routes the nightly rollout starts.
   */
  List<SourceRoute> listRollout(@Param("limit") int limit);

  /**
   * The ACTIVE routes that were onboarded but never backfilled although their history is theirs to read: of a harvested
   * journal without an OpenAlex id, or a ZOBODAT route. Their backfill is queued, or it was given up. By id.
   */
  List<Long> listBackfillLost();

  /**
   * The admin list of all routes, newest first (publisher feeds too, with no journal fields): optional layer and status, and {@code q}, which finds the journal title
   * (case-insensitively) or the route's config text (a base URL, a set).
   */
  List<AdminRouteRow> adminList(@Param("layer") @Nullable String layer, @Param("status") @Nullable String status,
      @Param("q") @Nullable String q, @Param("limit") int limit, @Param("offset") int offset);

  /** The number of rows {@link #adminList} would list without paging. */
  long adminCount(@Param("layer") @Nullable String layer, @Param("status") @Nullable String status,
      @Param("q") @Nullable String q);

  /**
   * The ids of the sources with a route (any layer, any status) whose config URL ({@code url}, {@code base} or
   * {@code site}) equals one of the prefixes, both sides in the normal form of the admin site search: lower case, no
   * {@code http(s)://}, no leading {@code www.}, no trailing slash ({@code SourceMapper.norm}). Ordered by id.
   */
  List<Long> sourceIdsByRouteUrl(@Param("prefixes") List<String> prefixes);

  /**
   * Sets the status and replaces the stored error (null clears it); keeps {@code broken_at}, the time the route became
   * BROKEN.
   */
  int setStatus(@Param("id") long id, @Param("status") String status, @Param("error") @Nullable String error);

  /**
   * The BROKEN routes to verify again, oldest first: 1, 3 and 7 days after they broke, then every 30 days, counted by
   * {@link #countBrokenCheck}. Only routes of journals that are harvested, and publisher feeds. Not a route whose site
   * opted out, nor one an admin was told of in a notice of its own (a failing HTML adapter, a long pass over
   * {@code maxLongRestarts}): those wait for an admin.
   */
  List<SourceRoute> listBrokenDue(@Param("now") Instant now, @Param("maxLongRestarts") int maxLongRestarts);

  /** Counts one more automatic verification of a BROKEN route; {@link #markOk} starts the count again. */
  int countBrokenCheck(@Param("id") long id);

  /**
   * The routes that became BROKEN from {@code from} until before {@code to} and still are, by id, without those an
   * admin was told of in a notice of its own (see {@link #listBrokenDue}).
   */
  List<AdminRouteRow> listBrokenBetween(@Param("from") Instant from, @Param("to") Instant to,
      @Param("maxLongRestarts") int maxLongRestarts);

  /**
   * The ZOBODAT route of the series ({@code HTML}, config {@code {"adapter":"zobodat","series":N}}) of the journal
   * {@code from} moves to {@code to}, with its status and harvest state. Returns 0 when there is none, or when {@code to}
   * has that route already (one config per journal and layer): then {@link #deleteZobodatRoute} drops the one of {@code from}.
   */
  int moveZobodatRoute(@Param("seriesId") int seriesId, @Param("from") long from, @Param("to") long to);

  /**
   * Pauses the ZOBODAT route of the series of the journal (status {@code PAUSED}, {@code last_error} {@code reason}), so
   * nothing harvests it; the admin's route status endpoint can set it ACTIVE again. Returns how many (0 or 1).
   */
  int pauseZobodatRoute(@Param("seriesId") int seriesId, @Param("sourceId") long sourceId, @Param("reason") String reason);

  /** Deletes the ZOBODAT route of the series of the journal (with its harvest state); returns how many (0 or 1). */
  int deleteZobodatRoute(@Param("seriesId") int seriesId, @Param("sourceId") long sourceId);

  /** Deletes the route, any layer, its HTML layer state with it (cascade); returns how many (0 or 1). */
  int delete(@Param("id") long id);

  /** Records why the route's last job failed, keeping its status; null clears it. */
  int setError(@Param("id") long id, @Param("error") @Nullable String error);

  int setVerified(@Param("id") long id, @Param("at") Instant at);

  /**
   * A job of the route ran to its end: sets {@code last_ok} to the time the job started, clears {@code last_error} and
   * starts the count of automatic verifications ({@link #countBrokenCheck}) again.
   */
  int markOk(@Param("id") long id, @Param("at") Instant at);

  int setOnboarded(@Param("id") long id, @Param("at") Instant at);

  int setBackfilled(@Param("id") long id, @Param("at") Instant at);

  /** Counts one more lost long pass of the route and returns the new count. */
  int incrementLongRestarts(@Param("id") long id);

  int resetLongRestarts(@Param("id") long id);

  /** Route counts per layer and status: {@code layer}, {@code status}, {@code n}. */
  List<Map<String, Object>> countByLayerAndStatus();

  /**
   * A source ceased: its ACTIVE, VERIFIED and PENDING routes become PAUSED with {@code reason} as last_error. Returns
   * the count.
   */
  int pauseAll(@Param("sourceId") long sourceId, @Param("reason") String reason);

  /**
   * A source is active again: the routes {@link #pauseAll} paused (PAUSED with that last_error) become PENDING, error
   * cleared, so VERIFY_ROUTE decides what each is. Returns their ids.
   */
  List<Long> resumePaused(@Param("sourceId") long sourceId, @Param("reason") String reason);

  /** The validators of the last read of a feed route, for a conditional GET; both null when none were kept. */
  record HttpState(@Nullable String etag, @Nullable String lastModified) {
  }

  /** The route's {@link HttpState}; null for an unknown route. */
  default @Nullable HttpState httpState(long routeId) {
    Map<String, Object> row = httpStateRow(routeId);
    return row == null ? null : new HttpState((String) row.get("etag"), (String) row.get("lastModified"));
  }

  Map<String, Object> httpStateRow(@Param("routeId") long routeId);

  /** Stores the validators of the last read (null clears them). */
  int setHttpState(@Param("routeId") long routeId, @Param("etag") @Nullable String etag,
      @Param("lastModified") @Nullable String lastModified);

  /** Marks the route as opted out by the site, with the reason (e.g. where it said so); null clears the mark. */
  int setOptOut(@Param("routeId") long routeId, @Param("optOut") @Nullable String optOut);
}
